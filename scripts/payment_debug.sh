#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_SDK="${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}"
ADB="$ANDROID_SDK/platform-tools/adb"
SERIAL="${2:-0821081987}"
MODE="${1:-capture}"
LOG_DIR="$ROOT_DIR/debug_logs"
PACKAGE_APP="uk.edge.donations.debug"
PACKAGE_POSITIVE="com.eft.positive"
PACKAGE_P2PE="com.eft.eftp2pe"
FILTER_PATTERN='EdgeDonations|PositiveCoordinator|PositiveTransactionReceiver|PositiveTxnReceiver|PaymentBridge|PaymentRecovery|PaxPositivePaymentService|uk\.edge\.tap|com\.eft\.positive|com\.eft\.positivesvc|com\.eft\.eftp2pe|TRANSACTION|ActSplash|ActTransaction|ActIdle|Host Approved|Transaction Approved|Transaction Finished|GetCard|payment not ready|sale interrupted|pax sale interrupted'

if [[ ! -x "$ADB" ]]; then
  echo "adb not found at $ADB" >&2
  exit 1
fi

require_device() {
  "$ADB" -s "$SERIAL" get-state >/dev/null 2>&1 || {
    echo "Device $SERIAL is not available to adb." >&2
    exit 1
  }
}

prepare_logs() {
  require_device
  "$ADB" -s "$SERIAL" logcat -c
  echo "Cleared log buffers on $SERIAL."
  echo "Run one payment attempt, then use:"
  echo "  scripts/payment_debug.sh capture $SERIAL"
}

capture_logs() {
  require_device

  mkdir -p "$LOG_DIR"

  local timestamp
  timestamp="$(date +"%Y%m%d-%H%M%S")"
  local base="$LOG_DIR/payment-debug-$timestamp"

  "$ADB" -s "$SERIAL" shell date >"$base-device-info.txt"
  {
    "$ADB" -s "$SERIAL" shell getprop ro.build.version.release
    "$ADB" -s "$SERIAL" shell getprop persist.sys.timezone
    "$ADB" -s "$SERIAL" shell getprop ro.product.model
  } >>"$base-device-info.txt"

  "$ADB" -s "$SERIAL" shell dumpsys activity activities >"$base-activities.txt"
  "$ADB" -s "$SERIAL" shell dumpsys package "$PACKAGE_APP" >"$base-package-edge-tap.txt"
  "$ADB" -s "$SERIAL" shell dumpsys package "$PACKAGE_POSITIVE" >"$base-package-positive.txt"
  "$ADB" -s "$SERIAL" shell dumpsys package "$PACKAGE_P2PE" >"$base-package-p2pe.txt"

  "$ADB" -s "$SERIAL" logcat -d -b crash -v threadtime >"$base-crash.txt"
  "$ADB" -s "$SERIAL" logcat -d -v threadtime >"$base-full.txt"
  rg -n "$FILTER_PATTERN" "$base-full.txt" >"$base-filtered.txt" || true

  echo "Saved debug bundle:"
  echo "  $base-full.txt"
  echo "  $base-filtered.txt"
  echo "  $base-crash.txt"
}

case "$MODE" in
  prepare)
    prepare_logs
    ;;
  capture)
    capture_logs
    ;;
  *)
    echo "Usage: scripts/payment_debug.sh [prepare|capture] [adb-serial]" >&2
    exit 1
    ;;
esac
