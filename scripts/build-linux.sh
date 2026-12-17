#!/usr/bin/env bash
# Build the Linux Tauri app and copy its AppImage into dist/.
# Run on Linux (WebKitGTK is native and cannot be cross-compiled from Windows).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT/desktop-tauri"

if ! command -v cargo-tauri >/dev/null 2>&1 && ! cargo tauri --version >/dev/null 2>&1; then
  echo "Tauri CLI no encontrado. Instala con: cargo install tauri-cli --version \"^2\" --locked" >&2
  exit 1
fi

cargo tauri build --bundles appimage

mkdir -p "$ROOT/dist"
cp src-tauri/target/release/bundle/appimage/*.AppImage "$ROOT/dist/AudioH-x86_64.AppImage"
echo "Built $ROOT/dist/AudioH-x86_64.AppImage"
