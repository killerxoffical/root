package com.vsrootspace.otg;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Pure Java ADB over USB Host (OTG) client.
 * Handles CNXN, RSA AUTH (signature + pubkey prompt), shell commands, and sync file push.
 */
public final class AdbUsbClient {
    private static final int A_SYNC = 0x434e5953;
    private static final int A_CNXN = 0x4e584e43;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;
    private static final int A_AUTH = 0x48545541;

    private static final int ADB_VERSION = 0x01000001;
    private static final int MAX_DATA = 4096;

    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_RSAPUBLICKEY = 3;

    public interface AuthPromptListener {
        void onWaitingForUserAccept();
    }

    private static final class AdbMessage {
        final int command;
        final int arg0;
        final int arg1;
        final byte[] payload;

        AdbMessage(int command, int arg0, int arg1, byte[] payload) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.payload = payload != null ? payload : new byte[0];
        }
    }

    private final UsbTransport transport;
    private final AdbCrypto crypto;
    private int maxPayload = MAX_DATA;
    private int nextLocalId = 1;

    public AdbUsbClient(UsbTransport transport, AdbCrypto crypto) {
        this.transport = transport;
        this.crypto = crypto;
    }

    public void connect(AuthPromptListener promptListener) throws Exception {
        byte[] banner = "host::features=shell_v2,cmd\0".getBytes(StandardCharsets.UTF_8);
        sendPacket(A_CNXN, ADB_VERSION, 256 * 1024, banner);

        boolean sentSig = false;
        boolean sentPub = false;

        while (true) {
            AdbMessage msg = readPacket(sentPub ? 45000 : 10000);
            if (msg.command == A_CNXN) {
                maxPayload = Math.max(4096, Math.min(msg.arg1, 256 * 1024));
                return;
            }
            if (msg.command == A_AUTH && msg.arg0 == AUTH_TOKEN) {
                if (!sentSig) {
                    sentSig = true;
                    byte[] sig = crypto.signAdbToken(msg.payload);
                    sendPacket(A_AUTH, AUTH_SIGNATURE, 0, sig);
                } else if (!sentPub) {
                    sentPub = true;
                    if (promptListener != null) promptListener.onWaitingForUserAccept();
                    byte[] pub = crypto.getAdbPublicKeyPayload();
                    sendPacket(A_AUTH, AUTH_RSAPUBLICKEY, 0, pub);
                } else {
                    throw new IOException("ADB authentication rejected by target phone");
                }
            } else {
                throw new IOException("Unexpected ADB handshake command: 0x" + Integer.toHexString(msg.command));
            }
        }
    }

    public String runShell(String shellCmd, int timeoutMs) throws IOException {
        int localId = nextLocalId++;
        byte[] dest = ("shell:" + shellCmd + "\0").getBytes(StandardCharsets.UTF_8);
        sendPacket(A_OPEN, localId, 0, dest);

        int remoteId = 0;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (true) {
            AdbMessage msg = readPacket(timeoutMs);
            if (msg.arg1 != localId) continue;

            if (msg.command == A_OKAY) {
                if (remoteId == 0) remoteId = msg.arg0;
            } else if (msg.command == A_WRTE) {
                out.write(msg.payload);
                sendPacket(A_OKAY, localId, msg.arg0, null);
            } else if (msg.command == A_CLSE) {
                sendPacket(A_CLSE, localId, msg.arg0, null);
                break;
            }
        }
        return out.toString("UTF-8");
    }

    public Map<String, String> readDeviceTelemetry() throws IOException {
        String cmd =
            "echo __BRAND=$(getprop ro.product.brand); " +
            "echo __MFG=$(getprop ro.product.manufacturer); " +
            "echo __MODEL=$(getprop ro.product.model); " +
            "echo __DEVICE=$(getprop ro.product.device); " +
            "echo __BUILD=$(getprop ro.build.display.id); " +
            "echo __REL=$(getprop ro.build.version.release); " +
            "echo __SDK=$(getprop ro.build.version.sdk); " +
            "echo __HW=$(getprop ro.hardware); " +
            "echo __PLAT=$(getprop ro.board.platform); " +
            "echo __LOCKED=$(getprop ro.boot.flash.locked); " +
            "echo __SLOT=$(getprop ro.boot.slot_suffix); " +
            "echo __VBMETA=$(getprop ro.boot.vbmeta.device_state); " +
            "echo __DYN=$(getprop ro.boot.dynamic_partitions); " +
            "ls /dev/block/by-name/init_boot* >/dev/null 2>&1 && echo __INITBOOT=1 || echo __INITBOOT=0";

        String raw = runShell(cmd, 8000);
        Map<String, String> map = new HashMap<>();
        for (String line : raw.split("\n")) {
            String t = line.trim();
            int eq = t.indexOf('=');
            if (t.startsWith("__") && eq > 2) {
                map.put(t.substring(2, eq), t.substring(eq + 1).trim());
            }
        }
        return map;
    }

    public void rebootBootloader() throws IOException {
        int localId = nextLocalId++;
        byte[] dest = "reboot:bootloader\0".getBytes(StandardCharsets.UTF_8);
        sendPacket(A_OPEN, localId, 0, dest);
        try {
            AdbMessage msg = readPacket(4000);
            if (msg.command == A_OKAY) {
                sendPacket(A_CLSE, localId, msg.arg0, null);
            }
        } catch (IOException ignored) {
            // Target phone disconnects USB immediately when rebooting
        }
    }

    /**
     * Pushes an APK from InputStream via ADB sync service to /data/local/tmp/pkg.apk, installs it, and removes temp file.
     */
    public String pushAndInstallApk(InputStream in, long totalSize) throws IOException {
        int localId = nextLocalId++;
        sendPacket(A_OPEN, localId, 0, "sync:\0".getBytes(StandardCharsets.UTF_8));
        int remoteId = 0;
        while (true) {
            AdbMessage m = readPacket(6000);
            if (m.arg1 == localId && m.command == A_OKAY) {
                remoteId = m.arg0;
                break;
            }
        }

        String spec = "/data/local/tmp/vs_pkg.apk,33188"; // 0644
        byte[] specBytes = spec.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream syncBuf = new ByteArrayOutputStream();
        writeSyncCmd(syncBuf, "SEND", specBytes.length);
        syncBuf.write(specBytes);
        writeAdbStream(localId, remoteId, syncBuf.toByteArray());

        byte[] chunk = new byte[Math.min(32768, maxPayload - 8)];
        long sent = 0;
        while (sent < totalSize) {
            int want = (int) Math.min(chunk.length, totalSize - sent);
            int r = in.read(chunk, 0, want);
            if (r < 0) throw new IOException("Unexpected EOF during APK push");
            if (r == 0) continue;

            ByteArrayOutputStream dataPkt = new ByteArrayOutputStream(8 + r);
            writeSyncCmd(dataPkt, "DATA", r);
            dataPkt.write(chunk, 0, r);
            writeAdbStream(localId, remoteId, dataPkt.toByteArray());
            sent += r;
        }

        ByteArrayOutputStream donePkt = new ByteArrayOutputStream(16);
        writeSyncCmd(donePkt, "DONE", (int) (System.currentTimeMillis() / 1000L));
        writeSyncCmd(donePkt, "QUIT", 0);
        writeAdbStream(localId, remoteId, donePkt.toByteArray());

        // Read sync OKAY reply then close
        while (true) {
            AdbMessage m = readPacket(10000);
            if (m.arg1 != localId) continue;
            if (m.command == A_WRTE) {
                sendPacket(A_OKAY, localId, remoteId, null);
                String reply = new String(m.payload, StandardCharsets.US_ASCII);
                if (reply.startsWith("FAIL")) {
                    sendPacket(A_CLSE, localId, remoteId, null);
                    throw new IOException("ADB sync FAIL: " + reply);
                }
            } else if (m.command == A_CLSE) {
                sendPacket(A_CLSE, localId, remoteId, null);
                break;
            }
        }

        String installOut = runShell("pm install -r /data/local/tmp/vs_pkg.apk; rm -f /data/local/tmp/vs_pkg.apk", 30000);
        return installOut.trim();
    }

    private void writeAdbStream(int localId, int remoteId, byte[] bytes) throws IOException {
        int pos = 0;
        while (pos < bytes.length) {
            int chunk = Math.min(maxPayload, bytes.length - pos);
            byte[] slice = new byte[chunk];
            System.arraycopy(bytes, pos, slice, 0, chunk);
            sendPacket(A_WRTE, localId, remoteId, slice);
            while (true) {
                AdbMessage ack = readPacket(10000);
                if (ack.arg1 == localId && ack.command == A_OKAY) break;
                if (ack.arg1 == localId && ack.command == A_CLSE) {
                    throw new IOException("ADB stream closed unexpectedly");
                }
            }
            pos += chunk;
        }
    }

    private static void writeSyncCmd(ByteArrayOutputStream out, String id, int len) throws IOException {
        out.write(id.getBytes(StandardCharsets.US_ASCII), 0, 4);
        ByteBuffer b = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(len);
        out.write(b.array());
    }

    private void sendPacket(int command, int arg0, int arg1, byte[] data) throws IOException {
        byte[] payload = data != null ? data : new byte[0];
        int checksum = 0;
        for (byte b : payload) checksum += (b & 0xff);

        ByteBuffer hdr = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        hdr.putInt(command);
        hdr.putInt(arg0);
        hdr.putInt(arg1);
        hdr.putInt(payload.length);
        hdr.putInt(checksum);
        hdr.putInt(command ^ 0xffffffff);
        byte[] hdrBytes = hdr.array();
        transport.writeFully(hdrBytes, 0, 24, 5000);

        if (payload.length > 0) {
            transport.writeFully(payload, 0, payload.length, 10000);
        } else if (hdrBytes.length % transport.getMaxPacketSizeOut() == 0) {
            transport.writeFully(new byte[0], 0, 0, 1000);
        }
    }

    private AdbMessage readPacket(int timeoutMs) throws IOException {
        byte[] hdrBytes = transport.readExact(24, timeoutMs);
        ByteBuffer hdr = ByteBuffer.wrap(hdrBytes).order(ByteOrder.LITTLE_ENDIAN);
        int command = hdr.getInt();
        int arg0 = hdr.getInt();
        int arg1 = hdr.getInt();
        int len = hdr.getInt();
        hdr.getInt(); // checksum
        int magic = hdr.getInt();

        if (magic != (command ^ 0xffffffff)) {
            throw new IOException("Invalid ADB header magic");
        }
        byte[] payload = len > 0 ? transport.readExact(len, timeoutMs) : new byte[0];
        return new AdbMessage(command, arg0, arg1, payload);
    }
}
