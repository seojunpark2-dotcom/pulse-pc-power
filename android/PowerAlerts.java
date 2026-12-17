package kr.pulse.power;

import android.app.*;
import android.content.*;
import android.os.*;
import java.io.IOException;
import java.util.concurrent.*;
import org.json.*;

public final class PowerAlerts extends Service {
    static final String ENABLED = "powerAlerts", CURSOR = "powerAlertCursor", SINCE = "powerAlertSince";
    static final String WAKE_AT = "powerAlertWakeAt";
    private static final String EVENTS = "pc_power_events", MONITOR = "pc_power_monitor";
    private static final String EVENT_TAG = "pulse-power:";
    private static final int MONITOR_ID = 8, EVENT_ID = 9;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private NotificationManager manager;
    private PendingIntent open;

    static void createChannels(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(EVENTS, "PC 켜짐 · 절전 해제", NotificationManager.IMPORTANCE_DEFAULT));
        manager.createNotificationChannel(new NotificationChannel(MONITOR, "PC 전원 알림 백그라운드 서비스", NotificationManager.IMPORTANCE_LOW));
    }

    static boolean permitted(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(EVENTS);
        return manager.areNotificationsEnabled() && channel != null
            && channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    static void start(Context context) {
        SharedPreferences store = context.getSharedPreferences("pulse", 0);
        if (!store.contains("key") || !store.getBoolean(ENABLED, false)) return;
        createChannels(context);
        if (!permitted(context)) return;
        try {
            context.startForegroundService(new Intent(context, PowerAlerts.class));
        } catch (IllegalStateException | SecurityException error) {
            android.util.Log.w("PulseAlerts", "Open Pulse to restart power alerts");
        }
    }

    static void clearEvents(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        for (android.service.notification.StatusBarNotification entry : manager.getActiveNotifications()) {
            if (entry.getTag() != null && entry.getTag().startsWith(EVENT_TAG))
                manager.cancel(entry.getTag(), entry.getId());
        }
    }

    static JSONObject fetch(String key, Long cursor) throws Exception {
        JSONObject response = Cloud.request("pulse_power_events", new JSONObject()
            .put("token", Wire.sign(key, "pulse-v2")).put("after_event", cursor == null ? JSONObject.NULL : cursor));
        if (!"ok".equals(response.optString("result"))) throw new IOException("Power feed unavailable");
        return response;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("pulse", 0);
        manager = getSystemService(NotificationManager.class);
        createChannels(this);
        open = PendingIntent.getActivity(this, 8, new Intent(this, Main.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        startForeground(MONITOR_ID, new Notification.Builder(this, MONITOR)
            .setSmallIcon(R.drawable.notification_power).setContentTitle("Pulse · PC 전원 알림 켜짐")
            .setContentIntent(open).setOngoing(true).build());
        worker.execute(this::poll);
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (!prefs.getBoolean(ENABLED, false) || !prefs.contains("key") || !permitted(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void check() {
        if (!prefs.getBoolean(ENABLED, false) || !permitted(this)) return;
        String key = prefs.getString("key", "");
        if (key.isEmpty()) return;
        long cursor = prefs.getLong(CURSOR, 0), since = prefs.getLong(SINCE, 0);
        try {
            JSONArray events = fetch(key, cursor).getJSONArray("events");
            handler.post(() -> deliver(key, since, events));
        } catch (Exception error) {
            // Keep the cursor so the feed resumes after a network outage.
            android.util.Log.w("PulseAlerts", "Power event check failed: " + error.getClass().getSimpleName());
        }
    }

    private void poll() {
        check();
        long wakeAt = prefs.getLong(WAKE_AT, 0);
        long age = System.currentTimeMillis() - wakeAt;
        int delay = wakeAt > 0 && age >= 0 && age <= PowerState.WAKE_SETTLE_MS ? 1 : 5;
        try {
            worker.schedule(this::poll, delay, TimeUnit.SECONDS);
        } catch (RejectedExecutionException error) {
            if (!worker.isShutdown()) throw error;
        }
    }

    private void deliver(String key, long since, JSONArray events) {
        if (worker.isShutdown() || !prefs.getBoolean(ENABLED, false) || !permitted(this)
                || !key.equals(prefs.getString("key", "")) || since != prefs.getLong(SINCE, 0)) return;
        boolean suppressAlerts = HomeWifi.suppressAlerts(this, HomeWifi.saved(prefs));
        long cursor = prefs.getLong(CURSOR, 0);
        long wakeAt = prefs.getLong(WAKE_AT, 0);
        SharedPreferences.Editor update = prefs.edit();
        for (int i = 0; i < events.length(); i++) {
            JSONObject event = events.optJSONObject(i);
            if (event == null || event.optLong("id", 0) <= cursor) continue;
            cursor = event.optLong("id");
            long eventAt = event.optLong("at");
            if (eventAt <= 0 || eventAt < since - PowerState.EVENT_CLOCK_TOLERANCE_MS) continue;
            String kind = event.optString("kind");
            if (!"boot".equals(kind) && !"resume".equals(kind)) continue;
            if (PowerState.matchesWake(wakeAt, eventAt)) {
                update.remove(WAKE_AT);
                wakeAt = 0;
            }
            if (suppressAlerts) continue;
            String title = "boot".equals(kind) ? "PC가 켜졌어요" : "PC 절전이 해제됐어요";
            manager.notify(EVENT_TAG + cursor, EVENT_ID, new Notification.Builder(this, EVENTS)
                .setSmallIcon(R.drawable.notification_power).setContentTitle(title).setContentIntent(open)
                .setWhen(eventAt).setShowWhen(true).setOnlyAlertOnce(true).setAutoCancel(true).build());
        }
        update.putLong(CURSOR, cursor).apply();
    }

    @Override public void onDestroy() {
        worker.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
