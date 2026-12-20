package kr.pulse.power;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.List;

@SuppressWarnings("deprecation")
public class Scan extends Activity implements SurfaceHolder.Callback {
    private Camera camera;
    private SurfaceHolder surface;
    private long nextScan;
    private boolean resumed;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        TextView instructions = new TextView(this);
        instructions.setText("Windows 화면에 표시된 Pulse QR을 비춰 주세요.");
        instructions.setTextSize(18);
        instructions.setPadding(24, 30, 24, 30);
        layout.addView(instructions);
        SurfaceView preview = new SurfaceView(this);
        layout.addView(preview, new LinearLayout.LayoutParams(-1, 0, 1));
        preview.getHolder().addCallback(this);
        setContentView(layout);
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        open();
    }

    @Override protected void onPause() {
        resumed = false;
        close();
        super.onPause();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (results.length == 1 && results[0] == PackageManager.PERMISSION_GRANTED) open();
        else unavailable();
    }

    @Override public void surfaceCreated(SurfaceHolder holder) { surface = holder; open(); }
    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) { }
    @Override public void surfaceDestroyed(SurfaceHolder holder) { surface = null; close(); }

    private void open() {
        if (!resumed || isFinishing() || camera != null || surface == null
            || checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        try {
            camera = Camera.open();
            Camera.Parameters settings = camera.getParameters();
            List<String> focus = settings.getSupportedFocusModes();
            if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                settings.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            }
            settings.setPreviewFormat(ImageFormat.NV21);
            camera.setParameters(settings);
            Camera.Size size = camera.getParameters().getPreviewSize();
            camera.setDisplayOrientation(90);
            camera.setPreviewDisplay(surface);
            camera.setPreviewCallback((frame, device) -> decode(frame, size.width, size.height));
            camera.startPreview();
        } catch (Exception error) {
            close();
            unavailable();
        }
    }

    private void decode(byte[] frame, int width, int height) {
        long now = SystemClock.elapsedRealtime();
        if (now < nextScan || isFinishing()) return;
        nextScan = now + 180;
        String text;
        try {
            PlanarYUVLuminanceSource pixels = new PlanarYUVLuminanceSource(
                frame, width, height, 0, 0, width, height, false);
            text = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(pixels))).getText();
            if (getIntent().getBooleanExtra("desktop", false)) {
                if (!NativeDesktop.validCode(text)) return;
            } else {
                Pairing.secret(text);
            }
        } catch (ReaderException | IllegalArgumentException ignored) {
            return;
        }
        setResult(RESULT_OK, new Intent().putExtra("qr", text));
        finish();
    }

    private void close() {
        if (camera == null) return;
        camera.setPreviewCallback(null);
        camera.release();
        camera = null;
    }

    private void unavailable() {
        Toast.makeText(this, "카메라를 열 수 없어요. Pulse의 카메라 권한을 확인하세요.",
            Toast.LENGTH_LONG).show();
        finish();
    }
}
