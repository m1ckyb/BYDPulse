package au.jaso.naglab;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Wireless CarPlay & Wireless Android Auto projection switcher + privacy-safe Car Report section
 * (CarPlay protocol adapted from chrisfriday/build-your-profiles v1.0.2/v1.0.4, MIT).
 *
 * All Binder transaction codes are resolved dynamically from the car's own CarPlay / Android Auto
 * APKs or /system/framework jars via DexConsts — never hardcoded blindly.
 */
final class ProjectionClient {
    private static final String TAG = DmsClient.TAG;

    // CarPlay service (verified AU Sealion 7)
    private static final String CP_PKG = "com.ts.carplay";
    private static final String CP_CLS = "com.ts.carplay.CarPlayService";
    private static final String CP_DESC = "com.ts.carplay.common.aidl.ICarPlayService";
    private static final String CP_STUB = "Lcom/ts/carplay/common/aidl/ICarPlayService$Stub;";
    private static final String CP_PERM = "car.permission.CARPLAY_DEVICE_LIST";

    // Android Auto service (DiLink 5)
    private static final String AA_PKG = "com.ts.androidauto.projectionservice";
    private static final String AA_ACTION = "com.ts.androidauto.action.AndroidAutoService";
    private static final String AA_DESC = "com.ts.androidauto.sdk.aidl.IAndroidAutoService";
    private static final String AA_STUB = "Lcom/ts/androidauto/sdk/aidl/IAndroidAutoService$Stub;";
    private static final String AA_JAR = "/system/framework/ts-androidauto-adapter.jar";

    private static final AtomicInteger GENERATION = new AtomicInteger(0);
    private static final ProjectionSwitch.LogRing LOG_RING = new ProjectionSwitch.LogRing(25);

    private ProjectionClient() {}

    /** Cancels any active background CarPlay / Android Auto follow-up loop. */
    static void cancelFollow() {
        GENERATION.incrementAndGet();
    }

    private static void logLine(String line) {
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        LOG_RING.add(ts + " " + line);
        Log.w(TAG, "projection: " + line);
    }

    private static Map<String, Integer> readStubCodes(Context ctx, String pkg, String fallbackJar, String stub) {
        Map<String, Integer> out = new LinkedHashMap<>();
        try {
            ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(pkg, 0);
            if (ai != null && ai.sourceDir != null) {
                Map<String, Integer> raw = DexConsts.read(new File(ai.sourceDir), stub);
                for (Map.Entry<String, Integer> e : raw.entrySet()) {
                    if (e.getKey().startsWith("TRANSACTION_")) {
                        out.put(e.getKey().substring("TRANSACTION_".length()), e.getValue());
                    }
                }
            }
        } catch (Throwable ignored) {}
        if (out.isEmpty() && fallbackJar != null) {
            try {
                File f = new File(fallbackJar);
                if (f.canRead()) {
                    Map<String, Integer> raw = DexConsts.read(f, stub);
                    for (Map.Entry<String, Integer> e : raw.entrySet()) {
                        if (e.getKey().startsWith("TRANSACTION_")) {
                            out.put(e.getKey().substring("TRANSACTION_".length()), e.getValue());
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return out;
    }

    /** Lightweight binder session for CarPlayService. */
    private static final class CarPlaySession {
        final Context app;
        final Object lock = new Object();
        IBinder svc;
        boolean bound;
        Integer activeCode, connectCode, disconnectCode;
        String failure;

        final ServiceConnection conn = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, IBinder b) {
                synchronized (lock) { svc = b; lock.notifyAll(); }
            }
            @Override public void onServiceDisconnected(ComponentName n) {
                synchronized (lock) { svc = null; }
            }
        };

        CarPlaySession(Context c) { this.app = c.getApplicationContext(); }

        boolean connect(long timeoutMs) {
            Map<String, Integer> codes = readStubCodes(app, CP_PKG, "/system/framework/ts-carplay-adapter.jar", CP_STUB);
            activeCode = codes.get("getActivedWirelessDevice");
            connectCode = codes.get("connectCarPlay");
            disconnectCode = codes.get("disconnectCarPlay");
            synchronized (lock) {
                if (!bound) {
                    try {
                        bound = app.bindService(new Intent().setClassName(CP_PKG, CP_CLS), conn, Context.BIND_AUTO_CREATE);
                    } catch (Throwable t) {
                        failure = t.getClass().getSimpleName();
                        return false;
                    }
                    if (!bound) return false;
                }
                long end = SystemClock.uptimeMillis() + timeoutMs;
                while (svc == null) {
                    long left = end - SystemClock.uptimeMillis();
                    if (left <= 0) break;
                    try { lock.wait(left); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
                }
                return svc != null;
            }
        }

        void close() {
            synchronized (lock) {
                if (bound) { try { app.unbindService(conn); } catch (Throwable ignored) {} }
                bound = false;
                svc = null;
            }
        }

        boolean activeKnown;
        String activeMac;

        boolean queryActive() {
            IBinder s;
            synchronized (lock) { s = svc; }
            if (s == null || activeCode == null) { activeKnown = false; activeMac = null; return false; }
            Parcel d = Parcel.obtain(), r = Parcel.obtain();
            try {
                d.writeInterfaceToken(CP_DESC);
                if (!s.transact(activeCode, d, r, 0)) {
                    activeKnown = false; failure = "transact false"; return false;
                }
                r.readException();
                if (r.readInt() == 0) {
                    activeKnown = true; activeMac = null; failure = null; return true;
                }
                r.readString(); // name (ignored for privacy)
                r.readString(); // usb serial
                activeMac = r.readString(); // bt mac
                activeKnown = true;
                failure = null;
                return true;
            } catch (Throwable t) {
                activeKnown = false;
                failure = t.getClass().getSimpleName();
                return false;
            } finally {
                d.recycle();
                r.recycle();
            }
        }

        boolean disconnectWireless(String devId) {
            IBinder s;
            synchronized (lock) { s = svc; }
            if (s == null || disconnectCode == null || devId == null) { failure = "no disconnect command"; return false; }
            Parcel d = Parcel.obtain(), r = Parcel.obtain();
            try {
                d.writeInterfaceToken(CP_DESC);
                d.writeString(devId);
                if (!s.transact(disconnectCode, d, r, 0)) { failure = "transact false"; return false; }
                r.readException();
                failure = null;
                return true;
            } catch (Throwable t) {
                failure = t.getClass().getSimpleName();
                return false;
            } finally {
                d.recycle();
                r.recycle();
            }
        }

        boolean connectWireless(String devId) {
            IBinder s;
            synchronized (lock) { s = svc; }
            if (s == null || connectCode == null || devId == null) { failure = "no connect command"; return false; }
            Parcel d = Parcel.obtain(), r = Parcel.obtain();
            try {
                d.writeInterfaceToken(CP_DESC);
                d.writeInt(1);
                d.writeString(devId);
                d.writeInt(1);
                d.writeInt(3);
                if (!s.transact(connectCode, d, r, 0)) { failure = "transact false"; return false; }
                r.readException();
                failure = null;
                return true;
            } catch (Throwable t) {
                failure = t.getClass().getSimpleName();
                return false;
            } finally {
                d.recycle();
                r.recycle();
            }
        }
    }

    /**
     * Follow a driver's phone up to 4 minutes (continues even after setting off):
     * - If the phone supports wireless CarPlay, moves CarPlay via CarPlayService.
     * - If the phone is an Android phone (Android Auto), ensures Bluetooth favorite + connection
     *   and drops other phones via DcmClient so DiLink 5 hands off wireless Android Auto cleanly.
     */
    static void followPhoneAsync(final Context ctx, final String targetMac) {
        if (targetMac == null || targetMac.trim().isEmpty()) return;
        final Context app = ctx.getApplicationContext();
        final int myGen = GENERATION.incrementAndGet();
        new Thread(() -> {
            DcmClient dcm = new DcmClient(app);
            CarPlaySession cp = null;
            try {
                if (!dcm.connect(5000)) {
                    logLine("DCM phone service did not answer");
                    return;
                }
                List<DcmClient.Phone> initial = dcm.phones();
                DcmClient.Phone target = null;
                if (initial != null) {
                    for (DcmClient.Phone p : initial) {
                        if (targetMac.equalsIgnoreCase(p.mac)) { target = p; break; }
                    }
                }
                if (target == null) {
                    logLine("target phone not in paired list");
                    return;
                }

                if (target.wirelessCarPlay) {
                    cp = new CarPlaySession(app);
                    if (!cp.connect(5000)) {
                        logLine("CarPlayService bind failed (" + cp.failure + ")");
                        return;
                    }
                    final CarPlaySession cpRef = cp;
                    ProjectionSwitch.Env env = new ProjectionSwitch.Env() {
                        @Override public List<ProjectionSwitch.Phone> phones() { return toSwitchPhones(dcm.phones()); }
                        @Override public boolean activeKnown() { return cpRef.queryActive(); }
                        @Override public String activeMac() { return cpRef.activeMac; }
                        @Override public boolean letGo(ProjectionSwitch.Phone p) { return cpRef.disconnectWireless(p.id); }
                        @Override public boolean connect(ProjectionSwitch.Phone p) { return cpRef.connectWireless(p.id); }
                        @Override public String failure() { return cpRef.failure; }
                        @Override public void log(String line) { logLine(line); }
                        @Override public boolean sleep(long ms) {
                            SystemClock.sleep(ms);
                            return !Thread.currentThread().isInterrupted() && GENERATION.get() == myGen;
                        }
                        @Override public boolean cancelled() { return GENERATION.get() != myGen; }
                        @Override public long nowMs() { return SystemClock.elapsedRealtime(); }
                    };
                    ProjectionSwitch.Result res = ProjectionSwitch.follow(env, targetMac, true);
                    logLine("CarPlay follow done: " + res.outcome + " (" + res.detail + ")");
                } else {
                    // Wireless Android Auto follow: wait up to 4 min (continues after setting off) for
                    // the driver's Android phone to come online, then set favorite + connect + drop others.
                    long deadline = SystemClock.elapsedRealtime() + ProjectionSwitch.FOLLOW_MAX_MS;
                    boolean loggedWait = false;
                    while (GENERATION.get() == myGen) {
                        List<DcmClient.Phone> cur = dcm.phones();
                        DcmClient.Phone found = null;
                        if (cur != null) {
                            for (DcmClient.Phone p : cur) {
                                if (targetMac.equalsIgnoreCase(p.mac)) { found = p; break; }
                            }
                        }
                        if (found != null && found.online) {
                            DcmClient.Outcome out = dcm.preferPhone(targetMac, true, true);
                            logLine("Android Auto handoff via DCM: ok=" + out.ok);
                            return;
                        }
                        if (SystemClock.elapsedRealtime() >= deadline) {
                            logLine("Android Auto follow: gave up after 4 min (phone offline)");
                            return;
                        }
                        if (!loggedWait) {
                            loggedWait = true;
                            logLine("Android Auto follow: waiting for target phone to come online");
                        }
                        SystemClock.sleep(ProjectionSwitch.FOLLOW_POLL_MS);
                    }
                    logLine("Android Auto follow: superseded");
                }
            } catch (Throwable t) {
                logLine("follow error: " + t.getClass().getSimpleName());
            } finally {
                if (cp != null) cp.close();
                dcm.disconnect();
            }
        }, "bydpulse-projection").start();
    }

    private static List<ProjectionSwitch.Phone> toSwitchPhones(List<DcmClient.Phone> src) {
        if (src == null) return null;
        List<ProjectionSwitch.Phone> out = new ArrayList<>();
        for (DcmClient.Phone p : src) {
            out.add(new ProjectionSwitch.Phone(p.devId, p.mac, p.online, p.wirelessCarPlay, p.wirelessAndroidAuto));
        }
        return out;
    }

    /** Privacy-safe Car Report section (zero phone names or full MACs). */
    static String carReportSection(Context ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("Projection (CarPlay / Android Auto, read-only):\n");
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(CP_PKG, 0);
            boolean granted = ctx.checkSelfPermission(CP_PERM) == PackageManager.PERMISSION_GRANTED;
            Map<String, Integer> cpCodes = readStubCodes(ctx, CP_PKG, "/system/framework/ts-carplay-adapter.jar", CP_STUB);
            sb.append("  CarPlay service: ").append(pi.versionName).append(" (").append(pi.getLongVersionCode())
                    .append("), perm=").append(granted ? "granted" : "denied")
                    .append(", cmds=").append(cpCodes.size())
                    .append(" (active=").append(cpCodes.get("getActivedWirelessDevice"))
                    .append(", conn=").append(cpCodes.get("connectCarPlay"))
                    .append(", disc=").append(cpCodes.get("disconnectCarPlay")).append(")\n");
            sb.append("  CarPlay Now Playing: ").append(MediaWidgetHelper.carPlayDiag()).append('\n');
        } catch (Throwable t) {
            sb.append("  CarPlay service: not installed\n");
        }

        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(AA_PKG, 0);
            Map<String, Integer> aaCodes = readStubCodes(ctx, AA_PKG, AA_JAR, AA_STUB);
            StringBuilder interesting = new StringBuilder();
            for (Map.Entry<String, Integer> e : aaCodes.entrySet()) {
                String k = e.getKey().toLowerCase(Locale.US);
                if (k.contains("connect") || k.contains("device") || k.contains("wireless") || k.contains("active")) {
                    if (interesting.length() > 0) interesting.append(", ");
                    interesting.append(e.getKey()).append('=').append(e.getValue());
                }
            }
            sb.append("  Android Auto service: ").append(pi.versionName).append(" (").append(pi.getLongVersionCode())
                    .append("), cmds=").append(aaCodes.size());
            if (interesting.length() > 0) sb.append(" [").append(interesting).append(']');
            sb.append('\n');
        } catch (Throwable t) {
            sb.append("  Android Auto service: not installed\n");
        }

        List<String> recent = LOG_RING.snapshot();
        if (!recent.isEmpty()) {
            sb.append("  recent projection log (").append(recent.size()).append("):\n");
            for (String l : recent) sb.append("    ").append(l).append('\n');
        }
        return sb.toString();
    }
}
