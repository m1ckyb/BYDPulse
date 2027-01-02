package au.jaso.naglab;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Update from the car's own screen. Only ever runs when the owner taps "Check for update":
 * the app goes online for nothing else.
 *
 * It reads GitHub's release feed for the newest release, downloads its naglab.apk, and installs
 * it through the car's own debugging connection on 127.0.0.1:5555 (the same one the background
 * helper uses), because the car blocks ordinary installs from its screen. So debugging has to
 * be on. The system refuses an APK that isn't signed with the same key as the installed app,
 * and refuses an older version, so a wrong or tampered file can't replace the app.
 *
 * The feed, not GitHub's API: the API allows 60 anonymous requests an hour per network address,
 * shared by everything behind the same router, and at home that was already used up
 * (13 Nov 2026). The feed has no such ration.
 */
final class Updater {
    interface Found {
        /** tag null = already up to date. error non-null = couldn't check. */
        void result(String tag, String url, String name, String error);
    }

    private static final String TAG = DmsClient.TAG;
    static final String KEY_PRERELEASE = "update_prereleases";
    static final String KEY_AUTO_CHECK = "update_auto_check";
    static final String EXTRA_UPDATE_PROMPT = "update_prompt";
    private static final String UPDATE_CHANNEL = "updates";
    private static final int NOTIFY_UPDATE_ID = 2;
    private static final String REPO = BrandConfig.REPO_URL;
    private static final String FEED = REPO + "/releases.atom";

    /** The release feed as last downloaded by a check: the notes in the update box come out of it
     *  (ReleaseNotes). null = no check yet in this process. */
    static volatile String lastFeed;

    /** Latest update found by a startup/background check in this process. */
    static volatile String pendingTag, pendingUrl, pendingName, dismissedTag;
    private static volatile boolean checkedThisRun, checkingAuto;
    private static volatile int autoTries;
    private static volatile long lastAutoTry;

    private Updater() {
    }

    /** The "Include pre-releases" switch. Until the owner touches it, it is on for someone who
     *  is already on a pre-release (they got there on purpose and expect the next one) and off
     *  for everyone else. Switching it off on a pre-release waits for the next full release. */
    static boolean prereleases(Context ctx) {
        String installed = null;
        try {
            installed = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            // no version: treated as a full release
        }
        return ctx.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_PRERELEASE, Version.isPrerelease(installed));
    }

    static void setPrereleases(Context ctx, boolean on) {
        ctx.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_PRERELEASE, on).apply();
    }

    static boolean autoCheck(Context ctx) {
        return ctx.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_AUTO_CHECK, true);
    }

    static void setAutoCheck(Context ctx, boolean on) {
        ctx.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_AUTO_CHECK, on).apply();
    }

    /** Re-arm the startup update check when the car powers off. */
    static void resetRun() {
        checkedThisRun = false;
        autoTries = 0;
    }

    static String installedVersion(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    /** Silent once-per-start update check. Posts a tap-to-install notification if a newer version
     *  is found, and optionally notifies onFound (for in-app prompt). Retries up to 3 times if
     *  the car isn't online yet right at boot. */
    static void checkOnStart(final Context ctx, final Found onFound) {
        if (!autoCheck(ctx)) return;
        if (pendingTag != null && pendingUrl != null) {
            if (onFound != null && !pendingTag.equals(dismissedTag)) {
                onFound.result(pendingTag, pendingUrl, pendingName, null);
            }
            return;
        }
        if (checkedThisRun || checkingAuto || autoTries >= 3) return;
        long now = android.os.SystemClock.elapsedRealtime();
        if (autoTries > 0 && now - lastAutoTry < 60_000L) return;
        lastAutoTry = now;
        checkingAuto = true;
        final Context app = ctx.getApplicationContext();
        final String installed = installedVersion(app);
        final boolean includePre = prereleases(app);
        new Thread(() -> {
            try {
                NagService.liftDataBlockForUpdate(app);
                String tag = Version.newest(feed(), installed, includePre);
                checkedThisRun = true;
                if (tag != null) {
                    String url = REPO + "/releases/download/" + tag + "/" + BrandConfig.APK_NAME;
                    String name = BrandConfig.APP_NAME + " " + (tag.startsWith("v") ? tag.substring(1) : tag);
                    pendingTag = tag;
                    pendingUrl = url;
                    pendingName = name;
                    Log.w(TAG, "update available on start: " + name + " (installed " + installed + ")");
                    notifyUpdate(app, name);
                    if (onFound != null && !tag.equals(dismissedTag)) {
                        onFound.result(tag, url, name, null);
                    }
                }
            } catch (java.net.UnknownHostException | java.net.SocketTimeoutException | java.net.ConnectException e) {
                autoTries++;
                Log.w(TAG, "startup update check offline (try " + autoTries + "/3)");
            } catch (Throwable t) {
                checkedThisRun = true;
                Log.w(TAG, "startup update check failed: " + t.getMessage());
            } finally {
                checkingAuto = false;
            }
        }, "bydpulse-auto-update").start();
    }

    static void notifyUpdate(Context ctx, String name) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm == null) return;
            nm.createNotificationChannel(new NotificationChannel(UPDATE_CHANNEL, "Updates",
                    NotificationManager.IMPORTANCE_DEFAULT));
            Intent open = new Intent(ctx, MainActivity.class)
                    .putExtra(EXTRA_UPDATE_PROMPT, true)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(ctx, NOTIFY_UPDATE_ID, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(ctx, UPDATE_CHANNEL)
                    .setContentTitle(BrandConfig.APP_NAME + " update available")
                    .setContentText(name + " is out — tap to update and install.")
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(NOTIFY_UPDATE_ID, n);
        } catch (Throwable t) {
            Log.w(TAG, "update notification failed: " + t);
        }
    }

    static void clearNotification(Context ctx) {
        try {
            NotificationManager nm = ctx.getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(NOTIFY_UPDATE_ID);
        } catch (Throwable ignored) {
        }
    }

    static void check(final Context ctx, final String installed, final Found cb) {
        final boolean includePre = prereleases(ctx);
        new Thread(() -> {
            try {
                NagService.liftDataBlockForUpdate(ctx);
                String tag = Version.newest(feed(), installed, includePre);
                if (tag == null) {
                    cb.result(null, null, null, null);
                } else {
                    String name = BrandConfig.APP_NAME + " " + (tag.startsWith("v") ? tag.substring(1) : tag);
                    cb.result(tag, REPO + "/releases/download/" + tag + "/" + BrandConfig.APK_NAME, name, null);
                }
            } catch (java.net.UnknownHostException | java.net.SocketTimeoutException | java.net.ConnectException e) {
                cb.result(null, null, null, "The car isn't online. Connect it to Wi-Fi or a phone hotspot and try again.");
            } catch (Throwable t) {
                Log.w(TAG, "update check failed", t);
                String m = String.valueOf(t.getMessage());
                cb.result(null, null, null, m.contains("HTTP 403") || m.contains("HTTP 429")
                        ? "The update server is turning checks away for now. Try again in an hour."
                        : "Couldn't check for an update (" + m + ").");
            }
        }, "bydpulse-update-check").start();
    }

    /** Downloads and installs. The app is replaced and reopened by the car, so on success this
     *  never reports back: the screen simply comes back on the new version. */
    static void install(final Context ctx, final String url, final HelperSetup.Progress p) {
        new Thread(() -> {
            AdbLocal adb = null;
            try {
                p.step("Downloading the update...");
                byte[] apk = downloadApkVerified(url, p);
                // Stage in external files dir when available (fast shell cat), falling back to internal cache
                // (never fails with "no storage" and still lets PackageManager inspect the APK).
                File extDir = ctx.getExternalFilesDir(null);
                File f = new File(extDir != null ? extDir : ctx.getCacheDir(), "update.apk");
                try (FileOutputStream o = new FileOutputStream(f)) {
                    o.write(apk);
                }
                f.setReadable(true, false);
                // Is it this app, and not older? (The system checks the signature itself.)
                PackageInfo pi = ctx.getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
                PackageInfo mine = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
                if (pi == null) {
                    f.delete();
                    p.done(false, "Download was incomplete or corrupted (" + apk.length + " bytes). Nothing was changed. Please try again.");
                    return;
                }
                if (!ctx.getPackageName().equals(pi.packageName)) {
                    f.delete();
                    p.done(false, "The downloaded file isn't " + BrandConfig.APP_NAME + ". Nothing was changed.");
                    return;
                }
                if (pi.getLongVersionCode() < mine.getLongVersionCode()) {
                    f.delete();
                    p.done(false, "The download is older than what's installed. Nothing was changed.");
                    return;
                }
                p.step("Connecting to the car's debugging...");
                adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(ctx), "naglab@sealion7", 3000,
                        true, 90_000, () -> p.step("The car is asking \"Allow USB debugging?\"\n"
                                + "Tick \"Always allow\" and tap Allow."));
                // A folder the shell can write: /data/local/tmp, or shared storage on cars that
                // refuse writes there (Shark 6, #22).
                String dir = HelperSetup.workDir(adb);
                final String apkPath = dir + "/bydpulse-update.apk", logPath = dir + "/bydpulse-update.log";
                final boolean usual = dir.equals(HelperScript.WORK_DIRS[0]);
                String copied = "";
                if (extDir != null) {
                    copied = adb.shell("rm -f " + logPath + " " + apkPath + " && cat '" + f.getPath() + "' > " + apkPath
                            + " && { chmod 644 " + apkPath + " 2>/dev/null; wc -c < " + apkPath + "; }").trim();
                }
                f.delete();   // no longer needed on app storage
                if (!copied.equals(String.valueOf(apk.length))) {
                    // Some Android 11 firmwares (e.g. Shark 6 SOC_260811_S) restrict shell access to
                    // /storage/emulated/0/Android/data: stream directly to the work folder via ADB.
                    Log.w(TAG, "update: ext copy returned '" + copied + "', falling back to ADB stream");
                    p.step("Uploading update directly via debugging...");
                    copied = uploadApkViaAdb(adb, apk, apkPath, logPath);
                }
                if (!copied.equals(String.valueOf(apk.length))) {
                    throw new Exception("copy failed (" + copied + " vs " + apk.length + ")");
                }
                p.step("Installing " + pi.versionName + ". The app will close and come back by itself...");
                // Detached: installing kills this app, and the command has to outlive it.
                String pkg = ctx.getPackageName();
                // The "sleep 2" matters: on this car a job started as the very last thing in the
                // command dies with the shell before it has detached, and nothing runs at all
                // (seen on the car 13 Nov 2026: three out of three, and never with the sleep).
                // From shared storage the file goes in on stdin: the installer may not be allowed
                // to open a path there. The usual folder keeps the way proven on the Sealion.
                // Shared storage can be written by any app, so the file is checked against what
                // was downloaded and checked above, right before it goes in.
                // Verify SHA-256 right before install on every path (#21) to close the staging TOCTOU window.
                String install = HelperScript.installChecked(apkPath, apk.length, sha256(apk));
                adb.shell(HelperScript.detachedInstall(install, logPath, apkPath, pkg));
                // A good install kills this app part way, so this thread simply stops. Still
                // here means it never began, it is slow, or it was refused: the log says which
                // (it exists from the moment the installer starts).
                String log = "";
                boolean started = false;
                for (int i = 0; i < 45 && !log.contains("Failure"); i++) {   // up to a minute and a half
                    Thread.sleep(2_000);
                    String out = adb.shell("[ -f " + logPath + " ] && echo NAGLAB_STARTED; cat " + logPath + " 2>/dev/null");
                    started |= out.contains("NAGLAB_STARTED");
                    log = out.replace("NAGLAB_STARTED", "").trim();
                    if (!started && i >= 4) break;   // ten seconds and still no sign of it
                }
                p.done(false, log.contains("Failure") ? "The car didn't accept the update: " + log
                        : !started ? "The install didn't start. Nothing was changed. Try again."
                        : "The install is taking longer than it should. Give it a minute. If the app doesn't "
                        + "come back by itself, open it and check the version in About.");
            } catch (java.net.ConnectException e) {
                p.done(false, "Debugging is off. Turn it on the way you did to install, then try again.");
            } catch (AdbLocal.KeyNotTrustedException e) {
                p.done(false, "The car hasn't allowed this app yet. Try again and tap Allow when the car asks.");
            } catch (java.net.UnknownHostException | java.net.SocketTimeoutException e) {
                p.done(false, "The car isn't online. Connect it to Wi-Fi or a phone hotspot and try again.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Throwable t) {
                Log.w(TAG, "update failed", t);
                String msg = String.valueOf(t.getMessage());
                p.done(false, msg.contains("HTTP 404")
                        ? "That version's app file isn't on the server yet. Try again later. Nothing was changed."
                        : (msg.contains("incomplete download") || msg.contains("checksum mismatch"))
                        ? "Download was incomplete or corrupted (" + msg + "). Nothing was changed. Please try again."
                        : "The update didn't go through (" + msg + "). Nothing was changed.");
            } finally {
                if (adb != null) adb.close();
            }
        }, "bydpulse-update").start();
    }

    static String sha256(byte[] b) throws java.security.NoSuchAlgorithmException {
        byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(b);
        StringBuilder s = new StringBuilder();
        for (byte x : d) s.append(String.format(java.util.Locale.ROOT, "%02x", x));
        return s.toString();
    }

    /** Fallback when shell cannot read /storage/emulated/0/Android/data: stream base64 chunks
     *  directly to apkPath over local ADB (each command stays well under adbd's 4096-byte OPEN limit). */
    private static String uploadApkViaAdb(AdbLocal adb, byte[] apk, String apkPath, String logPath) throws Exception {
        String last = "";
        for (String c : HelperScript.uploadBytes(apk, apkPath, logPath)) last = adb.shell(c);
        return last.trim();
    }

    /** The release feed, plus the latest full release when 10 test builds have pushed it out
     *  of the feed (Version.hasFullRelease). */
    private static String feed() throws Exception {
        String f = new String(get(FEED, 1 << 20), StandardCharsets.UTF_8);
        lastFeed = f;
        if (Version.hasFullRelease(f)) return f;
        try {
            return Version.withRelease(f, Version.tagOf(finalUrl(REPO + "/releases/latest")));
        } catch (Throwable t) {
            Log.w(TAG, "latest full release: " + t.getMessage());
            return f;
        }
    }

    /** Where an address leads after GitHub's redirects. */
    private static String finalUrl(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(20_000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "NagKiller");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            return c.getURL().toString();
        } finally {
            c.disconnect();
        }
    }

    /** Downloads the APK with up to 3 attempts, verifying Content-Length and an optional
     *  sibling ".sha256" checksum file (when published alongside the release). */
    private static byte[] downloadApkVerified(String url, HelperSetup.Progress p) throws Exception {
        String expectedSha = null;
        try {
            String raw = new String(get(url + ".sha256", 4096), StandardCharsets.UTF_8);
            expectedSha = Version.parseSha256(raw);
            if (expectedSha != null) Log.i(TAG, "update: expected SHA-256 " + expectedSha.substring(0, 12) + "...");
        } catch (Throwable t) {
            Log.i(TAG, "update: no .sha256 sidecar (" + t.getMessage() + "), falling back to Content-Length + APK parse");
        }
        Exception lastErr = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            if (attempt > 1) {
                p.step("Download interrupted — retrying (" + attempt + "/3)...");
                Thread.sleep(1_500);
            }
            try {
                byte[] apk = get(url, 20 << 20);
                if (apk.length < 1024) {
                    throw new java.io.IOException("incomplete download (" + apk.length + " bytes)");
                }
                if (expectedSha != null) {
                    String actual = sha256(apk);
                    if (!expectedSha.equals(actual)) {
                        Log.w(TAG, "update: SHA-256 mismatch on attempt " + attempt + " (got " + actual + ")");
                        throw new java.io.IOException("checksum mismatch");
                    }
                    Log.i(TAG, "update: SHA-256 verified (" + apk.length + " bytes)");
                }
                return apk;
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                lastErr = e;
                String msg = String.valueOf(e.getMessage());
                if (msg.contains("HTTP 404") || attempt == 3) throw e;
                Log.w(TAG, "update download attempt " + attempt + " failed: " + msg);
            }
        }
        throw lastErr != null ? lastErr : new java.io.IOException("download failed");
    }

    private static byte[] get(String url, int max) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(20_000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", BrandConfig.USER_AGENT);
        c.setRequestProperty("Accept", "*/*");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            long expected = c.getContentLengthLong();
            if (expected > max) throw new Exception("too large");
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    o.write(buf, 0, n);
                    if (o.size() > max) throw new Exception("too large");
                }
                if (expected > 0 && o.size() != expected) {
                    throw new java.io.IOException("incomplete download (" + o.size() + " of " + expected + " bytes)");
                }
                return o.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }
}
