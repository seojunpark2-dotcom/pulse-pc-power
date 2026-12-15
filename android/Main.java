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
        label("◉  Pulse", 23, 0xff65f5c7).setTypeface(Typeface.DEFAULT_BOLD);
        label("내 데스크톱", 33, Color.WHITE).setTypeface(Typeface.DEFAULT_BOLD);
        status = label("연결 확인 중", 20, 0xffafe1f8);
        wake = button("전원 켜기  ·  절전 해제", 0xff65f5c7, 0xff082522, () -> command("wake"));
        sleep = button("절전 모드", 0xff1b314a, Color.WHITE, () -> command("sleep"));
        shutdown = button("PC 종료", 0xff302638, 0xffffb7b7, () ->
            new AlertDialog.Builder(this).setTitle("PC를 종료할까요?")
            .setMessage("작업을 저장한 뒤 종료하세요.").setNegativeButton("취소", null)
            .setPositiveButton("종료", (d,i) -> command("shutdown")).show());
        feedback = label("", 15, 0xffb2c7de);
        if (!prefs.contains("key")) {
            status.setText("PC에서 연결 설정 필요");
            sleep.setEnabled(false);
            shutdown.setEnabled(false);
            wake.setEnabled(false);
        } else startRelay();
        if (prefs.getBoolean("relay", false)) {
            button("중계 중지", 0xff182534, 0xffb2c7de, () -> {
                stopService(new Intent(this, Relay.class));
                finish();
            });
        }
    }

    private void startRelay() {
        if (prefs.getBoolean("relay", false)) startForegroundService(new Intent(this, Relay.class));
    }

    protected void pair(String nonce) {
        try (Socket s = new Socket("127.0.0.1", 38762)) {
            s.setSoTimeout(3000);
            Wire.send(s, nonce);
            String[] data = Wire.read(s).split(" ");
            if (data.length != 5 || !data[1].matches("[0-9a-f]{64}")) throw new Exception();
            if (!data[0].matches("100[.][0-9]{1,3}[.][0-9]{1,3}[.][0-9]{1,3}")
                || !data[4].matches("relay|client")
                || !data[2].matches("([0-9]{1,3}[.]){3}")
                || java.util.Base64.getDecoder().decode(data[3]).length != 102) throw new Exception();
            int second = Integer.parseInt(data[0].split("[.]")[1]);
            if (second < 64 || second > 127) throw new Exception();
            prefs.edit().putString("host", data[0]).putString("key", data[1])
                .putString("prefix", data[2]).putString("packet", data[3])
                .putBoolean("relay", data[4].equals("relay")).commit();
            Wire.send(s, "ok");
            runOnUiThread(() -> {
                stopService(new Intent(this, Relay.class));
                startActivity(new Intent(this, Main.class).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK));
            });
        } catch (Exception e) {
            runOnUiThread(() -> feedback.setText("PC 연결 설정 실패"));
        }
    }

    private void command(String action) {
        if (pending || !prefs.contains("key")) return;
        pending = true;
        io.execute(() -> {
            String result;
            try {
                result = Wire.request(prefs.getString("host", ""), prefs.getString("key", ""), action);
            } catch (Exception e) { result = "error"; }
            String value = result;
            runOnUiThread(() -> {
                pending = false;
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
                        default: status.setText("중계기 연결 실패");
                    }
                    shutdown.setEnabled(value.equals("online"));
                    sleep.setEnabled(value.equals("online"));
                } else {
                    feedback.setText(value.equals("sent") ? "깨우기 신호 전송 완료" :
                        value.equals("queued") ? "PC 수신 대기 중" : "요청 실패 · 연결 상태를 확인하세요");
                }
            });
        });
    }

    private final Runnable refresh = new Runnable() {
        public void run() {
            command("status");
            handler.postDelayed(this, 4000);
        }
    };
    protected void onResume() { super.onResume(); handler.post(refresh); }
    protected void onPause() { handler.removeCallbacks(refresh); super.onPause(); }
    protected void onDestroy() { io.shutdownNow(); super.onDestroy(); }
}
