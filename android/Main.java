package kr.pulse.power;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.concurrent.*;

public class Main extends Activity {
    private SharedPreferences prefs;
    private static final int SCAN_PHONE = 21;
    private static final int ALLOW_POWER_ALERTS = 22, ALLOW_HOME_WIFI = 23;
    private static final int BACKGROUND = 0xff101722, SURFACE = 0xff1a2533;
    private static final int TEXT = 0xfff1f5fa, SECONDARY = 0xffa9b8ca, MINT = 0xff72e5bc;
    private static final String ROUTER_WAKE_URL = "routerWakeUrl";
    private static final String ROUTER_WAKE_OPENED = "routerWakeOpened";
    private static final String RELAY_WAKE_ONLY = "relayWakeOnly";
    private static final ExecutorService pairingIo = Executors.newSingleThreadExecutor();
    private TextView status, feedback, relayStatus, settingsFeedback;
    private Button sleep;
    private PowerButton power;
    private Switch alerts;
    private boolean settingsOpen, relayOnline, alertSetup;
    private boolean relayKnown;
    private final PowerState pcState = new PowerState();
    private TextView requestStatus;
    private String lastRequest = "";
    private String feedbackText = "";
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout panel;
    private boolean pending;
    private boolean refreshing, resumed;
    private int commandVersion;
    private final SharedPreferences.OnSharedPreferenceChangeListener pairListener = (store, name) -> {
        if ("key".equals(name) && store.contains("key") && !isDestroyed()) recreate();
    };
    private int dp(int x) { return Math.round(x * getResources().getDisplayMetrics().density); }

    private TextView label(String text, int size, int color) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setPadding(0, dp(12), 0, dp(12));
        panel.addView(v);
        return v;
    }

    private Button button(String title, int bg, int fg, Runnable action) {
        Button b = new Button(this);
        b.setText(title);
        b.setTextSize(16);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setOnClickListener(v -> action.run());
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x25ffffff), shape(bg, 16), null));
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, dp(54));
        layout.topMargin = dp(12);
        panel.addView(b, layout);
        return b;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        prefs = getSharedPreferences("pulse", 0);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        getWindow().getDecorView().setSystemUiVisibility(0);
        PowerAlerts.createChannels(this);
        if (!prefs.contains("key")) {
            page();
            setup();
            prefs.registerOnSharedPreferenceChangeListener(pairListener);
            if (prefs.contains("key")) handler.post(() -> pairListener.onSharedPreferenceChanged(prefs, "key"));
            return;
        }
        showControls();
        if (prefs.getBoolean("homeRelay", false)) startForegroundService(new Intent(this, Relay.class));
    }

    private void page() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BACKGROUND);
        scroll.setFillViewport(true);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            if (Build.VERSION.SDK_INT < 35) top = bottom = 0;
            scroll.setPadding(dp(24) + (Build.VERSION.SDK_INT >= 35 ? insets.getSystemWindowInsetLeft() : 0),
                dp(20) + top, dp(24) + (Build.VERSION.SDK_INT >= 35 ? insets.getSystemWindowInsetRight() : 0),
                dp(24) + bottom);
            return insets;
        });
        scroll.addView(panel);
        setContentView(scroll);
        scroll.requestApplyInsets();
    }

    private void header(String title, String action, Runnable click) {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = new TextView(this);
        name.setText(title);
        name.setTextColor(TEXT);
        name.setTextSize(28);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        Button navigate = new Button(this);
        navigate.setText(action);
        navigate.setAllCaps(false);
        navigate.setTextColor(TEXT);
        navigate.setBackground(new RippleDrawable(ColorStateList.valueOf(0x25ffffff), shape(SURFACE, 14), null));
        navigate.setOnClickListener(v -> click.run());
        header.addView(navigate, new LinearLayout.LayoutParams(dp(76), dp(48)));
        panel.addView(header);
    }

    private void showControls() {
        settingsOpen = false;
        page();
        header("내 PC", "설정", this::showSettings);
        status = label("", 17, SECONDARY);
        status.setGravity(Gravity.CENTER);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams statusLayout = (LinearLayout.LayoutParams) status.getLayoutParams();
        statusLayout.topMargin = dp(38);
        power = new PowerButton();
        power.setOnClickListener(v -> powerAction());
        LinearLayout.LayoutParams powerLayout = new LinearLayout.LayoutParams(dp(184), dp(184));
        powerLayout.gravity = Gravity.CENTER_HORIZONTAL;
        powerLayout.topMargin = dp(16);
        powerLayout.bottomMargin = dp(28);
        panel.addView(power, powerLayout);
        sleep = button("절전 모드 진입", SURFACE, TEXT, () -> command("sleep"));
        requestStatus = label(lastRequest, 15, SECONDARY);
        requestStatus.setGravity(Gravity.CENTER);
        requestStatus.setVisibility(lastRequest.isEmpty() ? View.GONE : View.VISIBLE);
        feedback = label("", 14, 0xffffbead);
        feedback.setGravity(Gravity.CENTER);
        setFeedback(feedbackText);
        renderPowerState();
    }

    private void showSettings() {
        settingsOpen = true;
        page();
        header("설정", "돌아가기", this::showControls);
        label("알림", 15, SECONDARY);
        alerts = new Switch(this);
        alerts.setText("PC 켜짐 · 절전 해제");
        alerts.setTextSize(16);
        alerts.setTextColor(TEXT);
        alerts.setPadding(dp(16), 0, dp(16), 0);
        alerts.setBackground(shape(SURFACE, 16));
        panel.addView(alerts, new LinearLayout.LayoutParams(-1, dp(60)));
        bindAlertSwitch();
        button("시스템 알림 설정", SURFACE, TEXT, () -> startActivity(
            new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())));
        settingsFeedback = label("", 14, SECONDARY);
        java.util.Set<String> homes = HomeWifi.saved(prefs);
        label("집 Wi-Fi", 15, SECONDARY);
        button("현재 Wi-Fi 추가", SURFACE, TEXT, this::registerHomeWifi);
        for (String home : homes) {
            String name = home.length() >= 2 && home.startsWith("\"") && home.endsWith("\"")
                ? home.substring(1, home.length() - 1) : home;
            button(name + " · 삭제", SURFACE, TEXT, () ->
                new AlertDialog.Builder(this).setTitle(name + " 삭제")
                    .setNegativeButton("취소", null)
                    .setPositiveButton("삭제", (dialog, which) -> {
                        java.util.Set<String> updated = HomeWifi.saved(prefs);
                        updated.remove(home);
                        HomeWifi.save(prefs, updated);
                        showSettings();
                    }).show());
        }
        if (!homes.isEmpty()) {
            if (checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    != PackageManager.PERMISSION_GRANTED) {
                label("앱을 닫아도 집 Wi-Fi를 확인하려면 위치 권한을 항상 허용으로 설정해 주세요.", 14, SECONDARY);
                button("위치 권한 설정", SURFACE, TEXT, () -> startActivity(
                    new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + getPackageName()))));
            }
        }
        label("연결", 15, SECONDARY);
        relayStatus = label("", 15, SECONDARY);
        renderRelay();
        Switch relayWake = new Switch(this);
        relayWake.setText("집 중계기로만 깨우기");
        relayWake.setTextColor(TEXT);
        relayWake.setTextSize(16);
        relayWake.setPadding(dp(16), 0, dp(16), 0);
        relayWake.setBackground(shape(SURFACE, 16));
        relayWake.setChecked(prefs.getBoolean(RELAY_WAKE_ONLY, false));
        relayWake.setOnCheckedChangeListener((view, checked) ->
            prefs.edit().putBoolean(RELAY_WAKE_ONLY, checked).apply());
        panel.addView(relayWake, new LinearLayout.LayoutParams(-1, dp(60)));
        button(prefs.contains(ROUTER_WAKE_URL) ? "공유기 깨우기 주소 수정" : "공유기 깨우기 주소 등록",
            SURFACE, TEXT, this::editRouterWake);
        if (prefs.contains(ROUTER_WAKE_URL)) {
            button("기존 WOL 탭으로 돌아가기", SURFACE, TEXT, () -> {
                if (!openRouterWake(prefs.getString(ROUTER_WAKE_URL, ""), true))
                    settingsFeedback.setText("WOL 페이지를 열 수 없어요.");
            });
            button("WOL 페이지 새로 열기", SURFACE, TEXT, () -> {
                if (!openRouterWake(prefs.getString(ROUTER_WAKE_URL, ""), false))
                    settingsFeedback.setText("WOL 페이지를 열 수 없어요.");
            });
        }
        button(prefs.getBoolean("homeRelay", false) ? "집 중계기 끄기" : "이 기기를 집 중계기로 사용",
            SURFACE, TEXT, () -> {
            if (prefs.getBoolean("homeRelay", false)) {
                stopService(new Intent(this, Relay.class));
                prefs.edit().putBoolean("homeRelay", false).apply();
                showSettings();
            } else {
                new AlertDialog.Builder(this).setTitle("집에 둘 기기인가요?")
                    .setMessage("공기계를 PC와 같은 공유기의 Wi-Fi에 연결해 두세요. 조작할 휴대폰에서 집 중계기 온라인이 표시되면 전원 버튼으로 PC를 깨울 수 있어요.")
                    .setNegativeButton("취소", null).setPositiveButton("사용", (d,i) -> {
                        prefs.edit().putBoolean("homeRelay", true).apply();
                        startForegroundService(new Intent(this, Relay.class));
                        showSettings();
                    }).show();
            }
        });
        button("PC 연결 해제", SURFACE, 0xffffbead, this::disconnect);
        if (!alertSetup && prefs.getBoolean(PowerAlerts.ENABLED, false) && !PowerAlerts.permitted(this))
            settingsFeedback.setText("시스템 알림 설정에서 PC 전원 알림을 허용해 주세요.");
    }

    @Override public void onBackPressed() {
        if (settingsOpen) showControls();
        else super.onBackPressed();
    }

    private void editRouterWake() {
        EditText address = new EditText(this);
        address.setSingleLine();
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT
            | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("https://");
        address.setText(prefs.getString(ROUTER_WAKE_URL, ""));
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("공유기 WOL 주소")
            .setMessage("공유기의 WOL 전용 외부 접속 주소를 입력하세요. HTTP 주소에서는 로그인 정보가 암호화되지 않습니다.")
            .setView(address)
            .setNegativeButton("취소", null)
            .setNeutralButton("삭제", (d, i) -> {
                prefs.edit().remove(ROUTER_WAKE_URL).remove(ROUTER_WAKE_OPENED).apply();
                showSettings();
            })
            .setPositiveButton("저장", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String url = address.getText().toString().trim();
            if (!RouterWake.valid(url)) {
                address.setError("로그인 정보 없이 http:// 또는 https:// 주소를 입력하세요.");
                return;
            }
            SharedPreferences.Editor edit = prefs.edit().putString(ROUTER_WAKE_URL, url);
            if (!url.equals(prefs.getString(ROUTER_WAKE_URL, ""))) edit.putString(ROUTER_WAKE_OPENED, "");
            edit.apply();
            dialog.dismiss();
            showSettings();
        });
    }

    private boolean openRouterWake(String url, boolean reuseBrowser) {
        if (!RouterWake.valid(url)) return false;
        Intent page = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE);
        if (reuseBrowser && url.equals(prefs.getString(ROUTER_WAKE_OPENED, url))) {
            android.content.pm.ResolveInfo target = getPackageManager()
                .resolveActivity(page, PackageManager.MATCH_DEFAULT_ONLY);
            if (target != null && target.activityInfo != null) {
                Intent resume = getPackageManager().getLaunchIntentForPackage(target.activityInfo.packageName);
                if (resume != null) {
                    try {
                        startActivity(resume);
                        return true;
                    } catch (ActivityNotFoundException | SecurityException ignored) {
                        // The browser may have been removed or disabled.
                    }
                }
            }
        }
        try {
            startActivity(page);
            prefs.edit().putString(ROUTER_WAKE_OPENED, url).apply();
            return true;
        } catch (ActivityNotFoundException | SecurityException ignored) {
            return false;
        }
    }

    private void powerAction() {
        if (pcState.visible() != PowerState.Mode.ONLINE) {
            command("wake");
            return;
        }
        new AlertDialog.Builder(this).setTitle("PC를 종료할까요?")
            .setMessage("PC가 잠겨 있으면 실행 중인 프로그램이 강제로 닫힐 수 있어요. 먼저 작업을 저장해 주세요.")
            .setNegativeButton("취소", null)
            .setPositiveButton("종료", (d,i) -> command("shutdown")).show();
    }

    private void disconnect() {
        new AlertDialog.Builder(this).setTitle("이 기기에서 연결을 해제할까요?")
            .setMessage("다시 연결하려면 PC에서 QR을 새로 발급받으세요.")
            .setNegativeButton("취소", null).setPositiveButton("연결 해제", (d,i) -> {
                stopService(new Intent(this, Relay.class));
                stopService(new Intent(this, PowerAlerts.class));
                PowerAlerts.clearEvents(this);
                prefs.edit().clear().commit();
                recreate();
            }).show();
    }

    private void setup() {
        label("내 PC 연결", 32, Color.WHITE).setTypeface(Typeface.DEFAULT_BOLD);
        label("Windows에서 Pulse.cmd를 실행하고 화면의 QR을 스캔하세요. 기기마다 QR을 새로 발급합니다.", 17, 0xffc4d7ec);
        button("PC 연결 · QR 스캔", 0xff65f5c7, 0xff082522, () -> scan(SCAN_PHONE));
        feedback = label("", 15, 0xffb2c7de);
    }

    private void scan(int role) {
        if (!pending) startActivityForResult(new Intent(this, Scan.class), role);
    }

    @Override protected void onActivityResult(int role, int result, Intent data) {
        super.onActivityResult(role, result, data);
        if (result != RESULT_OK || data == null || pending || role != SCAN_PHONE) return;
        byte[] invite;
        try {
            invite = Pairing.secret(data.getStringExtra("qr"));
        } catch (IllegalArgumentException error) {
            feedback.setText("Windows용 Pulse에서 표시한 QR을 스캔하세요.");
            return;
        }
        pending = true;
        feedback.setText("QR 연결 확인 중…");
        pairingIo.execute(() -> {
            String error = "QR이 만료됐거나 이미 사용됐어요. PC에서 새 QR을 열어 주세요.";
            try {
                String key = Pairing.claim(invite);
                if (key != null) {
                    paired(key);
                    return;
                }
            } catch (Exception e) {
                error = "QR 연결에 실패했어요. 인터넷을 확인하고 PC에서 새 QR을 발급하세요.";
            }
            String message = error;
            runOnUiThread(() -> {
                pending = false;
                if (!isDestroyed()) feedback.setText(message);
            });
        });
    }

    private void paired(String key) {
        synchronized (prefs) {
            if (prefs.contains("key")) return;
            prefs.edit().putString("key", key).putBoolean("homeRelay", false).apply();
        }
    }

    private void registerHomeWifi() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION}, ALLOW_HOME_WIFI);
            return;
        }
        saveHomeWifi();
    }

    private void saveHomeWifi() {
        String network = HomeWifi.current(this);
        if (network == null) {
            settingsFeedback.setText("집 Wi-Fi에 연결하고 위치 서비스와 정확한 위치 권한을 켜 주세요.");
            return;
        }
        java.util.Set<String> homes = HomeWifi.saved(prefs);
        homes.add(network);
        HomeWifi.save(prefs, homes);
        showSettings();
    }

    private void bindAlertSwitch() {
        alerts.setOnCheckedChangeListener(null);
        alerts.setChecked(prefs.getBoolean(PowerAlerts.ENABLED, false));
        alerts.setEnabled(!alertSetup);
        alerts.setOnCheckedChangeListener((button, checked) -> {
            if (checked) {
                bindAlertSwitch();
                enableAlerts();
            } else {
                prefs.edit().remove(PowerAlerts.ENABLED).remove(PowerAlerts.CURSOR).remove(PowerAlerts.SINCE)
                    .remove(PowerAlerts.WAKE_AT).apply();
                stopService(new Intent(this, PowerAlerts.class));
                PowerAlerts.clearEvents(this);
                settingsFeedback.setText("");
            }
        });
    }

    private void enableAlerts() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, ALLOW_POWER_ALERTS);
            return;
        }
        if (!PowerAlerts.permitted(this)) {
            settingsFeedback.setText("시스템 알림 설정에서 PC 전원 알림을 허용해 주세요.");
            return;
        }
        alertSetup = true;
        bindAlertSwitch();
        String key = prefs.getString("key", "");
        io.execute(() -> {
            long cursor = -1;
            long since = 0;
            try {
                org.json.JSONObject response = PowerAlerts.fetch(key, null);
                cursor = response.getLong("cursor");
                since = response.getLong("since");
            } catch (Exception ignored) {
                // The app can still control the PC on a server without the alerts migration.
            }
            long startCursor = cursor, startTime = since;
            runOnUiThread(() -> {
                if (isDestroyed() || !key.equals(prefs.getString("key", ""))) return;
                alertSetup = false;
                if (startCursor >= 0 && PowerAlerts.permitted(this)) {
                    prefs.edit().putBoolean(PowerAlerts.ENABLED, true).putLong(PowerAlerts.CURSOR, startCursor)
                        .putLong(PowerAlerts.SINCE, startTime).apply();
                    if (hasWindowFocus()) PowerAlerts.start(this);
                    if (settingsOpen) settingsFeedback.setText("");
                } else if (settingsOpen) {
                    settingsFeedback.setText("알림을 켤 수 없어요. 알림 권한과 서버 연결을 확인해 주세요.");
                }
                if (settingsOpen) bindAlertSwitch();
            });
        });
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == ALLOW_HOME_WIFI && settingsOpen) {
            saveHomeWifi();
            return;
        }
        if (request != ALLOW_POWER_ALERTS || !settingsOpen) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) enableAlerts();
        else settingsFeedback.setText("시스템 알림 설정에서 PC 전원 알림을 허용해 주세요.");
    }

    private void command(String action) {
        if (pending || !prefs.contains("key")) return;
        boolean poll = action.equals("status");
        long wakeAt = !poll && "wake".equals(action) && !pcState.transitioning()
            && prefs.getBoolean(PowerAlerts.ENABLED, false) ? System.currentTimeMillis() : 0;
        if (poll) {
            if (refreshing) return;
            refreshing = true;
        } else {
            if (!pcState.canSend(action, SystemClock.elapsedRealtime())) return;
            if (wakeAt > 0) prefs.edit().putLong(PowerAlerts.WAKE_AT, wakeAt).apply();
            pending = true;
            commandVersion++;
            setFeedback("요청을 보내는 중이에요.");
            lastRequest = "sleep".equals(action) ? "절전 모드 진입 요청"
                : "shutdown".equals(action) ? "오프라인 요청" : "온라인 요청";
            requestStatus.setText(lastRequest);
            requestStatus.setVisibility(View.VISIBLE);
            pcState.request(action, SystemClock.elapsedRealtime());
            renderPowerState();
        }
        int version = commandVersion;
        String key = prefs.getString("key", "");
        String routerWake = prefs.getString(ROUTER_WAKE_URL, "");
        boolean relayOnly = prefs.getBoolean(RELAY_WAKE_ONLY, false);
        io.execute(() -> {
            String result;
            boolean connectedRelay = false;
            boolean relayWakeAttempted = false;
            try {
                if (action.equals("sleep") || action.equals("shutdown")) {
                    result = Cloud.send(key, action);
                } else {
                    org.json.JSONObject response = Cloud.call(key, "status", "");
                    result = response.getString("result");
                    connectedRelay = response.optBoolean("relay");
                    if (action.equals("wake")) {
                        if (result.equals("online")) result = "alreadyOnline";
                        else if (connectedRelay) {
                            relayWakeAttempted = true;
                            result = Cloud.send(key, "wake");
                        }
                        else if (result.equals("unpaired")) result = "error";
                        else if (relayOnly) result = "relayOffline";
                        else {
                            String ssid = HomeWifi.current(this);
                            boolean home = ssid != null && HomeWifi.saved(prefs).contains(ssid);
                            boolean routerConfigured = RouterWake.valid(routerWake);
                            Cloud.Wifi wifi = !routerConfigured || home ? Cloud.wifi(this) : null;
                            if (wifi == null) result = routerConfigured ? "routerWake" : "noWifi";
                            else {
                                Cloud.wake(key, response.getString("target"), wifi);
                                result = "sent";
                            }
                        }
                    }
                }
            } catch (Exception e) { result = relayWakeAttempted ? "wakeUnconfirmed" : "error"; }
            String value = result;
            boolean connected = connectedRelay;
            runOnUiThread(() -> {
                if (isDestroyed() || !key.equals(prefs.getString("key", ""))) return;
                if (poll) {
                    refreshing = false;
                    if (version != commandVersion) return;
                    PowerState.Mode requested = pcState.requested();
                    boolean transitioning = pcState.transitioning();
                    if (pcState.observe(value, SystemClock.elapsedRealtime())) {
                        if (transitioning && !pcState.transitioning())
                            setFeedback(requested == pcState.visible() ? "" : "PC 상태가 바뀌지 않았어요. 다시 시도해 주세요.");
                        if (pcState.visible() != null && "PC 연결을 확인해 주세요.".equals(feedbackText))
                            setFeedback("");
                        relayKnown = true;
                        relayOnline = connected;
                        renderRelay();
                    } else if (pcState.expire(SystemClock.elapsedRealtime()) || pcState.visible() == null) {
                        setFeedback("PC 연결을 확인해 주세요.");
                    }
                } else {
                    pending = false;
                    boolean routerOpened = "routerWake".equals(value) && openRouterWake(routerWake, true);
                    boolean confirming = "sent".equals(value) || "queued".equals(value) || "wakeUnconfirmed".equals(value);
                    if (wakeAt > 0 && !confirming && !routerOpened
                            && prefs.getLong(PowerAlerts.WAKE_AT, 0) == wakeAt)
                        prefs.edit().remove(PowerAlerts.WAKE_AT).apply();
                    if ("alreadyOnline".equals(value)) {
                        pcState.observe("online", SystemClock.elapsedRealtime());
                        setFeedback("");
                    } else if (routerOpened) {
                        setFeedback("브라우저의 기존 WOL 탭에서 PC를 깨우세요. 탭이 없으면 설정에서 WOL 페이지를 새로 여세요.");
                    } else if (confirming) {
                        setFeedback("PC 상태를 확인하는 중이에요.");
                    } else {
                        pcState.failed();
                        if ("relayOffline".equals(value)) {
                            setFeedback("집 중계기가 오프라인이에요. 공기계의 집 Wi-Fi와 Pulse 중계기 알림을 확인하세요.");
                        } else {
                            setFeedback("noWifi".equals(value) ? "설정에서 공유기 WOL 주소를 등록하거나 집 중계기를 연결하세요."
                                : "요청에 실패했어요. PC 연결을 확인해 주세요.");
                        }
                    }
                }
                renderPowerState();
                if (!poll) {
                    handler.removeCallbacks(refresh);
                    if (resumed) handler.post(refresh);
                }
            });
        });
    }

    private void setFeedback(String message) {
        feedbackText = message;
        if (settingsOpen || feedback == null) return;
        feedback.setText(message);
        feedback.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void renderRelay() {
        if (settingsOpen && relayStatus != null)
            relayStatus.setText(!relayKnown ? "집 중계기 확인 중"
                : relayOnline ? "집 중계기 온라인" : "집 중계기 오프라인");
    }

    private void renderPowerState() {
        if (settingsOpen || status == null) return;
        PowerState.Mode mode = pcState.visible();
        int accent = mode == null ? SECONDARY : mode.color;
        status.setText(mode == null ? "연결 확인 중" : "●  " + mode.label);
        status.setTextColor(accent);
        power.accent = accent;
        power.setContentDescription(mode == null ? "전원" : mode.action);
        boolean ready = !pending && !pcState.transitioning();
        boolean canRetryWake = mode != PowerState.Mode.ONLINE && pcState.canSend("wake", SystemClock.elapsedRealtime());
        power.setEnabled(mode != null && !pending && (ready || canRetryWake));
        power.setAlpha(power.isEnabled() ? 1f : 0.55f);
        power.invalidate();
        sleep.setEnabled(mode == PowerState.Mode.ONLINE && ready);
        sleep.setAlpha(sleep.isEnabled() ? 1f : 0.4f);
    }

    private final class PowerButton extends Button {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int accent = SECONDARY;

        PowerButton() {
            super(Main.this);
            GradientDrawable disc = shape(SURFACE, 0);
            disc.setShape(GradientDrawable.OVAL);
            setBackground(new RippleDrawable(ColorStateList.valueOf(0x35ffffff), disc, null));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float x = getWidth() / 2f, y = getHeight() / 2f;
            paint.setColor(accent);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setAlpha(85);
            canvas.drawCircle(x, y, Math.min(x, y) - dp(2), paint);
            paint.setAlpha(255);
            paint.setStrokeWidth(dp(5));
            paint.setStrokeCap(Paint.Cap.ROUND);
            float r = dp(24);
            canvas.drawArc(x-r, y-r, x+r, y+r, -47, 274, false, paint);
            canvas.drawLine(x, y-dp(31), x, y-dp(5), paint);
        }
    }

    private final Runnable refresh = new Runnable() {
        public void run() {
            command("status");
            renderPowerState();
            handler.postDelayed(this, pcState.transitioning() || pcState.visible() != PowerState.Mode.ONLINE
                ? 750 : 3000);
        }
    };
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) PowerAlerts.start(this);
    }

    protected void onResume() { super.onResume(); resumed = true; handler.post(refresh); }
    protected void onPause() { resumed = false; handler.removeCallbacks(refresh); super.onPause(); }
    protected void onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(pairListener);
        io.shutdownNow();
        super.onDestroy();
    }
}
