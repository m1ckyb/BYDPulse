package au.jaso.naglab;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Fullscreen high-contrast Pet / Camp Mode display for parked vehicles.
 *
 * While active:
 *  - Keeps the screen awake and hides system bars so the message is readable through the window.
 *  - Displays live A/C temperature, outside temperature, and battery SoC %.
 *  - Pauses active media (MediaSessions, Android Auto, BYD Radio), holds exclusive audio focus,
 *    and mutes STREAM_MUSIC (saving previous volume to restore cleanly on exit).
 *  - Supports custom editable message persisted in SharedPreferences.
 */
public class PetModeActivity extends Activity {
    static final String KEY_PET_MSG = "pet_mode_message";
    private static final long REFRESH_MS = 1_000L;
    static volatile boolean active;
    private static volatile PetModeActivity currentInst;

    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout rootView;
    private TextView badgeTv;
    private TextView tempTv;
    private TextView statusTv;
    private TextView msgTv;
    private TextView campBtn;
    private boolean campModeOn;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private boolean audioSilenced;
    private boolean wasPlayingBeforeAway;
    private long endsAtMs;

    private static final String ACTION_AA_CONNECTED = "com.ts.androidauto.start.finish";

    private AudioManager.AudioPlaybackCallback playbackCallback;
    private boolean aaReceiverRegistered;

    private final Runnable guardTask = this::guardSilence;
    private final Runnable guardFollowUpTask = this::guardSilence;

    private final BroadcastReceiver aaConnectReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (audioSilenced) {
                String act = intent != null ? intent.getAction() : "";
                Log.w(DmsClient.TAG, "away mode: connect event (" + act + ") -> re-silencing");
                scheduleGuardSilence(1_000L, true);
            }
        }
    };

    /** Something else (usually Android Auto reconnecting when the phone comes back in range)
     *  took audio focus: pause it again shortly after it starts. */
    private final AudioManager.OnAudioFocusChangeListener focusListener = focusChange -> {
        if (focusChange < 0 && audioSilenced) {
            scheduleGuardSilence(500L, true);
        }
    };

    private void scheduleGuardSilence(long delayMs, boolean withFollowUp) {
        h.removeCallbacks(guardTask);
        h.postDelayed(guardTask, delayMs);
        if (withFollowUp) {
            h.removeCallbacks(guardFollowUpTask);
            h.postDelayed(guardFollowUpTask, delayMs + 2_500L);
        }
    }

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            render();
            h.postDelayed(this, REFRESH_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);

        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        MediaWidgetHelper.bind(this);
        int timerMin = getIntent().getIntExtra(ModeScreenActivity.EXTRA_TIMER_MIN, 0);
        endsAtMs = timerMin > 0 ? (android.os.SystemClock.elapsedRealtime() + timerMin * 60_000L) : 0L;
        active = true;
        currentInst = this;
        silenceAudio();

        setContentView(buildUi());
        applyImmersive();
        render();
        h.postDelayed(refresh, REFRESH_MS);
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersive();
        render();
    }

    @Override
    protected void onDestroy() {
        active = false;
        if (currentInst == this) currentInst = null;
        h.removeCallbacks(refresh);
        restoreAudio();
        setCampMode(false);
        NagService.pulseSetDrlOffForAway(this, false);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        exitPetMode();
    }

    private void applyImmersive() {
        try {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        } catch (Throwable ignored) {
        }
    }

    private void silenceAudio() {
        if (audioSilenced) return;
        audioSilenced = true;
        wasPlayingBeforeAway = MediaWidgetHelper.pauseAll(this);
        registerSilenceListeners();
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build();
                focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(attrs)
                        .setOnAudioFocusChangeListener(focusListener)
                        .build();
                audioManager.requestAudioFocus(focusRequest);
            } else {
                audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
            }
            if (Build.VERSION.SDK_INT >= 23) {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
            }
            Log.w(DmsClient.TAG, "away mode: paused media (wasPlaying=" + wasPlayingBeforeAway
                    + "), muted STREAM_MUSIC, and acquired transient audio focus");
        } catch (Throwable t) {
            Log.w(DmsClient.TAG, "away mode: audio silence error: " + t.getMessage());
        }
    }

    /** Called by MediaWidgetHelper when BYD's MusicWidgetProvider pushes a new track
     *  (e.g. Android Auto reconnecting and auto-starting playback while Away Mode is open). */
    static void onExternalMediaEvent(String title) {
        PetModeActivity inst = currentInst;
        if (inst != null && inst.audioSilenced) {
            Log.w(DmsClient.TAG, "away mode: external media update ('" + title + "') -> re-silencing");
            inst.h.post(() -> inst.scheduleGuardSilence(350L, true));
        }
    }

    private void registerSilenceListeners() {
        if (!aaReceiverRegistered) {
            try {
                IntentFilter f = new IntentFilter();
                f.addAction(ACTION_AA_CONNECTED);
                f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
                registerReceiver(aaConnectReceiver, f);
                aaReceiverRegistered = true;
            } catch (Throwable ignored) {
            }
        }
        if (audioManager != null && Build.VERSION.SDK_INT >= 26 && playbackCallback == null) {
            playbackCallback = new AudioManager.AudioPlaybackCallback() {
                @Override
                public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
                    if (!audioSilenced || configs == null) return;
                    for (AudioPlaybackConfiguration cfg : configs) {
                        AudioAttributes a = cfg.getAudioAttributes();
                        if (a == null) continue;
                        int u = a.getUsage();
                        // BYD Android Auto projection uses custom usage=33 (verified via logcat on Sealion 7)
                        if (u == AudioAttributes.USAGE_MEDIA || u == AudioAttributes.USAGE_UNKNOWN
                                || u == 33 || u >= 16) {
                            Log.w(DmsClient.TAG, "away mode: playback active (usage=" + u + ") -> re-silencing");
                            scheduleGuardSilence(350L, true);
                            return;
                        }
                    }
                }
            };
            try {
                audioManager.registerAudioPlaybackCallback(playbackCallback, h);
            } catch (Throwable ignored) {
                playbackCallback = null;
            }
        }
    }

    private void unregisterSilenceListeners() {
        h.removeCallbacks(guardTask);
        h.removeCallbacks(guardFollowUpTask);
        if (aaReceiverRegistered) {
            try {
                unregisterReceiver(aaConnectReceiver);
            } catch (Throwable ignored) {
            }
            aaReceiverRegistered = false;
        }
        if (audioManager != null && Build.VERSION.SDK_INT >= 26 && playbackCallback != null) {
            try {
                audioManager.unregisterAudioPlaybackCallback(playbackCallback);
            } catch (Throwable ignored) {
            }
            playbackCallback = null;
        }
    }

    private void restoreAudio() {
        if (!audioSilenced) return;
        audioSilenced = false;
        unregisterSilenceListeners();
        if (audioManager != null) {
            try {
                if (Build.VERSION.SDK_INT >= 26 && focusRequest != null) {
                    audioManager.abandonAudioFocusRequest(focusRequest);
                    focusRequest = null;
                } else {
                    audioManager.abandonAudioFocus(focusListener);
                }
                if (Build.VERSION.SDK_INT >= 23) {
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
                }
                Log.w(DmsClient.TAG, "away mode: released transient audio focus (wasPlaying=" + wasPlayingBeforeAway + ")");
            } catch (Throwable t) {
                Log.w(DmsClient.TAG, "away mode: audio restore error: " + t.getMessage());
            }
        }
        if (wasPlayingBeforeAway) {
            final Context appCtx = getApplicationContext();
            new Handler(Looper.getMainLooper()).postDelayed(() -> MediaWidgetHelper.resumeAfterAway(appCtx), 250L);
            wasPlayingBeforeAway = false;
        }
    }

    private void exitPetMode() {
        restoreAudio();
        setCampMode(false);
        NagService.pulseSetDrlOffForAway(this, false);
        Toast.makeText(this, "Away Mode off — audio, DRLs & Android Auto resumed", Toast.LENGTH_SHORT).show();
        finish();
    }

    /** Park-only Camp Mode: dims screen to overnight minimum, lowers overlay contrast,
     *  ensures DRLs are off, and folds side mirrors; restores everything cleanly on exit. */
    private void setCampMode(boolean on) {
        if (on) {
            Trips.Reading r = NagService.live;
            int gear = NagService.pulseGear > 0 ? NagService.pulseGear : (r != null ? r.gear : -1);
            float spd = r != null ? r.speed : Float.NaN;
            if (!Seats.mayMove(gear, spd)) {
                Toast.makeText(this, "Camp Mode is only available in Park", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        if (campModeOn == on) return;
        campModeOn = on;
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = on ? 0.02f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            getWindow().setAttributes(lp);
        } catch (Throwable ignored) {
        }
        if (rootView != null) rootView.setAlpha(on ? 0.25f : 1f);
        if (badgeTv != null) {
            badgeTv.setText(on ? "CAMP MODE  ·  SCREEN DIMMED  ·  DRLs OFF" : "AWAY MODE  ·  AUDIO PAUSED");
        }
        if (campBtn != null) {
            campBtn.setText(on ? "Camp Mode: ON" : "Camp Mode (Dim)");
        }
        NagService.pulseSetCampMirrors(this, on);
        if (on) NagService.pulseSetDrlOffForAway(this, true);
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        rootView = root;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(BrandConfig.BG);
        root.setPadding(dp(40), dp(28), dp(40), dp(28));

        // Top badge
        badgeTv = makeText("AWAY MODE  ·  AUDIO PAUSED", 16, BrandConfig.ACCENT, true);
        badgeTv.setBackground(pill(BrandConfig.ACCENT_DEEP, dp(99), BrandConfig.ACCENT, dp(1)));
        badgeTv.setPadding(dp(20), dp(8), dp(20), dp(8));
        root.addView(badgeTv, new LinearLayout.LayoutParams(-2, -2));

        // Giant temperature readout
        tempTv = makeText("21°C", 92, BrandConfig.TEXT, true);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(-2, -2);
        tLp.topMargin = dp(20);
        root.addView(tempTv, tLp);

        // Live status strip (Battery SoC + Outside temp)
        statusTv = makeText("A/C On  ·  Battery —%", 22, BrandConfig.GREEN, true);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(-2, -2);
        sLp.topMargin = dp(6);
        root.addView(statusTv, sLp);

        // Custom message card
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setBackground(pill(BrandConfig.CARD, dp(18), BrandConfig.LINE, dp(1)));
        card.setPadding(dp(32), dp(24), dp(32), dp(24));
        msgTv = makeText(currentMessage(), 28, BrandConfig.TEXT, false);
        msgTv.setGravity(Gravity.CENTER);
        msgTv.setLineSpacing(dp(4), 1f);
        card.addView(msgTv, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(-1, -2);
        cLp.topMargin = dp(24);
        root.addView(card, cLp);

        // Action row: Edit Message + Exit Pet Mode
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(-2, -2);
        aLp.topMargin = dp(28);

        TextView editBtn = makeButton("Edit Message", BrandConfig.RAISED, BrandConfig.TEXT, BrandConfig.LINE,
                this::showEditMessageDialog);
        actions.addView(editBtn, new LinearLayout.LayoutParams(-2, -2));

        campBtn = makeButton("Camp Mode (Dim)", BrandConfig.RAISED, BrandConfig.TEXT, BrandConfig.LINE,
                () -> setCampMode(!campModeOn));
        LinearLayout.LayoutParams cmLp = new LinearLayout.LayoutParams(-2, -2);
        cmLp.leftMargin = dp(14);
        actions.addView(campBtn, cmLp);

        TextView exitBtn = makeButton("Exit Away Mode (Resume Audio)",
                BrandConfig.ACCENT_DEEP, BrandConfig.ACCENT, BrandConfig.ACCENT, this::exitPetMode);
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(-2, -2);
        eLp.leftMargin = dp(14);
        actions.addView(exitBtn, eLp);

        root.addView(actions, aLp);
        return root;
    }

    /** Keeps Away Mode quiet: when Android Auto / BT connects or any media stream starts playing
     *  while the screen is up, pause it unconditionally, keep STREAM_MUSIC muted, and take focus back. */
    private void guardSilence() {
        if (!audioSilenced || isFinishing()) return;
        MediaWidgetHelper.forcePauseAll(this);
        wasPlayingBeforeAway = true;
        try {
            if (audioManager != null) {
                if (Build.VERSION.SDK_INT >= 23) {
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
                }
                if (Build.VERSION.SDK_INT >= 26 && focusRequest != null) {
                    audioManager.requestAudioFocus(focusRequest);
                } else {
                    audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
                }
            }
        } catch (Throwable ignored) {
        }
        Log.w(DmsClient.TAG, "away mode: event triggered -> force-paused media & kept muted");
    }

    private void render() {
        PulseFeatures.Telemetry t = NagService.pulseTelemetry;
        Trips.Reading r = NagService.live;
        int gear = NagService.pulseGear > 0 ? NagService.pulseGear : (r != null ? r.gear : -1);
        float speed = r != null ? r.speed : Float.NaN;
        if (gear == 2 || gear == 4 || (!Float.isNaN(speed) && speed > 0.5f)) {
            Log.w(DmsClient.TAG, "away mode: auto-exiting (gear=" + gear + " speed=" + speed + ")");
            exitPetMode();
            return;
        }
        if (endsAtMs > 0L && android.os.SystemClock.elapsedRealtime() >= endsAtMs) {
            Log.w(DmsClient.TAG, "away mode: timer expired -> exiting");
            exitPetMode();
            return;
        }

        if (t != null && t.mainTemp > 0) {
            tempTv.setText(t.mainTemp + "°C");
        } else {
            tempTv.setText("A/C ON");
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Cabin A/C Setpoint");
        if (r != null && r.soc >= 0) {
            sb.append("  ·  Battery ").append(r.soc).append("%");
        }
        if (t != null && !Float.isNaN(t.outsideTemp)) {
            sb.append("  ·  Outside ").append(Math.round(t.outsideTemp)).append("°C");
        }
        if (endsAtMs > 0L) {
            long remMin = Math.max(1L, (endsAtMs - android.os.SystemClock.elapsedRealtime() + 59_999L) / 60_000L);
            sb.append("  ·  ").append(remMin).append(" min left");
        }
        statusTv.setText(sb.toString());
        msgTv.setText(currentMessage());
    }

    private String currentMessage() {
        SharedPreferences p = getSharedPreferences(NagService.PREFS, MODE_PRIVATE);
        return PulseFeatures.petModeMessage(p.getString(KEY_PET_MSG, null));
    }

    private void showEditMessageDialog() {
        final EditText input = new EditText(this);
        input.setText(currentMessage());
        input.setSelection(input.getText().length());
        input.setMinLines(2);
        input.setMaxLines(4);
        input.setPadding(dp(20), dp(16), dp(20), dp(16));

        new AlertDialog.Builder(this)
                .setTitle("Away Mode Message")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    String val = input.getText().toString().trim();
                    getSharedPreferences(NagService.PREFS, MODE_PRIVATE)
                            .edit().putString(KEY_PET_MSG, val).apply();
                    render();
                    applyImmersive();
                })
                .setNeutralButton("Reset Default", (d, w) -> {
                    getSharedPreferences(NagService.PREFS, MODE_PRIVATE)
                            .edit().remove(KEY_PET_MSG).apply();
                    render();
                    applyImmersive();
                })
                .setNegativeButton("Cancel", (d, w) -> applyImmersive())
                .show();
    }

    private TextView makeText(String s, int sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private TextView makeButton(String label, int bg, int fg, int stroke, Runnable onClick) {
        TextView b = makeText(label, 18, fg, true);
        b.setBackground(pill(bg, dp(12), stroke, dp(1)));
        b.setPadding(dp(26), dp(14), dp(26), dp(14));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    private GradientDrawable pill(int fill, int r, int stroke, int sw) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(r);
        if (sw > 0) d.setStroke(sw, stroke);
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
