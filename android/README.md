# SONIC — The Ultimate Manager for Android

SONIC — The Ultimate Manager packages its cyberpunk command deck and local media engine inside one Android app. The React interface, yt-dlp, QuickJS, FFmpeg and torrent engine run on the phone; the app starts a loopback-only server for its own WebView. No computer, Node.js server, or pairing code is needed after installation.

## Features

- **Download Manager** shows live speed, estimated time remaining, and progress for direct files. Search by filename or use the status and category filters. **Pause all** covers running and queued direct files across all filters. **Resume all** continues paused files. Neither changes scheduled starts, media jobs, or torrents.
- Direct files retry temporary network failures and selected HTTP errors up to three times after 5, 15 and 45 seconds. SONIC respects longer server waits up to one minute and leaves longer or date-based waits for manual retry. Use **Retry now** to skip a countdown or **Pause all** in the notification to pause the queue.
- Reopening the app resumes interrupted transfers, starts overdue scheduled files and restores future alarms. Previously paused and cancelled files stay stopped.
- When resuming, SONIC checks the server’s file identifier and byte range before appending. If the file changed or the server cannot confirm a match, SONIC starts a fresh copy. Cancel removes the temporary file.

- **Torrent Manager → Choose files** fetches metadata before downloading. Select individual files or filter by name and select matches. The picker supports up to 2,000 entries. Magnets need reachable peers to supply metadata. Leave Choose files off to start the full torrent.
- Set **Speed limits** in KiB/s for new transfers, or leave them blank for unlimited speed. **Sequential** asks the engine to prefer pieces in order. Each active card shows speeds and connected peers. Completed files go to Downloads/Sonic.
- In **Download Manager → Open download browser**, tap the star to save or remove the current page locally. Open ☰ to revisit bookmarks. **Find downloads** lists up to 100 unique links for review. Select files, torrents or magnets and tap **Queue**. Torrents open in Torrent Manager for file selection by default. Clear **Choose files in Torrent Manager** to start full transfers instead.

- Tap **What’s new** on Home to read the installed version’s patch notes and browse recent releases offline. In **Settings → SONIC App Updater**, check for updates and open **Patch notes** to preview a newer release before downloading it.

- Tap the clipboard icon on Home to review copied links. SONIC reads the clipboard on request and offers destinations for media, direct files, and torrents. Reviewing links never starts a download.
- The direct download manager skips repeated and active links. If a URL is in completed transfers, choose **Skip copies** or **Include copies**. For known file sizes, SONIC checks for space to stage and save the download.
- Play a saved track in **Library → Files**. Leave the screen to keep listening and use Android’s media controls to pause, resume, or reopen the player. The square stop button ends playback. The spinning record respects **Reduce motion**.
- **Play all** and **Shuffle** appear for two or more matching songs. Play all follows the library sort order across all pages. Search and Favorites narrow either queue to matching audio. **Queue** opens the track list, and the previous and next buttons skip songs.
- Back out of the player to control playback while browsing SONIC. Tap the title to return to the full player. In **Library → Files**, **Play next** moves or inserts a song after the current one and turns off single-track repeat. It changes only the live queue. Saved playlists and the sleep timer stay intact.
- Use **Save as playlist** to keep a filtered selection of songs, or **Library → Playlists → New playlist** to pick songs individually. **Edit tracks** lets you rename, add, remove and reorder songs. Playback skips unavailable songs. Lists are saved locally in app data and disappear if that data is cleared. Removing a playlist never deletes the files.
- Tap **Loop** to cycle through repeat one, repeat all and off in a queue. The sleep timer carries across songs. Starting another queue replaces the current one and clears the timer. The queue lives in the playback session and ends when you stop playback or Android clears the process.
- Change playback speed from 0.5× to 2×, skip ten seconds, repeat a track, or set a sleep timer for 1 to 60 minutes. Opening another track clears the timer.
- Video pauses when you leave the player and remembers your position unless you are within three seconds of either end.

- Home shows free device storage and shortcuts to the queue, library, direct files, and torrents. During a media download, tap the progress button to open the active transfer. Tap the SONIC wordmark to return home.
- Choose Pulse, Dusk, or Mint in **Settings → Appearance**. **Reduce motion** keeps the glow, skips the animated splash, and turns off interface animations.
- In the media queue, **Move to next** prioritizes a waiting link without interrupting the active transfer. When the queue stops, **Requeue failed** restores failed links to the waiting list. Cancelled items stay cancelled.

- Browser interface for video and SoundCloud audio, including link inspection, original-file downloads, and public-stream audio conversion.
- YouTube and SoundCloud playlist scanning with item selection and batch queue management.
- Resolution and frame-rate selection, audio extraction formats, video container selection, and subtitle embedding.
- Persistent queue, retry/cancel controls, download history, saved-file library, and download notifications.
- A separate direct-file manager for HTTP/HTTPS links, batch paste, background transfers, category filtering, retry, pause/resume, and scheduled starts; files are saved in `Downloads/Sonic`.
- A separate download browser that queues normal file links, discovers common downloadable links on a page, and routes `.torrent` files and magnet links into a dedicated torrent queue.
- Background torrent transfers with progress, pause/resume/cancel/retry controls, restart recovery, and completed files exported to `Downloads/Sonic`.
- A single top hamburger menu for home, media downloads, live progress, queue, library, a dedicated direct download manager, a separate torrent manager, and settings. The menu scrolls on smaller displays and respects reduced-motion preferences.
- Failed downloads can retry, refresh source details, or reset the progress display.
- Downloads saved to the phone's `Downloads/Sonic` folder. SoundCloud prefers uploader-enabled originals and can convert available public audio; premium, private, and restricted tracks stay unavailable.
- Android share-sheet link intake; Android 10 (API 29) or newer; arm64 phones and x86_64 emulators.
- Responsive phone layouts include safe-area spacing, compact hamburger navigation, landscape support, and reduced-motion handling.
- Home-screen links open the GitHub project or the new support and feedback issue form in the device browser.
- The in-app updater checks GitHub Releases, selects the APK for the phone's CPU, verifies the published SHA-256 and installed SONIC signing key, and opens Android's confirmation-based installer.

The phone needs an internet connection to retrieve media. Private, login-protected, region-restricted, or otherwise unavailable sources can fail, and yt-dlp support can change when media sites change. Public YouTube, Instagram, Snapchat, TikTok, X/Twitter, and Pinterest post URLs, plus SoundCloud track/set URLs, are accepted.

When a newer build is available, open **Settings → SONIC App Updater** and choose **Check for app update**. Read **Patch notes**, then choose **Download update**. SONIC verifies the matching APK’s checksum and signing identity. Android may ask you to allow SONIC to install updates from this source. You confirm each installation.

For each Android release, add a Markdown file named after the version in `android/patch-notes/` (for example, `1.2.1.md`) before syncing the WebView assets. Use headings and bullet lists. The update preview uses the GitHub release description, and the offline history uses these bundled files.

If a YouTube stream returns HTTP 403 after format selection, the Android app retries once using YouTube's Android VR player client, which can avoid token-related stream denials for eligible videos. Some videos are not available through that client, so the retry is best-effort.

## Notifications and sharing

Open SONIC after installing and allow notifications. In **Settings → Notifications**, choose whether to show download progress, media completion, and new releases. Use **Android notification settings** for the separate direct file and torrent channels. Tap a progress notification to return to its screen.

With release alerts enabled, Android schedules an online check roughly every six hours, including after a reboot. Android can delay checks to conserve power. SONIC notifies you once per newer compatible stable version. Tap the alert to open the updater. Downloading and installing still require your approval.

Share text containing a link from another app to SONIC to review it before opening it in Music, Video, Download Manager or Torrent Manager. In **Library → Files**, filter by file type, star favorites, share files or confirm deletion. **History** keeps recent media links separate from the files on your phone.

## Build

After changing the React app, copy its fresh production bundle into Android assets:

```powershell
npm run mobile:android:assets
```

Then build from this directory using Android SDK Platform 36 and JDK 17 or newer (Gradle 8.14 is pinned):

```powershell
./gradlew.bat assembleDebug
```

For a versioned release build, use `assembleRelease` and sign both ABI APKs with the same development signing key as prior SONIC releases. The in-app updater intentionally rejects packages signed with a different key. The GitHub release page contains the ready-to-install APKs for supported CPU types.

The APKs are written to `app/build/outputs/apk/debug/`. Use `app-arm64-v8a-debug.apk` for most current Android phones. The APK includes native Python, QuickJS, and FFmpeg libraries, so it is substantially larger than the web bundle. `android/local.properties` is a machine-local SDK path and is not committed.

### Latest installable build

The [v1.7.0 GitHub release](https://github.com/KRISHBHADWAL/sonic-downloader/releases/tag/v1.7.0) includes an arm64 APK for most Android phones and an x86_64 APK for compatible devices and emulators. These direct-install APKs are signed with the development key; app-store distribution requires a production signing key.

To install and launch on a connected phone or running emulator:

```powershell
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb shell monkey -p com.sonicdownloader.mobile 1
```

## Licensing

The build downloads the [yt-dlp 2026.12.12 release](https://github.com/yt-dlp/yt-dlp/releases/tag/2026.12.12) and checks its SHA-256 digest before bundling it. The first build after a clean needs network access. The engine is included in the APK and can still be updated from Settings. See the [yt-dlp source and license](https://github.com/yt-dlp/yt-dlp/tree/2026.12.12).

The bundled `youtubedl-android` and FFmpeg modules are distributed under GPL-3.0. Their source is available from [yausername/youtubedl-android](https://github.com/yausername/youtubedl-android), version 0.18.1. NanoHTTPD is distributed under BSD-3-Clause. The torrent engine uses [libtorrent4j](https://github.com/aldenml/libtorrent4j), licensed under MIT, and libtorrent, licensed under BSD-3-Clause. This Android module is provided under GPL-3.0; see [LICENSE](LICENSE). Keep the corresponding source and notices available when distributing APKs.
