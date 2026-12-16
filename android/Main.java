package kr.pulse.power;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.net.*;
import java.util.concurrent.*;

public class Main extends Activity {
    private SharedPreferences prefs;
    private TextView status, feedback;
    private Button sleep, shutdown, wake;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout panel;
    private boolean pending;
    private boolean refreshing;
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
        if (!getIntent().getBooleanExtra("classic", false)
            && !getSharedPreferences("direct",0).getBoolean("classic",false)) {
            startActivity(new Intent(this, Direct.class));
            finish();
            return;
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xff091422);
        panel = new LinearLayout(this);
        panel.setPadding(dp(26), dp(58), dp(26), dp(46));
        panel.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(panel);
        setContentView(scroll);
        label("◉  Pulse", 23, 0xff65f5c7).setTypeface(Typeface.DEFAULT_BOLD);
        button("PC 프로그램 없이 연결", 0xff182534, 0xffb2c7de, () -> {
            getSharedPreferences("direct",0).edit().remove("classic").apply();
            startActivity(new Intent(this, Direct.class).putExtra("choose",true));
            finish();
        });
        if (!prefs.contains("key")) {
            setup();
            return;
        }
        label("내 데스크톱", 33, Color.WHITE).setTypeface(Typeface.DEFAULT_BOLD);
        status = label("연결 확인 중", 20, 0xffafe1f8);
        wake = button("전원 켜기  ·  절전 해제", 0xff65f5c7, 0xff082522, () -> command("wake"));
        sleep = button("절전 모드", 0xff1b314a, Color.WHITE, () -> command("sleep"));
        shutdown = button("PC 종료", 0xff302638, 0xffffb7b7, () ->
            new AlertDialog.Builder(this).setTitle("PC를 종료할까요?")
            .setMessage("작업을 저장한 뒤 종료하세요.").setNegativeButton("취소", null)
            .setPositiveButton("종료", (d,i) -> command("shutdown")).show());
        shutdown.setEnabled(false);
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
                    .setMessage("PC와 같은 Wi-Fi에 연결해 집에 두면 다른 휴대폰에서 PC를 깨울 수 있어요. 기기를 재시작하면 Pulse를 다시 열어 주세요.")
                    .setNegativeButton("취소", null).setPositiveButton("사용", (d,i) -> {
                        prefs.edit().putBoolean("homeRelay", true).apply();
                        recreate();
                    }).show();
            }
        });
        button("다른 PC 연결", 0xff182534, 0xffb2c7de, () ->
            new AlertDialog.Builder(this).setTitle("이 기기에서 연결을 해제할까요?")
            .setMessage("다시 연결하려면 PC의 연결 코드가 필요해요.")
            .setNegativeButton("취소", null).setPositiveButton("연결 해제", (d,i) -> {
                stopService(new Intent(this, Relay.class));
                prefs.edit().clear().commit();
                recreate();
            }).show());
    }

    private void setup() {
        label("내 PC 연결", 32, Color.WHITE).setTypeface(Typeface.DEFAULT_BOLD);
        label("Windows에서 Pulse 설치 파일의 압축을 풀고 Pulse.cmd를 실행하세요. PC에 표시된 16자리 코드를 입력하면 다음부터 바로 연결돼요.", 17, 0xffc4d7ec);
        EditText input = new EditText(this);
        input.setHint("XXXX-XXXX-XXXX-XXXX");
        input.setSingleLine();
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        panel.addView(input);
        button("내 PC 연결하기", 0xff65f5c7, 0xff082522, () -> {
            String code = input.getText().toString().toUpperCase(java.util.Locale.ROOT).replaceAll("[- ]", "");
            if (!code.matches("[A-HJ-NP-Z2-9]{16}")) {
                feedback.setText("연결 코드 16자리를 확인하세요.");
                return;
            }
            if (pending) return;
            pending = true;
            feedback.setText("PC 확인 중…");
            io.execute(() -> {
                try {
                    String key = Cloud.key(code);
                    String result = Cloud.call(key, "status", "").getString("result");
                    runOnUiThread(() -> {
                        pending = false;
                        if (isDestroyed()) return;
                        if (result.equals("unpaired")) {
                            feedback.setText("코드를 확인하고 PC에서 Pulse를 실행한 뒤 다시 시도하세요.");
                        } else {
                            prefs.edit().putString("key", key).apply();
                            recreate();
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        pending = false;
                        feedback.setText("인터넷 연결을 확인하고 다시 시도하세요.");
                    });
                }
            });
        });
        feedback = label("이 코드를 가진 사람은 PC를 제어할 수 있어요. 본인 기기에서만 사용하세요.", 15, 0xffb2c7de);
    }

    private void command(String action) {
        if (pending || !prefs.contains("key")) return;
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
            try {
                if (action.equals("sleep") || action.equals("shutdown")) {
                    result = Cloud.send(key, action);
                } else {
                    org.json.JSONObject response = Cloud.call(key, "status", "");
                    result = response.getString("result");
                    if (action.equals("wake")) {
                        if (response.optBoolean("relay")) result = Cloud.send(key, "wake");
                        else {
                            InetAddress address = Cloud.wifi(this);
                            if (address == null) result = "noWifi";
                            else {
                                Cloud.wake(key, response.getString("target"), address);
                                result = "sent";
                            }
                        }
                    }
                }
            } catch (Exception e) { result = "error"; }
            String value = result;
            runOnUiThread(() -> {
                if (action.equals("status")) refreshing = false;
                else pending = false;
                if (isDestroyed()) return;
                if (action.equals("status")) {
                    String[] state = value.split(":");
                    String when = state.length == 2 ? new java.text.SimpleDateFormat("MM/dd HH:mm", java.util.Locale.KOREA)
                        .format(new java.util.Date(Long.parseLong(state[1]))) : "";
                    switch (state[0]) {
                        case "online": status.setText("●  온라인"); break;
                        case "sleep": status.setText("절전 진입 신호 · " + when); break;
                        case "shutdown": status.setText("종료 신호 · " + when); break;
                        case "unknown": status.setText("PC 상태 미확인"); break;
                        case "unpaired": status.setText("PC에서 Pulse를 실행하세요"); break;
                        default: status.setText("서버 연결 실패");
                    }
                    boolean online = value.equals("online");
                    shutdown.setEnabled(online);
                    sleep.setEnabled(online);
                    shutdown.setAlpha(online ? 1f : .5f);
                    sleep.setAlpha(online ? 1f : .5f);
                } else {
                    switch (value) {
                        case "sent": feedback.setText("현재 Wi-Fi로 신호를 보냈어요. PC와 같은 네트워크에서 작동해요."); break;
                        case "queued": feedback.setText("요청을 보냈어요. 전원 상태를 확인하세요."); break;
                        case "noWifi": feedback.setText("외부에서 깨우려면 PC와 같은 Wi-Fi에 집 중계기를 연결하세요."); break;
                        default: feedback.setText("요청 실패 · 기기 연결을 확인하세요.");
                    }
                }
            });
        });
    }

    private final Runnable refresh = new Runnable() {
        public void run() {
            command("status");
            handler.postDelayed(this, 6000);
        }
    };
    protected void onResume() { super.onResume(); handler.post(refresh); }
    protected void onPause() { handler.removeCallbacks(refresh); super.onPause(); }
    protected void onDestroy() { io.shutdownNow(); super.onDestroy(); }
}
