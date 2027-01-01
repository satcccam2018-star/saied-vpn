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
import android.util.Log;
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
 * دوربین ثبت وقایع (DVR) و کنترل زنده دوربین ۳۶۰ درجه خودروی BAIC U5 Plus (Adayo / C40D).
 * - نمایش زنده Camera2 (پیش‌فرض Camera ID 5 با 31 FPS و امکان تعویض بین دوربین‌های 5، 0، 10 و USB)
 * - ضبط حلقه‌ای پیوسته MP4 روی فلش USB یا حافظه داخلی (قطعات ۳ دقیقه‌ای + پاک‌سازی خودکار قدیمی‌ترین فایل)
 * - تغییر زنده ۶ زاویه دوربین ۳۶۰ (mode 503, func 417: جلو=0، عقب=1، چپ جلو=2، راست جلو=3، چپ عقب=4، راست عقب=5)
 */
public final class DvrActivity extends Activity {
    private static final String TAG = "CarHomeDVR";
    private static final long CLIP_MS = 3 * 60 * 1000L; // قطعات ۳ دقیقه‌ای
    private static final long MIN_FREE_BYTES = 500L * 1024 * 1024; // حداقل ۵۰۰ مگابایت فضای آزاد

    private final List<String> cameraIds = new ArrayList<>();
    private final List<File> storageRoots = new ArrayList<>();
    private int camIdx = 0;
    private int storageIdx = 0;
    private boolean recording = false;

    private TextureView preview;
    private TextView statusView;
    private Button recBtn;

    private HandlerThread camThread;
    private Handler camHandler;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private MediaRecorder recorder;
    private final Runnable rotateClip = this::rotateRecording;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        MainActivity.fullScreen(this);
        scanCameras();
        scanStorages();

        camThread = new HandlerThread("CarHomeDvrCam");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#070B12"));

        // پیش‌نمایش زنده تمام‌صفحه Camera2
        preview = new TextureView(this);
        preview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { openCamera(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { closeCamera(); return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });
        root.addView(preview, new FrameLayout.LayoutParams(-1, -1));

        // نوار وضعیت بالا
        statusView = new TextView(this);
        statusView.setTextColor(Color.WHITE);
        statusView.setTextSize(15);
        statusView.setPadding(24, 12, 24, 12);
        statusView.setBackgroundColor(0xAA0B1120);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        root.addView(statusView, topLp);

        // پنل کنترل پایین: زاویه‌های ۳۶۰ + دکمه‌های ضبط روی فلش
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(18, 12, 18, 16);
        panel.setBackgroundColor(0xCC0B1120);

        // ردیف ۱: ۸ دوربین و نمای قابل انتخاب داخل پنجره دوربین ضبط
        LinearLayout angles = new LinearLayout(this);
        angles.setOrientation(LinearLayout.HORIZONTAL);
        angles.setGravity(Gravity.CENTER);
        String[] camNames = {"۱. جلو", "۲. عقب", "۳. چپ جلو", "۴. راست جلو", "۵. چپ عقب", "۶. راست عقب", "۷. ۳۶۰ چهارگانه", "۸. دوربین ثبت"};
        int[] camModes = {0, 1, 2, 3, 4, 5, -5, -10};
        for (int i = 0; i < camNames.length; i++) {
            final int mode = camModes[i];
            final String nm = camNames[i];
            angles.addView(makeBtn(nm, i < 6 ? "#1E293B" : "#1D4ED8", () -> {
                if (mode >= 0) {
                    switchCameraById(AdayoCanbus.CAM_AVM_LIVE);
                    AdayoCanbus.setAvmAngle(mode);
                } else if (mode == -5) {
                    switchCameraById(AdayoCanbus.CAM_AVM_LIVE);
                    AdayoCanbus.setAvmOpen(this, true);
                } else {
                    String nextId = "0".equals(currentCamId()) ? "10" : "0";
                    switchCameraById(nextId);
                }
                Toast.makeText(this, "دوربین فعال: " + nm, Toast.LENGTH_SHORT).show();
            }));
        }
        panel.addView(angles);

        // ردیف ۲: ضبط روی فلش، تغییر دوربین، انتخاب حافظه، باز کردن ۳۶۰ فابریک، بازگشت
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, 10, 0, 0);

        recBtn = makeBtn("● شروع ضبط روی فلش", "#DC2626", this::toggleRecord);
        actions.addView(recBtn);
        actions.addView(makeBtn("تغییر دوربین (5/0/10)", "#1D4ED8", () -> {
            if (cameraIds.isEmpty()) return;
            stopRecording();
            closeCamera();
            camIdx = (camIdx + 1) % cameraIds.size();
            updateStatus();
            openCamera();
        }));
        actions.addView(makeBtn("تغییر فلش / حافظه", "#0F766E", () -> {
            if (storageRoots.isEmpty()) return;
            stopRecording();
            storageIdx = (storageIdx + 1) % storageRoots.size();
            updateStatus();
        }));
        actions.addView(makeBtn("۳۶۰ فابریک", "#334155", () -> AdayoCanbus.setAvmOpen(this, true)));
        actions.addView(makeBtn("بازگشت ✕", "#475569", this::finish));
        panel.addView(actions);

        FrameLayout.LayoutParams botLp = new FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        botLp.gravity = Gravity.BOTTOM;
        root.addView(panel, botLp);

        setContentView(root);
        updateStatus();
    }

    private Button makeBtn(String text, String hexBg, Runnable onClick) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(14);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(hexBg));
        gd.setCornerRadius(16);
        b.setBackground(gd);
        b.setPadding(20, 10, 20, 10);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(6, 0, 6, 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private String currentCamId() {
        return cameraIds.isEmpty() ? AdayoCanbus.CAM_AVM_LIVE : cameraIds.get(camIdx);
    }

    private void switchCameraById(String targetId) {
        int idx = cameraIds.indexOf(targetId);
        if (idx < 0 || idx == camIdx) return;
        boolean wasRec = recording;
        stopRecording();
        closeCamera();
        camIdx = idx;
        updateStatus();
        openCamera();
        if (wasRec) camHandler.postDelayed(() -> runOnUiThread(() -> { if (!recording) startRecording(); }), 600);
    }

    private void scanCameras() {
        cameraIds.clear();
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            if (cm != null) {
                String[] ids = cm.getCameraIdList();
                // اولویت با Camera ID 5 (جریان زنده ۳۶۰ با 31 FPS روی بایک U5 Plus)
                for (String id : ids) if (AdayoCanbus.CAM_AVM_LIVE.equals(id)) cameraIds.add(id);
                for (String id : ids) if (!cameraIds.contains(id)) cameraIds.add(id);
            }
        } catch (Exception e) {
            Log.w(TAG, "scanCameras: " + e);
        }
        if (cameraIds.isEmpty()) cameraIds.addAll(Arrays.asList(AdayoCanbus.CAM_IDS));
    }

    private void scanStorages() {
        storageRoots.clear();
        // جستجوی خودکار فلش USB متصل‌شده زیر /storage
        File stDir = new File("/storage");
        File[] list = stDir.listFiles();
        if (list != null) {
            for (File f : list) {
                String n = f.getName();
                if ("self".equals(n) || "emulated".equals(n)) continue;
                if (f.isDirectory() && f.canWrite()) storageRoots.add(new File(f, "CarHome_DVR"));
            }
        }
        File[] ext = getExternalFilesDirs(Environment.DIRECTORY_MOVIES);
        if (ext != null) {
            for (File f : ext) if (f != null) storageRoots.add(new File(f, "CarHome_DVR"));
        }
        if (storageRoots.isEmpty()) storageRoots.add(new File(getFilesDir(), "CarHome_DVR"));
    }

    private void updateStatus() {
        String cam = cameraIds.isEmpty() ? "-" : cameraIds.get(camIdx);
        File dir = storageRoots.get(storageIdx);
        File parent = dir.exists() ? dir : dir.getParentFile();
        long freeMb = parent != null ? parent.getUsableSpace() / (1024 * 1024) : 0;
        String state = recording ? "● در حال ضبط حلقه‌ای (۳ دقیقه‌ای)" : "آماده ضبط";
        statusView.setText("دوربین ضبط (خودکار روی فلش) · CAM " + cam + "  |  " + state + "  |  مسیر: " + dir.getAbsolutePath() + " (" + freeMb + " MB خالی)");
        if (recBtn != null) recBtn.setText(recording ? "■ توقف ضبط" : "● شروع ضبط روی فلش");
    }

    @SuppressLint("MissingPermission")
    private void openCamera() {
        if (cameraIds.isEmpty() || !preview.isAvailable()) return;
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            if (cm == null) return;
            String id = cameraIds.get(camIdx);
            cm.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice cd) {
                    camera = cd;
                    startPreview(null);
                    runOnUiThread(() -> { if (!recording) startRecording(); });
                }
                @Override public void onDisconnected(CameraDevice cd) { cd.close(); camera = null; }
                @Override public void onError(CameraDevice cd, int err) {
                    cd.close();
                    camera = null;
                    runOnUiThread(() -> Toast.makeText(DvrActivity.this, "دوربین " + id + " در دسترس نیست (کد " + err + ")", Toast.LENGTH_SHORT).show());
                }
            }, camHandler);
        } catch (Exception e) {
            Log.w(TAG, "openCamera: " + e);
        }
    }

    private void startPreview(Surface recordSurface) {
        if (camera == null || !preview.isAvailable()) return;
        try {
            SurfaceTexture st = preview.getSurfaceTexture();
            st.setDefaultBufferSize(1280, 720);
            Surface prevSurface = new Surface(st);
            List<Surface> targets = new ArrayList<>();
            targets.add(prevSurface);
            if (recordSurface != null) targets.add(recordSurface);

            CaptureRequest.Builder req = camera.createCaptureRequest(
                    recordSurface != null ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW);
            req.addTarget(prevSurface);
            if (recordSurface != null) req.addTarget(recordSurface);

            camera.createCaptureSession(targets, new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    session = s;
                    try {
                        session.setRepeatingRequest(req.build(), null, camHandler);
                        if (recordSurface != null && recorder != null) {
                            recorder.start();
                            recording = true;
                            camHandler.removeCallbacks(rotateClip);
                            camHandler.postDelayed(rotateClip, CLIP_MS);
                            runOnUiThread(DvrActivity.this::updateStatus);
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "repeatingRequest: " + e);
                    }
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) {
                    runOnUiThread(() -> Toast.makeText(DvrActivity.this, "خطا در راه‌اندازی تصویر دوربین", Toast.LENGTH_SHORT).show());
                }
            }, camHandler);
        } catch (Exception e) {
            Log.w(TAG, "startPreview: " + e);
        }
    }

    private void toggleRecord() {
        if (recording) {
            stopRecording();
            startPreview(null);
        } else {
            startRecording();
        }
    }

    private void startRecording() {
        if (camera == null) {
            Toast.makeText(this, "اول تصویر دوربین باید باز باشد", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            File dir = storageRoots.get(storageIdx);
            if (!dir.exists()) dir.mkdirs();
            cleanupLoop(dir);
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            File out = new File(dir, "DVR_" + stamp + ".mp4");

            recorder = new MediaRecorder();
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setOutputFile(out.getAbsolutePath());
            recorder.setVideoEncodingBitRate(4_000_000);
            recorder.setVideoFrameRate(25);
            recorder.setVideoSize(1280, 720);
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            recorder.prepare();
            startPreview(recorder.getSurface());
        } catch (Exception e) {
            Log.w(TAG, "startRecording: " + e);
            stopRecording();
            Toast.makeText(this, "خطا در شروع ضبط روی حافظه: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void rotateRecording() {
        if (!recording) return;
        stopRecording();
        startRecording();
    }

    private void stopRecording() {
        camHandler.removeCallbacks(rotateClip);
        recording = false;
        if (recorder != null) {
            try { recorder.stop(); } catch (Exception ignored) { }
            try { recorder.reset(); recorder.release(); } catch (Exception ignored) { }
            recorder = null;
        }
        runOnUiThread(this::updateStatus);
    }

    /** پاک‌سازی خودکار قدیمی‌ترین فایل ضبط‌شده وقتی فضای خالی فلش زیر ۵۰۰ مگابایت برود */
    private void cleanupLoop(File dir) {
        File[] files = dir.listFiles((d, name) -> name.endsWith(".mp4"));
        if (files == null || files.length == 0) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (File f : files) {
            if (dir.getUsableSpace() >= MIN_FREE_BYTES) break;
            f.delete();
        }
    }

    private void closeCamera() {
        stopRecording();
        if (session != null) { try { session.close(); } catch (Exception ignored) { } session = null; }
        if (camera != null) { try { camera.close(); } catch (Exception ignored) { } camera = null; }
    }

    @Override protected void onPause() {
        closeCamera();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        MainActivity.fullScreen(this);
        if (preview.isAvailable() && camera == null) openCamera();
    }

    @Override protected void onDestroy() {
        closeCamera();
        if (camThread != null) camThread.quitSafely();
        super.onDestroy();
    }
}
