# SloopyTV: working notes for Claude

## What this is
Android TV / Fire TV IPTV player (Xtream Codes first, M3U second). Kotlin, Compose for TV,
Media3. `core/` is pure Kotlin and must stay free of Android imports so it can move to desktop.

## Build and test
```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17 ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
./gradlew :core:test :app:assembleDebug
```
Emulator AVD `tube_tv`; `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
Debug build id `tv.sloopy.debug`, release `tv.sloopy`. Release signing config reads
`keystore/keystore.properties` (git-ignored; never commit, never print its contents).

Screenshots from the emulator: `adb exec-out screencap -p > shot.png`. The release build blocks
capture (`FLAG_SECURE`); use the debug build for visual checks. Drive the UI with
`adb shell input keyevent DPAD_LEFT` etc.

## Rules that matter here
- The emulator is signed in to the user's real IPTV account, and the app tunes a channel the moment
  it launches. Providers cap concurrent connections, so an emulator left playing can lock the user
  out of his own TV. Force-stop the app and kill the emulator the moment a check is done, and never
  leave it running between steps while the user may be watching.
- Never call `android.util.Log`; use `TLog`, which redacts and is silent in release.
- Any string that might contain a URL or credential goes through `Redact.apply` before it is shown or logged.
- Secrets only in `Vault`. Never in DataStore, Room, logs, or Compose state that outlives the screen.
- Network: only through `AndroidHttp` (OkHttp with scheme guard). No logging interceptors, ever.
- Parsers in `core/` must stay streaming and capped (`Limits`). Add a test for every new input shape.
- No bundled channels, playlists or provider URLs. The only built-in streams are the public test
  streams in `Demo.kt`.

## Design language (approved mockups on the canvas, round 1)
- Near-black ground, off-white text, one amber accent (`Tube.amber`) used only for live dots, the
  now-line and warnings. Sharp corners and 1px hairlines; never rounded pills or glow rings.
- Focus is shown as light: lifted surface plus a 1px white edge (`focusLight`, `ClickableSurfaceDefaults` in `Widgets.kt`).
- Type: Big Shoulders Display (titles, channel idents, caps), Instrument Sans (text), Geist Mono (numbers, times, labels).
- Layout numbers are mockup px / 1.333: `TubeRoot` overrides `LocalDensity` so 1dp = 1/1440 of screen width.
- The tube power-on plays only at launch and on switch-off. Channel changes are a hard cut with the bare badge; no other motion.

## Navigation chain (TiviMate-style, user-approved 2026-10-13)
Everything happens inside `GuideScreen`: Picture → Back → grid (focus on the current channel's now
cell) → Back → groups rail slides out on the current group → Back → the rail shows the sections
(Live TV, Guide, Movies, Series, History, Search, Settings) → Back → "Switch off?". Right walks the
rail back in; Left off the grid's edge opens the groups. Hold Back anywhere returns to the picture
(`MainActivity.dispatchKeyEvent` → `vm.goHome()`). Other screens' Back returns to the guide with the
sections out (`vm.guideOpensAtSections`). OK on the picture opens `InfoOverlay` (badge, ten recent
channels, action bar). NavHost transitions are all `None`: hard cuts only.
Movies, Series and Settings use the same shape (`ui/common/Rail.kt`): categories or sections down
the left, content on the right; highlighting a rail row shows it, Right or OK goes in, Left off the
first column or Back comes out, Back on the rail leaves. No top navigation row anywhere (the user
found it unintuitive). Hold OK on a group in the guide rail picks it up; Up/Down move it; OK drops.
Guide programmes come from the per-group store (`vm.groupGuide`, see 0.5.3), warmed for the group on
screen while watching, so the grid is full on its first frame after Back. `vm.programmesFor` stays for
the live screen, Tonight and recording (database only, never the network).
Since 0.6.0 the grid is one focusable node with a drawn cursor (see 0.6.0 below); the guide still
takes Back itself in `onPreviewKeyEvent` on key-up. Overlays that cancel on Back must consume both
key-down and key-up (`QuitPrompt`). A long press's own key-up must not count as the OK that drops
a grabbed group.

## Added in 0.2.0 / 0.3.0 (2026-10-14)
- Themes are palettes in `ui/theme/Theme.kt` (`Palettes`); `Sloopy.*` colours read the current one.
  Every time shown goes through `ui/common/TimeFmt` (12/24 h). Both live in the sync bundle.
- Transfer: `sync/SyncManager` builds the bundle (providers, favourites, order, History, settings,
  license), `sync/SyncClient` encrypts it with a key from the 8-char code and talks to the code
  server's `/sync/put` and `/sync/get`; uploads re-run 8 s after any change, a minute apart at most.
- Paywall: the code server's `/config` names a Gumroad product; `pay/License` verifies keys against
  Gumroad; `vm.locked` swaps the whole UI for `UnlockScreen`. Empty product = free app.
- Recording: `record/Recorder.kt` holds the foreground `RecordService` (copies the TS to a file),
  the alarm receiver, folder handling (SAF tree or the app's own storage). Xtream channels are
  forced to TS; HLS-only URLs refuse with a message. Recordings play through the VOD player as
  `Playing.Vod(kind = "recording")`; the player's data source is DefaultDataSource over OkHttp.
- 0.5.0 (2026-10-15), the big batch. Self-healing: `PlayerHolder.onFailed` → `vm.onStreamFailed`
  switches to the next untried copy in the same Dupes cluster only (toast + "BACKUP COPY" line,
  undo via overlay "Original copy"); when none, `data/Diagnosis.run` tests internet, the Xtream
  login (status, active vs max connections → "streaming on another device"), and two other
  channels, and the live banner shows the verdict. Recording the watched channel tees the
  player's own stream (`player/RecordTee`, a DataSource.Factory wrapper); the service falls back
  to a direct download if the viewer tunes away. Season passes: `scanSeasonPasses` books guide
  matches only when ESPN's scoreboard (`core/sports/Scores`, tested) agrees on kickoff, else
  "Needs a look" in Settings › Recordings. Phone remote: `pair/RemoteServer` (ports 8781+, token
  in the QR fragment, started by `vm.ensureRemote()` at root) types into Search and taps to
  tune. Profiles: allow-list of live groups in Prefs JSON, PIN to leave, Settings collapses to
  the Profile page while one is active (movie/series category allow-lists not wired yet).
  Tonight: `buildTonight` from watch counts + favourites + reminders (+ optional sport anywhere,
  new episodes), cap 12, hold → Not interested; posters via the code server `/poster` (TMDB
  token is a Worker secret `TMDB_TOKEN`). Friends: opt-in presence (`/friends/me`, 3-minute
  TTL), `/friends/list`, send-to-TV (`/friends/send` + `/friends/inbox`, polled every 45 s).
  Scores: strip entry, ESPN NFL/CFB/NBA/NHL/MLB, channel by guide title match first, then the
  viewer's network map / name guess (`channelsForNetwork`), hold OK to confirm.
- 0.6.5 (2026-10-16): buddy's note, "no way to see which channel you're on in a folder with no
  listings": a row whose only programmes ended hours ago had its cursor cell off the left edge, so
  nothing lit. `GuideRow` now paints a focus band across the visible row, "No listings here ·
  <channel>", whenever the cursor is on the row and its cell is not in view; the no-data cell
  names the channel while the cursor is on it.
- 0.6.8 (2026-10-16): an update found at launch (or on the 6-hour check) is a prompt over any
  screen (`vm.updatePrompt`, shown in `SloopyRoot`), not a toast: Install now runs
  `vm.installUpdate()` from there and the prompt follows `updateState` (Downloading with
  percent, NeedsPermission, Ready, Failed with Try again); Later dismisses until the next launch.
  `ChoicePrompt` gained an optional `note`. Sports rail: OK/Right on a day whose games were still
  loading asked for focus on tiles that did not exist and the cursor fell to the strip;
  `enterContent()` moves over only when the page is ready (`wantContent` waits for `busy` to
  clear), and OK fetches the day at once instead of after the 250 ms rest.
- 0.6.7 (2026-10-16): Transfer picks what comes over. `SyncManager.apply(b, RestoreOptions)`:
  login, favourites, groups, history, settings as switches; with login off every per-provider map
  is re-keyed from the bundle's active provider to this stick's own, favourites not on this login
  are skipped (same panel = same ids), and the stick keeps its own transfer code (joining the
  other's would let this stick's backup overwrite theirs). Settings › Transfer › Restore fetches
  first (`vm.fetchBundle`) and shows `CheckPrompt` (ui/common, the multi-select twin of
  ChoicePrompt), default login off when a provider exists; the fresh-stick path in ProviderScreen
  still copies everything. VOD bar: the hide timer counts four seconds of actual playback, so a
  bar raised while buffering no longer stays up for the whole film.
- 0.6.6 (2026-10-16): Tonight on a big lineup. `buildTonight` read the guide with a LIKE per
  trending title and per sport word (minutes on a million rows); now one indexed range read of
  everything on tonight (`ProgrammeDao.betweenBlocking` → `catalog.programmesBetween`) and title
  matches in memory. `vm.tonightBusy` drives a "Hang on · fetching tonight's programmes" notice;
  the screen moves focus off the strip onto that notice at once (so the label panel folds), then
  to the first tile when items land. Sports day pages fetch 250 ms after the cursor rests.
  `CrashLog.noteSystemExit` (Android 11+, `getHistoricalProcessExitReasons`) writes
  files/last_exit.txt when Android closed the app (ANR, low memory, crash) and About shows it
  under "Last time the app was closed on you": the buddy's "kicked out" left no crash line
  because an ANR kill never reaches the exception handler.
- 0.6.5 (2026-10-16): buddy was "kicked out" opening Sports › Tomorrow: `resolveGameChannels`
  ran on Main and called `channelsForNetwork` (a `Dupes.key` over every channel) per network
  per game, so a Saturday slate on a 10k-channel lineup froze the app long enough to be killed.
  Now it runs on Dispatchers.Default, keys each channel once and each network once per refresh,
  and looks at a game's first three networks only. No crash on the demo, which is why the
  emulator never showed it.
- 0.6.4 (2026-10-16): Sports rebuilt in the rail shape (`ui/scores/ScoresScreen`): rail = Live
  now, Today, Tomorrow, Yesterday, the next five weekdays, My teams, Standings per league; the
  content shows the game under the cursor as a card ("OK to watch · On <channel>") and the day's
  games as tiles by league. Hold OK: watch, remind (pre + channel), follow/unfollow either team,
  pick the channel for the network, hide scores. The remote's Menu key toggles `prefs.hideScores`
  (scores and clocks blank; "LIVE"/"FINAL" only). Followed teams are ESPN (league, id) pairs in
  `prefs.followedTeams` ("league|id|name|abbr|logo"), in the sync bundle; `Game.has(league, id)`
  matches by id, never by name. Team lists (`Scores.teams`, cached a week in
  `prefs.teamList`) and standings (`Scores.standings`, `/apis/v2/.../standings`, conferences
  walked recursively; college tables repeat stats per split so the first occurrence or the
  `total`-typed stat is the record) are ESPN public JSON, read from the stick. Channel for a game
  is resolved in one pass from `catalog.nowPlaying` (title names both teams) → network map →
  name guess, never `searchProgrammes` (a LIKE over a million rows per game was why Scores
  "didn't work" on the user's box). Rail rows cancel Right, so the screen's rail handles Right →
  content. Emulator note: adb `--longpress` does not fire tv-material `onLongClick`; real remotes do.
- 0.6.3 (2026-10-16): duplicates across countries. `Dupes.key` keeps the country prefix as part
  of the identity ("US| ESPN HD" = "US: ESPN 4K" ≠ "UK| ESPN"; tests updated), and
  `vm.collapse` only ever shows a member of the list it was given (the preferred copy when it is
  there, else the best copy that is), so a cluster's primary from another group never appears
  inside this one. The off switch already existed: Settings › Listings › Collapse duplicate
  channels.
- 0.6.2 (2026-10-16): buddy's bug, "channel names missing until you scroll": the row Canvas
  painted outside its bounds, so a programme that began before the view's left edge (negative x)
  drew its rectangle over the channel column. `clipToBounds()` on the Canvas. `SloopyDb.migrating`
  (raised by the `migration()` helper) makes the root show "PREPARING THE GUIDE" while a schema
  migration runs, so an index build on a million rows is never a black screen. About's guide
  line adds the database file size.
- 0.6.49 (2026-12-08), the buddy: "on first open, the code window lets you go Left into the
  menu behind it". The welcome window in `ProviderScreen` is a Box over the form, not a
  Dialog, so a D-pad move with no candidate inside it fell through to the form (the code field
  top right, the kind buttons, the strip). Its Column is now
  `.focusProperties { exit = { FocusRequester.Cancel } }.focusGroup()`: the properties must come
  BEFORE `focusGroup()` in the chain (they apply to the next focus target down the chain); the
  other order compiled and did nothing, verified both ways on the emulator (remove the Demo
  provider to raise the window; Left/Up from the code field and Down/Right from Try the demo
  stay put). Pre-existing and left alone: a Back that closes the TV keyboard leaves the text
  field in its editing stage with the amber cursor, and D-pad keys move the cursor until a
  second Back.
- 0.6.48 (2026-12-08), the buddy: "when a channel freezes it's stuck; flip away and back and it's
  fine". The player only reopened a stream on a `PlaybackException`; a feed that goes quiet with
  the socket open sat in HANG ON until OkHttp's 30 s read timeout (or for ever if bytes trickled),
  one whose video stopped while audio ran kept "playing" a still frame, and a server that closed
  cleanly left the player ENDED on the last frame. Now `core/player/StallWatch` (tested) is fed a
  tick every 2 s on live streams (`PlayerHolder.tick`, main-looper Handler, started in `play(isLive)`,
  stopped in `stop`/`rebuild`/`release`): buffering with `playWhenReady` for 10 s, or the rendered
  video frame count (`videoDecoderCounters`, `ensureUpdated()`; null for radio) not moving for 8 s
  while `isPlaying`, or STATE_ENDED on a live stream → `reopen()`: `player.stop()` (prepare() is a
  no-op unless idle, so the old path's seek+prepare would not have reopened a stalled stream),
  `seekToDefaultPosition()`, `prepare()`, `play()`, state `reconnecting`. The error path uses the
  same `reopen()`. Three strikes per bad run (`retries` now clears only after 20 s of playing,
  `GOOD_RUN_MS`, so a stream that fails every few seconds really does give up), then the usual
  `onFailed` → backup copy / Diagnosis with "The stream stopped sending". Verified on the
  emulator with an M3U provider pointing at a local server that sends 2 MB of an MP4 then holds
  the socket open: HANG ON SLOOPY at ~5 s, a fresh request every 14 s (4 s of picture + 10 s of
  buffering), TLog "stream stuck buffering; reopening (n/3)", then "CAN'T PLAY · The stream
  stopped sending" once. Found in that test: the tick must not re-post itself after `stalled()`
  stopped the watch (`watching` flag), or "retries spent" and `onFailed` fire every 10 s.
- Code server, 2026-12-03 (not yet deployed; wrangler is not signed in on the Mac Studio, run
  `npx wrangler@4 login` in `codes/` once, then `npx wrangler@4 deploy`): `GET /admin/toad` returns
  `months` (this month and the five before, `toad:spend:YYYY-MM`) and the admin page's Toad line
  lists earlier months with calls. Reason: the user's Anthropic console showed about $55 of a $200
  credit gone while the Worker had 0 Toad calls in December; at Haiku prices the Toad cannot reach
  that (an ask is ~$0.0002, a tags call ~$0.003), so the spend is on another key or another client
  of the same key. The key was never in git (history scanned for `sk-ant-`), Claude Code here signs
  in with the account (no `ANTHROPIC_API_KEY` in the shell or settings), and the app never calls
  Anthropic itself. Where to look: console.anthropic.com › Usage (group by API key and model) and
  Settings › API keys (last-used dates); rotate the Worker's key with `wrangler secret put
  ANTHROPIC_KEY` and update `keystore/anthropic-key.txt` if the spend is on it.
- 0.6.47 (2026-12-03): men's college basketball in the Sports hub, the user's ask. League id
  `mens-college-basketball` (ESPN `basketball/mens-college-basketball`), in `Scores.LEAGUES` after
  the NBA, name "College basketball", package word NCAAB. `Scores.COLLEGE` groups it with college
  football: polls (AP Top 25) ahead of the conference tables, "n-n conf" as the row note, and
  `collegeGroups(league)` puts `&groups=80` (FBS) / `&groups=50` (Division I) on the scoreboard,
  team list and playoff calls, because without the group ESPN's basketball scoreboard is the Top
  25's games only (one event on a weekday, 29 with the group) and the team list is a handful (365
  with it). Scoreboard limit 400 for both college leagues (a Saturday slate). Standings = 32
  conference cards in the existing grid + the poll. Nothing in the screen is per league, so the
  day tiles, the card, My teams, the WHICH LEAGUE picker and the Standings rail row picked it up
  from `LEAGUES`. Season passes still check NFL and college football only (`scheduleAgrees`).
  Verified on the emulator: Sunday showed "College basketball · 41" tiles with networks (SEC
  Network, BTN, SECN+, ESPN+) and the standings page loaded. `CollegeBasketballTest` covers the
  table entries.
- 0.6.46 (2026-11-28), the buddy's Shield + Onkyo: "quiet, mostly centre speaker since 0.6.45",
  receiver reads "Dolby D+ 2.0" on a DIRECT E-AC3 output. Nothing in the audio path changed in
  any release (Media3 1.7.1 since day one, no audio attributes, tunnelling or offload; the only
  player diff 0.6.40→0.6.45 is the SMB data source); the channel's feed changed from AAC (decoded
  to PCM, box volume applies) to DD+ 2.0 passthrough (dialnorm, box volume does nothing). Built
  anyway: `core/player/AudioPick` (tested) ranks tracks playable → not description/commentary
  (role flags or label words) → box language (und = neutral, 3-letter codes mapped) → MAIN flag →
  channels → bitrate → stream order; `PlayerHolder.audioTracksChanged` lists every audio track in
  `PlayerState.audioTracks` ("English · E-AC3 · 5.1 · main", TLog line "audio tracks: * …"),
  and once per stream, after the library has chosen, overrides to AudioPick's choice when it
  differs; `selectAudio`/`audioAuto` for the viewer (overrides are cleared in `play()`, they are
  per stream). Overlay "Audio" button (only with >1 track) and the VOD player's Menu key open a
  ChoicePrompt with "now" on the playing track and Automatic / Back to automatic. Settings ›
  Picture › Sound: "To the receiver" (default) / "Decoded on this box" = `prefs.audioPassthrough`
  → `PlayerHolder.setPassthrough` rebuilds the player with `SloopyRenderers`, whose audio sink is
  built on `AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES` (PCM stereo only, so Dolby is decoded by
  the box's own decoder; a box with none plays silent video, the setting text says to switch
  back). The badge's audio part reads the selected track's format when the renderer's is null
  mid-switch. Not the app's to fix: the channel mask of the passthrough output comes from the
  stream's own frames and the receiver follows the frames. Verified on the emulator with the
  Apple HLS demo (two AAC renditions): picker, switch, "Back to automatic", Sound toggle, and
  audio_flinger showing PCM 16-bit stereo in decoded mode.
- Machine note, 2026-11-28: work moved to the user's Mac Studio (M5 Max). Installed: Homebrew
  `openjdk@17` (JAVA_HOME `/opt/homebrew/opt/openjdk@17`), cask `android-commandlinetools`
  (ANDROID_HOME `/opt/homebrew/share/android-commandlinetools`; platform 35, build-tools 35.0.0,
  platform-tools, emulator, `system-images;android-34;android-tv;arm64-v8a`), AVD `tube_tv` on
  the `tv_1080p` device (boots in ~25 s; `-gpu host` not needed). `local.properties` points at the
  SDK (git-ignored). The JVM reaches the network normally here: no `--offline`, no curl-into-m2.
  The copied `core/build` and `app/build` carried the old Mac's paths and broke dexing
  ("located outside the root directory"); delete both once after any such copy. `gh` has no valid
  token on this machine, so releases need `gh auth login` once, or a token for the curl REST steps.
  uiautomator does not see Compose D-pad focus on this image; drive by screenshots.
- 0.6.45 (2026-11-11), buddy: "No guide for ESPN, OK plays an old listing instead of live". The
  guide's `cellAt` fell back to the row's last programme when nothing covered the cursor time, so
  on a channel whose listings had run out the "now" cursor sat on a programme that ended hours
  ago and OK played catch-up of it. `cellAt` is containment-only now (a gap is a gap: OK tunes
  live, the hold menu offers Watch now, the detail panel says "No listings for this time · OK
  plays the channel"); `moveTime` steps from the cursor time when it is in a gap. The 0.6.5
  "No listings here · <channel>" band already covers the gap case visually. His wider ask, a
  Catch up section on the strip with the guide showing only now and future, was not done: the
  bug was the snap, not the past in the grid.
- 0.6.44 (2026-11-05), the buddy's Chromecast: "closed twice in a row", crash line
  `IOException: write failed: ENOSPC`, About "database 1029 MB" with 299,805 programmes (the
  user's Shield: ~950k rows in 192 MB). Cause: an import killed partway (ANR kill, reboot) left
  its rows under the next generation number, and the next attempt reused that number on top of
  them, so each interruption stacked another partial copy; a later clean import deleted the rows
  but SQLite never shrinks a file, so it sat at its high-water mark until an 8 GB box was full;
  then a DataStore write threw on a `viewModelScope` job and the app closed. Now: (1)
  `data/Storage.kt`: `isNoSpace` (ENOSPC / SQLiteFullException / message), `full` flow,
  `freeBytes`, `deviceLine`. Every `Prefs` write goes through a guarded `edit` (a full disk
  raises the warning and keeps the old value); the view model launches on `safeScope`
  (viewModelScope + `noSpaceHandler`: no-space → warning, anything else → the crash handler,
  so bugs stay loud); `detachedScope` carries the same handler. (2) `Catalog.refreshEpg`:
  `prune` first (gen != live, or ended before the catch-up window), a space check (skip with
  `spaceNote` under max(200 MB, db/2) free), import, then the swap (meta + deleteOtherGens) in
  one `withTransaction`, then `compact()` (checkpoint + `incremental_vacuum`). The import keeps
  only `KEEP_BACK_S` 2 days back and `KEEP_FWD_S` 8 days ahead and caps descriptions at
  `DESC_MAX` 600; the per-channel sweep does the same in a transaction and stops while
  `Storage.full`. (3) `Catalog.maintain(p)` at launch (`ensureFresh`): prune, checkpoint, and a
  one-time `PRAGMA auto_vacuum = INCREMENTAL` + `VACUUM` conversion when the disk has room
  for the copy (root shows PREPARING THE GUIDE; 7 ms on the demo, expect ~30 s on a 200 MB
  file), else `incremental_vacuum`. (4) About: device line (model, Android, free of total, RAM),
  free MB on the guide-stats line, "Rebuild the guide" (`catalog.wipeGuide` + `refresh(force)`).
  (5) Guide header shows `Storage.full` / `spaceNote` in amber. (6) Default guide interval 3 →
  6 h. Rule: budgets are set for the weakest box (Chromecast / Fire Stick: 2 GB RAM, ~4 GB
  free), not the Shield. His recovery on the full box is Clear data + "Transfer from another
  stick" with his code; nothing can install on a full disk.
- 0.6.43 (2026-11-01). (1) "Guide cut off halfway down the screen" (user's photo): the guide
  header's "Guide file refused · SloopyTV: HTTP 404 · TiviMate: HTTP 404 · …" note had a fixed
  1100dp width, so with the label, the gaps and the clock the Row overflowed 1440dp; the clock
  was measured at zero width and wrapped one digit per line, the header grew to ~200dp, and the
  panel and grid moved down. Now the note is `weight(1f, fill = false)` and `Clock` is
  `maxLines = 1, softWrap = false`. Only showed while the panel refused the guide file (his
  does, HTTP 404 on every agent since late October), which is why it came and went. (2)
  Recordings on a network share: `record/Smb.kt` (smbj 0.13.0, SMB 2/3) with the folder setting
  `smb://host/share/folder` in Prefs and the user and password in the Vault (`smb_user`,
  `smb_password`; "DOMAIN\user" allowed, blank = anonymous). `Recorder.openOutput/delete/
  describeFolder` branch on the scheme; `player/SmbDataSource` (positioned reads; `Routing`
  sends smb:// there and everything else to DefaultDataSource, wrapped by `RecordTee.Factory`
  in `PlayerHolder`) plays them back. Settings › Recordings › "Network share (SMB)" opens a
  form (server, share, folder, user, password); Save and test lists the folder once and only
  then makes it the recording folder (`vm.saveSmbFolder`). smbj is the one network path
  outside AndroidHttp (SMB is not HTTP); keep rules in proguard-rules.pro (its event bus finds
  handlers by annotation). Release APK 3.9 → 5.4 MB (BouncyCastle rides along). Connections
  are cached per host by the SMBClient and never closed; sessions close per use. NOT exercised
  against a real share: the sandbox would not install an SMB server, so the first real test is
  the user's NAS; the emulator check covered playback through the routing layer and the form.
  (3) Machine note, 2026-11-01: on this Mac the JVM, Go (gh) and Python cannot open outbound
  TCP at all (IPv6 is black-holed and even IPv4 connects time out) while curl works. Gradle
  hung for 20 minutes on the smbj download. Workaround: `scratchpad/fetch_m2.py`-style curl
  of the POM/JAR tree into `~/.m2/repository`, `mavenLocal()` added to settings.gradle.kts,
  build with `--offline`; `gh release create` via the REST API with curl when gh times out.
  `~/.gradle/gradle.properties` carries `-Djava.net.preferIPv4Stack=true` (harmless).
- 0.6.42 (2026-10-25), the user's Sports notes. Channel picking: `Affiliates.rank` returns null
  for any name with an "A3" token (the provider's low-grade local feeds, "terrible picture") and
  for a state-only affiliate ("ABC COLORADO", dead except national news); a state's name beside a
  two-letter state is a city ("NEW YORK NY" = 4). `channelsForNetwork` orders rank → group named
  for the network ("US| ABC NETWORK" over "US| TV ᶜᶦᵗʸ ᴿᴬᵂ") → US group, and with no list given
  (the hold-OK picker) draws from ticked, unhidden groups first. The lineup-wide guide pass no
  longer returns a Dupes primary from an unticked group. Sports focus: `GameGrid`'s entry
  requester was a plain local reset on every recomposition, so the next tile to compose (one
  scrolled into view in the Premier League section) took it and Right from the rail landed
  there; it is now `remember(cells)`. Up off the top row (Down off the last) is cancelled via
  `focusProperties { exit }`, so it no longer lands on a rail row and switches the day. The
  card with nothing lit follows the grid's league order. Verified on the emulator (Demo).
- 0.6.41 (2026-10-24), the wife's notes on series. Crash on Series › Continue watching
  ("Key series19406 was already used", LazyVerticalGrid): the shelf mapped every episode with
  progress to its series tile, so two episodes of one show in progress gave two tiles with one
  key; `continueTiles` is now `distinctBy` kind+id (newest first). A finished episode used to
  delete its progress row, so the show vanished from Continue watching and the details screen
  opened on S1 E1; `saveProgress` now removes the finished row and writes the next episode
  (from `nextEpisodeAfter`, position 0, subtitle "Up next · S9 E5 · title") unless that one
  already has progress; the last episode of the run and a finished film still drop out. Series
  details: `target` = the last-touched episode (resume or up-next) else S1 E1; the season
  follows it until the viewer picks one (`seasonPicked`), the episode list opens scrolled to
  it, and a primary "Resume · S9 E4 · 12:34" / "Play next · S9 E5" / "Play · S1 E1" button at
  the top of the left column takes focus on open. The season row is a LazyRow over every
  season (was `take(12)`). History shows PLAY and no "0% watched" for an up-next row. The
  emulator's Demo provider has no series, so this was checked by build only; first look is on
  the user's stick.
- 0.6.40 (2026-10-20), buddy's notes. Picking a different group in the guide kept the old
  group's row number and scroll when the channel playing was not in the new one ("dropped me in
  the middle of 24/7 Comedy"); `focusGrid(newGroup = true)` now starts at the top in that case
  (and still lands on the playing channel when it is in the group). Search moved to the top of
  the strip's first band (Search · Guide · Tonight · Sports), as TiviMate. His other report, ANRs
  plus the Shield rebooting itself, came with "some of my apps are on my flash drive": a Shield
  puts sideloaded apps on adopted USB storage, so the APK's code pages and the 275 MB guide
  database live on the stick, and a stalling drive freezes any app (the main thread faults on
  code it has to read from the drive). No main-thread database access exists in the app
  (checked: no allowMainThreadQueries, no runBlocking); the two small file writes that did run
  on the main thread (`SettingsLog.note`, `CrashLog.noteSystemExit` at startup) now run on a
  background thread. Advice given: keep SloopyTV on internal storage (Settings › Apps ›
  SloopyTV › Storage used › Internal shared storage). Code server checked the same day: up,
  writes succeeding; login codes are single-use, and none had been minted since the 17th.
- 0.6.39 (2026-10-18): the buddy's "settings keep resetting" (clock to 24 h, frame-rate
  matching off, badge to 4 s, i.e. defaults). Only two things write those: the Settings toggles
  and `SyncManager.apply` (a transfer restore, whose Settings tick was on by default). Nothing
  restores on its own, nothing deletes the store, one DataStore instance. But his friend code
  went LQMS5BG8 (Toad use 10-17) → JVGSE64Y (lineup 10-18), and a restore never touches the
  friend code, so his whole store was emptied at least once: the app removed and reinstalled
  (a failed update?) or its data cleared. Now: `SettingsLog` (files/settings_log.txt, outside
  the store) records changes to the three settings, every restore with its code and options,
  and "settings store was empty; made friend code …"; About › Settings history shows it with
  the install and last-update dates (a recent install date = reinstalled). Restore's Settings
  tick now defaults off on a stick that already has a provider, and says it replaces this
  TV's clock, badge, frame rate and theme. Also: Right from the strip's foot icons (Settings,
  Toad) had nothing beside them and went nowhere; `NavStrip` now retries Right from its top
  icon (`topRow`) when the move fails.
- 0.6.38 (2026-10-18), buddy's notes. The HANG ON SLOOPY card (Ohio outline, scarlet runner)
  is the app's one "wait": `LoadingSloopy(caption, delayMs = 350)` in `ui/common/HangOn.kt`
  shares the drawing with `HangOnSloopy` (`OhioCard`) and replaces the small loading text in
  Search ("Searching your service"), Tonight, the Sports day pages (only when nothing is shown,
  so the 45 s live refresh never flashes it), standings, playoffs and the team picker (whose
  loading box still holds focus). Sports rail gains "NFL RedZone" (key `rz`, after Live now):
  one big tile that tunes `vm.redZoneChannel()` (REDZONE / RED ZONE in the name; plain feed
  over LOWER/ALT/RAW/BACKUP; ticked group; US group; quality) and the NFL games in play below.
  The buddy's lineup has "US| NFL REDZONE HD", "US| NFL REDZONE (LOWER)", "TV| NFL REDZONE ᴿᴬᵂ".
  Found while testing: `refreshScores` cancels the previous job, whose `finally` then cleared
  `scoresBusy` under the new job, so the hub flashed "Nothing in play right now" with games live
  and never showed a loader. A generation counter lets only the newest job clear it, and the
  flag starts true until the first fetch lands.
- 0.6.37 (2026-10-18): with the Toad on, the guide's strip (which only gets the height under
  the programme panel, ~550dp) was taller than its space and Settings fell off the bottom; the
  user had to reach Settings through Sports. `StripColumn` now sizes rows to the height it is
  given (BoxWithConstraints, 34dp to `STRIP_ROW_H`), icons drop to 21dp on short rows, and the
  row lambda takes `rowH`. Toad allow-list on 2026-10-18: Q6FHLTN5 (user), LQMS5BG8 (buddy).
- 0.6.36 (2026-10-18): package channels first. The buddy's lineup report (lu:JVGSE64Y, 2,000
  channels, read via /admin/lineup) showed his provider's per-game groups: "US| NBA PACKAGE"
  ("Philadelphia 76ers vs Boston Celtics @ Oct 16 7:00 PM :NBA 01"), "US| NCAAF PACKAGE"
  ("NCAAF 01: NC State at Wake Forest 7:30pm"), "US| NHL PACKAGE", and an NFL PACKAGE the report
  never reached; none carry guide data. `resolveGameChannels` now tries, before anything else,
  a channel in a group named PACKAGE + the league word (`Scores.packageWord`) whose name names
  both teams and whose date, if the name has one, is the game's day ±1 (`Scores.nameDateOk`).
  That beats the network guess and the viewer's network pin (it is the exact game; a pin is per
  network). PPV/plus groups are not packages. Card: "From the package · this game by name".
  The report now sends package groups first and up to 8,000 channels (app and Worker caps).
  His groups also show the noise the Sports ticks are for: 300 PARAMOUNT+ PPV, 200 SOCCER PPV,
  100 each of DAZN/PEACOCK/BTN+ PPV, two RAW local-station groups.
- 0.6.34 (2026-10-18): standings, all of them. The four US leagues read ESPN's conference
  tables and then `?level=3` (AFC North, Atlantic, Metropolitan Division, AL East …), so the grid
  shows conferences first and every division after (`Scores.standingsTable(league, query)`).
  College football gets its polls ahead of the conferences from `/rankings`: "AP Top 25" and,
  once it exists, "College Football Playoff" first (`Scores.rankings`; note = "up 2" / "down 1"
  / "new"). Verified against the live feeds with curl; the emulator ANR'd on every attempt to
  look at the bigger grids (its software video decode, see 0.6.33), so the first look at the
  12-card college grid is on a real stick.
- 0.6.33 (2026-10-18): "click MLS and it pops me back out": as the WHICH LEAGUE prompt closed,
  focus landed on a neighbouring rail row for a frame, the rail's `onFocusChanged` set `page`
  to that day and wiped `pickLeague`. Now a resting rail focus never drops the picker (only an
  OK on another rail row does, in `RailItem.onClick`), the picker's "Fetching the team list…"
  notice is itself focusable so the cursor has a home in the content while the list loads, and
  the pick asks for `contentFocus` with retries. Emulator notes from the hunt: `tube_tv` has
  `hw.gpu.enabled = no`, and the demo's 1080p stream is decoded in software, so the box sits at
  100% CPU with ~1% of it on the UI thread; bursts (guide import at cold boot, a Sports page with
  logos) then ANR on the emulator only. Launch it with `-gpu host -cores 8` and let it settle
  40 s after the app starts before pressing keys. Real sticks decode in hardware.
- 0.6.32 (2026-10-18): Sports hub, the user's batch. Leagues: MLS (soccer/usa.1), Premier
  League (eng.1), EFL Championship (eng.2) in `Scores.LEAGUES`; `SOCCER` set drives W-D-L
  records and points notes; team picker and standings work unchanged (ESPN soccer teams have
  location = displayName, so `mentions` still matches). Rail order: hold OK on a Sports rail
  row → Move to the top / up / down / reset (`prefs.sportsRailOrder`, keys; unnamed pages follow
  in default order). Standings: a league with several groups shows a 3-wide grid of conference
  cards (top six, "OK for all N"); OK opens the full table, Back returns to the grid
  (`BackHandler(enabled = open != null)` inside `StandingsPage`); one-table leagues go straight
  in. Playoffs: ESPN ignores a date range with `seasontype=3`, so `Scores.playoffsNow(league)`
  (no date, one call, cached an hour in `vm.inPlayoffs`) decides whether a league is in its
  postseason and `Scores.playoffs(league, days)` fetches ±7 days one day at a time (15 calls,
  only for such leagues, cached 15 min); `Game` gained `note` (ESPN headline, "ALCS - Game 4"), `series` ("Series tied
  2-2"), `postseason`; `vm.playoffsFor` resolves channels and caches 15 min; a "Playoffs ·
  <league>" rail row appears only for leagues with postseason games (`playoffLeagues`
  produceState) and shows them as tiles, in play → upcoming → finished; the card shows round
  and series. No true bracket drawing: ESPN's public feed has no bracket object, the round
  headline and series line are what it gives. Found while testing: every `Scores` call now
  runs on Dispatchers.IO at the source (`games/teams/standings/playoffs/playoffsNow` wrap
  private `…Io` bodies). `Http.get` hops to IO for the request, but the body read and the JSON
  parse of a 1 MB scoreboard ran on the caller, the UI thread; fifteen playoff-day calls in a
  row was a 5 s ANR on the emulator, and the buddy's "kicked out on Tomorrow" (0.6.5) had this
  in it too. Rule: nothing in `core` that reads a body runs on the caller's thread.
- 0.6.31 (2026-10-18): the strip after TiviMate's side panel (user's photos): the strip and its
  label panel sit on `Sloopy.surface` (one step above ground) so they read as a panel, and the
  strip's header zone carries a mark (`StripMark`, 0.6.35): the launcher banner's look drawn
  live, an amber TV over a 30dp strip of the SMPTE colour bars when folded, SLOOPY (off-white)
  TV (amber) over a 116dp strip when the strip has focus, overflowing over the label panel
  (zIndex 3). Text plus seven rectangles, no bitmap. The mark lives in the RAIL_HEADER_H zone.
- 0.6.30 (2026-10-18): hub groups get a "Top" button beside ▲▼ (send to the top, then nudge
  down), the user's answer to drag not working on a phone.
- 0.6.29 (2026-10-18): HANG ON SLOOPY for both states, scarlet runner, real Ohio outline (see
  Voice). The boundary came from `https://cdn.jsdelivr.net/npm/us-atlas@3/states-10m.json`
  (TopoJSON, decoded and simplified with a Douglas-Peucker pass in a throwaway script); redo it
  from there if the shape ever needs more or fewer points.
- 0.6.28 (2026-10-18): the hub, second pass (the user: "not intuitive, buttons bigger, groups
  first then channels"). `HubPage` is now one column with three tabs (Groups, Favourites,
  Search): the Groups tab lists groups with ▲▼ and drag to reorder, big "Sports on/off" and
  "Hide" text buttons, and tapping a group opens its channels with "☆ Favourite" and "Hide"
  buttons and a back button; Favourites lists what is starred; Search covers every channel.
  Phone-width layout wraps rows. Same /hub/data and /hub/op API. HANG ON moved to the middle
  of the picture (`HangOnSloopy`, see Voice).
- 0.6.27 (2026-10-18): the lineup hub. `pair/HubPage.kt` is a page the stick serves at
  `/hub#<token>` on the phone-remote server (same token, same Wi-Fi, app open): groups down the
  left (drag to reorder, eye hides, S = Sports hub may pick from it), the selected group's
  channels in the middle (star = favourite, eye = hide, search across all), favourites on the
  right (drop a channel on it). `GET /hub/data` is `vm.hubJson()` (groups in order with flags,
  every channel with group/fav/hidden; about 1 MB on a 10k lineup, LAN only); `POST /hub/op`
  emits `RemoteEvent.Hub(op, body)` → `vm.hubOp` (groupOrder, groupHidden, channelHidden,
  favourite, sportsGroup) which writes the same prefs/tables the TV uses. Settings › Listings
  shows the address with a QR (`vm.hubAddress`). Zero cloud cost: nothing touches the code
  server. The page is plain HTML/JS with system fonts so it works offline on the LAN. Debug
  builds write the hub address (with token) to files/remote_address.txt so the emulator's hub
  opens from a desktop browser via `adb forward tcp:8781 tcp:8781` and `run-as … cat`; a hash-only
  URL change does not reload the page, so add `?v=N` when the token changes. Seen while testing:
  two ANRs ("Input dispatching timed out", main thread 9 s into a LazyColumn measure under the
  NavHost) within 30 s of a cold emulator boot with the launcher still setting up; not
  reproducible warm with the same keys. ANR traces: `adb bugreport` → FS/data/anr/ (no root on
  this image). Watch About › "closed on you" reports from real sticks for the same signature.
- 0.6.26 (2026-10-17): buddy's second batch. Settings › Sports gains "Only US groups" (unticks
  every group without a US/USA word), "Tick all", "Untick all", and hides groups already hidden
  in the guide. A network with no candidates in the ticked groups falls back to all non-hidden
  groups (`liveAll`; USA Network lives in an entertainment folder), ticked groups still first.
  `Scores.wordsFor(network)` is the case-insensitive alias lookup; aliases added for USA
  Network/USA Net, CW, NBC Sports, truTV, ESPNEWS, ESPN3, ACCNX, SECN+, Paramount+, Netflix,
  Apple TV+. Search shows "Searching…" while the programme scan runs (it felt frozen). The strip's
  bottom padding is 36dp so Settings clears TV overscan (his set clipped the word). The lineup
  report now carries his unticked group names (`off`), the seed for a per-provider default list.
- 0.6.25 (2026-10-17): three things. (1) Friend codes stopped changing: `ensureFriendCode`
  reads `prefs.friendCode.first()`, not the StateFlow (initial null while DataStore loads; a
  check that raced it minted a new code over the saved one; the user's code changed and the
  Toad allow-list no longer matched). (2) Settings › Sports › "Look for games in these groups":
  `prefs.sportsGroupsOff(provider)` (ids of unticked groups; new groups default in),
  `vm.sportsGroupsOff` filters `live` in `resolveGameChannels`; the buddy's RAW local-station
  groups were feeding any city's affiliate. `Affiliates.rank` now rejects any token with "+",
  PLUS or PPV for every non-plus network (SEC Network was landing on an ESPN+ booth feed).
  (3) Settings › About › "Send my sports lineup": `vm.sendLineup()` posts sports-looking
  channels (name, group, epg id, next 12 h of titles; host hash; no URLs) to `POST /lineup`
  (`lu:<friend code>`, 30-day TTL, one write); admin page "Sports lineups" lists and shows
  them. Write matching rules against a real lineup from there, not from descriptions.
- 0.6.24 (2026-10-17): buddy's priorities. 0.6.19–0.6.20 let a whole-lineup name/guide match
  beat the listed network, so Auburn–Georgia on ESPN and Duke–UNC on ESPN2 landed on ESPN+
  split-screen feeds named after the teams. Now, per game: for each listed network in order,
  the viewer's pick (`map:NET`) → that network's candidates, the one whose name or kickoff
  listing names the teams (`name:NET`/`guide:NET`) else the best-ranked (`guess:NET`); only a
  network with no channels in the lineup falls through to the lineup-wide guide and name
  passes, and those skip PLUS/ESPN+/PPV feeds unless ESPN lists no network or lists a plus
  network. The card shows the network with the reason.
- 0.6.23 (2026-10-17): Friends behind its own paywall. Config gains `friendsProduct`,
  `friendsBuyUrl`, `friendsPrice` (admin page, under the app paywall; empty = Friends free, the
  default, so nothing changes until the operator fills it). Server: `friendsOk(env, lic)` gates
  `/friends/me|list|send|inbox` (402 `{locked:true}`), verifying the key against Gumroad once a
  day per key in isolate memory (`licMem`), never KV. The key rides as `lic` (query on GET, JSON
  field on POST; `key` was already taken by send-to-TV's channel key). App: `PayConfig.friendsPaid`,
  `prefs.friendsLicense` (also in the sync bundle), `vm.friendsLocked`, `vm.unlockFriends`,
  `friendsCall` appends the key, the presence/inbox loop stays quiet while locked, and Settings ›
  Friends shows price, buy link and a key field instead of the feature. Why: presence is the one
  feature that costs KV writes at scale (see Code server).
- 0.6.22 (2026-10-17): the Toad was missing from the user's strip while the server said
  enabled + allowed: `refreshToad()` ran once at root, and a lost request (launch with a
  296k-row guide download) hid it for the session. `vm.startToadWatch()` retries with backoff
  (15 s, 1, 4, 16 min) and re-checks half-hourly once on. Check `/toad/status?id=<code>` with
  curl first when the icon is missing; the stick's code is under Settings › Friends.
- 0.6.21 (2026-10-17): the strip, after TiviMate. `STRIP_BANDS` in `ui/common/Rail.kt`: Guide ·
  Tonight · Sports / Movies · Series · History · Recordings · Search / (Toad ·) Settings, the
  last band pinned to the foot, plain air between bands (`STRIP_GAP_H`; the 0.6.21 hairline
  read as a stray line and went in 0.6.22), rows
  `STRIP_ROW_H` (50dp, separate from `RAIL_ROW_H`), icons 24dp. `StripColumn` lays out both the
  icon column and the label panel so they line up. Settings is a proper eight-tooth gear path;
  the Toad is a front-facing toad (two eyes on top, mouth). "Scores" is labelled Sports on the
  strip and the screen header reads "Sports hub"; the route stays `scores`. Settings › Listings
  › "Groups panel folds away after a pick" (`prefs.foldGroups`, default off): with it on, the
  guide composes the groups column only while `rail != Rail.NONE`, so the grid takes the width
  after a pick and Left off the grid or Back brings the panel back (the 0.3.1 behaviour).
- 0.6.20 (2026-10-17): game day. Sports opening calls `vm.refreshChannelsIfStale()`: channel
  list over an hour old → `catalog.refreshAll(p, includeLibrary = false, includeEpg = false)` and
  the games resolve again (providers rename event feeds to the matchup on the day; the usual
  refresh is daily at launch). `Scores.score` counts both abbreviations together ("CIN @ PIT"),
  never one alone. The sport guide pass reads `nowPlaying` at each kickoff (quarter-hour
  buckets, ≤16) for sports groups and sports-named channels (`SPORT_WORDS`) instead of every
  channel for ±2 h around now, so a 4:25 game resolves by listing at noon. `gameChannelCache`
  keeps the reason; the card says "Matched in the guide" / "Matched by channel name" /
  "FOX · best guess · hold OK to confirm" / "Your pick for FOX".
- 0.6.18 (2026-10-17): buddy's notes, Peacock and ESPN+. `Game` carries `homeLoc/awayLoc`
  (ESPN `location`, "Michigan State") and `homeMascot/awayMascot` (`name`, "Spartans");
  `Scores.mentions(title, game)` scores a guide title 0–2 by those (never the bare word "state";
  falls back to splitting the display name). `resolveGameChannels` uses it for the what's-on-now
  pass and, when a network has several candidates (PEACOCK 1…N), reads the guide at kickoff for
  just those channels (`byListing`, one `nowPlaying` call) and takes the one whose listing names
  the teams. `Affiliates`: cable/streaming networks (not `BROADCAST`) rank the plain name over
  one with extra words, and ESPN excludes PLUS/ESPN+, so an LSU game on ESPN never lands on an
  ESPN+ event feed. 0.6.19: channel names count too (`Scores.normalize/score`, names normalised
  once per refresh): a channel named after both teams anywhere in the lineup ("ESPN+ 14: Bowling
  Green vs Toledo") wins outright, and among a network's copies the name scores alongside the
  listing. Scanning 10k names × 80 games is a few hundred ms on Default.
- 0.6.17 (2026-10-17): hold menus show one "Record" row (`RecordOptions.entry`); picking it
  opens `RecordPrompt` (ui/record) with the three paddings, like the Copies row opens its picker.
  Guide, Search and Tonight each keep a `recordFor`/`recordStep` state for the second step; the
  guide's overlay Back guard includes it. The viewer asked for the fold.
- 0.6.16 (2026-10-17): Back from a game returns to Sports. `ScoresScreen(onWatch)` tunes and
  navigates to "live" with Sports kept on the back stack (the search pattern); `SloopyRoot`'s
  live `onBack` pops when the previous route is in `RETURN_TO` (search, scores), else opens the
  guide. The Sports `page` is `rememberSaveable`, so the day comes back as left. Hold Back still
  goes home and clears the stack.
- 0.6.14 (2026-10-17): Sports channel guess. "FOX" games tuned FOX SOUL and "ABC" the bare
  national feed (The View, not the game). `core/sports/Affiliates.rank` (tested) ranks a channel
  key as a carrier of a network: city + state 4, call sign or city 3, bare network 2, state
  only 1 (the viewer's rule: state-only names are the national news feed), and look-alikes
  (FOX SOUL/NEWS/SPORTS, ABC NEWS, CBS SPORTS, ESPN DEPORTES …) are out, and so is any
  broadcast-network name with PRIME in it (0.6.15, the viewer: those feeds never show sports). The key's leading
  country prefix is dropped first. `vm.channelsForNetwork` returns that order (US groups first
  within a rank) and both the guess and the hold-OK picker use it; a mapped channel still wins.
- 0.6.11 (2026-10-16): login and transfer codes on Fire OS 6. Both derived their AES key through
  `SecretKeyFactory("PBKDF2WithHmacSHA256")`, which Android only ships from API 26, so on the
  friend's Fire OS 6.7.1.1 stick (Android 7.1) `decrypt` returned null, "That code didn't unlock
  the login", and the server had already burned the code. `core/crypto/Pbkdf2` is a hand-written
  PBKDF2-HMAC-SHA256 (RFC 7914 vectors + JDK-equality test) and `CodeClient`/`SyncClient` use
  `Pbkdf2.aesKey`. Rule: nothing in the crypto path may depend on a provider algorithm newer
  than API 24; HmacSHA256, SHA-256/512 and AES/GCM are safe. Open: `/redeem` marks a code used
  before the TV has unlocked it, so a failed unlock still costs a code.
- 0.6.10 (2026-10-16): the same friend's stick opened the app but showed Fire TV's placeholder
  tile. The banner was only on `<application>`; older Fire OS launchers read `android:banner`
  from the launcher `<activity>`, so it is set on both now, with banner.png at every density
  (mdpi to xxxhdpi, sips-scaled from the xxhdpi master). If a tile is still generic after an
  update, a stick restart refreshes the launcher's icon cache.
- 0.6.9 (2026-10-16): older Fire Sticks. A friend's stick installed the app but it went black and
  back to home at launch. `minSdk` is 24 and Fire OS 6 (Fire TV Stick 4K 2018, Cube 1st gen) is
  Android 7.1, where `java.time` and `java.util.Base64` do not exist. Core library desugaring is on
  (`isCoreLibraryDesugaringEnabled` + `desugar_jdk_libs` 2.1.5) so the time classes ship inside the
  APK, and Base64 goes through `core/util/B64` (Kotlin's own encoder, tolerant of missing padding).
  Never import `java.util.Base64` or anything else that first appeared in API 26 without a guard;
  `NotificationChannel` is guarded in `Recorder`. There is no API 25 emulator image installed, so
  this is verified only by the dex contents (`j$/time` present, no `java/util/Base64`).
- 0.6.1 (2026-10-15): the user's About line read "100 rows in 28585 ms": the IN-list window query
  let SQLite choose a plan that walked far more than it returned. DB v5 adds the index
  (providerId, gen, epgId, stopEpoch); the store reads one channel at a time through
  `windowBlocking` (`INDEXED BY` that index: equality on three columns, a short range on
  stopEpoch). The sweep runs `PRAGMA wal_checkpoint(TRUNCATE)` when it goes idle. The About
  line now also shows the programme count and the WAL size. If a read is still slow, suspect
  the log file size or a guide import in progress. Measured on the user's Shield, 2026-10-15:
  before, 100 rows in 28,585 ms; after, 100 rows in 207 ms with 953,893 programmes in the table
  and a 0 MB log. The index build itself froze the first launch for about a minute (a migration
  on a ~1M-row table); any future schema change needs a "preparing the guide" screen in front.
- 0.6.0 (2026-10-15): the grid is drawn, not composed. `GuideRow` keeps the channel column as
  composables and paints the cells on one `Canvas` per row (`TextMeasurer`, layouts cached per
  title+width); the whole grid is one focusable node (`gridFocus`) and the cursor is state
  (`cursorRow`, `cursorEpoch`) moved by the screen's key handler: Up/Down wrap and keep the
  time, Left/Right step programmes (`moveTime`) and scroll the timeline only as far as needed,
  Left with nothing before opens the groups, OK selects on key-up, a held OK (repeatCount ≥ 2)
  opens the cell menu, Channel± jump ten rows. No per-cell FocusRequesters, no placeholder
  focus, no watchdog, no parking node; `DetailPanel` reads the cursor. `vm.guideStats` (last
  read ms/rows) shows under Settings › About. The timeline header is unchanged.
- 0.5.8 (2026-10-15): the 0.5.4–0.5.7 store had two callers (the screen and the watch-time
  warm-up) sharing one job, last writer wins, so the screen's rows could be cancelled by the
  warm-up's and sit on placeholders; and its reads queued behind the sweep's writes on Room's
  4-thread executor. Now `ensureGuide` merges every request for the same group into
  `guideQueue` and one `drainGuideQueue` loader drains it nearest-first (only a different group
  cancels); reads go through `programmesManyDirect` → `windowManyBlocking` on Dispatchers.IO;
  the database is WAL with an 8-thread query executor; the sweep waits while `guideLoading`
  and runs two-wide when the guide file is fine (six-wide only when it was refused).
- 0.5.7 (2026-10-15): sweep order is current channel → rows on screen → favourites → the
  rest; six-wide for the urgent set with no pause; a channel whose table came back empty is
  remembered in `meta` as `nolist:<id>` for a day so launches stop re-asking. `Catalog.epgNote`
  says which identity the guide file was accepted as, or every answer ("TiviMate: HTTP 451 ·
  ..."), and the guide header shows it next to the refusal.
- 0.5.6 (2026-10-15): the guide file is retried with other User-Agents when the panel refuses
  it (`Catalog.EPG_AGENTS`: ours, TiviMate, VLC, Chrome, okhttp; 401/403/404/406/429/451 move to
  the next; the one that worked is remembered in `prefs.epgUserAgent`). The OkHttp agent
  interceptor now keeps a per-request User-Agent instead of overwriting it. The sweep fills the
  rows nearest the view first (`ensureGuide(..., near)`), four-wide for what is on screen, and
  an empty row reads "Loading listings…" while `vm.listingsPending` (wide sweep, channel not yet
  reached) rather than "No guide data".
- 0.5.5 (2026-10-15): leaving the app switches it off. `MainActivity.onStop` stops playback and
  `finishAndRemoveTask()` unless one of the app's own child windows was just started (the
  activity notes the time in `startActivity`/`startActivityForResult`: speech recogniser, folder
  picker, VLC, installer), in which case it only pauses. `ACTION_SCREEN_OFF` does the same, so
  the box going to sleep ends the sound at once. `saveProgress` writes on a detached scope so
  the resume point lands after the view model is cleared. `PlayerHolder.stop` clears
  `RecordTee.playingUrl`, so a recording that rode the stream falls to its own download.
  Reminders only fire while the app is open (they never showed from the background anyway);
  recordings are a foreground service and keep going.
- 0.5.4 (2026-10-15): the 0.5.3 store loaded whole groups (a quarter-million rows for "All
  channels" on a 10k-channel provider) and the sweep ran three-wide over everything, rebuilding
  the store per channel: slower than before on the user's box. Now `ensureGuide(group, channels,
  rowLo, rowHi, lo, hi)` loads only the rows near the view (first visible row in steps of 30,
  about 130 rows, plus the top 40) across the time band; scrolling down or sideways loads more;
  rows not yet loaded show the placeholder. The sweep does the current channel, favourites and
  the rows the guide asked for (`guideWanted`) three-wide, then the rest one at a time with a
  400 ms pause, and filled channels fold into the store in 700 ms batches (`flushChangedKeys`).
  `vm.sweepProgress` (done, total) shows as "Loading TV guide · d / t" with an amber hairline in
  the guide header; the guide-file download shows there too.
- 0.5.3 (2026-10-15): guide speed. Guide rows never touch the database or the network. The
  view model keeps a per-group store (`GroupGuide`, LRU of six groups, `vm.groupGuide`):
  `ensureGuide` runs one `windowMany` query for the rows asked for across a band
  six hours behind the view and six ahead (`GUIDE_BAND_BACK/FWD`), widened as the view scrolls
  (the hour the view starts in is the trigger), and a new group cancels a load still in flight,
  so flicking through fifty groups costs one query. The store is warmed for the group on screen
  while the picture plays, so Back draws a full grid on its first frame. Rows compose cells
  only from two hours behind the view to eight ahead. The timeline still spans 48 h back / 24 h
  ahead for catch-up. Per-channel Xtream listings (`get_simple_data_table`) come from the
  background sweep (`startSweep`): current channel → favourites → visible group → everything
  (the last only when the guide file was refused or the table is empty), three at a time, a
  row updates live when its channel is filled (`guideRowChanged`). A refresh Done drops the
  stores and re-sweeps instead of going cold. Coil crossfade is off.
- 0.5.2 (2026-10-15): the Toad, the app's Claude helper. The Anthropic key is the Worker secret
  `ANTHROPIC_KEY` (local copy in `keystore/anthropic-key.txt`, never in the APK). Worker routes:
  `GET /toad/status?id=<friend code>` (enabled + allowed + requests left today), `POST /toad/ask`
  (one sentence + the group names and favourites → `{say, actions[]}` from a fixed menu:
  favourite_add/remove, hide/show_group, hide/show_channel, tune, remind, record, search,
  nothing), `POST /toad/tags` (every live group name → sports/news/kids/movies/series/music/
  adult/foreign/general, cached in KV by the sorted name set for 30 days). Admin page "The Toad":
  on/off, allowed friend codes (empty = every stick), per-stick daily cap (50), model (default
  Haiku 5.5; spend estimate per model in `TOAD_MODELS`), this month's calls and dollars
  (`toad:spend:YYYY-MM`). The TV: `vm.refreshToad()` at root sets `ToadFlag.on`, which adds the
  footprint icon above Settings in `NavStrip` (`stripItems()`); `ui/toad/ToadScreen` (Speak,
  typed field whose keyboard Done asks, phone QR, recent asks, the plan with Do it / Not now);
  `vm.toadAsk` resolves names locally (`toadFindChannel`: exact → `Names.sameTitle` → word
  match, collapsed through Dupes; groups by cleaned name) and builds steps that run only on
  `toadRun`. Phone remote page shows a "The Toad" box when `/state` says `toad:true` → `POST
  /toad` → `RemoteEvent.Toad` → the TV opens the Toad page with the plan (`vm.toadEvents`).
  Group tags land in Prefs per provider (`groupTags`, keyed by category id) and drive Settings ›
  Listings › "Groups by kind" (hide a whole kind) and "Tick the kids groups" in the profile
  editor. Dead-channel reports stay off. Testing: the emulator's friend code must be on the
  allow-list for the icon to appear; take it off again afterwards.
- 0.5.1 (2026-10-15), buddy's notes. Tonight adds "Popular": the code server's `/trending`
  (TMDB trending TV + films for the day, cached in KV six hours, no key on the TV) and
  `buildTonight` keeps a title only when the service carries it (guide programme tonight via
  `Names.sameTitle`, tested, or a series/film in the library); at most four tiles, toggle in
  Settings › Picture (`prefs.tonightPopular`, default on). Series details: resting on an episode
  swaps the left panel to that episode (still, air date, length, plot; falls back to the show's
  summary with a note). Recordings screen is a rail: Recorded (done/failed) and Scheduled
  (booked, running, and the season-pass "Needs a look" rows with Record/Skip); Back on the rail
  leaves, on the list returns to the rail (rail wrapper uses `hasFocus`, not `isFocused`).
- 0.4.2 (2026-10-15): duplicate engine. `core/model/Dupes.kt` (tested) gives a cluster key from
  the stripped name; identical keys = copies, never "starts with". `vm.dupes` clusters the
  channel list (viewer merges join clusters, splits break them, a preferred copy wins, else best
  quality tag); `vm.collapse()` reduces any list to one row per cluster and is applied in
  visibleChannels and search. "Possible duplicates" (same EPG id, different key) are offered in
  Settings › Listings, never auto-merged. Hold OK on a channel → Copies picker / split. All
  choices ride in the sync bundle. The demo carries "Big Buck Bunny FHD" as a second copy.
- 0.4.0 (2026-10-15): Stone Toad branding. The wordmark is `drawable-nodpi/stone_toad_mark.png`,
  cut from the user's artwork as white-on-transparent (`ui/common/StoneToad.kt` tints it); never
  redraw it by hand, the user rejected that. It rides the power-on (`SloopyRoot`, fades after
  2.2 s), sits on About, the welcome window and the admin page. Operator config on the code
  server: `operatorName`, `announcementText/Id` (shown once per id via `prefs.seenAnnouncement`),
  `reportsEnabled` + Telegram/Discord secrets (never in `/config`). Dead-channel reports are
  scaffolded and dormant: the app shows Report only when `reportsEnabled` is true. Prompts set
  `vm.modalUp` so LiveScreen does not steal focus; `ChoicePrompt` re-grabs focus every 250 ms.
- 0.3.9: `CrashLog` keeps the last uncaught exception (scrubbed) in files/last_crash.txt and
  Settings › About shows it under "Last crash" with a Clear button. When a friend reports being
  "kicked out", ask them to read that section. Guide focus: `focusRow` falls back to any cell of
  the target row, then `focusGrid()`; a 400 ms watchdog re-focuses the grid if nothing in it has
  focus while it is the active area.
- 0.3.7: reminders table (`reminders`, DB v4); `vm.dueReminder` is polled every 15 s and
  `SloopyRoot` shows a prompt over any screen (Watch tunes + goHome). Hidden channels live in
  Prefs like hidden groups. Guide window is 48 h back (catch-up within `archiveDays`); rows only
  compose cells within a 6-hour bucket window around the scroll to keep the Shield happy.
  Catch-up: Left/Right ±15 s, RW/FF ±1 min (0.5.1, was 30 s / 2 min), badge shows the time position. Live OK opens the info
  overlay on key-up and the overlay ignores OK for 400 ms, for phone remotes that repeat.
- 0.3.6: `PlayerHolder.player` is rebuilt when Settings › Picture › Buffer changes (small/medium/
  large, default large); it is Compose state so PlayerViews re-attach. Guide re-downloads every
  N hours (Settings › Listings, default 3). External player: Settings › Picture › Player = VLC
  hands every stream to `org.videolan.vlc` via `vm.externalLaunches` (started by the Activity);
  `playVod` returns false when VLC took it so callers skip opening the player screen. Hold menu
  on a live cell and the details screen offer Open in VLC when it is installed.
- Icon strip (0.3.4, `NavStrip` in `ui/common/Rail.kt`): seven drawn line icons at the far left of
  every screen (Guide, Movies, Series, History, Recordings, Search, Settings). Landing on it opens a
  label panel over the content to its right. Guide Back chain is grid → groups → strip → switch off.
  Groups can be hidden: hold OK on a group → Hide; Settings › Listings › Hidden groups → Show.
  Hidden groups drop out of the guide, channel list and search; the set rides in the sync bundle.
- Guide layout (0.3.2): the groups panel is always visible. Resting on a group for 220 ms previews
  it on the right; OK moves the cursor into the channels with the group still marked; Back returns
  the cursor to the groups. Every row draws a focusable placeholder cell while its listings load
  (`onLoaded` hands the cursor to the real cell), so the cursor can never be stranded.
- Provider names are cleaned at import (`core/model/Names.clean`, with tests): "##### X #####" → "X".
  Existing rows pick it up on the next channel refresh; the guide also cleans at display time.
- Hold OK on a guide cell or a search result = menu (watch, record with 2/15/60 min padding,
  favourite). Recordings start a minute early. Live opened from search keeps search on the back
  stack so Back returns to the results; the query lives in `vm.lastSearch`.
- First run with no providers: `ProviderScreen` shows the "Add your service" popup with the code
  field focused; Back dismisses it to the plain form.
- Remote Menu key in the guide = quick sort (groups A–Z / provider order; channels by number / name).
- Local code server for tests: `cd codes && npx wrangler@4 dev --local --port 8787 >| /tmp/wrangler.log`
  (zsh noclobber: use `>|`), `adb reverse tcp:8787 tcp:8787`, Settings › Providers › code server
  `http://127.0.0.1:8787`. Deploy with `npx wrangler@4 deploy` from `codes/`.

## Linux desktop build (branch `desktop`, since 2026-11-28)
`desktop/` compiles the Android app's sources unchanged with Compose Multiplatform: video on libmpv
(JNA, software render API into Skia bitmaps, GPU decode via `hwdec=auto-copy-safe`), vault key in
the desktop keyring via `secret-tool`, Room on bundled SQLite. See `desktop/README.md`. Rules:
never edit `app/` for the desktop; add a shim in `desktop/src/shims` or a `*Desktop.kt`
replacement (listed in `replacedOnDesktop`). The desktop Updater never offers updates, so the
Android release channel (`sloopytv.apk`) is untouched. Test with throwaway `XDG_DATA_HOME` /
`XDG_CACHE_HOME` and `SLOOPY_TEST_DEMO=1`, never the user's real login (same connection-limit rule
as the emulator), and drive it through `SLOOPY_TEST_KEYS` rather than focusing the window (focusing
it hands the user's own keystrokes to the app). Capture with `grim -T <stableId from hyprctl clients>`
and `SLOOPY_RENDER_API=SOFTWARE` (the GL path stops drawing on a hidden workspace). Don't
`pkill -f` a pattern that appears in your own command line; kill by `jps` PID.

## TV input conventions
- Text fields (`Field` in `ProviderScreen.kt`) are two-stage: the row takes D-pad focus, OK opens the keyboard.
  The TV keyboard is a floating window that eats the Back that closes it and reports no IME inset.
- Screens that need D-pad keys at the root must own focus (`LiveScreen` retries `requestFocus`).

## Voice
Five touches of copy, no more: HANG ON (buffering), HANG ON SLOOPY (reconnecting), "Nothing on."
(empty search), "Stay tuned" (quit button), TV-menu headings in Settings (PICTURE, LISTINGS,
PARENTAL). Everything else, especially errors and the provider form, stays dead straight.
No O-H-I-O chant or team references in copy: the user turned that down. Since 0.6.28 the one
Ohio nod is visual, not words: `ui/common/HangOn.kt` draws the real state boundary (us-atlas
states-10m, 116 points, embedded as a Kotlin list) with a scarlet dot (0xFFE0282E, the one
non-amber accent, at the user's request) running round it under a big centred HANG ON SLOOPY,
for buffering and reconnecting alike since 0.6.29; the small line underneath tells them apart.
Buffering waits 1.2 s before showing it so channel changes never flash it.

## Releases
Use `scripts/release.sh <version> "<notes>"`; never hand-bump without it (versionCode is derived
from the version and must only rise). The updater (`update/Updater.kt`) keys on the asset name
`sloopytv.apk`. Debug builds read `files/update_api` for a local manifest; the updater test
(`adb reverse tcp:8099`, python http.server with latest.json + a debug APK) is in the session notes.

## Code server
KV free plan: 1,000 writes/day; the day resets at 00:00 UTC (8 pm Eastern), so a morning
warning covers the previous evening's viewing. Second 50% warning on 2026-10-17 at 11:20 am:
every channel change touches History, which is in the backup bundle, so each stick uploaded a
backup up to once a minute all evening, plus presence every two minutes. Since 0.6.12 automatic
backup uploads are 15 minutes apart (`SYNC_GAP_MS`; a pending one is flushed from `onCleared`
on `detachedScope` so switch-off never loses it) and presence is rewritten only when four minutes
old, or ninety seconds old and the channel changed (TTL 600). Budget: a stick costs at most ~4
backups + ~15–40 presence writes an hour while on. The KV Metrics chart (dash → Workers KV →
CODES → Metrics, "Request count") showed the real loop on 2026-10-17: a flat 60 writes/hour with
no reads from 6 pm to 1 am. The change watcher merged raw `Prefs` flows, which emit on every
DataStore edit, and each upload's `setSyncedAt` was such an edit, so every upload scheduled the
next. 0.6.13 wraps every source in `distinctUntilChanged()` and drops the initial emissions, so
only a real change uploads. Rule: never put a raw `ds.data.map` flow or a Room flow into a
trigger without `distinctUntilChanged()`. Cloudflare warned at 50% on 2026-10-16 with ~550 requests/day:
the rate limiters wrote a KV mark per request. Since then (`memLimited`) limits live in isolate
memory, presence (`/friends/me`) is rewritten only on a channel change or after two minutes
(TTL 300 s), and every counter/cache put is `.catch(() => null)` so a quota miss degrades instead
of failing the request. Remaining writers: login code mint/redeem, sync put, config, poster and
trending caches, Toad counters, presence. If the group turns on friends presence at scale, the
Workers Paid plan ($5/mo, 1M writes/day) is the answer, not more trimming.
Admin page sign-in (2026-10-20): the buddy pasted the password and Open did nothing. The real
cause: since 0.6.25 the "Sports lineups" viewer script carried `"\n"` written into the Worker as a
real line break (the page is a JS template literal, so `\n` in index.js becomes a newline in
the served page), a syntax error that stopped the whole admin script, so no button worked. Fixed
by writing `\\n` in index.js. `signIn()` also strips pasted line breaks and spaces, shows
"Checking…" and any error, and Enter submits. Rule: inside the admin HTML template every escape
is doubled (`\\n`, `\\r`, `\\d`), and after any admin page change run:
`curl -s <worker>/admin | python3 -c 'import re,sys;print(";".join(re.findall(r"<script>(.*?)</script>",sys.stdin.read(),re.S)))' > /tmp/a.js && node --check /tmp/a.js`.
`codes/src/index.js` (Cloudflare Worker, KV `CODES`, secret `ADMIN_PASSWORD`). Local run:
`cd codes && npx wrangler@4 dev --local --port 8787` with `.dev.vars` holding the password;
`adb reverse tcp:8787 tcp:8787` and set Settings › Login code server to `http://127.0.0.1:8787`.
The TV-side decrypt (`pair/CodeClient.decrypt`) has a unit test against a Worker-produced blob.
On the provider screen, Right from the Xtream/M3U buttons is wired to the code field with
`focusProperties`; geometric focus search did not find it.

## Pairing test without a phone
`adb forward tcp:8765 tcp:8765`, `curl http://127.0.0.1:8765/` for the salt, read the code
from `adb shell uiautomator dump`, then run tweetnacl under macOS `jsc` to derive the key and
seal a payload, and POST it to `/pair`. The scratch script from the first build lives only in
the session; rebuild it from `PairPage.kt`'s JavaScript if needed.
