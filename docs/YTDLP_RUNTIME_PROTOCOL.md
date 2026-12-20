# AboAdam Share embedded media extraction engines

AboAdam Share packages its Python/yt-dlp engine and its YouTube QuickJS fallback inside the main Android application. Users install and update one APK only.

## Architecture

- Main application ID remains `com.aboezzat.share` to preserve update compatibility.
- Chaquopy embeds Python 3.11 in the app process.
- Gradle pins `yt-dlp==2026.12.12` and its matching `yt-dlp-ejs==0.9.0` challenge scripts, plus Brotli, Certifi, and PyCryptodomex support packages. The broad `default` extra is intentionally avoided because it pulls in Mutagen (GPL-2.0-or-later), which is not needed for this app's direct-download and FFmpeg-muxing workflow.
- The Python bridge source is maintained at `runtime-python/src/main/python/ytdlp_bridge.py` and included in the app's Python source set.
- `YtDlpPackageEngine` starts the embedded Python runtime and calls the bridge directly.
- An optional Netscape-format `cookies.txt` can be imported from extractor settings. The file is copied into app-private storage and passed to yt-dlp only when present.
- A pinned MIT-licensed YTDLPDroid/QuickJS AAR is bundled as a YouTube-specific fallback for InnerTube extraction and player-JavaScript deciphering. CI downloads the fixed release and verifies its SHA-256 before packaging.
- There is no companion runtime APK, ContentProvider IPC, runtime installer, or Android package-install permission.

## Extraction result

The yt-dlp bridge returns title, thumbnail, duration, and a bounded list of formats. A format may include a video URL, separate audio URL, safe HTTP headers, file size, height, bitrate, and audio/video-only flags.

The YouTube QuickJS fallback returns adaptive video/audio URLs, a muxed fallback when available, stream User-Agent, and video metadata. The stream User-Agent is forwarded to the downloader because YouTube's CDN may reject requests whose User-Agent differs from the one used to generate the stream URL.

Cookie and authorization headers are never copied into the chooser result or diagnostics.

## Build and release

CI builds and uploads only the signed `app-release.apk`. A normal AboAdam Share update includes the embedded Python runtime, yt-dlp/EJS packages, and the bundled QuickJS fallback. APK size must be checked on every release because embedding these components increases the single APK size compared with the former base-only APK.

## Verification status

A successful Android CI build confirms compilation and packaging only. Physical-device verification is still required for Python startup, public direct-media and social-site extraction, cookie-based login where permitted, YouTube QuickJS extraction, stream playback/download, and clean fallback behavior for login, bot-check, DRM, unavailable, and unsupported-site errors.
