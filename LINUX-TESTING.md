# SloopyTV desktop on Linux

Test **`feature/desktop-v2`** in its own folder. This is the Mac and Linux desktop preview, including the guide fix from `55dae52` (0.6.51). The older `desktop` branch predates the new interface. Leave `main`, the Android app and any existing checkout alone.

## 1. Prepare the Linux machine

Use a terminal in your graphical Linux session. Run the commands in Bash. The two example setups target x86-64. A first build needs internet access for Gradle dependencies. The repository includes Gradle and builds the desktop without an Android SDK.

**Arch / Omarchy** with [OpenJDK 17](https://archlinux.org/packages/extra/x86_64/jdk17-openjdk/)

```bash
sudo pacman -S --needed git jdk17-openjdk mpv ffmpeg libsecret
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk
```

**Ubuntu 24.04 / Debian 12** with [libmpv2](https://packages.debian.org/bookworm/libmpv2)

```bash
sudo apt update
sudo apt install git openjdk-17-jdk libmpv2 ffmpeg libsecret-tools
export JAVA_HOME="/usr/lib/jvm/java-17-openjdk-$(dpkg --print-architecture)"
```

For other distributions, install Git, a full JDK 17, libmpv, FFmpeg and optionally `secret-tool`. Point `JAVA_HOME` at the JDK. On Wayland, make sure XWayland is available. Verify the setup in the same terminal.

```bash
"$JAVA_HOME/bin/javac" -version
uname -m
echo "$XDG_SESSION_TYPE $DISPLAY"
```

## 2. Get the branch once

Choose **one** method. Use a fresh directory. If `~/sloopytv-desktop` already exists, check its branch and remote before using the update instructions below.

**GitHub** (once the feature branch is published)

```bash
git clone --single-branch --branch feature/desktop-v2 https://github.com/elwoodradley/sloopytv.git "$HOME/sloopytv-desktop"
```

**Local Git bundle** (works without publishing)

Copy `sloopytv-desktop-v2.bundle` from the Mac's `dist/` folder into `~/Downloads/` on Linux using a USB drive or your usual file transfer. It contains source history. No Mac app data or provider login is needed.

```bash
git clone --single-branch --branch feature/desktop-v2 "$HOME/Downloads/sloopytv-desktop-v2.bundle" "$HOME/sloopytv-desktop"
```

For either method, verify the checkout. Expect `feature/desktop-v2` and the guide fix in its history.

```bash
cd "$HOME/sloopytv-desktop"
git status -sb
git log -1 --oneline
git merge-base --is-ancestor 55dae52 HEAD && echo "Guide fix present"
```

## 3. Start with the demo

Run this in the repository root as your normal user. It gives the demo its own data and cache folders so an existing account stays idle. Only use demo channels in this profile. Keep the terminal open.

```bash
XDG_DATA_HOME="$HOME/.local/share/sloopytv-linux-test" \
XDG_CACHE_HOME="$HOME/.cache/sloopytv-linux-test" \
SLOOPY_DEBUG=1 SLOOPY_TEST_DEMO=1 ./gradlew :desktop:run
```

For a black window or graphics crash, repeat the same command with `SLOOPY_RENDER_API=SOFTWARE` before `./gradlew`. If you see a missing player message, check `ldconfig -p | grep libmpv`. A demo stream can be offline even when decoding works, so try another channel and run the local checks below.

## 4. Check the desktop experience

- [ ] Click a group, then a channel in Live TV and the TV guide. Both should work without pressing Enter.
- [ ] Click the guide's circular refresh arrow. Confirm the status returns to **Guide updated** and shows listings without leaving the page. The timestamp displays minutes. Drag to later shows and click **Now**.
- [ ] Confirm audio and video, pause, rewind after buffering, and return to live playback.
- [ ] Try fullscreen, theater mode, and the mini player. Check sound and playback when switching back.
- [ ] Resize both sidebars, restart the same demo profile, and check the saved layout. Try fractional display scaling if available.
- [ ] Try Ctrl+F within a group and Ctrl+K across the guide.

After closing the app, run the automated tests. They use a generated silent video and a local test guide server.

```bash
scripts/check-desktop.sh
```

For a personal provider test, close the demo first. Stop any other streams on a single-connection subscription, including the Mac and TV. Recording can use an extra connection. Run `./gradlew :desktop:run` without the demo variables to use the normal Linux profile. Automated assistants should stick to the isolated demo.

## 5. Get updates

For a GitHub clone, close the app and run the following in the existing desktop directory. The branch check guards against pulling into another branch. If Git reports diverging work, keep your changes and inspect `git status`.

```bash
cd "$HOME/sloopytv-desktop" &&
  test "$(git branch --show-current)" = feature/desktop-v2 &&
  git pull --ff-only origin feature/desktop-v2
```

For a bundle clone, replace the bundle in Downloads with a newer copy first. The same pull command reads the updated bundle. Once the branch is on GitHub, you can switch that clone to GitHub updates with `git remote set-url origin https://github.com/elwoodradley/sloopytv.git`. Repeat step 3 to run the new version. In a new terminal, export `JAVA_HOME` again if needed.

## Linux development handoff

Keep desktop changes under `desktop/`. The build generates shared Kotlin files from the TV app. Edit the desktop adapters or build rules, leaving `app/` and generated files alone. Run `scripts/check-desktop.sh` after changes. See [desktop/README.md](desktop/README.md) for package builds, controls and data locations.

When reporting a problem include the commit, distro, CPU, desktop environment, Wayland/X11, display scale, Java version, and the steps that reproduce it. Say whether it also happens in software rendering. Remove credentials, playlist and stream URLs, tokens and account details from screenshots and log excerpts.
