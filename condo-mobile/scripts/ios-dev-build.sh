#!/bin/sh
# Builds the development app and installs it on a simulator: scripts/ios-dev-build.sh <simulator udid>
# Needed once, and again after a package with native code or app.json changes; screens reload through Metro as usual.
# It builds in a copy outside this folder: iCloud marks files on a synced Desktop, and Apple's code signing refuses those.
set -eu
[ $# -eq 1 ] || { echo "Usage: $0 <simulator udid> (xcrun simctl list devices)" >&2; exit 2; }
here=$(cd "$(dirname "$0")/.." && pwd)
copy=${IOS_BUILD_DIR:-$HOME/Library/Caches/condo-ride/ios-build}
mkdir -p "$copy"
rsync -a --delete --exclude /ios --exclude /android --exclude /.expo --exclude .DerivedData "$here/" "$copy/"
cd "$copy"
# From app.json, every time: run:ios keeps an existing project, and with it the old icon, permissions and plugins.
CI=1 node node_modules/.bin/expo prebuild --platform ios --clean --no-install
exec node node_modules/.bin/expo run:ios --device "$1" --no-bundler
