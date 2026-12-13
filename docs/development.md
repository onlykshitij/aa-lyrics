For installation and everyday use, see the [main guide](../README.md). This reference keeps the detailed notes on architecture, builds and device testing.

# LyricDrive

LyricDrive shows synced karaoke lyrics on the Android Auto display for whatever another app is playing, such as Symfonium, Spotify, YouTube Music, Metrolist, Deezer, Tidal or a local player. LyricDrive never plays audio. It reads the system media sessions, finds lyrics and draws them in time with the song.

This is a fork of [IAmCosmin-YT/aa-lyrics](https://github.com/IAmCosmin-YT/aa-lyrics), made for listening in Symfonium from an Emby server. It adds an Emby lyrics source, a per-song switch between Emby and online lyrics, a cover panel with playback controls on the car screen, and an "Open lyrics?" prompt on the car display.

## Two car surfaces

Android Auto runs one navigation app at a time. LyricDrive has two kinds of car view:

| | Media-card mirror (`LyricsMirrorMediaService`) | Animated lyrics (`LyricsWeatherCarAppService`, `LyricsCarAppService`) |
|---|---|---|
| Runs next to Google Maps or Waze | Yes, as Android Auto's media card or split-screen rail | Yes in Beside Maps mode. Full screen mode takes the navigation slot. |
| What you see | The current lyric line as the track title, song and artist as the subtitle, album art | The animated karaoke view with a moving gradient and word fill. Wide screens add the [cover panel](#car-layout). |
| Controls | Play, pause, skip and seek go to the real player | Tap a line to seek, swipe or pan to browse, the action strips, and the cover panel's previous, play/pause and next buttons |
| Distribution | Media variant. An adb or APK install works. | Car variant. In a car, Android Auto lists it only when the Play Store is the recorded installer and adb didn't request the install. |

Android Auto's Unknown sources developer setting only unlocks sideloaded media apps. In a car, Android Auto lists a Car App Library app, such as the animated car view, only when Android records the Play Store as "Installed by" and something other than the adb shell as "Requested by". A Google Play testing track does that, and so does opening the package installer from adb. See [Installing the car variant without Google Play](#installing-the-car-variant-without-google-play). The Desktop Head Unit accepts the shell as "Requested by", so `adb install -i com.android.vending` passes there and fails in a car.

After a plain adb or APK install, choose Settings > Android Auto > Where the lyrics appear > Media player. That mode is Android Auto's own player next to Maps, with a live lyrics card as the album art. The card shows the blurred cover, the current line with a word-by-word fill, and the next line. Reconnect the phone to the car after switching.

## Car layout

On wide car screens, where the lyrics area is more than 1.4 times as wide as it is tall, a cover panel sits to the left of the lyrics. It shows the cover, title and artist, a progress bar with elapsed and total time, previous, play/pause and next buttons, and a `Lyrics: <source>` label that names where the shown lyrics came from. The panel shows whether the car is parked or moving. The setting is Settings > Android Auto > Album cover panel. Upstream called it "Full screen when parked", and the preference field is still `fullScreenWhenParked`.

The cover is at most 36% of the panel area's width, and takes the height left after what sits under it. The title and artist sit on the bottom of the cover over a dark fade, and their size grows with the cover: 7.5% and 5.5% of its side, at least 22 and 17 dp and at most 34 and 25 dp, so about 29 and 21 dp in full screen. A title wider than the cover scrolls left in a loop like a music app's marquee: a 2.5 s rest, then 32 dp/s, with a second copy 48 dp behind (`marqueeOffset`). The frame loop stays at full rate while it scrolls. Beside Maps the progress row, controls and source label go under the cover (122 dp). When that would leave the cover limited by height rather than width, as in full screen (`LyricsPainter.controlsOnTap`), only the `Lyrics: <source>` label stays under it (26 dp). The time row and buttons then rise into the bottom of the cover for 5 s after any tap, under the title and artist in the same order as beside Maps, over a deeper fade (`LyricsController.controlsUntil`, fading out over the last 0.4 s), and a 4 dp bar along the cover's bottom edge shows progress in between. The panel is the cover plus 12 dp on each side, so the lyrics start right after it. On a 1920x720 car screen at 240 dpi the cover is 579 px in full screen and 367 px beside Maps, where the width limits it. The car draws lyrics 1.15 times the phone's size (`textScale` in `LyricsSurfaceRenderer`), and `LyricsController` scales them further with the lyrics column's width, from 1 at 560 dp up to 1.6 at 896 dp. Full screen on that car gets 1.35; beside Maps stays at 1.

`LyricsPainter` draws the three buttons on the surface and keeps their rectangles. `LyricsController.onTap` checks those rectangles before the lyric rows and calls `SceneSource.skipToPrevious`, `togglePlayPause` or `skipToNext`. Beside Maps the buttons stay on screen, while the host's action strip hides after a few seconds. In full screen they show with the strip after a tap, and their rectangles are set only while they are at least half visible, so a tap on the bare cover only reveals them.

The action strip that appears on a tap holds Queue and Library (`BrowseScreens.kt`) and the follow button, since the panel already has the transport controls. `QueueScreen` is a `ListTemplate` of the followed player's `MediaController` queue from the active item on, limited by `ConstraintManager`'s list limit; a tap calls `skipToQueueItem` and pops back. Symfonium shares its queue only with Settings > Playback > Advanced > Expose media session queue on. `LibraryScreen` connects a `MediaBrowserCompat` to the player's `MediaBrowserService`, which the manifest's `<queries>` entry makes visible, and shows one level per screen. A playable item calls `playFromMediaId` and returns to the lyrics. A player that refuses the connection gets a message. Whether Symfonium allows other apps to browse its library hasn't been confirmed.

Android Auto shrinks the visible area for a few seconds while its action strips show at the top and on the right. The panel uses `panelArea` instead. Its left edge is the stable area's, and its other three edges keep the host's bottom margin, which is where the visible area ends once the strips hide. The left edge can be much further in, for example beside Android Auto's media card, so it doesn't set the right margin. The panel keeps its size when the strips appear and disappear. The lyrics use the stable area from `SurfaceCallback.onStableAreaChanged` instead of the visible area. The host keeps the stable area clear of its strips whether or not they show, so the lyrics neither jump nor sit under the buttons; before the host reports it, the visible area is used. Beside the cover panel the lyrics fill the rest of `panelArea` instead, so the current line is centered with the cover and lines use the room the host keeps for its buttons (132 px at the top and 114 px on the right on a 240 dpi car screen). Those edges don't move either. A long line near the top or bottom can sit under the host's buttons for the few seconds they show. On the Desktop Head Unit with a 770x480 surface the stable area is (12, 88) to (682, 468), while the visible area switches between that and (12, 12) to (758, 468). The "Searching" and "No lyrics found" messages are centered vertically on `panelArea`, so they line up with the middle of the cover panel and not with the stable area, whose top is lower.

## Driving behaviour

LyricDrive treats the lyrics as glanceable now-playing metadata. Auto-scroll, line transitions and the word-by-word fill keep running while the car moves. LyricDrive does not try to get around the host's driver-distraction rules, such as template limits and restricted-state handling.

The car view behaves the same parked or moving. Moving no longer turns off scrolling, flinging or pan mode, no longer tones down the beat pulse or the party effects in the background, and no longer forces auto-follow back on. Only the opt-in Compact layout depends on speed. With Settings > Android Auto > Layout while driving set to Compact, the view switches to the previous, current and next lines above 0.5 m/s, with no blur and maximum contrast. Tap-to-seek and the playback controls stay available.

Speed comes from `CarHardwareManager` through `CAR_SPEED`. If the host does not report speed, release builds assume the car is moving and debug builds assume it is parked, so you can test everything on the DHU.

## Architecture

```
core/   (pure Kotlin/JVM, unit-tested)
  model/      TrackMetadata, PlaybackSnapshot, Lyrics, LyricLine/Word, LyricsState
  lrc/        LrcParser: line and enhanced word timing, repeated tags, [offset:]
  sync/       PlaybackClock (elapsedRealtime interpolation), LyricsTimeline (O(log n) lookups,
              fractional fill), SyncEngine (frame ticker, boundary-sleeping line flow), LyricsEnergy
  match/      TrackNormalizer (YouTube titles, "- Topic"/VEVO, feat., remaster), MatchScorer
  domain/     LyricsSource (authoritative, enabledFor), LyricsRepository (authoritative sources,
              then the cache, then the other sources; negative cache; transient errors not cached),
              LyricsPipeline (400 ms debounce, flatMapLatest, re-run when a song's source is
              switched, retry on reconnect with backoff)
  embedded/   EmbeddedLyricsReader: ID3v2.3/2.4 SYLT/USLT, FLAC Vorbis comments

app/    (Android)
  data/media    MediaSessionObserver: MediaSessionManager and OnActiveSessionsChangedListener,
                MediaControllerCompat callbacks, picks the playing session
  data/remote   EmbyLyricsSource, LrclibClient (/api/get, /api/search), LrclibLyricsSource
  data/local    Room cache (LyricsDatabase, RoomLyricsCache)
  data/embedded MediaStore lookup and the core reader
  data/net      ConnectivityObserver
  data/settings SettingsRepository: preferences, per-song offsets, onlineLyricsSongs
  domain        NowPlayingSession: one shared state (track, lyrics, timeline, clock, palette)
  service       LyricsNotificationListener (grants session access), LyricsMirrorMediaService
  render        LyricsController (frame logic, SpringAnimation/FlingAnimation scrolling, taps),
                LyricsPainter (lyrics and cover panel), shared by the phone and the car
  car           CarAppService/Session/Screen, LyricsSurfaceRenderer (Choreographer loop),
                DrivingStateMonitor, AndroidAutoComponents, CarLyricsPrompt, CarDiagnostics
  ui            Compose phone UI: LyricsScreen, SettingsScreen, OnboardingScreen, LyricsCanvas
```

### Lyrics priority

`LyricsRepository.lyricsFor` asks in this order:

1. Authoritative sources, which means Emby. The repository asks them before the Room cache, and a hit ends the search.
2. The Room cache.
3. Word-synced sources: BetterLyrics (`lyrics-api.boidu.dev`, TTML, then its KuGou endpoint), Apple Music through Paxsenix (`lyrics.paxsenix.org`, with the track ID from Apple's public iTunes Search API, the same source Metrolist uses), Unison (`unison.boidu.dev`, by YouTube video ID when the player exposes it) and LyricsPlus, whose server is configurable.
4. LRCLIB, first `https://lrclib.net/api/get` with title, artist, album and duration, then `/api/search` ranked by similarity, duration and sync.
5. YouTube Music (`YouTubeMusicSource`), through the unofficial InnerTube API at `music.youtube.com/youtubei/v1`. It uses the player's YouTube video ID when there is one, else a song search with the web client. The `next` call gives the lyrics tab's browse ID, and a `browse` call with the `ANDROID_MUSIC` client returns `timedLyricsModel` lines. The web client gets untimed lyrics only. A "♪" line becomes an empty LRC line, which the timeline treats as an instrumental break.
6. NetEase Cloud Music (`NetEaseSource`), through the unofficial `music.163.com/api/search/get` and `/api/song/lyric` endpoints with a `Referer` header. NetEase puts credits on timed lines with Chinese labels (作词 lyricist, 作曲 composer, 制作人 producer), even for Western songs, so lines whose label before the colon contains CJK characters are dropped. A "no lyrics" or "pure music" answer counts as a miss, so later sources still run.
7. Embedded tags in local files.

Both new sources rank search results with `rank()`, which adds a title check (similarity of at least 0.6) to `MatchScorer`. The scorer alone accepts a different song by the same artist when that song has lyrics. `NetEaseYouTubeMusicTest` covers the parsers and the ranking with invented lyrics.

`LyricsSource` has two members for this. A source with `authoritative = true` goes first, as above. `enabledFor(track)` returns false to skip a source for one track. Online sources run only when Emby answers with a miss or cannot be reached. The repository uses a cached Emby copy only while Emby is enabled but unreachable. When Emby answers, its fresh result wins, and when Emby is off for a song the repository skips the cached Emby copy.

When nothing is found, the result depends on what the sources answered. If a source failed with a retryable error and no source answered, the repository returns `Unavailable`. The UI then shows title and artist with an "offline" notice and retries when the network comes back. If one source failed with a retryable error while another answered `Miss`, the repository returns `NotFound` and does not cache it, so the next lookup asks again. Upstream returned `Unavailable` in that case, and the UI showed "offline".

### Emby lookup

`EmbyLyricsSource` reads the server URL and API key from Settings > App > Lyrics sources and sends the key in the `X-Emby-Token` header. It adds `/emby` to the server URL when the URL does not end with it. Emby serves lyrics as Subtitle streams on audio items. The lookup has these steps:

1. Search audio items with `SearchTerm` set to the track title.
2. Drop results whose title similarity to the query is below 0.6, then let `MatchScorer` pick the best one. The shared scorer alone would accept a different song by the same artist.
3. Pick the item's lyrics stream: an `lrc` stream if there is one, otherwise the first Subtitle stream.
4. Fetch `/Items/{id}/{mediaSourceId}/Subtitles/{index}/Stream.lrc`. For an external .lrc file this returns the file unchanged, word timing included.
5. If that returns nothing, fetch `Stream.js`. Embedded lyrics only convert to this format: `TrackEvents` with start times in 100 ns ticks. The body starts with a UTF-8 BOM, which the source strips before parsing. `EmbyLyricsSource.eventsToRaw` turns timed events into LRC and untimed ones into plain text.

An `IOException` or an HTTP 5xx status is a retryable error, which the repository treats as "Emby unreachable". An HTTP 4xx status or malformed JSON is a miss.

### Per-song source switch

`SettingsRepository.onlineLyricsSongs` holds the normalized track keys (`TrackNormalizer.cacheKey`) of songs the user switched from Emby to online lyrics, stored in the `online_lyrics_songs` preferences file. `EmbyLyricsSource.enabledFor` returns false for those songs. `LyricsPipeline.states(tracks, online, switchedSongs)` combines the current track with that set, so flipping the current song re-runs the lookup. `NowPlayingSession.toggleLyricsSource()` does the flip. The swap button sits in the car's map action strip and in the phone header. Both appear only when an Emby URL and API key are set.

### Sync

The playback position is `position = last_reported + (elapsedRealtime − last_update) × speed`, computed on every VSync frame with Compose `withFrameMillis` on the phone and `Choreographer` on the car surface. Every PlaybackState change, such as a seek, pause, buffering or a speed change, re-bases the clock. Tapping a line calls `transportControls.seekTo()` and moves the local clock at the same time, so the UI jumps without waiting for the player.

### Visuals

The Palette API takes colors from the album art. They become four drifting radial blobs under a GPU blur (`RenderEffect` or `Modifier.blur`, API 31 and later) and a dark scrim. Drift speed scales with lyric density and slows while paused. The active line is bold, fully opaque and glows. Other lines are at 85% scale and 40 to 50% opacity, and progressively blurred. A spring scrolls the active line to the optical center. Word timing gives a continuous left-to-right fill across wrapped lines.

### Touch

Rows are at least 64 dp tall and show ripple feedback. Dragging the list pauses auto-scroll. It resumes 4 s after release, or at once when you tap the "Resume auto-scroll" pill.

## Duets and backing vocals

- Enhanced LRC prefixes `v1:`, `v2:` and `v1000:`, TTML `ttm:agent` and LyricsPlus singer fields mark who sings. When a song has both singers, singer 1 is aligned left, singer 2 is aligned right with its own highlight color, and lines they sing together are centered.
- Backing vocals come from `[bg: …]` lines, TTML `x-bg` spans, LyricsPlus and Paxsenix background syllables, and any part of a line in parentheses. Each becomes a smaller, subdued sub-line under the main line, animated with its own timing. A line that is entirely in parentheses gets that style too.
- A line stays lit until its last word or backing vocal ends, even after the next line has started. Overlapping duet lines therefore animate together, and the view centers on both.

## Settings

Open settings with the ⚙ button in the phone app. They apply to the car screen too. The phone and the car draw with the same renderer in `render/`, so every option below looks the same on Android Auto. The settings screen has a live preview at the top.

- The themes are Prism (hue-cycling vivid mesh), Pulse (saturated album colors that swell with the vocals), Neon (light bands sweeping across dark), OLED minimal (true black, grey text, no glow), High contrast (black, white text, yellow highlight, no blur), Paper (light background and dark text for bright daylight), Cover blend (the default, blurred cover art in slowly rotating discs that blend into each other), album colors (moving or still), blurred album art, Spectrum, Lofi vinyl (grain, vignette, spinning record), Disco (cycling neon, spotlights, pulses on sung words) and Black (OLED).
- Every animation style runs on one kinetic letter engine with its own physics profile. Each letter fills softly. Each syllable swells and tilts on impact, with damping. Letter spacing widens while a word is sung. Sustained notes get a hold state: a horizontal stretch, a gentle pulse and glow, then a spring back instead of a snap. Multi-syllable words build up with a wave, and the swell pushes neighbouring text aside while respecting left, center or right alignment. The styles are Expressive (the default, Metrolist-style and the strongest), Beautiful, Fluid (soft wipe, sung words float up, held notes swell and glow), Karaoke (outlined text, crisp wipe), Bouncing ball, Typewriter (letter by letter), Cinematic (two subtitle lines), Glance & drive and Single line with a progress bar. Beautiful is inspired by the Beautiful Lyrics Spicetify extension. Each syllable swells, lifts and glows as a soft gradient sweeps across it, long held notes animate letter by letter, and instrumental breaks show three filling dots that breathe and shrink away before the vocals return. Fill fronts are soft gradients on the glyphs, with no clipping rectangles.
- The letter engine and Typewriter draw one UTF-16 character at a time, which breaks text that needs shaping: Indic vowel signs and conjuncts showed as ◌ on the sung line. `needsShaping` (combining marks, format characters such as ZWJ, surrogate pairs, and the Arabic, Syriac, NKo and Mongolian scripts) sends such lines to the soft wipe, which draws whole wrapped lines with a gradient front. Those lines lose the per-letter motion.
- The highlight colors are Auto (from the theme), Album opposite (the complementary hue), White, Amber, Crimson, Ice blue and Emerald.
- Word timing is Auto, Real only or Off. Auto uses real word timestamps when the source has them, for example TTML or enhanced LRC, and estimates them otherwise. The header shows which kind you are seeing.
- Brightness is Auto (the car night signal or the phone's dark mode), Light sensor (the phone's sensor picks day, dim for tunnels and overcast skies, or night), Always dark or Always bright.
- Sync keeps an audio delay for each output (Android Auto, Bluetooth, wired, speaker), which LyricDrive detects automatically, plus per-song nudges from the sync button on the lyrics screen. For line-synced lyrics, LyricDrive estimates word timing from syllables at a rate it measures per song.
- Android Auto > Layout while driving is Same as phone (the default, with every line, blur, word sync and all animations) or Compact (previous, current and next line only). Moving no longer turns off drag-to-browse.
- Android Auto > Album cover panel shows the [cover panel](#car-layout) on wide car screens, parked or moving.
- App > Lyrics sources holds the Emby server URL and API key and the LyricsPlus server.

LyricDrive limits Disco pulses to 3 per second, parked or moving. Players don't share their audio, so Spectrum and Disco follow the word onsets in the lyrics, not the actual waveform.

## Permissions

- `INTERNET` and `ACCESS_NETWORK_STATE`, for Emby and the online lyrics sources.
- Notification access, through `BIND_NOTIFICATION_LISTENER_SERVICE` on the listener service. This lets a normal app read other apps' media sessions.
- The manifest declares `MEDIA_CONTENT_CONTROL`, but it is a signature or privileged permission, so only a system-image build gets it.
- `READ_MEDIA_AUDIO`, optional, for embedded lyrics in local files.
- `androidx.car.app.NAVIGATION_TEMPLATES`, `ACCESS_SURFACE` and `CAR_SPEED`, for the car surface and vehicle speed.
- `POST_NOTIFICATIONS`, for the "Open lyrics?" prompt. `MainActivity` requests it on Android 13 and later.

## Crash recovery

`CarDiagnostics.checkPreviousNativeCrash` still records the last native process exit (API 30 and later) in car diagnostics, which the phone's Settings shows. It no longer sets the `pending_crash` recovery flag. The car process also reports foreground importance (100), and after a car crash the recovery screen's safe graphics would reset the user's theme. `CrashReporter`'s launch marker still catches phone UI startup crashes. See [crash-review.md](crash-review.md) for past crash investigations.

## Build

```
./gradlew :core:test                 # pure-Kotlin unit tests
./gradlew :app:testCarDebugUnitTest  # Robolectric app and render tests
./gradlew :app:assembleCarDebug      # app/build/outputs/apk/car/debug/app-car-debug.apk
./gradlew :app:assembleMediaDebug    # media variant
```

To build both flavors in one command, add `--max-workers=1`: their Room schema exports share a folder and collide otherwise (see crash-review.md).

The build needs JDK 17 or later and the Android SDK with compileSdk 35. CI runs these commands and `python3 tools/check_icu_regex.py` on every push.

`gradle.properties` turns on `org.gradle.parallel`, the build cache (`org.gradle.caching`) and the configuration cache (`org.gradle.configuration-cache`), and gives Gradle a 6 GB heap (`-Xmx6g`). Robolectric startup takes most of the app test time, so `app/build.gradle.kts` sets `maxParallelForks = 4` to spread the test classes over four JVMs.

`RepositoryTest` in `core` covers the Emby priority rules and the `NotFound` result when one source fails while another misses. `EmbyEventsTest` in `app` covers the `Stream.js` to LRC conversion.

## Lyrics in the car

Android Auto reads the app types an APK supports from a static XML file, so CI builds two variants of the same app. Install one of them.

| | car variant (`LyricDrive-car-N.apk`) | media variant (`LyricDrive-media-N.apk`) |
|---|---|---|
| Car screen | Animated lyrics with the same renderer as the phone | Android Auto's own player, with the lyrics card as the cover |
| Beside Google Maps | Yes. Beside Maps mode registers as a weather app, so Maps keeps navigating and the lyrics get their own split pane on wide screens. | Yes, as the media card |
| Instead of Maps | Full screen mode, as a navigation app | Not available |
| Install | The package installer opened from adb with the Play Store as installer, or Google Play | adb or APK install works |

The Beside Maps approach, a weather-category app drawing on a full-bleed `NavigationTemplate` surface, follows [MyCar](https://github.com/mstipanov/MyCar) (MIT), which does the same for a screen mirror. Android Auto only lists Car App Library apps from a trusted installer. Unknown sources covers only media, messaging and parked apps ([Android for Cars: testing](https://developer.android.com/training/cars/testing)).

### Modes and car services

`AndroidAutoComponents` enables the car services that match the mode:

| Mode | Enabled services |
|---|---|
| Beside Maps | `LyricsWeatherCarAppService` |
| Full screen | `LyricsCarAppService` and `LyricsWeatherCarAppService` |
| Media player | `LyricsMirrorMediaService` |

Full screen keeps the weather twin enabled because Android Auto does not show notifications from a navigation-category app that is not navigating, and the "Open lyrics?" prompt goes through the weather twin. Full-screen mode therefore shows two launcher entries, "LyricDrive" and "LyricDrive Full screen".

`AppGraph` applies a mode change only while Android Auto is disconnected, based on `CarConnection.type`. Swapping services while connected killed the car screen with "LyricDrive has encountered an unexpected error". Android Auto reads the services again when it next connects. In full-screen mode, Android Auto restores LyricDrive on the next connection like any last-used navigation app.

### Open-lyrics prompt

`CarLyricsPrompt` posts an "Open lyrics?" notification with a `CarAppExtender`, once per song. It does so only while Android Auto is projecting, music is playing, LyricDrive's car screen is not visible, and the mode is Beside Maps or Full screen. The notification times out after 30 s.

- Yes is a `CarPendingIntent` for the weather twin, so LyricDrive opens beside Maps in either mode. In full-screen mode, the full-screen view stays one tap away through the "LyricDrive Full screen" launcher entry.
- No is a broadcast to `CarLyricsPrompt.NoReceiver`. After it, the prompt stays quiet until the phone disconnects from Android Auto and reconnects, so skipping songs doesn't bring it back.
- Without a tap the prompt disappears after 30 s, and the next song asks again. Each song is asked at most once per connection.

A build that handed Yes over to the full-screen service (`CarContext.startCarApp`, then `finishCarApp` on the twin) was tried on the Desktop Head Unit and removed. Android Auto returned to the previous screen, often the app launcher, which covered the full-screen view, and it left no way to keep Maps and lyrics side by side.

The notification channel has importance LOW on the phone, and `CarAppExtender` raises it to HIGH in the car. The prompt needs `POST_NOTIFICATIONS`, which `MainActivity` requests.

### Installing the car variant without Google Play

Android records two fields for each install, both shown on LyricDrive's Settings > Android Auto card. "Installed by" (`installingPackageName`) is the app that did the install. "Requested by" (`initiatingPackageName`) is the app that asked for it. In a car, Android Auto lists the car variant only when "Installed by" is the Play Store and "Requested by" isn't the adb shell (`com.android.shell`). `InstallSource.androidAutoReady` encodes that rule for the card.

`adb install -r -i com.android.vending` sets "Installed by" and leaves the shell as "Requested by". The Desktop Head Unit accepted that, so development testing passed. On the first drive in a car (USB, head-unit protocol 1.5), Android Auto never listed or bound LyricDrive and dropped its "Open lyrics?" notifications, across four connections. Google's [testing guide](https://developer.android.com/training/cars/testing) says Unknown sources doesn't apply to Car App Library apps in real vehicles.

The fix is to open the system package installer from adb and ask it to record the Play Store. The installer accepts that request from adb because the shell may install apps. [UnknownAuto](https://github.com/GitMag/UnknownAuto) does the same through Shizuku. In bash or zsh:

```sh
adb push app/build/outputs/apk/car/release/app-car-release.apk /sdcard/Download/LyricDrive-car.apk
ID=$(adb shell content query --uri content://media/external/file --projection _id --where "_display_name=\'LyricDrive-car.apk\'" | sed -n 's/.*_id=\([0-9]*\).*/\1/p')
adb shell am start -f 0x10008000 -a android.intent.action.INSTALL_PACKAGE -p com.google.android.packageinstaller \
  -d content://media/external/file/$ID -t application/vnd.android.package-archive --grant-read-uri-permission \
  --ez android.intent.extra.NOT_UNKNOWN_SOURCE true --es android.intent.extra.INSTALLER_PACKAGE_NAME com.android.vending
adb shell rm /sdcard/Download/LyricDrive-car.apk   # after tapping Install or Update on the phone
```

An `adb push`ed file appears in `content://media/external/file` but not always in `media/external/downloads`, so the lookup uses the first. On a OnePlus 11R with Android 16, the result was "Installed by" `com.android.vending`, "Requested by" `com.google.android.packageinstaller` and originating package `com.android.shell`. An update this way keeps LyricDrive's settings, and with this record the car listed LyricDrive. `-f 0x10008000` (`FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK`) opens the installer in a new task. Without it, a second install soon after the first brought the earlier installer task to the front, and the new APK never opened. Google Play Protect may ask to scan a new local build before it installs. Install while Android Auto is disconnected. [crash-review.md](crash-review.md) explains why.

Methods that didn't work on that phone:

- `adb shell cmd package set-installer dev.lyricdrive com.android.vending`, which upstream's steps use, fails with "Caller does not have same cert as new installer package". Xiaomi and HyperOS block it too.
- LyricDrive > Settings > Android Auto > Install APK as Play Store opens the package installer from LyricDrive. The installer ignores the Play Store request from a regular app and records itself as "Installed by". It does replace the shell as "Requested by".

UnknownAuto reports that Android 14 and older refuse an install the shell starts this way, and it works around that from Shizuku. [KingInstaller](https://github.com/fcaronte/KingInstaller) has a root method.

### Installing the car variant with Google Play Internal App Sharing

You can also upload `LyricDrive-car-N.apk` at <https://play.google.com/console/internal-app-sharing> and add yourself as uploader and tester. In the Play Store's settings, tap Play Store version 7 times under About, then turn on Internal app sharing. Uninstall the old copy and install from the link.

### Play Store app bundle (testing tracks)

In this fork the same key signs the published APKs. When the secrets below exist, CI builds release APKs of both variants, signs them with the key and publishes them; pull requests can't read secrets and get debug builds. Play testing tracks, internal or closed, need an Android App Bundle signed with an upload key. CI also builds `LyricDrive-car-N.aab`, a release build of the car variant in the artifact `lyricdrive-car-aab-N`. The secrets live under Settings > Secrets and variables > Actions:

| Secret | Value |
|---|---|
| `UPLOAD_KEYSTORE_BASE64` | the upload keystore (`.jks`), base64-encoded on one line |
| `UPLOAD_KEYSTORE_PASSWORD` | keystore password |
| `UPLOAD_KEY_PASSWORD` | key password (same as above for PKCS12) |
| `UPLOAD_KEY_ALIAS` | the key alias (`lyricdrive` in this fork) |

Sign every build with the same key, and keep the `.jks` file and its password safe. A build signed with another key can't update an installed app without an uninstall, which clears its settings. The version code is the CI run number, so you can upload each run as a new release.

In Play Console:

1. Create the app.
2. Open Testing > Internal testing and create a release.
3. Upload the `.aab` and add yourself as a tester.
4. Open the opt-in link on the phone and install from the Play Store.

If Play Console asks, enable Android Auto under Setup > Advanced settings > Form factors.

## Testing on the Desktop Head Unit (DHU)

1. Install the DHU from Android Studio > SDK Manager > SDK Tools > Android Auto Desktop Head Unit Emulator. It installs to `$ANDROID_SDK_ROOT/extras/google/auto/`.
2. Install the car APK on a phone, or a Google Play emulator image, that has Android Auto. Disconnect Android Auto first. This command is enough for the DHU, but a car then hides the app. For a phone you also drive with, install as in [Installing the car variant without Google Play](#installing-the-car-variant-without-google-play).
   ```
   adb install -r -i com.android.vending app/build/outputs/apk/car/debug/app-car-debug.apk
   ```
3. Open LyricDrive and tap Grant notification access. On Android 13 and later, the toggle can be greyed out for sideloaded apps. Open Settings > Apps > LyricDrive > ⋮ > Allow restricted settings, then turn it on.
4. Turn on Android Auto developer mode. In Android Auto settings, tap Version 10 times, then open ⋮ > Developer settings and enable Unknown sources, which the sideloaded navigation-category app needs. Then open ⋮ > Start head unit server.
5. Connect the DHU:
   ```
   adb forward tcp:5277 tcp:5277
   cd $ANDROID_SDK_ROOT/extras/google/auto/
   ./desktop-head-unit            # add --usb for a USB-connected phone in accessory mode
   ```
6. Start music on the phone in Symfonium, Spotify, YouTube Music or Metrolist.
   - Open LyricDrive from the car launcher. In Full screen mode, "LyricDrive Full screen" is the full-screen view.
   - In Media player mode, choose LyricDrive as the media source and open Maps. The media card shows the live line.
7. Useful DHU console commands are `day` and `night`, `restrict on` and `restrict off` to simulate driving restrictions, and `screenshot out.png`.
8. For diagnostics, run `adb logcat -s MediaSessionObserver LyricsSurfaceRenderer`. Add the `LyricDrive/Emby` tag to see Emby lookups.

A car checks the install record more strictly than the DHU. It hid an app installed with `adb install -i com.android.vending`, with developer mode and Unknown sources on. A working DHU test doesn't prove that a car will list the app.

## Lyrics data

LyricDrive fetches lyrics at runtime from the user's Emby server and the online sources above, such as [LRCLIB](https://lrclib.net), and caches them on the device. The repository contains no lyrics, and test fixtures use invented lines.
