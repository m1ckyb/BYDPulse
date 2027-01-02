<img src="app/res/mipmap-xxxhdpi/ic_launcher.png" width="96" align="right" alt="BYD Pulse">

# BYD Pulse — A No-Frills Home Launcher & Cockpit Hub for BYD DiLink 5

**BYD Pulse** (`au.m1ckyb.bydpulse`) is a **no-frills, driver-first home launcher** and in-car automation hub for BYD DiLink 5 head units.

> [!WARNING]
> **Vehicle Compatibility — User Beware**: BYD Pulse has **only been tested on an Australian 2025 BYD Sealion 7** (DiLink 5, Android 11). It should work on other Sealion 7 models and regions, though minor differences may exist. **For any other BYD model, use at your own risk** — some controls or telemetry may not match or respond as expected. If you try it on another car, please attach an **About → Car Report** to an issue!

> [!CAUTION]
> **Deprecation & Transition Notice — February 2027**: Starting with the **first release in February 2027**, BYD Pulse will complete one clean transition:
> 1. **Legacy stock-launcher overlays removed**: All overlays inherited from Nag Killer (floating Quick Button, Floating Driver Button, Mini Window, and stock-launcher overlay widgets) will be removed. The only stock-home overlay kept is BYD Pulse's optional minimal **Stock Home Shortcut Button** (a small draggable "BYD Pulse" pill shown *only* on BYD's stock home screen).
> 2. **Classic UI removed**: The legacy **Classic UI (Nag Killer layout)** switch will be removed, making Cockpit Hub the sole UI.
> 3. **Internal package decouple (`au.jaso.naglab` → `au.m1ckyb.bydpulse`)**: All saved settings, trips, and driver profiles are preserved, **but** users who pinned BYD Pulse to BYD's stock bottom dock will need to **re-pin the icon once** after installing the February 2027 release, and users without local ADB enabled may need to re-enable Notification Access once (ADB users and Default Home auto-heal automatically).

> [!NOTE]
> **Design Philosophy — No Extra Beeps, Bongs or "Nudges"** (re: [byd-nag-killer#109](https://github.com/jasoisjaso/byd-nag-killer/issues/109)): Nag Killer was created to **stop unnecessary distractions and cabin noise** in the car — not to re-introduce new ones. BYD Pulse will **not** add extra chimes, beeps, bongs, or "car ahead is moving" audio nudges to replace the alerts it silences.
>
> **Full Documentation & Feature Guide**: [https://pulse.m1ckyb.com](https://pulse.m1ckyb.com)

### What it does
BYD's stock homescreen leaves a lot to be desired — too many taps to reach everyday controls, wasted screen space, and almost no live driving data at a glance. **BYD Pulse** replaces it with a single, clean, high-contrast dark cockpit screen that puts the things you actually use front and centre:
- **Glanceable live car status**: Battery SoC %, live charging kW/ETA, BYD dash range alongside your **real-world range** calculated from your own trips, live power/regen meter, 4-wheel tyre pressures (TPMS), cabin/outside temps, and live PM2.5 air quality.
- **One-tap everyday controls**: Seat cooling/heating & 3-level steering wheel heat, **Quick Controls** modal (A/C, defrost, 50W wireless charger & screen brightness), sunshade slider, context-aware Park-only controls (windows, tailgate, drive mode, mirrors, Towing Mode, Away Mode) that automatically swap to driving controls (Adaptive Lights, Hill Descent Control) once you shift out of Park, plus a customizable app dock and unified Android Auto / MediaSession / FM & DAB Radio player.
- **Live Average Speed Zone Tracker (NSW, ACT & VIC)**: Tunnel-safe point-to-point average speed HUD (37 built-in corridors / 73 directional zones across NSW regional highways, Sydney tunnels, ACT & Victoria) that floats over Waze / Android Auto / CarPlay with live average km/h, remaining distance, and target speed to stay under the limit.
- **Everything from [Nag Killer](https://github.com/jasoisjaso/byd-nag-killer) built in**: Automatic nag silencing on startup, 2-driver profiles, start-up seat/wheel/sunshade/regen/drive-mode automation, Live Monitor & instrument cluster dash dials, floating Mini Window, trip & charging logs, and battery health calibration.

### How it does it
- **Zero root & zero `/system` changes**: BYD Pulse is a standard Android app. It never flashes, codes, or modifies the car's firmware or ECUs.
- **Direct native DiLink 5 AIDL**: Instead of screen-scraping or slow cloud round-trips, it binds directly to BYD's built-in `CarAdapterService` AIDL interfaces (`ICarBodyService`, `ISettingService`, `IHvacAdapterService`, `ICarAssistAdapterService`, etc.) for instant local reads and writes.
- **Firmware-safe dynamic lookups**: BYD shifts Binder command numbers between firmware updates, so Pulse reads the car's own `ts-framework.jar` at startup (`Codes` / `DexConsts`) to look up every command by name rather than hardcoding numbers.
- **Strict in-car safety rules**: Every write is read back from the car and verified; anything that moves hardware (windows, tailgate Open/Close, mirrors, seats) or changes how the car drives (drive mode, regen) is locked to Park + stationary (`Seats.mayMove`), while Tailgate **Stop** always works in any gear; safety systems are never switched off unless explicitly enabled and confirmed by the driver.
- **Local ADB only where Android requires it**: Optional quality-of-life features that Android restricts (restoring BYD Pulse as Default Home after DiLink reboots, keeping Wi-Fi on with CarPlay/Android Auto, restoring ADB after reboots, and in-car OTA installs) run cleanly over the head unit's own local ADB loopback (`127.0.0.1:5555`).

<p align="center">
  <img src="img/pulse-launcher.png" width="100%" alt="BYD Pulse Home Launcher">
  <br>
  <em>BYD Pulse Cyber-Obsidian Home Launcher with glowing top-down Sealion 7 wireframe, live TPMS, dynamic seats & floating glass dock</em>
</p>

---

## Highlights & Exclusive Features

### 1. Split-Cockpit Custom Home Launcher
Designed for BYD's 1920×1080 landscape screen (with automatic portrait support on rotating screens) in a Cyber-Obsidian dark automotive theme:
- **Top Status Bar**: Live clock/date (**24-hour time** by default, toggleable to 12-hour in Pulse Hub), **Away Mode** (Park-only), **Towing Mode** (Park-only), interactive **Drive Mode** pill (`Normal / Eco / Sport / Snow`, Park-only), **Regen** toggle (`Standard / High`), **12V** battery health, outside temperature, and **Driver Profile** switcher.
- **Hero Telemetry, Real-World Range & Live PM2.5**:
  - Live SoC %, battery bar (or live charging banner with kW & ETA while plugged in), BYD dash range alongside your calculated **Real-World Range** (`434 km (~370 km)`), recent `kWh/100km` efficiency, `100%` full-charge estimate, speed/parked indicator, bidirectional power/regen meter, and top-down car 4-wheel TPMS (PSI).
  - **Climate & Quick Controls Tile**: Shows cabin L/R setpoints plus live **PM2.5 Air Quality** (`PM2.5 In X · Out Y`). Tap to open the **Quick Controls** modal.
- **Quick Controls Modal**:
  - One-tap toggles for **A/C On/Off**, **Front Defrost**, **Rear Defrost**, **Recirculate / Fresh Air**, **Fan Speed (`1–7`)**, **Airflow Direction** (`Face`, `F+Ft`, `Foot`, `Ft+D`, `Defrost`), the **50W Wireless Phone Charger Pad (`ON / OFF`)**, and **Centre Screen Brightness (`5%–100%`)** — plus a shortcut to BYD's full A/C screen.
- **Unified Multi-Source Media & BYD Radio Widget**:
  - Binds directly to BYD's `AndroidAutoService` (`car.permission.ANDROIDAUTO_APP`) for live **Android Auto** track title, artist, album art, and Play/Pause/Prev/Next controls.
  - Cycles through all active Android `MediaSession`s (Spotify, YouTube Music, Amazon Music, Bluetooth Audio, etc.) and connects to BYD's native `BydLocalMedia` (`MusicWidgetProvider` + `ProtocolService`) for **FM / AM / DAB Radio** display and controls.
- **Dynamic Seat Controls (RHD / AUDM)**: Automatically switches between **Seat Ventilation** (when warm) and **Seat Heating + 3-Level Steering Wheel Heat** (when cold), with Passenger on the left and Driver on the right, plus a header chip to flip modes manually anytime.
- **Context-Aware Dynamic Body & Driving Controls** *(strictly aligned with `CONTRIBUTING.md`)*:
  - **Sunshade**: 0–100% slider (5% steps, synced with live telemetry) + dynamic **`Open → Stop → Close`** tile.
  - **In Park**:
    - **Windows** *(Park-only + read-back)*: **Tap** to vent all 4 (`10%`) or close all (`0%`); **Hold** to open all 4 fully (`100%`).
    - **Tailgate** *(Park-only Open/Close + read-back)*: Single **`Open → Stop → Close`** tile synced with live luggage door state; Open/Close are locked out whenever not in Park, while **Stop** is always allowed in any gear.
  - **While Driving**: Windows & Tailgate automatically lock out and swap into **Adaptive Lights (Auto High Beam)** (with full standby/active state detection) and **Hill Descent Control (HDC)** toggles, while Park-only top-bar controls (`Away`, `Tow`, `Drive Mode`) automatically dim.
- **Session-Only Towing Mode**:
  - Park-only confirmation dialog that switches off **Rear Cross-Traffic Alert & Brake (RCTA / RCTB)** so the car doesn't false-brake in Reverse with a trailer or bike rack attached.
  - Includes an optional **"Also disable all Parking Sensors"** checkbox (automatically mutes BYD's reversing radar 600 ms after shifting into Reverse). Always resets back to normal when the car turns off.
- **Fullscreen Away Mode (with Drive/Reverse Auto-Exit)**:
  - Park-only high-contrast display showing live cabin A/C setpoint, Battery SoC %, outside temp, and a customizable saved message while pausing media via `AUDIOFOCUS_GAIN_TRANSIENT` and resuming cleanly on exit.
  - Automatically exits (and restores audio) within ~1 s the moment the car shifts into **Drive** or **Reverse**.
- **Customizable App Dock & Drawer**: 6 pinnable dock slots (long-press any slot to assign an app) + searchable full-screen App Drawer + optional **"Who's Driving?"** shortcut.
- **Survives DiLink Reboots**: Optional **Keep as Default Home on reboot** automatically re-applies BYD Pulse as the default Home launcher via local ADB (`cmd package set-home-activity`).

<p align="center">
  <img src="img/pulse-cockpit.png" width="100%" alt="BYD Pulse Interactive Cockpit Hub">
  <br>
  <em>BYD Pulse Cockpit Hub — interactive top-down Sealion 7 schematic with glowing seat/mirror/tailgate controls, quick modes & floating bottom dock</em>
</p>

---

### 2. Live Monitor, Dash Dials & Floating Mini Window
Real-time driving gauges (powered by Nag Killer Live):
- **Full-Screen Live Dials**: Live speed dial, bidirectional Power / Regen arc (`kW` or `PS`), AWD indicator, live 4-wheel TPMS, top speed / peak power / peak regen figures, and **This drive** vs **By mode** energy breakdown.
- **Live on the Dash (Per-Driver)**: Performance-overhauled instrument cluster overlay (cached static layers, time-based easing, shared power read, frame stats in Car Report), linked to each driver profile so switching drivers automatically turns Live on the dash ON or OFF. Automatically sets BYD's instrument cluster navigation display to `Full` (with 30 s read-back confirmation), restores your previous setting when switched off, and includes an optional *"Open BYD navigation at start"* toggle (off by default).
- **Battery Preheating on the Dash**: Displays an amber **"Battery warming"** indicator while the car preheats its battery before fast charging and turns white (**"Battery ready"**) for 2 minutes when done.
- **Floating Mini Window**: Compact draggable overlay showing key live figures with adjustable transparency, "Home screen only" mode, automatic viewport clamping on screen rotation, and automatic hiding whenever you pull down BYD's top control panel (Wi-Fi / Bluetooth / brightness).

<p align="center">
  <img src="img/preview-live-screen.png" width="100%" alt="BYD Pulse Live Monitor Gauges">
  <br>
  <em>Full-screen Live Monitor with Speed, Power/Regen dials, AWD/TPMS readout, and drive energy breakdown</em>
</p>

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
- **Driver Profiles**: Supports 2 drivers with per-driver seat/wheel/mode preferences, configurable startup picker timeout (`10 / 20 / 30 / 60 s`), and a dedicated **"Who's Driving?"** dock shortcut.
- **Auto Front/Rear Seats & Steering Wheel**: Off / Fan Low / Fan High / Heat Low / Heat High / **Auto** (by outside temperature), plus 3-level heated steering wheel and rear seat heaters where fitted.
- **Dynamic Seatbelt / Occupancy Guard**: Optional **"Only when buckled"** toggle — skips empty passenger/rear seats at start, turns them **ON** when someone buckles in, and turns them **OFF** when they unbuckle.
- **Sunshade Auto-Open & Open at Start**: Automatically opens the electric sunshade to your chosen `%` on startup (or below a temperature threshold), plus automatic single or side-by-side split-screen app launch and up to **two per-driver background apps** on startup.

<p align="center">
  <img src="img/pulse-nags.png" width="49%" alt="Start-up Nag Silencing">
  <img src="img/pulse-drivers.png" width="49%" alt="Start-up Comfort & Driver Profiles">
  <br>
  <em>Start-up nag silencing (left) and multi-driver start-up comfort profiles (right)</em>
</p>

---

### 5. Trips, Charging, Battery Health & Car Report
- **Trip Log**: Mirrors the car's own trip counters with zero GPS drain; tracks km, duration, kWh, `kWh/100km`, SoC delta, driver profile badges, 24h/12h timestamps, week/month/year charts, petrol savings, and CSV export (`trips.csv`).
- **Charging Tracker**: Detects AC vs DC sessions, live kW and time-to-full while plugged in, monthly kWh/cost totals, and distance driven since last charge.
- **Battery Health**: Guided 10% → 100% AC calibration test against nominal pack capacity (`82.56 kWh` / `91.3 kWh`) with printable Wi-Fi owner's battery report.
- **Car Report & Tester Diagnostics**: One-tap full AIDL readout (command numbers, seat/HVAC/battery probes, Live dash frame stats, event & crash logs) with optional daily tester report.

<p align="center">
  <img src="img/pulse-trips-summary.png" width="32%" alt="Trips Summary & FBT">
  <img src="img/pulse-trips-log.png" width="32%" alt="Trip Log & Totals">
  <img src="img/pulse-charging.png" width="32%" alt="Charging & Solar Tracker">
  <br>
  <em>Trips Summary & FBT (left), Trip Log & Totals (center), and Charging Tracker (right)</em>
</p>

---

### 6. Pulse Hub: System, ADB Rescue, Local Backup & OTA
Available in **System**:
- **Custom Home Launcher & 24-Hour Time**: Toggle default-home persistence, switch between 24-hour (default) and 12-hour time across the app, choose dynamic Launcher Accent, switch between *Launcher + Nag Killer* and *Launcher Only* mode, or re-run the First-Start Setup Wizard.
- **ADB Rescue & Keep Wi-Fi ON**: Integrates [BYD-ADB-Unlock](https://github.com/DottoreTozzi/BYD-ADB-Unlock) (MIT) to restore both standard (`adb_enabled`) and wireless ADB after reboots, plus **Keep Wi-Fi ON with CarPlay / Android Auto** via local ADB.
- **Local Backup & Restore**: Saves all settings, dock pins, driver profiles, and trip/battery history locally (`bydpulse-backup.json`) for easy restore after reinstalls, plus full service-visit settings backup/restore (`SettingsBackup`).
- **In-Car OTA Updates**: Automatically checks [GitHub Releases](https://github.com/BYDPulse/BYDPulse/releases) and installs updates seamlessly via local ADB.

<p align="center">
  <img src="img/pulse-hub-system.png" width="100%" alt="BYD Pulse Hub — System Tab">
  <br>
  <em>Pulse Hub → System tab showing Custom Home Launcher, Steering-Wheel Key Mapping, Backup, and ADB Rescue</em>
</p>

---

### 7. Live Average Speed Zone Tracker (NSW, ACT & VIC)
Built-in point-to-point (average speed) camera tracker designed to work seamlessly even when GPS drops out inside motorway tunnels:

> [!NOTE]
> While NSW currently only enforces **light vehicles** on 2 regional corridors (**Pacific Hwy: Kew ↔ Lake Innes** and **Hume Hwy: Gundagai ↔ Coolac**) plus Sydney motorway tunnels, **all known NSW average speed camera corridors are included and shown in the app** for testing and to be ready as the NSW Government expands light-vehicle enforcement in the near future.

- **37 Built-In Corridors (73 Directional Zones)** sourced from OpenStreetMap & Transport for NSW / Victoria data:
  - **NSW Regional Highways:** Pacific Hwy/Mwy (Nabiac ↔ Kiwarrak, Kew ↔ Lake Innes, Lake Innes ↔ Telegraph Point, Telegraph Point ↔ Kempsey, Ballina ↔ Wardell), Hume Hwy (Gundagai ↔ Coolac, Coolac ↔ Bowning, Goulburn ↔ Marulan), Picton Rd (Wilton ↔ Cataract), Great Western Hwy (Victoria Pass, Mt Victoria ↔ Hartley, Hartley ↔ Marrangaroo, Marrangaroo ↔ Raglan), New England Hwy (Aberdeen ↔ Muswellbrook ↔ Singleton ↔ Belford), Oxley Hwy (Gunnedah ↔ Somerton ↔ Tamworth), Monaro Hwy (Bredbo ↔ Cooma), Mitchell Hwy (Molong ↔ Cundumbul), Newell Hwy (Eumungerie ↔ Gilgandra, West Wyalong ↔ Forbes), Gwydir Hwy (Inverell ↔ Glen Innes), Golden Hwy (Merriwa ↔ Sandy Hollow), and Federal Hwy (Goulburn → Collector, southbound).
  - **Sydney Motorway Tunnels:** NorthConnex, M4 East, M5 East, M8, and M4–M8 Link (80 km/h).
  - **ACT:** Hindmarsh Drive (`Yamba Dr ↔ Dalrymple St`, 80 km/h, all vehicles).
  - **Victoria:** Hume Freeway (`Craigieburn ↔ Donnybrook ↔ Wallan ↔ Wandong ↔ Broadford`) and Peninsula Link (`Frankston ↔ Baxter ↔ Mt Martha`), all vehicles.
- **Tunnel-Safe Hybrid Tracking**: Detects zone entry/exit via GPS (with ±65° heading verification so opposite-direction gantries never false-trigger), then integrates distance from the car's native speed and odometer so tracking stays accurate through long tunnels.
- **Floating HUD Overlay & Home Banner**: Draggable overlay floats over Waze, Google Maps, Android Auto, or CarPlay with an Australian speed-limit sign, colour-coded status (**Green** safe / **Amber** within 2 km/h / **Red** over), live average km/h, remaining km progress bar, **`Hold ≤ X km/h`** target speed to finish under the limit, and a 1-tap `✕` dismiss button.
- **Controls & Park-Safe Demo**: Enable/disable or run a live **`Test Overlay`** simulation anytime in **Controls → Automations & Phone**.
- **Missing an Average Speed Camera Zone?** Add it to [OpenStreetMap](https://www.openstreetmap.org) (as a `type=enforcement`, `enforcement=average_speed` relation with `maxspeed` and `from`/`to` gantry nodes) and let us know on the issue tracker so it can be added to the next release!

---

### 8. Per-Driver Bluetooth Favourite Contacts & 1-Tap Quick Call
One-tap Bluetooth calling built right into the Cockpit Launcher and Pulse Hub, with separate favourite lists for **Driver 1** and **Driver 2**:

> [!NOTE]
> **Testing Status**: Verified on an AU Sealion 7 with **1 phone available**. Multi-driver / 2nd-phone switching uses BYD's per-MAC Bluetooth phonebook column (`Drivers.phoneMac`), but 2nd-driver phone reliability has not yet been car-tested — feedback with a 2nd phone is welcome!

- **How It Works**:
  - **Per-Driver Storage**: Driver 1 and Driver 2 each keep their own independent list of up to **12 favourites** stored locally in BYD Pulse. Switching drivers automatically switches your Quick Call grid (and with **Start-up → Phone** enabled, Bluetooth HFP switches to that driver's phone too).
  - **Native BYD DiLink 5 BT Phonebook**: Reads BYD's built-in Bluetooth phonebook provider (`content://com.android.bluetooth/contactprovider`, matching the active driver's paired phone MAC when available), automatically splits multi-number contacts (`numberandnumber`, `,`, `;`, `|`, `/`) into separate selectable rows, and falls back to BYD's recent call log, Android `ContactsContract`, or manual **Name + Number** entry.
  - **1-Tap HFP Calling**: Places calls directly via `ACTION_CALL` when `CALL_PHONE` is granted (includes a 1-tap **Grant via ADB** button), with automatic fallback to `ACTION_DIAL`.
- **Three Ways to Call**:
  1. **Launcher Dock**: Long-press any dock slot to pin **`Fav Contacts`** (opens your Quick Call grid) or pin a specific person (**`Call <Name>`**) for 1-tap direct dialling right from the dock.
  2. **Home Tiles**: Assign **`Fav Call`** (Quick Call grid) or **`Direct Call: <Name>`** to any of the 6 Home Tiles (works both in Park and while Driving).
  3. **Controls → Automations & Phone**: Dedicated **Favourite Contacts (Per Driver)** card with **Quick Call…** and **Manage Favourites…**.

<p align="center">
  <img src="img/fav-contacts-home.png" width="49%" alt="Launcher Home with Fav Contacts & Direct Call">
  <img src="img/fav-contacts-quick-call.png" width="49%" alt="Quick Call Driver 1 Grid">
  <br>
  <em>Launcher Home with Direct-Call Tile &amp; Dock shortcuts (left) and 1-tap Quick Call sheet (right)</em>
</p>

<p align="center">
  <img src="img/fav-contacts-manage.png" width="32%" alt="Manage Favourites">
  <img src="img/fav-contacts-phonebook.png" width="32%" alt="Pick from Bluetooth Phonebook">
  <img src="img/fav-contacts-controls.png" width="32%" alt="Controls -> Automations & Phone">
  <br>
  <em>Manage Favourites (left), Pick from BT Phonebook with multi-number split (center), and Controls → Phone (right)</em>
</p>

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

- **Launcher / BYD Pulse features or enhancements**: Open an issue on the [BYD Pulse issue tracker](https://github.com/BYDPulse/BYDPulse/issues).
- **Core Nag Killer features** (nag silencing, driver profiles, start-up comfort, trips, charging, battery health, etc.): The best place to ask or report is the [byd-nag-killer issue tracker](https://github.com/jasoisjaso/byd-nag-killer/issues).

---

## Support BYD Pulse & Nag Killer

BYD Pulse is 100% free and open source — built in my spare time on an Australian 2025 BYD Sealion 7. If it makes your daily drive a little better, you can shout me a coffee:

👉 **[Buy me a coffee (BYD Pulse)](https://buymeacoffee.com/m1ckyb)**

Also consider supporting **Nag Killer** ([jasoisjaso/byd-nag-killer](https://github.com/jasoisjaso/byd-nag-killer)), which BYD Pulse builds on top of:

👉 **[Shout @jasoisjaso (byd-nag-killer) a coffee](https://github.com/jasoisjaso/byd-nag-killer#shout-me-a-coffee)**

---

## Credits & License
- Built on the foundation of [jasoisjaso/byd-nag-killer](https://github.com/jasoisjaso/byd-nag-killer).
- Community testing, feedback & EU LHD verification by [@syonius](https://github.com/syonius) (CarPlay Now Playing & LHD) and [@obewil](https://github.com/obewil) (German localization, 2-driver phone switching, Favourites & stock-dock feedback).
- Automatic HUD brightness, full HUD controls, Safe Self-Test, and CarPlay / Android Auto switching inspired by [chrisfriday/build-your-profiles](https://github.com/chrisfriday/build-your-profiles) (MIT).
- ADB boot persistence inspired by [DottoreTozzi/BYD-ADB-Unlock](https://github.com/DottoreTozzi/BYD-ADB-Unlock) (MIT).
- Average speed camera corridor data sourced from [OpenStreetMap](https://www.openstreetmap.org) contributors (ODbL).
- Maintained by [@m1ckyb](https://github.com/BYDPulse/BYDPulse).
