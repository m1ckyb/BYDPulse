package au.jaso.naglab;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

/**
 * About > Back up > Save online / Put back from a code (#106).
 *
 * The same backup file as the phone download (settings, drivers, trips, battery test),
 * locked on the car with AES-256-GCM (BackupCode) and stored on BYD Pulse's Cloudflare Worker
 * with a 28-day rolling inactivity TTL.
 *
 * Once saved (or restored), the car keeps the 16-letter code locally (prefs backup_online_*,
 * excluded from backups) and automatically backs up daily to the same code so the 28-day timer
 * stays fresh without ever needing a new code.
 */
final class BackupOnline {
    private BackupOnline() {
    }

    static final int DAYS = 28;
    private static final long DAILY_MS = 24L * 3_600_000L;
    private static final long RETRY_MS = 30L * 60_000L;

    static final String KEY_CODE = "backup_online_code";
    static final String KEY_UNTIL = "backup_online_until";
    static final String KEY_LAST_AT = "backup_online_last_at";
    static final String KEY_DAILY = "backup_online_daily";

    private static volatile boolean dailyBusy;
    private static volatile long lastTryEl = -RETRY_MS;

    /** What a try came to. code/until on a save; settings/files on a put back. */
    static final class Result {
        enum Kind { OK, OFFLINE, REFUSED, NOT_FOUND, WRONG, FAILED }
        Kind kind;
        String code, why;
        long until;
        int settings, files;

        static Result of(Kind k, String why) {
            Result r = new Result();
            r.kind = k;
            r.why = why;
            return r;
        }
    }

    private static String baseUrl(Context c) {
        String u = ShareClient.pulseCollectorUrl(c);
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    static Result save(Context c) {
        return save(c, true);
    }

    static Result save(Context c, boolean reuseExisting) {
        Context app = c.getApplicationContext();
        try {
            byte[] text = SettingsBackup.saveNow(app).getBytes(StandardCharsets.UTF_8);
            String existing = reuseExisting ? lastCode(app) : null;
            String code = existing != null ? existing : BackupCode.newCode();
            String body = BackupCode.uploadJson(code, BackupCode.lock(text, code));
            NagService.liftDataBlockForUpdate(app);   // a car that keeps apps off its SIM
            String reply = ShareClient.postUrl(baseUrl(app) + "/v1/backup", body);
            if (reply == null) return Result.of(Result.Kind.OFFLINE, null);
            if (!reply.contains("\"ok\":true")) {
                Log.w(NagService.TAG, "backup online: not taken: " + reply);
                return Result.of(Result.Kind.REFUSED, reply);
            }
            long now = System.currentTimeMillis();
            Result r = Result.of(Result.Kind.OK, null);
            r.code = code;
            r.until = now + DAYS * 86_400_000L;
            app.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_CODE, code)
                    .putLong(KEY_UNTIL, r.until)
                    .putLong(KEY_LAST_AT, now)
                    .putBoolean(KEY_DAILY, true)
                    .apply();
            NagService.event(app, "backup online: saved, " + (body.length() / 1024) + " KB, kept " + DAYS + " days");
            return r;
        } catch (Exception e) {
            Log.w(NagService.TAG, "backup online: save", e);
            return Result.of(Result.Kind.FAILED, e.getClass().getSimpleName());
        }
    }

    /** Fetches, unlocks and puts back. The caller restarts the app after an OK. */
    static Result restore(Context c, String code) {
        Context app = c.getApplicationContext();
        try {
            NagService.liftDataBlockForUpdate(app);
            String reply = ShareClient.getUrl(baseUrl(app) + "/v1/backup/" + BackupCode.id(code), 1536 * 1024);
            if (reply == null) return Result.of(Result.Kind.OFFLINE, null);
            byte[] blob = BackupCode.dataFrom(reply);
            if (blob == null) {
                return reply.contains("no such backup") ? Result.of(Result.Kind.NOT_FOUND, null)
                        : Result.of(Result.Kind.REFUSED, reply);
            }
            byte[] text;
            try {
                text = BackupCode.unlock(blob, code);
            } catch (GeneralSecurityException e) {
                return Result.of(Result.Kind.WRONG, null);
            }
            SettingsFile.Data d = SettingsBackup.restore(app, SettingsFile.read(new String(text, StandardCharsets.UTF_8)));
            long now = System.currentTimeMillis();
            // Keep the restored code locally so daily auto-backups resume seamlessly to the same code
            app.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY_CODE, code)
                    .putLong(KEY_UNTIL, now + DAYS * 86_400_000L)
                    .putLong(KEY_LAST_AT, now)
                    .putBoolean(KEY_DAILY, true)
                    .apply();
            Result r = Result.of(Result.Kind.OK, null);
            r.settings = d.settings();
            r.files = d.files.size();
            NagService.event(app, "backup online: put back from a code");
            return r;
        } catch (IllegalArgumentException e) {
            Log.w(NagService.TAG, "backup online: restore", e);
            return Result.of(Result.Kind.WRONG, null);
        } catch (Exception e) {
            Log.w(NagService.TAG, "backup online: restore", e);
            return Result.of(Result.Kind.FAILED, e.getClass().getSimpleName());
        }
    }

    /** Background daily auto-backup tick (called from NagService). Re-encrypts and refreshes the
     *  existing 16-letter code once every 24 h so the 28-day inactivity TTL stays fresh. */
    static void tick(Context c) {
        if (dailyBusy) return;
        SharedPreferences p = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
        if (!p.getBoolean(KEY_DAILY, false)) return;
        String code = p.getString(KEY_CODE, null);
        if (code == null || code.isEmpty()) return;
        long now = System.currentTimeMillis();
        long lastAt = p.getLong(KEY_LAST_AT, 0);
        if (now - lastAt < DAILY_MS) return;
        long el = SystemClock.elapsedRealtime();
        if (el - lastTryEl < RETRY_MS) return;
        lastTryEl = el;
        dailyBusy = true;
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                Result r = save(app, true);
                if (r.kind == Result.Kind.OK) {
                    Log.w(NagService.TAG, "backup online: daily refresh ok (kept " + DAYS + " days)");
                }
            } finally {
                dailyBusy = false;
            }
        }, "bydpulse-daily-backup").start();
    }

    /** The last code this car saved, while the collector still keeps it; else null. */
    static String lastCode(Context c) {
        SharedPreferences p = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE);
        return p.getLong(KEY_UNTIL, 0) > System.currentTimeMillis() ? p.getString(KEY_CODE, null) : null;
    }

    static long lastUntil(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getLong(KEY_UNTIL, 0);
    }

    static long lastAt(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getLong(KEY_LAST_AT, 0);
    }

    static boolean isDailyOn(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getBoolean(KEY_DAILY, false);
    }
}
