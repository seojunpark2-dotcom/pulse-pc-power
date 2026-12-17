package kr.pulse.power;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Set;
import java.util.TreeSet;
import android.net.*;
import android.net.wifi.*;

final class HomeWifi {
    private static final String LEGACY = "homeWifiSsid", NETWORKS = "homeWifiNetworks";

    static Set<String> saved(SharedPreferences prefs) {
        Set<String> result = new TreeSet<>(prefs.getStringSet(NETWORKS, java.util.Collections.emptySet()));
        String legacy = prefs.getString(LEGACY, "");
        if (!legacy.isEmpty()) result.add(legacy);
        return result;
    }

    static void save(SharedPreferences prefs, Set<String> networks) {
        prefs.edit().putStringSet(NETWORKS, networks).remove(LEGACY).apply();
    }

    static String current(Context context) {
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        return cm != null && hasWifi(cm) ? ssid(context) : null;
    }

    static boolean suppressAlerts(Context context, Set<String> homes) {
        if (homes.isEmpty()) return false;
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        if (cm != null && !hasWifi(cm)) return false;
        String network = ssid(context);
        // Android can hide the SSID in the background while Wi-Fi stays connected.
        return network == null || homes.contains(network);
    }

    private static boolean hasWifi(ConnectivityManager cm) {
        for (Network network : cm.getAllNetworks()) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
        }
        return false;
    }

    private static String ssid(Context context) {
        WifiManager wm = context.getApplicationContext().getSystemService(WifiManager.class);
        if (wm == null) return null;
        try {
            WifiInfo info = wm.getConnectionInfo();
            String ssid = info == null ? null : info.getSSID();
            return ssid == null || ssid.isEmpty() || ssid.equals(WifiManager.UNKNOWN_SSID) ? null : ssid;
        } catch (SecurityException error) {
            android.util.Log.d("PulseWifi", "Wi-Fi identity permission unavailable");
        }
        return null;
    }
}
