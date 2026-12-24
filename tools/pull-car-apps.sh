#!/usr/bin/env bash
# Pull every installed APK (including split APKs) from a car head unit over ADB,
# then extract launcher icons and every raster image from them.
#
# Usage:
#   ./pull-car-apps.sh [--ip 192.168.1.38] [--out DIR] [--user-only|--system-only]
#                      [--list-only] [--no-images]
#
# The car must be awake, connected to the same network, and have wireless
# debugging enabled. The first connection may show an "Allow USB debugging?"
# prompt on the car screen.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ADB="${ADB:-adb}"
IP="${CAR_IP:-192.168.1.38}"
OUT=""
FILTER="all"          # all | user | system
LIST_ONLY=0
NO_IMAGES=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --ip) IP="$2"; shift 2 ;;
    --out) OUT="$2"; shift 2 ;;
    --user-only) FILTER="user"; shift ;;
    --system-only) FILTER="system"; shift ;;
    --list-only) LIST_ONLY=1; shift ;;
    --no-images) NO_IMAGES=1; shift ;;
    -h|--help)
      awk 'NR == 1 { next } /^#/ { sub(/^# ?/, ""); print; next } { exit }' "$0"
      exit 0 ;;
    *) echo "Unknown option: $1" >&2; exit 2 ;;
  esac
done

SERIAL="$IP:5555"
if [[ -z "$OUT" ]]; then
  OUT="$HOME/car-apps-$(date +%Y%m%d-%H%M%S)"
fi
APK_DIR="$OUT/apks"

say() { printf '%s\n' "$*" >&2; }

say "Connecting to $SERIAL ..."
"$ADB" connect "$SERIAL" >/dev/null 2>&1 || true

state=""
for _ in $(seq 1 20); do
  state="$("$ADB" -s "$SERIAL" get-state 2>/dev/null || true)"
  [[ "$state" == "device" ]] && break
  sleep 0.5
done

if [[ "$state" != "device" ]]; then
  say "Could not connect to $SERIAL (state: ${state:-offline})."
  "$ADB" devices -l >&2 || true
  cat >&2 <<'EOF'

Checklist:
  1. Car is powered on / awake (Wi-Fi turns off when parked).
  2. Wireless debugging is enabled on the head unit.
  3. Car and this machine are on the same Wi-Fi network.
  4. If the car shows "Allow USB debugging?", tick "Always allow" and tap Allow.
  5. Confirm the IP under Settings > Wi-Fi (it may no longer be 192.168.1.38).
EOF
  exit 1
fi

case "$FILTER" in
  user)   PM_ARGS=(-3) ;;
  system) PM_ARGS=(-s) ;;
  *)      PM_ARGS=() ;;
esac

say "Listing packages ..."
mapfile -t PACKAGE_LINES < <("$ADB" -s "$SERIAL" shell pm list packages -f "${PM_ARGS[@]}" | tr -d '\r')
if [[ ${#PACKAGE_LINES[@]} -eq 0 ]]; then
  say "No packages returned."
  exit 1
fi

mkdir -p "$APK_DIR"
printf 'package\ttype\tapk_paths\n' > "$OUT/packages.tsv"

total=0
pulled=0
failed=0
for line in "${PACKAGE_LINES[@]}"; do
  [[ "$line" == package:* ]] || continue
  # package:/data/app/.../base.apk=com.example
  body="${line#package:}"
  pkg="${body##*=}"
  [[ -n "$pkg" ]] || continue
  total=$((total + 1))

  if [[ "$pkg" == com.android.* || "$pkg" == android || "$pkg" == com.google.android.* ]]; then
    kind="aosp"
  else
    kind="app"
  fi

  if [[ "$LIST_ONLY" -eq 1 ]]; then
    printf '%s\t%s\t\n' "$pkg" "$kind"
    continue
  fi

  mapfile -t paths < <("$ADB" -s "$SERIAL" shell pm path "$pkg" | tr -d '\r' | sed -n 's/^package://p')
  if [[ ${#paths[@]} -eq 0 ]]; then
    say "  ! $pkg: no APK path"
    failed=$((failed + 1))
    continue
  fi

  pkg_dir="$APK_DIR/$pkg"
  mkdir -p "$pkg_dir"
  pulled_this=0
  for path in "${paths[@]}"; do
    [[ -n "$path" ]] || continue
    name="$(basename "$path")"
    dest="$pkg_dir/$name"
    if "$ADB" -s "$SERIAL" pull "$path" "$dest" >/dev/null 2>&1 && [[ -s "$dest" ]]; then
      pulled_this=$((pulled_this + 1))
    else
      # Fallback for paths that adb pull refuses; exec-out is binary-safe.
      if "$ADB" -s "$SERIAL" exec-out cat "$path" > "$dest" 2>/dev/null && [[ -s "$dest" ]]; then
        pulled_this=$((pulled_this + 1))
      else
        say "  ! $pkg: could not pull $path"
        rm -f "$dest"
      fi
    fi
  done

  if [[ "$pulled_this" -gt 0 ]]; then
    pulled=$((pulled + 1))
    printf '%s\t%s\t%s\n' "$pkg" "$kind" "$(printf '%s;' "${paths[@]}")" >> "$OUT/packages.tsv"
    say "  $pkg ($pulled_this APK$([[ $pulled_this -eq 1 ]] || echo s))"
  else
    failed=$((failed + 1))
  fi
done

if [[ "$LIST_ONLY" -eq 1 ]]; then
  say "Listed $total packages."
  exit 0
fi

say ""
say "Pulled $pulled/$total packages ($failed failed). APKs: $APK_DIR"

if [[ "$pulled" -eq 0 ]]; then
  say "Nothing pulled; skipping extraction."
  exit 1
fi

EXTRACT_ARGS=(--apks "$APK_DIR" --out "$OUT")
[[ "$NO_IMAGES" -eq 1 ]] && EXTRACT_ARGS+=(--no-images)
python3 "$SCRIPT_DIR/extract-apk-assets.py" "${EXTRACT_ARGS[@]}"

say ""
say "Open: $OUT/index.html"
say "Images: $OUT/images.html"
