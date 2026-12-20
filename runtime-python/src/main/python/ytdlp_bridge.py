import json
import yt_dlp

MAX_FORMATS = 80

def extract(url, cookie_file=''):
    options = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "noplaylist": False,
        "extract_flat": "in_playlist",
        "playlistend": 51,
        "socket_timeout": 20,
        "retries": 1,
        "extractor_retries": 1,
        "ignoreerrors": False,
    }
    if cookie_file:
        import os
        if os.path.isfile(cookie_file) and os.path.getsize(cookie_file) > 0:
            options["cookiefile"] = cookie_file

    with yt_dlp.YoutubeDL(options) as ydl:
        info = ydl.extract_info(url, download=False)

    if not isinstance(info, dict):
        raise ValueError("لم يتم العثور على بيانات الوسائط.")

    entries = info.get("entries")
    if entries is not None and info.get("_type") in ("playlist", "multi_video"):
        import itertools
        bounded_entries = list(itertools.islice(iter(entries), 51))
        playlist_entries = []
        for entry in bounded_entries[:50]:
            if not isinstance(entry, dict):
                continue
            entry_url = entry.get("webpage_url") or entry.get("original_url") or entry.get("url")
            if entry_url and not str(entry_url).startswith(("http://", "https://")):
                entry_id = entry.get("id") or entry_url
                entry_url = "https://www.youtube.com/watch?v=" + str(entry_id)
            if not entry_url:
                continue
            playlist_entries.append({
                "title": entry.get("title") or entry.get("id") or "عنصر بدون عنوان",
                "url": str(entry_url),
                "thumbnail": entry.get("thumbnail") or "",
                "duration": int(entry.get("duration") or 0),
            })
        if playlist_entries:
            playlist_count = info.get("playlist_count")
            return json.dumps({
                "is_playlist": True,
                "title": info.get("title") or "قائمة تشغيل",
                "entries": playlist_entries,
                "entries_total": playlist_count or len(playlist_entries),
                "entries_limited": len(bounded_entries) > 50 or (playlist_count or 0) > 50,
            }, ensure_ascii=False, separators=(",", ":"))

    raw_formats = info.get("formats") or []
    best_audio = None
    for item in raw_formats:
        if item.get("url") and item.get("vcodec") == "none" and item.get("acodec") not in (None, "none"):
            if best_audio is None or (item.get("abr") or 0) > (best_audio.get("abr") or 0):
                best_audio = item

    formats = []
    seen = set()
    for item in raw_formats:
        media_url = item.get("url")
        if not media_url:
            continue
        vcodec = item.get("vcodec")
        acodec = item.get("acodec")
        video_only = vcodec not in (None, "none") and acodec in (None, "none")
        audio_only = vcodec == "none" and acodec not in (None, "none")
        audio_url = best_audio.get("url", "") if video_only and best_audio else ""
        headers = dict(item.get("http_headers") or {})
        if video_only and best_audio:
            for name, value in (best_audio.get("http_headers") or {}).items():
                headers.setdefault(name, value)
        headers = {
            str(name): str(value) for name, value in headers.items()
            if str(name).lower() not in ("cookie", "authorization", "proxy-authorization")
        }
        key = (item.get("format_id"), media_url, audio_url)
        if key in seen:
            continue
        seen.add(key)

        height = int(item.get("height") or 0)
        bitrate = int(item.get("tbr") or item.get("abr") or 0)
        ext = item.get("ext") or ""
        format_id = str(item.get("format_id") or "")
        vcodec_name = str(item.get("vcodec") or "")
        acodec_name = str(item.get("acodec") or "")
        codec = acodec_name if audio_only else vcodec_name
        if codec and codec != "none":
            # Keep the codec identifier concise while retaining the source's actual value.
            codec = codec.split(".")[0].split("-")[0].upper()
        size_value = item.get("filesize") or item.get("filesize_approx")
        size_label = ""
        if size_value:
            size_mb = float(size_value) / (1024.0 * 1024.0)
            size_label = ("~" if not item.get("filesize") else "") + ("%.1f MB" % size_mb)
        details = [ext.upper() if ext else ""]
        if codec:
            details.append(codec)
        if size_label:
            details.append(size_label)
        if format_id:
            details.append("ID " + format_id)
        suffix = " • " + " • ".join(part for part in details if part)
        if audio_only:
            label = (str(bitrate) + " kbps • صوت") if bitrate else "صوت"
            label += suffix
        elif height:
            label = str(height) + "p" + suffix
        else:
            label = (item.get("format_note") or format_id or "جودة المصدر") + suffix
        formats.append({
            "format_id": format_id,
            "label": label,
            "url": media_url,
            "audio_url": audio_url,
            "ext": ext,
            "mime_type": ("audio/" if audio_only else "video/") + ext if ext else "",
            "filesize": int(item.get("filesize") or item.get("filesize_approx") or -1),
            "height": height,
            "tbr": bitrate,
            "audio_only": audio_only,
            "video_only": video_only,
            "headers": headers,
        })
        if len(formats) >= MAX_FORMATS:
            break

    if not formats:
        raise ValueError("الموقع لم يُرجع روابط تنزيل مباشرة قابلة للاستخدام.")

    result = {
        "title": info.get("title") or "وسائط بدون عنوان",
        "thumbnail": info.get("thumbnail") or "",
        "duration": int(info.get("duration") or 0),
        "formats": formats,
    }
    return json.dumps(result, ensure_ascii=False, separators=(",", ":"))
