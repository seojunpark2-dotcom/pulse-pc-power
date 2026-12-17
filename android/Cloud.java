package kr.pulse.power;

import android.content.Context;
import android.net.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

final class Cloud {
    private static final String URL_RPC = "https://jtqnaiegfrahylubqqix.supabase.co/rest/v1/rpc/";
    private static final String API = "sb_publishable_3K9NJuCd4RFEvvMhpsNUkA_64JgA9VX";

    static String key(String code) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.US_ASCII));
        StringBuilder hex = new StringBuilder();
        for (byte b : hash) hex.append(String.format(Locale.ROOT, "%02x", b & 255));
        return hex.toString();
    }

    static JSONObject call(String key, String op, String payload) throws Exception {
        return request("pulse", new JSONObject().put("token", Wire.sign(key, "pulse-v2"))
            .put("op", op).put("payload", payload));
    }

    static JSONObject request(String function, JSONObject data) throws Exception {
        HttpsURLConnection connection = (HttpsURLConnection)new URL(URL_RPC + function).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(5000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("apikey", API);
            connection.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = connection.getOutputStream()) {
                out.write(data.toString().getBytes(StandardCharsets.UTF_8));
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(connection.getInputStream()))) {
                return new JSONObject(reader.readLine());
            }
        } finally { connection.disconnect(); }
    }

    static String send(String key, String action) throws Exception {
        String nonce = UUID.randomUUID().toString().replace("-", "").substring(0,16);
        String message = action + ":" + System.currentTimeMillis()/1000 + ":" + nonce;
        return call(key, "send", message + ":" + Wire.sign(key, message)).getString("result");
    }

    static final class Wifi {
        final Network network;
        final InetAddress broadcast;

        Wifi(Network network, InetAddress broadcast) {
            this.network = network;
            this.broadcast = broadcast;
        }
    }

    static Wifi wifi(Context context) throws Exception {
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        for (Network network : cm.getAllNetworks()) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) continue;
            LinkProperties props = cm.getLinkProperties(network);
            if (props == null) continue;
            for (LinkAddress address : props.getLinkAddresses()) {
                if (!(address.getAddress() instanceof Inet4Address) || address.getPrefixLength() > 30) continue;
                byte[] broadcast = address.getAddress().getAddress();
                for (int i = address.getPrefixLength(); i < 32; i++)
                    broadcast[i/8] |= 1 << (7 - i%8);
                return new Wifi(network, InetAddress.getByAddress(broadcast));
            }
        }
        return null;
    }

    static void wake(String key, String target, Wifi wifi) throws Exception {
        if (!target.matches("[0-9a-f]{12}")) throw new IOException();
        byte[] mask = Base64.getDecoder().decode(Wire.sign(key, "mac"));
        byte[] packet = new byte[102];
        Arrays.fill(packet, 0, 6, (byte)255);
        for (int i = 0; i < 6; i++) {
            int value = Integer.parseInt(target.substring(i*2, i*2+2), 16) ^ mask[i];
            for (int j = 1; j <= 16; j++) packet[j*6+i] = (byte)value;
        }
        try (DatagramSocket socket = new DatagramSocket()) {
            wifi.network.bindSocket(socket);
            socket.setBroadcast(true);
            InetAddress limited = InetAddress.getByAddress(new byte[]{-1, -1, -1, -1});
            IOException failure = null;
            boolean sent = false;
            for (InetAddress destination : new LinkedHashSet<>(Arrays.asList(wifi.broadcast, limited))) {
                try {
                    for (int i = 0; i < 3; i++) {
                        socket.send(new DatagramPacket(packet, packet.length, destination, 9));
                        sent = true;
                    }
                } catch (IOException error) {
                    failure = error;
                }
            }
            if (!sent && failure != null) throw failure;
        }
    }
}
