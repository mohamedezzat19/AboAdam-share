package com.aboezzat.share;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.CookieManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/** Bridge to the separately signed yt-dlp runtime APK. */
final class YtDlpPackageEngine {
    static final String PACKAGE = "com.aboadam.share.runtime.python";
    static final String AUTHORITY = "com.aboadam.share.runtime.python.ytdlp";
    static final String METHOD_EXTRACT = "extract";
    static final String KEY_URL = "url";
    static final String KEY_COOKIES = "cookies";
    static final String KEY_RESULT = "result_json";
    static final String KEY_ERROR = "error";

    interface Callback {
        void onProgress(String stage);
        void onSuccess(ExtractionResult result);
        void onFailure(String reason);
    }

    private YtDlpPackageEngine() {}

    static boolean isInstalled(Context context) {
        if (context == null) return false;
        try {
            context.getPackageManager().getPackageInfo(PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException ignored) {
            return false;
        }
    }

    static void extract(Context context, String url, Callback callback) {
        if (callback == null) return;
        if (context == null || url == null || url.trim().isEmpty()) {
            callback.onFailure("رابط الاستخراج غير صالح.");
            return;
        }
        if (!isInstalled(context)) {
            callback.onFailure("حزمة محرك yt-dlp غير مثبتة بعد.");
            return;
        }
        try {
            callback.onProgress("الاتصال بحزمة yt-dlp");
            Bundle extras = new Bundle();
            extras.putString(KEY_URL, url);
            // Reuse only the app's own WebView cookie jar. Never log or persist cookies.
            extras.putString(KEY_COOKIES, webViewCookies(url));
            Bundle response = context.getContentResolver().call(
                    Uri.parse("content://" + AUTHORITY), METHOD_EXTRACT, null, extras);
            if (response == null) {
                callback.onFailure("حزمة yt-dlp لم تُرجع استجابة.");
                return;
            }
            String error = response.getString(KEY_ERROR, "");
            if (!error.isEmpty()) {
                callback.onFailure(error);
                return;
            }
            String json = response.getString(KEY_RESULT, "");
            if (json.isEmpty()) {
                callback.onFailure("استجابة yt-dlp فارغة.");
                return;
            }
            callback.onSuccess(parse(url, new JSONObject(json)));
        } catch (Exception error) {
            callback.onFailure("تعذر الاتصال بحزمة yt-dlp: "
                    + (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
        }
    }

    private static String webViewCookies(String url) {
        java.util.LinkedHashMap<String, String> values = new java.util.LinkedHashMap<>();
        try {
            CookieManager manager = CookieManager.getInstance();
            addCookies(values, manager.getCookie(url));
            String host = Uri.parse(url).getHost();
            if (host != null && (host.equalsIgnoreCase("youtu.be")
                    || host.equalsIgnoreCase("youtube.com") || host.toLowerCase(java.util.Locale.ROOT).endsWith(".youtube.com"))) {
                addCookies(values, manager.getCookie("https://www.youtube.com/"));
                addCookies(values, manager.getCookie("https://youtube.com/"));
                addCookies(values, manager.getCookie("https://m.youtube.com/"));
            }
        } catch (Exception ignored) { }
        StringBuilder result = new StringBuilder();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            if (result.length() > 0) result.append("; ");
            result.append(entry.getKey()).append("=").append(entry.getValue());
        }
        return result.toString();
    }

    private static void addCookies(Map<String, String> target, String raw) {
        if (raw == null || raw.trim().isEmpty()) return;
        for (String part : raw.split(";")) {
            String value = part.trim();
            int equals = value.indexOf('=');
            if (equals > 0) {
                String name = value.substring(0, equals).trim();
                if (!name.isEmpty() && !target.containsKey(name))
                    target.put(name, value.substring(equals + 1).trim());
            }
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
                if (label.isEmpty()) label = audioOnly
                        ? (bitrate > 0 ? bitrate + " kbps • صوت" : "صوت")
                        : (height > 0 ? height + "p" : "جودة المصدر");
                Map<String, String> headers = new LinkedHashMap<>();
                JSONObject headerObject = item.optJSONObject("headers");
                if (headerObject != null) {
                    java.util.Iterator<String> keys = headerObject.keys();
                    while (keys.hasNext()) {
                        String key = keys.next();
                        String lower = key.toLowerCase(java.util.Locale.ROOT);
                        if ("cookie".equals(lower) || "authorization".equals(lower)
                                || "proxy-authorization".equals(lower)) continue;
                        String value = headerObject.optString(key, "");
                        if (!value.isEmpty()) headers.put(key, value);
                    }
                }
                formats.add(new ExtractionResult.Format(id, label, mediaUrl, audioUrl, ext,
                        item.optString("mime_type", ""), item.optLong("filesize", -1L),
                        height, bitrate, audioOnly, videoOnly, headers));
            }
        }
        if (formats.isEmpty()) throw new IllegalStateException("لم يُرجع yt-dlp أي صيغة قابلة للتنزيل.");
        return new ExtractionResult(sourceUrl, title, thumbnail, duration, formats);
    }
}
