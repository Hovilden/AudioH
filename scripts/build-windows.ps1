# Build and package the portable Windows ZIP. Run from the repository root:
#   powershell -ExecutionPolicy Bypass -File scripts/build-windows.ps1
$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $PSScriptRoot
Push-Location (Join-Path $Root "desktop-tauri")
try {
    cargo tauri build
    if ($LASTEXITCODE -ne 0) { throw "cargo tauri build failed" }
} finally {
    Pop-Location
}

& (Join-Path $PSScriptRoot "package-windows.ps1")
