package vn.carhome.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;

/**
 * Pure Voice-Only Gemini & 27 Car Commands Overlay (NO PIN, NO Text Input).
 * Triggered by Steering-Wheel Voice Key (2016) or Gemini icon.
 * Records 16kHz mono WAV with auto-silence VAD -> Ubuntu /minai/v1/voice -> executes actions + plays Leda TTS.
 */
public final class VoiceOverlayActivity extends Activity {
    private static final int SAMPLE_RATE = 16000;
    private static final int MAX_RECORD_MS = 9000;
    private static final int SILENCE_STOP_MS = 1600;
    private static final int SPEECH_THRESHOLD = 950;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView statusTv;
    private TextView youTv;
    private TextView ansTv;
    private Button micBtn;

    private volatile boolean recording = false;
    private volatile boolean closed = false;
    private AudioRecord recorder;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MainActivity.applyFullScreen(this);
        buildUi();
        playChimeAndStart();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!recording) {
            playChimeAndStart();
        }
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xCC02060F);
        root.setOnClickListener(v -> finish());

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(40, 30, 40, 30);
        card.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF50B1529);
        bg.setCornerRadius(28f);
        bg.setStroke(2, 0xFF7DA7F8);
        card.setBackground(bg);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(920, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER;
        root.addView(card, cardLp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("Gemini Voice  •  BEIJING U5 Plus");
        title.setTypeface(Lang.fontBold(this));
        title.setTextColor(0xFF7DA7F8);
        title.setTextSize(20);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button closeBtn = makePill("Close ✕", 0xFF1E293B, this::finish);
        head.addView(closeBtn);
        card.addView(head);

        statusTv = new TextView(this);
        statusTv.setTypeface(Lang.fontBold(this));
        statusTv.setTextColor(0xFF4ADE80);
        statusTv.setTextSize(22);
        statusTv.setGravity(Gravity.CENTER);
        statusTv.setPadding(0, 22, 0, 12);
        statusTv.setText("Listening... Speak now");
        card.addView(statusTv);

        youTv = new TextView(this);
        youTv.setTypeface(Lang.fontRegular(this));
        youTv.setTextColor(0xFFB8C9E6);
        youTv.setTextSize(17);
        youTv.setGravity(Gravity.CENTER);
        youTv.setPadding(16, 8, 16, 8);
        youTv.setText("Speak any car command or \"Hey Gemini...\"");
        card.addView(youTv);

        ansTv = new TextView(this);
        ansTv.setTypeface(Lang.fontRegular(this));
        ansTv.setTextColor(Color.WHITE);
        ansTv.setTextSize(18);
        ansTv.setGravity(Gravity.CENTER);
        ansTv.setPadding(20, 18, 20, 18);
        GradientDrawable ansBg = new GradientDrawable();
        ansBg.setColor(0xFF0C162C);
        ansBg.setCornerRadius(18f);
        ansBg.setStroke(1, 0x447DA7F8);
        ansTv.setBackground(ansBg);
        LinearLayout.LayoutParams ansLp = new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT);
        ansLp.setMargins(0, 12, 0, 20);
        card.addView(ansTv, ansLp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);

        micBtn = makePill("Stop & Send", 0xFF1D4ED8, () -> {
            if (recording) {
                recording = false;
            } else {
                startRecording();
            }
        });
        btnRow.addView(micBtn);
        card.addView(btnRow);

        setContentView(root);
    }

    private Button makePill(String label, int color, Runnable click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTypeface(Lang.fontBold(this));
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setPadding(32, 14, 32, 14);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(24f);
        b.setBackground(gd);
        b.setOnClickListener(v -> click.run());
        return b;
    }

    private void playChimeAndStart() {
        VoiceServerClient.stopTts();
        try {
            MediaPlayer mp = MediaPlayer.create(this, R.raw.minai_ting);
            if (mp != null) {
                mp.setOnCompletionListener(p -> {
                    try { p.release(); } catch (Throwable ignored) {}
                    if (!closed) startRecording();
                });
                mp.start();
                return;
            }
        } catch (Throwable ignored) {}
        startRecording();
    }

    @SuppressLint("MissingPermission")
    private void startRecording() {
        if (recording || closed) return;
        recording = true;
        ui.post(() -> {
            statusTv.setTextColor(0xFF4ADE80);
            statusTv.setText("Listening... Speak now");
            micBtn.setText("Stop & Send");
        });

        new Thread(() -> {
            int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) minBuf = 4096;
            ByteArrayOutputStream pcm = new ByteArrayOutputStream();
            try {
                recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2);
                if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                    recorder = new AudioRecord(MediaRecorder.AudioSource.MIC,
                            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2);
                }
                recorder.startRecording();
                short[] buf = new short[1024];
                long startMs = System.currentTimeMillis();
                long lastSpeechMs = startMs;
                boolean heardSpeech = false;

                while (recording && !closed) {
                    int n = recorder.read(buf, 0, buf.length);
                    if (n > 0) {
                        long sum = 0;
                        for (int i = 0; i < n; i++) {
                            short s = buf[i];
                            pcm.write(s & 0xFF);
                            pcm.write((s >> 8) & 0xFF);
                            sum += Math.abs(s);
                        }
                        int avg = (int) (sum / n);
                        long now = System.currentTimeMillis();
                        if (avg > SPEECH_THRESHOLD) {
                            heardSpeech = true;
                            lastSpeechMs = now;
                        }
                        if (now - startMs > MAX_RECORD_MS) break;
                        if (heardSpeech && (now - lastSpeechMs > SILENCE_STOP_MS)) break;
                    }
                }
            } catch (Throwable t) {
                recording = false;
                ui.post(() -> {
                    statusTv.setTextColor(0xFFF87171);
                    statusTv.setText("Mic error: " + t.getMessage());
                    micBtn.setText("Try Again");
                });
                return;
            } finally {
                recording = false;
                if (recorder != null) {
                    try { recorder.stop(); } catch (Throwable ignored) {}
                    try { recorder.release(); } catch (Throwable ignored) {}
                    recorder = null;
                }
            }

            if (closed) return;
            byte[] rawPcm = pcm.toByteArray();
            if (rawPcm.length < 3200) {
                ui.post(() -> {
                    statusTv.setTextColor(0xFFFBBF24);
                    statusTv.setText("No speech detected");
                    micBtn.setText("Speak Again");
                });
                return;
            }
            byte[] wav = wrapWav(rawPcm, SAMPLE_RATE);
            ui.post(() -> {
                statusTv.setTextColor(0xFF7DA7F8);
                statusTv.setText("Processing voice...");
                micBtn.setText("Speak Again");
            });
            VoiceServerClient.Reply rep = VoiceServerClient.sendVoice(this, wav);
            handleReply(rep);
        }, "U5VoiceRec").start();
    }

    private void handleReply(VoiceServerClient.Reply rep) {
        if (closed) return;
        ui.post(() -> {
            if (!rep.ok) {
                statusTv.setTextColor(0xFFF87171);
                statusTv.setText("Server Error");
                ansTv.setText(rep.error.isEmpty() ? "HTTP " + rep.httpCode : rep.error);
                return;
            }
            statusTv.setTextColor(0xFF4ADE80);
            statusTv.setText("Done");
            if (!rep.you.isEmpty()) {
                youTv.setText(rep.you);
            }
            ansTv.setText(rep.answer.isEmpty() ? "Executed." : rep.answer);

            if (!rep.actions.isEmpty()) {
                VoiceCommandExecutor.executeAll(this, rep.actions);
            }
            VoiceServerClient.playTts(this, rep.ttsUrl, () -> {
                if (!closed && !rep.actions.isEmpty()) {
                    ui.postDelayed(() -> { if (!closed) finish(); }, 900);
                }
            });
        });
    }

    private static byte[] wrapWav(byte[] pcm, int sampleRate) {
        int totalDataLen = pcm.length + 36;
        int byteRate = sampleRate * 2;
        byte[] header = new byte[44];
        header[0] = 'R'; header[1] = 'I'; header[2] = 'F'; header[3] = 'F';
        header[4] = (byte) (totalDataLen & 0xff);
        header[5] = (byte) ((totalDataLen >> 8) & 0xff);
        header[6] = (byte) ((totalDataLen >> 16) & 0xff);
        header[7] = (byte) ((totalDataLen >> 24) & 0xff);
        header[8] = 'W'; header[9] = 'A'; header[10] = 'V'; header[11] = 'E';
        header[12] = 'f'; header[13] = 'm'; header[14] = 't'; header[15] = ' ';
        header[16] = 16; header[17] = 0; header[18] = 0; header[19] = 0;
        header[20] = 1; header[21] = 0;
        header[22] = 1; header[23] = 0;
        header[24] = (byte) (sampleRate & 0xff);
        header[25] = (byte) ((sampleRate >> 8) & 0xff);
        header[26] = (byte) ((sampleRate >> 16) & 0xff);
        header[27] = (byte) ((sampleRate >> 24) & 0xff);
        header[28] = (byte) (byteRate & 0xff);
        header[29] = (byte) ((byteRate >> 8) & 0xff);
        header[30] = (byte) ((byteRate >> 16) & 0xff);
        header[31] = (byte) ((byteRate >> 24) & 0xff);
        header[32] = 2; header[33] = 0;
        header[34] = 16; header[35] = 0;
        header[36] = 'd'; header[37] = 'a'; header[38] = 't'; header[39] = 'a';
        header[40] = (byte) (pcm.length & 0xff);
        header[41] = (byte) ((pcm.length >> 8) & 0xff);
        header[42] = (byte) ((pcm.length >> 16) & 0xff);
        header[43] = (byte) ((pcm.length >> 24) & 0xff);
        byte[] out = new byte[44 + pcm.length];
        System.arraycopy(header, 0, out, 0, 44);
        System.arraycopy(pcm, 0, out, 44, pcm.length);
        return out;
    }

    @Override
    protected void onDestroy() {
        closed = true;
        recording = false;
        super.onDestroy();
    }
}
