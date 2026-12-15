#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

if ! command -v node >/dev/null 2>&1 || ! command -v npm >/dev/null 2>&1; then
  echo "Устанавливаем Node.js и npm..."
  sudo apt-get update && sudo apt-get install -y nodejs npm
fi

echo "==> Собираем .deb пакет QWave..."
bash "$SCRIPT_DIR/build-deb.sh"

DEB_PATH="$(dirname "$SCRIPT_DIR")/qwave_1.0.0_amd64.deb"
echo "==> Устанавливаем $DEB_PATH..."
sudo apt-get install -y "$DEB_PATH"

echo ""
echo "Готово! Запускайте QWave из меню приложений или командой: qwave"
