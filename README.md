# yt-dlp Studio for Android

Native Android version of the desktop yt-dlp Studio. yt-dlp, Python and FFmpeg run **on the phone**
(via the [youtubedl-android](https://github.com/yausername/youtubedl-android) library) — no PC or server needed.

## Features
- Paste links or **share** a link from YouTube / Chrome / SoundCloud / Instagram… straight into the app
  (pick Video, Audio or an exact format in the share dialog)
- Queue with **parallel downloads** (1–8 at once, change any time), background downloading with a
  progress notification, pause / resume / cancel / retry, per-item log
- Video: max resolution, preferred codec (H.264/HEVC/VP9/AV1), max fps, merge container
- Audio: mp3, m4a, opus, flac, wav, vorbis, alac, aac — bitrate, sample rate, channels, loudness normalisation
- FFmpeg conversion: lossless remux or re-encode (x264, x265, hardware MediaCodec, VP9, AV1), CRF, preset, extra args
- Thumbnail / metadata / chapters embedding, subtitles, SponsorBlock, split by chapters, download a time range
- Playlists (pick entries), filename templates, download archive, proxy, cookies.txt, rate limit, retries
- **Choose any folder** (internal storage or SD card). Default: `Download/yt-dlp Studio`
- **Only the final file is kept** — partial files, separate streams and temp files are deleted automatically
- In-app yt-dlp updater
- **Failed downloads explain themselves** and offer the fix: sign in, enter a video password, update yt-dlp, change folder…
- **Sign in to websites** (Instagram, Facebook, X, TikTok, YouTube, Reddit and others) on their own login page inside the app,
  or import a cookies.txt. Manage saved logins in Options → Website logins
- **Crop videos** to 9:16, 1:1, 4:5, 16:9, a custom shape or an exact pixel size, with a live preview
- **✂ Convert & Edit**: convert local files (MP4 → MP3, MKV → MP4, video → GIF…), trim, cut out a section,
  lossless fast cut, fades, volume, loudness normalisation, speed, resize, rotate, frame rate, mute,
  tags and cover art — also from the gallery's Share menu or a finished download's ⋯ menu

## Building the APK

### Option A — GitHub (no software needed)
1. Create a new **private** repository on GitHub and upload this folder's contents (or push it with git).
2. GitHub Actions builds automatically (≈10 min). Open the repo's **Releases** page and download
   `yt-dlp-Studio-arm64-v8a.apk` (fits almost every phone from the last ~8 years).

### Option B — Android Studio
1. Install Android Studio, then **File → Open** this folder and let it sync.
2. **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
3. APKs are in `app/build/outputs/apk/release/` (or `debug/`).

## Testing
Push to the `ui-test` branch (or run "Test on emulator" by hand) and GitHub drives the app on an Android 14 emulator.
Screenshots land on the `ui-test-results` branch.

## Installing on the phone
Copy the APK to the phone, open it and allow "Install unknown apps" for your file manager/browser when asked.
The APKs are signed with `app/studio.keystore` (password `ytdlpstudio`) so future builds install as updates.
Keep that file — a different key means uninstalling before updating.

Which APK? `arm64-v8a` = modern phones · `armeabi-v7a` = old 32-bit phones · `x86_64` = emulators/Chromebooks ·
`universal` = works everywhere but is ~3× bigger.
