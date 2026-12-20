package kr.pulse.power;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.net.URI;

public class RemoteDesktop extends Activity {
    static final String PREF = "remoteDesktopUrl";
    private WebView desktop;
    private TextView message;
    private Button retry;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        URI gateway = RemoteDesktopAddress.parse(getSharedPreferences("pulse", 0).getString(PREF, ""));
        if (gateway == null) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xff101722);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            page.setOnApplyWindowInsetsListener((v, windowInsets) -> {
                android.graphics.Insets safe = windowInsets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return windowInsets;
            });
        }

        LinearLayout toolbar = new LinearLayout(this);
        Button close = new Button(this);
        close.setText("닫기");
        close.setOnClickListener(v -> finish());
        toolbar.addView(close);
        Button help = new Button(this);
        help.setText("터치 · 키보드 도움말");
        help.setOnClickListener(v -> showHelp());
        toolbar.addView(help);
        page.addView(toolbar);
        message = new TextView(this);
        message.setTextColor(Color.WHITE);
        message.setVisibility(View.GONE);
        page.addView(message);
        retry = new Button(this);
        retry.setText("다시 연결");
        retry.setVisibility(View.GONE);
        retry.setOnClickListener(v -> {
            message.setVisibility(View.GONE);
            retry.setVisibility(View.GONE);
            desktop.loadUrl(gateway.toASCIIString());
        });
        page.addView(retry);

        desktop = new WebView(this);
        WebSettings settings = desktop.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        desktop.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                boolean blocked = !RemoteDesktopAddress.sameOrigin(gateway, request.getUrl().toString());
                if (blocked && request.isForMainFrame()) showError("설정한 서버 밖으로 이동하는 주소를 차단했습니다.");
                return blocked;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) showError("서버에 연결할 수 없습니다. 주소와 네트워크를 확인하세요.");
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                if (request.isForMainFrame()) showError("서버가 원격 조종 화면을 열지 못했습니다.");
            }
        });
        page.addView(desktop, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
        page.requestApplyInsets();
        desktop.loadUrl(gateway.toASCIIString());
    }

    private void showHelp() {
        new android.app.AlertDialog.Builder(this)
            .setTitle("터치 · 키보드")
            .setMessage("한 번 탭하면 클릭합니다. 탭한 직후 다시 누른 채 움직이면 드래그합니다.\n\n"
                + "왼쪽 가장자리에서 오른쪽으로 밀어 Guacamole 메뉴를 여세요. "
                + "터치패드 모드에서 두 손가락을 위아래로 밀면 스크롤합니다. "
                + "휴대폰 키보드는 텍스트 입력 모드에서 사용하세요.")
            .setPositiveButton("확인", null)
            .show();
    }

    private void showError(String text) {
        message.setText(text);
        message.setVisibility(View.VISIBLE);
        retry.setVisibility(View.VISIBLE);
    }

    @Override
    protected void onDestroy() {
        if (desktop != null) {
            desktop.stopLoading();
            ((LinearLayout) desktop.getParent()).removeView(desktop);
            desktop.destroy();
        }
        super.onDestroy();
    }
}
