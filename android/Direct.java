package kr.pulse.power;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class Direct extends Activity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private LinearLayout panel;
    private int generation;
    private boolean busy;
    private final List<Button> controls = new ArrayList<>();
    private static final int MINT=0xff67f2c7, INK=0xff091422, TEXT=0xffe7f3ff, DIM=0xffabc3dc;
    private int dp(int size) { return Math.round(size*getResources().getDisplayMetrics().density); }

    public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("direct",0);
        if (getIntent().getBooleanExtra("choose",false)) choose();
        else if (prefs.contains("mac") && prefs.getBoolean("localFirst",false)) local();
        else if (prefs.contains("entity")) remote();
        else if (prefs.contains("mac")) local();
        else choose();
    }

    private void page(String title) {
        generation++;
        controls.clear();
        busy = false;
        handler.removeCallbacksAndMessages(null);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(INK);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(23),dp(50),dp(23),dp(54));
        scroll.addView(panel);
        setContentView(scroll);
        label("◉  Pulse",20,MINT).setTypeface(Typeface.DEFAULT_BOLD);
        label(title,29,TEXT).setTypeface(Typeface.DEFAULT_BOLD);
    }

    private TextView label(String title,int size,int color) {
        TextView view = new TextView(this);
        view.setText(title);
        view.setTextColor(color);
        view.setTextSize(size);
        view.setPadding(0,dp(9),0,dp(9));
        view.setLineSpacing(dp(3),1);
        panel.addView(view);
        return view;
    }

    private Button button(String title,boolean primary,Runnable click) {
        Button b = new Button(this);
        b.setText(title);
        b.setTextColor(primary ? INK : TEXT);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setMinHeight(dp(58));
        b.setPadding(dp(14),dp(10),dp(14),dp(10));
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(18));
        shape.setColor(primary ? MINT : 0xff1b314a);
        b.setBackground(shape);
        b.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1,-2);
        layout.topMargin=dp(12);
        panel.addView(b,layout);
        return b;
    }

    private EditText input(String hint,boolean secret) {
        EditText v = new EditText(this);
        v.setHint(hint);
        v.setSingleLine(true);
        v.setTextColor(TEXT);
        v.setHintTextColor(DIM);
        v.setInputType(InputType.TYPE_CLASS_TEXT | (secret ? InputType.TYPE_TEXT_VARIATION_PASSWORD :
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        v.setSaveEnabled(false);
        v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        panel.addView(v);
        return v;
    }

    private void setBusy(boolean value) {
        busy = value;
        for (Button control : controls) {
            control.setEnabled(!value);
            control.setAlpha(value ? .5f : 1f);
        }
    }

    private <T> void work(TextView output, Callable<T> task, java.util.function.Consumer<T> success, String error) {
        if (busy) return;
        setBusy(true);
        int current = generation;
        output.setText("확인 중…");
        io.execute(() -> {
            try {
                T result = task.call();
                runOnUiThread(() -> {
                    if (current != generation || isDestroyed()) return;
                    setBusy(false);
                    output.setText("");
                    success.accept(result);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (current != generation || isDestroyed()) return;
                    setBusy(false);
                    output.setText(error);
                });
            }
        });
    }

    private void choose() {
        page("내 PC 연결");
        label("집 Wi-Fi",18,TEXT);
        label("같은 네트워크의 Windows PC를 찾아 전원을 켜거나 절전을 해제합니다.",15,DIM);
        button("주변 PC 검색",true,this::discover);
        String known = LocalPC.legacy(getSharedPreferences("pulse",0).getString("packet",null));
        if (!known.isEmpty()) button("기존 PC 주소 사용",false,() -> edit("내 데스크톱",known));
        button("랜카드 주소로 추가",false,() -> edit("",""));
        label("\n외부에서 제어",18,TEXT);
        label("Home Assistant에 PC 켜기와 정상 종료를 설정한 전원 스위치가 필요합니다.",15,DIM);
        button("Home Assistant 연결",false,this::login);
        if (prefs.contains("entity")) button("등록한 전원 스위치",false,this::remote);
        if (prefs.contains("mac")) button("등록한 PC 깨우기",false,this::local);
        button("Windows 프로그램 · QR 연결",false,() -> {
            prefs.edit().putBoolean("classic",true).apply();
            startActivity(new Intent(this,Main.class).putExtra("classic",true));
            finish();
        });
    }

    private void discover() {
        page("주변 PC 검색");
        label("Windows 네트워크 검색이 켜진 PC가 표시됩니다.",15,DIM);
        TextView message=label("",16,MINT);
        work(message,() -> {
            ConnectivityManager cm=getSystemService(ConnectivityManager.class);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities c=cm.getNetworkCapabilities(n);
                if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN))
                    return LocalPC.discover(n::bindSocket);
            }
            throw new java.io.IOException();
        }, items -> {
            message.setText(items.isEmpty() ? "응답한 PC가 없습니다. 랜카드 주소로 직접 추가할 수 있어요." :
                "발견한 PC · " + items.size() + "대");
            for (String ip:items) button("Windows PC  ·  "+ip,true,() -> edit(ip,""));
        },"집 Wi-Fi에 연결한 뒤 다시 시도하세요.");
        button("직접 추가",false,() -> edit("",""));
        button("연결 방법 선택",false,this::choose);
    }

    private void edit(String name,String known) {
        page("PC 등록");
        label("Windows 설정 → 네트워크 및 인터넷 → 이더넷에서 물리적 주소(MAC)를 확인하세요.",15,DIM);
        EditText title=input("PC 이름",false);
        title.setText(name);
        EditText address=input("예: 02-11-22-33-44-55",false);
        address.setText(known);
        TextView message=label("",15,0xffffb5b5);
        button("이 PC 저장",true,() -> {
            try {
                String mac=LocalPC.normalize(address.getText().toString());
                String text=title.getText().toString().trim();
                prefs.edit().putString("mac",mac).putString("name",text.isEmpty()?"내 PC":text)
                    .putBoolean("localFirst",true).apply();
                local();
            } catch (IllegalArgumentException invalid) { message.setText("유선 랜카드 주소 12자리를 확인하세요."); }
        });
        button("연결 방법 선택",false,this::choose);
    }

    private void local() {
        page(prefs.getString("name","내 PC"));
        prefs.edit().putBoolean("localFirst",true).apply();
        label("집 Wi-Fi  ·  Wake-on-LAN",16,MINT);
        label("PC와 같은 네트워크에서 사용하세요. 완전 종료 후 부팅은 PC의 펌웨어와 랜카드 설정에 따라 달라집니다.",15,DIM);
        TextView message=label("",15,TEXT);
        String mac=prefs.getString("mac","");
        button("전원 켜기  ·  절전 해제",true,() -> work(message,() -> {
            Cloud.Wifi wifi=Cloud.wifi(this);
            if (wifi==null) throw new java.io.IOException();
            LocalPC.wake(mac,wifi.broadcast,wifi.network::bindSocket);
            return "깨우기 신호를 전송했습니다. 실제 부팅 여부는 PC에서 확인하세요.";
        },message::setText,"Wi-Fi 연결 및 랜카드 주소를 확인하세요."));
        button("외부 제어 및 종료 연결",false,prefs.contains("entity") ? this::remote : this::login);
        button("연결 방법 선택",false,this::choose);
        button("등록한 PC 지우기",false,() -> {
            prefs.edit().remove("mac").remove("name").remove("localFirst").apply();
            choose();
        });
    }

    private void login() {
        page("Home Assistant");
        label("본인 서버의 HTTPS 주소와 장기 액세스 토큰을 입력하세요. 토큰은 선택한 서버로 전송되며 이 기기에 암호화해 저장됩니다.",15,DIM);
        EditText address=input("https://home.example.com",false);
        EditText secret=input("장기 액세스 토큰",true);
        TextView message=label("",15,MINT);
        button("전원 스위치 찾기",true,() -> {
            String url=address.getText().toString();
            String token=secret.getText().toString();
            work(message,() -> {
                Home home=new Home(url,token);
                Map<String,String> items=home.switches();
                return (Runnable)() -> select(home,items);
            },Runnable::run,"HTTPS 서버 주소, 인증서와 토큰을 확인하세요.");
        });
        button("연결 방법 선택",false,this::choose);
    }

    private void select(Home home,Map<String,String> items) {
        page("PC 스위치 선택");
        label("정상 종료 동작이 설정된 PC 스위치만 선택하세요. 스마트 플러그를 끄면 작업 중 전원이 끊길 수 있습니다.",15,DIM);
        TextView message=label(items.isEmpty()?"등록된 스위치가 없습니다.":"",15,MINT);
        button("연결 방법 선택",false,this::choose);
        for (Map.Entry<String,String> item:items.entrySet()) {
            String id=item.getKey();
            button(item.getValue()+"\n"+id,false,() -> work(message,() -> home.seal(id),saved -> {
                prefs.edit().putString("origin",home.origin).putString("entity",id)
                    .putString("label",item.getValue()).putString("sealed",saved).putBoolean("localFirst",false).apply();
                remote();
            },"인증 정보를 저장할 수 없습니다."));
        }
    }

    private void remote() {
        String title=prefs.getString("label","내 PC");
        String id=prefs.getString("entity","");
        String origin=prefs.getString("origin","");
        String saved=prefs.getString("sealed","");
        page(title);
        prefs.edit().putBoolean("localFirst",false).apply();
        label(origin+"\n"+id,14,DIM);
        TextView state=label("",19,MINT);
        TextView message=label("",15,TEXT);
        Runnable status=() -> work(state,() -> Home.open(origin,id,saved).control(id,"status"),
            value -> state.setText(value.equals("on")?"스위치 켜짐":value.equals("off")?"스위치 꺼짐":"상태 미확인"),
            "서버에 연결할 수 없습니다.");
        java.util.function.Consumer<String> send=op -> work(message,() -> Home.open(origin,id,saved).control(id,op),
            result -> {
                message.setText("서버가 요청을 받았습니다.");
                handler.postDelayed(status,2500);
            },"전송 실패 · 연결 상태와 권한을 확인하세요.");
        controls.add(button("전원 켜기  ·  절전 해제",true,() -> send.accept("turn_on")));
        controls.add(button("PC 종료",false,() -> {
            handler.removeCallbacks(status);
            new AlertDialog.Builder(this).setTitle(title+" 종료")
            .setMessage(id+"의 끄기 동작을 실행할까요? PC의 정상 종료에 연결된 스위치인지 확인하세요.")
            .setNegativeButton("취소",null).setPositiveButton("종료",(d,i) -> send.accept("turn_off")).show();
        }));
        controls.add(button("상태 새로고침",false,status));
        button("연결 방법 선택",false,this::choose);
        button("서버 연결 해제",false,() -> {
            prefs.edit().remove("origin").remove("label").remove("entity").remove("sealed").apply();
            choose();
        });
        status.run();
    }

    protected void onDestroy() {
        generation++;
        handler.removeCallbacksAndMessages(null);
        io.shutdownNow();
        super.onDestroy();
    }
}
