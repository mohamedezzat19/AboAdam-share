# AboAdam Share embedded yt-dlp engine

The Python runtime, yt-dlp, yt-dlp-ejs, and the YouTube QuickJS fallback are packaged inside the main AboAdam Share Android application. Users install and update one APK only.

## Architecture

- Main application ID remains `com.aboezzat.share` to preserve upgrade compatibility.
- Chaquopy embeds Python 3.10 in the app process.
- The `yt-dlp` Python package is installed into the app build by Gradle.
- The Python bridge source is maintained at `runtime-python/src/main/python/ytdlp_bridge.py` and included in the app's Python source set.
- `YtDlpPackageEngine` starts the embedded Python runtime and calls the bridge directly. There is no companion package, ContentProvider IPC, runtime installer, or Android package-install permission.

## Extraction result

The bridge returns JSON containing the media title, thumbnail, duration, and a bounded list of downloadable formats. Each format may include a video URL, a separate audio URL, safe HTTP headers, file size, height, bitrate, and audio/video-only flags.

Cookie and authorization headers are intentionally not copied into the chooser result or diagnostics.

## Build and release

CI builds and uploads only the signed `app-release.apk`. A normal AboAdam Share update includes updates to the embedded Python runtime and yt-dlp dependency. The final APK size must be checked on every release because embedding Python and yt-dlp increases the single APK size compared with the former base-only APK.

## Verification status

A successful Android CI build confirms compilation and packaging only. Before treating the embedded engines as production-ready, verify on a physical Android device that Python starts, yt-dlp extracts public direct-media and supported social URLs, cookie-based login works where permitted, the QuickJS fallback extracts YouTube formats, and both engines fall back cleanly on DRM, bot-check, unavailable, or unsupported-site errors.
