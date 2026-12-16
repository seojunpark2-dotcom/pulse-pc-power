package kr.pulse.power;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

final class Home {
    private static final String ALIAS = "pulse-controller";
    final String origin, token;

    Home(String address, String secret) throws Exception {
        URI uri = new URI(address.trim());
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath().isEmpty() || uri.getPath().equals("/")))
            throw new IllegalArgumentException("HTTPS origin required");
        origin = "https://" + uri.getRawAuthority();
        token = secret.trim();
        if (token.isEmpty() || token.contains("\n") || token.contains("\r")) throw new IllegalArgumentException();
    }

    private static SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS)) return (SecretKey) store.getKey(ALIAS, null);
        KeyGenerator generator = KeyGenerator.getInstance("AES","AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT
                | KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    String seal(String entity) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        cipher.updateAAD((origin + "/" + entity).getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(cipher.getIV()) + "."
            + Base64.getEncoder().encodeToString(cipher.doFinal(token.getBytes(StandardCharsets.UTF_8)));
    }

    static Home open(String origin, String entity, String saved) throws Exception {
        String[] fields = saved.split("\\.");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.getDecoder().decode(fields[0])));
        cipher.updateAAD((origin + "/" + entity).getBytes(StandardCharsets.UTF_8));
        return new Home(origin, new String(cipher.doFinal(Base64.getDecoder().decode(fields[1])), StandardCharsets.UTF_8));
    }

    private String request(String path, String body) throws Exception {
        HttpsURLConnection conn = (HttpsURLConnection)new URL(origin + "/api/" + path).openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(7000);
            conn.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type","application/json");
                conn.setDoOutput(true);
                try (OutputStream stream = conn.getOutputStream()) {
                    stream.write(body.getBytes(StandardCharsets.UTF_8));
                }
            }
            if (conn.getResponseCode() != 200) throw new IOException();
            try (Reader reader = new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)) {
                StringBuilder text = new StringBuilder();
                char[] buffer = new char[8192];
                int count;
                while ((count = reader.read(buffer)) != -1) {
                    if (text.length() + count > 4000000) throw new IOException("Response too large");
                    text.append(buffer,0,count);
                }
                return text.toString();
            }
        } finally { conn.disconnect(); }
    }

    Map<String,String> switches() throws Exception {
        JSONArray states = new JSONArray(request("states", null));
        Map<String,String> items = new LinkedHashMap<>();
        for (int i=0; i<states.length(); i++) {
            JSONObject state = states.getJSONObject(i);
            String id = state.optString("entity_id");
            if (!id.matches("switch\\.[a-z0-9_]+")) continue;
            JSONObject attrs = state.optJSONObject("attributes");
            items.put(id, attrs == null ? id : attrs.optString("friendly_name", id));
        }
        return items;
    }

    String control(String entity, String operation) throws Exception {
        if (!entity.matches("switch\\.[a-z0-9_]+")) throw new IllegalArgumentException();
        if (operation.equals("status"))
            return new JSONObject(request("states/" + entity, null)).getString("state");
        if (!operation.equals("turn_on") && !operation.equals("turn_off")) throw new IllegalArgumentException();
        request("services/switch/" + operation, new JSONObject().put("entity_id",entity).toString());
        return "accepted";
    }
}
