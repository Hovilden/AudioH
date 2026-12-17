# Assemble the final dist/ folder and its SHA256SUMS.txt.
# Prerequisites: Windows Tauri release build and Android APK.
$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $PSScriptRoot
$Dist = Join-Path $Root "dist"
$Apk = Join-Path $Root "android\app\build\outputs\apk\debug\app-debug.apk"
$NsisDir = Join-Path $Root "desktop-tauri\src-tauri\target\release\bundle\nsis"

& (Join-Path $PSScriptRoot "package-windows.ps1")

if (-not (Test-Path $Apk)) {
    throw "Falta $Apk. Compila el APK con :app:assembleDebug."
}
$Setup = Get-ChildItem $NsisDir -Filter "*setup.exe" -File -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1
if (-not $Setup) {
    throw "Falta el instalador NSIS en $NsisDir. Ejecuta: cd desktop-tauri; cargo tauri build"
}

Copy-Item $Setup.FullName (Join-Path $Dist "AudioH-setup.exe") -Force
Copy-Item $Apk (Join-Path $Dist "AudioH-android-debug.apk") -Force
Copy-Item (Join-Path $Root "assets\icon-256.png") (Join-Path $Dist "AudioH-icon.png") -Force
Copy-Item (Join-Path $Root "SECURITY.md") (Join-Path $Dist "SECURITY.md") -Force
Copy-Item (Join-Path $Root "LICENSE") (Join-Path $Dist "LICENSE") -Force
Copy-Item (Join-Path $Root "THIRD_PARTY_NOTICES.md") (Join-Path $Dist "THIRD_PARTY_NOTICES.md") -Force
Copy-Item (Join-Path $Root "packaging\LEEME.txt") (Join-Path $Dist "LEEME.txt") -Force

$files = Get-ChildItem $Dist -File | Where-Object { $_.Name -ne "SHA256SUMS.txt" } | Sort-Object Name
$lines = foreach ($file in $files) {
    $hash = Get-FileHash $file.FullName -Algorithm SHA256
    "$($hash.Hash.ToLower())  $($file.Name)"
}
$lines | Set-Content -Encoding ASCII (Join-Path $Dist "SHA256SUMS.txt")

$files | Select-Object Name, Length | Format-Table -AutoSize
Write-Output "SHA256SUMS.txt written"
