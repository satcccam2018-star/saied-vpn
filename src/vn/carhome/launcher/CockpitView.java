package vn.carhome.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Exact BEIJING — Drive the Future 4-Card OEM English Cockpit View (1776x720 / 1920x720).
 * - Card 1: BEIJING logo + luminous blue waves + Live Speedometer (KM/H) + P R N D S gear bar
 * - Card 2: Clock + Date + Gemini AI chip + Front-lit U5 Plus + 6 OEM Icons (Neshan, Telewebion, DVR 360, Gemini, Phone, Apps)
 * - Card 3: Music player + blue wave artwork + transport controls + Radio / Gallery / CarPlay chips
 * - Card 4: Vehicle top-down view + 4 circular controls (Window, Lock, AC, Settings)
 * - Bottom curved glowing-blue OEM bar: Home, Back, DVR | < 22.0°C | Fan | 22.0°C > | Defrost F/R, Volume
 */
public final class CockpitView extends View {
    public interface Listener {
        void onAction(String id);
    }

    private static final class HitBox {
        final String id;
        final RectF rect;
        HitBox(String id, RectF rect) { this.id = id; this.rect = rect; }
    }

    private final Listener listener;
    private final List<HitBox> hits = new ArrayList<>();
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pBmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private Bitmap carFrontBmp;
    private Bitmap carTopBmp;
    private Bitmap musicWaveBmp;

    private int speedKmh = 0;
    private float smoothSpeed = 0f;
    private String gearLabel = "P";
    private boolean doorsLocked = false;
    private boolean acOn = false;
    private boolean playing = false;
    private float acTemp = 22.0f;
    private String pressedId = null;

    public CockpitView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        pStroke.setStyle(Paint.Style.STROKE);
        pStroke.setStrokeCap(Paint.Cap.ROUND);
        pStroke.setStrokeJoin(Paint.Join.ROUND);
        try { carFrontBmp = BitmapFactory.decodeResource(getResources(), R.drawable.car_front); } catch (Throwable ignored) {}
        try { carTopBmp = BitmapFactory.decodeResource(getResources(), R.drawable.car_top); } catch (Throwable ignored) {}
        try { musicWaveBmp = BitmapFactory.decodeResource(getResources(), R.drawable.music_wave); } catch (Throwable ignored) {}
    }

    public void updateTelemetry(int speed, String gear) {
        this.speedKmh = Math.max(0, Math.min(240, speed));
        this.gearLabel = gear == null ? "P" : gear;
        this.smoothSpeed += (this.speedKmh - this.smoothSpeed) * 0.35f;
        if (Math.abs(this.speedKmh - this.smoothSpeed) < 0.5f) this.smoothSpeed = this.speedKmh;
        invalidate();
    }

    public void setDoorsLocked(boolean locked) { this.doorsLocked = locked; invalidate(); }
    public void setAcState(boolean on, float temp) { this.acOn = on; this.acTemp = temp; invalidate(); }
    public void setPlaying(boolean play) { this.playing = play; invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        hits.clear();
        // Deep midnight navy OEM background
        pFill.setShader(new RadialGradient(w * 0.5f, 0f, w * 0.7f,
                new int[]{0xFF071226, 0xFF02050C, 0xFF000205}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, pFill);
        pFill.setShader(null);

        float padX = w * 0.015f;
        float topH = h * 0.055f;
        float botH = h * 0.115f;
        float botY = h - botH - h * 0.018f;
        float cardY = topH + h * 0.01f;
        float cardH = botY - cardY - h * 0.018f;
        float gap = w * 0.009f;
        float usableW = w - padX * 2f - gap * 3f;

        float w1 = usableW * 0.195f;
        float w2 = usableW * 0.385f;
        float w3 = usableW * 0.200f;
        float w4 = usableW * 0.220f;

        float x1 = padX;
        float x2 = x1 + w1 + gap;
        float x3 = x2 + w2 + gap;
        float x4 = x3 + w3 + gap;

        drawStatusBar(c, w, topH, padX);
        drawCard1Beijing(c, new RectF(x1, cardY, x1 + w1, cardY + cardH));
        drawCard2Hero(c, new RectF(x2, cardY, x2 + w2, cardY + cardH));
        drawCard3Music(c, new RectF(x3, cardY, x3 + w3, cardY + cardH));
        drawCard4Vehicle(c, new RectF(x4, cardY, x4 + w4, cardY + cardH));
        drawBottomBar(c, new RectF(padX, botY, w - padX, botY + botH));
    }

    private void drawStatusBar(Canvas c, int w, float topH, float padX) {
        SimpleDateFormat tf = new SimpleDateFormat("HH:mm", Locale.US);
        tf.setTimeZone(TimeZone.getTimeZone("Asia/Tehran"));
        String hm = tf.format(new Date());

        pText.setTypeface(Lang.fontRegular(getContext()));
        pText.setTextAlign(Paint.Align.RIGHT);
        pText.setTextSize(topH * 0.56f);
        pText.setColor(0xFFC5D6F5);
        c.drawText(hm, w - padX - 8f, topH * 0.78f, pText);
    }

    private void drawOemCard(Canvas c, RectF r) {
        pFill.setShader(new LinearGradient(r.left, r.top, r.right, r.bottom,
                0xE00A1326, 0xF2040914, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, 22f, 22f, pFill);
        pFill.setShader(null);
        pStroke.setStrokeWidth(1.5f);
        pStroke.setColor(0x447DA7F8);
        c.drawRoundRect(r, 22f, 22f, pStroke);
    }

    private void drawCard1Beijing(Canvas c, RectF r) {
        drawOemCard(c, r);

        // Luminous blue decorative curves
        c.save();
        Path clip = new Path();
        clip.addRoundRect(r, 22f, 22f, Path.Direction.CW);
        c.clipPath(clip);
        pStroke.setStrokeWidth(5f);
        pStroke.setColor(0x4460A5FA);
        Path wave1 = new Path();
        wave1.moveTo(r.left - 15f, r.top + r.height() * 0.28f);
        wave1.quadTo(r.centerX(), r.top + r.height() * 0.12f, r.right + 15f, r.top + r.height() * 0.06f);
        c.drawPath(wave1, pStroke);

        pStroke.setStrokeWidth(7f);
        pStroke.setColor(0x553B82F6);
        Path wave2 = new Path();
        wave2.moveTo(r.left - 15f, r.bottom - r.height() * 0.16f);
        wave2.quadTo(r.centerX(), r.bottom - r.height() * 0.34f, r.right + 15f, r.bottom - r.height() * 0.38f);
        c.drawPath(wave2, pStroke);
        c.restore();

        // BEIJING Logo + subtitle
        pText.setTypeface(Lang.fontDigital(getContext()));
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setLetterSpacing(0.22f);
        pText.setTextSize(r.width() * 0.115f);
        pText.setColor(0xFFE8F0FF);
        c.drawText("BEIJING", r.centerX(), r.top + r.height() * 0.15f, pText);

        pText.setLetterSpacing(0.05f);
        pText.setTypeface(Lang.fontRegular(getContext()));
        pText.setTextSize(r.width() * 0.062f);
        pText.setColor(0xFF8FA6CC);
        c.drawText("Drive the Future", r.centerX(), r.top + r.height() * 0.22f, pText);
        pText.setLetterSpacing(0f);

        // Live Speedometer Arc
        float cx = r.centerX();
        float cy = r.top + r.height() * 0.62f;
        float rad = Math.min(r.width() * 0.34f, r.height() * 0.20f);
        RectF arcR = new RectF(cx - rad, cy - rad, cx + rad, cy + rad);

        pStroke.setStrokeWidth(10f);
        pStroke.setColor(0x2A7DA7F8);
        c.drawArc(arcR, 135f, 270f, false, pStroke);

        float sweep = Math.min(270f, (smoothSpeed / 220f) * 270f);
        pStroke.setStrokeWidth(10f);
        pStroke.setColor(smoothSpeed > 120 ? 0xFFF97316 : 0xFF60A5FA);
        c.drawArc(arcR, 135f, Math.max(6f, sweep), false, pStroke);

        pText.setTypeface(Lang.fontBold(getContext()));
        pText.setTextSize(rad * 0.78f);
        pText.setColor(Color.WHITE);
        c.drawText(String.valueOf(Math.round(smoothSpeed)), cx, cy + rad * 0.18f, pText);

        pText.setTextSize(rad * 0.23f);
        pText.setColor(0xFF7DA7F8);
        c.drawText("KM/H", cx, cy + rad * 0.50f, pText);

        // Gear Strip (P R N D S)
        float gw = r.width() * 0.76f;
        float gh = r.height() * 0.085f;
        RectF gearR = new RectF(cx - gw * 0.5f, r.bottom - gh - r.height() * 0.055f, cx + gw * 0.5f, r.bottom - r.height() * 0.055f);
        pFill.setColor(0xBF060D1C);
        c.drawRoundRect(gearR, gh * 0.5f, gh * 0.5f, pFill);
        pStroke.setStrokeWidth(1.2f);
        pStroke.setColor(0x387DA7F8);
        c.drawRoundRect(gearR, gh * 0.5f, gh * 0.5f, pStroke);

        String[] gears = {"P", "R", "N", "D", "S"};
        float step = gw / gears.length;
        for (int i = 0; i < gears.length; i++) {
            boolean act = gears[i].equals(gearLabel);
            pText.setTypeface(act ? Lang.fontBold(getContext()) : Lang.fontRegular(getContext()));
            pText.setTextSize(act ? gh * 0.54f : gh * 0.44f);
            pText.setColor(act ? 0xFF7DA7F8 : 0xFF52678A);
            c.drawText(gears[i], gearR.left + step * (i + 0.5f), gearR.centerY() + gh * 0.17f, pText);
        }
    }

    private void drawCard2Hero(Canvas c, RectF r) {
        drawOemCard(c, r);

        // Clock & Date top-left
        SimpleDateFormat tf = new SimpleDateFormat("HH:mm", Locale.US);
        SimpleDateFormat df = new SimpleDateFormat("EEE, MMM d", Locale.US);
        TimeZone tz = TimeZone.getTimeZone("Asia/Tehran");
        tf.setTimeZone(tz);
        df.setTimeZone(tz);
        Date now = new Date();

        pText.setTypeface(Lang.fontRegular(getContext()));
        pText.setTextAlign(Paint.Align.LEFT);
        pText.setTextSize(r.height() * 0.115f);
        pText.setColor(0xFFEEF4FF);
        c.drawText(tf.format(now), r.left + 26f, r.top + r.height() * 0.15f, pText);

        pText.setTextSize(r.height() * 0.044f);
        pText.setColor(0xFF8FA6CC);
        c.drawText(df.format(now), r.left + 28f, r.top + r.height() * 0.215f, pText);

        // Gemini AI chip top-right
        RectF aiChip = new RectF(r.right - 132f, r.top + 18f, r.right - 22f, r.top + 50f);
        pFill.setColor("voice".equals(pressedId) ? 0xFF2563EB : 0x381D4ED8);
        c.drawRoundRect(aiChip, 16f, 16f, pFill);
        pStroke.setStrokeWidth(1.4f);
        pStroke.setColor(0x887DA7F8);
        c.drawRoundRect(aiChip, 16f, 16f, pStroke);
        pText.setTypeface(Lang.fontBold(getContext()));
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(15f);
        pText.setColor(0xFF93C5FD);
        c.drawText("Gemini AI", aiChip.centerX(), aiChip.centerY() + 5f, pText);
        hits.add(new HitBox("voice", aiChip));

        // Front-lit BEIJING U5 Plus center image
        if (carFrontBmp != null) {
            float cw = r.width() * 0.64f;
            float aspect = (float) carFrontBmp.getHeight() / Math.max(1, carFrontBmp.getWidth());
            float ch = cw * aspect;
            float maxCh = r.height() * 0.44f;
            if (ch > maxCh) { ch = maxCh; cw = ch / aspect; }
            float cy = r.top + r.height() * 0.49f;
            RectF dst = new RectF(r.centerX() - cw * 0.5f, cy - ch * 0.5f, r.centerX() + cw * 0.5f, cy + ch * 0.5f);
            c.drawBitmap(carFrontBmp, null, dst, pBmp);
        }

        // 6 Crisp OEM Icons along bottom of Card 2
        String[][] icons = {
                {"neshan", "Neshan"},
                {"telewebion", "Telewebion"},
                {"dvr", "DVR 360"},
                {"voice", "Gemini"},
                {"phone", "Phone"},
                {"apps", "Apps"}
        };
        float rowY = r.bottom - r.height() * 0.21f;
        float rowH = r.height() * 0.19f;
        float colW = (r.width() - 28f) / icons.length;
        for (int i = 0; i < icons.length; i++) {
            RectF box = new RectF(r.left + 14f + i * colW, rowY, r.left + 14f + (i + 1) * colW, rowY + rowH);
            if (icons[i][0].equals(pressedId)) {
                pFill.setColor(0x287DA7F8);
                c.drawRoundRect(box, 14f, 14f, pFill);
            }
            drawHeroIcon(c, icons[i][0], box.centerX(), box.top + rowH * 0.36f, rowH * 0.22f);
            pText.setTypeface(Lang.fontRegular(getContext()));
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setTextSize(r.height() * 0.036f);
            pText.setColor(0xFFB8C9E6);
            c.drawText(icons[i][1], box.centerX(), box.bottom - rowH * 0.12f, pText);
            hits.add(new HitBox(icons[i][0], box));
        }
    }

    private void drawCard3Music(Canvas c, RectF r) {
        drawOemCard(c, r);

        // Header: Music >
        pText.setTypeface(Lang.fontRegular(getContext()));
        pText.setTextAlign(Paint.Align.LEFT);
        pText.setTextSize(r.height() * 0.052f);
        pText.setColor(0xFFDCE7FA);
        c.drawText("Music", r.left + 20f, r.top + r.height() * 0.10f, pText);
        pText.setTextAlign(Paint.Align.RIGHT);
        pText.setColor(0xFF6E85AD);
        c.drawText("›", r.right - 20f, r.top + r.height() * 0.10f, pText);
        hits.add(new HitBox("media_app", new RectF(r.left, r.top, r.right, r.top + r.height() * 0.14f)));

        // Blue wave album artwork
        float artS = Math.min(r.width() * 0.72f, r.height() * 0.40f);
        RectF artR = new RectF(r.centerX() - artS * 0.5f, r.top + r.height() * 0.16f, r.centerX() + artS * 0.5f, r.top + r.height() * 0.16f + artS);
        if (musicWaveBmp != null) {
            c.save();
            Path cp = new Path();
            cp.addRoundRect(artR, 18f, 18f, Path.Direction.CW);
            c.clipPath(cp);
            c.drawBitmap(musicWaveBmp, null, artR, pBmp);
            c.restore();
        }
        pStroke.setStrokeWidth(1.5f);
        pStroke.setColor(0x447DA7F8);
        c.drawRoundRect(artR, 18f, 18f, pStroke);

        // Track title + progress bar
        pText.setTypeface(Lang.fontRegular(getContext()));
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(r.height() * 0.044f);
        pText.setColor(0xFFB7C9E8);
        c.drawText(playing ? "Playing Audio" : "Not Playing", r.centerX(), artR.bottom + r.height() * 0.085f, pText);

        float barY = artR.bottom + r.height() * 0.135f;
        pStroke.setStrokeWidth(3.5f);
        pStroke.setColor(0x337DA7F8);
        c.drawLine(r.left + 22f, barY, r.right - 22f, barY, pStroke);
        pStroke.setColor(0xFF60A5FA);
        c.drawLine(r.left + 22f, barY, r.left + 22f + (r.width() - 44f) * (playing ? 0.62f : 0.30f), barY, pStroke);

        // Transport: Prev / Play / Next
        float ty = barY + r.height() * 0.10f;
        float bw = (r.width() - 28f) / 3f;
        drawMiniTransport(c, new RectF(r.left + 14f, ty - 26f, r.left + 14f + bw, ty + 26f), "media_prev", "⏮");
        drawMiniTransport(c, new RectF(r.left + 14f + bw, ty - 28f, r.left + 14f + bw * 2f, ty + 28f), "media_play", playing ? "⏸" : "▶");
        drawMiniTransport(c, new RectF(r.left + 14f + bw * 2f, ty - 26f, r.right - 14f, ty + 26f), "media_next", "⏭");

        // Bottom 3 subtle OEM chips: Radio / Gallery / CarPlay
        String[][] subs = {{"radio", "Radio"}, {"gallery", "Gallery"}, {"carplay", "CarPlay"}};
        float chipY = r.bottom - r.height() * 0.105f;
        float chipH = r.height() * 0.072f;
        float chipW = (r.width() - 36f) / 3f;
        for (int i = 0; i < subs.length; i++) {
            RectF cr = new RectF(r.left + 12f + i * (chipW + 6f), chipY, r.left + 12f + i * (chipW + 6f) + chipW, chipY + chipH);
            pFill.setColor(subs[i][0].equals(pressedId) ? 0x447DA7F8 : 0x1A7DA7F8);
            c.drawRoundRect(cr, chipH * 0.5f, chipH * 0.5f, pFill);
            pStroke.setStrokeWidth(1.2f);
            pStroke.setColor(0x387DA7F8);
            c.drawRoundRect(cr, chipH * 0.5f, chipH * 0.5f, pStroke);
            pText.setTextSize(chipH * 0.45f);
            pText.setColor(0xFF9EB8E6);
            c.drawText(subs[i][1], cr.centerX(), cr.centerY() + chipH * 0.16f, pText);
            hits.add(new HitBox(subs[i][0], cr));
        }
    }

    private void drawMiniTransport(Canvas c, RectF r, String id, String glyph) {
        if (id.equals(pressedId)) {
            pFill.setColor(0x337DA7F8);
            c.drawCircle(r.centerX(), r.centerY(), 24f, pFill);
        }
        pText.setTypeface(Lang.fontBold(getContext()));
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize("media_play".equals(id) ? 28f : 22f);
        pText.setColor(0xFFDCE7FA);
        c.drawText(glyph, r.centerX(), r.centerY() + 9f, pText);
        hits.add(new HitBox(id, r));
    }

    private void drawCard4Vehicle(Canvas c, RectF r) {
        drawOemCard(c, r);

        // Header: Vehicle >
        pText.setTypeface(Lang.fontRegular(getContext()));
        pText.setTextAlign(Paint.Align.LEFT);
        pText.setTextSize(r.height() * 0.052f);
        pText.setColor(0xFFDCE7FA);
        c.drawText("Vehicle", r.left + 20f, r.top + r.height() * 0.10f, pText);
        pText.setTextAlign(Paint.Align.RIGHT);
        pText.setColor(0xFF6E85AD);
        c.drawText("›", r.right - 20f, r.top + r.height() * 0.10f, pText);
        hits.add(new HitBox("settings", new RectF(r.left, r.top, r.right, r.top + r.height() * 0.14f)));

        // Top-down car on left 56%
        if (carTopBmp != null) {
            float maxW = r.width() * 0.46f;
            float maxH = r.height() * 0.72f;
            float aspect = (float) carTopBmp.getHeight() / Math.max(1, carTopBmp.getWidth());
            float ch = maxH;
            float cw = ch / aspect;
            if (cw > maxW) { cw = maxW; ch = cw * aspect; }
            float cx = r.left + r.width() * 0.30f;
            float cy = r.top + r.height() * 0.54f;
            c.drawBitmap(carTopBmp, null, new RectF(cx - cw * 0.5f, cy - ch * 0.5f, cx + cw * 0.5f, cy + ch * 0.5f), pBmp);
        }

        // 4 Circular buttons on right 44%
        String[][] btns = {
                {"close_window", "Window"},
                {"door_lock", doorsLocked ? "Locked" : "Lock"},
                {"ac_toggle", "AC"},
                {"settings", "Settings"}
        };
        float bx = r.left + r.width() * 0.75f;
        float topY = r.top + r.height() * 0.18f;
        float spanH = r.height() * 0.78f;
        float stepY = spanH / btns.length;
        float rad = Math.min(r.width() * 0.125f, stepY * 0.32f);

        for (int i = 0; i < btns.length; i++) {
            float cy = topY + stepY * (i + 0.40f);
            boolean active = ("door_lock".equals(btns[i][0]) && doorsLocked)
                    || ("ac_toggle".equals(btns[i][0]) && acOn)
                    || btns[i][0].equals(pressedId);
            pFill.setColor(active ? 0x553B82F6 : 0xA61E2C48);
            c.drawCircle(bx, cy, rad, pFill);
            pStroke.setStrokeWidth(1.5f);
            pStroke.setColor(active ? 0xFF7DA7F8 : 0x447DA7F8);
            c.drawCircle(bx, cy, rad, pStroke);

            drawVehicleCircleIcon(c, btns[i][0], bx, cy, rad * 0.46f);

            pText.setTypeface(Lang.fontRegular(getContext()));
            pText.setTextAlign(Paint.Align.CENTER);
            pText.setTextSize(rad * 0.44f);
            pText.setColor(0xFF8FA6CC);
            c.drawText(btns[i][1], bx, cy + rad + rad * 0.52f, pText);

            hits.add(new HitBox(btns[i][0], new RectF(bx - rad * 1.4f, cy - rad * 1.2f, bx + rad * 1.4f, cy + rad * 1.6f)));
        }
    }

    private void drawBottomBar(Canvas c, RectF r) {
        pFill.setShader(new LinearGradient(r.left, r.top, r.left, r.bottom,
                0x880E1E3E, 0xEC040A18, Shader.TileMode.CLAMP));
        c.drawRoundRect(r, r.height() * 0.48f, r.height() * 0.48f, pFill);
        pFill.setShader(null);
        pStroke.setStrokeWidth(2.0f);
        pStroke.setColor(0x887DA7F8);
        c.drawRoundRect(r, r.height() * 0.48f, r.height() * 0.48f, pStroke);

        float cy = r.centerY();
        float icoS = r.height() * 0.25f;

        // Left: Home, Back, DVR
        drawBottomAction(c, "home", r.left + r.width() * 0.045f, cy, icoS, "⌂");
        drawBottomAction(c, "back", r.left + r.width() * 0.115f, cy, icoS, "↩");
        drawBottomAction(c, "dvr", r.left + r.width() * 0.185f, cy, icoS, "◉");

        // Center: < 22.0°C | Fan | 22.0°C >
        String tempTxt = String.format(Locale.US, "%.1f°C", acTemp);
        drawBottomAction(c, "temp_down", r.centerX() - r.width() * 0.165f, cy, icoS, "‹");

        pText.setTypeface(Lang.fontRegular(getContext()));
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(r.height() * 0.36f);
        pText.setColor(0xFFE2ECFF);
        c.drawText(tempTxt, r.centerX() - r.width() * 0.095f, cy + r.height() * 0.13f, pText);

        // Fan / AC toggle button center
        RectF fanR = new RectF(r.centerX() - 54f, r.top + 6f, r.centerX() + 54f, r.bottom - 6f);
        if (acOn) {
            pFill.setColor(0x383B82F6);
            c.drawRoundRect(fanR, 18f, 18f, pFill);
        }
        pText.setTypeface(Lang.fontBold(getContext()));
        pText.setTextSize(r.height() * 0.34f);
        pText.setColor(acOn ? 0xFF60A5FA : 0xFF7DA7F8);
        c.drawText(acOn ? "❄ ON" : "❄ AC", fanR.centerX(), cy + r.height() * 0.12f, pText);
        hits.add(new HitBox("ac_toggle", fanR));

        pText.setTypeface(Lang.fontRegular(getContext()));
        pText.setTextSize(r.height() * 0.36f);
        pText.setColor(0xFFE2ECFF);
        c.drawText(tempTxt, r.centerX() + r.width() * 0.095f, cy + r.height() * 0.13f, pText);

        drawBottomAction(c, "temp_up", r.centerX() + r.width() * 0.165f, cy, icoS, "›");

        // Right: Air Panel, Wi-Fi, Volume
        drawBottomAction(c, "ac_panel", r.right - r.width() * 0.185f, cy, icoS, "♨");
        drawBottomAction(c, "wifi", r.right - r.width() * 0.115f, cy, icoS, "⌘");
        drawBottomAction(c, "vol_mute", r.right - r.width() * 0.045f, cy, icoS, "🔊");
    }

    private void drawBottomAction(Canvas c, String id, float cx, float cy, float r, String glyph) {
        RectF hit = new RectF(cx - r * 2.2f, cy - r * 1.8f, cx + r * 2.2f, cy + r * 1.8f);
        if (id.equals(pressedId)) {
            pFill.setColor(0x337DA7F8);
            c.drawRoundRect(hit, 14f, 14f, pFill);
        }
        pText.setTypeface(Lang.fontBold(getContext()));
        pText.setTextAlign(Paint.Align.CENTER);
        pText.setTextSize(r * 1.65f);
        pText.setColor("home".equals(id) ? 0xFF7DA7F8 : 0xFFB7C9E8);
        c.drawText(glyph, cx, cy + r * 0.58f, pText);
        hits.add(new HitBox(id, hit));
    }

    private void drawHeroIcon(Canvas c, String id, float cx, float cy, float r) {
        pStroke.setStrokeWidth(2.6f);
        pStroke.setColor(0xFF7DA7F8);
        pFill.setColor(0xFF7DA7F8);
        if ("neshan".equals(id)) {
            Path p = new Path();
            p.moveTo(cx, cy - r);
            p.lineTo(cx + r * 0.85f, cy + r * 0.85f);
            p.lineTo(cx, cy + r * 0.35f);
            p.lineTo(cx - r * 0.85f, cy + r * 0.85f);
            p.close();
            c.drawPath(p, pFill);
        } else if ("telewebion".equals(id)) {
            c.drawRoundRect(new RectF(cx - r, cy - r * 0.72f, cx + r, cy + r * 0.62f), 5f, 5f, pStroke);
            c.drawLine(cx - r * 0.45f, cy + r * 0.95f, cx + r * 0.45f, cy + r * 0.95f, pStroke);
        } else if ("dvr".equals(id)) {
            c.drawCircle(cx, cy, r * 0.88f, pStroke);
            c.drawCircle(cx, cy, r * 0.34f, pFill);
        } else if ("voice".equals(id)) {
            c.drawRoundRect(new RectF(cx - r * 0.42f, cy - r * 0.95f, cx + r * 0.42f, cy + r * 0.22f), r * 0.4f, r * 0.4f, pStroke);
            c.drawArc(new RectF(cx - r * 0.78f, cy - r * 0.32f, cx + r * 0.78f, cy + r * 0.65f), 0f, 180f, false, pStroke);
            c.drawLine(cx, cy + r * 0.65f, cx, cy + r, pStroke);
        } else if ("phone".equals(id)) {
            c.drawArc(new RectF(cx - r * 0.8f, cy - r * 0.8f, cx + r * 0.8f, cy + r * 0.8f), 25f, 130f, false, pStroke);
            c.drawCircle(cx - r * 0.52f, cy - r * 0.35f, r * 0.24f, pFill);
            c.drawCircle(cx + r * 0.52f, cy + r * 0.35f, r * 0.24f, pFill);
        } else {
            float d = r * 0.46f;
            float sq = r * 0.32f;
            c.drawRoundRect(new RectF(cx - d - sq, cy - d - sq, cx - d + sq, cy - d + sq), 3f, 3f, pFill);
            c.drawRoundRect(new RectF(cx + d - sq, cy - d - sq, cx + d + sq, cy - d + sq), 3f, 3f, pFill);
            c.drawRoundRect(new RectF(cx - d - sq, cy + d - sq, cx - d + sq, cy + d + sq), 3f, 3f, pFill);
            c.drawRoundRect(new RectF(cx + d - sq, cy + d - sq, cx + d + sq, cy + d + sq), 3f, 3f, pFill);
        }
    }

    private void drawVehicleCircleIcon(Canvas c, String id, float cx, float cy, float r) {
        pStroke.setStrokeWidth(2.4f);
        pStroke.setColor(0xFFC7D8F7);
        if ("close_window".equals(id)) {
            c.drawRoundRect(new RectF(cx - r, cy - r * 0.85f, cx + r, cy + r * 0.85f), 4f, 4f, pStroke);
            c.drawLine(cx, cy + r * 0.45f, cx, cy - r * 0.42f, pStroke);
            c.drawLine(cx - r * 0.38f, cy - r * 0.08f, cx, cy - r * 0.42f, pStroke);
            c.drawLine(cx + r * 0.38f, cy - r * 0.08f, cx, cy - r * 0.42f, pStroke);
        } else if ("door_lock".equals(id)) {
            c.drawRoundRect(new RectF(cx - r * 0.78f, cy - r * 0.1f, cx + r * 0.78f, cy + r * 0.85f), 4f, 4f, pStroke);
            c.drawArc(new RectF(cx - r * 0.48f, cy - r * 0.9f, cx + r * 0.48f, cy + r * 0.2f), 180f, 180f, false, pStroke);
        } else if ("ac_toggle".equals(id)) {
            c.drawLine(cx - r, cy, cx + r, cy, pStroke);
            c.drawLine(cx, cy - r, cx, cy + r, pStroke);
            c.drawLine(cx - r * 0.68f, cy - r * 0.68f, cx + r * 0.68f, cy + r * 0.68f, pStroke);
            c.drawLine(cx + r * 0.68f, cy - r * 0.68f, cx - r * 0.68f, cy + r * 0.68f, pStroke);
        } else {
            c.drawCircle(cx, cy, r * 0.82f, pStroke);
            c.drawCircle(cx, cy, r * 0.32f, pStroke);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX(), y = ev.getY();
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            pressedId = hitTest(x, y);
            invalidate();
            return true;
        } else if (ev.getAction() == MotionEvent.ACTION_UP) {
            String target = hitTest(x, y);
            boolean fire = (target != null && target.equals(pressedId));
            pressedId = null;
            invalidate();
            if (fire && listener != null) listener.onAction(target);
            return true;
        } else if (ev.getAction() == MotionEvent.ACTION_CANCEL) {
            pressedId = null;
            invalidate();
            return true;
        }
        return super.onTouchEvent(ev);
    }

    private String hitTest(float x, float y) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            if (hits.get(i).rect.contains(x, y)) return hits.get(i).id;
        }
        return null;
    }
}
