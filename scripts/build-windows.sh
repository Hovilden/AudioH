#!/usr/bin/env bash
# Build the Windows portable ZIP. Run from the repository root on Windows.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT/desktop"

cargo build --release

DIST="$ROOT/dist"
NAME="AudioH-windows-x64"
rm -rf "$DIST/$NAME"
mkdir -p "$DIST/$NAME"
cp target/release/audioh.exe "$DIST/$NAME/AudioH.exe"
cp "$ROOT/README.md" "$DIST/$NAME/README.md"
cp "$ROOT/LICENSE" "$DIST/$NAME/LICENSE"
cp "$ROOT/assets/icon-256.png" "$DIST/$NAME/icon.png"

cd "$DIST"
if command -v 7z >/dev/null 2>&1; then
  7z a -tzip "$NAME.zip" "$NAME" >/dev/null
else
  powershell.exe -NoProfile -Command "Compress-Archive -Path '$NAME' -DestinationPath '$NAME.zip' -Force"
fi
rm -rf "$NAME"
echo "Built $DIST/$NAME.zip"
