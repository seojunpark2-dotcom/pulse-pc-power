package kr.pulse.power;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

public final class RelayBoot extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        SharedPreferences prefs = context.getSharedPreferences("pulse", 0);
        String action = intent.getAction();
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(action);
        if ((!boot && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) || !prefs.contains("key")) return;
        if (boot) PowerAlerts.start(context);
        if (!prefs.getBoolean("homeRelay", false)) return;
        try {
            context.startForegroundService(new Intent(context, Relay.class));
        } catch (IllegalStateException | SecurityException error) {
            android.util.Log.w("PulseRelay", "Open Pulse to restart the home relay", error);
        }
    }
}
