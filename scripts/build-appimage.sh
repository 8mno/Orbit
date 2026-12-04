#!/usr/bin/env bash
# Builds Orbit-x86_64.AppImage from the release binaries.
# Needs appimagetool on PATH (or APPIMAGETOOL set to its path).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_DIR="${1:-"$ROOT/dist"}"
TOOL="${APPIMAGETOOL:-appimagetool}"

for binary in orbitd orbitctl; do
  if [[ ! -x "$ROOT/desktop/target/release/$binary" ]]; then
    echo "Missing release binary: desktop/target/release/$binary" >&2
    exit 1
  fi
done

APPDIR="$(mktemp -d)/Orbit.AppDir"
trap 'rm -rf "$(dirname "$APPDIR")"' EXIT

install -Dm755 "$ROOT/desktop/target/release/orbitd" "$APPDIR/usr/bin/orbitd"
install -Dm755 "$ROOT/desktop/target/release/orbitctl" "$APPDIR/usr/bin/orbitctl"
install -Dm755 "$ROOT/desktop/ui/orbit-ui.py" "$APPDIR/usr/bin/orbit-ui"
mkdir -p "$APPDIR/usr/share/orbit"
echo "${ORBIT_BUILD:-0}" > "$APPDIR/usr/share/orbit/build"
install -Dm755 "$ROOT/packaging/orbit-doctor" "$APPDIR/usr/bin/orbit-doctor"
install -Dm755 "$ROOT/packaging/AppRun" "$APPDIR/AppRun"
install -Dm644 "$ROOT/packaging/orbit-appimage.desktop" "$APPDIR/orbit.desktop"
install -Dm644 "$ROOT/branding/orbit-mark.svg" "$APPDIR/orbit.svg"
install -Dm644 "$ROOT/branding/orbit-mark.svg" "$APPDIR/usr/share/icons/hicolor/scalable/apps/orbit.svg"

mkdir -p "$OUT_DIR"
ARCH=x86_64 "$TOOL" --appimage-extract-and-run --no-appstream "$APPDIR" "$OUT_DIR/Orbit-x86_64.AppImage"
