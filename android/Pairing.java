package kr.pulse.power;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONObject;

final class Pairing {
    private static final String PREFIX = "pulse-pair:1:";

    static byte[] secret(String text) {
        if (text == null || !text.matches("pulse-pair:1:[A-Za-z0-9_-]{43}")) {
            throw new IllegalArgumentException("Invalid Pulse QR");
        }
        return Base64.getUrlDecoder().decode(text.substring(PREFIX.length()));
    }

    static String claim(byte[] secret) throws Exception {
        String ticket = hex(MessageDigest.getInstance("SHA-256").digest(secret));
        JSONObject response = Cloud.request("pulse_pair_claim", new JSONObject().put("ticket", ticket));
        if (response.isNull("sealed_key")) return null;
        return unseal(secret, response.getString("sealed_key"));
    }

    static String unseal(byte[] secret, String box) throws Exception {
        if (!box.matches("[0-9a-f]{128}")) throw new IllegalArgumentException("Invalid invitation");
        byte[] sealed = new byte[64];
        for (int i = 0; i < sealed.length; i++) {
            sealed[i] = (byte) Integer.parseInt(box.substring(i * 2, i * 2 + 2), 16);
        }
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        mac.update("pulse-pair-tag-v1:".getBytes(StandardCharsets.US_ASCII));
        mac.update(sealed, 0, 32);
        if (!MessageDigest.isEqual(mac.doFinal(), Arrays.copyOfRange(sealed, 32, 64))) {
            throw new IllegalArgumentException("Invalid invitation signature");
        }
        byte[] key = mac.doFinal("pulse-pair-mask-v1".getBytes(StandardCharsets.US_ASCII));
        for (int i = 0; i < key.length; i++) key[i] ^= sealed[i];
        return hex(key);
    }

    private static String hex(byte[] bytes) {
        StringBuilder text = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) text.append(Character.forDigit((b >>> 4) & 15, 16))
                                  .append(Character.forDigit(b & 15, 16));
        return text.toString();
    }
}
