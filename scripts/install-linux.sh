#!/usr/bin/env bash
# Install AudioH for the current user without root.
# Run from inside the extracted tarball: ./install.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BIN_DIR="${HOME}/.local/bin"
APP_DIR="${HOME}/.local/share/applications"
ICON_DIR="${HOME}/.local/share/icons/hicolor/256x256/apps"

mkdir -p "$BIN_DIR" "$APP_DIR" "$ICON_DIR"
install -m 755 "$HERE/audioh" "$BIN_DIR/audioh"
install -m 644 "$HERE/audioh.png" "$ICON_DIR/audioh.png"
sed "s|^Exec=.*|Exec=\"${BIN_DIR}/audioh\"|" "$HERE/audioh.desktop" > "$APP_DIR/audioh.desktop"

if command -v update-desktop-database >/dev/null 2>&1; then
  update-desktop-database "$APP_DIR" >/dev/null 2>&1 || true
fi

echo "AudioH instalado:"
echo "  binario:  $BIN_DIR/audioh"
echo "  menú:     $APP_DIR/audioh.desktop"
if [ -r /etc/ufw/ufw.conf ] && grep -q '^ENABLED=yes' /etc/ufw/ufw.conf &&
   { [ ! -r /etc/ufw/user.rules ] || ! grep -qE -- '-p udp.*--dport 12345.*-j ACCEPT' /etc/ufw/user.rules; }; then
  echo
  echo "Aviso: UFW está activo y no permite UDP 12345 (AudioH)."
  echo "Si el teléfono no encuentra el PC, ejecuta:"
  echo "  sudo ufw allow 12345/udp comment 'AudioH'"
fi
echo
echo "Asegúrate de que ~/.local/bin está en tu PATH."
