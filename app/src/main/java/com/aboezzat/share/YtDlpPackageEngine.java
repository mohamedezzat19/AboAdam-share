package com.aboezzat.share;

import android.content.Context;
import android.content.SharedPreferences;

import com.chaquo.python.PyException;
import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Runs the embedded yt-dlp Python engine inside the AboAdam Share process. */
final class YtDlpPackageEngine {
    private static final String KEY_RESULT = "result_json";
    private static final Object PYTHON_LOCK = new Object();

    static final class PlaylistEntry {
        final String title;
        final String url;
        final String thumbnail;
        final long duration;
        PlaylistEntry(String title, String url, String thumbnail, long duration) {
            this.title = title; this.url = url; this.thumbnail = thumbnail; this.duration = duration;
        }
    }

    interface Callback {
        void onProgress(String stage);
        void onSuccess(ExtractionResult result);
        void onPlaylist(String title, List<PlaylistEntry> entries, boolean limited);
        void onFailure(String reason);
    }

    private YtDlpPackageEngine() {}

    static boolean isInstalled(Context context) {
        return context != null;
    }

    static void extract(Context context, String url, Callback callback) {
        if (callback == null) return;
        if (context == null || url == null || url.trim().isEmpty()) {
            callback.onFailure("رابط الاستخراج غير صالح.");
            return;
        }
        try {
            callback.onProgress("تشغيل محرك yt-dlp المدمج");
            String json;
            synchronized (PYTHON_LOCK) {
                Context appContext = context.getApplicationContext();
                Context safeContext = appContext == null ? context : appContext;
                if (!Python.isStarted()) {
                    Python.start(new AndroidPlatform(safeContext));
                }
                PyObject module = Python.getInstance().getModule("ytdlp_bridge");
                java.io.File sessionCookies = YtDlpWebViewCookies.createTemporaryCookieFile(safeContext);
                java.io.File importedCookies = new java.io.File(safeContext.getFilesDir(),
                        "yt-dlp/cookies.txt");
                SharedPreferences preferences = safeContext.getSharedPreferences(
                        "extractor_preferences", Context.MODE_PRIVATE);
                boolean importedEnabled = preferences.getBoolean("yt_dlp_cookies_enabled", false);
                String cookiePath = sessionCookies != null
                        ? sessionCookies.getAbsolutePath()
                        : (importedEnabled && importedCookies.isFile() && importedCookies.length() > 0
                        ? importedCookies.getAbsolutePath() : "");
                try {
                    json = module.callAttr("extract", url, cookiePath).toString();
                } finally {
                    YtDlpWebViewCookies.deleteTemporary(sessionCookies);
                }
            }
            if (json == null || json.trim().isEmpty()) {
                callback.onFailure("استجابة yt-dlp فارغة.");
                return;
            }
            JSONObject root = new JSONObject(json);
            if (root.optBoolean("is_playlist", false)) {
                JSONArray rows = root.optJSONArray("entries");
                ArrayList<PlaylistEntry> entries = new ArrayList<>();
                if (rows != null) for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.optJSONObject(i);
                    if (row == null) continue;
                    String itemUrl = row.optString("url", "");
                    if (itemUrl.startsWith("http://") || itemUrl.startsWith("https://")) {
                        entries.add(new PlaylistEntry(row.optString("title", "عنصر بدون عنوان"),
                                itemUrl, row.optString("thumbnail", ""), row.optLong("duration", 0L)));
                    }
                }
                if (entries.isEmpty()) callback.onFailure("قائمة التشغيل لا تحتوي على روابط فيديو صالحة.");
                else callback.onPlaylist(root.optString("title", "قائمة تشغيل"), entries,
                        root.optBoolean("entries_limited", false));
                return;
            }
            callback.onSuccess(parse(url, root));
        } catch (PyException error) {
            callback.onFailure(safeMessage(error.getMessage()));
        } catch (Exception error) {
            callback.onFailure(safeMessage(error.getMessage()));
        } catch (Throwable error) {
            callback.onFailure(safeMessage(error.getMessage()));
        }
    }

    private static ExtractionResult parse(String sourceUrl, JSONObject root) throws Exception {
        String title = root.optString("title", "وسائط بدون عنوان");
        String thumbnail = root.optString("thumbnail", "");
        long duration = root.optLong("duration", 0L);
        JSONArray sourceFormats = root.optJSONArray("formats");
        List<ExtractionResult.Format> formats = new ArrayList<>();
        if (sourceFormats != null) {
            for (int i = 0; i < sourceFormats.length(); i++) {
                JSONObject item = sourceFormats.optJSONObject(i);
                if (item == null) continue;
                String mediaUrl = item.optString("url", "");
                String audioUrl = item.optString("audio_url", "");
                String id = item.optString("format_id", "");
                String ext = item.optString("ext", "");
                int height = item.optInt("height", 0);
                int bitrate = item.optInt("tbr", 0);
                boolean audioOnly = item.optBoolean("audio_only", false);
                boolean videoOnly = item.optBoolean("video_only", false);
                if (mediaUrl.isEmpty() && audioUrl.isEmpty()) continue;
                String label = item.optString("label", "");
                if (label.isEmpty()) {
                    label = audioOnly ? (bitrate > 0 ? bitrate + " kbps • صوت" : "صوت")
                            : (height > 0 ? height + "p" : "جودة المصدر");
                }
                Map<String, String> headers = new LinkedHashMap<>();
                JSONObject headerObject = item.optJSONObject("headers");
                if (headerObject != null) {
                    java.util.Iterator<String> keys = headerObject.keys();
                    while (keys.hasNext()) {
                        String key = keys.next();
                        String lower = key.toLowerCase(java.util.Locale.ROOT);
                        // Cookie headers are kept only in this in-memory extraction result
                        // so signed CDN requests can authenticate. They are never persisted.
                        if ("authorization".equals(lower) || "proxy-authorization".equals(lower)) continue;
                        String value = headerObject.optString(key, "");
                        if (!value.isEmpty()) headers.put(key, value);
                    }
                }
                formats.add(new ExtractionResult.Format(id, label, mediaUrl, audioUrl, ext,
                        item.optString("mime_type", ""), item.optLong("filesize", -1L),
                        height, bitrate, audioOnly, videoOnly, headers,
                        item.optString("format_note", ""), item.optString("video_codec", ""),
                        item.optString("audio_codec", ""), item.optDouble("fps", 0.0),
                        item.optString("dynamic_range", ""), item.optInt("audio_channels", 0),
                        item.optString("language", ""), item.optString("protocol", ""),
                        item.optInt("abr", 0), item.optInt("asr", 0)));
            }
        }
        List<ExtractionResult.Subtitle> subtitles = new ArrayList<>();
        JSONArray sourceSubtitles = root.optJSONArray("subtitles");
        if (sourceSubtitles != null) {
            for (int i = 0; i < sourceSubtitles.length(); i++) {
                JSONObject item = sourceSubtitles.optJSONObject(i);
                if (item == null) continue;
                String subtitleUrl = item.optString("url", "");
                if (!(subtitleUrl.startsWith("http://") || subtitleUrl.startsWith("https://"))) continue;
                String extension = item.optString("ext", "").toLowerCase(java.util.Locale.ROOT);
                if (!java.util.Arrays.asList("vtt", "srt", "ass", "ssa", "ttml", "srv3", "json3").contains(extension)) continue;
                subtitles.add(new ExtractionResult.Subtitle(item.optString("language", "und"),
                        item.optString("name", ""), extension, subtitleUrl, item.optBoolean("automatic", false)));
            }
        }
        List<ExtractionResult.Chapter> chapters = new ArrayList<>();
        JSONArray sourceChapters = root.optJSONArray("chapters");
        if (sourceChapters != null) {
            for (int i = 0; i < Math.min(sourceChapters.length(), 80); i++) {
                JSONObject item = sourceChapters.optJSONObject(i);
                if (item == null) continue;
                double rawStart = item.optDouble("start", 0.0);
                double rawEnd = item.optDouble("end", rawStart);
                if (!Double.isFinite(rawStart) || !Double.isFinite(rawEnd)) continue;
                double start = Math.max(0.0, rawStart);
                double end = Math.max(start, rawEnd);
                if (end > start) chapters.add(new ExtractionResult.Chapter(
                        start, end, item.optString("title", "فصل بدون عنوان")));
            }
        }
        if (formats.isEmpty()) throw new IllegalStateException("لم يُرجع yt-dlp أي صيغ قابلة للتنزيل.");
        return new ExtractionResult(sourceUrl, title, thumbnail, duration, formats, subtitles,
                root.optString("uploader", ""), root.optString("upload_date", ""),
                root.optLong("view_count", 0L), root.optString("description", ""),
                root.optString("media_id", ""), chapters);
    }

    private static String safeMessage(String value) {
        if (value == null || value.trim().isEmpty()) return "تعذر تشغيل محرك yt-dlp المدمج.";
        String clean = value.replaceAll("[\\r\\n\\t]+", " ").trim();
        return clean.length() > 500 ? clean.substring(0, 500) : clean;
    }
}
