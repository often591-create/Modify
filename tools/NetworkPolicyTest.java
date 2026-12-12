package com.often591.modify;

public final class NetworkPolicyTest {
    public static void main(String[] args) {
        int cases = 0;
        for (int mask = 0; mask < 32; mask++) {
            boolean known = (mask & 1) != 0, present = (mask & 2) != 0;
            boolean internet = (mask & 4) != 0, validated = (mask & 8) != 0, portal = (mask & 16) != 0;
            NetworkPolicy.State expected = !known ? NetworkPolicy.State.UNKNOWN
                    : !present ? NetworkPolicy.State.NO_DEFAULT
                    : portal ? NetworkPolicy.State.CAPTIVE_PORTAL
                    : !internet ? NetworkPolicy.State.LOCAL_ONLY
                    : validated ? NetworkPolicy.State.VALIDATED : NetworkPolicy.State.UNVALIDATED;
            if (NetworkPolicy.classify(known, present, internet, validated, portal) != expected)
                throw new AssertionError("Unexpected state for mask " + mask);
            cases++;
        }
        System.out.println("NetworkPolicy: " + cases + " combinations passed");
    }
}
