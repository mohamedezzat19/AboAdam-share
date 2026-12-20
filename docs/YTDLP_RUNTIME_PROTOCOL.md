# AboAdam yt-dlp Runtime Package Protocol

This document defines the contract between the small AboAdam Share host APK and the optional, separately signed Python/yt-dlp runtime APK.

## Why a separate APK

The host app must not download a native executable into writable app storage and attempt to chmod/execute it. On modern Android versions that approach is restricted and fragile. The runtime is installed as a normal Android package and exposes a ContentProvider. This keeps Python, yt-dlp, challenge-solving dependencies and native libraries out of the base APK.

## Package identity

- Application ID: `com.aboadam.share.runtime.python`
- Provider authority: `com.aboadam.share.runtime.python.ytdlp`
- Provider must be exported for the host app to call it.
- Protect the provider with a signature-level permission shared by the host and runtime signing certificate before shipping production packages.
- Host app package remains `com.aboezzat.share`; do not change it.

## Provider call

The host calls:

- URI: `content://com.aboadam.share.runtime.python.ytdlp`
- Method: `extract`
- Argument: `null`
- Extras: `url` containing the page URL.

Return a Bundle containing either:

- `result_json`: UTF-8 JSON extraction result, or
- `error`: human-readable error.

The call must run off the main thread. The host has a timeout/fallback responsibility and must continue to existing extractors if the package is missing or fails.

## Extraction JSON schema

```json
{
  "title": "Video title",
  "thumbnail": "https://example.com/thumb.jpg",
  "duration": 123,
  "formats": [
    {
      "format_id": "137+140",
      "label": "1080p • MP4",
      "url": "https://example.com/video",
      "audio_url": "",
      "ext": "mp4",
      "mime_type": "video/mp4",
      "filesize": 12345678,
      "height": 1080,
      "tbr": 2400,
      "audio_only": false,
      "video_only": false
    }
  ]
}
```

The runtime should return only real, validated downloadable format URLs. If yt-dlp reports separate video/audio streams, either expose both URLs for host-side muxing or provide a merged format URL. For audio-only formats, set `audio_only=true` and return the media URL in `url`.

## Runtime behavior

1. Use yt-dlp's JSON metadata extraction without downloading the media for the chooser.
2. Keep cookies and authentication data private to the runtime; never include them in diagnostics.
3. Support yt-dlp format selection, playlists and metadata in later protocol revisions.
4. Report clear errors for DRM, login-required pages, unsupported URLs, throttling and expired signed URLs. Do not claim DRM bypass.
5. Keep yt-dlp, Python and JavaScript challenge runtimes independently versioned and updateable.
6. FFmpeg and Aria2 may be optional companion packages; do not bundle them into the host APK.
7. Verify all third-party dependency licenses before packaging or distributing the runtime.

## Current status

The host-side bridge and extraction-format parser are implemented. A first standalone Python/yt-dlp runtime APK implementation now exists in `runtime-python/` using Chaquopy and the pure-Python yt-dlp package. Its exported ContentProvider is protected by a signature permission, and the host and runtime are configured to use the same release signing certificate. The workflow builds the host APK and runtime APK as separate artifacts. The runtime is not yet considered production-verified until CI succeeds and real URLs are tested on-device. The host currently detects the runtime package and invokes it when installed; automatic in-app runtime download/installation is a follow-up step.


## Storage and package size

The host application is built independently from the Python/yt-dlp runtime APK. In the successful CI build 1022, the host APK artifact was approximately 21.7 MB and the separate runtime APK approximately 22.3 MB; these are separate downloads, not one enlarged host APK. Final sizes must be rechecked on the latest build.

Temporary FFmpeg/download work is restricted to the app cache subfolders `media_downloads` and `media_mux`. Temporary outputs are deleted in each operation's `finally` block. On the next media operation, stale files older than 12 hours are cleaned from those dedicated folders. Published MediaStore downloads are outside these folders and are never removed by cache cleanup.
