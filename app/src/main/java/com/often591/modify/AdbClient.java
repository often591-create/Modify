package com.often591.modify;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

/** Minimal adb protocol client: authenticate, run one shell command, return its output. */
final class AdbClient implements java.io.Closeable {
    static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f, OKAY = 0x59414b4f,
            CLSE = 0x45534c43, WRTE = 0x45545257;
    static final int VERSION = 0x01000000;
    static final int HOST_MAX_DATA = 4096;
    static final int MAX_PEER_DATA = 1 << 20;
    static final int AUTH_TOKEN = 1, AUTH_SIGNATURE = 2, AUTH_RSAPUBLICKEY = 3;
    static final int HEADER = 24;
    static final int IO_TIMEOUT_MS = 10_000;

    /** Raised when adbd rejected our key (the user must accept the prompt on the other phone). */
    static final class Unauthorized extends IOException { Unauthorized(String m) { super(m); } }

    static final class Message {
        final int command, arg0, arg1; final byte[] data;
        Message(int command, int arg0, int arg1, byte[] data) { this.command = command; this.arg0 = arg0; this.arg1 = arg1; this.data = data; }
    }

    private final AdbTransport transport;
    private final AdbKey key;
    private final String keyName;
    private int peerMaxData = 4096;
    private String banner = "";
    private int nextLocal = 1;
    private boolean connected;

    AdbClient(AdbTransport transport, AdbKey key, String keyName) { this.transport = transport; this.key = key; this.keyName = keyName; }

    String banner() { return banner; }

    static int checksum(byte[] data) { int sum = 0; for (byte b : data) sum += b & 0xff; return sum; }

    static byte[] encode(int command, int arg0, int arg1, byte[] data) {
        ByteBuffer b = ByteBuffer.allocate(HEADER + data.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(command).putInt(arg0).putInt(arg1).putInt(data.length).putInt(checksum(data)).putInt(~command).put(data);
        return b.array();
    }

    private void send(int command, int arg0, int arg1, byte[] data) throws IOException {
        byte[] packet = encode(command, arg0, arg1, data);
        transport.write(packet, 0, HEADER, IO_TIMEOUT_MS);
        if (data.length > 0) transport.write(packet, HEADER, data.length, IO_TIMEOUT_MS);
    }

    private void readFully(byte[] out, int length, int timeoutMs) throws IOException {
        int got = 0;
        long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        while (got < length) {
            long left = (deadline - System.nanoTime()) / 1_000_000L;
            if (left <= 0) throw new IOException("timeout");
            int n = transport.read(out, got, length - got, (int) Math.min(left, Integer.MAX_VALUE));
            if (n <= 0) throw new IOException("closed");
            got += n;
        }
    }

    Message receive(int timeoutMs) throws IOException {
        byte[] header = new byte[HEADER];
        readFully(header, HEADER, timeoutMs);
        ByteBuffer h = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int command = h.getInt(), arg0 = h.getInt(), arg1 = h.getInt(), length = h.getInt(), crc = h.getInt(), magic = h.getInt();
        if (magic != ~command) throw new IOException("bad adb packet");
        if (length < 0 || length > MAX_PEER_DATA) throw new IOException("adb packet too large");
        byte[] data = new byte[length];
        if (length > 0) readFully(data, length, timeoutMs);
        if (crc != 0 && crc != checksum(data)) throw new IOException("adb checksum mismatch");
        return new Message(command, arg0, arg1, data);
    }

    /** Authenticates. authWaitMs is how long the user has to accept the on-screen prompt. */
    void connect(int authWaitMs) throws IOException, GeneralSecurityException {
        send(CNXN, VERSION, HOST_MAX_DATA, "host::\0".getBytes(StandardCharsets.US_ASCII));
        boolean signed = false, offeredKey = false;
        long deadline = System.nanoTime() + (IO_TIMEOUT_MS + (long) authWaitMs) * 1_000_000L;
        while (true) {
            long left = (deadline - System.nanoTime()) / 1_000_000L;
            if (left <= 0) throw new Unauthorized("Authorization timed out");
            Message m = receive((int) Math.min(left, Integer.MAX_VALUE));
            if (m.command == CNXN) {
                peerMaxData = Math.max(256, Math.min(m.arg1, MAX_PEER_DATA));
                banner = new String(m.data, StandardCharsets.UTF_8).trim();
                connected = true;
                return;
            }
            if (m.command == AUTH && m.arg0 == AUTH_TOKEN) {
                if (!signed) { send(AUTH, AUTH_SIGNATURE, 0, key.sign(m.data)); signed = true; }
                else if (!offeredKey) { send(AUTH, AUTH_RSAPUBLICKEY, 0, key.publicKeyForAuth(keyName)); offeredKey = true; }
                else throw new Unauthorized("Device rejected the key");
            }
            // Anything else before CNXN is ignored.
        }
    }

    /** Runs "shell:<command>" and returns combined output, capped at maxBytes. */
    String shell(String command, int maxBytes, int totalTimeoutMs) throws IOException {
        if (command == null || command.isEmpty() || command.indexOf('\0') >= 0) throw new IOException("invalid command");
        return service("shell:" + command, maxBytes, totalTimeoutMs);
    }

    /** Opens an adb service such as "shell:ls" or "tcpip:5555" and collects what it prints. */
    String service(String name, int maxBytes, int totalTimeoutMs) throws IOException {
        if (!connected) throw new IOException("not connected");
        if (name == null || name.isEmpty() || name.indexOf('\0') >= 0) throw new IOException("invalid service");
        int local = nextLocal++;
        send(OPEN, local, 0, (name + "\0").getBytes(StandardCharsets.UTF_8));
        long deadline = System.nanoTime() + totalTimeoutMs * 1_000_000L;
        int remote = -1;
        boolean truncated = false;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (true) {
            long left = (deadline - System.nanoTime()) / 1_000_000L;
            if (left <= 0) { try { if (remote >= 0) send(CLSE, local, remote, new byte[0]); } catch (IOException ignored) { } throw new IOException("command timed out"); }
            Message m = receive((int) Math.min(left, Integer.MAX_VALUE));
            if (m.command == OKAY && m.arg1 == local) { if (remote < 0) remote = m.arg0; }
            else if (m.command == WRTE && m.arg1 == local) {
                int room = maxBytes - out.size();
                if (room > 0) out.write(m.data, 0, Math.min(room, m.data.length));
                if (m.data.length > room) truncated = true;
                send(OKAY, local, m.arg0, new byte[0]);
            } else if (m.command == CLSE && m.arg1 == local) {
                if (remote < 0) throw new IOException("command refused by device");
                try { send(CLSE, local, m.arg0, new byte[0]); } catch (IOException ignored) { }
                break;
            } else if (m.command == CLSE && m.arg1 == 0 && remote < 0) {
                throw new IOException("command refused by device");
            }
        }
        String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        return truncated ? text + "\n…" : text;
    }

    @Override public void close() { transport.close(); }
}
