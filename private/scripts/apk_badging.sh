#!/usr/bin/env bash
# Prints the identity of the debug APK (package, SDK levels, permissions, launcher activity) so two builds can be
# compared. Usage: private/scripts/apk_badging.sh [apk]. The default is androidApp's debug APK.
set -euo pipefail
cd "$(dirname "$0")/../.."
APK="${1:-androidApp/build/outputs/apk/debug/androidApp-debug.apk}"
AAPT="$(ls "$HOME"/Library/Android/sdk/build-tools/*/aapt2 | tail -1)"
"$AAPT" dump badging "$APK" | grep -E "^package|sdkVersion|targetSdk|uses-permission|launchable|application-label:" | sort
