package com.vsrootspace.otg;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pure Java Fastboot USB protocol client for Android USB Host (OTG).
 * Supports getvar, flashing/oem unlock, streaming download+flash from InputStream, and reboot.
 */
public final class FastbootUsbClient {
    public interface ProgressCallback {
        void onProgress(int percent);
    }

    public static final class Response {
        public final boolean ok;
        public final String payload;
        public final String info;

        Response(boolean ok, String payload, String info) {
            this.ok = ok;
            this.payload = payload;
            this.info = info;
        }
    }

    private final UsbTransport transport;

    public FastbootUsbClient(UsbTransport transport) {
        this.transport = transport;
    }

    public Response command(String cmd, int timeoutMs) throws IOException {
        byte[] bytes = cmd.getBytes(StandardCharsets.UTF_8);
        transport.writeFully(bytes, 0, bytes.length, timeoutMs);
        return readResponse(timeoutMs);
    }

    private Response readResponse(int timeoutMs) throws IOException {
        byte[] buf = new byte[4096];
        StringBuilder info = new StringBuilder();
        while (true) {
            int n = transport.readSome(buf, 0, buf.length, timeoutMs);
            if (n < 4) throw new IOException("Malformed fastboot packet (" + n + " bytes)");
            String prefix = new String(buf, 0, 4, StandardCharsets.US_ASCII);
            String msg = n > 4 ? new String(buf, 4, n - 4, StandardCharsets.UTF_8).trim() : "";

            switch (prefix) {
                case "INFO":
                    if (info.length() > 0) info.append('\n');
                    info.append(msg);
                    break;
                case "TEXT":
                    if (info.length() > 0) info.append('\n');
                    info.append(msg);
                    break;
                case "OKAY":
                    return new Response(true, msg, info.toString());
                case "DATA":
                    return new Response(true, "DATA:" + msg, info.toString());
                case "FAIL":
                    return new Response(false, msg, info.toString());
                default:
                    throw new IOException("Unexpected fastboot reply: " + prefix + " " + msg);
            }
        }
    }

    public Map<String, String> readDeviceVars() throws IOException {
        Map<String, String> vars = new HashMap<>();
        String[] keys = new String[] {
            "product", "unlocked", "current-slot", "slot-count",
            "has-slot:boot", "has-slot:init_boot", "partition-type:boot",
            "max-download-size", "serialno"
        };
        for (String k : keys) {
            Response r = command("getvar:" + k, 4000);
            if (r.ok && r.payload != null && !r.payload.isEmpty()) {
                vars.put(k, r.payload);
            }
        }
        return vars;
    }

    public Response unlock(boolean oemStyle) throws IOException {
        return command(oemStyle ? "oem unlock" : "flashing unlock", 30000);
    }

    public Response reboot() throws IOException {
        return command("reboot", 8000);
    }

    /**
     * Streams binary firmware straight from HTTP InputStream into USB bulk Fastboot chunks.
     * Verifies total length and SHA-256 without storing any copy on customer storage.
     */
    public Response flashFromStream(
            String partition,
            InputStream in,
            long totalSize,
            String expectedSha256,
            ProgressCallback cb
    ) throws Exception {
        if (totalSize <= 0 || totalSize > 0x3FFFFFFFL) {
            throw new IOException("Invalid firmware size: " + totalSize);
        }

        // Verify device max-download-size if reported
        Response maxRes = command("getvar:max-download-size", 4000);
        if (maxRes.ok && maxRes.payload != null && !maxRes.payload.isEmpty()) {
            long maxDl = parseHexOrDec(maxRes.payload);
            if (maxDl > 0 && totalSize > maxDl) {
                throw new IOException("Payload (" + totalSize + ") exceeds device max-download-size (" + maxDl + ")");
            }
        }

        String dlCmd = String.format(Locale.US, "download:%08x", totalSize);
        Response dlAck = command(dlCmd, 10000);
        if (!dlAck.ok || !dlAck.payload.startsWith("DATA:")) {
            return new Response(false, "Download rejected: " + dlAck.payload, dlAck.info);
        }

        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[16384];
        long sent = 0;
        int lastPct = -1;

        while (sent < totalSize) {
            int want = (int) Math.min(buf.length, totalSize - sent);
            int r = in.read(buf, 0, want);
            if (r < 0) {
                throw new IOException("Unexpected end of stream at " + sent + "/" + totalSize);
            }
            if (r == 0) continue;
            digest.update(buf, 0, r);
            transport.writeFully(buf, 0, r, 15000);
            sent += r;

            int pct = (int) ((sent * 100L) / totalSize);
            if (cb != null && pct != lastPct && (pct % 5 == 0 || pct == 100)) {
                lastPct = pct;
                cb.onProgress(pct);
            }
        }

        // Wait for DATA phase OKAY
        Response finishDl = readResponse(20000);
        if (!finishDl.ok) {
            return finishDl;
        }

        if (expectedSha256 != null && !expectedSha256.isEmpty()) {
            String actualHex = toHex(digest.digest());
            if (!actualHex.equalsIgnoreCase(expectedSha256)) {
                throw new IOException("SHA-256 mismatch! Expected " + expectedSha256 + " got " + actualHex);
            }
        }

        // Flash the partition cleanly (longer timeout for NAND/eMMC write)
        return command("flash:" + partition, 60000);
    }

    private static long parseHexOrDec(String s) {
        try {
            String t = s.trim().toLowerCase(Locale.US);
            if (t.startsWith("0x")) return Long.parseLong(t.substring(2), 16);
            return Long.parseLong(t);
        } catch (Exception e) {
            return -1;
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        return sb.toString();
    }
}
