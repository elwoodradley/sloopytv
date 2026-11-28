#!/bin/sh
# SloopyTV for Linux: installs for the current user only (no root). Run from the unpacked folder:
#   ./install.sh            install or update
#   ./install.sh --remove   uninstall (your settings and logins in ~/.local/share/sloopytv stay)
set -e
here=$(cd "$(dirname "$0")" && pwd)
dest="${XDG_DATA_HOME:-$HOME/.local/share}"
opt="$HOME/.local/opt/sloopytv"
bin="$HOME/.local/bin"

if [ "$1" = "--remove" ]; then
  rm -rf "$opt" "$bin/sloopytv" "$dest/applications/sloopytv.desktop" "$dest/icons/hicolor/256x256/apps/sloopytv.png"
  echo "SloopyTV removed. Settings and logins are still in $dest/sloopytv (delete that folder to forget them)."
  exit 0
fi

if ! ldconfig -p 2>/dev/null | grep -q 'libmpv\.so'; then
  echo "SloopyTV plays video with mpv, which is not installed yet. Install it first:"
  echo "  Arch / Manjaro / Omarchy:  sudo pacman -S mpv"
  echo "  Debian / Ubuntu / Mint:    sudo apt install libmpv2"
  echo "  Fedora:                    sudo dnf install mpv-libs   (RPM Fusion)"
  echo "  openSUSE:                  sudo zypper install libmpv2"
  echo "(SloopyTV installs anyway; it says the same thing on screen until mpv is there.)"
fi

rm -rf "$opt"; mkdir -p "$opt" "$bin" "$dest/applications" "$dest/icons/hicolor/256x256/apps"
cp -a "$here/sloopytv/." "$opt/"
ln -sf "$opt/bin/sloopytv" "$bin/sloopytv"
cp "$here/sloopytv.png" "$dest/icons/hicolor/256x256/apps/sloopytv.png"
sed "s|@BIN@|$opt/bin/sloopytv|" "$here/sloopytv.desktop" > "$dest/applications/sloopytv.desktop"
command -v update-desktop-database >/dev/null && update-desktop-database "$dest/applications" 2>/dev/null || true
echo "SloopyTV installed. Open it from your app launcher, or run: sloopytv"
