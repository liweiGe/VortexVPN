# Optional PowerShell helper script to pre-bundle Loyalsoldier geosite.dat & geoip.dat into APK assets/
# Note: libv2ray.aar is resolved automatically by Gradle (settings.gradle.kts) and needs no manual download.
# Users can also download geosite.dat / geoip.dat directly inside the app (Settings -> Geo Rules).

$ErrorActionPreference = "Stop"
$AssetsDir = "app/src/main/assets"
New-Item -ItemType Directory -Force -Path $AssetsDir | Out-Null

Write-Host "Downloading geoip.dat..."
Invoke-WebRequest -Uri "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geoip.dat" -OutFile "$AssetsDir/geoip.dat"

Write-Host "Downloading geosite.dat..."
Invoke-WebRequest -Uri "https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geosite.dat" -OutFile "$AssetsDir/geosite.dat"

Get-Item "$AssetsDir/geoip.dat", "$AssetsDir/geosite.dat" | Format-Table Name, Length
Write-Host "Done! Geo routing databases are ready to be pre-bundled into the APK."
