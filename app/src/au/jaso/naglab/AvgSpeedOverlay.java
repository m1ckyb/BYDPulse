package au.jaso.naglab;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.Locale;

/**
 * Draggable floating HUD card (TYPE_APPLICATION_OVERLAY) that displays live Average Speed Zone
 * telemetry over any app (Waze, Android Auto, CarPlay, BYD Nav, etc.) whenever the car is inside
 * an active NSW Average Speed Camera corridor (or during Demo mode).
 */
final class AvgSpeedOverlay {
    private static final String KEY_X = "pulse_avgspeed_x";
    private static final String KEY_Y = "pulse_avgspeed_y";

    private final Context c;
    private final WindowManager wm;
    private final Runnable onDismiss;
    private final float d;

    private LinearLayout root;
    private WindowManager.LayoutParams lp;
    private TextView titleTv, avgTv, limitTv, metaTv, targetTv;
    private ProgressBar progress;

    AvgSpeedOverlay(Context c, Runnable onDismiss) {
        this.c = c;
        this.wm = c.getSystemService(WindowManager.class);
        this.onDismiss = onDismiss;
        this.d = c.getResources().getDisplayMetrics().density;
    }

    private int dp(int v) {
        return Math.round(v * d);
    }

    /** Main thread: show/update overlay if snapshot is active, or hide it when inactive. */
    void render(AvgSpeedTracker.Snapshot snap) {
        if (snap == null || !snap.active) {
            hide();
            return;
        }
        if (wm == null || !Settings.canDrawOverlays(c)) return;
        if (root == null) {
            create();
            if (root == null) return;
        }
        int statusColor = snap.status == AvgSpeedTracker.STATUS_OVER ? 0xFFEF4444
                : snap.status == AvgSpeedTracker.STATUS_WARN ? BrandConfig.WARN
                : BrandConfig.GREEN;
        int bgColor = snap.status == AvgSpeedTracker.STATUS_OVER ? 0xEE2B0B0E
                : snap.status == AvgSpeedTracker.STATUS_WARN ? 0xEE2A1C07
                : 0xEE081B18;

        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(dp(16));
        gd.setStroke(dp(2), statusColor);
        root.setBackground(gd);

        String tag = snap.simulated ? "DEMO · " : (snap.allVehicles ? "" : "HEAVY · ");
        titleTv.setText(tag + snap.label);
        avgTv.setText(String.format(Locale.US, "%.1f", snap.avgKmh));
        avgTv.setTextColor(statusColor);
        limitTv.setText(String.valueOf(snap.limitKmh));

        int pct = snap.totalKm > 0 ? (int) Math.max(0, Math.min(100, Math.round((snap.travelledKm / snap.totalKm) * 100.0))) : 0;
        progress.setProgress(pct);
        progress.getProgressDrawable().setTint(statusColor);

        metaTv.setText(String.format(Locale.US, "%.1f / %.1f km · %.1f km left",
                snap.travelledKm, snap.totalKm, snap.remainingKm));
        if (snap.status == AvgSpeedTracker.STATUS_OVER) {
            targetTv.setText(String.format(Locale.US, "OVER LIMIT · Hold ≤ %d km/h", (int) Math.floor(snap.targetMaxKmh)));
            targetTv.setTextColor(0xFFFCA5A5);
        } else {
            targetTv.setText(String.format(Locale.US, "Hold ≤ %d km/h for remainder", (int) Math.floor(snap.targetMaxKmh)));
            targetTv.setTextColor(BrandConfig.TEXT);
        }
    }

    /** Main thread: remove overlay from WindowManager. */
    void hide() {
        if (root != null && wm != null) {
            try {
                wm.removeView(root);
            } catch (Throwable ignored) {
            }
        }
        root = null;
    }

    private void create() {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));

        // Top row: zone name + dismiss button
        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView badge = new TextView(c);
        badge.setText("AVG SPEED");
        badge.setTextSize(10);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextColor(BrandConfig.ACCENT);
        badge.setPadding(0, 0, dp(8), 0);
        top.addView(badge);

        titleTv = new TextView(c);
        titleTv.setTextSize(13);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(BrandConfig.TEXT);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(titleTv, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView close = new TextView(c);
        close.setText("✕");
        close.setTextSize(16);
        close.setTextColor(BrandConfig.SUB);
        close.setPadding(dp(10), 0, dp(2), 0);
        close.setClickable(true);
        close.setOnClickListener(v -> {
            hide();
            if (onDismiss != null) onDismiss.run();
        });
        top.addView(close);
        card.addView(top, new LinearLayout.LayoutParams(-1, -2));

        // Middle row: big live average speed + Australian red-ring speed limit sign
        LinearLayout mid = new LinearLayout(c);
        mid.setOrientation(LinearLayout.HORIZONTAL);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
        mlp.topMargin = dp(4);

        avgTv = new TextView(c);
        avgTv.setText("—");
        avgTv.setTextSize(34);
        avgTv.setTypeface(Typeface.DEFAULT_BOLD);
        avgTv.setIncludeFontPadding(false);
        mid.addView(avgTv);

        TextView unit = new TextView(c);
        unit.setText(" km/h avg");
        unit.setTextSize(13);
        unit.setTextColor(BrandConfig.SUB);
        unit.setPadding(dp(2), dp(10), 0, 0);
        mid.addView(unit, new LinearLayout.LayoutParams(0, -2, 1f));

        // Australian speed limit sign (white circle with red border)
        limitTv = new TextView(c);
        limitTv.setText("110");
        limitTv.setTextSize(16);
        limitTv.setTypeface(Typeface.DEFAULT_BOLD);
        limitTv.setTextColor(0xFF111827);
        limitTv.setGravity(Gravity.CENTER);
        GradientDrawable sign = new GradientDrawable();
        sign.setShape(GradientDrawable.OVAL);
        sign.setColor(0xFFFFFFFF);
        sign.setStroke(dp(4), 0xFFDC2626);
        limitTv.setBackground(sign);
        mid.addView(limitTv, new LinearLayout.LayoutParams(dp(46), dp(46)));
        card.addView(mid, mlp);

        // Progress bar
        progress = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(6));
        plp.topMargin = dp(6);
        card.addView(progress, plp);

        // Bottom info: distance + target speed
        metaTv = new TextView(c);
        metaTv.setTextSize(12);
        metaTv.setTextColor(BrandConfig.SUB);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
        dlp.topMargin = dp(4);
        card.addView(metaTv, dlp);

        targetTv = new TextView(c);
        targetTv.setTextSize(13);
        targetTv.setTypeface(Typeface.DEFAULT_BOLD);
        targetTv.setTextColor(BrandConfig.TEXT);
        card.addView(targetTv, new LinearLayout.LayoutParams(-1, -2));

        // Position (top-center by default, draggable & persisted)
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        int widthPx = dp(330);
        SharedPreferences p = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
        int defX = Math.max(dp(16), (dm.widthPixels - widthPx) / 2);
        int defY = QuickButton.topStrip(c) + dp(12);
        int sx = Math.max(0, Math.min(p.getInt(KEY_X, defX), dm.widthPixels - widthPx));
        int sy = DriverKeys.floatY(p.getInt(KEY_Y, defY), dp(140), QuickButton.floorY(c), QuickButton.topStrip(c));

        lp = new WindowManager.LayoutParams(
                widthPx,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = sx;
        lp.y = sy;

        // Drag to reposition
        final int[] startPos = new int[2];
        final float[] downRaw = new float[2];
        card.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startPos[0] = lp.x;
                    startPos[1] = lp.y;
                    downRaw[0] = ev.getRawX();
                    downRaw[1] = ev.getRawY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    lp.x = Math.max(0, Math.min(dm.widthPixels - widthPx,
                            startPos[0] + Math.round(ev.getRawX() - downRaw[0])));
                    lp.y = DriverKeys.floatY(
                            startPos[1] + Math.round(ev.getRawY() - downRaw[1]),
                            card.getHeight() > 0 ? card.getHeight() : dp(140),
                            QuickButton.floorY(c), QuickButton.topStrip(c));
                    try {
                        wm.updateViewLayout(card, lp);
                    } catch (Throwable ignored) {
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    p.edit().putInt(KEY_X, lp.x).putInt(KEY_Y, lp.y).apply();
                    return true;
                default:
                    return false;
            }
        });

        try {
            wm.addView(card, lp);
            root = card;
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "avg-speed overlay add failed: " + t.getMessage());
            root = null;
        }
    }
}
