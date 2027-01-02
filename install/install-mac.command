#!/bin/bash
# BYD Pulse / Nag Killer installer for Mac (and Linux). Double-click it, or run it in Terminal.
# Lets you choose whether to install BYD Pulse or Nag Killer, downloads Google's adb and the
# latest release from GitHub, finds the car on your Wi-Fi, installs the app and sets it up.
# Nothing is installed on your computer: everything it downloads goes in a "byd-app-install"
# folder next to this file, which you can delete afterwards.
#
#   BYD_APP=pulse|nagkiller             skip the prompt and pick the app
#   NAGKILLER_APK=/path/to/app.apk      install this APK file instead of downloading
#   NAGKILLER_IP=192.168.1.50           skip the search and use this address
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
WORK="$HERE/byd-app-install"
mkdir -p "$WORK"

note() { printf '\n%s\n' "$*"; }   # not "say": that is the Mac's talking command
die() { printf '\nSTOPPED: %s\n\n' "$*"; read -r -p "Press Enter to close." _; exit 1; }
ask() { local a; read -r -p "$1 " a; printf '%s' "$a"; }

echo "BYD Pulse / Nag Killer installer"
echo "================================"
echo "Before you start, in the car (parked, on the same Wi-Fi as this computer):"
echo "  Settings > System > Version. Tap the white words \"Factory reset\" 7 times"
echo "  (NOT the blue Reset button), turn the screen upright, and tap"
echo "  \"CONNECT USB TO ENABLE DEBUGGING MODE\". The README has this step in full."

# ---- 0. choose app: BYD Pulse or Nag Killer
CHOICE="${BYD_APP:-}"
if [ "$CHOICE" != pulse ] && [ "$CHOICE" != nagkiller ]; then
  echo
  echo "What would you like to install?"
  echo "  1  BYD Pulse (Split-Cockpit Launcher + Nag Killer core)"
  echo "  2  Nag Killer (leaner core app by @jasoisjaso)"
  case "$(ask "Type 1 or 2 and press Enter (Enter alone = 1):")" in
    2) CHOICE=nagkiller ;;
    *) CHOICE=pulse ;;
  esac
fi

if [ "$CHOICE" = nagkiller ]; then
  APP_NAME="Nag Killer"
  REPO="jasoisjaso/byd-nag-killer"
  PKG="au.jaso.naglab"
  ACT="au.jaso.naglab/.MainActivity"
  LISTENER="au.jaso.naglab/au.jaso.naglab.NagListener"
  APK_NAME="naglab.apk"
  BACKUP_PREFIX="naglab"
  WD_NAME="naglab_watchdog.sh"
else
  APP_NAME="BYD Pulse"
  REPO="BYDPulse/BYDPulse"
  PKG="au.m1ckyb.bydpulse"
  ACT="au.m1ckyb.bydpulse/au.jaso.naglab.MainActivity"
  LISTENER="au.m1ckyb.bydpulse/au.jaso.naglab.NagListener"
  APK_NAME="bydpulse.apk"
  BACKUP_PREFIX="bydpulse"
  WD_NAME=""
fi

# ---- 1. adb (Google's platform-tools)
case "$(uname -s)" in
  Darwin) OS=darwin ;;
  Linux)  OS=linux ;;
  *) die "This installer is for Mac and Linux. On Windows use install-windows.bat." ;;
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

# ---- 2. the app
APK="${NAGKILLER_APK:-}"
if [ -z "$APK" ] && [ -f "$HERE/$APK_NAME" ]; then APK="$HERE/$APK_NAME"; fi
if [ -z "$APK" ]; then
  APK="$WORK/$APK_NAME"
  note "Downloading the latest $APP_NAME..."
  curl -fL --progress-bar -o "$APK" "https://github.com/$REPO/releases/latest/download/$APK_NAME" \
    || die "Couldn't download $APP_NAME from GitHub."
fi
[ -s "$APK" ] || die "The app file is missing or empty: $APK"

WD=""
if [ -n "$WD_NAME" ]; then
  WD="$WORK/$WD_NAME"
  if [ -f "$HERE/$WD_NAME" ]; then WD="$HERE/$WD_NAME"
  else curl -fsL -o "$WD" "https://github.com/$REPO/releases/latest/download/$WD_NAME" || WD=""; fi
fi

# ---- 3. find the car: anything on this Wi-Fi answering on the debugging port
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

# ---- 4. connect, and wait for "Allow USB debugging?" on the car
note "The car's screen will ask \"Allow USB debugging?\". Tick \"Always allow\" and tap Allow."
echo "Already tapped Allow? Then just wait here."
"$ADB" disconnect "$SER" >/dev/null 2>&1
"$ADB" connect "$SER" >/dev/null 2>&1
TOLD=1
KICKED=0
for TRY in $(seq 1 60); do
  STATE="$("$ADB" -s "$SER" get-state 2>&1 | tr -d '\r')"
  [ "$STATE" = device ] && break
  if [ "$TOLD" = 0 ]; then
    note "Look at the car's screen: when it asks \"Allow USB debugging?\", tick \"Always allow\" and tap Allow."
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

# ---- 5. make sure it's a BYD screen before installing anything
if ! A shell pm list packages 2>/dev/null | grep -q -i "byd"; then
  MODEL="$(A shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
  echo "The device at $IP (\"$MODEL\") doesn't look like a BYD car screen."
  [ "$(ask "Install anyway? Type yes to go on:")" = yes ] || die "Nothing was installed."
fi

# ---- 6. install and set up
note "Installing $APP_NAME on the car..."
OUT="$(A install -r "$APK" 2>&1)"
case "$OUT" in *VERSION_DOWNGRADE*)
  SAVED=""
  for dir in "$HERE/byd-app-backup" "$HERE/nag-killer-backup"; do
    for f in "$dir"/${BACKUP_PREFIX}-*.apk; do
      [ -f "$f" ] || continue
      if [ -z "$SAVED" ] || [ "$f" -nt "$SAVED" ]; then SAVED="$f"; fi
    done
  done
  if [ -n "$SAVED" ]; then
    echo "The car had a newer version than the latest release. Putting that one back ($(basename "$SAVED"))..."
    OUT="$(A install -r "$SAVED" 2>&1)"
  fi ;;
esac
if ! printf '%s' "$OUT" | grep -q Success; then
  printf '%s\n' "$OUT" | tail -3
  case "$OUT" in
    *VERSION_DOWNGRADE*) die "The car has a newer version than this one, or the kept settings of one. To go back to this version, remove everything first: run uninstall-mac.command and pick remove everything. Then run this again." ;;
    *UPDATE_INCOMPATIBLE*|*SIGNATURES*) die "The car has a copy from a different source. Remove it first:  \"$ADB\" -s $SER uninstall $PKG  then run this again." ;;
    *) die "The install failed (the message is above)." ;;
  esac
fi
# lets the system bring the app back after the car shuts it down
A shell cmd notification allow_listener "$LISTENER" >/dev/null 2>&1 \
  || echo "Note: couldn't set the restart permission. The app will ask in the car."
# lets overlays / floating button / Live on the dash show over other apps
A shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1 \
  || echo "Note: couldn't set the overlay permission."
if [ "$CHOICE" = pulse ]; then
  # lets BYD Pulse ADB Rescue restore wireless ADB after head-unit reboots
  A shell pm grant "$PKG" android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 || true
fi
# background helper (for Nag Killer)
if [ -n "$WD" ] && [ -s "$WD" ]; then
  # shellcheck disable=SC2016
  DIR=$(A shell 'for d in /data/local/tmp /sdcard/Download/.naglab; do mkdir -p "$d" 2>/dev/null; if ( : > "$d/.naglab_w" ) 2>/dev/null; then rm -f "$d/.naglab_w"; echo "$d"; exit 0; fi; done; echo /data/local/tmp' | tr -d '\r')
  A push "$WD" "$DIR/naglab_watchdog.sh" >/dev/null 2>&1
  # shellcheck disable=SC2016
  A shell "D=$DIR; "'S=$D/naglab_watchdog.sh; chmod 755 $S; rm -f $D/naglab_watchdog.disabled;
    P=$(cat $D/naglab_watchdog.pid 2>/dev/null);
    if [ -n "$P" ] && kill -0 "$P" 2>/dev/null && grep -q naglab_watchdog /proc/$P/cmdline 2>/dev/null; then
      kill -- "-$P" 2>/dev/null || kill "$P" 2>/dev/null; fi;
    rm -f $D/naglab_watchdog.pid;
    case "$D" in /data/local/tmp) setsid nohup sh "$S" >/dev/null 2>&1 </dev/null & ;;
    *) setsid nohup sh -c "$(cat "$S")" "$S" >/dev/null 2>&1 </dev/null & ;; esac' >/dev/null 2>&1
fi
A shell am start -n "$ACT" >/dev/null 2>&1
VER="$(A shell dumpsys package "$PKG" 2>/dev/null | awk -F= '/versionName/ {print $2; exit}' | tr -d '\r')"

note "Done. $APP_NAME ${VER:-} is installed and open on the car's screen."
echo "Pick the nags you want kept off in the car. You don't need this computer again."
echo "You can delete the \"byd-app-install\" folder."
echo
read -r -p "Press Enter to close." _
