package au.jaso.naglab;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ts.car.dcm.common.data.ConnDevice;

/**
 * Binder client for BYD DiLink 5's Device Connection Manager (com.ts.car.dcm.dccontroller):
 * lists paired Bluetooth phones and sets/connects a driver's preferred Bluetooth phone (Android & iPhone).
 *
 * Adapted from chrisfriday/build-your-profiles (MIT). Dynamically resolves transaction codes from
 * the car's own DCM APK via DexConsts (never hardcodes blindly across firmware versions).
 */
final class DcmClient {
    private static final String TAG = DmsClient.TAG;
    private static final String DESC = "ts.car.dcm.common.aidl.IConnectionManagementService";
    private static final String PKG = "com.ts.car.dcm.dccontroller";
    private static final String CLS = "com.ts.car.dcm.dccontroller.connectionmanagerservice.CmService";
    private static final String STUB = "Lts/car/dcm/common/aidl/IConnectionManagementService$Stub;";
    /** Calls, music, contacts — order BYD's own CarPlay / Connected Devices connects them (build-your-profiles v1.0.5). */
    private static final int[] BT_PROFILES = {1, 4, 2};

    static final class Phone {
        final String devId, name, mac;
        final boolean online, favorite, paired, wirelessCarPlay, wirelessAndroidAuto;

        Phone(String devId, String name, String mac, boolean online, boolean favorite, boolean paired,
              boolean wirelessCarPlay, boolean wirelessAndroidAuto) {
            this.devId = devId;
            this.name = name == null ? "" : name;
            this.mac = mac;
            this.online = online;
            this.favorite = favorite;
            this.paired = paired;
            this.wirelessCarPlay = wirelessCarPlay;
            this.wirelessAndroidAuto = wirelessAndroidAuto;
        }

        String label() {
            return name.isEmpty() ? mac : name;
        }
    }

    static final class Outcome {
        final boolean ok;
        final String text;

        Outcome(boolean ok, String text) {
            this.ok = ok;
            this.text = text;
        }
    }

    private final Context ctx;
    private final Object lock = new Object();
    private IBinder svc;
    private boolean bound;
    private Map<String, Integer> txCodes;

    private final ServiceConnection conn = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            synchronized (lock) {
                svc = b;
                lock.notifyAll();
            }
        }

        @Override public void onServiceDisconnected(ComponentName n) {
            synchronized (lock) {
                svc = null;
            }
        }
    };

    DcmClient(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    private Map<String, Integer> resolveCodes() {
        if (txCodes != null) return txCodes;
        Map<String, Integer> out = new LinkedHashMap<>();
        try {
            ApplicationInfo ai = ctx.getPackageManager().getApplicationInfo(PKG, 0);
            if (ai != null && ai.sourceDir != null) {
                Map<String, Integer> raw = DexConsts.read(new File(ai.sourceDir), STUB);
                for (Map.Entry<String, Integer> e : raw.entrySet()) {
                    String k = e.getKey();
                    if (k.startsWith("TRANSACTION_")) out.put(k.substring("TRANSACTION_".length()), e.getValue());
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "dcm: DexConsts lookup failed: " + t.getMessage());
        }
        txCodes = out;
        return out;
    }

    private int codeOf(String method) {
        Integer v = resolveCodes().get(method);
        return v == null ? -1 : v;
    }

    boolean connect(long timeoutMs) {
        synchronized (lock) {
            if (svc != null) return true;
            if (!bound) {
                Intent i = new Intent();
                i.setClassName(PKG, CLS);
                try {
                    bound = ctx.bindService(i, conn, Context.BIND_AUTO_CREATE);
                } catch (Throwable t) {
                    Log.w(TAG, "dcm: bindService failed: " + t.getMessage());
                    return false;
                }
                if (!bound) return false;
            }
            long end = SystemClock.uptimeMillis() + timeoutMs;
            while (svc == null) {
                long left = end - SystemClock.uptimeMillis();
                if (left <= 0) break;
                try {
                    lock.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return svc != null;
        }
    }

    void disconnect() {
        synchronized (lock) {
            if (bound) {
                try { ctx.unbindService(conn); } catch (Throwable ignored) {}
            }
            bound = false;
            svc = null;
        }
    }

    /** List all paired Bluetooth phones known to the car, with online/favorite status. Null if unavailable. */
    List<Phone> phones() {
        int devCode = codeOf("getDevices");
        int onCode = codeOf("getOnlineDevices");
        if (devCode <= 0) return null;
        Map<String, ConnDevice> all = readDeviceBundle(devCode);
        if (all == null) return null;
        Map<String, ConnDevice> online = onCode > 0 ? readDeviceBundle(onCode) : null;
        List<Phone> out = new ArrayList<>();
        for (Map.Entry<String, ConnDevice> e : all.entrySet()) {
            ConnDevice d = e.getValue();
            if (d == null || d.btAddr == null || d.btAddr.isEmpty()) continue;
            boolean wCp = (d.capability & 512) != 0 || (d.availableCapability & 512) != 0;
            boolean wAa = !wCp || (d.capability & 1024) != 0 || (d.availableCapability & 1024) != 0;
            out.add(new Phone(e.getKey(), d.friendlyName, d.btAddr,
                    online != null && online.containsKey(e.getKey()), d.favorite, d.paired, wCp, wAa));
        }
        return out;
    }

    private Map<String, ConnDevice> readDeviceBundle(int code) {
        IBinder b;
        synchronized (lock) { b = svc; }
        if (b == null || code <= 0) return null;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC);
            if (!b.transact(code, data, reply, 0)) return null;
            reply.readException();
            if (reply.readInt() == 0) return null;
            Bundle bundle = Bundle.CREATOR.createFromParcel(reply);
            bundle.setClassLoader(ConnDevice.class.getClassLoader());
            Map<String, ConnDevice> m = new LinkedHashMap<>();
            for (String k : bundle.keySet()) {
                Object o = bundle.get(k);
                if (o instanceof ConnDevice) m.put(k, (ConnDevice) o);
            }
            return m;
        } catch (Throwable t) {
            Log.w(TAG, "dcm: readDeviceBundle(" + code + ") failed: " + t.getMessage());
            return null;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private boolean callBool(int code, String a, String bArg) {
        IBinder b;
        synchronized (lock) { b = svc; }
        if (b == null || code <= 0) return false;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC);
            data.writeString(a);
            if (bArg != null) data.writeString(bArg);
            if (!b.transact(code, data, reply, 0)) return false;
            reply.readException();
            return reply.readInt() != 0;
        } catch (Throwable t) {
            Log.w(TAG, "dcm: callBool(" + code + ") failed: " + t.getMessage());
            return false;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private boolean callProfileBool(int code, String devId, String mac, int profile) {
        IBinder b;
        synchronized (lock) { b = svc; }
        if (b == null || code <= 0) return false;
        Parcel data = Parcel.obtain(), reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC);
            data.writeString(devId);
            data.writeString(mac);
            data.writeInt(profile);
            if (!b.transact(code, data, reply, 0)) return false;
            reply.readException();
            return reply.readInt() != 0;
        } catch (Throwable t) {
            Log.w(TAG, "dcm: callProfileBool(" + code + "," + profile + ") failed: " + t.getMessage());
            return false;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    /**
     * Ask DiLink 5 to connect a paired phone via {@code connectBtProfile} (profiles 1=calls, 4=music, 2=contacts).
     * Asked twice with a 1.5 s pause if the first attempt takes 0 profiles, because CmService opens its
     * Bluetooth side on the first request (adapted from chrisfriday/build-your-profiles v1.0.5).
     */
    private Outcome connectPhoneProfiles(String devId, String mac) {
        int code = codeOf("connectBtProfile");
        if (code <= 0) return new Outcome(false, "connect not asked (no connectBtProfile)");
        for (int go = 0; go < 2; go++) {
            if (go > 0) SystemClock.sleep(1500);
            int taken = 0;
            for (int profile : BT_PROFILES) {
                if (callProfileBool(code, devId, mac, profile)) taken++;
            }
            if (taken > 0) {
                return new Outcome(true, "connect requested (" + taken + " of " + BT_PROFILES.length + ")");
            }
        }
        return new Outcome(false, "connect refused");
    }

    /**
     * Make the phone matching {@code mac} the car's preferred Bluetooth phone, connect its profiles,
     * and read back its status. Note: {@code disconnectOtherBtDevices} is intentionally never called
     * (DiLink 5 disconnects the wrong phone and prevents auto-reconnect — build-your-profiles v1.0.5).
     */
    Outcome preferPhone(String mac, boolean connectBt, boolean dropOthers) {
        if (mac == null || mac.isEmpty()) return new Outcome(false, "No phone selected");
        if (!connect(4000)) return new Outcome(false, "Car phone service didn't answer");
        int setFavCode = codeOf("setFavoritePhone");
        if (setFavCode <= 0) {
            return new Outcome(false, "Phone commands not found on this firmware");
        }
        List<Phone> all = phones();
        if (all == null) return new Outcome(false, "Car didn't list paired phones");
        Phone target = null;
        for (Phone p : all) {
            if (mac.equalsIgnoreCase(p.mac)) { target = p; break; }
        }
        if (target == null) return new Outcome(false, "Phone not paired with car");

        StringBuilder sb = new StringBuilder();
        boolean ok = true;
        boolean fav = callBool(setFavCode, target.devId, null);
        sb.append("fav=").append(fav);
        ok &= fav;
        if (connectBt && !target.online) {
            Outcome c = connectPhoneProfiles(target.devId, target.mac);
            sb.append(", ").append(c.text);
            ok &= c.ok;
        } else if (connectBt) {
            sb.append(", already connected");
        }
        // Read-back verification
        List<Phone> after = phones();
        if (after != null) {
            for (Phone p : after) {
                if (mac.equalsIgnoreCase(p.mac)) {
                    sb.append(" [read-back fav=").append(p.favorite).append(" online=").append(p.online).append("]");
                    break;
                }
            }
        }
        Log.w(TAG, "dcm preferPhone(" + target.label() + "): " + sb);
        return new Outcome(ok, target.label() + ": " + sb);
    }
}
