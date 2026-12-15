package kr.pulse.power;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class Relay extends Service {
    private volatile ServerSocket server;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private long seen, expires;
    private String command = "none";

    public IBinder onBind(Intent i) { return null; }

    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("pulse", 0);
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("relay", "PC 중계", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE);
        startForeground(7, new Notification.Builder(this, "relay").setSmallIcon(R.drawable.icon)
            .setContentTitle("Pulse · PC 중계 실행 중").setContentText("탭하여 전원 상태 확인")
            .setContentIntent(open).setOngoing(true).build());
        worker.execute(this::listen);
    }

    public int onStartCommand(Intent i, int flags, int id) { return START_STICKY; }

    public void onDestroy() {
        worker.shutdownNow();
        try {
            if (server != null) server.close();
        } catch (java.io.IOException e) {
            android.util.Log.w("PulseRelay", "Failed to close listener", e);
        }
        super.onDestroy();
    }

    private void listen() {
        while (!worker.isShutdown()) {
            try (ServerSocket ss = new ServerSocket()) {
                server = ss;
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(prefs.getString("host", ""), Wire.PORT));
                while (!worker.isShutdown()) {
                    try (Socket s = ss.accept()) {
                        s.setSoTimeout(1700);
                        serve(s);
                    } catch (Exception ignored) {
                        android.util.Log.w("PulseRelay", "Request failed", ignored);
                        if (ss.isClosed()) break;
                    }
                }
            } catch (Exception e) {
                SystemClock.sleep(2000);
            }
        }
    }

    private void serve(Socket socket) throws Exception {
        String challenge = UUID.randomUUID().toString();
        Wire.send(socket, challenge);
        String[] parts = Wire.read(socket).split(" ");
        if (parts.length != 3 || !parts[0].startsWith(challenge + ":")) return;
        String key = prefs.getString("key", "");
        if (key.length() != 64 || !Wire.sign(key, parts[0] + " " + parts[1]).equals(parts[2])) return;
        String response = handle(parts[1]);
        Wire.send(socket, response + " " + Wire.sign(key, "reply " + parts[0] + " " + response));
    }

    private String handle(String action) throws Exception {
        long now = SystemClock.elapsedRealtime();
        boolean live = seen != 0 && now - seen < 14000;
        if (action.equals("pc.online")) {
            seen = now;
            prefs.edit().remove("event").apply();
            String result = now < expires ? command : "none";
            expires = 0;
            return result;
        }
        if (action.equals("pc.sleep") || action.equals("pc.shutdown")) {
            seen = expires = 0;
            prefs.edit().putLong("time", System.currentTimeMillis())
                .putString("event", action.substring(3)).commit();
            return "ok";
        }
        if (action.equals("status")) {
            if (live) return "online";
            long stamp = prefs.getLong("time", 0);
            long age = System.currentTimeMillis() - stamp;
            if (age < 0 || age > 86400000 || !prefs.contains("event")) return "unknown";
            return prefs.getString("event", "unknown") + ":" + stamp;
        }
        if (action.equals("wake")) {
            wake();
            return "sent";
        }
        if (live && now >= expires && (action.equals("sleep") || action.equals("shutdown"))) {
            command = action;
            expires = now + 8000;
            return "queued";
        }
        return "unavailable";
    }

    private void wake() throws Exception {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) continue;
            LinkProperties link = cm.getLinkProperties(n);
            if (link == null || !link.getLinkAddresses().stream().anyMatch(
                a -> a.getAddress().getHostAddress().startsWith(prefs.getString("prefix", "invalid")))) continue;
            byte[] packet = Base64.getDecoder().decode(prefs.getString("packet", ""));
            if (packet.length != 102) throw new IllegalStateException();
            try (DatagramSocket socket = new DatagramSocket()) {

                socket.setBroadcast(true);
                InetAddress target = InetAddress.getByName(prefs.getString("prefix", "") + "255");
                for (int i = 0; i < 3; i++) socket.send(new DatagramPacket(packet, packet.length, target, 9));
            }
            return;
        }
        throw new IllegalStateException();
    }
}
