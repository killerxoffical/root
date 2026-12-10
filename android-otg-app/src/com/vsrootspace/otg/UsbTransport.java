package com.vsrootspace.otg;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;

import java.io.IOException;

/**
 * Discovers ADB (255/66/1) or Fastboot (255/66/3) USB interfaces and wraps bulk read/write.
 */
public final class UsbTransport {
    public enum Mode { NONE, ADB, FASTBOOT }

    public static final class Match {
        public final UsbDevice device;
        public final UsbInterface usbInterface;
        public final Mode mode;

        Match(UsbDevice device, UsbInterface usbInterface, Mode mode) {
            this.device = device;
            this.usbInterface = usbInterface;
            this.mode = mode;
        }
    }

    private final UsbDeviceConnection conn;
    private final UsbInterface usbInterface;
    private final UsbEndpoint epIn;
    private final UsbEndpoint epOut;
    public final Mode mode;

    private UsbTransport(UsbDeviceConnection conn, UsbInterface usbInterface, UsbEndpoint epIn, UsbEndpoint epOut, Mode mode) {
        this.conn = conn;
        this.usbInterface = usbInterface;
        this.epIn = epIn;
        this.epOut = epOut;
        this.mode = mode;
    }

    public static Match findDevice(UsbManager usbManager) {
        if (usbManager == null) return null;
        for (UsbDevice dev : usbManager.getDeviceList().values()) {
            for (int i = 0; i < dev.getInterfaceCount(); i++) {
                UsbInterface intf = dev.getInterface(i);
                if (intf.getInterfaceClass() == 0xFF && intf.getInterfaceSubclass() == 0x42) {
                    if (intf.getInterfaceProtocol() == 0x03) {
                        return new Match(dev, intf, Mode.FASTBOOT);
                    }
                    if (intf.getInterfaceProtocol() == 0x01) {
                        return new Match(dev, intf, Mode.ADB);
                    }
                }
            }
        }
        return null;
    }

    public static UsbTransport open(UsbManager usbManager, Match match) throws IOException {
        UsbDeviceConnection conn = usbManager.openDevice(match.device);
        if (conn == null) {
            throw new IOException("Cannot open USB device (permission missing or disconnected)");
        }
        if (!conn.claimInterface(match.usbInterface, true)) {
            conn.close();
            throw new IOException("Failed to claim USB interface");
        }
        UsbEndpoint in = null;
        UsbEndpoint out = null;
        for (int i = 0; i < match.usbInterface.getEndpointCount(); i++) {
            UsbEndpoint ep = match.usbInterface.getEndpoint(i);
            if (ep.getType() == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                if (ep.getDirection() == UsbConstants.USB_DIR_IN) in = ep;
                else out = ep;
            }
        }
        if (in == null || out == null) {
            conn.releaseInterface(match.usbInterface);
            conn.close();
            throw new IOException("Bulk USB endpoints not found");
        }
        return new UsbTransport(conn, match.usbInterface, in, out, match.mode);
    }

    public int getMaxPacketSizeOut() {
        return Math.max(512, epOut.getMaxPacketSize());
    }

    public void writeFully(byte[] data, int off, int len, int timeoutMs) throws IOException {
        int pos = off;
        int end = off + len;
        while (pos < end) {
            int chunk = Math.min(16384, end - pos);
            int n = conn.bulkTransfer(epOut, data, pos, chunk, timeoutMs);
            if (n < 0) {
                throw new IOException("USB bulk write failed (" + n + ")");
            }
            if (n == 0) {
                throw new IOException("USB bulk write returned 0 bytes");
            }
            pos += n;
        }
    }

    public int readSome(byte[] buf, int off, int maxLen, int timeoutMs) throws IOException {
        int n = conn.bulkTransfer(epIn, buf, off, maxLen, timeoutMs);
        if (n < 0) {
            throw new IOException("USB bulk read timeout or disconnected");
        }
        return n;
    }

    public byte[] readExact(int len, int timeoutMs) throws IOException {
        byte[] out = new byte[len];
        int pos = 0;
        while (pos < len) {
            int n = conn.bulkTransfer(epIn, out, pos, len - pos, timeoutMs);
            if (n < 0) {
                throw new IOException("USB bulk read failed (" + pos + "/" + len + ")");
            }
            pos += n;
        }
        return out;
    }

    public void close() {
        try {
            conn.releaseInterface(usbInterface);
        } catch (Exception ignored) {}
        try {
            conn.close();
        } catch (Exception ignored) {}
    }
}
