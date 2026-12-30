package au.jaso.naglab;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import java.util.Locale;

/**
 * Interactive top-down BYD Sealion 7 wireframe schematic (matching pulse_concept_car_hub.jpg).
 *
 * Uses the high-resolution transparent wireframe asset (mirrored automatically for LHD vs RHD via
 * LiveActivity.sideLeft) with soft radial seat-climate glows, anchored TPMS PSI pills, and clean
 * glass callout hotspots for Seats, Mirrors, Sunshade, and Tailgate.
 */
final class CockpitCarView extends View {
    interface Listener {
        void onDriverSeatTap();
        void onPassSeatTap();
        void onMirrorsTap();
        void onSunshadeTap();
        void onTailgateTap();
    }

    private final Listener listener;
    private final Bitmap carBmp;
    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint gridP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillFillP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillStrokeP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leaderP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowP = new Paint(Paint.ANTI_ALIAS_FLAG);

    // Hit targets computed during onDraw
    private final RectF hitDriverSeat = new RectF();
    private final RectF hitPassSeat = new RectF();
    private final RectF hitMirrors = new RectF();
    private final RectF hitSunshade = new RectF();
    private final RectF hitTailgate = new RectF();
    private final RectF hitDrvCabin = new RectF();
    private final RectF hitPassCabin = new RectF();

    // Live state snapshot
    private float fl = Float.NaN, fr = Float.NaN, rl = Float.NaN, rr = Float.NaN;
    private float tyreTemp = Float.NaN;
    private int mirrorsFolded = -1;
    private int sunshadePct = -1;
    private int tailgateState = -1;
    private int seatDriver = -1;
    private int seatPass = -1;
    private int seatRearL = -1;
    private int seatRearR = -1;

    CockpitCarView(Context c, Listener listener) {
        super(c);
        this.listener = listener;
        setClickable(true);

        carBmp = BitmapFactory.decodeResource(c.getResources(),
                BrandConfig.isLight ? R.drawable.car_topdown_wireframe_light : R.drawable.car_topdown_wireframe);

        gridP.setColor(0x1438BDF8);
        gridP.setStrokeWidth(dp(1));

        pillFillP.setStyle(Paint.Style.FILL);
        pillStrokeP.setStyle(Paint.Style.STROKE);
        pillStrokeP.setStrokeWidth(dp(1.2f));

        leaderP.setStrokeWidth(dp(1.2f));
        leaderP.setStyle(Paint.Style.STROKE);

        dotP.setStyle(Paint.Style.FILL);

        textP.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        textP.setTextAlign(Paint.Align.CENTER);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    void update(PulseFeatures.Telemetry t, int drvSeat, int passSeat, int rlSeat, int rrSeat) {
        float nFl = t != null ? PulseFeatures.tyrePsi(t.fl) : Float.NaN;
        float nFr = t != null ? PulseFeatures.tyrePsi(t.fr) : Float.NaN;
        float nRl = t != null ? PulseFeatures.tyrePsi(t.rl) : Float.NaN;
        float nRr = t != null ? PulseFeatures.tyrePsi(t.rr) : Float.NaN;
        float nTt = (t != null && Live.tyreTempOk(t.tyreTemp)) ? t.tyreTemp : Float.NaN;
        int nMir = t != null ? t.mirrorsFolded : -1;
        int nShd = t != null ? t.sunshadePct : -1;
        int nTlg = t != null ? t.tailgateState : -1;

        boolean changed = !sameFloat(fl, nFl) || !sameFloat(fr, nFr)
                || !sameFloat(rl, nRl) || !sameFloat(rr, nRr) || !sameFloat(tyreTemp, nTt)
                || mirrorsFolded != nMir || sunshadePct != nShd || tailgateState != nTlg
                || seatDriver != drvSeat || seatPass != passSeat
                || seatRearL != rlSeat || seatRearR != rrSeat;
        if (!changed) return;

        fl = nFl; fr = nFr; rl = nRl; rr = nRr; tyreTemp = nTt;
        mirrorsFolded = nMir; sunshadePct = nShd; tailgateState = nTlg;
        seatDriver = drvSeat; seatPass = passSeat;
        seatRearL = rlSeat; seatRearR = rrSeat;
        invalidate();
    }

    private static boolean sameFloat(float a, float b) {
        return (Float.isNaN(a) && Float.isNaN(b)) || Math.abs(a - b) < 0.05f;
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        // 1. Subtle cyber-obsidian grid
        float step = dp(28);
        for (float x = step; x < w; x += step) c.drawLine(x, 0, x, h, gridP);
        for (float y = step; y < h; y += step) c.drawLine(0, y, w, y, gridP);

        // 2. Car bounds centered cleanly (preserving bitmap aspect ratio 420:811)
        boolean lhd = LiveActivity.sideLeft(getContext());
        float cx = w * 0.50f;
        float carH = Math.min(h * 0.78f, dp(420));
        float aspect = (carBmp != null && carBmp.getHeight() > 0)
                ? ((float) carBmp.getWidth() / carBmp.getHeight()) : 0.518f;
        float carW = carH * aspect;
        float cy = h * 0.455f;
        float left = cx - carW * 0.5f;
        float right = cx + carW * 0.5f;
        float top = cy - carH * 0.5f;
        float bot = cy + carH * 0.5f;
        RectF dst = new RectF(left, top, right, bot);

        // Soft ambient cyan halo behind the car
        glowP.setShader(new RadialGradient(cx, cy, carH * 0.46f,
                new int[]{0x2200F0FF, 0x0800F0FF, 0x00000000},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, carH * 0.46f, glowP);
        glowP.setShader(null);

        // Draw high-res Sealion 7 wireframe (asset is RHD; mirror horizontally for LHD)
        if (carBmp != null) {
            c.save();
            if (lhd) c.scale(-1f, 1f, cx, cy);
            c.drawBitmap(carBmp, null, dst, bmpPaint);
            c.restore();
        }

        // 3. Soft glowing seat overlays aligned with the sculpted front seats in the artwork
        float sTop = top + carH * 0.445f;
        float sBot = top + carH * 0.575f;
        RectF leftSeatR = new RectF(left + carW * 0.30f, sTop, left + carW * 0.46f, sBot);
        RectF rightSeatR = new RectF(left + carW * 0.54f, sTop, left + carW * 0.70f, sBot);
        RectF drvSeatR = lhd ? leftSeatR : rightSeatR;
        RectF passSeatR = lhd ? rightSeatR : leftSeatR;
        hitDrvCabin.set(drvSeatR);
        hitPassCabin.set(passSeatR);
        drawSeatGlow(c, drvSeatR, seatDriver);
        drawSeatGlow(c, passSeatR, seatPass);

        // 4. Clean glass callout pills with generous vertical spacing
        float[] allPsi = {fl, fr, rl, rr};
        float bodyL = left + carW * 0.09f;
        float bodyR = right - carW * 0.09f;

        float availSide = Math.max(dp(110), bodyL - dp(32));
        float tpmsW = Math.min(dp(116), availSide);
        float callW = Math.min(dp(152), availSide + dp(10));
        float pillH = dp(30);
        float leftTpmsX = Math.max(dp(10), bodyL - tpmsW - dp(26));
        float rightTpmsX = Math.min(w - tpmsW - dp(10), bodyR + dp(26));
        float leftCallX = Math.max(dp(10), bodyL - callW - dp(24));
        float rightCallX = Math.min(w - callW - dp(10), bodyR + dp(24));

        // Front TPMS (y = 16% of carH)
        float frontY = top + carH * 0.145f;
        drawTpmsPill(c, leftTpmsX, frontY, tpmsW, pillH, fl, allPsi, true, bodyL, top + carH * 0.19f);
        drawTpmsPill(c, rightTpmsX, frontY, tpmsW, pillH, fr, allPsi, false, bodyR, top + carH * 0.19f);

        // Tyre temperature badge centered above the front bumper when available
        if (!Float.isNaN(tyreTemp)) {
            String ttStr = Words.f("pulse_cc_tyres_temp", Math.round(tyreTemp));
            float ttW = Math.max(dp(96), textP.measureText(ttStr) + dp(20));
            float ttH = dp(24);
            float ttY = Math.max(dp(4), top - ttH - dp(4));
            RectF ttR = new RectF(cx - ttW / 2f, ttY, cx + ttW / 2f, ttY + ttH);
            pillFillP.setColor(BrandConfig.isLight ? 0xF0E2E8F0 : 0xCC0D182C);
            c.drawRoundRect(ttR, ttH / 2f, ttH / 2f, pillFillP);
            pillStrokeP.setColor(BrandConfig.isLight ? 0xFFCBD5E1 : 0x9924344F);
            pillStrokeP.setStrokeWidth(dp(1));
            c.drawRoundRect(ttR, ttH / 2f, ttH / 2f, pillStrokeP);
            textP.setColor(BrandConfig.ACCENT_TEXT);
            textP.setTextSize(dp(11.5f));
            textP.setTextAlign(Paint.Align.CENTER);
            Paint.FontMetrics fm = textP.getFontMetrics();
            c.drawText(ttStr, ttR.centerX(), ttR.centerY() - (fm.ascent + fm.descent) * 0.5f, textP);
        }

        // Mirrors (left side, y = 33% — points cleanly to left side mirror)
        float mirY = top + carH * 0.325f;
        String mirText = mirrorsFolded == 1 ? Words.t("pulse_cc_mirrors_folded")
                : mirrorsFolded == 0 ? Words.t("pulse_cc_mirrors_unfolded") : Words.t("pulse_cc_mirrors_tap");
        hitMirrors.set(leftCallX, mirY, leftCallX + callW, mirY + pillH);
        drawCallout(c, hitMirrors, mirText,
                BrandConfig.isLight ? 0xF5FFFFFF : 0xCC0D182C,
                BrandConfig.isLight ? 0xFF94A3B8 : 0xFF334155,
                BrandConfig.isLight ? BrandConfig.TEXT : BrandConfig.SUB,
                true, left + dp(2), top + carH * 0.355f, false, 0);

        // Driver & Passenger Seats (y = 49% — points directly to the sculpted seats, RHD/LHD aware)
        float seatCallY = (sTop + sBot) * 0.5f - pillH * 0.5f;
        float drvX = lhd ? leftCallX : rightCallX;
        float passX = lhd ? rightCallX : leftCallX;

        int drvCol = seatAccent(seatDriver);
        int passCol = seatAccent(seatPass);
        hitDriverSeat.set(drvX, seatCallY, drvX + callW, seatCallY + pillH);
        drawCallout(c, hitDriverSeat, Words.f("pulse_cc_driver_seat", seatShort(seatDriver)),
                seatPillBg(seatDriver), drvCol, seatDriver > 0 ? drvCol : BrandConfig.TEXT,
                lhd, lhd ? drvSeatR.left : drvSeatR.right, drvSeatR.centerY(), seatDriver > 0, drvCol);

        hitPassSeat.set(passX, seatCallY, passX + callW, seatCallY + pillH);
        drawCallout(c, hitPassSeat, Words.f("pulse_cc_pass_seat", seatShort(seatPass)),
                seatPillBg(seatPass), passCol, seatPass > 0 ? passCol : BrandConfig.SUB,
                !lhd, lhd ? passSeatR.right : passSeatR.left, passSeatR.centerY(), seatPass > 0, passCol);

        // Sunshade (right side, y = 63% — clear gap between seats and rear TPMS)
        float shdY = top + carH * 0.625f;
        String shdText = sunshadePct < 0 ? Words.t("pulse_cc_sunshade_tap")
                : sunshadePct == 0 ? Words.t("pulse_cc_sunshade_closed")
                : sunshadePct >= 95 ? Words.t("pulse_cc_sunshade_open")
                : Words.f("pulse_cc_sunshade_pct", sunshadePct);
        hitSunshade.set(rightCallX, shdY, rightCallX + callW, shdY + pillH);
        drawCallout(c, hitSunshade, shdText,
                BrandConfig.isLight ? 0xF5E0F2FE : 0xCC0A2236,
                BrandConfig.ACCENT_PRIMARY, BrandConfig.ACCENT_TEXT,
                false, left + carW * 0.68f, top + carH * 0.65f, false, 0);

        // Rear TPMS (y = 77% of carH)
        float rearY = top + carH * 0.765f;
        drawTpmsPill(c, leftTpmsX, rearY, tpmsW, pillH, rl, allPsi, true, bodyL, top + carH * 0.79f);
        drawTpmsPill(c, rightTpmsX, rearY, tpmsW, pillH, rr, allPsi, false, bodyR, top + carH * 0.79f);

        // Tailgate (centered below rear bumper)
        String tlgText = tailgateState == 1 ? Words.t("pulse_cc_tailgate_open_tap")
                : tailgateState == 0 ? Words.t("pulse_cc_tailgate_closed_tap")
                : Words.t("pulse_cc_tailgate_tap");
        float tlgW = Math.min(w - dp(24), dp(244));
        float tlgY = Math.min(h - dp(38), bot + dp(14));
        hitTailgate.set(cx - tlgW * 0.5f, tlgY, cx + tlgW * 0.5f, tlgY + dp(32));
        int tlgCol = tailgateState == 1 ? BrandConfig.WARN : BrandConfig.ACCENT_PRIMARY;
        int tlgBg = tailgateState == 1
                ? (BrandConfig.isLight ? 0xF5FFEDD5 : 0xCC2E210A)
                : (BrandConfig.isLight ? 0xF5E0F2FE : 0xCC0A2236);
        leaderP.setColor(tlgCol & 0xAAFFFFFF);
        c.drawLine(cx, bot - dp(4), cx, hitTailgate.top, leaderP);
        dotP.setColor(tlgCol);
        c.drawCircle(cx, bot - dp(4), dp(2.5f), dotP);
        drawCallout(c, hitTailgate, tlgText, tlgBg, tlgCol,
                tailgateState == 1 ? BrandConfig.WARN : BrandConfig.ACCENT_TEXT,
                false, cx, hitTailgate.top, false, 0);
    }

    private void drawSeatGlow(Canvas c, RectF r, int choice) {
        if (choice <= 0) return;
        int col = seatAccent(choice);
        int fill = (col & 0x00FFFFFF) | 0x44000000;
        int stroke = (col & 0x00FFFFFF) | 0xCC000000;
        pillFillP.setColor(fill);
        pillStrokeP.setColor(stroke);
        c.drawRoundRect(r, dp(8), dp(8), pillFillP);
        c.drawRoundRect(r, dp(8), dp(8), pillStrokeP);
    }

    private void drawTpmsPill(Canvas c, float x, float y, float w, float h,
                              float psi, float[] allPsi, boolean isLeft, float tx, float ty) {
        int alert = PulseFeatures.tyreAlertLevel(psi, allPsi);
        int col = Float.isNaN(psi) ? BrandConfig.SUB
                : alert == 2 ? 0xFFEF4444
                : alert == 1 ? BrandConfig.WARN : BrandConfig.GREEN;
        int bg = Float.isNaN(psi) ? (BrandConfig.isLight ? 0xF5FFFFFF : 0xCC0F1A2E)
                : alert == 2 ? (BrandConfig.isLight ? 0xF5FEE2E2 : 0xCC2F1215)
                : alert == 1 ? (BrandConfig.isLight ? 0xF5FFEDD5 : 0xCC2E210A)
                : (BrandConfig.isLight ? 0xF5D1FAE5 : 0xCC09261E);
        RectF r = new RectF(x, y, x + w, y + h);
        String label = Float.isNaN(psi) ? "-- PSI" : String.format(Locale.US, "%.1f PSI", psi);
        drawCallout(c, r, label, bg, col, col, isLeft, tx, ty, !Float.isNaN(psi), col);
    }

    private void drawCallout(Canvas c, RectF r, String label, int bg, int border, int textCol,
                             boolean isLeft, float tx, float ty, boolean showDot, int dotCol) {
        if (Math.abs(tx - r.centerX()) > dp(6)) {
            leaderP.setColor((border & 0x00FFFFFF) | 0x88000000);
            float sx = isLeft ? r.right : r.left;
            float sy = r.centerY();
            float elbowX = isLeft ? (sx + dp(12)) : (sx - dp(12));
            c.drawLine(sx, sy, elbowX, sy, leaderP);
            c.drawLine(elbowX, sy, tx, ty, leaderP);
            dotP.setColor(border);
            c.drawCircle(tx, ty, dp(2.4f), dotP);
        }
        pillFillP.setColor(bg);
        pillStrokeP.setColor((border & 0x00FFFFFF) | 0xBB000000);
        float rad = r.height() * 0.48f;
        c.drawRoundRect(r, rad, rad, pillFillP);
        c.drawRoundRect(r, rad, rad, pillStrokeP);

        float textCx = r.centerX();
        if (showDot) {
            dotP.setColor(dotCol);
            c.drawCircle(r.left + dp(12), r.centerY(), dp(3.5f), dotP);
            textCx += dp(4);
        }
        textP.setColor(textCol);
        textP.setTextSize(dp(12));
        Paint.FontMetrics fm = textP.getFontMetrics();
        float textY = r.centerY() - (fm.ascent + fm.descent) * 0.5f;
        c.drawText(label, textCx, textY, textP);
    }

    private static boolean isFan(int choice) {
        return choice == Seats.FAN_LOW || choice == Seats.FAN_HIGH;
    }

    private static int seatAccent(int choice) {
        if (Seats.heat(choice)) return BrandConfig.WARN;
        if (isFan(choice)) return BrandConfig.ACCENT;
        return BrandConfig.isLight ? 0xFF94A3B8 : 0xFF334155;
    }

    private static int seatPillBg(int choice) {
        if (Seats.heat(choice)) return BrandConfig.isLight ? 0xF5FFEDD5 : 0xCC2E210A;
        if (isFan(choice)) return BrandConfig.isLight ? 0xF5E0F2FE : 0xCC0A283B;
        return BrandConfig.isLight ? 0xF5FFFFFF : 0xCC0D182C;
    }

    private static String seatShort(int choice) {
        if (choice == Seats.HEAT_HIGH) return Words.t("pulse_cc_seat_heat2");
        if (choice == Seats.HEAT_LOW) return Words.t("pulse_cc_seat_heat1");
        if (choice == Seats.FAN_HIGH) return Words.t("pulse_cc_seat_vent2");
        if (choice == Seats.FAN_LOW) return Words.t("pulse_cc_seat_vent1");
        return Words.t("pulse_cc_seat_off");
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP && listener != null) {
            float x = e.getX(), y = e.getY();
            float pad = dp(8);
            if (contains(hitDriverSeat, x, y, pad) || contains(hitDrvCabin, x, y, dp(4))) {
                listener.onDriverSeatTap();
                return true;
            }
            if (contains(hitPassSeat, x, y, pad) || contains(hitPassCabin, x, y, dp(4))) {
                listener.onPassSeatTap();
                return true;
            }
            if (contains(hitMirrors, x, y, pad)) {
                listener.onMirrorsTap();
                return true;
            }
            if (contains(hitSunshade, x, y, pad)) {
                listener.onSunshadeTap();
                return true;
            }
            if (contains(hitTailgate, x, y, pad)) {
                listener.onTailgateTap();
                return true;
            }
        }
        return e.getAction() == MotionEvent.ACTION_DOWN || super.onTouchEvent(e);
    }

    private static boolean contains(RectF r, float x, float y, float pad) {
        return x >= r.left - pad && x <= r.right + pad && y >= r.top - pad && y <= r.bottom + pad;
    }
}
