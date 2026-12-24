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
- **Convert files**: many at once (MP4 → MP3, MKV → MP4…), trim, cut out a section, lossless fast cut, speed,
  resize, tags and cover art

### Stickers
- Make WhatsApp stickers from photos, videos, GIFs, words or whole editor projects, one at a time or many at once
- Choose which part of a video or song to use, up to WhatsApp's full 10 seconds, on a film strip that plays the part as you go
- Moving stickers can keep the video's sound (WhatsApp 2.26.48.10 or newer), or take one from a song or a recording
- Cut out the subject, white edge, square / rounded / circle; each sticker is packed as sharply as WhatsApp's 500 KB allows
- Packs: reorder by dragging, emoji, descriptions, pack picture, move or copy between packs, edit again, save and open
  `.wastickers` files. "Add to WhatsApp" adds the pack directly; later changes follow by themselves

### Editor (tab at the bottom right)
- **Video**: several tracks, split, trim, cut to the playhead, reorder, speed 0.1–8× with natural pitch, reverse, freeze,
  14 transitions, 21 filters, adjustments, colour mixer, curves, crop, turn, canvas shapes, blurred or coloured background,
  text with 12 fonts and animations, shapes, drawings, picture-in-picture, green screen, blend modes, voice recording.
  Exports MP4, H.265, MOV, MKV, WebM, GIF or sound only, 480p to 4K, 24–60 fps, own bitrate
- **Photo**: layers with real transparency, hide / lock / reorder, 14 blend modes, cut-out (automatic, brush, wand, outline),
  object removal, blur and pixelate brushes, drawing, text, shapes, collages, filters, adjustments, colour mixer, curves,
  corners, borders, shadows, exact canvas size, transparent or coloured background. Exports PNG (keeps transparency), JPG, WebP
- **Sound**: several tracks, split, trim, fades, volume, speed, pitch, equaliser, echo, left/right, noise removal,
  volume levelling, reverse, recording. Exports MP3, M4A, WAV, FLAC, Opus
- **Video to GIF**: size, frames per second, colours, loop
- Projects are saved as you work. Tablets show the controls beside the timeline instead of in separate screens

Everything is processed on the phone. Automatic cut-out uses Google's ML Kit: its model is downloaded once through
Google Play services, and photos are not uploaded. Phones without Play services get a simpler background remover.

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
Push to the `ui-test` branch and GitHub drives the app on an Android 14 emulator: the downloader (`ci/ui_test.py`),
the video editor (`ci/studio_test.py`) the photo and sound editors (`ci/photo_test.py`) and stickers (`ci/sticker_test.py`, with a small stand-in for WhatsApp), measuring the exported files.
Screenshots land on the `ui-test-results`, `studio-results`, `photo-results` and `sticker-results` branches.

## Installing on the phone
Copy the APK to the phone, open it and allow "Install unknown apps" for your file manager/browser when asked.
The APKs are signed with `app/studio.keystore` (password `ytdlpstudio`) so future builds install as updates.
Keep that file — a different key means uninstalling before updating.

Which APK? `arm64-v8a` = modern phones · `armeabi-v7a` = old 32-bit phones · `x86_64` = emulators/Chromebooks ·
`universal` = works everywhere but is ~3× bigger.
