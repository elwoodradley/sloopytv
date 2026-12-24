# SloopyTV desktop preview

## Desktop preview 0.6.51

Click the group name above the channel list, choose a group, then click a channel to watch.
In the guide, click a group on the left to see its channels immediately. Click a channel or a
current show to watch. Right-click a show for details and recording options. Click a future
show to set a reminder or schedule a recording. Drag the timeline to browse later hours.

Use the circular arrow in the guide toolbar to refresh listings immediately. The status row
shows the last successful guide download, progress or an error. If the provider has no
full guide file, Xtream listings can still arrive channel by channel. For M3U, configure
a guide URL in the provider settings.

Drag the vertical dividers to resize navigation and the channel list. Use the sidebar buttons
to hide or restore them. The desktop remembers your layout. Use the player menu to rewind
within the available buffer or jump to the live edge. Rewind history ends when you switch channels.

| Shortcut | Action |
|---|---|
| Cmd/Ctrl + K | Search channels, guide, movies, series and recordings |
| Cmd/Ctrl + F | Find a channel in the current group |
| Space / M | Play or pause / mute |
| L | Last channel |
| T / P | Theater mode / floating mini player |
| F or F11 | Fullscreen |
| Esc | Exit viewing mode or go back |

The mini player shares the live stream. Recording uses a separate provider connection.
Keep the app open for scheduled recordings. Desktop recording requires a transport stream.
Some detail screens, history, Tonight and advanced settings still use the TV layout.
Choose TV mode for the classic live view, or Desktop to switch back.
The Android sources are read only during the desktop build.

## macOS

Install mpv with `brew install mpv`. Open SloopyTV.app and choose **Try the demo** or connect a provider.
The preview uses the system libmpv library. It is a local build without Developer ID signing or notarization.
New profiles store the vault key in the login Keychain. App data lives in
`~/Library/Application Support/sloopytv` and cache in `~/Library/Caches/sloopytv`.

With a JDK 17 installation, run `./gradlew :desktop:createDistributable` on a Mac.
The app is placed under `desktop/build/compose/binaries/main/app`. For local Homebrew JDK testing
only, append `-Pcompose.desktop.packaging.checkJdkVendor=false` to override the vendor check.

## Linux

Start with [Linux testing](../LINUX-TESTING.md) for a fresh checkout, an isolated demo profile and the test checklist.

Both Linux packages require libmpv. The x86-64 **portable** archive also requires
Java 17 or newer with desktop support, such as `openjdk-17-jre` on Ubuntu.
Extract the archive and run `./sloopytv/bin/sloopytv` directly, or use `./install.sh` to add it to the launcher.

Install the player library for your distribution.

| Distro | Command |
|---|---|
| Arch, Manjaro, Omarchy, EndeavourOS | `sudo pacman -S mpv` |
| Debian, Ubuntu, Mint, Pop!_OS | `sudo apt install libmpv2` |
| Fedora | `sudo dnf install mpv-libs` (RPM Fusion) |
| openSUSE | `sudo zypper install libmpv2` |

For the native build, unpack `sloopytv-<version>-linux-x86_64.tar.gz` and run `./install.sh`. It installs for the
current user only, with no root, and adds SloopyTV to the app launcher. `./install.sh --remove` uninstalls.
The native build bundles its own Java runtime.

On Arch: `scripts/package-linux.sh --arch` builds and installs a real pacman package (`/opt/sloopytv`, depends on `mpv`).

Live TV supports click to tune, right-click for channel actions, stars for favorites, and double-click for fullscreen. Cmd/Ctrl+F searches the current group. Space toggles playback. Escape exits fullscreen.

In TV mode, arrows move, Enter is OK, Escape is Back (hold it to go back to the picture), F or F11 is full screen,
+ / − is volume, M is mute. The mouse works too: moving onto something focuses it, left click is OK,
and right click is "hold OK".

Data lives in `~/.local/share/sloopytv` and the cache in `~/.cache/sloopytv`, both private to the user.
Logins are encrypted with a key kept in the desktop keyring (GNOME Keyring or KWallet through
Secret Service). If there is no keyring, the key goes in a 0600 file beside them.

## For building

```bash
export JAVA_HOME=<JDK 17>            # mise: $(mise where java@temurin-17)
./gradlew :desktop:run               # run from source
scripts/package-linux.sh             # native package with runtime, on Linux
./gradlew :desktop:linuxPortable -PportableLinux   # Linux x86-64 tarball from any host
```

Debug runs: `SLOOPY_DEBUG=1` logs (redacted) to stderr. `SLOOPY_RENDER_API=SOFTWARE` keeps drawing
while the window is on a hidden workspace. `SLOOPY_TEST_DEMO=1` starts on the demo streams.
`SLOOPY_TEST_KEYS=<fifo>` takes key names ("Down", "Enter", "hold Enter") from a named pipe, so
checks can drive the app without taking the desktop's focus. The demo and test key flags require debug mode.

## How it fits together

- `build.gradle.kts`: syncs `app/src/main/kotlin` into `build/shared` minus the files in
  `replacedOnDesktop`, and syncs fonts, the toad mark and `assets/` onto the classpath.
  It connects the desktop navigation host, live TV, provider setup and font loading.
- `src/main/kotlin`: desktop versions of the platform pieces, named `*Desktop.kt` (or new):
  - `player/`: `PlayerHolder`, `MpvPlayer` (JNA binding, event thread, render thread),
    `VideoSurface` (draws mpv's software-rendered frames into Compose)
  - `data/VaultDesktop.kt`: AES-GCM, with the key in the keyring through `secret-tool` or the macOS Keychain
  - `data/db/SloopyDbDesktop.kt`: Room on bundled SQLite, no migrations
  - `record/RecorderDesktop.kt`: in-process recorder; bookings are re-armed at launch
  - `update/UpdaterDesktop.kt`: never offers updates (the Android release channel is left alone)
  - `desktop/Main.kt`: the window, 16:9 framing for classic pages, Back dispatch, key repeat counts, folder picker
- `src/shims/kotlin`: small stand-ins with Android names (`Context`, `Intent`, `BackHandler`,
  tv-material `Surface`/`Text`, `PlayerView`, `LocalConfiguration`, ...). Each implements only what
  the shared files call.

Not on the desktop (yet): voice search (no recogniser), playing recordings stored on an SMB
share (they record fine), the recording tee (a recording of the channel you are watching opens
its own connection), and refresh-rate matching.


## Verification

Run `scripts/check-desktop.sh` with ffmpeg and libmpv installed. This creates a temporary
silent test pattern and verifies guide geometry, channel filtering, layout persistence, decoding,
rendering and rewind alongside the core tests.
Without a fixture, plain Gradle tests skip the native playback test.
The Linux preview workflow only runs on the desktop feature branch and produces a test artifact.
