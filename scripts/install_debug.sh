#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_SDK="${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}"
ADB="$ANDROID_SDK/platform-tools/adb"
APK="$ROOT_DIR/app/build/outputs/apk/debug/app-debug.apk"
SERIAL="${1:-}"

if [[ ! -x "$ADB" ]]; then
  echo "adb not found at $ADB" >&2
  exit 1
fi

if [[ ! -f "$APK" ]]; then
  echo "APK not found at $APK. Run scripts/build_debug.sh first." >&2
  exit 1
fi

if [[ -n "$SERIAL" ]]; then
  "$ADB" -s "$SERIAL" install -r "$APK"
else
  "$ADB" install -r "$APK"
fi

