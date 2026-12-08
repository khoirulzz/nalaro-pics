#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
if [[ -x ./gradlew ]]; then runner=./gradlew; elif command -v gradle >/dev/null; then runner=gradle; else echo 'Missing Gradle 8.9. Install Gradle or open the project in Android Studio and generate the wrapper.' >&2; exit 127; fi
if [[ -z "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}" && ! -f local.properties ]]; then echo 'Android SDK not configured. Install SDK Platform 35 and set ANDROID_HOME or local.properties.' >&2; exit 127; fi
"$runner" --no-daemon :app:assembleDebug
ls -lh app/build/outputs/apk/debug/app-debug.apk
