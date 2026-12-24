# BYD Pulse `v2026.12.3` Remaining In-Car Tests (Sealion 7)

*All previous tests passed! Only these 2 new items remain before cutting the full `v2026.12.3` release on Gitea & GitHub.*

---

## 1. Towing Mode Pill (Disable Rear Parking Sensors + Optional RCTA/RCTB)
- [ ] In Park, tap the new **`Tow`** pill in the Launcher top bar:
  - [ ] Confirm the confirmation dialog appears (with opt-in checkbox for Rear Cross-Traffic Alert & Brake).
  - [ ] Tap **Turn On** → confirm pill turns amber **`Tow: ON`** and toast reports `rear radar=Off` (read back after 1 s).
  - [ ] Shift to `R` near an obstacle / trailer → confirm rear parking sensors are silent.
  - [ ] Shift back to `P`, tap **`Tow: ON`** → confirm pill returns to `Tow` and toast reports `rear radar=On`.
- [ ] Confirm `Tow` pill dims in `D` (or stays visible amber if Towing Mode is active) and blocks toggling while driving.

---

## 2. Driving Mode Tile Swap: Adaptive Lights & Hill Control
- [ ] Shift out of `P` into `D` → confirm the **Windows** and **Tailgate** tiles automatically swap to **Adaptive** (headlamp icon) and **Hill Ctrl** (downhill icon).
- [ ] Tap **Adaptive** while driving → confirm Adaptive High Beam toggles ON/OFF and reads back cleanly (`logcat`: `pulse: adaptive lights -> ...`).
- [ ] Tap **Hill Ctrl** while driving → confirm Hill Descent Control toggles ON/OFF and reads back cleanly (`logcat`: `pulse: hill control -> ...`).
- [ ] Shift back to `P` → confirm both tiles swap cleanly back to **Windows** and **Tailgate**.

---

## 3. BYD Media / Android Auto Deduplication Polish
- [ ] While Android Auto is playing a song, cycle to **BYD Radio** in the media widget → confirm it shows **`BYD Radio` / `Tap to open FM / DAB Radio`** instead of duplicating the Android Auto track title.

---

## 4. Cut Full `v2026.12.3` Release (Once Above Passes)
- [ ] Run full Docker unit test suite (`PulseFeaturesTest`, `HelperScriptTest`, `WatchdogTest`, `LiveTest`).
- [ ] Bump `AndroidManifest.xml` to `2026.12.3`, publish on private Gitea as `antigravity-bot` (pruning `v2026.12.3-exp*`), audit `public` + `classes.dex` (zero private/WSS refs), and publish on GitHub.
