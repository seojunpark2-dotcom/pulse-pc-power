package kr.pulse.power;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

public class NativeDesktop extends Activity {
    static final String PREF = "desktopRegistration";
    private static final String VIEWER = "https://pulse.invalid/desktop";
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final ExecutorService frames = Executors.newSingleThreadExecutor();
    private WebView view;
    private String host, proof;
    private volatile boolean stopped;

    static boolean validCode(String code) {
        return code != null && code.matches("pulse-funnel:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.ts\\.net:[0-9a-f]{64}");
    }

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        String code = getSharedPreferences("pulse", 0).getString(PREF, "");
        if (!validCode(code)) { finish(); return; }
        String[] parts = code.split(":");
        host = parts[1];
        proof = parts[2];
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (android.os.Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);
        view = new WebView(this);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            view.setOnApplyWindowInsetsListener((v, windowInsets) -> {
                android.graphics.Insets safe = windowInsets.getInsets(android.view.WindowInsets.Type.systemBars()
                    | android.view.WindowInsets.Type.displayCutout() | android.view.WindowInsets.Type.ime());
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return windowInsets;
            });
        }
        view.getSettings().setJavaScriptEnabled(true);
        view.getSettings().setAllowFileAccess(false);
        view.getSettings().setAllowContentAccess(false);
        view.getSettings().setMediaPlaybackRequiresUserGesture(false);
        view.addJavascriptInterface(new Bridge(), "Pulse");
        view.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView ignored, WebResourceRequest request) {
                return true;
            }

            @Override public WebResourceResponse shouldInterceptRequest(WebView ignored, WebResourceRequest request) {
                if (request.isForMainFrame() && VIEWER.equals(request.getUrl().toString())) {
                    try {
                        return new WebResourceResponse("text/html", "UTF-8", getAssets().open("desktop.html"));
                    } catch (java.io.IOException ignoredError) { }
                }
                return new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(new byte[0]));
            }
        });
        setContentView(view);
        view.loadUrl(VIEWER);
    }

    public final class Bridge {
        @JavascriptInterface public void close() { runOnUiThread(() -> finish()); }

        @JavascriptInterface public void request(int id, String action, String data) {
            runOnUiThread(() -> {
                if (stopped || !(action.equals("frame") || action.equals("input")) || data.length() > 4096) return;
                (action.equals("frame") ? frames : network).execute(() -> {
                    String response;
                    try {
                        response = exchange(action, data).toString();
                    } catch (Exception failure) {
                        response = "{\"result\":0}";
                    }
                    String script = "window.signalResult(" + id + "," + JSONObject.quote(response) + ")";
                    runOnUiThread(() -> { if (!stopped) view.evaluateJavascript(script, null); });
                });
            });
        }
    }

    private JSONObject exchange(String action, String data) throws Exception {
        URL endpoint = new URL("https", host, 8443, "/pulse-desktop/" + action);
        HttpsURLConnection connection = (HttpsURLConnection) endpoint.openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(4500);
            connection.setReadTimeout(4500);
            connection.setRequestProperty("Authorization", "Bearer " + proof);
            if ("input".equals(action)) {
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Content-Type", "application/json");
                connection.setDoOutput(true);
                byte[] payload = data.getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(payload.length);
                try (java.io.OutputStream out = connection.getOutputStream()) { out.write(payload); }
            }
            int status = connection.getResponseCode();
            JSONObject reply = new JSONObject().put("result", status);
            if (!"frame".equals(action) || status != 200) return reply;
            if (!"image/jpeg".equals(connection.getContentType())) throw new java.io.IOException("Invalid frame");
            try (InputStream in = connection.getInputStream()) {
                java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if (bytes.size() + n > 1048576) throw new java.io.IOException("Frame too large");
                    bytes.write(buffer, 0, n);
                }
                return reply.put("image", android.util.Base64.encodeToString(bytes.toByteArray(), android.util.Base64.NO_WRAP));
            }
        } finally {
            connection.disconnect();
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (view != null) finish();
    }

    @Override protected void onDestroy() {
        stopped = true;
        if (view != null) {
            network.execute(() -> {
                try { exchange("input", "[{\"type\":\"release\"}]"); } catch (Exception ignored) { }
            });
            setContentView(new android.widget.FrameLayout(this));
            view.removeJavascriptInterface("Pulse");
            view.destroy();
        }
        frames.shutdownNow();
        network.shutdown();
        super.onDestroy();
    }
}
