package com.often591.modify;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import java.io.IOException;

/** USB host transport to another phone's adbd (interface class 0xFF, subclass 0x42, protocol 1). */
final class AdbUsbTransport implements AdbTransport {
    private final UsbDeviceConnection connection;
    private final UsbInterface iface;
    private final UsbEndpoint in, out;

    /** The ADB interface of this device, or null. */
    static UsbInterface findAdb(UsbDevice device) {
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface u = device.getInterface(i);
            if (u.getInterfaceClass() == 0xFF && u.getInterfaceSubclass() == 0x42 && u.getInterfaceProtocol() == 1) return u;
        }
        return null;
    }

    AdbUsbTransport(UsbManager manager, UsbDevice device) throws IOException {
        UsbInterface found = findAdb(device);
        if (found == null) throw new IOException("no adb interface");
        UsbEndpoint bulkIn = null, bulkOut = null;
        for (int i = 0; i < found.getEndpointCount(); i++) {
            UsbEndpoint e = found.getEndpoint(i);
            if (e.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
            if (e.getDirection() == UsbConstants.USB_DIR_IN) bulkIn = e; else bulkOut = e;
        }
        if (bulkIn == null || bulkOut == null) throw new IOException("adb endpoints missing");
        UsbDeviceConnection c = manager.openDevice(device);
        if (c == null) throw new IOException("cannot open USB device");
        if (!c.claimInterface(found, true)) { c.close(); throw new IOException("cannot claim adb interface"); }
        this.connection = c; this.iface = found; this.in = bulkIn; this.out = bulkOut;
    }

    @Override public int read(byte[] buffer, int offset, int length, int timeoutMs) throws IOException {
        int n = connection.bulkTransfer(in, buffer, offset, length, Math.max(1, timeoutMs));
        if (n < 0) throw new IOException("timeout");
        return n;
    }

    @Override public void write(byte[] buffer, int offset, int length, int timeoutMs) throws IOException {
        int done = 0;
        while (done < length) {
            int n = connection.bulkTransfer(out, buffer, offset + done, length - done, Math.max(1, timeoutMs));
            if (n <= 0) throw new IOException("USB write failed");
            done += n;
        }
    }

    @Override public void close() {
        try { connection.releaseInterface(iface); } catch (RuntimeException ignored) { }
        connection.close();
    }
}
