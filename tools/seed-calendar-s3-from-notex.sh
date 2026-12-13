#!/usr/bin/env bash
# Copy live NoteX S3 prefs (NAS MinIO / 00 - Mobile) into Calendar's notex_s3 prefs.
# Secrets stay on-device (run-as → run-as). Local-only helper — do not commit secrets.
set -euo pipefail

ADB="${ADB:-$HOME/Library/Android/sdk/platform-tools/adb}"
SERIAL="${1:-${ANDROID_SERIAL:-}}"
NOTEX_PKG="${NOTEX_PKG:-app.notex}"
CAL_PKG="${CAL_PKG:-ru.laktapp.calendar}"
NOTEX_PREFS="${NOTEX_PREFS:-s3.xml}"
CAL_PREFS="${CAL_PREFS:-notex_s3.xml}"

if [[ -z "$SERIAL" ]]; then
  SERIAL="$("$ADB" devices | awk 'NR>1 && $2=="device" && $1 !~ /^emulator/{print $1; exit}')"
fi
if [[ -z "$SERIAL" ]]; then
  echo "No USB phone device found (emulators skipped). Pass serial as \$1." >&2
  exit 1
fi

echo "Device: $SERIAL"
echo "Source: $NOTEX_PKG/shared_prefs/$NOTEX_PREFS → $CAL_PKG/shared_prefs/$CAL_PREFS"

tmp="$(mktemp)"
trap 'rm -f "$tmp"' EXIT

"$ADB" -s "$SERIAL" exec-out "run-as $NOTEX_PKG cat shared_prefs/$NOTEX_PREFS" >"$tmp"
if ! grep -q 'name="endpoint"' "$tmp"; then
  echo "NoteX S3 prefs missing or empty on device." >&2
  exit 1
fi

# Ensure Calendar data dir exists (debug package).
"$ADB" -s "$SERIAL" shell "run-as $CAL_PKG ls shared_prefs >/dev/null"

b64="$(base64 <"$tmp" | tr -d '\n')"
"$ADB" -s "$SERIAL" shell "run-as $CAL_PKG sh -c 'echo $b64 | base64 -d > shared_prefs/$CAL_PREFS'"

echo "Non-secret fields on Calendar:"
"$ADB" -s "$SERIAL" exec-out "run-as $CAL_PKG cat shared_prefs/$CAL_PREFS" \
  | grep -E 'name="(endpoint|bucket|prefix|mode|region|pathStyle|accessKey|verified|syncDeletions)"' \
  | sed -E 's/(name="accessKey">)[^<]+/\1***/; s/(name="verified">)[^<]+/\1***/'

"$ADB" -s "$SERIAL" shell "am force-stop $CAL_PKG"
echo "Seeded. Force-stopped $CAL_PKG — reopen Calendar → Настройки → Синхронизация S3."
