# SloopyTV desktop preview

Live TV and new provider setup use desktop layouts on macOS and Linux. Other sections still use
the TV screens. Choose TV mode to use the original live view, or Desktop to switch back.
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

The only thing the computer needs is mpv:

| Distro | Command |
|---|---|
| Arch, Manjaro, Omarchy, EndeavourOS | `sudo pacman -S mpv` |
| Debian, Ubuntu, Mint, Pop!_OS | `sudo apt install libmpv2` |
| Fedora | `sudo dnf install mpv-libs` (RPM Fusion) |
| openSUSE | `sudo zypper install libmpv2` |

Then unpack `sloopytv-<version>-linux-x86_64.tar.gz` and run `./install.sh`. It installs for the
current user only, with no root, and adds SloopyTV to the app launcher. `./install.sh --remove` uninstalls.
The package bundles its own Java runtime.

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
scripts/package-linux.sh             # dist/sloopytv-<ver>-linux-x86_64.tar.gz
```

Debug runs: `SLOOPY_DEBUG=1` logs (redacted) to stderr. `SLOOPY_RENDER_API=SOFTWARE` keeps drawing
while the window is on a hidden workspace. `SLOOPY_TEST_DEMO=1` starts on the demo streams.
`SLOOPY_TEST_KEYS=<fifo>` takes key names ("Down", "Enter", "hold Enter") from a named pipe, so
checks can drive the app without taking the desktop's focus. All four only work when debug is on.

## How it fits together

- `build.gradle.kts`: syncs `app/src/main/kotlin` into `build/shared` minus the files in
  `replacedOnDesktop`, and syncs fonts, the toad mark and `assets/` onto the classpath.
  It substitutes imports for desktop live TV, provider setup and font loading.
- `src/main/kotlin`: desktop versions of the platform pieces, named `*Desktop.kt` (or new):
  - `player/`: `PlayerHolder`, `MpvPlayer` (JNA binding, event thread, render thread),
    `VideoSurface` (draws mpv's software-rendered frames into Compose)
  - `data/VaultDesktop.kt`: AES-GCM, with the key in the keyring through `secret-tool` or the macOS Keychain
  - `data/db/SloopyDbDesktop.kt`: Room on bundled SQLite, no migrations
  - `record/RecorderDesktop.kt`: in-process recorder; bookings are re-armed at launch
  - `update/UpdaterDesktop.kt`: never offers updates (the Android release channel is left alone)
  - `desktop/Main.kt`: the window, 16:9 letterboxing, Back dispatch, key repeat counts, folder picker
- `src/shims/kotlin`: small stand-ins with Android names (`Context`, `Intent`, `BackHandler`,
  tv-material `Surface`/`Text`, `PlayerView`, `LocalConfiguration`, ...). Each implements only what
  the shared files call.

Not on the desktop (yet): voice search (no recogniser), playing recordings stored on an SMB
share (they record fine), the recording tee (a recording of the channel you are watching opens
its own connection), and refresh-rate matching.


## Verification

Run `scripts/check-desktop.sh` with ffmpeg and libmpv installed. This creates a temporary
silent test pattern and verifies channel filtering, video decoding and rendering alongside core tests.
Without a fixture, plain Gradle tests skip the native playback test.
The Linux preview workflow only runs on the desktop feature branch and produces a test artifact.
