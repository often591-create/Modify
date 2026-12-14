package com.often591.modify;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/** TCP transport to an adbd that listens on a port (adb tcpip). Only connects where the user points it. */
final class AdbSocketTransport implements AdbTransport {
    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;

    AdbSocketTransport(String host, int port, int connectTimeoutMs) throws IOException {
        if (port < 1 || port > 65535) throw new IOException("invalid port");
        Socket s = new Socket();
        try {
            s.setTcpNoDelay(true);
            s.connect(new InetSocketAddress(host, port), connectTimeoutMs);
            this.socket = s; this.in = s.getInputStream(); this.out = s.getOutputStream();
        } catch (IOException e) { try { s.close(); } catch (IOException ignored) { } throw e; }
    }

    AdbSocketTransport(Socket connected) throws IOException {
        this.socket = connected; this.in = connected.getInputStream(); this.out = connected.getOutputStream();
    }

    @Override public int read(byte[] buffer, int offset, int length, int timeoutMs) throws IOException {
        socket.setSoTimeout(Math.max(1, timeoutMs));
        try {
            int n = in.read(buffer, offset, length);
            if (n < 0) throw new IOException("closed");
            return n;
        } catch (java.net.SocketTimeoutException e) { throw new IOException("timeout"); }
    }

    @Override public void write(byte[] buffer, int offset, int length, int timeoutMs) throws IOException {
        out.write(buffer, offset, length); out.flush();
    }

    @Override public void close() { try { socket.close(); } catch (IOException ignored) { } }
}
