#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_STUDIO_JBR="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
ANDROID_SDK="${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}"

export JAVA_HOME="${JAVA_HOME:-$ANDROID_STUDIO_JBR}"
export ANDROID_SDK_ROOT="$ANDROID_SDK"

cd "$ROOT_DIR"

GRADLE_ARGS=(assembleDebug)

if [[ "${EDGE_TAP_APPLICATION_ID_SUFFIX+x}" == "x" ]]; then
  GRADLE_ARGS+=("-PdonationsApplicationIdSuffix=${EDGE_TAP_APPLICATION_ID_SUFFIX}")
fi

if [[ "${EDGE_TAP_DEBUG_VERSION_NAME_SUFFIX+x}" == "x" ]]; then
  GRADLE_ARGS+=("-PdonationsDebugVersionNameSuffix=${EDGE_TAP_DEBUG_VERSION_NAME_SUFFIX}")
fi

./gradlew "${GRADLE_ARGS[@]}"
