# Crash review

## Car session crash loop after installing while connected (2026-11-27)

Installing or force-stopping LyricDrive while Android Auto was connected made Android Auto restart the car session in fresh processes, about three times in a row. Each of those processes aborted natively on the RenderThread with `drawRenderNode called on a context with no surface!`. Some of them ran only for the notification listener or the phone activity. This happened on a OnePlus 11R with Android 16, Android Auto 18.0 and Desktop Head Unit 2.0.

The open-lyrics prompt, the cover panel controls and GPU-only artwork did not cause it. Disabling each of them in turn did not stop the crashes. A clean restart of Android Auto cleared it, and installing with Android Auto disconnected avoids it. The root cause is unknown.

Car diagnostics still record native exits like these, but they no longer set the phone's recovery flag. [Crash recovery](development.md#crash-recovery) in development.md explains why.

## Phone startup crash from Android ICU regexes (fixed in build 23)

The user's device-log summary shows `PatternSyntaxException` and `ExceptionInInitializerError` in `LrcParser` and `LyricsRepository`. With native ICU 76, the original patterns fail at the offsets the log reports: the agent marker at offset 20 and the fallback tag stripping at offset 26. The same check found a third invalid pattern, the literal `{bg}` marker, which fails at offset 6.

The fix escapes the literal closing braces in all three patterns, and also escapes every literal closing square bracket in the affected parser and tag patterns. All 22 production regex literals now compile with native ICU. The desktop JDK accepts bare closing braces, so the earlier JVM and Robolectric tests missed this Android-only error. CI now runs `tools/check_icu_regex.py` to test the patterns with ICU, and new parser tests cover `{agent:v2}` and timed `{bg}` markers.

For build 23, 52 core tests and 14 app cases for startup, recovery, cache and artwork passed with no failures or skips. Both debug variants built, and the signature of the local car-23 APK verified. The native ICU reproduction confirms both the reported regex failure and the fix. Nobody has verified yet that build 23 installs and starts on the physical phone. The Metrolist, Google Search and auditd errors in the user's summary come from other processes, and these changes do not fix them.

## Earlier investigation, before the device errors arrived

This review covered the app and core sources, the manifests, the build configuration, CI, and the changes since the last working car APK.

### Regression range

In the GitHub Actions history, car-18 is commit `bf4636dfbcb144b90ae33a56ac080defe58c6a96` from run 41200127927. Build 19 (`d2a8cb9`) replaced the letter animation engine, added six themes and support for duets and backing vocals, and bumped the lyrics cache schema. Build 20 (`b47b779`) added exception handling to the parser and drawing code. Builds 18 to 20 did not change the startup Application or Activity.

The reported phone is a Samsung S20 Ultra. Its Android version and a device crash trace were not available. Nobody has reproduced the exact crash, and nothing ties it conclusively to the animations. The original source passes the existing render tests. Under Robolectric on APIs 29 and 33, Application and Activity startup without granted permissions passes. Those checks cannot test Samsung's hardware graphics driver, and the Activity lifecycle tests do not check that the Compose UI renders on a real phone.

### Findings and changes

- Crash reporting was out of reach during a launch failure. The existing report lived inside Settings, and Java exception handling cannot catch a native process or GPU crash. The changes add a native-widget recovery screen, logcat reporting, a marker for a pending Java crash, and a check of Android's previous native-process exit reason on API 30 and later. A recovery button selects High contrast and Glance and turns word effects off. An exception during Application initialization now reaches the recovery screen instead of ending the process before the Activity opens. Native exit metadata is diagnostic evidence, not proof of a GPU defect.
- The permission setup screen drew an animated GPU background before the user granted access. That screen now uses a static Compose gradient. Flat backgrounds now skip the RenderNode blur layer entirely, so the recovery graphics choice avoids that layer.
- Player artwork bypassed the software decoder. MediaSession bitmap artwork went straight to Palette and to the software drawing of the car art, and hardware bitmaps do not support CPU pixel reads. LyricDrive now converts player artwork to software pixels and caps its longest side at 512 pixels before using it, and caps the URI artwork cache at 8 MB. This is a real crash risk, but it is not confirmed as the cause of this phone's build 19 regression.
- Caching existed, but it had no size limit and the user could not see it. Room already stored raw lyrics so songs could replay offline. The changes add a write-through LRU memory layer of about 1 MB, estimated from key and text size, keep only the newest 500 disk lookups, pruned in a transaction, and add a cached-song count, a clear-cache control and eviction under memory pressure. Clear cache empties both lyric cache layers, and the lyrics on screen stay visible. Later lookups can fill the cache again. Existing user preferences and song offsets survive.
- Permission access disappeared after onboarding. Notification-listener access is a special Android settings grant, not a runtime notification popup. Local audio access is optional, and the user could previously request it only on the onboarding screen. A new permissions section in Settings shows the current status, requests audio access, opens the notification settings, and opens the app settings for denied or restricted permissions. Samsung and Android can require "Allow restricted settings" for sideloaded APKs, and the app cannot grant that itself.
- Settings preview animations were never released. Leaving Settings now disposes of the preview controller.

### Other observations

The public `AudioManager.getAudioDevicesForAttributes` API that LyricDrive uses needs no runtime permission, because Android's framework implementation uses the unprotected routing query. Adding privileged media or audio permissions would not help.

Both flavors export Room schemas into the same directory. In a parallel build, both KSP tasks exported the same schema at once and the build hit `Empty schema file`. Running validation with `--max-workers=1` avoided the race. This is a build problem and says nothing about the crash on the installed phone.

### Validation and limits

The new tests cover Application and Activity startup on APIs 29 and 33, choosing the native recovery screen after a recorded crash, memory cache hits, cache clearing, restoring from disk, a recording-duration mismatch, oversized memory entries and disk retention. Artwork checks cover downscaling that keeps the aspect ratio, and compatibility with Palette and the software Canvas. Robolectric falls back to software allocation for decoded images even when a test asks for hardware allocation, so real hardware-bitmap and GPU behavior still need a device test.

The existing all-theme render check draws each background at phone and car canvas sizes. Full randomized rendering passed on the original source during environment setup, and the targeted all-theme check ran again for this change. The tests used no live third-party lyrics service and no physical Android Auto host.

If the phone still fails, reopen the updated app and copy the recovery report. On Android 11 and later, a system or native crash should come with an exit reason, and a Java crash should include its stack trace. If Android gives no exit metadata, logcat is the definitive source.

In the final run, 51 core tests and 10 regression tests for startup, cache and artwork passed with no failures or skips. The all-theme render test also passed in a separate targeted run. The car and media debug APKs both built with local version code 21. These are local debug builds, not a published GitHub release, and their signing key differs from the one GitHub Actions uses.

## Build 22 follow-up

The user confirmed that the local car-21 build installed through KingInstaller but still exited without showing a report. The phone was connected to the user's PC, not to the cloud workspace, where `adb devices -l` listed no devices. The user was asked for a device logcat, and the cause is still unconfirmed.

Build 22 installs the uncaught-exception handler in `Application.attachBaseContext`, before ContentProviders initialize. It also records startup stages in a file, detects interrupted launches and defers building `AppGraph`. A new platform-only `RecoveryActivity` runs in a separate process with hardware acceleration off, and the launcher's Recovery shortcut opens it. It can copy or share the saved report and Android's exit metadata without starting Compose or playback. Build 22 built, eight startup and recovery cases passed on API 29 and 33, and the APK signature verifies. Nobody has checked its behavior on a physical device yet.
