package kr.pulse.power;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.*;

public class Main extends Activity {
    private SharedPreferences prefs;
    private static final int SCAN_PHONE = 21;
    private static final ExecutorService pairingIo = Executors.newSingleThreadExecutor();
    private TextView status, feedback, relayStatus;
    private Button sleep, power;
    private String pcState = "unknown";
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout panel;
    private boolean pending;
    private boolean refreshing;
    private final SharedPreferences.OnSharedPreferenceChangeListener pairListener = (store, name) -> {
        if ("key".equals(name) && store.contains("key") && status == null && !isDestroyed()) recreate();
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
        b.setTextSize(17);
        b.setTextColor(fg);
        b.setOnClickListener(v -> action.run());
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(bg);
        shape.setCornerRadius(dp(20));
        b.setBackground(shape);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, dp(64));
        layout.topMargin = dp(12);
        panel.addView(b, layout);
        return b;
    }

    public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        prefs = getSharedPreferences("pulse", 0);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xff091422);
        panel = new LinearLayout(this);
        panel.setPadding(dp(26), dp(58), dp(26), dp(46));
        panel.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(panel);
        setContentView(scroll);
        if (!prefs.contains("key")) {
            setup();
            prefs.registerOnSharedPreferenceChangeListener(pairListener);
            if (prefs.contains("key")) handler.post(() -> pairListener.onSharedPreferenceChanged(prefs, "key"));
            return;
        }
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = new TextView(this);
        name.setText("내 PC");
        name.setTextColor(Color.WHITE);
        name.setTextSize(30);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        Button unlink = new Button(this);
        unlink.setText("PC 연결 해제");
        unlink.setTextColor(0xffb2c7de);
        unlink.setBackground(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        unlink.setOnClickListener(v -> disconnect());
        header.addView(unlink);
        panel.addView(header);
        status = label("연결 확인 중", 20, 0xffafe1f8);
        status.setGravity(Gravity.CENTER);
        power = button("⏻", 0xff65f5c7, 0xff082522, this::powerAction);
        power.setTextSize(62);
        power.setEnabled(false);
        LinearLayout.LayoutParams powerLayout = new LinearLayout.LayoutParams(dp(152), dp(152));
        powerLayout.gravity = Gravity.CENTER_HORIZONTAL;
        powerLayout.topMargin = dp(14);
        powerLayout.bottomMargin = dp(8);
        power.setLayoutParams(powerLayout);
        ((GradientDrawable)power.getBackground()).setShape(GradientDrawable.OVAL);
        powerHint = label("연결 확인 중", 16, 0xffc4d7ec);
        powerHint.setGravity(Gravity.CENTER);
        sleep = button("절전 모드 진입", 0xff1b314a, Color.WHITE, () -> command("sleep"));
        relayStatus = label("집 중계기 확인 중", 15, 0xffb2c7de);
        sleep.setEnabled(false);
        feedback = label("", 15, 0xffb2c7de);
        boolean relay = prefs.getBoolean("homeRelay", false);
        if (relay) startForegroundService(new Intent(this, Relay.class));
        button(relay ? "집 중계기 끄기" : "이 기기를 집 중계기로 사용", 0xff182534, 0xffb2c7de, () -> {
            if (relay) {
                stopService(new Intent(this, Relay.class));
                prefs.edit().putBoolean("homeRelay", false).apply();
                recreate();
            } else {
                new AlertDialog.Builder(this).setTitle("집에 둘 기기인가요?")
                    .setMessage("PC와 같은 집 Wi-Fi에 연결해 두면 다른 휴대폰에서 PC를 깨울 수 있어요.")
                    .setNegativeButton("취소", null).setPositiveButton("사용", (d,i) -> {
                        prefs.edit().putBoolean("homeRelay", true).apply();
                        recreate();
                    }).show();
            }
        });
    }

    private TextView powerHint;

    private void powerAction() {
        if (!"online".equals(pcState)) {
            command("wake");
            return;
        }
        new AlertDialog.Builder(this).setTitle("PC를 종료할까요?")
            .setMessage("작업을 저장한 뒤 종료하세요.").setNegativeButton("취소", null)
            .setPositiveButton("종료", (d,i) -> command("shutdown")).show();
    }

    private void disconnect() {
        new AlertDialog.Builder(this).setTitle("이 기기에서 연결을 해제할까요?")
            .setMessage("다시 연결하려면 PC에서 QR을 새로 발급받으세요.")
            .setNegativeButton("취소", null).setPositiveButton("연결 해제", (d,i) -> {
                stopService(new Intent(this, Relay.class));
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

    private void command(String action) {
        if (pending || status == null || !prefs.contains("key")) return;
        if (action.equals("status")) {
            if (refreshing) return;
            refreshing = true;
        } else {
            pending = true;
            feedback.setText("요청 전송 중…");
        }
        String key = prefs.getString("key", "");
        io.execute(() -> {
            String result;
            boolean connectedRelay = false;
            try {
                if (action.equals("sleep") || action.equals("shutdown")) {
                    result = Cloud.send(key, action);
                } else {
                    org.json.JSONObject response = Cloud.call(key, "status", "");
                    result = response.getString("result");
                    connectedRelay = response.optBoolean("relay");
                    if (action.equals("wake")) {
                        if (response.optBoolean("relay")) result = Cloud.send(key, "wake");
                        else {
                            Cloud.Wifi wifi = Cloud.wifi(this);
                            if (wifi == null) result = "noWifi";
                            else {
                                Cloud.wake(key, response.getString("target"), wifi);
                                result = "sent";
                            }
                        }
                    }
                }
            } catch (Exception e) { result = "error"; }
            String value = result;
            boolean relayOnline = connectedRelay;
            runOnUiThread(() -> {
                if (action.equals("status")) refreshing = false;
                else pending = false;
                if (isDestroyed()) return;
                if (action.equals("status")) {
                    relayStatus.setText(value.equals("error") ? "집 중계기 상태 미확인"
                        : relayOnline ? "집 중계기 온라인" : "집 중계기 오프라인");
                    renderPowerState(value);
                } else {
                    switch (value) {
                        case "sent": feedback.setText("현재 Wi-Fi로 신호를 보냈어요. PC와 같은 네트워크에서 작동해요."); break;
                        case "queued": feedback.setText(action.equals("wake")
                            ? "집 중계기에 깨우기를 요청했어요. PC가 온라인으로 바뀌는지 확인하세요."
                            : "PC에 요청을 보냈어요. 전원 상태를 확인하세요."); break;
                        case "noWifi": feedback.setText("외부에서 깨우려면 PC와 같은 Wi-Fi에 집 중계기를 연결하세요."); break;
                        default: feedback.setText("요청 실패 · 기기 연결을 확인하세요.");
                    }
                }
            });
        });
    }

    private void renderPowerState(String result) {
        pcState = result.split(":", 2)[0];
        String label;
        String action;
        int color;
        switch (pcState) {
            case "online":
                label = "온라인";
                action = "PC 종료";
                color = 0xff65f5c7;
                break;
            case "sleep":
                label = "절전 모드 · 마지막 보고";
                action = "절전 해제";
                color = 0xffffd36b;
                break;
            case "shutdown":
                label = "종료 · 마지막 보고";
                action = "전원 켜기";
                color = 0xffff8989;
                break;
            default:
                label = "PC 상태 미확인";
                action = "깨우기 시도";
                color = 0xffb2c7de;
        }
        status.setText("●  " + label);
        status.setTextColor(color);
        power.setEnabled(!"unpaired".equals(pcState) && !"error".equals(pcState));
        power.setContentDescription(action);
        powerHint.setText(action);
        sleep.setEnabled("online".equals(pcState));
    }

    private final Runnable refresh = new Runnable() {
        public void run() {
            command("status");
            handler.postDelayed(this, 6000);
        }
    };
    protected void onResume() { super.onResume(); handler.post(refresh); }
    protected void onPause() { handler.removeCallbacks(refresh); super.onPause(); }
    protected void onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(pairListener);
        io.shutdownNow();
        super.onDestroy();
    }
}
