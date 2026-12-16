package kr.pulse.power;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class Relay extends Service {
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();

    public IBinder onBind(Intent i) { return null; }

    public void onCreate() {
        super.onCreate();
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("relay", "PC 중계", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE);
        startForeground(7, new Notification.Builder(this, "relay").setSmallIcon(R.drawable.icon)
            .setContentTitle("Pulse · 집 중계기 실행 중").setContentText("탭하여 연결 확인")
            .setContentIntent(open).setOngoing(true).build());
        worker.scheduleWithFixedDelay(this::check, 0, 7, TimeUnit.SECONDS);
    }

    private void check() {
        SharedPreferences prefs = getSharedPreferences("pulse", 0);
        String key = prefs.getString("key", "");
        if (key.isEmpty() || !prefs.getBoolean("homeRelay", false)) return;
        try {
            InetAddress address = Cloud.wifi(this);
            if (address == null) return;
            org.json.JSONObject response = Cloud.call(key, "relay", "");
            String[] parts = response.getString("result").split(":");
            if (parts.length != 4 || !parts[0].equals("wake")) return;
            if (Math.abs(System.currentTimeMillis()/1000 - Long.parseLong(parts[1])) > 35) return;
            String expected = Wire.sign(key, "wake:" + parts[1] + ":" + parts[2]);
            if (!expected.equals(parts[3]) || parts[2].equals(prefs.getString("lastWake", ""))) return;
            if (worker.isShutdown()) return;
            Cloud.wake(key, response.getString("target"), address);
            prefs.edit().putString("lastWake", parts[2]).apply();
        } catch (Exception e) {
            android.util.Log.w("PulseRelay", "Relay unavailable: " + e.getClass().getSimpleName());
        }
    }

    public int onStartCommand(Intent i, int flags, int id) { return START_STICKY; }

    public void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
}
