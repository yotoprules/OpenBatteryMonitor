package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.List;

/** Reads the barcode on a monitor's case. Pictures are looked at in memory and never kept. */
@SuppressWarnings("deprecation") // the older camera API is far simpler and works on every phone
public class ScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {
    private final CodeReader reader = new CodeReader(android.os.Build.VERSION.SDK_INT < 24);
    private Camera camera;
    private SurfaceView view;
    private TextView hint;
    private Button light;
    private HandlerThread thread;
    private Handler worker;
    private int w, h;
    private boolean found, lit;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        view = new SurfaceView(this);
        root.addView(view, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        hint = new TextView(this);
        hint.setText("Point the camera at the barcode on the monitor's case");
        hint.setTextColor(Color.WHITE);
        hint.setTextSize(17);
        hint.setGravity(Gravity.CENTER);
        hint.setBackgroundColor(0xaa000000);
        hint.setPadding(pad, pad, pad, pad);
        root.addView(hint, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        light = button("Light", Gravity.BOTTOM | Gravity.END, pad, root);
        light.setVisibility(View.GONE);
        light.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setLight(!lit); }
        });
        button("Cancel", Gravity.BOTTOM | Gravity.START, pad, root).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        setContentView(root);
        view.getHolder().addCallback(this);
    }

    private Button button(String text, int where, int pad, FrameLayout root) {
        Button b = new Button(this);
        b.setText(text);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, -2, where);
        p.setMargins(pad, pad, pad, pad);
        root.addView(b, p);
        return b;
    }

    private void setLight(boolean on) {
        try {
            Camera.Parameters p = camera.getParameters();
            p.setFlashMode(on ? Camera.Parameters.FLASH_MODE_TORCH : Camera.Parameters.FLASH_MODE_OFF);
            camera.setParameters(p);
            lit = on;
        } catch (RuntimeException ignored) {}
    }

    // The surface goes away whenever the screen does, so it decides when the camera is held.
    @Override public void surfaceCreated(SurfaceHolder s) {
        try {
            Camera.CameraInfo info = new Camera.CameraInfo();
            int id = 0;
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) { id = i; break; }
            }
            Camera.getCameraInfo(id, info);
            camera = Camera.open(id);
            Camera.Parameters p = camera.getParameters();
            Camera.Size best = null;
            for (Camera.Size z : p.getSupportedPreviewSizes()) {
                if (z.width > 1300 || z.height > 1000) continue;
                if (best == null || z.width * z.height > best.width * best.height) best = z;
            }
            if (best != null) p.setPreviewSize(best.width, best.height);
            p.setPreviewFormat(ImageFormat.NV21);
            List<String> f = p.getSupportedFocusModes();
            if (f != null && f.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            }
            camera.setParameters(p);
            w = p.getPreviewSize().width;
            h = p.getPreviewSize().height;
            List<String> flash = p.getSupportedFlashModes();
            light.setVisibility(flash != null && flash.contains(Camera.Parameters.FLASH_MODE_TORCH) ? View.VISIBLE : View.GONE);
            lit = false;
            int[] turn = {0, 90, 180, 270};
            int screen = turn[getWindowManager().getDefaultDisplay().getRotation() - Surface.ROTATION_0];
            int angle = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
                    ? (360 - (info.orientation + screen) % 360) % 360 : (info.orientation - screen + 360) % 360;
            camera.setDisplayOrientation(angle);
            camera.setPreviewDisplay(s);
            boolean tall = angle % 180 != 0;
            fit(tall ? h : w, tall ? w : h);
            thread = new HandlerThread("barcode");
            thread.start();
            worker = new Handler(thread.getLooper());
            camera.setPreviewCallbackWithBuffer(this);
            camera.addCallbackBuffer(new byte[w * h * 3 / 2]);
            camera.startPreview();
        } catch (Exception e) {
            hint.setText("The camera could not be opened. Go back and type the code instead.");
        }
    }

    /** Fill the screen without stretching the picture. */
    private void fit(int pw, int ph) {
        View root = (View) view.getParent();
        double k = Math.max(root.getWidth() / (double) pw, root.getHeight() / (double) ph);
        view.setLayoutParams(new FrameLayout.LayoutParams((int) Math.round(pw * k), (int) Math.round(ph * k), Gravity.CENTER));
    }

    @Override public void surfaceChanged(SurfaceHolder s, int f, int width, int height) {}

    @Override public void surfaceDestroyed(SurfaceHolder s) {
        if (camera != null) {
            camera.setPreviewCallbackWithBuffer(null);
            camera.stopPreview();
            camera.release();
            camera = null;
        }
        if (thread != null) thread.quit();
        thread = null;
    }

    @Override public void onPreviewFrame(final byte[] data, Camera c) {
        if (found || thread == null) return;
        worker.post(new Runnable() {
            @Override public void run() {
                final String code = reader.read(data, w, h);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (camera == null || found) return;
                        if (code == null) { camera.addCallbackBuffer(data); return; }
                        found = true;
                        setResult(RESULT_OK, new Intent().putExtra("code", code));
                        finish();
                    }
                });
            }
        });
    }
}
