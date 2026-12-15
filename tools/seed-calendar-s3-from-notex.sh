#!/usr/bin/env bash
# Copy live NoteX S3 prefs into Calendar's notex_s3, but point the prefix at NoteX's
# **tasks** subfolder (`<vault>/Tasks`, default `00 - Mobile/Tasks`) — not vault root.
# Secrets stay on-device (run-as → run-as). Local-only helper — do not commit secrets.
set -euo pipefail

ADB="${ADB:-$HOME/Library/Android/sdk/platform-tools/adb}"
SERIAL="${1:-${ANDROID_SERIAL:-}}"
NOTEX_PKG="${NOTEX_PKG:-app.notex}"
CAL_PKG="${CAL_PKG:-ru.laktapp.calendar}"
NOTEX_PREFS="${NOTEX_PREFS:-s3.xml}"
CAL_PREFS="${CAL_PREFS:-notex_s3.xml}"
# Calendar tasks folder relative to NoteX vault prefix (NoteX S3Paths.TASKS_DIR).
TASKS_SEGMENT="${TASKS_SEGMENT:-Tasks}"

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

# Rewrite vault prefix → tasks subfolder; drop verified fingerprint (prefix is in it).
python3 - "$tmp" "$TASKS_SEGMENT" <<'PY'
import re, sys
path, tasks = sys.argv[1], sys.argv[2]
text = open(path, encoding="utf-8").read()

def vault_prefix(raw: str) -> str:
    p = raw.strip().strip("/")
    parts = [x for x in p.replace("\\", "/").split("/") if x]
    if parts and parts[-1] == tasks:
        return "/".join(parts)
    if not parts:
        return tasks
    return "/".join(parts + [tasks])

m = re.search(r'<string name="prefix">(.*?)</string>', text, re.S)
if not m:
    sys.exit("NoteX prefs have no prefix field")
new_prefix = vault_prefix(m.group(1))
text = re.sub(
    r'<string name="prefix">.*?</string>',
    f'<string name="prefix">{new_prefix}</string>',
    text,
    count=1,
    flags=re.S,
)
# Force re-check after prefix change
text = re.sub(r'\s*<string name="verified">.*?</string>\s*', "\n    ", text, count=1, flags=re.S)
text = re.sub(r'\s*<long name="verifiedAt"[^/]*/>\s*', "\n    ", text, count=1)
open(path, "w", encoding="utf-8").write(text)
print(f"Calendar prefix → {new_prefix}")
PY

# Ensure Calendar data dir exists (debug package).
"$ADB" -s "$SERIAL" shell "run-as $CAL_PKG ls shared_prefs >/dev/null"

b64="$(base64 <"$tmp" | tr -d '\n')"
"$ADB" -s "$SERIAL" shell "run-as $CAL_PKG sh -c 'echo $b64 | base64 -d > shared_prefs/$CAL_PREFS'"

echo "Non-secret fields on Calendar:"
"$ADB" -s "$SERIAL" exec-out "run-as $CAL_PKG cat shared_prefs/$CAL_PREFS" \
  | grep -E 'name="(endpoint|bucket|prefix|mode|region|pathStyle|accessKey|verified|syncDeletions)"' \
  | sed -E 's/(name="accessKey">)[^<]+/\1***/; s/(name="verified">)[^<]+/\1***/'

"$ADB" -s "$SERIAL" shell "am force-stop $CAL_PKG"
echo "Seeded tasks folder. Force-stopped $CAL_PKG — reopen → Настройки → Проверить подключение."
