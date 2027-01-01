#!/bin/sh
# Builds the development app for Android and installs it: scripts/android-dev-build.sh [adb serial]
# Without a serial it only builds; the app is then in ~/Library/Caches/condo-ride/android-build/android/app/build/outputs/apk/debug.
# Needed once, and again after a package with native code or app.json changes; screens reload through Metro as usual.
# The phone reaches this machine with: adb -s <serial> reverse tcp:8085 tcp:8085 (and 8095 for the API).
# ABI=armeabi-v7a for an old phone (adb shell getprop ro.product.cpu.abi).
set -eu
here=$(cd "$(dirname "$0")/.." && pwd)
copy=${ANDROID_BUILD_DIR:-$HOME/Library/Caches/condo-ride/android-build}
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export JAVA_HOME="${ANDROID_JAVA_HOME:-/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home}"
mkdir -p "$copy"
rsync -a --delete --exclude /ios --exclude /android --exclude /.expo "$here/" "$copy/"
cd "$copy"
# From app.json, every time, as in ios-dev-build.sh.
CI=1 node node_modules/.bin/expo prebuild --platform android --clean --no-install
cd android
./gradlew :app:assembleDebug -PreactNativeArchitectures="${ABI:-arm64-v8a}" --max-workers=3 --console=plain
[ $# -eq 0 ] || "$ANDROID_HOME/platform-tools/adb" -s "$1" install -r app/build/outputs/apk/debug/app-debug.apk
