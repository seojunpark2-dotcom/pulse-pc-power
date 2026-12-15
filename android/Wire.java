package kr.pulse.power;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class Wire {
    static final int PORT = 38761;
    static String sign(String key, String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.US_ASCII), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(data.getBytes(StandardCharsets.US_ASCII)));
    }

    static String read(Socket socket) throws IOException {
        InputStream input = socket.getInputStream();
        StringBuilder text = new StringBuilder();
        while (text.length() < 256) {
            int c = input.read();
            if (c == 10) return text.toString();
            if (c < 32 || c > 126) throw new IOException();
            text.append((char)c);
        }
        throw new IOException();
    }

    static void send(Socket socket, String line) throws IOException {
        socket.getOutputStream().write((line + "\n").getBytes(StandardCharsets.US_ASCII));
    }

    static String request(String host, String key, String action) throws Exception {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, PORT), 2000);
            socket.setSoTimeout(2500);
            String nonce = read(socket) + ":" + UUID.randomUUID();
            send(socket, nonce + " " + action + " " + sign(key, nonce + " " + action));
            String[] result = read(socket).split(" ");
            if (result.length != 2 || !sign(key, "reply " + nonce + " " + result[0]).equals(result[1]))
                throw new IOException();
            return result[0];
        }
    }
}
