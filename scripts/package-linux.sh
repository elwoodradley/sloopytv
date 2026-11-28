#!/bin/bash
# Builds SloopyTV for the Linux desktop (branch "desktop"; the Android app is untouched).
#   scripts/package-linux.sh            -> dist/sloopytv-<ver>-linux-x86_64.tar.gz (any distro, user install)
#   scripts/package-linux.sh --arch     -> also builds and installs the Arch package (makepkg -si)
# Needs JDK 17 (JAVA_HOME). The tarball carries its own Java runtime; the only system
# requirement on the user's machine is mpv (libmpv).
set -euo pipefail
cd "$(dirname "$0")/.."
ver=$(sed -n 's/^val appVersion = "\(.*\)"/\1/p' desktop/build.gradle.kts)
name="sloopytv-$ver-linux-x86_64"
./gradlew :desktop:createReleaseDistributable --console=plain -q
stage=$(mktemp -d)
mkdir -p "$stage/$name"
cp -a desktop/build/compose/binaries/main-release/app/sloopytv "$stage/$name/"
cp desktop/packaging/install.sh desktop/packaging/sloopytv.desktop desktop/packaging/sloopytv.png "$stage/$name/"
mkdir -p dist
tar -C "$stage" -czf "dist/$name.tar.gz" "$name"
rm -rf "$stage"
echo "dist/$name.tar.gz"
if [ "${1:-}" = "--arch" ]; then
  cp "dist/$name.tar.gz" desktop/packaging/arch/
  (cd desktop/packaging/arch && sed -i "s/^pkgver=.*/pkgver=$ver/" PKGBUILD && makepkg -sif --noconfirm)
fi
