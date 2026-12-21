import importlib.util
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

    def test_rejects_oversized_urls(self):
        self.assertFalse(bridge._valid_http_url("https://example.com/" + "x" * 8200))

    def test_safe_int_handles_bad_metadata(self):
        self.assertEqual(bridge._safe_int("12.8"), 12)
        self.assertEqual(bridge._safe_int("bad", 7), 7)

    def test_safe_text_has_fallback_and_limit(self):
        self.assertEqual(bridge._safe_text("  "), "")
        self.assertEqual(bridge._safe_text(None, "fallback"), "fallback")
        self.assertEqual(len(bridge._safe_text("x" * 3000)), 2048)

    def test_headers_remove_credentials_and_control_chars(self):
        result = bridge._clean_headers({
            "User-Agent": "AboAdam",
            "Cookie": "secret",
            "Authorization": "secret",
            "X-Bad": "line\nbreak",
        })
        self.assertEqual(result, {"User-Agent": "AboAdam"})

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
        self.assertEqual(details["fps"], 59)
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


if __name__ == "__main__":
    unittest.main()
