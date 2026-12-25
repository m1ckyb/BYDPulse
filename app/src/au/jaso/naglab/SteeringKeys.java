package au.jaso.naglab;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;

import dalvik.system.PathClassLoader;

/**
 * Steering-wheel / hardware key mapping for BYD DiLink 5 (supports mapping ALL / ANY buttons:
 * short press, long press, and steering-wheel scroll wheel).
 *
 * Uses the verified DiLink 5 subscription path adapted from Yash Srivastava's Overdrive-release
 * (Dilink5KeySource + BydDeviceHelper.withBydPermissionBypass, MIT):
 * - Loads android.hardware.bydauto.SettingsManagerImpl and com.ts.lib.settings.key.OnKeyListener
 *   from the SAME PathClassLoader on /system/framework/ts-framework.jar.
 * - Passes a ContextWrapper answering PERMISSION_GRANTED for BYD internal checks so
 *   SettingsManagerImpl.getInstance(...) succeeds without SecurityException.
 * - Subscribes off-thread and waits up to 30 s for getKeySettingsManager() to finish binding.
 *
 * Note: DiLink 5 key callbacks are observational (BYD's own key action still runs), so unused
 * buttons or long-presses work best.
 */
final class SteeringKeys {
    private static final String TAG = DmsClient.TAG;
    private static final String KEY_ENABLED = "pulse_key_enabled";
    private static final String KEY_BINDINGS = "pulse_key_bindings_v2";
    private static final String TS_FRAMEWORK = "/system/framework/ts-framework.jar:/system/framework/ts-platform-library.jar";

    private static final long DEBOUNCE_MS = 500L;
    private static final long LEARN_TIMEOUT_MS = 15_000L;

    interface LearnCallback {
        void onLearned(int keyCode, int click);
        void onTimeout();
    }

    private static final Handler mainH = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static volatile boolean started;
    private static volatile boolean subscribed;
    private static volatile String statusDetail = "Off";
    private static volatile String diagDetail = "not started";
    private static volatile String lastEvent = "None yet";
    private static volatile Object listenerRef;
    private static volatile Object samRef;
    private static volatile Object keysMgrRef;
    private static volatile long lastTriggerMs;
    private static volatile LearnCallback learnCb;
    private static volatile Runnable learnTimeoutTask;

    private SteeringKeys() {
    }

    // ---- Saved settings ----

    static boolean isEnabled(Context c) {
        return c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, on).apply();
        if (on) {
            start(c);
            NagService.sync(c);
        } else {
            stop();
            NagService.sync(c);
        }
    }

    static List<KeyBindings.Binding> bindings(Context c) {
        String raw = c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).getString(KEY_BINDINGS, "");
        return KeyBindings.decode(raw);
    }

    static void saveBindings(Context c, List<KeyBindings.Binding> list) {
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_BINDINGS, KeyBindings.encode(list)).apply();
    }

    static void upsertBinding(Context c, int keyCode, int click, String actionId) {
        saveBindings(c, KeyBindings.upsert(bindings(c), keyCode, click, actionId));
    }

    static void removeBindingAt(Context c, int index) {
        saveBindings(c, KeyBindings.removeAt(bindings(c), index));
    }

    static void clearAllBindings(Context c) {
        c.getSharedPreferences(NagService.PREFS, Context.MODE_PRIVATE).edit().remove(KEY_BINDINGS).apply();
    }

    static boolean isLearning() {
        return learnCb != null;
    }

    static String statusLine(Context c) {
        if (learnCb != null) return "Listening… press any steering-wheel button (15 s) [" + statusDetail + "]";
        int n = bindings(c).size();
        String base = !isEnabled(c) ? "Off" : statusDetail;
        return base + " · " + n + (n == 1 ? " button mapped" : " buttons mapped")
                + " · Last: " + lastEvent;
    }

    static String diagLine(Context c) {
        return "enabled=" + isEnabled(c) + ", subscribed=" + subscribed
                + ", status=" + statusDetail + ", last=" + lastEvent
                + ", detail=" + diagDetail;
    }

    static void beginLearn(Context c, LearnCallback cb) {
        cancelLearn();
        learnCb = cb;
        start(c);
        learnTimeoutTask = () -> {
            LearnCallback pending = learnCb;
            learnCb = null;
            learnTimeoutTask = null;
            if (pending != null) pending.onTimeout();
        };
        mainH.postDelayed(learnTimeoutTask, LEARN_TIMEOUT_MS);
    }

    static void cancelLearn() {
        learnCb = null;
        if (learnTimeoutTask != null) {
            mainH.removeCallbacks(learnTimeoutTask);
            learnTimeoutTask = null;
        }
    }

    // ---- DiLink 5 ContextWrapper for BYD internal permission check (MIT, Overdrive-release) ----

    private static final class BydPermissionContext extends ContextWrapper {
        BydPermissionContext(Context base) {
            super(base);
        }

        private static boolean isBydPerm(String p) {
            return p != null && (p.startsWith("android.permission.BYD") || p.startsWith("car.permission."));
        }

        @Override public Context getApplicationContext() { return this; }

        @Override public int checkPermission(String p, int pid, int uid) {
            return isBydPerm(p) ? PackageManager.PERMISSION_GRANTED : super.checkPermission(p, pid, uid);
        }

        @Override public int checkCallingPermission(String p) {
            return isBydPerm(p) ? PackageManager.PERMISSION_GRANTED : super.checkCallingPermission(p);
        }

        @Override public int checkCallingOrSelfPermission(String p) {
            return isBydPerm(p) ? PackageManager.PERMISSION_GRANTED : super.checkCallingOrSelfPermission(p);
        }

        @Override public int checkSelfPermission(String p) {
            return isBydPerm(p) ? PackageManager.PERMISSION_GRANTED : super.checkSelfPermission(p);
        }
    }

    // ---- DiLink 5 subscription (off-thread, resilient async bind wait) ----

    static void start(Context c) {
        if (c == null) return;
        synchronized (LOCK) {
            if (started) return;
            started = true;
            statusDetail = "Connecting to DiLink 5 key service…";
        }
        final Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        Thread t = new Thread(() -> subscribe(app), "bydpulse-keys");
        t.setDaemon(true);
        t.start();
    }

    static void stop() {
        synchronized (LOCK) {
            started = false;
            subscribed = false;
            statusDetail = "Off";
        }
    }

    private static void subscribe(final Context app) {
        StringBuilder diag = new StringBuilder();
        try {
            ClassLoader loader = new PathClassLoader(TS_FRAMEWORK, SteeringKeys.class.getClassLoader());
            Context wrapped = new BydPermissionContext(app);
            Class<?> listenerType = Class.forName(
                    "com.ts.lib.settings.key.OnKeyListener", true, loader);

            InvocationHandler handler = (proxy, method, args) -> {
                String name = method.getName();
                if ("onKeyClick".equals(name) && args != null && args.length >= 2) {
                    int kv = ((Number) args[0]).intValue();
                    int clk = ((Number) args[1]).intValue();
                    handleKeyEvent(app, kv, clk);
                    return null;
                }
                if ("onIdlerWheel".equals(name) && args != null && args.length >= 1) {
                    int val = ((Number) args[0]).intValue();
                    handleKeyEvent(app, KeyBindings.WHEEL_BASE + (val & 0xFFFF), KeyBindings.CLICK_WHEEL);
                    return null;
                }
                if ("equals".equals(name)) return proxy == (args != null && args.length > 0 ? args[0] : null);
                if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                if ("toString".equals(name)) return "BYDPulseSteeringKeys";
                return null;
            };

            Object proxy = Proxy.newProxyInstance(loader, new Class<?>[]{listenerType}, handler);
            listenerRef = proxy;
            int regCount = 0;
            Object keysMgr = null;

            // Primary DiLink 5 path (verified in /system/framework/ts-framework.jar):
            // com.ts.lib.settings.SettingsAdapterManager -> connect() -> isServiceBound()
            // -> getSettingsAdapterManager("key") -> KeySettingsManager
            // -> subscribeKeyCallback(OnKeyListener) + subscribeKeyCallback()
            try {
                Class<?> samClass = Class.forName(
                        "com.ts.lib.settings.SettingsAdapterManager", true, loader);
                Object sam = samClass.getMethod("getInstance", Context.class).invoke(null, wrapped);
                samRef = sam;
                Method isBound = samClass.getMethod("isServiceBound");
                if (!Boolean.TRUE.equals(isBound.invoke(sam))) {
                    samClass.getMethod("connect").invoke(sam);
                }
                boolean bound = false;
                for (int attempt = 0; attempt < 120 && started; attempt++) {
                    if (Boolean.TRUE.equals(isBound.invoke(sam))) {
                        bound = true;
                        break;
                    }
                    SystemClock.sleep(250L);
                }
                diag.append("sam.bound=").append(bound);
                if (bound) {
                    keysMgr = samClass.getMethod("getSettingsAdapterManager", String.class)
                            .invoke(sam, "key");
                }
            } catch (Throwable e) {
                Throwable c = (e instanceof InvocationTargetException && e.getCause() != null) ? e.getCause() : e;
                diag.append("sam=").append(c.getClass().getSimpleName());
            }

            // Fallback path for other DiLink builds that expose android.hardware.bydauto.SettingsManagerImpl
            if (keysMgr == null) {
                try {
                    Class<?> settingsClass = Class.forName(
                            "android.hardware.bydauto.SettingsManagerImpl", true, loader);
                    Object settings = settingsClass.getMethod("getInstance", Context.class).invoke(null, wrapped);
                    try {
                        settingsClass.getMethod("setOnKeyListener", listenerType).invoke(settings, proxy);
                        regCount++;
                        diag.append("; smi.setOnKeyListener=ok");
                    } catch (Throwable ignored) {
                    }
                    Method getKeys = settingsClass.getMethod("getKeySettingsManager");
                    for (int attempt = 0; attempt < 40 && keysMgr == null && started; attempt++) {
                        keysMgr = getKeys.invoke(settings);
                        if (keysMgr == null) SystemClock.sleep(250L);
                    }
                } catch (Throwable e) {
                    Throwable c = (e instanceof InvocationTargetException && e.getCause() != null) ? e.getCause() : e;
                    diag.append("; smi=").append(c.getClass().getSimpleName());
                }
            }

            // Register our OnKeyListener on KeySettingsManager AND activate Binder IPC subscription
            if (keysMgr != null) {
                keysMgrRef = keysMgr;
                diag.append("; ksm=").append(keysMgr.getClass().getSimpleName());
                try {
                    keysMgr.getClass().getMethod("subscribeKeyCallback", listenerType).invoke(keysMgr, proxy);
                    regCount++;
                    diag.append("; ksm.subscribe(listener)=ok");
                } catch (Throwable e) {
                    Throwable c = (e instanceof InvocationTargetException && e.getCause() != null) ? e.getCause() : e;
                    diag.append("; ksm.subscribe(listener)=").append(c.getClass().getSimpleName());
                }
                try {
                    keysMgr.getClass().getMethod("subscribeKeyCallback").invoke(keysMgr);
                    diag.append("; ksm.subscribe()=ok");
                } catch (Throwable e) {
                    Throwable c = (e instanceof InvocationTargetException && e.getCause() != null) ? e.getCause() : e;
                    diag.append("; ksm.subscribe()=").append(c.getClass().getSimpleName());
                }
            } else {
                diag.append("; ksm=null");
            }

            subscribed = regCount > 0;
            statusDetail = subscribed
                    ? "Connected (DiLink 5)"
                    : "Key service unavailable (" + diag + ")";
            diagDetail = diag.toString();
            Log.w(TAG, "steering-keys: " + statusDetail + " | " + diagDetail);
        } catch (Throwable t) {
            Throwable cause = (t instanceof InvocationTargetException && t.getCause() != null)
                    ? t.getCause() : t;
            String msg = cause.getMessage();
            synchronized (LOCK) {
                started = false;
                subscribed = false;
                statusDetail = "Error: " + cause.getClass().getSimpleName() + (msg != null ? (": " + msg) : "");
                diagDetail = statusDetail;
            }
            Log.w(TAG, "steering-keys subscribe failed: " + statusDetail);
        }
    }

    private static void handleKeyEvent(final Context app, final int keyCode, final int click) {
        lastEvent = (click == KeyBindings.CLICK_WHEEL || keyCode >= KeyBindings.WHEEL_BASE)
                ? ("Wheel " + (keyCode - KeyBindings.WHEEL_BASE))
                : ("Key " + keyCode + " (" + KeyBindings.clickLabel(click) + ")");
        Log.w(TAG, "steering-keys: event " + lastEvent);

        final LearnCallback cb = learnCb;
        if (cb != null) {
            cancelLearn();
            mainH.post(() -> cb.onLearned(keyCode, click));
            return;
        }
        if (!isEnabled(app)) return;

        KeyBindings.Binding b = KeyBindings.match(bindings(app), keyCode, click);
        if (b == null) return;

        long now = SystemClock.elapsedRealtime();
        if (now - lastTriggerMs < DEBOUNCE_MS) return;
        lastTriggerMs = now;
        executeAction(app, b.actionId);
    }

    private static void executeAction(final Context app, final String actionId) {
        String launchPkg = KeyBindings.appPackageOf(actionId);
        if (launchPkg != null) {
            try {
                Intent launch = app.getPackageManager().getLaunchIntentForPackage(launchPkg);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    app.startActivity(launch);
                } else {
                    toast(app, "App not installed: " + launchPkg);
                }
            } catch (Throwable t) {
                toast(app, "Unable to launch " + launchPkg);
            }
            return;
        }
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        switch (actionId) {
            case KeyBindings.ACT_KILL_NAGS:
                NagService.send(app, NagService.ACTION_KILL_ALL);
                toast(app, "Steering Key → Kill All Nags");
                break;
            case KeyBindings.ACT_OPEN_HOME: {
                Intent i = new Intent(app, LauncherActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(i);
                break;
            }
            case KeyBindings.ACT_LIVE_DASH: {
                Intent i = new Intent(app, LiveActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(i);
                break;
            }
            case KeyBindings.ACT_SWITCH_DRIVER: {
                int next = Drivers.current(app) == 1 ? 2 : 1;
                NagService.switchDriver(app, next, "steering key");
                toast(app, "Steering Key → Driver " + next);
                break;
            }
            case KeyBindings.ACT_ADAPTIVE_LIGHTS: {
                boolean next = !(t != null && t.adaptiveLights == 1);
                NagService.pulseSetAdaptiveLights(app, next);
                toast(app, "Adaptive Lights → " + (next ? "ON" : "OFF"));
                break;
            }
            case KeyBindings.ACT_REAR_DEF: {
                boolean next = !(t != null && t.defrostRear == 1);
                NagService.pulseSetDefrostRear(app, next);
                toast(app, "Rear Defrost → " + (next ? "ON" : "OFF"));
                break;
            }
            case KeyBindings.ACT_FRONT_DEF: {
                boolean next = !(t != null && t.defrostFront == 1);
                NagService.pulseSetDefrostFront(app, next);
                toast(app, "Front Defrost → " + (next ? "ON" : "OFF"));
                break;
            }
            case KeyBindings.ACT_RECIRC: {
                boolean next = !(t != null && t.acCycleMode == 1);
                NagService.pulseSetAcCycle(app, next);
                toast(app, next ? "Air: Recirculate" : "Air: Fresh");
                break;
            }
            case KeyBindings.ACT_AC_POWER: {
                boolean next = !(t != null && t.acOn == 1);
                NagService.pulseToggleAc(app, next);
                toast(app, "A/C → " + (next ? "ON" : "OFF"));
                break;
            }
            case KeyBindings.ACT_HILL_CTRL: {
                boolean next = !(t != null && t.hillControl == 1);
                NagService.pulseSetHillControl(app, next);
                toast(app, "Hill Control → " + (next ? "ON" : "OFF"));
                break;
            }
            case KeyBindings.ACT_NIGHT_DIM: {
                int nowPct = NagService.pulseScreenBrightnessPct(app);
                int target = NagService.cabinSmart.toggleManualNightDim(nowPct);
                NagService.pulseSetScreenBrightness(app, target);
                toast(app, NagService.cabinSmart.isManualNightDim() ? "Night Dim → 5%" : ("Brightness → " + target + "%"));
                break;
            }
            case KeyBindings.ACT_WHEEL_HEAT: {
                int cur = NagService.wheelHeat;
                int next = (cur == Seats.WHEEL_LOW) ? Seats.WHEEL_HIGH
                        : (cur == Seats.WHEEL_HIGH || cur == Seats.WHEEL_MED) ? Seats.WHEEL_OFF : Seats.WHEEL_LOW;
                NagService.pulseSetWheel(app, next);
                toast(app, "Wheel Heat → " + Seats.WHEEL_WORDS[next]);
                break;
            }
            case KeyBindings.ACT_DRIVER_SEAT: {
                int cur = NagService.seatDriver;
                int next = (cur == Seats.FAN_LOW) ? Seats.FAN_HIGH
                        : (cur == Seats.FAN_HIGH) ? Seats.OFF : Seats.FAN_LOW;
                NagService.pulseSetSeat(app, true, next);
                toast(app, "Driver Seat → " + Seats.WORDS[next]);
                break;
            }
            case KeyBindings.ACT_SEAT_HEAT_HIGH:
                NagService.pulseSetSeat(app, true, Seats.HEAT_HIGH);
                toast(app, "Driver Seat → Heat High");
                break;
            case KeyBindings.ACT_SEAT_COOL_HIGH:
                NagService.pulseSetSeat(app, true, Seats.FAN_HIGH);
                toast(app, "Driver Seat → Cool High");
                break;
            case KeyBindings.ACT_COMFORT_OFF:
                NagService.pulseScene(app, "comfort_off");
                toast(app, "All Seat & Wheel Comfort Off");
                break;
            case KeyBindings.ACT_CABIN_REFRESH:
                NagService.pulseToggleCabinRefresh(app);
                break;
            case KeyBindings.ACT_SUNSHADE: {
                boolean open = t != null && t.sunshadePct >= 25;
                NagService.pulseShade(app, open ? PulseFeatures.SHADE_CLOSE : PulseFeatures.SHADE_OPEN);
                toast(app, open ? "Closing sunshade" : "Opening sunshade");
                break;
            }
            case KeyBindings.ACT_CYCLE_DRIVE: {
                int next = NagService.pulseCycleDriveMode(app);
                toast(app, "Drive Mode → " + PulseFeatures.driveModeLabel(next));
                break;
            }
            case KeyBindings.ACT_DRIVE_ECO:
                NagService.pulseSetDriveMode(app, 1);
                toast(app, "Drive Mode → Eco");
                break;
            case KeyBindings.ACT_DRIVE_NORMAL:
                NagService.pulseSetDriveMode(app, 0);
                toast(app, "Drive Mode → Normal");
                break;
            case KeyBindings.ACT_DRIVE_SPORT:
                NagService.pulseSetDriveMode(app, 2);
                toast(app, "Drive Mode → Sport");
                break;
            case KeyBindings.ACT_DRIVE_SNOW:
                NagService.pulseSetDriveMode(app, 3);
                toast(app, "Drive Mode → Snow");
                break;
            case KeyBindings.ACT_MIRRORS: {
                boolean next = !(t != null && t.mirrorsFolded == 1);
                NagService.pulseSetMirrorsFolded(app, next);
                toast(app, next ? "Folding mirrors" : "Unfolding mirrors");
                break;
            }
            case KeyBindings.ACT_WINDOWS: {
                boolean open = t != null && t.windowOpenPct > 0;
                NagService.pulseWindows(app, open ? 0 : 10);
                toast(app, open ? "Closing windows" : "Venting windows (10%)");
                break;
            }
            case KeyBindings.ACT_TAILGATE: {
                boolean open = t != null && t.tailgateState == 1;
                NagService.pulseTailgate(app, open ? PulseFeatures.TAILGATE_CLOSE : PulseFeatures.TAILGATE_OPEN);
                toast(app, open ? "Closing tailgate" : "Opening tailgate");
                break;
            }
            default:
                break;
        }
    }

    private static void toast(final Context app, final String msg) {
        mainH.post(() -> Toast.makeText(app, msg, Toast.LENGTH_SHORT).show());
    }
}
