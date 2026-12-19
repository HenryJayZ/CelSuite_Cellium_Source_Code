#!/usr/bin/env bash
# Build a Linux x86_64 AppImage from Nuitka's standalone output.
# Usage: bash tools/build_linux_appimage.sh [--build]
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$HERE/.." && pwd)"
DIST_DIR="$PROJECT_DIR/dist"
OUT_PATH="${1:-$DIST_DIR/CelSuite_Cellium-Linux-x86_64.AppImage}"

if [[ "${1:-}" == "--build" ]]; then
  OUT_PATH="$DIST_DIR/CelSuite_Cellium-Linux-x86_64.AppImage"
  python3 "$PROJECT_DIR/build_nuitka.py" --run=standalone
fi

# Find the Nuitka standalone dist directory (contains the launcher binary).
DIST_ROOT=""
for d in "$DIST_DIR"/*.dist; do
  if [[ -d "$d" ]] && find "$d" -maxdepth 1 -type f -perm -u+x | grep -q .; then
    DIST_ROOT="$d"
    break
  fi
done
if [[ -z "$DIST_ROOT" ]]; then
  echo "No Nuitka standalone .dist folder found in $DIST_DIR" >&2
  exit 1
fi
BIN_PATH="$(find "$DIST_ROOT" -maxdepth 1 -type f -perm -u+x | head -n 1)"
if [[ -z "$BIN_PATH" ]]; then
  echo "No executable found in $DIST_ROOT" >&2
  exit 1
fi
BIN_NAME="$(basename "$BIN_PATH")"

WORK="$(mktemp -d /tmp/cellium-appimage.XXXXXX)"
APPDIR="$WORK/Cellium.AppDir"
mkdir -p "$APPDIR/usr/bin" "$APPDIR/usr/share/icons/hicolor/512x512/apps"
cp -a "$DIST_ROOT"/. "$APPDIR/usr/bin/"

# Icon: prefer the repo icon.png, otherwise convert icon.webp.
ICON_SRC=""
for cand in "$PROJECT_DIR/../icon.png" "$PROJECT_DIR/icon.png" "$PROJECT_DIR/cellium/assets/icon.webp"; do
  if [[ -f "$cand" ]]; then ICON_SRC="$cand"; break; fi
done
if [[ -z "$ICON_SRC" ]]; then
  echo "No icon found for AppImage" >&2
  exit 1
fi
python3 - "$ICON_SRC" "$APPDIR/cellium.png" <<'PY'
import sys
from PIL import Image
src, dst = sys.argv[1], sys.argv[2]
im = Image.open(src).convert("RGBA")
side = max(im.size)
canvas = Image.new("RGBA", (side, side), (0, 0, 0, 0))
canvas.alpha_composite(im, ((side - im.width)//2, (side - im.height)//2))
canvas = canvas.resize((512, 512), Image.Resampling.LANCZOS)
canvas.save(dst, "PNG")
PY
cp "$APPDIR/cellium.png" "$APPDIR/.DirIcon"
cp "$APPDIR/cellium.png" "$APPDIR/usr/share/icons/hicolor/512x512/apps/cellium.png"

cat > "$APPDIR/AppRun" <<'SH'
#!/bin/sh
HERE="$(dirname "$(readlink -f "$0")")"
export PATH="$HERE/usr/bin:$PATH"
exec "$HERE/usr/bin/__BIN_NAME__" "$@"
SH
sed -i "s/__BIN_NAME__/${BIN_NAME}/g" "$APPDIR/AppRun"
chmod +x "$APPDIR/AppRun"

cat > "$APPDIR/cellium.desktop" <<'EOF'
[Desktop Entry]
Type=Application
Name=CelSuite Cellium
Comment=Offline Local LLM Studio, Desktop Voice Companion & Multi-Model Orchestrator
Exec=__BIN_NAME__
Icon=cellium
Terminal=false
Categories=Utility;Office;Development;
StartupWMClass=Cellium
EOF
sed -i "s/__BIN_NAME__/${BIN_NAME}/g" "$APPDIR/cellium.desktop"

TOOLS_DIR="${CELLIUM_APPIMAGE_TOOLS:-/tmp/opencode/appimagetool}"
mkdir -p "$TOOLS_DIR"
TOOL="$TOOLS_DIR/appimagetool-x86_64.AppImage"
if [[ ! -x "$TOOL" && ! -d "$TOOLS_DIR/squashfs-root" ]]; then
  echo "Downloading appimagetool..."
  curl -fsSL --retry 3 -o "$TOOL" \
    https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-x86_64.AppImage
  chmod +x "$TOOL"
fi
if [[ ! -d "$TOOLS_DIR/squashfs-root" ]]; then
  (cd "$TOOLS_DIR" && "$TOOL" --appimage-extract >/dev/null)
fi
mkdir -p "$(dirname "$OUT_PATH")"
ARCH=x86_64 "$TOOLS_DIR/squashfs-root/AppRun" --no-appstream "$APPDIR" "$OUT_PATH"
chmod +x "$OUT_PATH"
echo "APPIMAGE_READY $OUT_PATH $(stat -c%s "$OUT_PATH") bytes"
