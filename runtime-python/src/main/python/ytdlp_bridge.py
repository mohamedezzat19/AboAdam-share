import json
import math
import os
import re
from urllib.parse import urlsplit

import yt_dlp

MAX_FORMATS = 80
MAX_PLAYLIST_ENTRIES = 50
DEFAULT_TIMEOUT_SECONDS = 20
MAX_DURATION_SECONDS = 7 * 24 * 60 * 60
MAX_MEDIA_COUNT = 10 ** 15  # Bounded metadata guard; runtime cache is disabled below.



def _safe_int(value, default=0):
    """Convert integer-like extractor metadata without allowing malformed values."""
    try:
        return int(float(value))
    except (TypeError, ValueError, OverflowError):
        return default


def _bounded_int(value, default=0, maximum=MAX_MEDIA_COUNT):
    """Clamp untrusted numeric metadata to a practical non-negative range."""
    parsed = _safe_int(value, default)
    return min(maximum, max(0, parsed))


def _safe_seconds(value, default=0.0):
    """Preserve fractional media timestamps while rejecting NaN and infinity."""
    try:
        result = float(value)
        return result if math.isfinite(result) else default
    except (TypeError, ValueError, OverflowError):
        return default


def _valid_http_url(value):
    """Only expose absolute HTTP(S) URLs to the Android downloader/player."""
    if not isinstance(value, str):
        return False
    candidate = value.strip()
    if not candidate or len(candidate) > 8192 or "\\" in candidate:
        return False
    try:
        if any(ch.isspace() or ord(ch) < 32 or ord(ch) == 127 for ch in candidate):
            return False
        parsed = urlsplit(candidate)
        authority = parsed.netloc.rsplit("@", 1)[-1]
        if authority.endswith(":"):
            return False
        if parsed.username is not None or parsed.password is not None:
            return False
        if parsed.scheme.lower() not in ("http", "https") or not parsed.hostname:
            return False
        port = parsed.port
        if port is not None and not (1 <= port <= 65535):
            return False
        return True
    except (TypeError, ValueError):
        return False


def _safe_upload_date(value):
    """Keep only yt-dlp's compact YYYYMMDD upload-date representation."""
    date = _safe_text(value)
    return date if re.fullmatch(r"[0-9]{8}", date) else ""


def _safe_text(value, fallback=""):
    if value is None:
        return fallback
    text = str(value).replace("\r", " ").replace("\n", " ").replace("\t", " ").strip()
    text = "".join(ch for ch in text if ord(ch) >= 32 and ord(ch) != 127)
    return text[:2048] if text else fallback


def _clean_headers(raw_headers):
    """Return short-lived request headers for the in-memory Android player/downloader only."""
    clean = {}
    if not isinstance(raw_headers, dict):
        return clean
    blocked = {"authorization", "proxy-authorization", "host", "content-length", "transfer-encoding", "connection", "proxy-connection", "keep-alive", "upgrade", "te", "trailer"}
    seen = set()
    for name, value in raw_headers.items():
        raw_key = str(name) if name is not None else ""
        raw_value = str(value) if value is not None else ""
        # Reject controls before text cleanup so a newline/NUL is not silently
        # converted into an apparently safe header value.
        if len(raw_key) > 128 or len(raw_value) > 4096:
            continue
        if any(ord(ch) < 32 or ord(ch) == 127 for ch in raw_key + raw_value):
            continue
        key = _safe_text(raw_key)
        val = _safe_text(raw_value)
        lowered = key.lower()
        if not key or len(key) > 128 or len(val) > 4096 or lowered in blocked:
            continue
        if not re.fullmatch(r"[A-Za-z0-9!#$%&'*+.^_|~-]+", key):
            continue
        if lowered in seen or any(ord(ch) < 32 or ord(ch) == 127 for ch in val):
            continue
        seen.add(lowered)
        clean[key] = val
    return clean


def _is_drm(item):
    """Treat any truthy extractor DRM marker as protected media."""
    return isinstance(item, dict) and bool(item.get("has_drm"))


def _safe_format_extension(value):
    extension = _safe_text(value).lower()
    return extension if re.fullmatch(r"[a-z0-9]{1,10}", extension) else ""


def _safe_format_id(value):
    return _safe_text(value)[:128]


def _safe_format_label(value):
    return _safe_text(value)[:320]


def _format_size(item):
    exact = _safe_int(item.get("filesize"), -1)
    approximate = _safe_int(item.get("filesize_approx"), -1)
    size = exact if exact > 0 else approximate
    if size <= 0 or size > 10 * 1024 * 1024 * 1024 * 1024:
        return -1, ""
    label = "%.1f MB" % (float(size) / (1024.0 * 1024.0))
    if exact <= 0:
        label = "~" + label
    return size, label


def _playlist_entry(entry):
    if not isinstance(entry, dict):
        return None
    entry_url = (entry.get("webpage_url") or entry.get("original_url")
                 or entry.get("url") or "")
    if not _valid_http_url(entry_url):
        return None
    thumbnail = entry.get("thumbnail") or ""
    clean_thumbnail = thumbnail.strip() if _valid_http_url(thumbnail) else ""
    return {
        "title": _safe_media_title(entry.get("title") or entry.get("id"), "عنصر بدون عنوان"),
        "url": entry_url.strip(),
        "thumbnail": _safe_thumbnail_url(clean_thumbnail),
        "duration": _safe_duration(entry.get("duration")),
    }


def _subtitle_tracks(info):
    """Return bounded downloadable subtitle tracks from extractor metadata."""
    tracks = []
    seen = set()
    for source_key, automatic in (("subtitles", False), ("automatic_captions", True)):
        languages = info.get(source_key)
        if not isinstance(languages, dict):
            continue
        for language, entries in languages.items():
            if not isinstance(entries, list):
                continue
            for item in entries:
                if not isinstance(item, dict) or not _valid_http_url(item.get("url")):
                    continue
                clean_language = _safe_text(language, "und")[:32] or "und"
                ext = _safe_text(item.get("ext")).lower()[:10]
                if ext not in ("vtt", "srt", "ass", "ssa", "ttml", "srv3", "json3"):
                    continue
                url = item["url"].strip()
                key = (clean_language, ext, url)
                if key in seen:
                    continue
                seen.add(key)
                tracks.append({"language": clean_language,
                               "name": _safe_text(item.get("name") or clean_language, clean_language)[:100],
                               "ext": ext, "url": url, "automatic": automatic})
                if len(tracks) >= 40:
                    return tracks
    return tracks


def _safe_media_title(value, fallback="وسائط بدون عنوان"):
    return _safe_text(value, fallback)[:300]


def _safe_thumbnail_url(value):
    candidate = value.strip() if isinstance(value, str) else ""
    return candidate if len(candidate) <= 4096 and _valid_http_url(candidate) else ""


def _safe_description(value):
    return _safe_text(value)[:4000]


def _safe_uploader(value):
    return _safe_text(value)[:200]


def _safe_media_id(value):
    return _safe_text(value)[:128]


def _safe_duration(value):
    return _bounded_int(value, 0, MAX_DURATION_SECONDS)


def _safe_height(value):
    return _bounded_int(value, 0, 16384)


def _safe_bitrate(value):
    return _bounded_int(value, 0, 10000000)


def _safe_fps(value):
    return min(1000.0, max(0.0, _safe_seconds(value, 0.0)))


def _safe_audio_channels(value):
    return _bounded_int(value, 0, 64)


def _safe_language(value):
    language = _safe_text(value)[:32]
    return language if re.fullmatch(r"[A-Za-z0-9_-]{1,32}", language) else ""


def _safe_protocol(value):
    return re.sub(r"[^A-Za-z0-9_.+-]", "", _safe_text(value))[:40]


def _safe_dynamic_range(value):
    cleaned = _safe_text(value)[:40]
    return cleaned if re.fullmatch(r"[A-Za-z0-9_.+ -]{1,40}", cleaned) else ""


def _safe_sample_rate(value):
    return _bounded_int(value, 0, 768000)


def _audio_track_language(item):
    """Return a normalized language when yt-dlp exposes it only in track metadata."""
    if not isinstance(item, dict):
        return ""
    track = item.get("audio_track")
    hints = []
    if isinstance(track, dict):
        for key in ("language", "display_name", "displayName", "name", "id"):
            value = track.get(key)
            if value is not None:
                hints.append(_safe_text(value))
    elif track is not None:
        hints.append(_safe_text(track))
    text = " ".join(hints).lower().replace("_", "-")
    if ("arabic" in text or "العربية" in text or "عربي" in text
            or re.search(r"(?:^|[^a-z0-9])ar(?:-[a-z0-9]+)?(?:$|[^a-z0-9])", text)):
        return "ar"
    if "english" in text or re.search(r"(?:^|[^a-z0-9])en(?:-[a-z0-9]+)?(?:$|[^a-z0-9])", text):
        return "en"
    return _safe_language(item.get("language"))


def _format_metadata(item):
    """Expose concise, bounded technical details for the format chooser."""
    return {
        "format_note": _safe_text(item.get("format_note"))[:100],
        "video_codec": _safe_text(item.get("vcodec"))[:80],
        "audio_codec": _safe_text(item.get("acodec"))[:80],
        "fps": _safe_fps(item.get("fps")),
        "dynamic_range": _safe_dynamic_range(item.get("dynamic_range")),
        "audio_channels": _safe_audio_channels(item.get("audio_channels")),
        "language": _audio_track_language(item),
        "protocol": _safe_protocol(item.get("protocol")),
        "abr": min(1000000, _safe_bitrate(item.get("abr"))),
        "asr": _safe_sample_rate(item.get("asr")),
    }


def _chapters(info):
    chapters = info.get("chapters")
    if not isinstance(chapters, list):
        return []
    result = []
    for chapter in chapters[:80]:
        if not isinstance(chapter, dict):
            continue
        start = min(float(MAX_DURATION_SECONDS), max(0.0, _safe_seconds(chapter.get("start_time"), 0.0)))
        end = min(float(MAX_DURATION_SECONDS), max(start, _safe_seconds(chapter.get("end_time"), start)))
        title = _safe_text(chapter.get("title"), "فصل بدون عنوان")[:160]
        if end - start < 0.25:
            continue
        if any(abs(existing["start"] - start) < 0.001
               and abs(existing["end"] - end) < 0.001 for existing in result):
            continue
        result.append({"start": start, "end": end, "title": title})
    result.sort(key=lambda chapter: (chapter["start"], chapter["end"]))
    return result


def _audio_language_priority(item):
    """Prefer Arabic audio tracks using every language hint exposed by yt-dlp."""
    if not isinstance(item, dict):
        return 1
    language = _safe_language(item.get("language")).lower().replace("_", "-")
    if language == "ar" or language.startswith("ar-"):
        return 0
    track = item.get("audio_track")
    track_hints = []
    if isinstance(track, dict):
        for key in ("id", "name", "display_name", "displayName", "language"):
            value = track.get(key)
            if value is not None:
                track_hints.append(_safe_text(value))
    elif track is not None:
        track_hints.append(_safe_text(track))
    hints = " ".join((
        _safe_text(item.get("format_note")),
        _safe_text(item.get("format_id")),
        _safe_text(item.get("format")),
        _safe_text(item.get("language")),
        _safe_text(item.get("language_preference")),
        " ".join(track_hints),
    )).lower().replace("_", "-")
    if ("arabic" in hints or "العربية" in hints or "عربي" in hints
            or re.search(r"(?:^|[^a-z0-9])ar(?:-[a-z0-9]+)?(?:$|[^a-z0-9])", hints)):
        return 0
    return 1


def extract(url, cookie_file=''):
    if not isinstance(url, str) or not _valid_http_url(url):
        raise ValueError("الرابط غير صالح. استخدم رابطًا يبدأ بـ http أو https.")
    url = url.strip()

    options = {
        "quiet": True,
        "no_warnings": True,
        # Extraction does not need a persistent yt-dlp cache; avoid unbounded app-private growth.
        "cachedir": False,
        "skip_download": True,
        "noplaylist": False,
        "extract_flat": "in_playlist",
        "playlistend": MAX_PLAYLIST_ENTRIES + 1,
        "socket_timeout": DEFAULT_TIMEOUT_SECONDS,
        "retries": 1,
        "extractor_retries": 1,
        "ignoreerrors": False,
        "http_headers": {"Accept-Language": "ar,en-US;q=0.9,en;q=0.8"},
        "extractor_args": {"youtube": {"lang": ["ar"]}},
    }

    cookie_path = os.path.realpath(cookie_file) if cookie_file else ""
    if cookie_path and os.path.isfile(cookie_path) and os.path.getsize(cookie_path) > 0:
        options["cookiefile"] = cookie_path

    with yt_dlp.YoutubeDL(options) as ydl:
        info = ydl.extract_info(url, download=False)

    if not isinstance(info, dict):
        raise ValueError("لم يتم العثور على بيانات الوسائط.")

    entries = info.get("entries")
    if entries is not None and info.get("_type") in ("playlist", "multi_video"):
        import itertools
        bounded_entries = list(itertools.islice(iter(entries), MAX_PLAYLIST_ENTRIES + 1))
        playlist_entries = []
        for entry in bounded_entries[:MAX_PLAYLIST_ENTRIES]:
            normalized = _playlist_entry(entry)
            if normalized:
                playlist_entries.append(normalized)
        if playlist_entries:
            playlist_count = _bounded_int(info.get("playlist_count"), 0)
            return json.dumps({
                "is_playlist": True,
                "title": _safe_text(info.get("title"), "قائمة تشغيل"),
                "entries": playlist_entries,
                "entries_total": playlist_count or len(playlist_entries),
                "entries_limited": (len(bounded_entries) > MAX_PLAYLIST_ENTRIES
                                    or playlist_count > MAX_PLAYLIST_ENTRIES),
            }, ensure_ascii=False, separators=(",", ":"))

    raw_formats = info.get("formats")
    if not isinstance(raw_formats, list):
        raw_formats = []

    host = (urlsplit(url).hostname or "").lower().rstrip(".")
    youtube_only_arabic = (
        host == "youtu.be" or host == "youtube.com" or host.endswith(".youtube.com")
        or host == "youtube-nocookie.com" or host.endswith(".youtube-nocookie.com")
    )

    # Prefer the highest-bitrate valid audio-only stream for video-only formats.
    best_audio = None
    for item in raw_formats:
        if not isinstance(item, dict) or _is_drm(item) or not _valid_http_url(item.get("url")):
            continue
        if item.get("vcodec") in (None, "none") and item.get("acodec") not in (None, "none"):
            # Arabic is mandatory on YouTube only. Other supported sites retain
            # their normal language-neutral audio selection behavior.
            language_priority = _audio_language_priority(item)
            if youtube_only_arabic and language_priority != 0:
                continue
            if best_audio is None:
                best_audio = item
            else:
                current_score = (language_priority,
                                 -_safe_int(item.get("abr")),
                                 -_safe_int(item.get("filesize")))
                best_score = (_audio_language_priority(best_audio),
                              -_safe_int(best_audio.get("abr")),
                              -_safe_int(best_audio.get("filesize")))
                if current_score < best_score:
                    best_audio = item

    formats = []
    seen = set()
    for item in raw_formats:
        if not isinstance(item, dict):
            continue
        if _is_drm(item):
            continue
        media_url = item.get("url")
        if not _valid_http_url(media_url):
            continue
        media_url = media_url.strip()
        vcodec = item.get("vcodec")
        acodec = item.get("acodec")
        video_only = vcodec not in (None, "none") and acodec in (None, "none")
        audio_only = vcodec in (None, "none") and acodec not in (None, "none")
        # Only explicitly identified Arabic audio is eligible for viewing or download.
        # Unknown-language muxed formats are rejected rather than silently playing English.
        if youtube_only_arabic and audio_only and _audio_language_priority(item) != 0:
            continue
        if youtube_only_arabic and not video_only and not audio_only \
                and acodec not in (None, "none") and _audio_language_priority(item) != 0:
            continue
        if youtube_only_arabic and video_only and best_audio is None:
            continue
        audio_url = best_audio.get("url", "") if video_only and best_audio else ""
        headers = _clean_headers(item.get("http_headers"))
        if video_only and best_audio:
            for name, value in _clean_headers(best_audio.get("http_headers")).items():
                headers.setdefault(name, value)

        format_id = _safe_format_id(item.get("format_id"))
        key = (format_id, media_url, audio_url)
        if key in seen:
            continue
        seen.add(key)

        height = _safe_height(item.get("height"))
        bitrate = _safe_bitrate(item.get("tbr") or item.get("abr"))
        ext = _safe_format_extension(item.get("ext"))
        vcodec_name = _safe_text(vcodec)[:80]
        acodec_name = _safe_text(acodec)[:80]
        codec = acodec_name if audio_only else vcodec_name
        if codec and codec != "none":
            codec = codec.split(".")[0].split("-")[0].upper()

        size_value, size_label = _format_size(item)
        details = [ext.upper() if ext else ""]
        if codec:
            details.append(codec)
        if size_label:
            details.append(size_label)
        fps = _safe_fps(item.get("fps"))
        dynamic_range = _safe_dynamic_range(item.get("dynamic_range"))
        audio_channels = _safe_audio_channels(item.get("audio_channels"))
        if fps > 0 and not audio_only:
            details.append(("%g" % fps) + " fps")
        if dynamic_range and dynamic_range.lower() not in ("sdr", "unknown"):
            details.append(dynamic_range)
        if audio_only and audio_channels > 0:
            details.append(str(audio_channels) + " ch")
        if format_id:
            details.append("ID " + format_id)
        suffix = " • " + " • ".join(part for part in details if part)

        if audio_only:
            label = (str(bitrate) + " kbps • صوت") if bitrate else "صوت"
            label += suffix
        elif height:
            label = str(height) + "p" + suffix
        else:
            label = _safe_text(item.get("format_note") or format_id, "جودة المصدر") + suffix

        metadata = _format_metadata(item)
        if youtube_only_arabic and video_only and best_audio is not None:
            metadata["language"] = "ar"

        formats.append({
            "format_id": format_id,
            "label": _safe_format_label(label),
            "url": media_url,
            "audio_url": audio_url,
            "ext": ext,
            "mime_type": ("audio/" if audio_only else "video/") + ext if ext else "",
            "filesize": size_value,
            "height": height,
            "tbr": bitrate,
            "audio_only": audio_only,
            "video_only": video_only,
            "video_codec": vcodec_name[:80],
            "audio_codec": acodec_name[:80],
            "headers": headers,
            **metadata,
        })
        if len(formats) >= MAX_FORMATS:
            break

    if not formats:
        raise ValueError("الموقع لم يُرجع روابط تنزيل مباشرة قابلة للاستخدام.")

    result = {
        "title": _safe_media_title(info.get("title")),
        "thumbnail": _safe_thumbnail_url(info.get("thumbnail")),
        "duration": _safe_duration(info.get("duration")),
        "formats": formats,
        "subtitles": _subtitle_tracks(info),
        "chapters": _chapters(info),
        "uploader": _safe_uploader(info.get("uploader") or info.get("channel")),
        "upload_date": _safe_upload_date(info.get("upload_date")),
        "view_count": _bounded_int(info.get("view_count"), 0),
        "description": _safe_description(info.get("description")),
        "media_id": _safe_media_id(info.get("id")),
    }
    return json.dumps(result, ensure_ascii=False, separators=(",", ":"))
