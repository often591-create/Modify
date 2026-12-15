package com.often591.modify;

/** Maps a Wi-Fi signal strength in dBm to a 0 (excellent) … 4 (very poor) level. */
final class SignalLevel {
    private SignalLevel() { }
    static int of(int rssi) {
        if (rssi >= -50) return 0;
        if (rssi >= -60) return 1;
        if (rssi >= -70) return 2;
        if (rssi >= -80) return 3;
        return 4;
    }
}
