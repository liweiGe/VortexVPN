#!/usr/bin/env bash
set -euo pipefail

# Optional helper script to pre-bundle Loyalsoldier geosite.dat & geoip.dat into APK assets/
# Note: libv2ray.aar is resolved automatically by Gradle (settings.gradle.kts) and needs no manual download.
# Users can also download geosite.dat / geoip.dat directly inside the app (Settings -> Geo Rules).

ASSETS_DIR="app/src/main/assets"
mkdir -p "$ASSETS_DIR"

echo "Downloading geoip.dat..."
curl -fL "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geoip.dat" -o "$ASSETS_DIR/geoip.dat"

echo "Downloading geosite.dat..."
curl -fL "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geosite.dat" -o "$ASSETS_DIR/geosite.dat"

ls -lh "$ASSETS_DIR/geoip.dat" "$ASSETS_DIR/geosite.dat"
echo "Done! Geo routing databases are ready to be pre-bundled into the APK."
