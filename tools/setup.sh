#!/usr/bin/env sh
# Downloads the source of Opus, checks it and unpacks it into engine/vendor/opus.
set -eu
VERSION=1.6.1
SHA256=6ffcb593207be92584df15b32466ed64bbec99109f007c82205f0194572411a1
ROOT=$(cd "$(dirname "$0")/.." && pwd)
VENDOR="$ROOT/engine/vendor"
if [ -f "$VENDOR/opus/CMakeLists.txt" ]; then echo "Opus is already there."; exit 0; fi
mkdir -p "$VENDOR"
ARCHIVE="$VENDOR/opus-$VERSION.tar.gz"
curl -fsSL --retry 3 -o "$ARCHIVE" "https://downloads.xiph.org/releases/opus/opus-$VERSION.tar.gz"
if command -v sha256sum >/dev/null; then SUM=$(sha256sum "$ARCHIVE"); else SUM=$(shasum -a 256 "$ARCHIVE"); fi
if [ "${SUM%% *}" != "$SHA256" ]; then rm -f "$ARCHIVE"; echo "The download is not the expected file." >&2; exit 1; fi
tar -xzf "$ARCHIVE" -C "$VENDOR"
mv "$VENDOR/opus-$VERSION" "$VENDOR/opus"
rm -f "$ARCHIVE"
echo "Opus $VERSION is ready."
