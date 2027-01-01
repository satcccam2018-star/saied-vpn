package vn.carhome.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * دوربین ثبت وقایع (DVR) و کنترل ۸ نمای دوربین ۳۶۰ درجه BAIC U5 Plus.
 * - انتخاب مستقیم بین تمام دوربین‌های فیزیکی Camera2 (5، 0، 10 و USB) + ۶ زاویه CAN (mode 503, func 417)
 * - ضبط حلقه‌ای خودکار MP4 روی فلش USB (قطعات ۳ دقیقه‌ای + پاک‌سازی خودکار قدیمی‌ترین فایل زیر ۵۰۰ مگابایت)
 */
public final class DvrActivity extends Activity {
    private static final long CLIP_MS = 3 * 60 * 1000L;
    private static final long MIN_FREE_BYTES = 500L * 1024 * 1024;

    private final List<String> cameraIds = new ArrayList<>();
    private final List<File> storageRoots = new ArrayList<>();
    private int camIdx = 0;
    private int storageIdx = 0;
    private boolean recording = false;

    private TextureView preview;
    private TextView statusTv;
    private Button recBtn;

    private HandlerThread camThread;
    private Handler camHandler;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private MediaRecorder recorder;
    private final Runnable rotateTask = this::rotateClip;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MainActivity.applyFullScreen(this);
        scanCameras();
        scanStorages();

        camThread = new HandlerThread("U5DvrCam");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF070B12);

        preview = new TextureView(this);
        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { openCamera(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { closeCamera(); return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });
        root.addView(preview, new FrameLayout.LayoutParams(-1, -1));

        // نوار وضعیت بالا
        statusTv = new TextView(this);
        statusTv.setTypeface(Lang.fontBold(this));
        statusTv.setTextColor(Color.WHITE);
        statusTv.setTextSize(15);
        statusTv.setPadding(24, 12, 24, 12);
        statusTv.setBackgroundColor(0xBB0B1120);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        root.addView(statusTv, topLp);

        // پنل کنترل پایین
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(16, 12, 16, 14);
        panel.setBackgroundColor(0xCC0B1120);

        // ردیف ۱: ۸ دوربین / زاویه قابل انتخاب
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER);
        String[] labels = {
                Lang.t(this, "۱. جلو", "1. Front"),
                Lang.t(this, "۲. عقب", "2. Rear"),
                Lang.t(this, "۳. چپ جلو", "3. FL"),
                Lang.t(this, "۴. راست جلو", "4. FR"),
                Lang.t(this, "۵. چپ عقب", "5. RL"),
                Lang.t(this, "۶. راست عقب", "6. RR"),
                Lang.t(this, "۷. دوربین ۰", "7. Cam 0"),
                Lang.t(this, "۸. دوربین ۱۰", "8. Cam 10")
        };
        int[] modes = {0, 1, 2, 3, 4, 5, -1, -2};
        for (int i = 0; i < labels.length; i++) {
            final int m = modes[i];
            final String lbl = labels[i];
            row1.addView(makeBtn(lbl, i < 6 ? 0xFF1E293B : 0xFF1D4ED8, () -> {
                if (m >= 0) {
                    selectCameraId("5");
                    VehicleBridge.setAvmAngle(m);
                } else if (m == -1) {
                    selectCameraId("0");
                } else {
                    selectCameraId("10");
                }
                Toast.makeText(this, lbl, Toast.LENGTH_SHORT).show();
                updateStatus();
            }));
        }
        panel.addView(row1);

        // ردیف ۲: کنترل ضبط روی فلش + تعویض لنز فیزیکی + بستن
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER);
        row2.setPadding(0, 10, 0, 0);

        recBtn = makeBtn(Lang.t(this, "● شروع ضبط روی فلش", "● Start USB Record"), 0xFFDC2626, this::toggleRecording);
        row2.addView(recBtn);

        row2.addView(makeBtn(Lang.t(this, "تعویض لنز بعدی", "Next Lens"), 0xFF0284C7, () -> {
            if (cameraIds.isEmpty()) return;
            camIdx = (camIdx + 1) % cameraIds.size();
            reopenCamera();
        }));

        row2.addView(makeBtn(Lang.t(this, "تغییر مسیر فلش", "Switch Storage"), 0xFF475569, () -> {
            if (storageRoots.isEmpty()) return;
            storageIdx = (storageIdx + 1) % storageRoots.size();
            updateStatus();
        }));

        row2.addView(makeBtn(Lang.t(this, "بستن دوربین ۳۶۰", "Close 360"), 0xFF334155, () -> {
            VehicleBridge.setAvmOpen(this, false);
            finish();
        }));

        panel.addView(row2);
        FrameLayout.LayoutParams botLp = new FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        botLp.gravity = Gravity.BOTTOM;
        root.addView(panel, botLp);

        setContentView(root);
        updateStatus();
    }

    private Button makeBtn(String text, int color, Runnable click) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTypeface(Lang.fontBold(this));
        b.setTextColor(Color.WHITE);
        b.setTextSize(13);
        b.setPadding(16, 10, 16, 10);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(16f);
        b.setBackground(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(6, 0, 6, 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> click.run());
        return b;
    }

    private void scanCameras() {
        cameraIds.clear();
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            if (cm != null) {
                String[] ids = cm.getCameraIdList();
                // اولویت دوربین ۵ (AVM زنده) سپس ۰ و ۱۰ و بقیه
                for (String pref : new String[]{"5", "0", "10"}) {
                    for (String id : ids) if (pref.equals(id) && !cameraIds.contains(id)) cameraIds.add(id);
                }
                for (String id : ids) if (!cameraIds.contains(id)) cameraIds.add(id);
            }
        } catch (Throwable ignored) {}
    }

    private void scanStorages() {
        storageRoots.clear();
        File storageDir = new File("/storage");
        File[] list = storageDir.listFiles();
        if (list != null) {
            for (File f : list) {
                String n = f.getName();
                if ("emulated".equals(n) || "self".equals(n)) continue;
                if (f.isDirectory() && f.canWrite()) {
                    storageRoots.add(new File(f, "U5Plus_DVR"));
                }
            }
        }
        File fallback = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "U5Plus_DVR");
        storageRoots.add(fallback);
    }

    private void selectCameraId(String target) {
        for (int i = 0; i < cameraIds.size(); i++) {
            if (target.equals(cameraIds.get(i))) {
                if (camIdx != i) {
                    camIdx = i;
                    reopenCamera();
                }
                return;
            }
        }
    }

    private void reopenCamera() {
        boolean wasRec = recording;
        closeCamera();
        openCamera();
        if (wasRec) camHandler.postDelayed(this::startRecording, 700);
        updateStatus();
    }

    @SuppressLint("MissingPermission")
    private void openCamera() {
        if (cameraIds.isEmpty() || !preview.isAvailable()) return;
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            if (cm == null) return;
            String id = cameraIds.get(camIdx);
            cm.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice cam) {
                    camera = cam;
                    startPreviewOnly();
                }
                @Override public void onDisconnected(CameraDevice cam) { closeCamera(); }
                @Override public void onError(CameraDevice cam, int err) { closeCamera(); }
            }, camHandler);
        } catch (Throwable t) {
            runOnUiThread(() -> Toast.makeText(this, "خطای دوربین: " + t.getMessage(), Toast.LENGTH_SHORT).show());
        }
    }

    private void startPreviewOnly() {
        if (camera == null || !preview.isAvailable()) return;
        try {
            SurfaceTexture st = preview.getSurfaceTexture();
            st.setDefaultBufferSize(1280, 720);
            Surface s = new Surface(st);
            CaptureRequest.Builder req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            req.addTarget(s);
            camera.createCaptureSession(Arrays.asList(s), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession ses) {
                    session = ses;
                    try { session.setRepeatingRequest(req.build(), null, camHandler); } catch (Throwable ignored) {}
                }
                @Override public void onConfigureFailed(CameraCaptureSession ses) {}
            }, camHandler);
        } catch (Throwable ignored) {}
    }

    private void toggleRecording() {
        if (recording) stopRecording();
        else startRecording();
    }

    private void startRecording() {
        if (camera == null || !preview.isAvailable() || storageRoots.isEmpty()) return;
        try {
            File dir = storageRoots.get(storageIdx);
            if (!dir.exists()) dir.mkdirs();
            pruneOldClips(dir);
            String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File out = new File(dir, "U5_DVR_" + ts + ".mp4");

            recorder = new MediaRecorder();
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setOutputFile(out.getAbsolutePath());
            recorder.setVideoEncodingBitRate(4_500_000);
            recorder.setVideoFrameRate(25);
            recorder.setVideoSize(1280, 720);
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            recorder.prepare();

            SurfaceTexture st = preview.getSurfaceTexture();
            st.setDefaultBufferSize(1280, 720);
            Surface prevSurf = new Surface(st);
            Surface recSurf = recorder.getSurface();

            CaptureRequest.Builder req = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
            req.addTarget(prevSurf);
            req.addTarget(recSurf);

            camera.createCaptureSession(Arrays.asList(prevSurf, recSurf), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession ses) {
                    session = ses;
                    try {
                        session.setRepeatingRequest(req.build(), null, camHandler);
                        recorder.start();
                        recording = true;
                        camHandler.removeCallbacks(rotateTask);
                        camHandler.postDelayed(rotateTask, CLIP_MS);
                        runOnUiThread(() -> {
                            recBtn.setText(Lang.t(DvrActivity.this, "■ توقف ضبط", "■ Stop Recording"));
                            updateStatus();
                        });
                    } catch (Throwable ignored) {}
                }
                @Override public void onConfigureFailed(CameraCaptureSession ses) {}
            }, camHandler);
        } catch (Throwable t) {
            runOnUiThread(() -> Toast.makeText(this, "خطای ضبط: " + t.getMessage(), Toast.LENGTH_SHORT).show());
        }
    }

    private void rotateClip() {
        if (!recording) return;
        stopRecording();
        startRecording();
    }

    private void stopRecording() {
        recording = false;
        camHandler.removeCallbacks(rotateTask);
        if (recorder != null) {
            try { recorder.stop(); } catch (Throwable ignored) {}
            try { recorder.release(); } catch (Throwable ignored) {}
            recorder = null;
        }
        startPreviewOnly();
        runOnUiThread(() -> {
            recBtn.setText(Lang.t(this, "● شروع ضبط روی فلش", "● Start USB Record"));
            updateStatus();
        });
    }

    private void pruneOldClips(File dir) {
        try {
            File[] files = dir.listFiles((d, n) -> n.endsWith(".mp4"));
            if (files == null || files.length < 3) return;
            Arrays.sort(files, Comparator.comparingLong(File::lastModified));
            int idx = 0;
            while (dir.getUsableSpace() < MIN_FREE_BYTES && idx < files.length - 1) {
                files[idx++].delete();
            }
        } catch (Throwable ignored) {}
    }

    private void updateStatus() {
        String camId = cameraIds.isEmpty() ? "-" : cameraIds.get(camIdx);
        String path = storageRoots.isEmpty() ? "-" : storageRoots.get(storageIdx).getAbsolutePath();
        String recState = recording ? Lang.t(this, "● در حال ضبط حلقه‌ای", "● REC") : Lang.t(this, "آماده ضبط", "Standby");
        statusTv.setText(Lang.t(this,
                "دوربین ضبط U5 Plus  |  لنز: " + camId + " (کل لنزها: " + cameraIds + ")  |  " + recState + "  |  ذخیره: " + path,
                "U5 Plus DVR | Cam: " + camId + " | " + recState + " | Save: " + path));
    }

    private void closeCamera() {
        recording = false;
        if (camHandler != null) camHandler.removeCallbacks(rotateTask);
        if (recorder != null) {
            try { recorder.stop(); } catch (Throwable ignored) {}
            try { recorder.release(); } catch (Throwable ignored) {}
            recorder = null;
        }
        if (session != null) {
            try { session.close(); } catch (Throwable ignored) {}
            session = null;
        }
        if (camera != null) {
            try { camera.close(); } catch (Throwable ignored) {}
            camera = null;
        }
    }

    @Override
    protected void onDestroy() {
        closeCamera();
        if (camThread != null) camThread.quitSafely();
        super.onDestroy();
    }
}
