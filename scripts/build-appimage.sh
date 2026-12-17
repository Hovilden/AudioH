#!/usr/bin/env bash
# Compatibility wrapper: the Tauri AppImage is built by build-linux.sh.
set -euo pipefail
exec "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/build-linux.sh"
