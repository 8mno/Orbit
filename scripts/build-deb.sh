#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT_DIR="${1:-"$ROOT/dist"}"
ARCH="${DEB_ARCH:-amd64}"
VERSION="$(sed -n '/^\[workspace.package\]/,/^\[/s/^version = "\(.*\)"/\1/p' "$ROOT/desktop/Cargo.toml" | head -n1)"
if [[ -z "$VERSION" ]]; then
  echo "Could not read workspace version from desktop/Cargo.toml" >&2
  exit 1
fi

for binary in orbitd orbitctl; do
  if [[ ! -x "$ROOT/desktop/target/release/$binary" ]]; then
    echo "Missing release binary: desktop/target/release/$binary" >&2
    exit 1
  fi
done

PKG_ROOT="$(mktemp -d)"
trap 'rm -rf "$PKG_ROOT"' EXIT

install -Dm755 "$ROOT/desktop/target/release/orbitd" "$PKG_ROOT/usr/bin/orbitd"
install -Dm755 "$ROOT/desktop/target/release/orbitctl" "$PKG_ROOT/usr/bin/orbitctl"
install -Dm755 "$ROOT/desktop/ui/orbit-ui.py" "$PKG_ROOT/usr/bin/orbit-ui"
mkdir -p "$PKG_ROOT/usr/share/orbit"
echo "${ORBIT_BUILD:-0}" > "$PKG_ROOT/usr/share/orbit/build"
install -Dm755 "$ROOT/packaging/orbit-doctor" "$PKG_ROOT/usr/bin/orbit-doctor"
install -Dm644 "$ROOT/packaging/orbitd.service" "$PKG_ROOT/usr/lib/systemd/user/orbitd.service"
install -Dm644 "$ROOT/packaging/orbit.desktop" "$PKG_ROOT/usr/share/applications/orbit.desktop"
for size in 48 64 128 256 512; do
  install -Dm644 "$ROOT/branding/icons/orbit-$size.png" "$PKG_ROOT/usr/share/icons/hicolor/${size}x${size}/apps/orbit.png"
done
install -Dm644 "$ROOT/branding/orbit-mark.png" "$PKG_ROOT/usr/share/orbit/orbit-mark.png"
install -Dm644 "$ROOT/branding/orbit-lockup.png" "$PKG_ROOT/usr/share/orbit/orbit-lockup.png"
install -Dm644 "$ROOT/LICENSE" "$PKG_ROOT/usr/share/doc/orbit/copyright"
install -Dm644 "$ROOT/packaging/control" "$PKG_ROOT/DEBIAN/control"

sed -i "s/@VERSION@/${ORBIT_VERSION:-$VERSION}/g; s/@ARCH@/$ARCH/g" "$PKG_ROOT/DEBIAN/control"
install -d "$PKG_ROOT/usr/lib/systemd/user/default.target.wants"
ln -s ../orbitd.service "$PKG_ROOT/usr/lib/systemd/user/default.target.wants/orbitd.service"

mkdir -p "$OUT_DIR"
chmod 0755 "$PKG_ROOT"
dpkg-deb --build --root-owner-group "$PKG_ROOT" "$OUT_DIR/orbit_${VERSION}_${ARCH}.deb"
