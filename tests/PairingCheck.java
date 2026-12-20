package kr.pulse.power;

public final class PairingCheck {
    public static void main(String[] args) throws Exception {
        String power = "pulse-pair:1:ICEiIyQlJicoKSorLC0uLzAxMjM0NTY3ODk6Ozw9Pj8";
        byte[] secret = Pairing.secret(power);
        String desktop = "pulse-funnel:example.tail0000.ts.net:" + "a".repeat(64);
        String key = "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";
        String combined = power + "|" + desktop + "|" + Wire.sign(key, "pulse-funnel-pair-v1:" + desktop);
        if (!java.util.Arrays.equals(secret, Pairing.secret(combined))) throw new AssertionError("Combined QR ticket");
        if (!desktop.equals(Pairing.desktopCode(combined, key))) throw new AssertionError("Combined QR desktop registration");
        if (Pairing.desktopCode(power, key) != null) throw new AssertionError("Legacy QR has no desktop registration");
        if (Pairing.desktopCode(combined.replace("example.", "other."), key) != null) {
            throw new AssertionError("Changed desktop host was accepted");
        }
        rejects(() -> Pairing.secret(power + "|" + desktop.replace(".ts.net", ".example.com")));
        String box = "ef150de34e0981d6b9f2e8c27f9b8380317358dfaae15a9f17d779594d9aa6d4a"
            + "1d88f33ed76df5068896fde67076928b74c4db513d091ea5130bc02c636f8a3";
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
