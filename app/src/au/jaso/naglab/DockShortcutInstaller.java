package au.jaso.naglab;

import android.content.Context;
import android.util.Log;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Installs the bundled standalone "Pulse Pin" dock shortcut APK (au.m1ckyb.bydpulse.dock)
 * directly from BYD Pulse's assets via local ADB (127.0.0.1:5555).
 *
 * BydCarSystemUI removes pinned shortcuts on every ACTION_PACKAGE_REMOVED without checking
 * EXTRA_REPLACING, so updating BYD Pulse normally unpins it. Because Pulse Pin is a separate
 * package that never needs updating, it stays pinned on BYD's stock bottom dock permanently.
 */
final class DockShortcutInstaller {
    static final String PKG = "au.m1ckyb.bydpulse.dock";
    private static final String ASSET = "bydpulse-dock.apk";
    private static final String TAG = DmsClient.TAG;

    private DockShortcutInstaller() {
    }

    static boolean isInstalled(Context c) {
        try {
            c.getPackageManager().getPackageInfo(PKG, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static void install(final MainActivity a, final Runnable onDone) {
        final Sheet progress = new Sheet(a, "Pulse Pin — Stock Dock Shortcut");
        final TextView status = a.text("Extracting bundled shortcut APK...", 18, MainActivity.TEXT, false);
        status.setLineSpacing(a.dp(4), 1f);
        progress.view(status);
        progress.button("Close", false, null);
        progress.show();

        final Context app = a.getApplicationContext();
        new Thread(() -> {
            AdbLocal adb = null;
            try {
                byte[] apk = readAsset(app, ASSET);
                a.runOnUiThread(() -> status.setText("Connecting to local ADB (127.0.0.1:5555)..."));
                adb = AdbLocal.connect("127.0.0.1", 5555, HelperSetup.loadKey(app), "naglab@sealion7",
                        3000, true, 90_000, () -> a.runOnUiThread(() ->
                                status.setText("The car is asking \"Allow USB debugging?\"\nTick \"Always allow\" and tap Allow.")));

                String dir = HelperSetup.workDir(adb);
                String apkPath = dir + "/bydpulse_dock.apk";
                String logPath = dir + "/bydpulse_dock.log";

                String copied = "";
                File ext = app.getExternalFilesDir(null);
                if (ext != null) {
                    File tmp = new File(ext, ASSET);
                    try (FileOutputStream out = new FileOutputStream(tmp)) {
                        out.write(apk);
                    }
                    copied = adb.shell("cp " + HelperScript.quote(tmp.getAbsolutePath()) + " "
                            + apkPath + " 2>/dev/null && wc -c < " + apkPath).trim();
                    tmp.delete();
                }
                if (!copied.equals(String.valueOf(apk.length))) {
                    a.runOnUiThread(() -> status.setText("Uploading shortcut APK via local ADB..."));
                    String last = "";
                    for (String cmd : HelperScript.uploadBytes(apk, apkPath, logPath)) {
                        last = adb.shell(cmd).trim();
                    }
                    copied = last;
                }
                if (!copied.equals(String.valueOf(apk.length))) {
                    throw new Exception("upload failed (" + copied + " vs " + apk.length + ")");
                }

                a.runOnUiThread(() -> status.setText("Installing \"Pulse Pin\" shortcut..."));
                java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
                byte[] digest = md.digest(apk);
                StringBuilder wantHex = new StringBuilder(digest.length * 2);
                for (byte b : digest) wantHex.append(String.format(java.util.Locale.US, "%02x", b & 0xff));
                String res = adb.shell(
                        "WANT=" + wantHex + "; GOT=$(sha256sum " + apkPath + " 2>/dev/null | awk '{print $1}'); "
                                + "if [ -n \"$GOT\" ] && [ \"$GOT\" != \"$WANT\" ]; then "
                                + "echo 'Failure [sha256 mismatch]'; rm -f " + apkPath + " " + logPath + "; exit 1; fi; "
                                + "cat " + apkPath + " | pm install -r -S " + apk.length
                                + " 2>&1; rm -f " + apkPath + " " + logPath).trim();
                Log.w(TAG, "dock-shortcut install: " + res);
                if (res.contains("Success")) {
                    a.runOnUiThread(() -> {
                        status.setText("Installed!\n\nDrag \"Pulse Pin\" onto BYD's bottom dock. It never needs updating, so it stays pinned whenever BYD Pulse updates.");
                        if (onDone != null) onDone.run();
                    });
                } else {
                    final String err = res.isEmpty() ? "no output from pm install" : res;
                    a.runOnUiThread(() -> status.setText("Install failed:\n" + err));
                }
            } catch (java.net.ConnectException e) {
                a.runOnUiThread(() -> status.setText("Wireless ADB is off.\n\nTurn Wireless ADB on briefly, then tap Install again."));
            } catch (AdbLocal.KeyNotTrustedException e) {
                a.runOnUiThread(() -> status.setText("The car hasn't allowed this app's ADB key yet.\n\nTap Install again and tap Allow when prompted."));
            } catch (Throwable t) {
                Log.w(TAG, "dock-shortcut install failed", t);
                a.runOnUiThread(() -> status.setText("Install failed: " + t.getMessage()));
            } finally {
                if (adb != null) adb.close();
            }
        }, "pulse-dock-shortcut-install").start();
    }

    private static byte[] readAsset(Context c, String name) throws Exception {
        try (InputStream in = c.getAssets().open(name);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
