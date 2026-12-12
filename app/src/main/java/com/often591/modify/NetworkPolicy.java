package com.often591.modify;

/** Interprets a snapshot of Android's default-network capabilities, not a speed test. */
final class NetworkPolicy {
    enum State { UNKNOWN, NO_DEFAULT, CAPTIVE_PORTAL, LOCAL_ONLY, UNVALIDATED, VALIDATED }
    private NetworkPolicy() {}
    static State classify(boolean known, boolean present, boolean internet, boolean validated, boolean portal) {
        if (!known) return State.UNKNOWN;
        if (!present) return State.NO_DEFAULT;
        if (portal) return State.CAPTIVE_PORTAL;
        if (!internet) return State.LOCAL_ONLY;
        return validated ? State.VALIDATED : State.UNVALIDATED;
    }
}
