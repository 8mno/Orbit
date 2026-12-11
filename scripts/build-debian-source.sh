#!/usr/bin/env bash
# Builds a Debian source package (.dsc + orig tarball + debian tarball) with the Rust crates vendored,
# ready for a PPA upload. Usage: scripts/build-debian-source.sh <version> <series> [output dir]
# Needs git, cargo (set CARGO to a path to pick one), dpkg-dev, debhelper and network access (for `cargo vendor`).
set -euo pipefail

VERSION="${1:?version, for example 0.1.28}"
SERIES="${2:-unstable}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT="$(realpath -m "${3:-$ROOT/dist-debian}")"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

TREE="$WORK/orbit-$VERSION"
mkdir -p "$TREE" "$OUT"
git -C "$ROOT" archive HEAD | tar -x -C "$TREE"
rm -rf "$TREE/android" "$TREE/docs" "$TREE/.github" "$TREE/debian" "$TREE/desktop/target"

CARGO="${CARGO:-cargo}"
(cd "$TREE/desktop" && "$CARGO" vendor --locked ../vendor > /dev/null)

# dpkg-source drops *.orig files, which would break cargo's checksum check; forget them up front.
find "$TREE/vendor" -name '*.orig' -delete
python3 - "$TREE/vendor" <<'PY'
import json, pathlib, sys
for path in pathlib.Path(sys.argv[1]).glob("*/.cargo-checksum.json"):
    data = json.loads(path.read_text())
    data["files"] = {name: digest for name, digest in data["files"].items() if not name.endswith(".orig")}
    path.write_text(json.dumps(data))
PY

mkdir -p "$OUT"
tar -C "$WORK" -cJf "$WORK/orbit_${VERSION}.orig.tar.xz" "orbit-$VERSION"

cp -r "$ROOT/debian" "$TREE/debian"
DEBVERSION="${VERSION}-1"
[[ "$SERIES" == "unstable" ]] || DEBVERSION="${VERSION}-1~${SERIES}1"
cat > "$TREE/debian/changelog" <<LOG
orbit ($DEBVERSION) $SERIES; urgency=medium

  * Release $VERSION.

 -- 8mno <8mno@users.noreply.github.com>  $(date -R)
LOG

(cd "$TREE" && dpkg-buildpackage -S -sa -us -uc -d)
mv "$WORK"/orbit_* "$OUT"/
ls -l "$OUT"
