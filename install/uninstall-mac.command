#!/bin/bash
# BYD Pulse / Nag Killer remover for Mac (and Linux). Double-click it, or run it in Terminal.
# Lets you remove BYD Pulse (and its "Who's Driving?" dock shortcut), Nag Killer, or everything
# from the car — for example before a service or warranty visit. Can keep settings/trips in
# the car's storage, and saves backups to "byd-app-backup" next to this file first.
#
#   BYD_APP=pulse|nagkiller|all         skip the app prompt
#   NAGKILLER_IP=192.168.1.50           skip the search and use this address
#   NAGKILLER_REMOVE=keep|all           don't ask: keep settings/trips, or remove everything
set -u
PULSE_PKG="au.m1ckyb.bydpulse"
DOCK_PKG="au.m1ckyb.bydpulse.driver"
PIN_PKG="au.m1ckyb.bydpulse.dock"
NAG_PKG="au.jaso.naglab"
HERE="$(cd "$(dirname "$0")" && pwd)"
WORK="$HERE/byd-app-install"
SAVE="$HERE/byd-app-backup"
mkdir -p "$WORK"

note() { printf '\n%s\n' "$*"; }
die() { printf '\nSTOPPED: %s\n\n' "$*"; read -r -p "Press Enter to close." _; exit 1; }
ask() { local a; read -r -p "$1 " a; printf '%s' "$a"; }

echo "BYD Pulse / Nag Killer remover"
echo "=============================="
echo "Takes BYD Pulse, its dock shortcut, and/or Nag Killer off the car."
echo "Before you start, in the car (parked, on the same Wi-Fi as this computer), turn"
echo "debugging on the same way as for the install:"
echo "  Settings > System > Version. Tap the white words \"Factory reset\" 7 times"
echo "  (NOT the blue Reset button), turn the screen upright, and tap"
echo "  \"CONNECT USB TO ENABLE DEBUGGING MODE\"."

# ---- 1. adb (Google's platform-tools)
case "$(uname -s)" in
  Darwin) OS=darwin ;;
  Linux)  OS=linux ;;
  *) die "This is for Mac and Linux. On Windows use uninstall-windows.bat." ;;
esac
ADB="$(command -v adb || true)"
if [ -z "$ADB" ]; then
  ADB="$WORK/platform-tools/adb"
  if [ ! -x "$ADB" ]; then
    note "Downloading Google's adb tool..."
    curl -fL --progress-bar -o "$WORK/platform-tools.zip" \
      "https://dl.google.com/android/repository/platform-tools-latest-$OS.zip" \
      || die "Couldn't download adb. Check this computer's internet connection."
    (cd "$WORK" && unzip -q -o platform-tools.zip) || die "Couldn't unzip adb."
    xattr -dr com.apple.quarantine "$WORK/platform-tools" 2>/dev/null || true
  fi
fi
[ -x "$ADB" ] || die "adb is missing."

# ---- 2. find the car
if [ "$OS" = darwin ]; then probe() { nc -z -G 1 "$1" 5555 >/dev/null 2>&1; }
else probe() { nc -z -w 1 "$1" 5555 >/dev/null 2>&1; }; fi
find_cars() {
  local ip base i
  for ip in $(ifconfig 2>/dev/null | awk '/inet / && $2 !~ /^127\./ {print $2}'); do
    base="${ip%.*}"
    for i in $(seq 1 254); do
      ( probe "$base.$i" && echo "$base.$i" ) &
    done
    wait
  done | sort -u
}
IP="${NAGKILLER_IP:-}"
while [ -z "$IP" ]; do
  note "Looking for the car on your Wi-Fi (a few seconds)..."
  FOUND="$(find_cars)"
  N=$(printf '%s\n' "$FOUND" | grep -c . || true)
  if [ "$N" = 1 ]; then
    IP="$FOUND"; echo "Found it at $IP."
  elif [ "$N" -gt 1 ]; then
    echo "More than one device answered:"
    # shellcheck disable=SC2086
    printf '  %s\n' $FOUND
    IP="$(ask "Type the car's address (Settings > Wi-Fi > your network on the car):")"
  else
    echo "Didn't find the car. Check debugging is on and the car is on the same Wi-Fi as this computer."
    IP="$(ask "Press Enter to look again, or type the car's address (e.g. 192.168.1.50):")"
  fi
done
SER="$IP:5555"
probe "$IP" || die "Nothing is answering at $IP. Is debugging on in the car, and is it on this Wi-Fi?"

# ---- 3. connect
"$ADB" disconnect "$SER" >/dev/null 2>&1
"$ADB" connect "$SER" >/dev/null 2>&1
TOLD=0
KICKED=0
for TRY in $(seq 1 60); do
  STATE="$("$ADB" -s "$SER" get-state 2>&1 | tr -d '\r')"
  [ "$STATE" = device ] && break
  if [ "$TOLD" = 0 ]; then
    note "Look at the car's screen: if it asks \"Allow USB debugging?\", tick \"Always allow\" and tap Allow."
    TOLD=1
  fi
  case "$STATE" in
    *unauthorized*) ;;
    *) if [ "$TRY" -ge 8 ] && [ "$KICKED" = 0 ]; then "$ADB" kill-server >/dev/null 2>&1; KICKED=1; fi ;;
  esac
  sleep 2
  "$ADB" connect "$SER" >/dev/null 2>&1
done
[ "${STATE:-}" = device ] || die "The car didn't allow the connection. Run this again and tap Allow on the car's screen."
A() { "$ADB" -s "$SER" "$@" </dev/null; }

# ---- 4. detect installed apps
pkg_state() {
  local p="$1"
  if A shell pm list packages "$p" 2>/dev/null | tr -d '\r' | grep -q "^package:$p\$"; then echo app
  elif A shell pm list packages -u "$p" 2>/dev/null | tr -d '\r' | grep -q "^package:$p\$"; then echo kept
  else echo nothing; fi
}
pkg_ver() {
  A shell dumpsys package "$1" 2>/dev/null | awk -F= '/versionName/ {print $2; exit}' | tr -d '\r'
}

ST_PULSE="$(pkg_state "$PULSE_PKG")"
ST_DOCK="$(pkg_state "$DOCK_PKG")"
ST_NAG="$(pkg_state "$NAG_PKG")"

note "Detected on the car ($IP):"
echo "  BYD Pulse:                $ST_PULSE $([ "$ST_PULSE" = app ] && pkg_ver "$PULSE_PKG")"
echo "  Who's Driving? dock app:  $ST_DOCK $([ "$ST_DOCK" = app ] && pkg_ver "$DOCK_PKG")"
echo "  Nag Killer:               $ST_NAG $([ "$ST_NAG" = app ] && pkg_ver "$NAG_PKG")"

TARGET="${BYD_APP:-}"
if [ "$TARGET" != pulse ] && [ "$TARGET" != nagkiller ] && [ "$TARGET" != all ]; then
  DEF=3
  if [ "$ST_NAG" = nothing ] && [ "$ST_PULSE$ST_DOCK" != nothingnothing ]; then DEF=1
  elif [ "$ST_PULSE$ST_DOCK" = nothingnothing ] && [ "$ST_NAG" != nothing ]; then DEF=2; fi
  echo
  echo "What would you like to remove?"
  echo "  1  BYD Pulse (and its \"Who's Driving?\" dock app if installed)"
  echo "  2  Nag Killer"
  echo "  3  Everything (BYD Pulse, dock app, and Nag Killer)"
  ANS="$(ask "Type 1, 2, or 3 and press Enter (Enter alone = $DEF):")"
  case "${ANS:-$DEF}" in
    1) TARGET=pulse ;;
    2) TARGET=nagkiller ;;
    *) TARGET=all ;;
  esac
fi

MODE="${NAGKILLER_REMOVE:-}"
if [ "$MODE" != keep ] && [ "$MODE" != all ]; then
  echo
  echo "How should settings and trips be handled?"
  echo "  1  Take the app(s) off, but keep settings, trips and battery test in the car's storage."
  echo "     Nothing runs or shows on the home screen, and everything returns on reinstall."
  echo "  2  Remove everything completely (dealer / warranty prep — clears all app data)."
  case "$(ask "Type 1 or 2 and press Enter (Enter alone = 1):")" in
    2) MODE=all ;;
    *) MODE=keep ;;
  esac
fi

remove_main_app() {
  local NAME="$1" PKG="$2" REPO="$3" APK_NAME="$4" PREFIX="$5" WD_BASE="$6" WD_DIR="$7"
  local HAVE VER SAVED GOT_TRIPS ON_CAR OUT APK LEFT PROBLEM KEPT
  HAVE="$(pkg_state "$PKG")"
  VER=""
  if [ "$HAVE" = app ]; then
    VER="$(pkg_ver "$PKG")"
    mkdir -p "$SAVE"
    note "Backing up $NAME ${VER:-} before removal..."
    SAVED=""
    GOT_TRIPS=no
    ON_CAR="$(A shell pm path "$PKG" 2>/dev/null | tr -d '\r' | sed -n 's/^package://p' | head -1)"
    if [ -n "$ON_CAR" ] && A pull "$ON_CAR" "$SAVE/${PREFIX}-${VER:-car}.apk" >/dev/null 2>&1 \
        && [ -s "$SAVE/${PREFIX}-${VER:-car}.apk" ]; then
      SAVED="the app (${PREFIX}-${VER:-car}.apk)"
    else
      rm -f "$SAVE/${PREFIX}-${VER:-car}.apk"
    fi
    rm -rf "$SAVE/.pull"
    if A pull "/sdcard/Android/data/$PKG/files" "$SAVE/.pull" >/dev/null 2>&1; then
      [ -d "$SAVE/.pull/files" ] && mv "$SAVE"/.pull/files/* "$SAVE/.pull/" 2>/dev/null
      mkdir -p "$SAVE/$PREFIX"
      for f in "$SAVE"/.pull/*; do
        [ -f "$f" ] || continue
        case "$(basename "$f")" in update.apk) continue ;; esac
        mv -f "$f" "$SAVE/$PREFIX/" && SAVED="${SAVED:+$SAVED, }$(basename "$f")"
        [ "$(basename "$f")" = trips.csv ] && GOT_TRIPS=yes
      done
    fi
    rm -rf "$SAVE/.pull"
    if [ -n "$SAVED" ]; then echo "Saved in \"byd-app-backup\": $SAVED"
    else echo "Nothing could be copied (the car didn't let this computer read the files)."; fi
    if [ "$MODE" = all ] && [ "$GOT_TRIPS" = no ] && [ -z "${NAGKILLER_REMOVE:-}" ]; then
      echo "Trip log for $NAME couldn't be copied. Removing everything deletes its trips for good."
      [ "$(ask "Type yes to remove $NAME completely anyway:")" = yes ] || { echo "Skipped $NAME."; return 0; }
    fi
  fi

  if [ "$HAVE" = app ] || { [ "$HAVE" = kept ] && [ "$MODE" = all ]; }; then
    note "Removing $NAME from the car..."
    if [ "$MODE" = keep ]; then OUT="$(A shell pm uninstall -k "$PKG" 2>&1)"
    else OUT="$(A shell pm uninstall "$PKG" 2>&1)"; fi
    if [ "$MODE" = all ] && [ "$HAVE" = kept ] && ! printf '%s' "$OUT" | grep -q Success; then
      APK=""
      for f in "$SAVE"/${PREFIX}-*.apk; do
        [ -f "$f" ] || continue
        if [ -z "$APK" ] || [ "$f" -nt "$APK" ]; then APK="$f"; fi
      done
      if [ -z "$APK" ]; then
        APK="$WORK/$APK_NAME"
        curl -fsL -o "$APK" "https://github.com/$REPO/releases/latest/download/$APK_NAME" || APK=""
      fi
      if [ -n "$APK" ] && A install -r "$APK" 2>&1 | grep -q Success; then
        OUT="$(A shell pm uninstall "$PKG" 2>&1)"
      fi
    fi
    if ! printf '%s' "$OUT" | grep -q Success; then
      printf '%s\n' "$OUT" | tail -3
      echo "Warning: couldn't uninstall $NAME ($PKG)."
    fi
  else
    note "$NAME isn't installed. Cleaning up any leftover helper files..."
  fi

  # Stop watchdog and clean helper files
  A shell "for d in /data/local/tmp $WD_DIR; do [ -d \$d ] || continue; touch \$d/${WD_BASE}.disabled; p=\$(tr -cd 0-9 < \$d/${WD_BASE}.pid); case x\$p in x) ;; *) grep -q ${WD_BASE} /proc/\$p/cmdline && { kill -- -\$p || kill \$p; } ;; esac; done 2>/dev/null" >/dev/null 2>&1
  for _ in 1 2 3 4 5 6; do
    [ -z "$(A shell "pgrep -f '[${WD_BASE:0:1}]${WD_BASE:1}'" 2>/dev/null | tr -d '\r' | grep -E '^[0-9]+$')" ] && break
    sleep 2
  done
  A shell "pkill -f '[${WD_BASE:0:1}]${WD_BASE:1}'" >/dev/null 2>&1
  A shell "rm -f /data/local/tmp/${PREFIX}*; rm -rf $WD_DIR" >/dev/null 2>&1
  if [ "$MODE" = all ]; then
    A shell "rm -rf /sdcard/Android/data/$PKG" >/dev/null 2>&1
  fi

  PROBLEM=""
  [ "$(pkg_state "$PKG")" = app ] && PROBLEM="the app is still installed"
  [ -n "$(A shell "pgrep -f '[${WD_BASE:0:1}]${WD_BASE:1}'" 2>/dev/null | tr -d '\r' | grep -E '^[0-9]+$')" ] && PROBLEM="${PROBLEM:+$PROBLEM; }background helper still running"
  if [ -n "$PROBLEM" ]; then
    echo "Warning ($NAME): $PROBLEM"
  else
    echo "$NAME removed cleanly."
  fi
}

remove_dock_app() {
  local ST
  ST="$(pkg_state "$DOCK_PKG")"
  if [ "$ST" = app ] || [ "$ST" = kept ]; then
    note "Removing \"Who's Driving?\" dock shortcut ($DOCK_PKG)..."
    A shell pm uninstall "$DOCK_PKG" >/dev/null 2>&1 || true
    if [ "$(pkg_state "$DOCK_PKG")" = nothing ]; then
      echo "Dock shortcut removed cleanly."
    else
      echo "Warning: couldn't remove dock shortcut ($DOCK_PKG)."
    fi
  fi
}

remove_pin_app() {
  local ST
  ST="$(pkg_state "$PIN_PKG")"
  if [ "$ST" = app ] || [ "$ST" = kept ]; then
    note "Removing \"Pulse Pin\" dock shortcut ($PIN_PKG)..."
    A shell pm uninstall "$PIN_PKG" >/dev/null 2>&1 || true
    if [ "$(pkg_state "$PIN_PKG")" = nothing ]; then
      echo "Pulse Pin removed cleanly."
    else
      echo "Warning: couldn't remove Pulse Pin ($PIN_PKG)."
    fi
  fi
}

if [ "$TARGET" = pulse ] || [ "$TARGET" = all ]; then
  remove_dock_app
  remove_pin_app
  remove_main_app "BYD Pulse" "$PULSE_PKG" "BYDPulse/BYDPulse" "bydpulse.apk" "bydpulse" "bydpulse_watchdog" "/sdcard/Download/.bydpulse"
fi

if [ "$TARGET" = nagkiller ] || [ "$TARGET" = all ]; then
  remove_main_app "Nag Killer" "$NAG_PKG" "jasoisjaso/byd-nag-killer" "naglab.apk" "naglab" "naglab_watchdog" "/sdcard/Download/.naglab"
fi

note "Done."
echo "The car switches its own alerts back on the next time it's started. Debugging turns itself"
echo "off once the car has been parked a while."
[ -d "$SAVE" ] && echo "Keep the \"byd-app-backup\" folder. You can delete \"byd-app-install\"."
echo
read -r -p "Press Enter to close." _
