package au.jaso.naglab;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** The Live page's drawn parts (#53). Colours and rules from DESIGN.md: tone, not borders;
 *  orange only for energy going in; white for what's selected. */
final class LiveViews {
    private LiveViews() {
    }

    private static float dp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    /**
     * The car from above, the way a premium cluster draws it: a smooth body with a glass roof,
     * the driven axle lit by what the motor is doing (drive colour out, orange back), and each
     * tyre's pressure beside its wheel with its temperature under it when the car gave one.
     */
    static final class TyreCar extends View {
        private final Paint body = new Paint(Paint.ANTI_ALIAS_FLAG), glass = new Paint(Paint.ANTI_ALIAS_FLAG),
                wheel = new Paint(Paint.ANTI_ALIAS_FLAG), num = new Paint(Paint.ANTI_ALIAS_FLAG),
                sub = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG),
                edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final android.graphics.Path path = new android.graphics.Path();
        private final String[] p = {"–", "–", "–", "–"}, t = {null, null, null, null};
        private String tyreTempBadge;
        private String unitSuffix = "PSI";
        private float kw = Float.NaN;
        private boolean awd;
        private int driveColor = MainActivity.TEXT;
        // Car Comes Alive live overlays
        private int doorMask = 0;
        private int windowPct = 0;
        private int shadePct = 0;
        private boolean lampsOn = false;
        private boolean highBeamOn = false;
        private boolean brakeOn = false;
        private int turnSignal = 0; // 0=off, 1=left, 2=right, 3=hazard
        private boolean turnPhaseOn = true;
        private final Runnable turnBlink = new Runnable() {
            @Override
            public void run() {
                if (turnSignal == 0) {
                    turnPhaseOn = true;
                    return;
                }
                turnPhaseOn = !turnPhaseOn;
                invalidate();
                postDelayed(this, 500);
            }
        };
        private boolean chargingGlow = false;
        private final Paint alive = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final android.graphics.Bitmap betaCarBmp;
        private final boolean betaUi;

        TyreCar(Context c) {
            super(c);
            betaUi = NagService.isBetaUi(c);
            betaCarBmp = betaUi
                    ? android.graphics.BitmapFactory.decodeResource(c.getResources(),
                            BrandConfig.isLight ? R.drawable.car_topdown_wireframe_light : R.drawable.car_topdown_wireframe)
                    : null;
            float fs = c.getResources().getConfiguration().fontScale;
            glass.setColor(0xFF0E0F11);
            wheel.setColor(0xFF2A2C31);
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(dp(c, 1.2f));
            edge.setColor(0xFF3A3D44);
            num.setColor(MainActivity.TEXT);
            num.setTextSize(dp(c, 26) * fs);
            num.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            sub.setColor(MainActivity.SUB);
            sub.setTextSize(dp(c, 14) * fs);
        }

        /** Lf Rf Lb Rb pressures as shown text; temperatures as text or null (not known). */
        void set(String[] pressure, String[] temp) {
            boolean same = true;
            for (int i = 0; i < 4; i++) {
                same &= pressure[i].equals(p[i]) && java.util.Objects.equals(temp[i], t[i]);
                p[i] = pressure[i];
                t[i] = temp[i];
            }
            if (!same) invalidate();
        }

        /** Unit suffix drawn on the tyre pills ("PSI", "BAR", or "kPa"). */
        void setUnit(String u) {
            String next = (u == null || u.isEmpty()) ? "PSI" : u;
            if (next.equals(unitSuffix)) return;
            unitSuffix = next;
            invalidate();
        }

        /** Optional single tyre temperature badge (e.g. "30°C") drawn cleanly under the car. */
        void setTyreTemp(String temp) {
            if (java.util.Objects.equals(temp, tyreTempBadge)) return;
            tyreTempBadge = temp;
            invalidate();
        }

        void setDrive(float kwNow, boolean allWheel, int color) {
            boolean moved = Float.isNaN(kw) != Float.isNaN(kwNow) || Math.abs(kwNow - kw) >= 1f;
            if (!moved && awd == allWheel && color == driveColor) return;
            kw = kwNow;
            awd = allWheel;
            driveColor = color;
            invalidate();
        }

        void setCarState(int doors, int winPct, int shPct, boolean lamps, boolean charging) {
            int w = Math.max(0, winPct), s = Math.max(0, shPct);
            if (doors == doorMask && w == windowPct && s == shadePct
                    && lamps == lampsOn && charging == chargingGlow) return;
            doorMask = doors;
            windowPct = w;
            shadePct = s;
            lampsOn = lamps;
            chargingGlow = charging;
            invalidate();
        }

        void setLights(boolean brake, int turn, boolean highBeam) {
            if (brake == brakeOn && turn == turnSignal && highBeam == highBeamOn) return;
            int prevTurn = turnSignal;
            brakeOn = brake;
            turnSignal = turn;
            highBeamOn = highBeam;
            if (turn != 0 && prevTurn == 0) {
                turnPhaseOn = true;
                removeCallbacks(turnBlink);
                postDelayed(turnBlink, 500);
            } else if (turn == 0 && prevTurn != 0) {
                removeCallbacks(turnBlink);
                turnPhaseOn = true;
            }
            invalidate();
        }

        @Override
        protected void onDetachedFromWindow() {
            removeCallbacks(turnBlink);
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas cv) {
            Context c = getContext();
            float w = getWidth(), h = getHeight();
            float ch = Math.min(h - dp(c, 8), w * 0.62f), cw = ch * 0.44f;
            float cx = w / 2f, top = (h - ch) / 2f, l = cx - cw / 2, rt = cx + cw / 2;
            float wl = cw * 0.15f, wh = ch * 0.155f;
            float[] wy = {top + ch * 0.15f, top + ch * 0.69f};

            // Car Comes Alive: soft green charging halo when plugged in
            if (chargingGlow) {
                float gr = ch * 0.62f;
                glow.setShader(new android.graphics.RadialGradient(cx, top + ch / 2f, gr,
                        0x5522C55E, 0x0022C55E, android.graphics.Shader.TileMode.CLAMP));
                cv.drawCircle(cx, top + ch / 2f, gr, glow);
                glow.setShader(null);
            }

            // Brake light rear red glow & tail-light bar
            if (brakeOn) {
                float gy = top + ch * 0.96f;
                float gr = cw * 0.62f;
                glow.setShader(new android.graphics.RadialGradient(cx, gy, gr,
                        0xBBFF2D2D, 0x00FF2D2D, android.graphics.Shader.TileMode.CLAMP));
                cv.drawCircle(cx, gy, gr, glow);
                glow.setShader(null);
                alive.setStyle(Paint.Style.FILL);
                alive.setColor(0xFFFF3B30);
                float bh = dp(c, 4.5f);
                cv.drawRoundRect(l + cw * 0.10f, gy - bh / 2f, rt - cw * 0.10f, gy + bh / 2f, bh / 2f, bh / 2f, alive);
            }

            // Turn signal / hazard amber corner indicators (blinks 500 ms ON / 500 ms OFF)
            if (turnSignal != 0 && turnPhaseOn) {
                boolean leftSig = (turnSignal == 1 || turnSignal == 3);
                boolean rightSig = (turnSignal == 2 || turnSignal == 3);
                alive.setStyle(Paint.Style.FILL);
                alive.setColor(0xFFFFB020);
                float iw = dp(c, 6f), ih = dp(c, 10f);
                float fy = top + ch * 0.08f, ry = top + ch * 0.90f;
                if (leftSig) {
                    glow.setShader(new android.graphics.RadialGradient(l, fy, cw * 0.34f,
                            0x99FFB020, 0x00FFB020, android.graphics.Shader.TileMode.CLAMP));
                    cv.drawCircle(l, fy, cw * 0.34f, glow);
                    glow.setShader(new android.graphics.RadialGradient(l, ry, cw * 0.34f,
                            0x99FFB020, 0x00FFB020, android.graphics.Shader.TileMode.CLAMP));
                    cv.drawCircle(l, ry, cw * 0.34f, glow);
                    glow.setShader(null);
                    cv.drawRoundRect(l - iw / 2f, fy - ih / 2f, l + iw / 2f, fy + ih / 2f, iw / 2f, iw / 2f, alive);
                    cv.drawRoundRect(l - iw / 2f, ry - ih / 2f, l + iw / 2f, ry + ih / 2f, iw / 2f, iw / 2f, alive);
                }
                if (rightSig) {
                    glow.setShader(new android.graphics.RadialGradient(rt, fy, cw * 0.34f,
                            0x99FFB020, 0x00FFB020, android.graphics.Shader.TileMode.CLAMP));
                    cv.drawCircle(rt, fy, cw * 0.34f, glow);
                    glow.setShader(new android.graphics.RadialGradient(rt, ry, cw * 0.34f,
                            0x99FFB020, 0x00FFB020, android.graphics.Shader.TileMode.CLAMP));
                    cv.drawCircle(rt, ry, cw * 0.34f, glow);
                    glow.setShader(null);
                    cv.drawRoundRect(rt - iw / 2f, fy - ih / 2f, rt + iw / 2f, fy + ih / 2f, iw / 2f, iw / 2f, alive);
                    cv.drawRoundRect(rt - iw / 2f, ry - ih / 2f, rt + iw / 2f, ry + ih / 2f, iw / 2f, iw / 2f, alive);
                }
            }

            // Car Comes Alive: twin headlight beams when lamps are on (longer & brighter for high beam)
            if (lampsOn || highBeamOn) {
                float beamH = Math.min(top + ch * 0.04f, ch * (highBeamOn ? 0.44f : 0.24f));
                if (beamH > dp(c, 4)) {
                    for (int side = -1; side <= 1; side += 2) {
                        float hx = cx + side * cw * 0.30f;
                        float hy = top + ch * 0.04f;
                        float spread = highBeamOn ? 0.34f : 0.24f;
                        path.reset();
                        path.moveTo(hx - cw * 0.06f, hy);
                        path.lineTo(hx + cw * 0.06f, hy);
                        path.lineTo(hx + cw * spread, hy - beamH);
                        path.lineTo(hx - cw * spread, hy - beamH);
                        path.close();
                        alive.setStyle(Paint.Style.FILL);
                        int topCol = highBeamOn ? 0xDDFFFFFF : 0x99E0F2FE;
                        int endCol = highBeamOn ? 0x00BFDBFE : 0x00E0F2FE;
                        alive.setShader(new android.graphics.LinearGradient(hx, hy, hx, hy - beamH,
                                topCol, endCol, android.graphics.Shader.TileMode.CLAMP));
                        cv.drawPath(path, alive);
                        alive.setShader(null);
                    }
                }
            }

            // the motors: a soft light on the driven axle(s)
            if (!Float.isNaN(kw) && Math.abs(kw) >= 2f) {
                int col = kw < 0 ? MainActivity.ACCENT : driveColor;
                float k = Math.min(1f, Math.abs(kw) / 150f);
                int a = Math.round(40 + 120 * k);
                for (int axle = awd ? 0 : 1; axle < 2; axle++) {
                    float gy = wy[axle] + wh / 2f, gr = cw * (0.75f + 0.35f * k);
                    glow.setShader(new android.graphics.RadialGradient(cx, gy, gr,
                            (col & 0x00FFFFFF) | (a << 24), col & 0x00FFFFFF, android.graphics.Shader.TileMode.CLAMP));
                    cv.drawCircle(cx, gy, gr, glow);
                }
                glow.setShader(null);
            }

            if (betaUi && betaCarBmp != null) {
                float aspect = betaCarBmp.getHeight() > 0
                        ? ((float) betaCarBmp.getWidth() / betaCarBmp.getHeight()) : 0.518f;
                float bh = Math.min(h - dp(c, 4), w * 0.72f);
                float bw = bh * aspect;
                float bl = cx - bw * 0.5f, bt = (h - bh) * 0.5f;
                r.set(bl, bt, bl + bw, bt + bh);
                // Soft ambient cyan halo behind the Sealion 7 wireframe
                glow.setShader(new android.graphics.RadialGradient(cx, bt + bh * 0.5f, bh * 0.48f,
                        0x2400F0FF, 0x0000F0FF, android.graphics.Shader.TileMode.CLAMP));
                cv.drawCircle(cx, bt + bh * 0.5f, bh * 0.48f, glow);
                glow.setShader(null);

                boolean lhd = LiveActivity.sideLeft(c);
                cv.save();
                if (lhd) cv.scale(-1f, 1f, cx, bt + bh * 0.5f);
                cv.drawBitmap(betaCarBmp, null, r, bmpPaint);
                cv.restore();

                // Live Driver & Passenger seat glow overlays aligned with sculpted front seats
                float sTop = bt + bh * 0.445f, sBot = bt + bh * 0.575f;
                int drvSeat = NagService.seatDriver, passSeat = NagService.seatPass;
                int leftSeat = lhd ? drvSeat : passSeat;
                int rightSeat = lhd ? passSeat : drvSeat;
                if (leftSeat > 0) {
                    int sc = Seats.heat(leftSeat) ? BrandConfig.WARN : BrandConfig.ACCENT;
                    alive.setStyle(Paint.Style.FILL);
                    alive.setColor((sc & 0x00FFFFFF) | 0x48000000);
                    r.set(bl + bw * 0.30f, sTop, bl + bw * 0.46f, sBot);
                    cv.drawRoundRect(r, dp(c, 5), dp(c, 5), alive);
                }
                if (rightSeat > 0) {
                    int sc = Seats.heat(rightSeat) ? BrandConfig.WARN : BrandConfig.ACCENT;
                    alive.setStyle(Paint.Style.FILL);
                    alive.setColor((sc & 0x00FFFFFF) | 0x48000000);
                    r.set(bl + bw * 0.54f, sTop, bl + bw * 0.70f, sBot);
                    cv.drawRoundRect(r, dp(c, 5), dp(c, 5), alive);
                }
            } else {
                // wheels, tucked under the body
                for (int axle = 0; axle < 2; axle++) {
                    boolean driven = axle == 1 || awd;
                    boolean lit = driven && !Float.isNaN(kw) && Math.abs(kw) >= 2f;
                    wheel.setColor(lit ? (kw < 0 ? 0xFF7A4A24 : 0xFF55585F) : 0xFF2A2C31);
                    float y = wy[axle];
                    r.set(l - wl * 0.45f, y, l + wl * 0.55f, y + wh);
                    cv.drawRoundRect(r, wl * 0.35f, wl * 0.35f, wheel);
                    r.set(rt - wl * 0.55f, y, rt + wl * 0.45f, y + wh);
                    cv.drawRoundRect(r, wl * 0.35f, wl * 0.35f, wheel);
                }

                // body: a rounded nose, the waist pulled in a little between the arches, a fuller tail
                path.reset();
                float nose = top, tail = top + ch;
                path.moveTo(cx, nose);
                path.cubicTo(rt - cw * 0.08f, nose, rt, nose + ch * 0.05f, rt, nose + ch * 0.14f);
                path.cubicTo(rt + cw * 0.015f, top + ch * 0.35f, rt - cw * 0.02f, top + ch * 0.55f, rt, top + ch * 0.68f);
                path.cubicTo(rt, tail - ch * 0.08f, rt - cw * 0.06f, tail, cx, tail);
                path.cubicTo(l + cw * 0.06f, tail, l, tail - ch * 0.08f, l, top + ch * 0.68f);
                path.cubicTo(l + cw * 0.02f, top + ch * 0.55f, l - cw * 0.015f, top + ch * 0.35f, l, nose + ch * 0.14f);
                path.cubicTo(l, nose + ch * 0.05f, l + cw * 0.08f, nose, cx, nose);
                path.close();
                body.setShader(new android.graphics.LinearGradient(l, 0, rt, 0,
                        new int[]{0xFF25272B, 0xFF33363C, 0xFF25272B}, null, android.graphics.Shader.TileMode.CLAMP));
                cv.drawPath(path, body);
                cv.drawPath(path, edge);
                // mirrors
                r.set(l - cw * 0.10f, top + ch * 0.27f, l + cw * 0.02f, top + ch * 0.31f);
                cv.drawRoundRect(r, cw * 0.03f, cw * 0.03f, wheel);
                r.set(rt - cw * 0.02f, top + ch * 0.27f, rt + cw * 0.10f, top + ch * 0.31f);
                cv.drawRoundRect(r, cw * 0.03f, cw * 0.03f, wheel);
                // windscreen into a glass roof, and the rear window
                float in = cw * 0.13f;
                path.reset();
                path.moveTo(l + in * 1.3f, top + ch * 0.30f);
                path.quadTo(cx, top + ch * 0.24f, rt - in * 1.3f, top + ch * 0.30f);
                path.lineTo(rt - in, top + ch * 0.70f);
                path.quadTo(cx, top + ch * 0.73f, l + in, top + ch * 0.70f);
                path.close();
                cv.drawPath(path, glass);
            }
            float in = cw * 0.13f;

            // Car Comes Alive: open sunshade tint, vented/open windows, open doors/bonnet/boot, lamp dots
            if (shadePct > 5) {
                alive.setStyle(Paint.Style.FILL);
                alive.setColor((Math.min(110, 25 + shadePct) << 24) | 0x0038BDF8);
                r.set(l + in * 1.4f, top + ch * 0.38f, rt - in * 1.4f, top + ch * 0.62f);
                cv.drawRoundRect(r, cw * 0.08f, cw * 0.08f, alive);
            }
            if (windowPct > 0) {
                alive.setStyle(Paint.Style.STROKE);
                alive.setStrokeWidth(dp(c, 2.2f));
                alive.setColor(0xFF00D2FF);
                cv.drawLine(l + in * 0.7f, top + ch * 0.34f, l + in * 0.6f, top + ch * 0.66f, alive);
                cv.drawLine(rt - in * 0.7f, top + ch * 0.34f, rt - in * 0.6f, top + ch * 0.66f, alive);
            }
            if (lampsOn) {
                alive.setStyle(Paint.Style.FILL);
                alive.setColor(0xFFE0F2FE);
                cv.drawCircle(cx - cw * 0.30f, top + ch * 0.05f, dp(c, 3f), alive);
                cv.drawCircle(cx + cw * 0.30f, top + ch * 0.05f, dp(c, 3f), alive);
            }
            if (doorMask != 0) {
                boolean lhdDoors = LiveActivity.sideLeft(c);
                // BYD's getDoorStateLeftFront/RightFront report driver/passenger side (swapped on RHD),
                // while getDoorStateLeftRear/RightRear report the car's physical left/right side.
                boolean frontLeftOpen = (doorMask & (lhdDoors ? PulseFeatures.DOOR_FL : PulseFeatures.DOOR_FR)) != 0;
                boolean frontRightOpen = (doorMask & (lhdDoors ? PulseFeatures.DOOR_FR : PulseFeatures.DOOR_FL)) != 0;
                boolean rearLeftOpen = (doorMask & PulseFeatures.DOOR_RL) != 0;
                boolean rearRightOpen = (doorMask & PulseFeatures.DOOR_RR) != 0;
                if (betaUi && betaCarBmp != null) {
                    // Holographic wireframe door / hood / tailgate panels matching car_topdown_wireframe.png
                    float swing = cw * 0.30f;
                    if (frontLeftOpen) {
                        drawWireDoor(cv, c, l + dp(c, 1), top + ch * 0.27f, top + ch * 0.46f, -swing);
                    }
                    if (frontRightOpen) {
                        drawWireDoor(cv, c, rt - dp(c, 1), top + ch * 0.27f, top + ch * 0.46f, +swing);
                    }
                    if (rearLeftOpen) {
                        drawWireDoor(cv, c, l + dp(c, 1), top + ch * 0.51f, top + ch * 0.70f, -swing);
                    }
                    if (rearRightOpen) {
                        drawWireDoor(cv, c, rt - dp(c, 1), top + ch * 0.51f, top + ch * 0.70f, +swing);
                    }
                    if ((doorMask & PulseFeatures.DOOR_HOOD) != 0) {
                        drawWireLid(cv, c, l + cw * 0.14f, top - dp(c, 4), rt - cw * 0.14f, top + ch * 0.15f, true);
                    }
                    if ((doorMask & PulseFeatures.DOOR_BOOT) != 0) {
                        drawWireLid(cv, c, l + cw * 0.14f, top + ch * 0.84f, rt - cw * 0.14f, top + ch + dp(c, 4), false);
                    }
                } else {
                    alive.setStyle(Paint.Style.STROKE);
                    alive.setStrokeWidth(dp(c, 3.2f));
                    alive.setStrokeCap(Paint.Cap.ROUND);
                    alive.setColor(0xFFF59E0B);
                    float swing = cw * 0.24f;
                    if (frontLeftOpen) {
                        cv.drawLine(l, top + ch * 0.28f, l - swing, top + ch * 0.44f, alive);
                    }
                    if (frontRightOpen) {
                        cv.drawLine(rt, top + ch * 0.28f, rt + swing, top + ch * 0.44f, alive);
                    }
                    if (rearLeftOpen) {
                        cv.drawLine(l, top + ch * 0.52f, l - swing, top + ch * 0.68f, alive);
                    }
                    if (rearRightOpen) {
                        cv.drawLine(rt, top + ch * 0.52f, rt + swing, top + ch * 0.68f, alive);
                    }
                    if ((doorMask & PulseFeatures.DOOR_HOOD) != 0) {
                        r.set(l + cw * 0.12f, top - dp(c, 3), rt - cw * 0.12f, top + ch * 0.12f);
                        cv.drawArc(r, 200, 140, false, alive);
                    }
                    if ((doorMask & PulseFeatures.DOOR_BOOT) != 0) {
                        r.set(l + cw * 0.12f, top + ch * 0.88f, rt - cw * 0.12f, top + ch + dp(c, 3));
                        cv.drawArc(r, 20, 140, false, alive);
                    }
                }
            }
            if (!(betaUi && betaCarBmp != null)) {
                r.set(l + in * 1.2f, top + ch * 0.79f, rt - in * 1.2f, top + ch * 0.86f);
                cv.drawRoundRect(r, in * 0.6f, in * 0.6f, glass);
            }

            // pressures beside the wheels, temperatures under them
            if (betaUi && betaCarBmp != null) {
                Paint pBg = new Paint(Paint.ANTI_ALIAS_FLAG);
                Paint pBd = new Paint(Paint.ANTI_ALIAS_FLAG);
                pBd.setStyle(Paint.Style.STROKE);
                pBd.setStrokeWidth(dp(c, 1.2f));
                Paint pTxt = new Paint(Paint.ANTI_ALIAS_FLAG);
                pTxt.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                pTxt.setTextSize(dp(c, 14) * c.getResources().getConfiguration().fontScale);
                pTxt.setTextAlign(Paint.Align.CENTER);
                Paint.FontMetrics pfm = pTxt.getFontMetrics();
                float pw = dp(c, 74), ph = dp(c, 28);
                for (int i = 0; i < 4; i++) {
                    boolean left = i % 2 == 0;
                    float px = left ? Math.max(dp(c, 4), l - pw - dp(c, 14))
                            : Math.min(w - pw - dp(c, 4), rt + dp(c, 14));
                    float py = wy[i / 2] + wh / 2f - ph / 2f;
                    boolean hasVal = p[i] != null && !p[i].equals("–") && !p[i].isEmpty();
                    int col = hasVal ? BrandConfig.GREEN : BrandConfig.SUB;
                    pBg.setColor(hasVal
                            ? (BrandConfig.isLight ? 0xE6D1FAE5 : 0xCC09261E)
                            : (BrandConfig.isLight ? 0xE6E2E8F0 : 0xCC0F1A2E));
                    pBd.setColor((col & 0x00FFFFFF) | 0xBB000000);
                    r.set(px, py, px + pw, py + ph);
                    cv.drawRoundRect(r, ph * 0.45f, ph * 0.45f, pBg);
                    cv.drawRoundRect(r, ph * 0.45f, ph * 0.45f, pBd);
                    pTxt.setColor(col);
                    cv.drawText(hasVal ? (p[i] + " " + unitSuffix) : ("-- " + unitSuffix), r.centerX(),
                            r.centerY() - (pfm.ascent + pfm.descent) * 0.5f, pTxt);
                }
                if (tyreTempBadge != null && !tyreTempBadge.isEmpty()) {
                    String bTxt = "Tyres · " + tyreTempBadge;
                    pTxt.setTextSize(dp(c, 11.5f) * c.getResources().getConfiguration().fontScale);
                    Paint.FontMetrics bfm = pTxt.getFontMetrics();
                    float bw = pTxt.measureText(bTxt) + dp(c, 18);
                    float bh = dp(c, 22);
                    float by = Math.min(h - bh - dp(c, 2), top + ch + dp(c, 4));
                    r.set(cx - bw / 2f, by, cx + bw / 2f, by + bh);
                    pBg.setColor(BrandConfig.isLight ? 0xE6E2E8F0 : 0xCC0D182C);
                    pBd.setColor(BrandConfig.isLight ? 0x99CBD5E1 : 0x9924344F);
                    cv.drawRoundRect(r, bh * 0.5f, bh * 0.5f, pBg);
                    cv.drawRoundRect(r, bh * 0.5f, bh * 0.5f, pBd);
                    pTxt.setColor(BrandConfig.ACCENT_TEXT);
                    cv.drawText(bTxt, r.centerX(), r.centerY() - (bfm.ascent + bfm.descent) * 0.5f, pTxt);
                }
            } else {
                float gap = dp(c, 22);
                Paint.FontMetrics fm = num.getFontMetrics();
                for (int i = 0; i < 4; i++) {
                    boolean left = i % 2 == 0;
                    float x = left ? l - wl * 0.45f - gap : rt + wl * 0.45f + gap;
                    float y = wy[i / 2] + wh / 2f - (fm.ascent + fm.descent) / 2f - (t[i] != null ? dp(c, 9) : 0);
                    num.setTextAlign(left ? Paint.Align.RIGHT : Paint.Align.LEFT);
                    sub.setTextAlign(num.getTextAlign());
                    cv.drawText(p[i], x, y, num);
                    if (t[i] != null) cv.drawText(t[i], x, y + dp(c, 22), sub);
                }
            }
        }

        /** Glowing cyan holographic wireframe side-door panel swung open from its hinge. */
        private void drawWireDoor(Canvas cv, Context c, float hingeX, float hingeY, float latchY, float swingX) {
            float dir = swingX >= 0 ? 1f : -1f;
            float tipX = hingeX + swingX;
            float tipY = latchY - (latchY - hingeY) * 0.12f;
            float thick = dp(c, 4.2f) * dir;

            // 1. Translucent swing-zone wedge
            path.rewind();
            path.moveTo(hingeX, hingeY);
            path.lineTo(tipX, tipY);
            path.quadTo(hingeX + swingX * 0.45f, latchY + dp(c, 2), hingeX, latchY);
            path.close();
            alive.setStyle(Paint.Style.FILL);
            alive.setColor(0x2200F0FF);
            cv.drawPath(path, alive);

            // 2. Wireframe door panel (slender tapered polygon)
            path.rewind();
            path.moveTo(hingeX, hingeY);
            path.lineTo(tipX, tipY);
            path.lineTo(tipX - thick * 0.7f, tipY + dp(c, 3.5f));
            path.lineTo(hingeX - thick * 0.4f, hingeY + dp(c, 4.5f));
            path.close();
            alive.setStyle(Paint.Style.FILL);
            alive.setColor(0x550C2D42);
            cv.drawPath(path, alive);

            // Soft outer glow halo
            alive.setStyle(Paint.Style.STROKE);
            alive.setStrokeCap(Paint.Cap.ROUND);
            alive.setStrokeJoin(Paint.Join.ROUND);
            alive.setStrokeWidth(dp(c, 4.5f));
            alive.setColor(0x3800F0FF);
            cv.drawPath(path, alive);

            // Crisp wireframe outline
            alive.setStrokeWidth(dp(c, 1.6f));
            alive.setColor(0xFF00F0FF);
            cv.drawPath(path, alive);

            // Inner window-glass wireframe rail
            alive.setStrokeWidth(dp(c, 1.0f));
            alive.setColor(0xAA7DD3FC);
            cv.drawLine(hingeX + swingX * 0.18f, hingeY + (tipY - hingeY) * 0.18f + dp(c, 1.5f),
                    hingeX + swingX * 0.85f, hingeY + (tipY - hingeY) * 0.85f + dp(c, 1.5f), alive);

            // Glowing hinge pin
            alive.setStyle(Paint.Style.FILL);
            alive.setColor(0xFF38BDF8);
            cv.drawCircle(hingeX, hingeY, dp(c, 2.2f), alive);
        }

        /** Glowing cyan holographic wireframe hood / tailgate lid panel. */
        private void drawWireLid(Canvas cv, Context c, float leftX, float topY, float rightX, float botY, boolean isHood) {
            float midX = (leftX + rightX) / 2f;
            float inset = (rightX - leftX) * 0.08f;
            path.rewind();
            if (isHood) {
                path.moveTo(leftX + inset, topY);
                path.quadTo(midX, topY - dp(c, 4), rightX - inset, topY);
                path.lineTo(rightX, botY);
                path.quadTo(midX, botY + dp(c, 3), leftX, botY);
            } else {
                path.moveTo(leftX, topY);
                path.quadTo(midX, topY - dp(c, 3), rightX, topY);
                path.lineTo(rightX - inset, botY);
                path.quadTo(midX, botY + dp(c, 5), leftX + inset, botY);
            }
            path.close();

            alive.setStyle(Paint.Style.FILL);
            alive.setColor(0x3000F0FF);
            cv.drawPath(path, alive);

            alive.setStyle(Paint.Style.STROKE);
            alive.setStrokeCap(Paint.Cap.ROUND);
            alive.setStrokeJoin(Paint.Join.ROUND);
            alive.setStrokeWidth(dp(c, 4.5f));
            alive.setColor(0x3800F0FF);
            cv.drawPath(path, alive);

            alive.setStrokeWidth(dp(c, 1.6f));
            alive.setColor(0xFF00F0FF);
            cv.drawPath(path, alive);
        }
    }

    /** A small dial: the way in to the Live page from the menu. */
    static final class Dial extends View {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        Dial(Context c) {
            super(c);
            bg.setColor(MainActivity.CARD);
            line.setColor(MainActivity.SUB);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeWidth(dp(c, 1.6f));
        }

        @Override
        protected void onDraw(Canvas cv) {
            // the big dial in small: a ring of ticks, the first part lit
            float w = getWidth(), h = getHeight(), s = Math.min(w, h);
            cv.drawCircle(w / 2, h / 2, s / 2, bg);
            float ro = s * 0.36f, ri = s * 0.27f, cy = h / 2 + s * 0.03f;
            int n = 13;
            for (int i = 0; i < n; i++) {
                double a = Math.toRadians(135 + 270.0 * i / (n - 1));
                line.setColor(i <= 5 ? MainActivity.TEXT : 0xFF4A4C52);
                float co = (float) Math.cos(a), si = (float) Math.sin(a);
                cv.drawLine(w / 2 + co * ri, cy + si * ri, w / 2 + co * ro, cy + si * ro, line);
            }
        }
    }
}
