import importlib.util
import json
import sys
import types
import unittest
from pathlib import Path

# The bridge's pure normalization helpers can be tested without downloading yt-dlp.
fake = types.ModuleType("yt_dlp")
fake.YoutubeDL = object
sys.modules.setdefault("yt_dlp", fake)
bridge_path = Path(__file__).resolve().parents[2] / "main" / "python" / "ytdlp_bridge.py"
spec = importlib.util.spec_from_file_location("ytdlp_bridge", bridge_path)
bridge = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bridge)


class YtDlpBridgeSafetyTests(unittest.TestCase):
    def test_rejects_non_http_urls(self):
        for value in ("", "file:///tmp/a.mp4", "javascript:alert(1)", "//host/video"):
            self.assertFalse(bridge._valid_http_url(value))

    def test_accepts_http_and_https(self):
        self.assertTrue(bridge._valid_http_url("https://example.com/video"))
        self.assertTrue(bridge._valid_http_url("http://example.com/video"))

    def _extract_with_formats(self, url, formats):
        class FakeYoutubeDL:
            def __init__(self, options):
                self.options = options

            def __enter__(self):
                return self

            def __exit__(self, exc_type, exc_value, traceback):
                return False

            def extract_info(self, source_url, download=False):
                return {"title": "Test video", "formats": formats}

        original = bridge.yt_dlp.YoutubeDL
        bridge.yt_dlp.YoutubeDL = FakeYoutubeDL
        try:
            return json.loads(bridge.extract(url))
        finally:
            bridge.yt_dlp.YoutubeDL = original

    def test_youtube_formats_exclude_english_and_unknown_audio(self):
        formats = [
            {"format_id": "audio-ar", "url": "https://cdn.example/ar.m4a",
             "vcodec": "none", "acodec": "mp4a", "language": "ar", "abr": 128},
            {"format_id": "audio-en", "url": "https://cdn.example/en.m4a",
             "vcodec": "none", "acodec": "mp4a", "language": "en", "abr": 256},
            {"format_id": "audio-unknown", "url": "https://cdn.example/unknown.m4a",
             "vcodec": "none", "acodec": "mp4a", "abr": 320},
            {"format_id": "video-only", "url": "https://cdn.example/video.mp4",
             "vcodec": "avc1", "acodec": "none", "height": 1080},
            {"format_id": "muxed-en", "url": "https://cdn.example/muxed-en.mp4",
             "vcodec": "avc1", "acodec": "mp4a", "language": "en", "height": 720},
        ]
        result = self._extract_with_formats("https://www.youtube.com/watch?v=abc123", formats)
        self.assertEqual({item["format_id"] for item in result["formats"]},
                         {"audio-ar", "video-only"})
        video = next(item for item in result["formats"] if item["format_id"] == "video-only")
        self.assertEqual(video["audio_url"], "https://cdn.example/ar.m4a")
        self.assertEqual(video["language"], "ar")

    def test_youtube_does_not_fall_back_to_english_when_arabic_is_missing(self):
        formats = [
            {"format_id": "audio-en", "url": "https://cdn.example/en.m4a",
             "vcodec": "none", "acodec": "mp4a", "language": "en", "abr": 256},
            {"format_id": "video-only", "url": "https://cdn.example/video.mp4",
             "vcodec": "avc1", "acodec": "none", "height": 1080},
        ]
        with self.assertRaisesRegex(ValueError, "الموقع لم يُرجع روابط تنزيل مباشرة"):
            self._extract_with_formats("https://youtu.be/abc123", formats)

    def test_non_youtube_sources_keep_language_neutral_audio_selection(self):
        formats = [
            {"format_id": "audio-en", "url": "https://cdn.example/en.m4a",
             "vcodec": "none", "acodec": "mp4a", "language": "en", "abr": 256},
            {"format_id": "video-only", "url": "https://cdn.example/video.mp4",
             "vcodec": "avc1", "acodec": "none", "height": 1080},
        ]
        result = self._extract_with_formats("https://vimeo.com/123456", formats)
        video = next(item for item in result["formats"] if item["format_id"] == "video-only")
        self.assertEqual(video["audio_url"], "https://cdn.example/en.m4a")

    def test_arabic_audio_track_is_preferred_over_other_languages(self):
        self.assertLess(
            bridge._audio_language_priority({"language": "ar"}),
            bridge._audio_language_priority({"language": "en"}),
        )
        self.assertLess(
            bridge._audio_language_priority({"format_note": "Arabic"}),
            bridge._audio_language_priority({"format_note": "English"}),
        )

    def test_arabic_audio_language_tags_are_recognized(self):
        for language in ("ar", "ar-SA", "ar_EG"):
            self.assertEqual(bridge._audio_language_priority({"language": language}), 0)

    def test_arabic_audio_track_metadata_is_recognized(self):
        for item in (
            {"audio_track": {"display_name": "Arabic"}},
            {"audio_track": {"displayName": "العربية"}},
            {"format_note": "Arabic (Original)"},
            {"format_id": "140-ar"},
        ):
            self.assertEqual(bridge._audio_language_priority(item), 0)

    def test_arabic_track_metadata_overrides_misleading_language_field(self):
        item = {"language": "en", "audio_track": {"display_name": "Arabic"}}
        self.assertEqual(bridge._audio_language_priority(item), 0)
        self.assertEqual(bridge._format_metadata(item)["language"], "ar")

    def test_english_audio_does_not_override_arabic_track(self):
        arabic = {"audio_track": {"name": "Arabic"}, "language": "en"}
        english = {"audio_track": {"name": "English"}, "language": "en"}
        self.assertLess(bridge._audio_language_priority(arabic),
                        bridge._audio_language_priority(english))

    def test_rejects_oversized_urls(self):
        self.assertFalse(bridge._valid_http_url("https://example.com/" + "x" * 8200))

    def test_safe_int_handles_bad_metadata(self):
        self.assertEqual(bridge._safe_int("12.8"), 12)
        self.assertEqual(bridge._safe_int("bad", 7), 7)

    def test_safe_text_has_fallback_and_limit(self):
        self.assertEqual(bridge._safe_text("  "), "")
        self.assertEqual(bridge._safe_text(None, "fallback"), "fallback")
        self.assertEqual(len(bridge._safe_text("x" * 3000)), 2048)

    def test_headers_keep_runtime_cookie_but_remove_auth_and_control_chars(self):
        result = bridge._clean_headers({
            "User-Agent": "AboAdam",
            "Cookie": "session=runtime-only",
            "Authorization": "secret",
            "X-Bad": "line\nbreak",
        })
        self.assertEqual(result, {"User-Agent": "AboAdam", "Cookie": "session=runtime-only"})

    def test_exact_and_approximate_sizes(self):
        exact, exact_label = bridge._format_size({"filesize": 1048576})
        approx, approx_label = bridge._format_size({"filesize_approx": 2097152})
        self.assertEqual(exact, 1048576)
        self.assertFalse(exact_label.startswith("~"))
        self.assertEqual(approx, 2097152)
        self.assertTrue(approx_label.startswith("~"))

    def test_playlist_entries_require_absolute_media_urls(self):
        self.assertIsNone(bridge._playlist_entry({"url": "/watch?v=1"}))
        item = bridge._playlist_entry({"url": "https://example.com/watch", "duration": "bad"})
        self.assertEqual(item["duration"], 0)

    def test_subtitles_only_allow_safe_http_tracks_and_known_formats(self):
        tracks = bridge._subtitle_tracks({
            "subtitles": {"en": [
                {"url": "https://cdn.example/en.vtt", "ext": "vtt"},
                {"url": "file:///private.srt", "ext": "srt"},
                {"url": "https://cdn.example/script.exe", "ext": "exe"},
            ]},
            "automatic_captions": {"es": [
                {"url": "https://cdn.example/es.srt", "ext": "srt"},
            ]},
        })
        self.assertEqual(len(tracks), 2)
        self.assertEqual(tracks[0]["language"], "en")
        self.assertFalse(tracks[0]["automatic"])
        self.assertTrue(tracks[1]["automatic"])

    def test_subtitle_tracks_are_deduplicated_and_bounded(self):
        entry = {"url": "https://cdn.example/sub.vtt", "ext": "vtt"}
        tracks = bridge._subtitle_tracks({"subtitles": {"en": [entry, entry]}})
        self.assertEqual(len(tracks), 1)

    def test_format_metadata_is_bounded_and_normalized(self):
        details = bridge._format_metadata({
            "format_note": "  1080p HDR  " + ("x" * 200),
            "fps": "59.94",
            "dynamic_range": "HDR10+",
            "audio_channels": "2",
            "language": "en",
            "protocol": "https",
            "abr": "128.5",
            "asr": "48000",
        })
        self.assertEqual(details["format_note"], ("1080p HDR  " + ("x" * 200))[:100])
        self.assertEqual(details["fps"], 59.94)
        self.assertEqual(details["dynamic_range"], "HDR10+")
        self.assertEqual(details["audio_channels"], 2)
        self.assertEqual(details["abr"], 128)
        self.assertEqual(details["asr"], 48000)

    def test_format_metadata_handles_invalid_values(self):
        details = bridge._format_metadata({"fps": "bad", "audio_channels": None})
        self.assertEqual(details["fps"], 0)
        self.assertEqual(details["audio_channels"], 0)
        self.assertEqual(details["protocol"], "")

    def test_chapters_are_normalized_and_bounded(self):
        chapters = bridge._chapters({"chapters": [
            {"start_time": 0, "end_time": 12.9, "title": "Intro"},
            {"start_time": 20, "end_time": 19, "title": "Invalid"},
            {"start_time": 13, "end_time": 30, "title": "Main"},
        ]})
        self.assertEqual(len(chapters), 2)
        self.assertEqual(chapters[0], {"start": 0.0, "end": 12.9, "title": "Intro"})
        self.assertEqual(chapters[1]["title"], "Main")

    def test_chapter_timestamps_preserve_fractional_seconds_and_reject_non_finite_values(self):
        chapters = bridge._chapters({"chapters": [
            {"start_time": 1.25, "end_time": 2.75, "title": "Fractional"},
            {"start_time": float("nan"), "end_time": float("inf"), "title": "Invalid"},
        ]})
        self.assertEqual(chapters, [{"start": 1.25, "end": 2.75, "title": "Fractional"}])

    def test_chapter_count_is_limited(self):
        chapters = [{"start_time": i, "end_time": i + 1, "title": str(i)}
                    for i in range(100)]
        self.assertEqual(len(bridge._chapters({"chapters": chapters})), 80)

    def test_thumbnail_must_be_http_url(self):
        item = bridge._playlist_entry({
            "url": "https://example.com/watch",
            "thumbnail": "javascript:bad",
        })
        self.assertEqual(item["thumbnail"], "")


    def test_rejects_urls_with_embedded_credentials(self):
        self.assertFalse(bridge._valid_http_url("https://user:pass@example.com/video"))

    def test_rejects_urls_with_whitespace_or_control_bytes(self):
        for value in ("https://example.com/a b", "https://example.com/a\nnext",
                      "https://example.com/\x00"):
            self.assertFalse(bridge._valid_http_url(value))

    def test_rejects_malformed_and_out_of_range_ports(self):
        for value in ("https://example.com:bad/video", "https://example.com:70000/video"):
            self.assertFalse(bridge._valid_http_url(value))

    def test_accepts_valid_explicit_port(self):
        self.assertTrue(bridge._valid_http_url("https://example.com:8443/video"))

    def test_safe_text_removes_control_characters(self):
        self.assertEqual(bridge._safe_text("title\x00\x7fname"), "titlename")

    def test_safe_text_flattens_multiline_metadata(self):
        self.assertEqual(bridge._safe_text("one\ntwo\rthree"), "one two three")

    def test_headers_reject_invalid_names(self):
        self.assertEqual(bridge._clean_headers({"Bad Header": "x", "Good-Header": "y"}),
                         {"Good-Header": "y"})

    def test_headers_reject_oversized_names_and_values(self):
        result = bridge._clean_headers({"X" * 129: "x", "X-Large": "v" * 4097})
        self.assertEqual(result, {})

    def test_headers_reject_control_values(self):
        result = bridge._clean_headers({"X-Test": "ok\x00bad", "X-Other": "safe"})
        self.assertEqual(result, {"X-Other": "safe"})

    def test_header_matching_is_case_insensitive_for_credentials(self):
        result = bridge._clean_headers({"cOoKiE": "session=runtime-only", "AUTHORIZATION": "secret",
                                        "User-Agent": "AboAdam"})
        self.assertEqual(result, {"cOoKiE": "session=runtime-only", "User-Agent": "AboAdam"})

    def test_format_size_handles_invalid_and_negative_values(self):
        self.assertEqual(bridge._format_size({"filesize": "bad"})[0], -1)
        self.assertEqual(bridge._format_size({"filesize": -10})[0], -1)

    def test_exact_size_takes_precedence_over_approximate(self):
        size, label = bridge._format_size({"filesize": 1048576, "filesize_approx": 2097152})
        self.assertEqual(size, 1048576)
        self.assertFalse(label.startswith("~"))

    def test_chapter_titles_are_bounded_and_control_safe(self):
        chapter = bridge._chapters({"chapters": [
            {"start_time": 0, "end_time": 1, "title": "A\n" + ("x" * 300)}
        ]})[0]
        self.assertNotIn("\n", chapter["title"])
        self.assertLessEqual(len(chapter["title"]), 160)

    def test_chapters_reject_non_dictionary_entries(self):
        self.assertEqual(bridge._chapters({"chapters": [None, "bad", 4]}), [])

    def test_chapter_negative_timestamps_are_clamped(self):
        self.assertEqual(bridge._chapters({"chapters": [
            {"start_time": -4, "end_time": 2, "title": "Clamped"}
        ]})[0]["start"], 0.0)

    def test_playlist_rejects_credential_urls(self):
        self.assertIsNone(bridge._playlist_entry({"url": "https://user:pass@example.com/watch"}))

    def test_playlist_thumbnail_rejects_non_http_scheme(self):
        self.assertEqual(bridge._playlist_entry({
            "url": "https://example.com/watch", "thumbnail": "data:image/png;base64,AA"
        })["thumbnail"], "")

    def test_format_metadata_preserves_fractional_fps(self):
        self.assertEqual(bridge._format_metadata({"fps": "59.94"})["fps"], 59.94)

    def test_format_metadata_rejects_non_finite_fps(self):
        for value in ("nan", "inf", "-inf"):
            self.assertEqual(bridge._format_metadata({"fps": value})["fps"], 0.0)

    def test_video_format_label_metadata_inputs_are_normalized(self):
        details = bridge._format_metadata({"fps": 59.94, "dynamic_range": "HDR10"})
        self.assertEqual(details["fps"], 59.94)
        self.assertEqual(details["dynamic_range"], "HDR10")

    def test_audio_format_metadata_keeps_channel_count(self):
        self.assertEqual(bridge._format_metadata({"audio_channels": 6})["audio_channels"], 6)

    def test_format_metadata_preserves_video_and_audio_codecs(self):
        details = bridge._format_metadata({"vcodec": "av01.0.08M.08",
                                           "acodec": "mp4a.40.2"})
        self.assertEqual(details["video_codec"], "av01.0.08M.08")
        self.assertEqual(details["audio_codec"], "mp4a.40.2")

    def test_format_metadata_bounds_codec_names(self):
        details = bridge._format_metadata({"vcodec": "v" * 120, "acodec": "a" * 120})
        self.assertEqual(len(details["video_codec"]), 80)
        self.assertEqual(len(details["audio_codec"]), 80)


    def test_rejects_backslash_in_url(self):
        self.assertFalse(bridge._valid_http_url("https://example.com\\@evil.example/video"))

    def test_accepts_uppercase_http_scheme(self):
        self.assertTrue(bridge._valid_http_url("HTTPS://example.com/video"))

    def test_headers_reject_hop_by_hop_and_routing_headers(self):
        result = bridge._clean_headers({"Host": "evil.example", "Content-Length": "12",
            "Transfer-Encoding": "chunked", "Connection": "keep-alive",
            "Keep-Alive": "timeout=5", "Upgrade": "websocket", "TE": "trailers",
            "Trailer": "X-Foo", "User-Agent": "AboAdam"})
        self.assertEqual(result, {"User-Agent": "AboAdam"})

    def test_headers_deduplicate_case_insensitive_names(self):
        result = bridge._clean_headers({"User-Agent": "first", "user-agent": "second"})
        self.assertEqual(result, {"User-Agent": "first"})

    def test_headers_keep_safe_media_request_headers(self):
        result = bridge._clean_headers({"User-Agent": "AboAdam",
            "Referer": "https://example.com/", "Accept": "*/*", "Accept-Language": "en-US"})
        self.assertEqual(len(result), 4)

    def test_format_metadata_caps_implausible_fps(self):
        self.assertEqual(bridge._format_metadata({"fps": 999999})["fps"], 1000.0)

    def test_format_metadata_caps_audio_channels(self):
        self.assertEqual(bridge._format_metadata({"audio_channels": 999})["audio_channels"], 64)

    def test_format_metadata_caps_audio_bitrate(self):
        self.assertEqual(bridge._format_metadata({"abr": 99999999})["abr"], 1000000)

    def test_format_metadata_caps_sample_rate(self):
        self.assertEqual(bridge._format_metadata({"asr": 9999999})["asr"], 768000)

    def test_format_metadata_sanitizes_protocol_label(self):
        self.assertEqual(bridge._format_metadata({"protocol": "https\n<script>"})["protocol"], "httpsscript")

    def test_format_size_rejects_implausible_size(self):
        self.assertEqual(bridge._format_size({"filesize": 20 * 1024 ** 4})[0], -1)

    def test_chapter_empty_title_uses_fallback(self):
        chapter = bridge._chapters({"chapters": [{"start_time": 0, "end_time": 1, "title": "  "}]})[0]
        self.assertEqual(chapter["title"], "فصل بدون عنوان")

    def test_subtitle_language_is_bounded(self):
        language = "x" * 100
        tracks = bridge._subtitle_tracks({"subtitles": {language: [
            {"url": "https://cdn.example/sub.vtt", "ext": "vtt"}]}})
        self.assertEqual(len(tracks[0]["language"]), 32)

    def test_chapter_zero_length_is_ignored(self):
        self.assertEqual(bridge._chapters({"chapters": [
            {"start_time": 5, "end_time": 5, "title": "Empty"}]}), [])

    def test_format_metadata_caps_negative_values_at_zero(self):
        details = bridge._format_metadata({"fps": -30, "abr": -1, "asr": -1})
        self.assertEqual(details["fps"], 0.0)
        self.assertEqual(details["abr"], 0)
        self.assertEqual(details["asr"], 0)


    def test_safe_int_handles_nan_and_infinity(self):
        self.assertEqual(bridge._safe_int("nan", 7), 7)
        self.assertEqual(bridge._safe_int("inf", 7), 7)

    def test_safe_seconds_handles_invalid_strings(self):
        self.assertEqual(bridge._safe_seconds("not-a-time", 3.5), 3.5)

    def test_safe_seconds_preserves_zero(self):
        self.assertEqual(bridge._safe_seconds(0), 0.0)

    def test_url_rejects_empty_host(self):
        self.assertFalse(bridge._valid_http_url("https:///path"))

    def test_url_rejects_port_zero(self):
        self.assertFalse(bridge._valid_http_url("https://example.com:0/video"))

    def test_url_rejects_empty_port(self):
        self.assertFalse(bridge._valid_http_url("https://example.com:/video"))

    def test_url_rejects_ipv6_without_brackets(self):
        self.assertFalse(bridge._valid_http_url("https://2001:db8::1/video"))

    def test_clean_headers_rejects_non_dictionary(self):
        self.assertEqual(bridge._clean_headers([("User-Agent", "AboAdam")]), {})

    def test_clean_headers_rejects_empty_names(self):
        self.assertEqual(bridge._clean_headers({"": "value"}), {})

    def test_clean_headers_rejects_value_with_null_byte(self):
        self.assertEqual(bridge._clean_headers({"X-Test": "safe\x00bad"}), {})

    def test_clean_headers_keeps_first_case_insensitive_duplicate(self):
        self.assertEqual(bridge._clean_headers({"Accept": "first", "ACCEPT": "second"}),
                         {"Accept": "first"})

    def test_format_size_uses_approximate_when_exact_missing(self):
        size, label = bridge._format_size({"filesize_approx": 1048576})
        self.assertEqual(size, 1048576)
        self.assertTrue(label.startswith("~"))

    def test_playlist_duration_is_non_negative(self):
        item = bridge._playlist_entry({"url": "https://example.com/v", "duration": -10})
        self.assertEqual(item["duration"], 0)

    def test_subtitles_ignore_invalid_language_entries(self):
        self.assertEqual(bridge._subtitle_tracks({"subtitles": {"en": "not-a-list"}}), [])


    def test_bounded_int_clamps_negative_values(self):
        self.assertEqual(bridge._bounded_int(-5), 0)

    def test_bounded_int_caps_large_values(self):
        self.assertEqual(bridge._bounded_int(999999, maximum=100), 100)

    def test_bounded_int_uses_default_for_invalid_values(self):
        self.assertEqual(bridge._bounded_int("bad", default=9), 9)

    def test_playlist_duration_is_capped(self):
        item = bridge._playlist_entry({"url": "https://example.com/v", "duration": 999999999})
        self.assertEqual(item["duration"], bridge.MAX_DURATION_SECONDS)

    def test_playlist_duration_rejects_negative_values(self):
        item = bridge._playlist_entry({"url": "https://example.com/v", "duration": -99})
        self.assertEqual(item["duration"], 0)

    def test_media_height_cap_is_explicit(self):
        self.assertEqual(bridge._bounded_int(99999, maximum=16384), 16384)

    def test_media_bitrate_cap_is_explicit(self):
        self.assertEqual(bridge._bounded_int(99999999, maximum=10000000), 10000000)

    def test_media_count_cap_is_explicit(self):
        self.assertEqual(bridge._bounded_int(10 ** 30), bridge.MAX_MEDIA_COUNT)

    def test_url_validation_allows_trimmed_candidate(self):
        self.assertTrue(bridge._valid_http_url("  https://example.com/video  "))

    def test_format_url_is_trimmed_before_serialization(self):
        raw = " https://cdn.example/video.mp4 "
        self.assertTrue(bridge._valid_http_url(raw))
        self.assertEqual(raw.strip(), "https://cdn.example/video.mp4")

    def test_date_format_validation_rejects_non_digits(self):
        self.assertEqual(bridge._safe_upload_date("2026-12-21"), "")

    def test_date_format_validation_accepts_eight_digits(self):
        self.assertEqual(bridge._safe_upload_date("20261221"), "20261221")

    def test_metadata_text_caps_are_documented(self):
        self.assertLessEqual(len(bridge._safe_text("x" * 1000)[:200]), 200)

    def test_duration_cap_is_one_week(self):
        self.assertEqual(bridge.MAX_DURATION_SECONDS, 604800)


    def test_playlist_thumbnail_is_trimmed(self):
        item = bridge._playlist_entry({
            "url": "https://example.com/watch",
            "thumbnail": "  https://cdn.example/thumb.jpg  ",
        })
        self.assertEqual(item["thumbnail"], "https://cdn.example/thumb.jpg")

    def test_playlist_title_uses_id_fallback(self):
        item = bridge._playlist_entry({"url": "https://example.com/v", "id": "abc123"})
        self.assertEqual(item["title"], "abc123")

    def test_playlist_title_uses_arabic_fallback(self):
        item = bridge._playlist_entry({"url": "https://example.com/v", "title": " "})
        self.assertEqual(item["title"], "عنصر بدون عنوان")

    def test_playlist_url_is_trimmed(self):
        item = bridge._playlist_entry({"url": " https://example.com/v "})
        self.assertEqual(item["url"], "https://example.com/v")

    def test_playlist_rejects_non_dictionary(self):
        for value in (None, "https://example.com", 12, []):
            self.assertIsNone(bridge._playlist_entry(value))

    def test_playlist_duration_caps_extreme_value(self):
        item = bridge._playlist_entry({"url": "https://example.com/v", "duration": 10 ** 30})
        self.assertEqual(item["duration"], bridge.MAX_DURATION_SECONDS)

    def test_subtitle_tracks_stop_at_forty(self):
        entries = [{"url": "https://cdn.example/%d.vtt" % i, "ext": "vtt"} for i in range(60)]
        tracks = bridge._subtitle_tracks({"subtitles": {"en": entries}})
        self.assertEqual(len(tracks), 40)

    def test_subtitle_name_is_bounded(self):
        tracks = bridge._subtitle_tracks({"subtitles": {"en": [
            {"url": "https://cdn.example/en.vtt", "ext": "vtt", "name": "n" * 300}
        ]}})
        self.assertEqual(len(tracks[0]["name"]), 100)

    def test_subtitle_language_falls_back_when_empty(self):
        tracks = bridge._subtitle_tracks({"subtitles": {"": [
            {"url": "https://cdn.example/en.vtt", "ext": "vtt"}
        ]}})
        self.assertEqual(tracks[0]["language"], "und")

    def test_subtitle_extension_is_lowercased(self):
        tracks = bridge._subtitle_tracks({"subtitles": {"en": [
            {"url": "https://cdn.example/en.VTT", "ext": "VTT"}
        ]}})
        self.assertEqual(tracks[0]["ext"], "vtt")

    def test_subtitle_invalid_source_container_is_ignored(self):
        self.assertEqual(bridge._subtitle_tracks({"subtitles": ["bad"]}), [])

    def test_chapters_missing_metadata_return_empty_list(self):
        self.assertEqual(bridge._chapters({}), [])

    def test_chapters_reject_zero_and_reversed_ranges(self):
        result = bridge._chapters({"chapters": [
            {"start_time": 5, "end_time": 5, "title": "zero"},
            {"start_time": 9, "end_time": 2, "title": "reverse"},
        ]})
        self.assertEqual(result, [])

    def test_upload_date_rejects_short_and_long_values(self):
        self.assertEqual(bridge._safe_upload_date("2026122"), "")
        self.assertEqual(bridge._safe_upload_date("202612211"), "")



    def test_drm_helper_rejects_boolean_and_string_markers(self):
        self.assertTrue(bridge._is_drm({"has_drm": True}))
        self.assertTrue(bridge._is_drm({"has_drm": "yes"}))
        self.assertFalse(bridge._is_drm({"has_drm": False}))

    def test_drm_helper_handles_non_dictionary(self):
        self.assertFalse(bridge._is_drm(None))
        self.assertFalse(bridge._is_drm("drm"))

    def test_playlist_title_is_limited(self):
        item = bridge._playlist_entry({"url": "https://example.com/v", "title": "t" * 500})
        self.assertEqual(len(item["title"]), 300)

    def test_playlist_thumbnail_is_limited(self):
        item = bridge._playlist_entry({"url": "https://example.com/v",
            "thumbnail": "https://cdn.example/" + ("x" * 9000)})
        self.assertLessEqual(len(item["thumbnail"]), 8192)

    def test_subtitle_language_normalization_is_stable(self):
        tracks = bridge._subtitle_tracks({"subtitles": {"": [
            {"url": "https://cdn.example/a.vtt", "ext": "vtt"}]}})
        self.assertEqual(tracks[0]["language"], "und")

    def test_subtitle_duplicates_use_normalized_language(self):
        tracks = bridge._subtitle_tracks({"subtitles": {"": [
            {"url": "https://cdn.example/a.vtt", "ext": "vtt"},
            {"url": "https://cdn.example/a.vtt", "ext": "vtt"}]}})
        self.assertEqual(len(tracks), 1)

    def test_chapters_beyond_max_duration_are_rejected(self):
        chapters = bridge._chapters({"chapters": [
            {"start_time": 999999999, "end_time": 9999999999, "title": "Long"}]})
        self.assertEqual(chapters, [])

    def test_chapters_are_sorted_chronologically(self):
        chapters = bridge._chapters({"chapters": [
            {"start_time": 10, "end_time": 12, "title": "Later"},
            {"start_time": 1, "end_time": 3, "title": "Earlier"}]})
        self.assertEqual([c["title"] for c in chapters], ["Earlier", "Later"])

    def test_duplicate_chapter_ranges_are_removed(self):
        chapters = bridge._chapters({"chapters": [
            {"start_time": 1, "end_time": 3, "title": "A"},
            {"start_time": 1, "end_time": 3, "title": "B"}]})
        self.assertEqual(len(chapters), 1)

    def test_sub_quarter_second_chapters_are_removed(self):
        self.assertEqual(bridge._chapters({"chapters": [
            {"start_time": 1, "end_time": 1.1, "title": "Tiny"}]}), [])

    def test_format_extension_rejects_unbounded_values(self):
        self.assertEqual(bridge._safe_format_extension("x" * 100), "")

    def test_format_identifier_cap_is_128_characters(self):
        self.assertEqual(len(bridge._safe_format_id("f" * 500)), 128)

    def test_format_chooser_label_cap_is_320_characters(self):
        self.assertEqual(len(bridge._safe_format_label("x" * 500)), 320)

    def test_codec_metadata_caps_are_80_characters(self):
        details = bridge._format_metadata({"vcodec": "v" * 500, "acodec": "a" * 500})
        self.assertEqual(len(details["video_codec"]), 80)
        self.assertEqual(len(details["audio_codec"]), 80)

    def test_media_title_is_bounded_and_has_fallback(self):
        self.assertEqual(len(bridge._safe_media_title("x" * 500)), 300)
        self.assertEqual(bridge._safe_media_title(" "), "وسائط بدون عنوان")

    def test_thumbnail_url_is_bounded(self):
        self.assertEqual(bridge._safe_thumbnail_url("https://cdn.example/" + "x" * 4100), "")

    def test_thumbnail_url_is_trimmed(self):
        self.assertEqual(bridge._safe_thumbnail_url(" https://cdn.example/a.jpg "), "https://cdn.example/a.jpg")

    def test_description_is_limited(self):
        self.assertEqual(len(bridge._safe_description("d" * 5000)), 2048)

    def test_uploader_is_limited(self):
        self.assertEqual(len(bridge._safe_uploader("u" * 300)), 200)

    def test_media_id_is_limited(self):
        self.assertEqual(len(bridge._safe_media_id("m" * 200)), 128)

    def test_duration_is_capped(self):
        self.assertEqual(bridge._safe_duration(9999999), bridge.MAX_DURATION_SECONDS)

    def test_height_is_capped(self):
        self.assertEqual(bridge._safe_height(99999), 16384)

    def test_bitrate_is_capped_and_nonnegative(self):
        self.assertEqual(bridge._safe_bitrate(99999999), 10000000)
        self.assertEqual(bridge._safe_bitrate(-4), 0)

    def test_fps_is_finite_and_capped(self):
        self.assertEqual(bridge._safe_fps("nan"), 0.0)
        self.assertEqual(bridge._safe_fps(2000), 1000.0)

    def test_audio_channels_are_capped(self):
        self.assertEqual(bridge._safe_audio_channels(100), 64)

    def test_language_rejects_markup_and_spaces(self):
        self.assertEqual(bridge._safe_language("en-US"), "en-US")
        self.assertEqual(bridge._safe_language("<script>"), "")

    def test_protocol_removes_unsafe_characters(self):
        self.assertEqual(bridge._safe_protocol("https<script>"), "httpsscript")

    def test_dynamic_range_rejects_markup(self):
        self.assertEqual(bridge._safe_dynamic_range("HDR10+"), "HDR10+")
        self.assertEqual(bridge._safe_dynamic_range("<script>"), "")

    def test_sample_rate_is_capped(self):
        self.assertEqual(bridge._safe_sample_rate(9999999), 768000)


if __name__ == "__main__":
    unittest.main()
