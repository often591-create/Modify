package com.often591.modify;

public final class AdbHostPolicyTest {
    public static void main(String[] args) {
        String[] ok = {"192.168.1.5", "10.0.0.1", "172.16.0.9", "172.31.255.255", "169.254.1.1", " 192.168.43.1 "};
        for (String s : ok) check(AdbHostPolicy.isPrivate(s), s);
        String[] bad = {"8.8.8.8", "172.15.0.1", "172.32.0.1", "127.0.0.1", "192.169.1.1", "100.64.0.1", "192.168.1", "192.168.1.1.1",
                "192.168.01.1", "192.168.1.256", "192.168.1.-1", "example.com", "fe80::1", "", null, "192.168.1.1:5555", "0x7f.0.0.1", "１９２.168.1.1"};
        for (String s : bad) check(!AdbHostPolicy.isPrivate(s), String.valueOf(s));
        check(AdbHostPolicy.port("") == 5555 && AdbHostPolicy.port(null) == 5555, "default");
        check(AdbHostPolicy.port("5555") == 5555 && AdbHostPolicy.port("37123") == 37123 && AdbHostPolicy.port("65535") == 65535, "valid");
        for (String s : new String[]{"0", "80", "1023", "65536", "-1", "55a5", "123456", "5 5"}) check(AdbHostPolicy.port(s) == -1, s);
    }
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}
