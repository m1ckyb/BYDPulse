package au.jaso.naglab;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Optional ABRP (A Better Routeplanner) live telemetry uplink client + temporary local Wi-Fi
 * setup server (port 8766) so drivers can paste their ABRP Generic Token from their phone via QR.
 *
 * Opt-in only: disabled by default and never transmits until enabled with a user token.
 * Works identically on both Private and Public builds (pushes directly to ABRP's public API).
 */
final class AbrpClient {
    static final String KEY_ENABLED = "abrp_enabled";
    static final String KEY_TOKEN = "abrp_token";
    static final String KEY_API_KEY = "abrp_api_key";
    static final String KEY_SEND_GPS = "abrp_send_gps";

    private static final int CONNECT_TIMEOUT_MS = 6_000;
    private static final int READ_TIMEOUT_MS = 8_000;

    private static volatile boolean inFlight;
    private static volatile long lastPushElapsedMs;
    private static volatile long lastSuccessWallMs;
    private static volatile float lastSoc = Float.NaN;
    private static volatile String lastError = "";
    private static volatile int pushCount;

    interface TestCallback {
        void onResult(boolean ok, String message);
    }

    private AbrpClient() {
    }

    static boolean isEnabled(Context c) {
        return prefs(c).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_ENABLED, on).apply();
    }

    static String token(Context c) {
        return prefs(c).getString(KEY_TOKEN, "").trim();
    }

    static void setToken(Context c, String tok) {
        prefs(c).edit().putString(KEY_TOKEN, tok == null ? "" : tok.trim()).apply();
    }

    static String apiKey(Context c) {
        return prefs(c).getString(KEY_API_KEY, "").trim();
    }

    static void setApiKey(Context c, String key) {
        prefs(c).edit().putString(KEY_API_KEY, key == null ? "" : key.trim()).apply();
    }

    static boolean isSendGps(Context c) {
        return prefs(c).getBoolean(KEY_SEND_GPS, true);
    }

    static void setSendGps(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_SEND_GPS, on).apply();
    }

    static String statusSummary(Context c) {
        if (!isEnabled(c)) return "Off";
        if (token(c).isEmpty()) return "Token needed";
        if (lastSuccessWallMs > 0L) {
            long agoSec = Math.max(0L, (System.currentTimeMillis() - lastSuccessWallMs) / 1000L);
            String ago = agoSec < 60 ? (agoSec + "s ago") : ((agoSec / 60) + "m ago");
            return "Active · sent " + ago + " (" + pushCount + ")";
        }
        if (lastError != null && !lastError.isEmpty()) return "Error: " + lastError;
        return "Ready · waiting for drive/charge";
    }

    /** Called periodically from NagService.tripTick() on the handler thread. Non-blocking. */
    static void tick(Context c, Trips.Reading r, float drivePowerKw, float speedKmh,
                     boolean parked, boolean charging, boolean dcfc, float chargeKw,
                     float extTemp, float battTemp) {
        if (r == null) return;
        final Context app = c.getApplicationContext();
        if (!isEnabled(app)) return;
        final String tok = token(app);
        if (tok.isEmpty()) return;

        float soc = r.soc;
        boolean driving = !parked && !charging && (!Float.isNaN(speedKmh) && speedKmh > 0.5f);
        long nowEl = SystemClock.elapsedRealtime();
        if (!AbrpTelemetry.shouldPush(nowEl, lastPushElapsedMs, lastSoc, soc, driving, charging, inFlight)) {
            return;
        }

        // ABRP convention: negative power while charging, positive while discharging/driving
        float power;
        if (charging) {
            power = !Float.isNaN(chargeKw) ? -Math.abs(chargeKw) : Float.NaN;
        } else {
            power = drivePowerKw;
        }
        float speed = (!Float.isNaN(speedKmh) && speedKmh >= 0f) ? speedKmh : 0f;
        float odo = r.odo;
        long utcSec = System.currentTimeMillis() / 1000L;

        double lat = Double.NaN, lon = Double.NaN, elev = Double.NaN;
        float heading = Float.NaN;
        if (isSendGps(app)) {
            Location loc = lastKnownGps(app);
            if (loc != null) {
                lat = loc.getLatitude();
                lon = loc.getLongitude();
                if (loc.hasAltitude()) elev = loc.getAltitude();
                if (loc.hasBearing()) heading = loc.getBearing();
            }
        }

        final String url = AbrpTelemetry.buildUrl(apiKey(app), tok);
        final String body = AbrpTelemetry.buildJson(utcSec, soc, power, speed,
                charging, dcfc, parked, extTemp, battTemp, odo, lat, lon, elev, heading);
        final float sentSoc = soc;

        inFlight = true;
        new Thread(() -> {
            try {
                String resp = post(url, body);
                if (resp == null) {
                    // On EU cars BYD can block sideloaded apps on the car's SIM; lift once and retry
                    String lift = NagService.liftDataBlockFor(app, "ABRP");
                    if ("lifted".equals(lift)) {
                        SystemClock.sleep(2_500);
                        resp = post(url, body);
                    }
                }
                lastPushElapsedMs = SystemClock.elapsedRealtime();
                if (AbrpTelemetry.parseStatus(resp)) {
                    lastSoc = sentSoc;
                    lastSuccessWallMs = System.currentTimeMillis();
                    lastError = "";
                    pushCount++;
                } else {
                    lastError = resp == null ? "no network" : "rejected";
                    Log.w(DmsClient.TAG, "abrp: push failed (" + lastError + ", token " + AbrpTelemetry.maskToken(tok) + ")");
                }
            } finally {
                inFlight = false;
            }
        }, "bydpulse-abrp").start();
    }

    /** Sends a single test point to ABRP and reports the result on the main thread. */
    static void testConnection(Context c, String tokenOverride, String apiKeyOverride, TestCallback cb) {
        final Context app = c.getApplicationContext();
        final String tok = tokenOverride != null ? tokenOverride.trim() : token(app);
        final String key = apiKeyOverride != null ? apiKeyOverride.trim() : apiKey(app);
        final Handler main = new Handler(Looper.getMainLooper());
        if (tok.isEmpty()) {
            if (cb != null) main.post(() -> cb.onResult(false, "Please enter your ABRP Generic User Token first."));
            return;
        }
        new Thread(() -> {
            Trips.Reading live = NagService.live;
            float soc = (live != null && !Float.isNaN(live.soc) && live.soc >= 0f && live.soc <= 100f) ? live.soc : 75f;
            float odo = (live != null && !Float.isNaN(live.odo) && live.odo > 0f) ? live.odo : Float.NaN;
            String url = AbrpTelemetry.buildUrl(key, tok);
            String body = AbrpTelemetry.buildJson(System.currentTimeMillis() / 1000L, soc, 0f, 0f,
                    false, false, true, NagService.outsideTemp, Float.NaN, odo,
                    Double.NaN, Double.NaN, Double.NaN, Float.NaN);
            String resp = post(url, body);
            if (resp == null) {
                String lift = NagService.liftDataBlockFor(app, "ABRP");
                if ("lifted".equals(lift)) {
                    SystemClock.sleep(2_500);
                    resp = post(url, body);
                }
            }
            final boolean ok = AbrpTelemetry.parseStatus(resp);
            final String msg;
            if (ok) {
                lastSuccessWallMs = System.currentTimeMillis();
                lastError = "";
                msg = "Connected to ABRP! Sent SoC " + Math.round(soc) + "%.";
            } else if (resp == null) {
                msg = "Could not reach ABRP (check Wi-Fi or car SIM data).";
            } else {
                msg = "ABRP rejected token (" + AbrpTelemetry.maskToken(tok) + "). Check your Generic Token.";
            }
            if (cb != null) main.post(() -> cb.onResult(ok, msg));
        }, "bydpulse-abrp-test").start();
    }

    private static String post(String urlStr, String jsonBody) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("User-Agent", BrandConfig.USER_AGENT);
            byte[] payload = jsonBody.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            int code = conn.getResponseCode();
            InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
            if (is == null) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null && sb.length() < 4096) sb.append(line);
            }
            return sb.toString();
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static Location lastKnownGps(Context c) {
        try {
            if (c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                    != PackageManager.PERMISSION_GRANTED) {
                return null;
            }
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return null;
            Location loc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (loc == null) return null;
            // Only send fixes fresher than 2 minutes
            long ageMs = System.currentTimeMillis() - loc.getTime();
            return (ageMs >= 0L && ageMs <= 120_000L) ? loc : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
    }

    /**
     * Temporary local HTTP server (port 8766) active ONLY while the ABRP Configure sheet is open.
     * Lets the driver scan a QR code on their phone (on the same Wi-Fi/hotspot) and paste their
     * ABRP Generic Token + optional custom API key without typing on the car touchscreen.
     */
    static final class SetupServer {
        private final Context app;
        private final Runnable onSaved;
        private final String authToken;
        private volatile ServerSocket server;

        SetupServer(Context c, Runnable onSaved) {
            this.app = c.getApplicationContext();
            this.onSaved = onSaved;
            byte[] b = new byte[12];
            new java.security.SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder(b.length * 2);
            for (byte v : b) sb.append(String.format(java.util.Locale.US, "%02x", v & 0xff));
            this.authToken = sb.toString();
        }

        String authQuery() {
            return "?k=" + authToken;
        }

        boolean start() {
            try {
                server = new ServerSocket(AbrpTelemetry.SETUP_PORT);
            } catch (Exception e) {
                return false;
            }
            Thread t = new Thread(() -> {
                ServerSocket s = server;
                while (s != null && !s.isClosed()) {
                    try (Socket sock = s.accept()) {
                        handle(sock);
                    } catch (Exception ignored) {
                    }
                }
            }, "bydpulse-abrp-setup");
            t.setDaemon(true);
            t.start();
            return true;
        }

        void stop() {
            ServerSocket s = server;
            server = null;
            try {
                if (s != null) s.close();
            } catch (Exception ignored) {
            }
        }

        private void handle(Socket sock) throws Exception {
            sock.setSoTimeout(4_000);
            InputStream in = sock.getInputStream();
            byte[] buf = new byte[4096];
            int total = 0;
            int n;
            while (total < buf.length && (n = in.read(buf, total, buf.length - total)) > 0) {
                total += n;
                String soFar = new String(buf, 0, total, StandardCharsets.UTF_8);
                int hdrEnd = soFar.indexOf("\r\n\r\n");
                if (hdrEnd >= 0) {
                    if (!soFar.startsWith("POST ")) break;
                    int cl = contentLength(soFar.substring(0, hdrEnd));
                    int bodyHave = total - (hdrEnd + 4);
                    if (cl <= 0 || bodyHave >= cl) break;
                }
            }
            String req = new String(buf, 0, total, StandardCharsets.UTF_8);
            String firstLine = req.split("\r\n", 2)[0];
            boolean authorized = firstLine.contains("k=" + authToken);
            if (!authorized) {
                byte[] deny = "Forbidden: scan the QR code on the car screen.".getBytes(StandardCharsets.UTF_8);
                OutputStream out = sock.getOutputStream();
                out.write(("HTTP/1.0 403 Forbidden\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: "
                        + deny.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(deny);
                out.flush();
                return;
            }
            boolean saved = false;
            if (req.startsWith("POST ")) {
                int hdrEnd = req.indexOf("\r\n\r\n");
                String body = hdrEnd >= 0 ? req.substring(hdrEnd + 4) : "";
                String tok = AbrpTelemetry.parseFormField(body, "token");
                String key = AbrpTelemetry.parseFormField(body, "api_key");
                if (!tok.isEmpty()) {
                    setToken(app, tok);
                    setApiKey(app, key);
                    setEnabled(app, true);
                    saved = true;
                    if (onSaved != null) {
                        new Handler(Looper.getMainLooper()).post(onSaved);
                    }
                }
            }
            byte[] html = AbrpTelemetry.setupPageHtml(
                    AbrpTelemetry.maskToken(token(app)), apiKey(app), saved)
                    .getBytes(StandardCharsets.UTF_8);
            OutputStream out = sock.getOutputStream();
            out.write(("HTTP/1.0 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "
                    + html.length + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.write(html);
            out.flush();
        }

        private static int contentLength(String headers) {
            for (String line : headers.split("\r\n")) {
                if (line.regionMatches(true, 0, "Content-Length:", 0, 15)) {
                    try {
                        return Math.min(4096, Math.max(0, Integer.parseInt(line.substring(15).trim())));
                    } catch (Exception ignored) {
                    }
                }
            }
            return 0;
        }
    }
}
