package kr.pulse.power;

import android.app.*;
import android.content.*;
import android.os.*;
import java.util.concurrent.*;

public class Relay extends Service {
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();

    private PowerManager.WakeLock wakeLock;

    public IBinder onBind(Intent i) { return null; }

    public void onCreate() {
        super.onCreate();
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("relay", "PC 중계", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE);
        startForeground(7, new Notification.Builder(this, "relay").setSmallIcon(R.drawable.icon)
            .setContentTitle("Pulse · 집 중계기 실행 중").setContentText("탭하여 연결 확인")
            .setContentIntent(open).setOngoing(true).build());
        PowerManager power = getSystemService(PowerManager.class);
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Pulse:HomeRelay");
        wakeLock.acquire();
        worker.scheduleWithFixedDelay(this::check, 0, 3, TimeUnit.SECONDS);
    }

    private void check() {
        SharedPreferences prefs = getSharedPreferences("pulse", 0);
        String key = prefs.getString("key", "");
        if (key.isEmpty() || !prefs.getBoolean("homeRelay", false)) return;
        try {
            Cloud.Wifi wifi = Cloud.wifi(this);
            if (wifi == null) return;
            org.json.JSONObject response = Cloud.call(key, "relay", "");
            String[] parts = response.getString("result").split(":");
            if (parts.length != 4 || !parts[0].equals("wake")) return;
            if (Math.abs(System.currentTimeMillis()/1000 - Long.parseLong(parts[1])) > 35) return;
            String expected = Wire.sign(key, "wake:" + parts[1] + ":" + parts[2]);
            if (!expected.equals(parts[3]) || parts[2].equals(prefs.getString("lastWake", ""))) return;
            if (worker.isShutdown()) return;
            Cloud.wake(key, response.getString("target"), wifi);
            prefs.edit().putString("lastWake", parts[2]).apply();
        } catch (Exception e) {
            android.util.Log.w("PulseRelay", "Relay unavailable: " + e.getClass().getSimpleName());
        }
    }

    public int onStartCommand(Intent i, int flags, int id) {
        SharedPreferences prefs = getSharedPreferences("pulse", 0);
        if (prefs.getBoolean("homeRelay", false) && prefs.contains("key")) return START_STICKY;
        stopSelf(id);
        return START_NOT_STICKY;
    }

    public void onDestroy() {
        worker.shutdownNow();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }
}
