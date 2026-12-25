#!/usr/bin/env bash
# Rebuild the README gallery in an isolated, headless single-player world.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p run-shots docs/screenshots
work=$(mktemp -d "$PWD/run-shots/gallery.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
mkdir -p "$work/config"
printf '%s\n' '_version = 6' '[client.advanced.autoUpdater]' 'enableAutoUpdater = false' >"$work/config/DistantHorizons.toml"
if [[ -f run/config/deep_space-common.toml ]]; then
    cp run/config/deep_space-common.toml "$work/config/"
fi
printf '%s\n' onboardAccessibility:false tutorialStep:none pauseOnLostFocus:false renderDistance:12 >"$work/options.txt"
timeout 10m xvfb-run -a -s '-screen 0 1280x720x24' ./gradlew "$@" runClient -PshotDir="$work"
shots=(dawn day sunset night low high earth space)
for shot in "${shots[@]}"; do
    test -s "$work/$shot.png" || { echo "Missing screenshot: $shot" >&2; exit 1; }
done
for shot in "${shots[@]}"; do
    mv "$work/$shot.png" "docs/screenshots/$shot.png"
done
