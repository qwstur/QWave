#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT_DIR="$(dirname "$SCRIPT_DIR")"
PKG_NAME="qwave"
PKG_VERSION="1.0.0"
ARCH="amd64"
DEB_FILE="${OUT_DIR}/${PKG_NAME}_${PKG_VERSION}_${ARCH}.deb"
STAGE_DIR="/tmp/${PKG_NAME}-deb-stage"

echo "==> Checking JavaScript syntax..."
for f in \
  "$SCRIPT_DIR/src/main/main.js" \
  "$SCRIPT_DIR/src/main/preload.js" \
  "$SCRIPT_DIR/src/main/store.js" \
  "$SCRIPT_DIR/src/main/localScanner.js" \
  "$SCRIPT_DIR/src/main/streamingEngine.js" \
  "$SCRIPT_DIR/src/main/ytInnerTube.js" \
  "$SCRIPT_DIR/src/main/youtubeBypass.js" \
  "$SCRIPT_DIR/src/main/netClient.js" \
  "$SCRIPT_DIR/src/main/discordRpc.js" \
  "$SCRIPT_DIR/src/main/lyricsEngine.js" \
  "$SCRIPT_DIR/src/main/playlistImporter.js"; do
  node --check "$f"
done

echo "==> Installing Electron and dependencies..."
if [ ! -d "$SCRIPT_DIR/node_modules/electron/dist" ] || [ ! -d "$SCRIPT_DIR/node_modules/music-metadata" ]; then
  (cd "$SCRIPT_DIR" && npm install --no-audit --no-fund)
fi

echo "==> Staging Debian package filesystem..."
rm -rf "$STAGE_DIR"
mkdir -p \
  "$STAGE_DIR/DEBIAN" \
  "$STAGE_DIR/opt/$PKG_NAME" \
  "$STAGE_DIR/usr/bin" \
  "$STAGE_DIR/usr/share/applications" \
  "$STAGE_DIR/usr/share/icons/hicolor/512x512/apps" \
  "$STAGE_DIR/usr/share/icons/hicolor/128x128/apps"

# 1. Copy Electron runtime binary distribution into /opt/qwsturs-music
cp -a "$SCRIPT_DIR/node_modules/electron/dist/." "$STAGE_DIR/opt/$PKG_NAME/"
mv "$STAGE_DIR/opt/$PKG_NAME/electron" "$STAGE_DIR/opt/$PKG_NAME/$PKG_NAME"
rm -f "$STAGE_DIR/opt/$PKG_NAME/resources/default_app.asar"

# 2. Copy our application source, assets, and production node_modules (music-metadata)
APP_DST="$STAGE_DIR/opt/$PKG_NAME/resources/app"
mkdir -p "$APP_DST"
cp "$SCRIPT_DIR/package.json" "$APP_DST/"
cp -a "$SCRIPT_DIR/src" "$APP_DST/"
cp -a "$SCRIPT_DIR/assets" "$APP_DST/"

# Install ONLY production dependencies cleanly inside resources/app
(cd "$APP_DST" && npm install --omit=dev --no-audit --no-fund --ignore-scripts)

# 3. Install launcher wrapper in /usr/bin/qwave
cat > "$STAGE_DIR/usr/bin/$PKG_NAME" << 'EOF'
#!/usr/bin/env bash
EXTRA_FLAGS="--enable-features=HardwareMediaKeyHandling,MediaSessionService"
# Auto-fallback if Ubuntu 24.04 AppArmor restricts unprivileged user namespaces
if [ ! -u "/opt/qwave/chrome-sandbox" ]; then
  EXTRA_FLAGS="$EXTRA_FLAGS --no-sandbox"
fi
exec /opt/qwave/qwave $EXTRA_FLAGS "$@"
EOF
chmod 0755 "$STAGE_DIR/usr/bin/$PKG_NAME"

# 4. Install icons
cp "$SCRIPT_DIR/assets/icon.png" "$STAGE_DIR/usr/share/icons/hicolor/512x512/apps/$PKG_NAME.png"
cp "$SCRIPT_DIR/assets/icon-128.png" "$STAGE_DIR/usr/share/icons/hicolor/128x128/apps/$PKG_NAME.png"

# 5. Desktop menu entry
cat > "$STAGE_DIR/usr/share/applications/$PKG_NAME.desktop" << 'EOF'
[Desktop Entry]
Type=Application
Name=QWave
GenericName=Музыкальный плеер
Comment=Быстрый десктопный музыкальный клиент с Яндекс Музыкой, локальными MP3/FLAC, текстами и эквалайзером
Exec=/usr/bin/qwave %U
Icon=qwave
Terminal=false
Categories=AudioVideo;Audio;Player;Music;
Keywords=music;audio;player;yandex;flac;mp3;lyrics;equalizer;qwave;
MimeType=audio/mpeg;audio/flac;audio/ogg;audio/mp4;audio/wav;audio/aac;
StartupNotify=true
StartupWMClass=QWave
EOF
chmod 0644 "$STAGE_DIR/usr/share/applications/$PKG_NAME.desktop"

# 6. Debian control & lifecycle scripts
INSTALLED_SIZE=$(du -sk "$STAGE_DIR/opt" "$STAGE_DIR/usr" | awk '{s+=$1} END {print s}')

cat > "$STAGE_DIR/DEBIAN/control" << EOF
Package: ${PKG_NAME}
Version: ${PKG_VERSION}
Section: sound
Priority: optional
Architecture: ${ARCH}
Installed-Size: ${INSTALLED_SIZE}
Depends: libgtk-3-0, libnotify4, libnss3, libxss1, libxtst6, xdg-utils, libatspi2.0-0, libuuid1, libsecret-1-0, libasound2 | libasound2t64
Maintainer: qwstur <qwstur@users.noreply.github.com>
Description: QWave — десктопный музыкальный клиент для Linux
 Полноценный музыкальный клиент QWave на базе Electron:
 онлайн-стриминг (Яндекс Музыка, Hitmo, YouTube Music, SoundCloud, Saavn, Audius),
 мгновенное офлайн-воспроизведение и локальные папки MP3/FLAC/OGG,
 5-полосный эквалайзер, плавный кроссфейд, синхронизированные тексты песен,
 системный трей, медиа-клавиши MPRIS2, уведомления и автозапуск.
EOF

cat > "$STAGE_DIR/DEBIAN/postinst" << 'EOF'
#!/bin/sh
set -e
if [ -f /opt/qwave/chrome-sandbox ]; then
  chown root:root /opt/qwave/chrome-sandbox || true
  chmod 4755 /opt/qwave/chrome-sandbox || true
fi
if command -v update-desktop-database >/dev/null 2>&1; then
  update-desktop-database -q /usr/share/applications || true
fi
if command -v gtk-update-icon-cache >/dev/null 2>&1; then
  gtk-update-icon-cache -q -t -f /usr/share/icons/hicolor || true
fi
exit 0
EOF
chmod 0755 "$STAGE_DIR/DEBIAN/postinst"

cat > "$STAGE_DIR/DEBIAN/postrm" << 'EOF'
#!/bin/sh
set -e
if command -v update-desktop-database >/dev/null 2>&1; then
  update-desktop-database -q /usr/share/applications || true
fi
if command -v gtk-update-icon-cache >/dev/null 2>&1; then
  gtk-update-icon-cache -q -t -f /usr/share/icons/hicolor || true
fi
exit 0
EOF
chmod 0755 "$STAGE_DIR/DEBIAN/postrm"

echo "==> Building .deb package with dpkg-deb..."
rm -f "$DEB_FILE"
dpkg-deb --root-owner-group --build -Zgzip "$STAGE_DIR" "$DEB_FILE"

echo "==> Cleaning up staging directory..."
rm -rf "$STAGE_DIR"

echo "==> Done! Package info:"
dpkg-deb --info "$DEB_FILE"
ls -lh "$DEB_FILE"
