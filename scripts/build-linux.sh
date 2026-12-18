#!/usr/bin/env bash
# Build the Linux Tauri app and package the AppImage + user installer tarball into dist/.
# Run on Linux (WebKitGTK is native and cannot be cross-compiled from Windows).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT/desktop-tauri"

if ! command -v cargo-tauri >/dev/null 2>&1 && ! cargo tauri --version >/dev/null 2>&1; then
  echo "Tauri CLI no encontrado. Instala con: cargo install tauri-cli --version \"^2\" --locked" >&2
  exit 1
fi

cargo tauri build --bundles appimage

BIN="$ROOT/desktop-tauri/src-tauri/target/release/audioh"
BUNDLE_DIR="$ROOT/desktop-tauri/src-tauri/target/release/bundle/appimage"
DIST="$ROOT/dist"
STAGE="$DIST/AudioH-linux-x64"

mkdir -p "$DIST"
install -m 755 "$BUNDLE_DIR"/*.AppImage "$DIST/AudioH-x86_64.AppImage"

rm -rf "$STAGE"
mkdir -p "$STAGE"
install -m 755 "$BIN" "$STAGE/audioh"
install -m 644 "$ROOT/assets/icon-256.png" "$STAGE/audioh.png"
install -m 644 "$ROOT/packaging/audioh.desktop" "$STAGE/audioh.desktop"
install -m 755 "$ROOT/scripts/install-linux.sh" "$STAGE/install.sh"
install -m 644 "$ROOT/LICENSE" "$ROOT/SECURITY.md" "$ROOT/THIRD_PARTY_NOTICES.md" "$STAGE/"
install -m 644 "$ROOT/desktop-tauri/src/assets/Uiverse-Loader-MIT.txt" "$STAGE/UIVERSE-LOADER-MIT.txt"
install -m 644 "$ROOT/desktop-tauri/src/assets/Manrope-OFL.txt" "$STAGE/MANROPE-OFL.txt"
install -m 644 "$ROOT/desktop-tauri/src-tauri/third_party/opus/COPYRIGHT" "$STAGE/OPUS-COPYRIGHT"

tar -C "$DIST" -czf "$DIST/AudioH-linux-x64.tar.gz" "AudioH-linux-x64"
rm -rf "$STAGE"

echo "Built $DIST/AudioH-x86_64.AppImage"
echo "Built $DIST/AudioH-linux-x64.tar.gz"
