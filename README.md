# LyricDrive

LyricDrive shows synced lyrics on your phone and on Android Auto for whatever is playing in another app, such as Symfonium, Spotify, YouTube Music or Metrolist. It follows the song and highlights each line as it is sung.

This is a fork of [IAmCosmin-YT/aa-lyrics](https://github.com/IAmCosmin-YT/aa-lyrics). It was made for listening in Symfonium from an Emby server, with a car screen that looks like a media player.

## What this fork changes

- Lyrics come from your Emby server first. Symfonium reads its lyrics from Emby, so the car shows the same text as the phone. Online sources only run when Emby has no lyrics for the song or can't be reached.
- A swap button on the car screen and in the phone header switches the current song between Emby and online lyrics. LyricDrive remembers the choice per song.
- On wide car screens a panel shows the cover with the title and artist on it, a progress bar with elapsed and total time, previous, play/pause and next buttons, and which service supplied the lyrics. Beside Maps the progress and buttons stay under the cover. In full screen they appear at the bottom of the cover, under the title and artist, for five seconds after a tap, so the cover can use the full height, and a thin bar along the cover's bottom edge shows progress in between. The lyrics scroll beside the panel, with the current line level with the middle of the cover, and get larger as the screen gets wider. They don't move when Android Auto's buttons appear.
- Tapping the car screen shows Queue and Library buttons at the top right. Queue lists the playing app's songs from the current one on, and tapping a song jumps to it. Library browses the playing app's library, the same folders Android Auto shows for it, and plays the song you pick. Both return to the lyrics. For Queue, Symfonium needs Settings > Playback > Advanced > Expose media session queue.
- Manual scrolling and the animated background stay on while the car moves.
- When a song starts and LyricDrive isn't on the car screen, Android Auto shows an "Open lyrics?" prompt with Yes and No. After No, it stays quiet until the phone reconnects to the car.
- Changing the Android Auto display mode takes effect at the next connection. Before, it broke the car screen with "LyricDrive has encountered an unexpected error".
- Adds two line-timed sources after LRCLIB. YouTube Music matches YouTube Music playback exactly through the video ID, and searches for other players. NetEase Cloud Music has a large catalog, strongest for Chinese, Japanese and Korean music.
- If one lyrics service is down while the others answered, the app reports "No lyrics" for the song. Before, it said the phone was offline.

Tested on a OnePlus 11R with Android 16, Android Auto 18.0, Symfonium 15.1 and Emby 4.10, through the Android Auto Desktop Head Unit. On the first drive in a car, Android Auto hid LyricDrive because it had been installed with `adb install -i com.android.vending`. After a reinstall with the steps below, the car listed it. Wireless Android Auto is untested.

## Install

Each push to this fork's default branch publishes a release with signed APKs. Download `LyricDrive-car.apk` from the [latest release](https://github.com/onlykshitij/aa-lyrics/releases/latest). The download links in the upstream repository install upstream's version, without these changes.

1. Connect the phone to a computer with USB debugging on. Disconnect it from Android Auto first. Installing while Android Auto is connected can make Android Auto restart LyricDrive in a loop that crashes it; restarting Android Auto clears that.

2. If another LyricDrive is installed, such as upstream's or one you built yourself, uninstall it. Android only updates an app with a build signed by the same key, and uninstalling clears LyricDrive's settings.

3. Install through the phone's package installer, opened from adb. In a car, Android Auto lists LyricDrive only when Android records the Play Store as "Installed by" and something other than adb as "Requested by". Android Auto's Unknown sources switch doesn't change that. `adb install` records adb as the requester, even with `-i com.android.vending`. The Desktop Head Unit still shows the app, but a car hides it and drops its "Open lyrics?" prompt. Opening the APK on the phone records the package installer as "Installed by", which isn't enough either.

   In bash or zsh, from the folder with the APK:

   ```sh
   adb push LyricDrive-car.apk /sdcard/Download/
   ID=$(adb shell content query --uri content://media/external/file --projection _id --where "_display_name=\'LyricDrive-car.apk\'" | sed -n 's/.*_id=\([0-9]*\).*/\1/p')
   adb shell am start -f 0x10008000 -a android.intent.action.INSTALL_PACKAGE -p com.google.android.packageinstaller \
     -d content://media/external/file/$ID -t application/vnd.android.package-archive --grant-read-uri-permission \
     --ez android.intent.extra.NOT_UNKNOWN_SOURCE true --es android.intent.extra.INSTALLER_PACKAGE_NAME com.android.vending
   ```

   Unlock the phone and tap Install. The installer records the Play Store because adb, which may install apps, asked for it. Google Play Protect may ask to scan the app first. Then delete the copy with `adb shell rm /sdcard/Download/LyricDrive-car.apk`, so the next lookup finds only one file.

   `-f 0x10008000` opens the installer in a new task. Without it, a second install soon after the first can bring back the earlier installer screen and not open the new APK.

   In LyricDrive, Settings > Android Auto should now say "Android Auto will list LyricDrive". If your phone's package installer has another name, put it in place of `com.google.android.packageinstaller`. `adb shell pm list packages installer` lists the candidates.

4. Turn on Android Auto developer mode: in Android Auto's settings, tap Version ten times. Then open the menu, choose Developer settings and switch on Unknown sources.

Later releases install over the first one with the same commands and keep your settings. The installer then asks to Update rather than Install.

To build it yourself, see [For developers](#for-developers). Your build is signed with your own key, so it can't update a release build, and the other way round.

## First launch

1. Open LyricDrive and tap Grant notification access. Enable LyricDrive in the Android settings screen, then return to the app.
2. Allow notifications when Android asks. The "Open lyrics?" prompt in the car is a notification.
3. Start a song in your music player. Lyrics appear automatically. LyricDrive doesn't play or record audio.
4. Connect Android Auto, then open LyricDrive on the car display.

Local audio permission is optional. It lets LyricDrive read lyrics embedded in music files on your phone.

On Samsung and with other sideloaded apps, notification access can be greyed out. Open App info, then the menu, choose Allow restricted settings and try again.

## Lyrics from Emby

1. In Emby's web dashboard, open Settings > Advanced > API Keys and create a key named LyricDrive.
2. In LyricDrive, open Settings > App > Lyrics sources. Enter your server address, for example `https://emby.example.ts.net`, and paste the key.

LyricDrive finds the playing song on Emby by title, artist and length. Emby serves lyrics from `.lrc` files next to your music and from lyrics embedded in the files. If a song has both, LyricDrive uses the `.lrc` file.

Your phone needs to reach the server in the car too, for example over Tailscale. When Emby can't be reached, LyricDrive uses its cached copy or searches online.

## Full screen or beside Maps

Choose the mode under Settings > Android Auto, then reconnect to the car.

Beside Maps puts LyricDrive in a panel next to Google Maps or Waze, so navigation stays on screen.

Full screen registers LyricDrive as a navigation app, so it replaces Maps while open. If it was open when you parked, Android Auto brings it back on the next connection, as it does for Maps.

In full-screen mode Android Auto lists two entries, "LyricDrive" and "LyricDrive Full screen". Android Auto doesn't show notifications from a navigation app that isn't navigating, so the beside-Maps entry stays registered to carry the "Open lyrics?" prompt. Tapping Yes opens LyricDrive beside Maps. For the whole screen, open "LyricDrive Full screen" from the launcher. Keep both icons: the first one gives you Maps and lyrics side by side.

After No, the prompt stays quiet until the phone disconnects from Android Auto and reconnects, so skipping songs doesn't bring it back. If you don't tap either button, it disappears after 30 seconds and the next song asks again.

## Lyrics when the phone app is closed

Notification access must stay enabled. If Android stops background lookups, open Settings > App > Background activity in LyricDrive:

- In Android's battery optimization list, choose All apps, then LyricDrive, then Don't optimize.
- On Samsung, also set App info > Battery to Unrestricted.

Android Auto and the notification listener can start LyricDrive without opening the phone app. Battery settings help Android keep it running, but some phones still stop background apps.

## Settings

Settings has four pages. Appearance has a live preview, nine backgrounds, lyric animations, highlight colors and brightness. Playback sets word timing (automatic, real only or off) and the audio delay for the current output, such as Bluetooth or Android Auto. Android Auto holds the display mode, the driving layout and the album cover panel. App covers background activity, permissions, the offline cache, lyrics sources and diagnostics.

Tap a lyric line to seek to it. Drag to scroll through the lyrics; they follow the song again after four seconds. The sync button shifts timing for the current song. Appearance choices apply to the phone and the car.

## Offline use and sources

LyricDrive saves lyrics so songs you've played before work without a connection. Settings shows how many songs are cached and can clear them without resetting your preferences or timing adjustments. The cache keeps up to 500 lookups on disk and a small cache in memory.

Sources, in order: your Emby server, then BetterLyrics, Apple Music lyrics through Paxsenix, Unison, LyricsPlus, LRCLIB, YouTube Music, NetEase Cloud Music and lyrics embedded in local files. YouTube Music and NetEase use unofficial APIs that can change without notice. Online lookups send song details such as the title and artist to these services. Availability and word timing depend on the song and the service. Songs with only line timing can use estimated word timing. The app bundles no lyrics.

## Troubleshooting

| Problem | What to check |
| --- | --- |
| No song detected | Notification access is on. Start playback in your music app, then return to LyricDrive. |
| No lyrics | The phone has a connection, and for Emby, the server address and API key. Try another song. Cached songs work offline. |
| Wrong lyrics from Emby | Tap the swap button to use online lyrics for that song. |
| Lyrics stop in the car | Settings > App > Background activity, and notification access is still on. |
| "Open lyrics?" never appears in the car | LyricDrive is allowed to post notifications. In full-screen mode, the "LyricDrive" entry must stay installed; hiding its icon is fine. |
| Car screen shows "LyricDrive has encountered an unexpected error" | Close it and reconnect. If it happens right after an update, force-stop Android Auto and reconnect. |
| App closes on launch | Long-press the LyricDrive icon and choose Recovery to share the report. Open with safe graphics also switches your theme to high contrast, the animation to Glance and word highlighting off. |
| Car variant missing in Android Auto, or no "Open lyrics?" prompt in the car | LyricDrive's Settings > Android Auto must say Android Auto will list it. If "Requested by" shows `com.android.shell`, reinstall with the commands under [Install](#install). The Desktop Head Unit lists the app either way, so only a car shows this problem. |
| Changed the car display mode | Reconnect Android Auto. |

## For developers

Building needs JDK 17 or newer and Android SDK 35:

```sh
python3 tools/check_icu_regex.py  # needs the native ICU runtime
./gradlew :core:test :app:testCarDebugUnitTest
./gradlew :app:assembleCarDebug :app:assembleMediaDebug --max-workers=1
```

Build both flavors with `--max-workers=1`. Both export Room schemas to the same folder, and two exports at once fail with `Empty schema file`. One flavor alone builds fine without the flag.

A release build is signed when `UPLOAD_KEYSTORE_FILE`, `UPLOAD_KEYSTORE_PASSWORD`, `UPLOAD_KEY_ALIAS` and `UPLOAD_KEY_PASSWORD` are set in the environment. CI reads them from repository secrets of the same names, with the keystore base64-encoded in `UPLOAD_KEYSTORE_BASE64`.

```sh
set -a; . /path/to/release.env; set +a
./gradlew :app:assembleCarRelease
```

`gradle.properties` turns on parallel builds, the build cache and the configuration cache. With the Gradle daemon running, rebuilding the APK after a small change takes a few seconds. The Robolectric UI tests take about four and a half minutes.

[Development and architecture reference](docs/development.md) · [Crash investigations](docs/crash-review.md)

## License

Upstream LyricDrive has no license file, and this fork doesn't add one. The code belongs to its authors. Lyrics belong to their artists and publishers, and each lyrics service has its own terms.
