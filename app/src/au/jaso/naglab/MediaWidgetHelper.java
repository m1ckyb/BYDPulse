package au.jaso.naglab;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import android.view.KeyEvent;

import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Unified Now Playing & transport controller for the BYD Pulse Launcher.
 *
 * Works across ALL media sources:
 *  - Any standard Android MediaSession (Spotify, YouTube Music, Apple Music, Audible,
 *    Bluetooth Audio / AVRCP, BYD Local Music, Radio apps, etc.) — both playing and paused.
 *  - Media-style notifications via NagListener (EXTRA_MEDIA_SESSION fallback).
 *  - BYD DiLink 5's AndroidAutoService (IAndroidAutoService) for live Android Auto metadata,
 *    album art, and Play/Pause/Prev/Next controls.
 *
 * Supports multi-source cycling (tap the source label when 2+ sources exist) and tap-to-open
 * the active media app.
 */
final class MediaWidgetHelper {
    private static final String AA_PKG = "com.ts.androidauto.projectionservice";
    private static final String AA_ACTION = "com.ts.androidauto.action.AndroidAutoService";
    private static final String AA_DESC = "com.ts.androidauto.sdk.aidl.IAndroidAutoService";
    private static final String AA_STUB = "Lcom/ts/androidauto/sdk/aidl/IAndroidAutoService$Stub;";
    private static final String SOURCE_AA = "__android_auto__";
    private static final String SOURCE_CARPLAY = "__carplay__";
    private static final String CP_APP_PKG = "com.ts.carplay.app";
    private static final String SOURCE_BYD_RADIO = "__byd_radio__";
    private static final long SWITCH_GRACE_MS = 5_000L;
    private static volatile String lastPlayingSourceId = null;
    private static volatile long lastPlayingAtMs = 0L;

    // CarPlay Now Playing bridge (via ts-platform-library ServiceProvider -> ICarPlayAppManager)
    private static final int CP_KEY_PLAY = 1, CP_KEY_PAUSE = 2, CP_KEY_NEXT = 4, CP_KEY_PREV = 8, CP_KEY_PLAY_PAUSE = 64;
    private static final int CP_ACTION_DOWN = 0, CP_ACTION_UP = 1;
    private static final int CP_REBINDS = 5, CP_UP = 2;
    private static volatile Object cpManager;
    private static volatile boolean cpInitAttempted;
    private static volatile boolean cpConnected;
    private static volatile boolean cpPlaying;
    private static volatile String cpTitle = "";
    private static volatile String cpArtist = "";
    private static volatile String cpAlbum = "";
    private static volatile Bitmap cpArt;
    private static volatile long cpDurationMs, cpElapsedMs, cpElapsedAt;
    private static volatile String cpDiag = "not bound yet";
    private static volatile int cpNpCount;
    private static volatile String cpReflectHint = "";
    private static volatile Context cpAppCtx;
    private static volatile Object cpNpProxy;
    private static volatile java.lang.reflect.Method cpRegNpMethod;
    private static volatile java.lang.reflect.Method cpUnregNpMethod;
    private static volatile int cpLastStatus = -1;
    private static volatile int cpRegAttempts;
    private static volatile int cpRebinds;
    private static volatile long cpLastRegMs;
    private static volatile long cpLastRebindMs;
    private static final String BYD_MEDIA_PKG = "com.byd.localmusic";
    private static final String BYD_PROTO_ACTION = "action.com.byd.music.protocol.ProtocolService";
    private static final String BYD_PROTO_DESC = "com.byd.music.protocol.IProtocolAidlInterface";
    private static final String BYD_PROTO_CB_DESC = "com.byd.music.protocol.listener.IProtocolCallback";
    private static final int PROTO_TX_SEND = 1;
    private static final int PROTO_TX_REG_CB = 2;
    private static final int PROTO_CB_JSON = 2;
    private static final int PROTO_CB_OK = 3;
    private static final int PID_START_PLAYER = 10001;
    private static final int PID_INFO = 10002;
    private static final int PID_PLAY = 10003;
    private static final int PID_STOP = 10004;
    private static final int PID_PREV = 10005;
    private static final int PID_NEXT = 10006;
    private static final int PID_NOTIFY = 10007;

    private static volatile IBinder bydProtoBinder;
    private static boolean bydProtoBound;
    private static volatile String bydPkgName = BrandConfig.PACKAGE_ID;
    private static volatile String bydTitle = "";
    private static volatile String bydArtist = "";
    private static volatile String bydSourceLabel = "BYD Radio / Media";
    private static volatile Bitmap bydArt;
    private static volatile boolean bydPlaying;
    private static volatile boolean bydHasInfo;
    private static volatile String lastBydJsonLogged = "";

    private static final Binder bydProtoCb = new Binder() {
        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws android.os.RemoteException {
            if (code == PROTO_CB_JSON || code == PROTO_CB_OK) {
                data.enforceInterface(BYD_PROTO_CB_DESC);
                String s = data.readString();
                if (reply != null) reply.writeNoException();
                onBydProtocolJson(s);
                return true;
            }
            if (code == 1) { // onFail
                data.enforceInterface(BYD_PROTO_CB_DESC);
                if (reply != null) reply.writeNoException();
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    };

    private static final ServiceConnection bydProtoConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            bydProtoBinder = service;
            Log.w(DmsClient.TAG, "media: bound to BYD localmusic ProtocolService");
            registerBydCallback(service);
            sendBydProtocol(PID_NOTIFY);
            sendBydProtocol(PID_INFO);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            bydProtoBinder = null;
        }
    };

    // Dynamically resolved from IAndroidAutoService$Stub via Codes.inPackage (falling back to
    // verified DiLink 5 Sealion 7 defaults when the projection APK isn't readable).
    private static volatile int TX_GET_MUSIC_STATUS = 21;
    private static volatile int TX_PLAY = 22;
    private static volatile int TX_PAUSE = 23;
    private static volatile int TX_NEXT = 24;
    private static volatile int TX_PREVIOUS = 25;
    private static volatile int TX_GET_SESSION_STATUS = 26;
    private static volatile int TX_GET_MEDIA_METADATA = 35;
    private static volatile int TX_GET_MEDIA_PROGRESS = -1;
    private static volatile boolean aaCodesLoaded;
    private static volatile int aaDurationSec, aaProgressSec;

    private static volatile IBinder aaBinder;
    private static boolean aaBound;
    private static String lastArtKey;
    private static Bitmap lastArtBmp;
    private static int lastAaStatusLogged = -999;

    /** Currently displayed source ID (package name or SOURCE_AA), used to route Play/Next/Prev. */
    private static volatile String activeSourceId;
    /** Optional user-pinned source ID when cycling between multiple media sources. */
    private static volatile String pinnedSourceId;
    private static volatile long pinnedUntilMs;
    /** Exact source ID that was actively playing when Away Mode paused audio. */
    private static volatile String awayPausedSourceId;

    private static final ServiceConnection aaConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            aaBinder = service;
            Log.w(DmsClient.TAG, "media: bound to BYD AndroidAutoService");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            aaBinder = null;
        }
    };

    static void bind(Context ctx) {
        bydPkgName = ctx.getPackageName();
        if (!aaCodesLoaded) {
            aaCodesLoaded = true;
            final Context app = ctx.getApplicationContext();
            new Thread(() -> {
                try {
                    java.util.Map<String, Integer> m = Codes.inPackage(app, AA_PKG, AA_STUB);
                    if (m.containsKey("getMusicStatus")) TX_GET_MUSIC_STATUS = m.get("getMusicStatus");
                    if (m.containsKey("play")) TX_PLAY = m.get("play");
                    if (m.containsKey("pause")) TX_PAUSE = m.get("pause");
                    if (m.containsKey("next")) TX_NEXT = m.get("next");
                    if (m.containsKey("previous")) TX_PREVIOUS = m.get("previous");
                    if (m.containsKey("getAndroidAutoSessionStatus")) TX_GET_SESSION_STATUS = m.get("getAndroidAutoSessionStatus");
                    if (m.containsKey("getMediaMetadata")) TX_GET_MEDIA_METADATA = m.get("getMediaMetadata");
                    if (m.containsKey("getMediaProgress")) TX_GET_MEDIA_PROGRESS = m.get("getMediaProgress");
                    if (!m.isEmpty()) Log.w(DmsClient.TAG, "media: resolved " + m.size() + " dynamic AA Binder codes");
                } catch (Throwable t) {
                    Log.w(DmsClient.TAG, "media: dynamic AA code lookup skipped: " + t.getClass().getSimpleName());
                }
            }, "bydpulse-aa-codes").start();
        }
        if (!aaBound) {
            try {
                Intent i = new Intent(AA_ACTION);
                i.setPackage(AA_PKG);
                aaBound = ctx.getApplicationContext().bindService(i, aaConn, Context.BIND_AUTO_CREATE);
                Log.w(DmsClient.TAG, "media: bindService AndroidAutoService -> " + aaBound);
            } catch (Throwable t) {
                Log.w(DmsClient.TAG, "media: bindService AndroidAutoService failed: " + t.getMessage());
            }
        }
        if (!bydProtoBound) {
            try {
                Intent pi = new Intent(BYD_PROTO_ACTION);
                pi.setPackage(BYD_MEDIA_PKG);
                bydProtoBound = ctx.getApplicationContext().bindService(pi, bydProtoConn, Context.BIND_AUTO_CREATE);
                Log.w(DmsClient.TAG, "media: bindService BydLocalMedia ProtocolService -> " + bydProtoBound);
            } catch (Throwable t) {
                Log.w(DmsClient.TAG, "media: bindService BydLocalMedia ProtocolService failed: " + t.getMessage());
            }
        }
        bindCarPlay(ctx.getApplicationContext());
    }

    /** Privacy-safe one-line CarPlay Now Playing bridge diagnostic for Car Report. */
    static String carPlayDiag() {
        int st = -1;
        Object mgr = cpManager;
        if (mgr != null) {
            try {
                Object r = mgr.getClass().getMethod("getCarPlaySessionStatus").invoke(mgr);
                if (r instanceof Integer) st = (Integer) r;
            } catch (Throwable ignored) {
            }
        }
        return cpDiag + ", status=" + st + ", conn=" + cpConnected + ", play=" + cpPlaying
                + ", np=" + cpNpCount + ", reg=" + cpRegAttempts
                + ", art=" + (cpArt != null ? "yes" : "no")
                + (cpReflectHint.isEmpty() ? "" : (", " + cpReflectHint));
    }

    /** Bind to DiLink 5's ICarPlayAppManager via ts-platform-library ServiceProvider (reflection,
     *  loads /system/framework/ts-platform-library.jar + ts-carplay-adapter.jar via PathClassLoader
     *  when not already on the app classloader; safe no-op on emulators / non-CarPlay firmware). */
    private static void bindCarPlay(final Context app) {
        if (cpInitAttempted) return;
        cpInitAttempted = true;
        cpAppCtx = app;
        try {
            ClassLoader cl = app.getClassLoader();
            String loaderTag = "default";
            Class<?> spCls = null;
            try {
                spCls = cl.loadClass("com.ts.car.core.ServiceProvider");
            } catch (ClassNotFoundException ignored) {
                java.io.File f1 = new java.io.File("/system/framework/ts-platform-library.jar");
                java.io.File f2 = new java.io.File("/system/framework/ts-carplay-adapter.jar");
                if (f1.exists() && f2.exists()) {
                    cl = new dalvik.system.PathClassLoader(
                            f1.getAbsolutePath() + ":" + f2.getAbsolutePath(), app.getClassLoader());
                    spCls = cl.loadClass("com.ts.car.core.ServiceProvider");
                    loaderTag = "PathClassLoader";
                }
            }
            if (spCls == null) {
                cpDiag = "no ts-platform-library.jar";
                Log.w(DmsClient.TAG, "media: CarPlay bind skipped (" + cpDiag + ")");
                return;
            }
            Class<?> mgrCls = cl.loadClass("ts.car.service.carplay.ICarPlayAppManager");
            final Object mgr = spCls.getMethod("get", Class.class, Context.class).invoke(null, mgrCls, app);
            if (mgr == null) {
                cpDiag = "ServiceProvider.get=null (" + loaderTag + ")";
                Log.w(DmsClient.TAG, "media: CarPlay " + cpDiag);
                return;
            }
            cpManager = mgr;
            final Class<?> npCls = cl.loadClass("ts.car.service.carplay.INowPlayingListener");
            // Record INowPlayingListener method names + artwork/nowplaying methods on manager for Car Report
            StringBuilder hint = new StringBuilder("npM=[");
            boolean first = true;
            for (java.lang.reflect.Method m : npCls.getDeclaredMethods()) {
                if (!first) hint.append(',');
                hint.append(m.getName());
                first = false;
            }
            hint.append("] mgrArt=[");
            first = true;
            for (java.lang.reflect.Method m : mgrCls.getMethods()) {
                String mn = m.getName().toLowerCase(Locale.ROOT);
                if (mn.contains("nowplaying") || mn.contains("art") || mn.contains("cover") || mn.contains("media")) {
                    if (!first) hint.append(',');
                    hint.append(m.getName()).append('(').append(m.getParameterCount()).append(')');
                    first = false;
                }
            }
            hint.append(']');
            cpReflectHint = hint.toString();

            final Object npProxy = java.lang.reflect.Proxy.newProxyInstance(
                    cl, new Class<?>[]{npCls}, (proxy, method, args) -> {
                        String mn = method.getName();
                        String ml = mn.toLowerCase(Locale.ROOT);
                        if ((ml.contains("nowplaying") || ml.contains("art") || ml.contains("cover")
                                || ml.contains("image") || ml.contains("media"))
                                && args != null && args.length > 0) {
                            for (Object arg : args) {
                                if (arg != null) onCarPlayNowPlaying(arg);
                            }
                        }
                        return ownProxy(proxy, mn, args);
                    });
            final java.lang.reflect.Method regNp = mgrCls.getMethod("registerNowPlayingListener", npCls);
            java.lang.reflect.Method unregNp = null;
            try {
                unregNp = mgrCls.getMethod("unregisterNowPlayingListener", npCls);
            } catch (Throwable ignored) {
            }
            cpNpProxy = npProxy;
            cpRegNpMethod = regNp;
            cpUnregNpMethod = unregNp;
            Class<?> connCls = cl.loadClass("ts.car.service.IServiceConnectionListener");
            Object connProxy = java.lang.reflect.Proxy.newProxyInstance(
                    cl, new Class<?>[]{connCls}, (proxy, method, args) -> {
                        String mn = method.getName();
                        if ("onServiceConnected".equals(mn)) {
                            reregisterCarPlayNowPlaying("onServiceConnected");
                        } else if ("onServiceDisconnected".equals(mn)) {
                            cpConnected = false;
                            cpPlaying = false;
                            cpLastStatus = 0;
                            cpTitle = "";
                            cpArtist = "";
                            cpAlbum = "";
                            cpArt = null;
                            cpNpCount = 0;
                            cpDurationMs = 0;
                            cpElapsedMs = 0;
                        }
                        return ownProxy(proxy, mn, args);
                    });
            mgrCls.getMethod("registerConnectionListener", connCls).invoke(mgr, connProxy);
            reregisterCarPlayNowPlaying("bind");
            cpDiag = "bound (" + loaderTag + ")";
            Log.w(DmsClient.TAG, "media: bound to CarPlay ICarPlayAppManager via " + loaderTag);
        } catch (Throwable t) {
            cpDiag = "err: " + t.getClass().getSimpleName() + ": " + t.getMessage();
            Log.w(DmsClient.TAG, "media: CarPlay bind unavailable: " + cpDiag);
        }
    }

    /** Query any zero-arg NowPlaying / Artwork getter on ICarPlayAppManager so already-playing
     *  CarPlay sessions populate immediately without waiting for the next track change. */
    private static void queryCarPlayInitialNowPlaying(Object mgr) {
        if (mgr == null) return;
        for (java.lang.reflect.Method m : mgr.getClass().getMethods()) {
            if (m.getParameterCount() != 0) continue;
            String ml = m.getName().toLowerCase(Locale.ROOT);
            if (ml.startsWith("get") && (ml.contains("nowplaying") || ml.contains("artwork") || ml.contains("coverart"))) {
                try {
                    Object res = m.invoke(mgr);
                    if (res != null) onCarPlayNowPlaying(res);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void onCarPlayNowPlaying(Object info) {
        try {
            cpNpCount++;
            if (tryDecodeCarPlayArt(info)) {
                cpConnected = true;
                return;
            }
            String title = reflectStrField(info, "mMediaItemTitle");
            String artist = reflectStrField(info, "mMediaItemArtist");
            String album = reflectStrField(info, "mAlbumTitle");
            int status = reflectIntField(info, "mPlaybackStatus", -1);
            long dur = reflectLongField(info, "mMediaItemPlaybackDurationMs", 0L);
            long el = reflectLongField(info, "mPlaybackElapsedTimeMs", 0L);
            if (!title.isEmpty() && !title.equals(cpTitle)) cpDurationMs = 0;
            if (!title.isEmpty()) cpTitle = title;
            if (!artist.isEmpty() || !title.isEmpty()) cpArtist = artist;
            if (!album.isEmpty() || !title.isEmpty()) cpAlbum = album;
            if (status >= 0) cpPlaying = (status == 1);
            if (dur > 0) cpDurationMs = dur;
            if (el >= 0) {
                cpElapsedMs = el;
                cpElapsedAt = SystemClock.elapsedRealtime();
            }
            cpConnected = true;

            // Scan all artwork/image/bitmap/byte[] fields & getters on NowPlayingInfo
            boolean gotArt = false;
            StringBuilder fSummary = new StringBuilder();
            for (java.lang.reflect.Field f : info.getClass().getDeclaredFields()) {
                String fn = f.getName();
                String fl = fn.toLowerCase(Locale.ROOT);
                Class<?> ft = f.getType();
                boolean looksArt = fl.contains("art") || fl.contains("cover") || fl.contains("img")
                        || fl.contains("pic") || fl.contains("icon") || ft == Bitmap.class
                        || ft == byte[].class || ft == android.net.Uri.class;
                if (!looksArt) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(info);
                    if (fSummary.length() > 0) fSummary.append(',');
                    fSummary.append(fn).append(':').append(ft.getSimpleName());
                    if (v instanceof byte[]) fSummary.append('(').append(((byte[]) v).length).append(')');
                    else if (v == null) fSummary.append("(null)");
                    else if (v instanceof String) fSummary.append("(len=").append(((String) v).length()).append(')');
                    else fSummary.append("(ok)");
                    if (!gotArt && v != null && tryDecodeCarPlayArt(v)) gotArt = true;
                } catch (Throwable ignored) {
                }
            }
            if (fSummary.length() > 0 && !cpReflectHint.contains("artF=[")) {
                cpReflectHint = cpReflectHint + " artF=[" + fSummary + "]";
            }
            if (!gotArt && cpManager != null) {
                // Also try any zero-arg getArtwork* method on ICarPlayAppManager
                for (java.lang.reflect.Method m : cpManager.getClass().getMethods()) {
                    if (m.getParameterCount() != 0) continue;
                    String ml = m.getName().toLowerCase(Locale.ROOT);
                    if (ml.startsWith("get") && (ml.contains("art") || ml.contains("cover"))) {
                        try {
                            Object v = m.invoke(cpManager);
                            if (v != null && tryDecodeCarPlayArt(v)) break;
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "media: CarPlay NowPlaying parse error: " + t.getMessage());
        }
    }

    private static boolean tryDecodeCarPlayArt(Object v) {
        if (v == null) return false;
        if (v instanceof Bitmap) {
            cpArt = (Bitmap) v;
            return true;
        }
        if (v instanceof byte[]) {
            byte[] b = (byte[]) v;
            if (b.length > 0) {
                Bitmap bmp = BitmapFactory.decodeByteArray(b, 0, b.length);
                if (bmp != null) {
                    cpArt = bmp;
                    return true;
                }
            }
            return false;
        }
        if (v instanceof android.net.Uri) {
            Context c = cpAppCtx;
            if (c != null) {
                try (java.io.InputStream is = c.getContentResolver().openInputStream((android.net.Uri) v)) {
                    if (is != null) {
                        Bitmap bmp = BitmapFactory.decodeStream(is);
                        if (bmp != null) {
                            cpArt = bmp;
                            return true;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            return false;
        }
        if (v instanceof String) {
            String path = ((String) v).trim();
            if (path.isEmpty()) return false;
            if (path.startsWith("content://") || path.startsWith("file://")) {
                return tryDecodeCarPlayArt(android.net.Uri.parse(path));
            }
            if (path.startsWith("/")) {
                Bitmap bmp = BitmapFactory.decodeFile(path);
                if (bmp != null) {
                    cpArt = bmp;
                    return true;
                }
            }
        }
        return false;
    }

    private static String reflectStrField(Object o, String name) {
        try {
            java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            Object v = f.get(o);
            return v instanceof String ? ((String) v).trim() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static int reflectIntField(Object o, String name, int def) {
        try {
            java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.getInt(o);
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static long reflectLongField(Object o, String name, long def) {
        try {
            java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.getLong(o);
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static byte[] reflectByteArrayField(Object o, String name) {
        try {
            java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            Object v = f.get(o);
            return v instanceof byte[] ? (byte[]) v : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void reregisterCarPlayNowPlaying(String why) {
        Object mgr = cpManager;
        Object proxy = cpNpProxy;
        java.lang.reflect.Method reg = cpRegNpMethod;
        if (mgr == null || proxy == null || reg == null) return;
        cpLastRegMs = SystemClock.elapsedRealtime();
        cpRegAttempts++;
        try {
            java.lang.reflect.Method unreg = cpUnregNpMethod;
            if (unreg != null) {
                try { unreg.invoke(mgr, proxy); } catch (Throwable ignored) {}
            }
            reg.invoke(mgr, proxy);
            queryCarPlayInitialNowPlaying(mgr);
            Log.w(DmsClient.TAG, "media: CarPlay NowPlayingListener registered (" + why + ", #" + cpRegAttempts + ")");
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "media: CarPlay registerNowPlaying failed (" + why + "): " + t.getMessage());
        }
    }

    /** Standard Object methods for dynamic listener proxies (prevents NPE inside BYD's List.remove). */
    private static Object ownProxy(Object proxy, String method, Object[] args) {
        switch (method) {
            case "equals": return args != null && args.length == 1 && proxy == args[0];
            case "hashCode": return System.identityHashCode(proxy);
            case "toString": return "bydpulse listener";
            default: return null;
        }
    }

    private static boolean isCarPlaySessionActive() {
        Object mgr = cpManager;
        if (mgr == null) return cpConnected;
        try {
            Object r = mgr.getClass().getMethod("getCarPlaySessionStatus").invoke(mgr);
            if (r instanceof Integer) {
                int st = (Integer) r;
                if (st > 0) {
                    long now = SystemClock.elapsedRealtime();
                    if (cpLastStatus == 0 || (st == CP_UP && cpLastStatus != CP_UP)) {
                        // Session just came back after car sleep/wake or CarPlay reconnect:
                        // re-register INowPlayingListener so the new session pushes callbacks.
                        cpRebinds = 0;
                        cpRegAttempts = 0;
                        reregisterCarPlayNowPlaying("session-up");
                    } else if (cpNpCount == 0 && (now - cpLastRegMs) >= 10_000L) {
                        if (cpRegAttempts < 2) {
                            reregisterCarPlayNowPlaying("np0-retry");
                        } else if (cpAppCtx != null && cpRebinds < CP_REBINDS && (now - cpLastRebindMs) >= 30_000L) {
                            cpLastRebindMs = now;
                            cpRebinds++;
                            cpRegAttempts = 0;
                            cpInitAttempted = false;
                            bindCarPlay(cpAppCtx);
                        }
                    }
                    cpLastStatus = st;
                    cpConnected = true;
                    return true;
                }
                if (st == 0) {
                    if (cpLastStatus > 0) {
                        cpTitle = "";
                        cpArtist = "";
                        cpAlbum = "";
                        cpArt = null;
                        cpNpCount = 0;
                        cpRegAttempts = 0;
                        cpRebinds = 0;
                        cpDurationMs = 0;
                        cpElapsedMs = 0;
                    }
                    cpLastStatus = 0;
                    cpConnected = false;
                    cpPlaying = false;
                    return false;
                }
            }
        } catch (Throwable ignored) {
        }
        return cpConnected;
    }

    private static boolean carPlaySendKey(int keyCode) {
        Object mgr = cpManager;
        if (mgr == null) return false;
        try {
            java.lang.reflect.Method m = mgr.getClass().getMethod("sendRemoteMediaPlayback", int.class, int.class);
            m.invoke(mgr, keyCode, CP_ACTION_DOWN);
            m.invoke(mgr, keyCode, CP_ACTION_UP);
            return true;
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "media: CarPlay sendRemoteMediaPlayback failed: " + t.getMessage());
            return false;
        }
    }

    private static TrackInfo readCarPlay(int sourceCount) {
        boolean active = isCarPlaySessionActive();
        if (!active && cpTitle.isEmpty()) return null;
        String title = !cpTitle.isEmpty() ? cpTitle : (cpPlaying ? "Playing on CarPlay" : "CarPlay connected");
        String artist = !cpArtist.isEmpty() ? cpArtist : (!cpAlbum.isEmpty() ? cpAlbum : "Apple CarPlay");
        return new TrackInfo(true, true, cpPlaying, title, artist, "Apple CarPlay", CP_APP_PKG, sourceCount, cpArt);
    }

    /** Normalized 0..1 playback progress for the active track (or -1 when unknown). */
    static float progressFraction() {
        if (SOURCE_CARPLAY.equals(activeSourceId) && cpDurationMs > 0 && cpElapsedMs >= 0) {
            long at = cpElapsedMs + (cpPlaying && cpElapsedAt > 0 ? (SystemClock.elapsedRealtime() - cpElapsedAt) : 0L);
            return Math.max(0f, Math.min(1f, (float) at / (float) cpDurationMs));
        }
        if (SOURCE_AA.equals(activeSourceId) && aaDurationSec > 0 && aaProgressSec >= 0) {
            return Math.max(0f, Math.min(1f, (float) aaProgressSec / (float) aaDurationSec));
        }
        return -1f;
    }

    /** Total length in milliseconds of the active track (or -1 when unknown), for dash running time. */
    static long durationMs() {
        if (SOURCE_CARPLAY.equals(activeSourceId) && cpDurationMs > 0) return cpDurationMs;
        if (SOURCE_AA.equals(activeSourceId) && aaDurationSec > 0) return aaDurationSec * 1000L;
        return -1L;
    }

    static void unbind(Context ctx) {
        if (aaBound) {
            try {
                ctx.getApplicationContext().unbindService(aaConn);
            } catch (Throwable ignored) {
            }
            aaBound = false;
            aaBinder = null;
        }
        if (bydProtoBound) {
            try {
                ctx.getApplicationContext().unbindService(bydProtoConn);
            } catch (Throwable ignored) {
            }
            bydProtoBound = false;
            bydProtoBinder = null;
        }
    }

    static final class TrackInfo {
        final boolean permissionOk;
        final boolean hasSession;
        final boolean playing;
        final String title;
        final String artist;
        final String appName;
        final String packageName;
        final int sourceCount;
        final Bitmap art;

        TrackInfo(boolean permissionOk, boolean hasSession, boolean playing,
                  String title, String artist, String appName,
                  String packageName, int sourceCount, Bitmap art) {
            this.permissionOk = permissionOk;
            this.hasSession = hasSession;
            this.playing = playing;
            this.title = title;
            this.artist = artist;
            this.appName = appName;
            this.packageName = packageName;
            this.sourceCount = sourceCount;
            this.art = art;
        }
    }

    private static final class Source {
        final String id;
        final MediaController controller; // null for AndroidAutoService / CarPlay / BYD Radio
        final TrackInfo info;
        final boolean isAa;
        final boolean isCarPlay;
        final boolean isRadio;

        Source(String id, MediaController controller, TrackInfo info, boolean isAa, boolean isCarPlay, boolean isRadio) {
            this.id = id;
            this.controller = controller;
            this.info = info;
            this.isAa = isAa;
            this.isCarPlay = isCarPlay;
            this.isRadio = isRadio;
        }
    }

    private MediaWidgetHelper() {
    }

    private static int aaCallInt(int code) {
        IBinder b = aaBinder;
        if (b == null) return -1;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(AA_DESC);
            if (!b.transact(code, d, r, 0)) return -1;
            r.readException();
            return r.readInt();
        } catch (Throwable t) {
            return -1;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private static boolean aaCallVoid(int code) {
        IBinder b = aaBinder;
        if (b == null) return false;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(AA_DESC);
            if (!b.transact(code, d, r, 0)) return false;
            r.readException();
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private static TrackInfo aaNotConnected(int sourceCount) {
        return new TrackInfo(true, false, false, "Android Auto not connected",
                "Connect your phone to play", "Android Auto", AA_PKG, sourceCount, null);
    }

    private static TrackInfo readAndroidAuto(int sourceCount) {
        IBinder b = aaBinder;
        if (b == null) return null;
        int session = aaCallInt(TX_GET_SESSION_STATUS);
        int musicStatus = aaCallInt(TX_GET_MUSIC_STATUS);
        if (musicStatus != lastAaStatusLogged) {
            lastAaStatusLogged = musicStatus;
            Log.w(DmsClient.TAG, "media: AA session=" + session + " musicStatus=" + musicStatus);
        }
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(AA_DESC);
            if (!b.transact(TX_GET_MEDIA_METADATA, d, r, 0)) return null;
            r.readException();
            if (r.readInt() == 0) {
                boolean playingNoMeta = musicStatus == 1 || musicStatus == 3;
                if (session <= 0) return null;
                return playingNoMeta
                        ? new TrackInfo(true, true, true, "Android Auto", "Playing", "Android Auto", AA_PKG, sourceCount, null)
                        : aaNotConnected(sourceCount);
            }
            String song = str(r.readString());
            String album = str(r.readString());
            String artist = str(r.readString());
            String artPath = str(r.readString());
            int durSec = r.readInt(); // durationSeconds
            aaDurationSec = durSec;
            aaProgressSec = (durSec > 0 && TX_GET_MEDIA_PROGRESS > 0) ? aaCallInt(TX_GET_MEDIA_PROGRESS) : -1;
            int artLen = r.readInt();
            Bitmap art = null;
            String key = "aa|" + song + "|" + artist + "|" + artLen + "|" + artPath;
            if (artLen > 0 && artLen < 4 * 1024 * 1024) {
                byte[] bytes = new byte[artLen];
                r.readByteArray(bytes);
                if (key.equals(lastArtKey) && lastArtBmp != null) {
                    art = lastArtBmp;
                } else {
                    art = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    lastArtKey = key;
                    lastArtBmp = art;
                }
            } else if (!artPath.isEmpty()) {
                if (key.equals(lastArtKey) && lastArtBmp != null) {
                    art = lastArtBmp;
                } else {
                    art = BitmapFactory.decodeFile(artPath);
                    lastArtKey = key;
                    lastArtBmp = art;
                }
            }
            if (song.isEmpty() && artist.isEmpty() && session <= 0) return null;
            boolean playing = (musicStatus == 1 || musicStatus == 3);
            // No track and nothing playing: BYD keeps the service up after the phone leaves,
            // so say so instead of showing "Android Auto / Android Auto".
            if (song.isEmpty() && artist.isEmpty() && !playing) return aaNotConnected(sourceCount);
            if (song.isEmpty()) song = "Android Auto";
            if (artist.isEmpty()) artist = !album.isEmpty() ? album : "Android Auto";
            return new TrackInfo(true, true, playing, song, artist, "Android Auto", AA_PKG, sourceCount, art);
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "media: AA getMediaMetadata error: " + t.getMessage());
            return null;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private static boolean isPlayingState(PlaybackState st) {
        if (st == null) return false;
        int s = st.getState();
        return s == PlaybackState.STATE_PLAYING
                || s == PlaybackState.STATE_BUFFERING
                || s == PlaybackState.STATE_CONNECTING;
    }

    private static boolean hasMetadata(MediaController mc) {
        MediaMetadata md = mc.getMetadata();
        if (md == null) return false;
        return !str(md.getString(MediaMetadata.METADATA_KEY_TITLE)).isEmpty()
                || !str(md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)).isEmpty();
    }

    /** Collects all active MediaControllers from MediaSessionManager + NagListener media notifications. */
    private static List<MediaController> allControllers(Context ctx, boolean[] permDenied) {
        List<MediaController> out = new ArrayList<>();
        Set<MediaSession.Token> seenTokens = new LinkedHashSet<>();
        try {
            MediaSessionManager msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (msm != null) {
                List<MediaController> list = msm.getActiveSessions(new ComponentName(ctx, NagListener.class));
                if (list != null) {
                    for (MediaController mc : list) {
                        if (mc == null) continue;
                        if (seenTokens.add(mc.getSessionToken())) out.add(mc);
                    }
                }
            }
        } catch (SecurityException se) {
            permDenied[0] = true;
        } catch (Throwable ignored) {
        }

        // Fallback: inspect active notifications for EXTRA_MEDIA_SESSION tokens
        // (some BYD/DiLink & 3rd-party players expose media controls via notifications)
        try {
            NagListener nl = NagListener.current();
            if (nl != null) {
                StatusBarNotification[] sbns = nl.getActiveNotifications();
                if (sbns != null) {
                    for (StatusBarNotification sbn : sbns) {
                        Notification n = sbn.getNotification();
                        if (n == null || n.extras == null) continue;
                        MediaSession.Token tok = n.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION);
                        if (tok != null && seenTokens.add(tok)) {
                            try {
                                out.add(new MediaController(ctx.getApplicationContext(), tok));
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** Collects all available sources (native MediaControllers + Android Auto) in priority order. */
    private static List<Source> collectSources(Context ctx, boolean[] permDenied) {
        List<MediaController> controllers = allControllers(ctx, permDenied);
        List<Source> playingNative = new ArrayList<>();
        List<Source> pausedWithMeta = new ArrayList<>();
        List<Source> pausedOther = new ArrayList<>();
        Set<String> seenIds = new LinkedHashSet<>();

        for (MediaController mc : controllers) {
            String pkg = str(mc.getPackageName());
            if (pkg.isEmpty() || pkg.equals(ctx.getPackageName())) continue;
            if (BYD_MEDIA_PKG.equals(pkg) && bydProtoBinder != null && !hasMetadata(mc)) continue;
            if (!seenIds.add(pkg)) continue;
            boolean playing = isPlayingState(mc.getPlaybackState());
            TrackInfo ti = fromController(ctx, mc, playing, 1);
            Source s = new Source(pkg, mc, ti, false, false, false);
            if (playing) playingNative.add(s);
            else if (hasMetadata(mc)) pausedWithMeta.add(s);
            else pausedOther.add(s);
        }

        TrackInfo cpInfo = readCarPlay(1);
        Source cpSrc = cpInfo != null ? new Source(SOURCE_CARPLAY, null, cpInfo, false, true, false) : null;
        TrackInfo aaInfo = readAndroidAuto(1);
        Source aaSrc = aaInfo != null ? new Source(SOURCE_AA, null, aaInfo, true, false, false) : null;
        TrackInfo radioInfo = readBydRadio(ctx, 1, aaInfo);
        Source radioSrc = radioInfo != null ? new Source(SOURCE_BYD_RADIO, null, radioInfo, false, false, true) : null;

        List<Source> ordered = new ArrayList<>();
        // 1. Actively playing native apps (Spotify, YouTube Music, BT Audio, Radio, etc.)
        ordered.addAll(playingNative);
        // 2. Actively playing BYD Radio (if not already represented by a MediaSession)
        if (radioSrc != null && radioSrc.info.playing) ordered.add(radioSrc);
        // 3. Actively playing CarPlay or Android Auto
        if (cpSrc != null && cpSrc.info.playing) ordered.add(cpSrc);
        if (aaSrc != null && aaSrc.info.playing) ordered.add(aaSrc);
        // 4. Paused native apps that have real track metadata
        ordered.addAll(pausedWithMeta);
        // 5. Connected/paused BYD Radio (with a real station/title) ranks above idle Android Auto
        if (radioSrc != null && !radioSrc.info.playing && radioSrc.info.title != null && !radioSrc.info.title.isEmpty()) {
            ordered.add(radioSrc);
        }
        // 6. Connected/paused CarPlay or connected/paused Android Auto
        if (cpSrc != null && !cpSrc.info.playing) ordered.add(cpSrc);
        if (aaSrc != null && !aaSrc.info.playing && aaSrc.info.hasSession) ordered.add(aaSrc);
        // 7. Any remaining idle BYD Radio / BYD Media (no title yet)
        if (radioSrc != null && !radioSrc.info.playing && (radioSrc.info.title == null || radioSrc.info.title.isEmpty())) {
            ordered.add(radioSrc);
        }
        // 8. Any remaining idle native sessions
        ordered.addAll(pausedOther);
        // 9. Disconnected Android Auto placeholder last so it never overrides active/paused media
        if (aaSrc != null && !aaSrc.info.playing && !aaSrc.info.hasSession) ordered.add(aaSrc);
        return ordered;
    }

    static boolean isActiveSourceRadio() {
        String id = activeSourceId;
        if (id == null) return false;
        if (SOURCE_BYD_RADIO.equals(id) || BYD_MEDIA_PKG.equals(id)) return true;
        String low = id.toLowerCase(java.util.Locale.ROOT);
        return low.contains("radio") || low.contains("tuner");
    }

    static boolean isRadioTrack(TrackInfo t) {
        if (isActiveSourceRadio()) return true;
        if (t == null) return false;
        String pkg = t.packageName == null ? "" : t.packageName.toLowerCase(java.util.Locale.ROOT);
        String app = t.appName == null ? "" : t.appName.toLowerCase(java.util.Locale.ROOT);
        return pkg.equals(BYD_MEDIA_PKG) || pkg.contains("radio") || pkg.contains("tuner")
                || app.contains("radio") || app.contains("dab") || app.contains("byd media");
    }

    private static Source pickSource(List<Source> sources) {
        if (sources.isEmpty()) return null;
        long now = android.os.SystemClock.elapsedRealtime();
        // Honour the user's selected source while it still exists, unless a DIFFERENT source is actively playing
        String pin = pinnedSourceId;
        if (pin != null) {
            Source pinned = null;
            for (Source s : sources) {
                if (pin.equals(s.id)) {
                    pinned = s;
                    break;
                }
            }
            if (pinned != null) {
                // Only unpin if another source actually started playing
                if (!pinned.info.playing && sources.get(0).info.playing && !pin.equals(sources.get(0).id)) {
                    pinnedSourceId = null;
                    return rememberPlaying(sources.get(0), now);
                }
                return rememberPlaying(pinned, now);
            }
            pinnedSourceId = null;
        }
        Source top = sources.get(0);
        // Prevent brief track-change pauses (e.g. AA/CarPlay switching songs) from slipping back to paused BYD Radio
        if (!top.info.playing && lastPlayingSourceId != null && (now - lastPlayingAtMs) < SWITCH_GRACE_MS) {
            for (Source s : sources) {
                if (lastPlayingSourceId.equals(s.id)) {
                    return s;
                }
            }
        }
        return rememberPlaying(top, now);
    }

    private static Source rememberPlaying(Source s, long now) {
        if (s != null && s.info != null && s.info.playing) {
            lastPlayingSourceId = s.id;
            lastPlayingAtMs = now;
        }
        return s;
    }

    static TrackInfo read(Context ctx) {
        boolean[] permDenied = {false};
        List<Source> sources = collectSources(ctx, permDenied);
        Source chosen = pickSource(sources);
        if (chosen != null) {
            activeSourceId = chosen.id;
            TrackInfo t = chosen.info;
            return new TrackInfo(true, t.hasSession, t.playing, t.title, t.artist,
                    t.appName, t.packageName, sources.size(), t.art);
        }
        activeSourceId = null;
        if (permDenied[0]) {
            return new TrackInfo(false, false, false, "Media access needed",
                    "Grant Notification Access for Now Playing", "", "", 0, null);
        }
        return new TrackInfo(true, false, false, "Nothing playing",
                "Start Spotify, YouTube Music, BT Audio or Radio", "", "", 0, null);
    }

    static final class SourceOption {
        final String id, appName, title;
        final boolean playing, active;

        SourceOption(String id, String appName, String title, boolean playing, boolean active) {
            this.id = id;
            this.appName = appName;
            this.title = title;
            this.playing = playing;
            this.active = active;
        }
    }

    /** Returns all detected audio sources for the Launcher Audio Source Picker sheet. */
    static List<SourceOption> listSources(Context ctx) {
        boolean[] permDenied = {false};
        List<Source> sources = collectSources(ctx, permDenied);
        List<SourceOption> out = new ArrayList<>();
        for (Source s : sources) {
            String app = s.info.appName.isEmpty() ? s.id : s.info.appName;
            out.add(new SourceOption(s.id, app, s.info.title, s.info.playing,
                    s.id.equals(activeSourceId)));
        }
        return out;
    }

    /** Pins and selects a specific source from the Audio Source Picker, pausing other active
     *  sources and immediately starting playback of the chosen source (last track / last station). */
    static void selectSource(Context ctx, String sourceId) {
        if (sourceId == null || sourceId.isEmpty()) return;
        String prev = activeSourceId;
        pinnedSourceId = sourceId;
        pinnedUntilMs = SystemClock.elapsedRealtime() + 60_000L;
        activeSourceId = sourceId;

        try {
            boolean[] permDenied = {false};
            List<Source> sources = collectSources(ctx, permDenied);
            // Pause any other currently playing source first so audio switches cleanly
            if (!sourceId.equals(prev)) {
                for (Source s : sources) {
                    if (sourceId.equals(s.id)) continue;
                    if (!s.info.playing) continue;
                    if (s.isAa) aaCallVoid(TX_PAUSE);
                    else if (s.isCarPlay) carPlaySendKey(CP_KEY_PAUSE);
                    else if (s.isRadio) radioPause(ctx);
                    else if (s.controller != null) s.controller.getTransportControls().pause();
                }
            }
            // Start / resume the selected source
            for (Source s : sources) {
                if (!sourceId.equals(s.id)) continue;
                if (s.isAa) {
                    if (!s.info.playing) aaCallVoid(TX_PLAY);
                } else if (s.isCarPlay) {
                    if (!s.info.playing) carPlaySendKey(CP_KEY_PLAY);
                } else if (s.isRadio) {
                    // Actively start BYD Local Media / Radio via ProtocolService, then send PLAY
                    // after 700 ms. Do NOT call MusicWidgetProvider broadcast here when AA is
                    // connected, because BYD's widget mirrors AA and would resume AA instead!
                    if (bydProtoBinder != null) {
                        sendBydProtocol(PID_START_PLAYER);
                        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                            if (bydProtoBinder != null) sendBydProtocol(PID_PLAY);
                        }, 700L);
                    } else {
                        LauncherStore.launchApp(ctx, BYD_MEDIA_PKG);
                    }
                } else if (s.controller != null) {
                    if (!s.info.playing) s.controller.getTransportControls().play();
                }
                break;
            }
        } catch (Throwable ignored) {
        }
    }

    /** Cycles to the next available media source (when 2+ sources are active/paused). */
    static boolean cycleSource(Context ctx) {
        boolean[] permDenied = {false};
        List<Source> sources = collectSources(ctx, permDenied);
        if (sources.size() < 2) return false;
        String cur = activeSourceId;
        int idx = 0;
        for (int i = 0; i < sources.size(); i++) {
            if (sources.get(i).id.equals(cur)) {
                idx = (i + 1) % sources.size();
                break;
            }
        }
        Source next = sources.get(idx);
        pinnedSourceId = next.id;
        pinnedUntilMs = SystemClock.elapsedRealtime() + 60_000L;
        activeSourceId = next.id;
        return true;
    }

    /** Opens the currently displayed media app (via session PendingIntent or launcher intent). */
    static boolean openActiveApp(Context ctx) {
        boolean[] permDenied = {false};
        List<Source> sources = collectSources(ctx, permDenied);
        Source target = findTarget(sources);
        if (target == null) return false;
        if (target.controller != null) {
            try {
                PendingIntent pi = target.controller.getSessionActivity();
                if (pi != null) {
                    pi.send();
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        String pkg = target.info.packageName;
        if (pkg != null && !pkg.isEmpty()) {
            try {
                Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(launch);
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static Source findTarget(List<Source> sources) {
        if (sources.isEmpty()) return null;
        String cur = activeSourceId;
        if (cur != null) {
            for (Source s : sources) {
                if (cur.equals(s.id)) return s;
            }
        }
        return pickSource(sources);
    }

    private static TrackInfo fromController(Context ctx, MediaController mc, boolean playing, int sourceCount) {
        MediaMetadata md = mc.getMetadata();
        String title = "";
        String artist = "";
        if (md != null) {
            title = str(md.getString(MediaMetadata.METADATA_KEY_TITLE));
            if (title.isEmpty()) title = str(md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE));
            artist = str(md.getString(MediaMetadata.METADATA_KEY_ARTIST));
            if (artist.isEmpty()) artist = str(md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST));
            if (artist.isEmpty()) artist = str(md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE));
            if (artist.isEmpty()) artist = str(md.getString(MediaMetadata.METADATA_KEY_ALBUM));
        }
        String pkg = str(mc.getPackageName());
        String label = appLabel(ctx, pkg);
        if (title.isEmpty()) title = !label.isEmpty() ? label : "Media Active";
        if (artist.isEmpty()) artist = playing ? "Playing" : "Paused";
        Bitmap art = loadArt(ctx, md, pkg + "|" + title + "|" + artist);
        return new TrackInfo(true, true, playing, title, artist, label, pkg, sourceCount, art);
    }

    private static Bitmap loadArt(Context ctx, MediaMetadata md, String key) {
        if (md == null) return null;
        Bitmap bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (bmp == null) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (bmp == null) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        if (bmp != null) return bmp;

        String uriStr = str(md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI));
        if (uriStr.isEmpty()) uriStr = str(md.getString(MediaMetadata.METADATA_KEY_ART_URI));
        if (uriStr.isEmpty()) return null;
        if (uriStr.startsWith("http://") || uriStr.startsWith("https://")) return null; // never block UI on network
        String cacheKey = key + "|" + uriStr;
        if (cacheKey.equals(lastArtKey) && lastArtBmp != null) return lastArtBmp;
        try {
            Uri uri = Uri.parse(uriStr);
            try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
                if (is != null) {
                    Bitmap decoded = BitmapFactory.decodeStream(is);
                    if (decoded != null) {
                        lastArtKey = cacheKey;
                        lastArtBmp = decoded;
                        return decoded;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean dispatchKey(Context ctx, int keyCode) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            long now = SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean playPause(Context ctx) {
        try {
            boolean[] permDenied = {false};
            Source target = findTarget(collectSources(ctx, permDenied));
            if (target != null) {
                if (target.isAa) {
                    int st = aaCallInt(TX_GET_MUSIC_STATUS);
                    if (aaCallVoid((st == 1 || st == 3) ? TX_PAUSE : TX_PLAY)) return true;
                } else if (target.isCarPlay) {
                    if (carPlaySendKey(cpPlaying ? CP_KEY_PAUSE : CP_KEY_PLAY)) return true;
                } else if (target.isRadio) {
                    if (radioTogglePlay(ctx)) return true;
                } else if (target.controller != null) {
                    PlaybackState st = target.controller.getPlaybackState();
                    MediaController.TransportControls tc = target.controller.getTransportControls();
                    if (isPlayingState(st)) {
                        tc.pause();
                    } else {
                        tc.play();
                    }
                    return true;
                }
            }
            return dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        } catch (Throwable t) {
            return dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        }
    }

    static boolean next(Context ctx) {
        try {
            boolean[] permDenied = {false};
            Source target = findTarget(collectSources(ctx, permDenied));
            if (target != null) {
                if (target.isAa) {
                    if (aaCallVoid(TX_NEXT)) return true;
                } else if (target.isCarPlay) {
                    if (carPlaySendKey(CP_KEY_NEXT)) return true;
                } else if (target.isRadio) {
                    if (radioStep(ctx, true)) return true;
                } else if (target.controller != null) {
                    target.controller.getTransportControls().skipToNext();
                    return true;
                }
            }
            return dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT);
        } catch (Throwable t) {
            return dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT);
        }
    }

    static boolean prev(Context ctx) {
        try {
            boolean[] permDenied = {false};
            Source target = findTarget(collectSources(ctx, permDenied));
            if (target != null) {
                if (target.isAa) {
                    if (aaCallVoid(TX_PREVIOUS)) return true;
                } else if (target.isCarPlay) {
                    if (carPlaySendKey(CP_KEY_PREV)) return true;
                } else if (target.isRadio) {
                    if (radioStep(ctx, false)) return true;
                } else if (target.controller != null) {
                    target.controller.getTransportControls().skipToPrevious();
                    return true;
                }
            }
            return dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        } catch (Throwable t) {
            return dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        }
    }

    /** Pauses all active media sources (MediaSessions, Android Auto, BYD Radio) for Away Mode.
     *  Returns true if any source was actively playing so we can resume it on exit. */
    static boolean pauseAll(Context ctx) {
        boolean anyPlaying = false;
        awayPausedSourceId = null;
        try {
            boolean[] permDenied = {false};
            for (MediaController mc : allControllers(ctx, permDenied)) {
                try {
                    if (isPlayingState(mc.getPlaybackState())) {
                        anyPlaying = true;
                        if (awayPausedSourceId == null) awayPausedSourceId = str(mc.getPackageName());
                        mc.getTransportControls().pause();
                    }
                } catch (Throwable ignored) {
                }
            }
            if (bydPlaying) {
                anyPlaying = true;
                if (awayPausedSourceId == null) awayPausedSourceId = SOURCE_BYD_RADIO;
                radioPause(ctx);
            }
            if (cpPlaying) {
                anyPlaying = true;
                if (awayPausedSourceId == null) awayPausedSourceId = SOURCE_CARPLAY;
                carPlaySendKey(CP_KEY_PAUSE);
            }
            int aaSt = aaCallInt(TX_GET_MUSIC_STATUS);
            if (aaSt == 1 || aaSt == 3) {
                anyPlaying = true;
                if (awayPausedSourceId == null) awayPausedSourceId = SOURCE_AA;
                aaCallVoid(TX_PAUSE);
            }
        } catch (Throwable ignored) {
        }
        return anyPlaying;
    }

    /** Event-driven hard pause for Away Mode reconnects (e.g. Android Auto auto-playing before
     *  musicStatus updates): pauses all controllers, sends AA TX_PAUSE unconditionally when AA
     *  is bound, and dispatches KEYCODE_MEDIA_PAUSE. */
    static void forcePauseAll(Context ctx) {
        try {
            boolean[] permDenied = {false};
            for (MediaController mc : allControllers(ctx, permDenied)) {
                try {
                    mc.getTransportControls().pause();
                } catch (Throwable ignored) {
                }
            }
            if (aaBinder != null) {
                aaCallVoid(TX_PAUSE);
            }
            if (cpPlaying) {
                carPlaySendKey(CP_KEY_PAUSE);
            }
            if (bydPlaying) {
                radioPause(ctx);
            }
            dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_PAUSE);
        } catch (Throwable ignored) {
        }
    }

    /** Resumes the exact media source that was playing before entering Away Mode. */
    static void resumeAfterAway(Context ctx) {
        try {
            String prev = awayPausedSourceId;
            awayPausedSourceId = null;
            if (SOURCE_BYD_RADIO.equals(prev)) {
                pinnedSourceId = SOURCE_BYD_RADIO;
                pinnedUntilMs = SystemClock.elapsedRealtime() + 60_000L;
                activeSourceId = SOURCE_BYD_RADIO;
                if (bydProtoBinder != null) {
                    sendBydProtocol(PID_PLAY);
                    return;
                }
                if (radioTogglePlay(ctx)) return;
            } else if (SOURCE_CARPLAY.equals(prev)) {
                if (!cpPlaying && carPlaySendKey(CP_KEY_PLAY)) return;
            } else if (SOURCE_AA.equals(prev)) {
                int st = aaCallInt(TX_GET_MUSIC_STATUS);
                if (st != 1 && st != 3 && aaCallVoid(TX_PLAY)) return;
            }
            boolean[] permDenied = {false};
            List<Source> sources = collectSources(ctx, permDenied);
            if (prev != null && !prev.isEmpty()) {
                for (Source s : sources) {
                    if (prev.equals(s.id) && s.controller != null) {
                        if (!isPlayingState(s.controller.getPlaybackState())) {
                            s.controller.getTransportControls().play();
                        }
                        return;
                    }
                }
            }
            Source target = findTarget(sources);
            if (target != null) {
                if (target.isAa) {
                    int st = aaCallInt(TX_GET_MUSIC_STATUS);
                    if (st != 1 && st != 3 && aaCallVoid(TX_PLAY)) return;
                } else if (target.isCarPlay) {
                    if (!cpPlaying && carPlaySendKey(CP_KEY_PLAY)) return;
                } else if (target.isRadio) {
                    if (bydProtoBinder != null) { sendBydProtocol(PID_PLAY); return; }
                    if (!bydPlaying && radioTogglePlay(ctx)) return;
                } else if (target.controller != null) {
                    if (!isPlayingState(target.controller.getPlaybackState())) {
                        target.controller.getTransportControls().play();
                    }
                    return;
                }
            }
            dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY);
        } catch (Throwable ignored) {
            dispatchKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY);
        }
    }

    private static void registerBydCallback(IBinder b) {
        if (b == null) return;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(BYD_PROTO_DESC);
            d.writeStrongBinder(bydProtoCb);
            b.transact(PROTO_TX_REG_CB, d, r, 0);
            r.readException();
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "media: BydProtocol registCallBack failed: " + t.getMessage());
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private static boolean sendBydProtocol(int protocolId) {
        IBinder b = bydProtoBinder;
        if (b == null) return false;
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        try {
            d.writeInterfaceToken(BYD_PROTO_DESC);
            d.writeInt(1); // non-null ProtocolBaseModel
            d.writeInt(protocolId);
            d.writeLong(System.currentTimeMillis());
            d.writeInt(0); // callbackId
            d.writeString("1"); // version
            d.writeString(bydPkgName);
            d.writeInt(0); // errorCode
            d.writeString(""); // errorMessage
            if (!b.transact(PROTO_TX_SEND, d, r, 0)) return false;
            r.readException();
            return true;
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "media: BydProtocol send(" + protocolId + ") failed: " + t.getMessage());
            return false;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private static void onBydProtocolJson(String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        String trimmed = raw.trim();
        if (!trimmed.equals(lastBydJsonLogged)) {
            lastBydJsonLogged = trimmed;
            Log.w(DmsClient.TAG, "media: BydProtocol json=" + (trimmed.length() > 300 ? trimmed.substring(0, 300) : trimmed));
        }
        try {
            JSONObject root = new JSONObject(trimmed);
            JSONObject obj = root.optJSONObject("data");
            if (obj == null) obj = root.optJSONObject("musicInfo");
            if (obj == null) obj = root;

            String title = firstStr(obj, "music_name", "title", "songName", "name", "stationName", "programName", "channelName", "frequency", "freq");
            String artist = firstStr(obj, "music_artist", "artist", "singer", "artistName", "album", "albumName", "band", "sourceName", "mediaType");
            String src = firstStr(obj, "sourceName", "source", "mediaType", "type", "band");
            int musicType = obj.optInt("music_type", -1);

            int playState = -1;
            if (obj.has("isPlaying")) {
                bydPlaying = obj.optBoolean("isPlaying", false);
                playState = bydPlaying ? 1 : 0;
            } else if (obj.has("playing")) {
                bydPlaying = obj.optBoolean("playing", false);
                playState = bydPlaying ? 1 : 0;
            } else if (obj.has("music_play_state")) {
                int v = obj.optInt("music_play_state", -1);
                if (v >= 0) {
                    playState = v;
                    bydPlaying = (v == 1 || v == 3);
                }
            } else {
                for (String k : new String[]{"playState", "playStatus", "play_state", "status", "state"}) {
                    if (obj.has(k)) {
                        int v = obj.optInt(k, -1);
                        if (v >= 0) {
                            playState = v;
                            bydPlaying = (v == 1 || v == 3);
                            break;
                        }
                    }
                }
            }

            if (!title.isEmpty() || !artist.isEmpty() || playState >= 0) {
                bydHasInfo = true;
                if (!title.isEmpty()) bydTitle = title;
                else if (bydTitle.isEmpty()) bydTitle = "BYD Radio / Media";
                if (!artist.isEmpty()) bydArtist = artist;
                else if (bydArtist.isEmpty()) bydArtist = bydPlaying ? "Playing" : "Paused";
                String up = (src + " " + title + " " + artist).toUpperCase(java.util.Locale.US);
                if (up.contains("FM") || up.contains("AM") || up.contains("DAB") || up.contains("MHZ") || up.contains("KHZ") || up.contains("RADIO")) {
                    bydSourceLabel = "BYD Radio";
                } else if (musicType >= 0 || !src.isEmpty()) {
                    bydSourceLabel = "BYD Media";
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static String firstStr(JSONObject o, String... keys) {
        for (String k : keys) {
            if (!o.has(k) || o.isNull(k)) continue;
            String v = str(o.optString(k, ""));
            if (!v.isEmpty() && !"null".equalsIgnoreCase(v)) return v;
        }
        return "";
    }

    /** True when a bitmap is empty/transparent or a flat solid placeholder (e.g. BYD Radio's blank black card). */
    static boolean isBlankOrSolidArt(Bitmap b) {
        if (b == null || b.isRecycled()) return true;
        int w = b.getWidth(), h = b.getHeight();
        if (w <= 0 || h <= 0) return true;
        int steps = 8;
        int total = 0, transparent = 0, refR = -1, refG = -1, refB = -1, sameAsRef = 0;
        for (int yi = 0; yi < steps; yi++) {
            int y = (h - 1) * yi / (steps - 1);
            for (int xi = 0; xi < steps; xi++) {
                int x = (w - 1) * xi / (steps - 1);
                int p = b.getPixel(x, y);
                int a = (p >>> 24) & 0xFF;
                total++;
                if (a < 24) {
                    transparent++;
                    continue;
                }
                int r = (p >>> 16) & 0xFF, g = (p >>> 8) & 0xFF, bl = p & 0xFF;
                if (refR < 0) {
                    refR = r; refG = g; refB = bl;
                    sameAsRef++;
                } else if (Math.abs(r - refR) <= 12 && Math.abs(g - refG) <= 12 && Math.abs(bl - refB) <= 12) {
                    sameAsRef++;
                }
            }
        }
        int opaque = total - transparent;
        return opaque <= 2 || sameAsRef * 100 >= opaque * 95;
    }

    /** Receives live FM/AM/DAB station or Local Music updates from BydRadioWidgetBridge. */
    static void onBydWidgetUpdate(String title, String artist, Bitmap art) {
        if (title == null) title = "";
        if (artist == null) artist = "";
        if (title.isEmpty() && artist.isEmpty()) return;
        bydHasInfo = true;
        if (!title.isEmpty()) bydTitle = title;
        if (!artist.isEmpty()) bydArtist = artist;
        else if (bydArtist.isEmpty()) bydArtist = "BYD Radio / Media";
        String up = (title + " " + artist).toUpperCase(java.util.Locale.US);
        boolean isRadio = up.contains("FM") || up.contains("AM") || up.contains("DAB")
                || up.contains("MHZ") || up.contains("KHZ") || up.contains("RADIO");
        if (isRadio) {
            bydSourceLabel = "BYD Radio";
        } else {
            bydSourceLabel = "BYD Media";
        }
        if (art != null && !isBlankOrSolidArt(art)) {
            bydArt = art;
        } else if (isRadio) {
            bydArt = null;
        }
        if (PetModeActivity.active && !title.isEmpty()
                && !"No songs".equalsIgnoreCase(title)
                && !"Listening is everything".equalsIgnoreCase(title)) {
            PetModeActivity.onExternalMediaEvent(title);
        }
    }

    private static TrackInfo readBydRadio(Context ctx, int sourceCount, TrackInfo aaInfo) {
        if (bydProtoBinder == null && !bydHasInfo) return null;
        if (!bydHasInfo) {
            sendBydProtocol(PID_INFO);
            return new TrackInfo(true, true, false, "BYD Radio", "Tap to open FM / DAB Radio",
                    "BYD Radio", BYD_MEDIA_PKG, sourceCount, null);
        }
        // BYD's MusicWidgetProvider mirrors Android Auto's song title while AA is playing.
        // Avoid showing a duplicate AA track under BYD Media; prompt to open FM/DAB Radio instead.
        if (aaInfo != null && aaInfo.title != null && !aaInfo.title.isEmpty()
                && !"Android Auto".equalsIgnoreCase(aaInfo.title)
                && aaInfo.title.equalsIgnoreCase(bydTitle)) {
            return new TrackInfo(true, true, false, "BYD Radio", "Tap to open FM / DAB Radio",
                    "BYD Radio", BYD_MEDIA_PKG, sourceCount, null);
        }
        return new TrackInfo(true, true, bydPlaying, bydTitle, bydArtist,
                bydSourceLabel, BYD_MEDIA_PKG, sourceCount, bydArt);
    }

    private static boolean sendWidgetBroadcast(Context ctx, String action) {
        try {
            Intent i = new Intent(action);
            i.setComponent(new ComponentName(BYD_MEDIA_PKG,
                    "com.byd.music.utils.mediahelper.MusicWidgetProvider"));
            ctx.getApplicationContext().sendBroadcast(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean radioTogglePlay(Context ctx) {
        boolean ok = sendWidgetBroadcast(ctx, "com.byd.music.appwidgetprovider.music.play");
        if (!ok && bydProtoBinder != null) {
            ok = sendBydProtocol(bydPlaying ? PID_STOP : PID_PLAY);
        }
        if (ok) {
            bydPlaying = !bydPlaying;
            sendBydProtocol(PID_INFO);
        }
        return ok;
    }

    private static void radioPause(Context ctx) {
        if (bydPlaying) {
            if (!sendWidgetBroadcast(ctx, "com.byd.music.appwidgetprovider.music.play") && bydProtoBinder != null) {
                sendBydProtocol(PID_STOP);
            }
            bydPlaying = false;
        }
    }

    private static boolean radioStep(Context ctx, boolean next) {
        boolean ok = sendWidgetBroadcast(ctx, next
                ? "com.byd.music.appwidgetprovider.music.next"
                : "com.byd.music.appwidgetprovider.music.previous");
        if (!ok && bydProtoBinder != null) {
            ok = sendBydProtocol(next ? PID_NEXT : PID_PREV);
        }
        if (ok) sendBydProtocol(PID_INFO);
        return ok;
    }

    private static String str(String s) {
        return s == null ? "" : s.trim();
    }

    private static String appLabel(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return "";
        if ("com.android.bluetooth".equals(pkg)) return "Bluetooth Audio";
        if ("com.byd.mediacenter".equals(pkg) || "com.byd.music".equals(pkg)) return "BYD Media";
        if ("com.byd.radio".equals(pkg)) return "BYD Radio";
        if ("com.byd.localmusic".equals(pkg)) return "Local Music";
        try {
            PackageManager pm = ctx.getPackageManager();
            CharSequence cs = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            return cs != null ? cs.toString() : pkg;
        } catch (Throwable t) {
            return pkg;
        }
    }
}
