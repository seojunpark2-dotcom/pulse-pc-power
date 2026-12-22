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
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ExecutorService;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

public class NativeDesktop extends Activity {
    static final String PREF = "desktopRegistration";
    private static final String VIEWER = "https://pulse.invalid/desktop";
    private static final String FRAME_URL = "https://pulse.invalid/frame?";
    private static final int MAX_FRAME = 1048576;
    private final AtomicBoolean framePosted = new AtomicBoolean();
    private volatile byte[] latestFrame;
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final ExecutorService frames = Executors.newSingleThreadExecutor();
    private WebView view;
    private String host, proof;
    private volatile boolean stopped;
    private boolean started;

    static boolean validCode(String code) {
        return Pairing.validDesktopCode(code);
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
                byte[] frame = latestFrame;
                if (!stopped && !request.isForMainFrame() && frame != null
                        && request.getUrl().toString().startsWith(FRAME_URL)) {
                    return new WebResourceResponse("image/jpeg", null, 200, "OK",
                        Collections.singletonMap("Cache-Control", "no-store"), new ByteArrayInputStream(frame));
                }
                return new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(new byte[0]));
            }
        });
        setContentView(view);
        view.loadUrl(VIEWER);
    }

    public final class Bridge {
        @JavascriptInterface public void close() { runOnUiThread(() -> finish()); }

        @JavascriptInterface public void startFrames() {
            runOnUiThread(() -> {
                if (!stopped && !started) {
                    started = true;
                    frames.execute(NativeDesktop.this::receiveFrames);
                }
            });
        }

        @JavascriptInterface public void request(int id, String action, String data) {
            runOnUiThread(() -> {
                if (stopped || !"input".equals(action) || data == null || data.length() > 4096) return;
                network.execute(() -> {
                    String response;
                    try {
                        response = new JSONObject().put("result", sendInput(data)).toString();
                    } catch (Exception failure) {
                        response = "{\"result\":0}";
                    }
                    String script = "window.signalResult(" + id + "," + JSONObject.quote(response) + ")";
                    runOnUiThread(() -> { if (!stopped) view.evaluateJavascript(script, null); });
                });
            });
        }
    }

    private HttpsURLConnection open(String action, int timeout) throws IOException {
        URL endpoint = new URL("https", host, 8443, "/pulse-desktop/" + action);
        HttpsURLConnection connection = (HttpsURLConnection) endpoint.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(timeout);
        connection.setReadTimeout(timeout);
        connection.setRequestProperty("Authorization", "Bearer " + proof);
        return connection;
    }

    private int sendInput(String data) throws Exception {
        byte[] payload = data.getBytes(StandardCharsets.UTF_8);
        if (payload.length > 4096) return 413;
        HttpsURLConnection connection = open("input", 2500);
        try {
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(payload.length);
            try (java.io.OutputStream out = connection.getOutputStream()) { out.write(payload); }
            int status = connection.getResponseCode();
            if (status == 204) {
                // Finish reading so HTTPS can reuse this connection for the next input.
                connection.getInputStream().close();
            } else {
                connection.disconnect();
            }
            return status;
        } catch (IOException error) {
            connection.disconnect();
            throw error;
        }
    }

    private void receiveFrames() {
        long retryStreamAt = 0;
        while (!stopped) {
            long now = android.os.SystemClock.elapsedRealtime();
            boolean legacy = now < retryStreamAt;
            int status;
            try {
                status = readFrames(legacy);
            } catch (IOException error) {
                status = 0;
            }
            if (stopped) return;
            if (!legacy && (status == 404 || status == 429)) {
                retryStreamAt = status == 404 ? Long.MAX_VALUE : android.os.SystemClock.elapsedRealtime() + 5000;
                continue;
            }
            if (status != 200 && status != 429) {
                latestFrame = null;
                int failure = status;
                runOnUiThread(() -> { if (!stopped) view.evaluateJavascript("window.frameError(" + failure + ")", null); });
                if (status == 401) return;
            }
            try {
                Thread.sleep(status == 200 ? 45 : legacy && status == 429 ? 70 : 650);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private int readFrames(boolean legacy) throws IOException {
        HttpsURLConnection connection = open(legacy ? "frame" : "stream", 4000);
        try {
            if (stopped) return 0;
            int status = connection.getResponseCode();
            if (status != 200) return status;
            String mime = legacy ? "image/jpeg" : "application/x-pulse-frames";
            if (!mime.equals(connection.getContentType())) return 0;
            try (DataInputStream in = new DataInputStream(connection.getInputStream())) {
                do {
                    int size = legacy ? connection.getContentLength() : in.readInt();
                    if (size < 0 || size > MAX_FRAME || (legacy && size == 0))
                        throw new IOException("Invalid frame length");
                    if (size > 0) {
                        byte[] frame = new byte[size];
                        in.readFully(frame);
                        publishFrame(frame);
                    }
                } while (!legacy && !stopped);
                return 200;
            } catch (EOFException error) {
                return 0;
            }
        } finally {
            connection.disconnect();
        }
    }

    private void publishFrame(byte[] frame) {
        latestFrame = frame;
        if (framePosted.compareAndSet(false, true)) {
            runOnUiThread(() -> {
                framePosted.set(false);
                if (!stopped) view.evaluateJavascript("window.frameReady()", null);
            });
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (view != null) finish();
    }

    @Override protected void onDestroy() {
        stopped = true;
        latestFrame = null;
        if (view != null) {
            network.execute(() -> {
                try { sendInput("[{\"type\":\"release\"}]"); } catch (Exception ignored) { }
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
