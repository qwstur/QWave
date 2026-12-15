#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

if [ ! -d "node_modules/electron" ] || [ ! -d "node_modules/music-metadata" ]; then
  npm install --no-audit --no-fund
fi

exec npm start
