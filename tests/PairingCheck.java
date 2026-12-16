package kr.pulse.power;

public final class PairingCheck {
    public static void main(String[] args) throws Exception {
        byte[] secret = Pairing.secret("pulse-pair:1:ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8");
        String box = "ef150de34e0981d6b9f2e8c27f9b8380317358dfaae15a9f17d779594d9aa6d4a"
            + "1d88f33ed76df5068896fde67076928b74c4db513d091ea5130bc02c636f8a3";
        String key = "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
        if (!key.equals(Pairing.unseal(secret, box))) throw new AssertionError("Windows QR round trip");
        rejects(() -> Pairing.unseal(secret, "f" + box.substring(1)));
        secret[0] ^= 1;
        rejects(() -> Pairing.unseal(secret, box));
        rejects(() -> Pairing.secret("https://example.com/"));
    }

    private static void rejects(Check check) throws Exception {
        try {
            check.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Accepted invalid invitation");
    }

    private interface Check { void run() throws Exception; }
}
