<img src="app/res/mipmap-xxxhdpi/ic_launcher.png" width="96" align="right" alt="BYD Pulse">

# BYD Pulse — In-Car Cockpit, Telemetry & Automation Suite for BYD DiLink 5

**BYD Pulse** (`au.m1ckyb.bydpulse`) is an all-in-one Android companion app and custom Split-Cockpit Home Launcher built for BYD DiLink 5 head units (developed and road-tested on an Australian 2025 BYD Sealion 7, Android 11).

Built on the foundation of [Nag Killer](https://github.com/jasoisjaso/byd-nag-killer) (`0.10.19`), BYD Pulse extends it into a complete in-car operating hub: custom Cyber-Obsidian cockpit launcher, **Quick Climate & 50W Wireless Charger** modal, live **PM2.5 Air Quality**, live multi-source media & **FM/DAB Radio** controls, Live Monitor dials & floating Mini Window, real-world range estimation, context-aware Park/Driving body & assist controls, session-only **Towing Mode**, fullscreen **Away Mode** (with Drive/Reverse auto-exit), automated nag silencing, trip/charge/battery-health logging, and ADB boot rescue.

No root is required and nothing on `/system` is modified — everything talks directly to BYD's native DiLink 5 AIDL services with dynamic `Codes` / `DexConsts` lookups and mandatory read-back verification.

<p align="center">
  <img src="img/pulse-launcher.png" width="100%" alt="BYD Pulse Split-Cockpit Home Launcher on BYD Sealion 7">
  <br>
  <em>BYD Pulse Split-Cockpit Home Launcher running live on a 2025 AU BYD Sealion 7 (1920×1080 DiLink 5)</em>
</p>

---

## Highlights & Exclusive Features

### 1. Split-Cockpit Custom Home Launcher
Designed for BYD's 1920×1080 landscape screen (with automatic portrait support on rotating screens) in a Cyber-Obsidian dark automotive theme:
- **Top Status Bar**: Live clock/date (**24-hour time** by default, toggleable to 12-hour in Pulse Hub), **Away Mode** (Park-only), **Towing Mode** (Park-only), interactive **Drive Mode** pill (`Normal / Eco / Sport / Snow`, Park-only), **Regen** toggle (`Standard / High`), **12V** battery health, outside temperature, and **Driver Profile** switcher.
- **Hero Telemetry, Real-World Range & Live PM2.5**:
  - Live SoC %, battery bar (or live charging banner with kW & ETA while plugged in), BYD dash range alongside your calculated **Real-World Range** (`434 km (~370 km)`), recent `kWh/100km` efficiency, `100%` full-charge estimate, speed/parked indicator, bidirectional power/regen meter, and top-down car 4-wheel TPMS (PSI).
  - **Climate & Wireless Pad Tile**: Shows cabin L/R setpoints plus live **PM2.5 Air Quality** (`PM2.5 In X · Out Y`). Tap to open the **Quick Climate & Wireless Pad** modal.
- **Quick Climate & 50W Wireless Phone Charger Modal**:
  - One-tap toggles for **A/C On/Off**, **Front Defrost**, **Rear Defrost**, **Recirculate / Fresh Air**, **Fan Speed (`1–7`)**, **Airflow Direction** (`Face`, `F+Ft`, `Foot`, `Ft+D`, `Defrost`), and the **50W Wireless Phone Charger Pad (`ON / OFF`)** — plus a shortcut to BYD's full A/C screen.
- **Unified Multi-Source Media & BYD Radio Widget**:
  - Binds directly to BYD's `AndroidAutoService` (`car.permission.ANDROIDAUTO_APP`) for live **Android Auto** track title, artist, album art, and Play/Pause/Prev/Next controls.
  - Cycles through all active Android `MediaSession`s (Spotify, YouTube Music, Amazon Music, Bluetooth Audio, etc.) and connects to BYD's native `BydLocalMedia` (`MusicWidgetProvider` + `ProtocolService`) for **FM / AM / DAB Radio** display and controls.
- **Dynamic Seat Controls (RHD / AUDM)**: Automatically switches between **Seat Ventilation** (when warm) and **Seat Heating + 3-Level Steering Wheel Heat** (when cold), with Passenger on the left and Driver on the right, plus a header chip to flip modes manually anytime.
- **Context-Aware Dynamic Body & Driving Controls** *(strictly aligned with `CONTRIBUTING.md`)*:
  - **Sunshade**: 0–100% slider (5% steps, synced with live telemetry) + dynamic **`Open → Stop → Close`** tile.
  - **In Park**:
    - **Windows** *(Park-only + read-back)*: **Tap** to vent all 4 (`10%`) or close all (`0%`); **Hold** to open all 4 fully (`100%`).
    - **Tailgate** *(Park-only + read-back)*: Single **`Open → Stop → Close`** tile synced with live luggage door state; locked out whenever not in Park.
  - **While Driving**: Windows & Tailgate automatically lock out and swap into **Adaptive Lights (Auto High Beam)** (with full standby/active state detection) and **Hill Descent Control (HDC)** toggles, while Park-only top-bar controls (`Away`, `Tow`, `Drive Mode`) automatically dim.
- **Session-Only Towing Mode**:
  - Park-only confirmation dialog that switches off **Rear Cross-Traffic Alert & Brake (RCTA / RCTB)** so the car doesn't false-brake in Reverse with a trailer or bike rack attached.
  - Includes an optional **"Also disable all Parking Sensors"** checkbox (automatically mutes BYD's reversing radar 600 ms after shifting into Reverse). Always resets back to normal when the car turns off.
- **Fullscreen Away Mode (with Drive/Reverse Auto-Exit)**:
  - Park-only high-contrast display showing live cabin A/C setpoint, Battery SoC %, outside temp, and a customizable saved message while pausing media via `AUDIOFOCUS_GAIN_TRANSIENT` and resuming cleanly on exit.
  - Automatically exits (and restores audio) within ~1 s the moment the car shifts into **Drive** or **Reverse**.
- **Customizable App Dock & Drawer**: 6 pinnable dock slots (long-press any slot to assign an app) + searchable full-screen App Drawer + optional **"Who's Driving?"** shortcut.
- **Survives DiLink Reboots**: Optional **Keep as Default Home on reboot** automatically re-applies BYD Pulse as the default Home launcher via local ADB (`cmd package set-home-activity`).

---

### 2. Live Monitor, Dash Dials & Floating Mini Window
Real-time driving gauges (powered by Nag Killer `0.10.19` Live):
- **Full-Screen Live Dials**: Live speed dial, bidirectional Power / Regen arc (`kW` or `PS`), AWD indicator, live 4-wheel TPMS, top speed / peak power / peak regen figures, and **This drive** vs **By mode** energy breakdown.
- **Live on the Dash (Per-Driver)**: Performance-overhauled instrument cluster overlay (cached static layers, time-based easing, shared power read, frame stats in Car Report), linked to each driver profile so switching drivers automatically turns Live on the dash ON or OFF. Automatically sets BYD's instrument cluster navigation display to `Full` (with 30 s read-back confirmation), restores your previous setting when switched off, and includes an optional *"Open BYD navigation at start"* toggle (off by default).
- **Battery Preheating on the Dash**: Displays an amber **"Battery warming"** indicator while the car preheats its battery before fast charging and turns white (**"Battery ready"**) for 2 minutes when done.
- **Floating Mini Window**: Compact draggable overlay showing key live figures with adjustable transparency, "Home screen only" mode, automatic viewport clamping on screen rotation, and automatic hiding whenever you pull down BYD's top control panel (Wi-Fi / Bluetooth / brightness).

---

### 3. Real-World Range Estimator & Comfort Scenes
- **Real-World Range**: Divides BMS remaining energy (`kWh`) by your recent real-world efficiency (last ~500 km of logged trips, falling back to the car's lifetime counter). Shown on the **Cockpit Launcher**, **Sidebar**, **Battery**, and **Trips** screens, with **Mixed**, **City (<60 km/h)**, and **Highway (80+ km/h)** breakdowns in **Pulse → Telemetry**.
- **One-Tap Comfort Scenes** (**Pulse → Controls**):
  - `Winter Warmup` (seat heat + steering wheel heat + open sunshade)
  - `Summer Cool` (seat fan + close sunshade + vent windows 10% in Park)
  - `All Comfort Off`
- **Regenerative Braking & Drive Mode at Start**: Automatically applies your preferred `Standard` or `High` regen and drive mode on startup.

---

### 4. Automated Start-Up Comfort, Nag Silencing & Driver Profiles
- **Nag Silencing**: Automatically switches off selected nuisance alerts at each car start (Driver Monitoring / DMS — full or distraction-only, Lane Assist, Speed Limit Chime, Child Presence Detection, plus opt-in safety systems with explicit confirmation) and includes a floating Quick Button overlay.
- **Driver Profiles**: Supports 2 drivers with per-driver seat/wheel/mode/Live-dash preferences, configurable startup picker timeout (`10 / 20 / 30 / 60 s`), and a dedicated **"Who's Driving?"** dock shortcut.
- **Auto Front/Rear Seats & Steering Wheel**: Off / Fan Low / Fan High / Heat Low / Heat High / **Auto** (by outside temperature), plus 3-level heated steering wheel and rear seat heaters where fitted.
- **Dynamic Seatbelt / Occupancy Guard**: Optional **"Only when buckled"** toggle — skips empty passenger/rear seats at start, turns them **ON** when someone buckles in, and turns them **OFF** when they unbuckle.
- **Sunshade Auto-Open & Open at Start**: Automatically opens the electric sunshade to your chosen `%` on startup (or below a temperature threshold), plus automatic single or side-by-side split-screen app launch and up to **two per-driver background apps** on startup.

<p align="center">
  <img src="img/seats.png" width="49%" alt="Start-up Seat & Comfort Automation">
  <img src="img/drivers.png" width="49%" alt="Driver Profiles">
  <br>
  <em>Start-up comfort automation (left) and multi-driver profile switching (right)</em>
</p>

---

### 5. Trips, Charging, Battery Health & Car Report
- **Trip Log**: Mirrors the car's own trip counters with zero GPS drain; tracks km, duration, kWh, `kWh/100km`, SoC delta, driver profile badges, 24h/12h timestamps, week/month/year charts, petrol savings, and CSV export (`trips.csv`).
- **Charging Tracker**: Detects AC vs DC sessions, live kW and time-to-full while plugged in, monthly kWh/cost totals, and distance driven since last charge.
- **Battery Health**: Guided 10% → 100% AC calibration test against nominal pack capacity (`82.56 kWh` / `91.3 kWh`) with printable Wi-Fi owner's battery report.
- **Car Report & Tester Diagnostics**: One-tap full AIDL readout (command numbers, seat/HVAC/battery probes, Live dash frame stats, event & crash logs) with optional daily tester report.

<p align="center">
  <img src="img/trips.png" width="32%" alt="Trip Log">
  <img src="img/battery.png" width="32%" alt="Charging History">
  <img src="img/health.png" width="32%" alt="Battery Health">
  <br>
  <em>Trip Log (left), Charging Tracker (center), and Battery Health calibration (right)</em>
</p>

---

### 6. Pulse Hub: System, ADB Rescue, Local Backup & OTA
Available in **Pulse → System**:
- **Custom Home Launcher, 24-Hour Time & Steering-Wheel Key Mapping**: Toggle default-home persistence, switch between 24-hour (default) and 12-hour time across the app, and map steering-wheel buttons (short or long press) to BYD Pulse actions.
- **ADB Rescue & Keep Wi-Fi ON**: Integrates [BYD-ADB-Unlock](https://github.com/DottoreTozzi/BYD-ADB-Unlock) (MIT) to restore both standard (`adb_enabled`) and wireless ADB after reboots, plus **Keep Wi-Fi ON with CarPlay / Android Auto** via local ADB.
- **Local Backup & Restore**: Saves all settings, dock pins, and trip/battery history locally (`bydpulse-backup.json`), plus full service-visit settings backup/restore (`SettingsBackup`).
- **In-Car OTA Updates**: Automatically checks [GitHub Releases](https://github.com/m1ckyb/BYDPulse/releases) and installs updates seamlessly via local ADB.

---

## Safety & In-Car Engineering Rules

BYD Pulse follows strict in-car safety principles:
- **Read back every write**: Every hardware command reads the actual vehicle state back and reports what the car confirmed.
- **Park-only hardware movement**: Windows, Tailgate Open/Close, Seat movement, Drive Mode, Towing Mode, and Away Mode are gated on Park + stationary (`Seats.mayMove`); unreadable gear is treated as not in Park.
- **No silent safety overrides**: Safety systems are never switched off unless explicitly enabled and confirmed by the driver; Towing Mode resets automatically when the car powers off.
- **Dynamic Binder transaction codes**: All DiLink 5 command IDs are resolved dynamically from the car's own framework (`Codes` / `DexConsts`) so firmware updates never hit wrong commands.
- **Zero root / zero ECU coding**: Standard Android + DiLink 5 AIDL only.

---

## Building from Source

```bash
docker run --rm -v "$(pwd):/project" -w /project/app cirrusci/android-sdk:33 bash -c '
  BT=$(ls -d /opt/android-sdk-linux/build-tools/* | sort -V | tail -1)
  ANDROID_JAR=$(ls /opt/android-sdk-linux/platforms/android-*/android.jar | sort -V | tail -1)
  export BT ANDROID_JAR
  mkdir -p /root/.android && adb keygen /root/.android/adbkey >/dev/null 2>&1
  ./build.sh && ./test/run.sh
'
```

Output APK: `app/build/bydpulse.apk` (install via `adb install -r app/build/bydpulse.apk`).

---

## Having an issue?

- **Launcher / BYD Pulse features or enhancements**: Open an issue on the [BYD Pulse issue tracker](https://github.com/m1ckyb/BYDPulse/issues).
- **Core Nag Killer features** (nag silencing, driver profiles, start-up comfort, trips, charging, battery health, etc.): The best place to ask or report is the [byd-nag-killer issue tracker](https://github.com/jasoisjaso/byd-nag-killer/issues).

---

## Shout @jasoisjaso (byd-nag-killer) a coffee

Nag Killer is free and always will be. If it saves you some grief, a couple of dollars helps keep it going:

👉 **[Shout @jasoisjaso (byd-nag-killer) a coffee](https://github.com/jasoisjaso/byd-nag-killer#shout-me-a-coffee)**

---

## Credits & License
- Built on the foundation of [jasoisjaso/byd-nag-killer](https://github.com/jasoisjaso/byd-nag-killer).
- ADB boot persistence inspired by [DottoreTozzi/BYD-ADB-Unlock](https://github.com/DottoreTozzi/BYD-ADB-Unlock) (MIT).
- Maintained by [@m1ckyb](https://github.com/m1ckyb/BYDPulse).
