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
        if (text == null) throw new IllegalArgumentException("Invalid Pulse QR");
        int separator = text.indexOf('|');
        String power = separator < 0 ? text : text.substring(0, separator);
        if (!power.matches("pulse-pair:1:[A-Za-z0-9_-]{43}")
                || (separator >= 0 && desktopPart(text) == null)) {
            throw new IllegalArgumentException("Invalid Pulse QR");
        }
        return Base64.getUrlDecoder().decode(power.substring(PREFIX.length()));
    }

    private static String desktopPart(String text) {
        int separator = text.indexOf('|');
        if (separator < 0) return null;
        int tag = text.indexOf('|', separator + 1);
        if (tag < 0) return null;
        String code = text.substring(separator + 1, tag);
        return validDesktopCode(code) && text.substring(tag + 1).matches("[A-Za-z0-9+/]{43}=") ? code : null;
    }

    static String desktopCode(String text, String key) throws Exception {
        String code = desktopPart(text);
        if (code == null) return null;
        String expected = Wire.sign(key, "pulse-funnel-pair-v1:" + code);
        byte[] a = expected.getBytes(StandardCharsets.US_ASCII);
        byte[] b = text.substring(text.lastIndexOf('|') + 1).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(a, b) ? code : null;
    }

    static boolean validDesktopCode(String code) {
        return code != null && code.matches("pulse-funnel:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.ts\\.net:[0-9a-f]{64}");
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
