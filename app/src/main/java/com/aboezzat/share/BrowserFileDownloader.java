package com.aboezzat.share;

import android.app.Activity;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.CookieManager;
import android.webkit.MimeTypeMap;
import android.webkit.WebSettings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.io.OutputStream;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import okhttp3.Call;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.ReturnCode;

final class BrowserFileDownloader {
    private static final String PREFS = "AboEzzatSharePrefs";
    private static final String KEY = "in_app_download_items";
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .callTimeout(2, TimeUnit.HOURS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build();

    private static final ConcurrentHashMap<Long, Call> ACTIVE_CALLS = new ConcurrentHashMap<>();
    // Millisecond timestamps alone can collide when users queue several downloads quickly.
    private static final AtomicLong DOWNLOAD_IDS = new AtomicLong(System.currentTimeMillis());

    private static long nextDownloadId() {
        return DOWNLOAD_IDS.updateAndGet(previous ->
                Math.max(System.currentTimeMillis(), previous + 1L));
    }
    private static final ConcurrentHashMap<String, Long> YOUTUBE_403_REFRESHED = new ConcurrentHashMap<>();

    static void cancel(Context context, long id) {
        Call call = ACTIVE_CALLS.get(id);
        if (call != null) {
            call.cancel();
            return;
        }
        // AsyncTask.execute uses a FIFO serial executor on supported Android versions.
        // A queued item has no Call yet, so mark it terminal; its worker checks this
        // state before opening a network connection.
        if (context != null) {
            JSONObject item = findItem(context, id);
            if (item != null && "queued".equals(item.optString("status"))) {
                updateCancelled(context, id);
            }
        }
    }

    private BrowserFileDownloader() {}

    /**
     * A process restart destroys AsyncTask workers and their in-memory queue. Do not leave
     * those records looking active forever: preserve their byte counts and mark them
     * retryable so the user can explicitly restart them from the download manager.
     * This is recovery of the UI state, not byte-range resume.
     */
    static void recoverInterrupted(Context context) {
        if (context == null) return;
        JSONArray items = readItems(context);
        boolean changed = false;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            String status = item.optString("status", "");
            if (!"queued".equals(status) && !"downloading".equals(status)) continue;
            try {
                long id = item.optLong("id", -1L);
                long partialBytes = id > 0 ? partialFile(context, id).length() : 0L;
                item.put("status", "failed");
                item.put("error", "توقف التطبيق قبل اكتمال التنزيل. اضغط إعادة المحاولة لاستكمال الجزء المحفوظ إذا كان الخادم يدعم ذلك؛ وإلا سيبدأ التنزيل من جديد.");
                item.put("stage", partialBytes > 0 ? "توقف غير مكتمل — يوجد جزء محفوظ" : "توقف غير مكتمل — جاهز لإعادة المحاولة");
                item.put("bytes", partialBytes);
                long total = item.optLong("total", -1L);
                item.put("progress", total > 0 ? (int) Math.min(99, partialBytes * 100L / total) : -1);
                changed = true;
                BackgroundWorkService.finish(context, "download:" + item.optLong("id", -1));
            } catch (Exception ignored) { }
        }
        if (changed) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(KEY, items.toString()).apply();
        }
    }

    // Only this app's dedicated temporary media folders are cleaned. Published downloads
    // live in MediaStore and are never touched by this routine.
    private static final long TEMP_FILE_MAX_AGE_MS = 12L * 60L * 60L * 1000L;

    static void cleanTemporaryWork(Context context) {
        if (context == null) return;
        File cache = context.getCacheDir();
        cleanTemporaryDirectory(new File(cache, "media_downloads"));
        cleanTemporaryDirectory(new File(cache, "media_mux"));
    }

    private static void cleanTemporaryDirectory(File directory) {
        cleanTemporaryEntry(directory, System.currentTimeMillis());
    }

    private static void cleanTemporaryEntry(File entry, long now) {
        if (entry == null || !entry.exists()) return;
        if (entry.isDirectory()) {
            File[] children = entry.listFiles();
            if (children == null) return;
            for (File child : children) cleanTemporaryEntry(child, now);
            File[] remaining = entry.listFiles();
            if (remaining != null && remaining.length == 0) {
                try { entry.delete(); } catch (Exception ignored) { }
            }
            return;
        }
        // Only files inside the two dedicated temporary work folders reach here.
        // Never touch published MediaStore downloads or resumable download partials.
        if (now - entry.lastModified() > TEMP_FILE_MAX_AGE_MS) {
            try { entry.delete(); } catch (Exception ignored) { }
        }
    }

    private static void openDownloadManager(Activity activity, String referer) {
        if (activity == null || activity.isFinishing()) return;
        activity.runOnUiThread(() -> {
            if (!activity.isFinishing() && !DownloadManagerDialog.isShowing()) {
                DownloadManagerDialog.show(activity, "all", referer == null ? "" : referer);
            }
        });    }

    private static void reportImmediateFailure(Activity activity, String url, String reason) {
        if (activity == null) return;
        DownloadDiagnostics.recordExtraction(activity, url, reason);
        activity.runOnUiThread(() -> DownloadDiagnostics.showLatest(activity));
    }

    static void start(Activity activity, String url, String type, String hintedMime, String referer) {
        start(activity, url, type, hintedMime, referer, null, null);
    }

    static void start(Activity activity, String url, String type, String hintedMime, String referer, String contentTitle, String posterUrl) {
        start(activity, url, type, hintedMime, referer, contentTitle, posterUrl, null);
    }

    static void start(Activity activity, String url, String type, String hintedMime, String referer,
                      String contentTitle, String posterUrl, Map<String, String> capturedHeaders) {
        startInternal(activity, url, type, hintedMime, referer, contentTitle, posterUrl, capturedHeaders, null, null, true);
    }

    static void retryDirect(Activity activity, JSONObject previous) {
        if (activity == null || previous == null) return;
        startInternal(activity, previous.optString("url", ""), previous.optString("type", "video"),
                previous.optString("mime", "video/mp4"),
                previous.optString("referer", previous.optString("source_url", "")),
                previous.optString("title", ""), previous.optString("poster", ""),
                java.util.Collections.emptyMap(), previous.optLong("id", -1L), previous, true);
    }

    // YouTube and other sites may expose a storyboard/poster image alongside a video.
    // Never treat an image URL as the downloadable video stream.
    private static boolean isImageCandidate(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            Uri uri = Uri.parse(value);
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            return path.matches(".*\\.(jpg|jpeg|png|webp|gif|avif|bmp)$")
                    || host.equals("i.ytimg.com") && path.contains("/storyboard");
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean looksLikeUnresolvedMediaPage(String target, String referer) {
        if (target == null || referer == null || !target.equals(referer.trim())) return false;
        if (!isHttpUrl(target) || isAdaptiveOrLive(target)) return false;
        // File extensions identify normal direct downloads. Extensionless URLs
        // shared as both source and media are treated as pages and inspected in WebView.
        return extensionFromUrl(target).isEmpty();
    }

    private static void capturePageAndStartDownload(Activity activity, String pageUrl,
            String type, String hintedMime, String contentTitle, String posterUrl,
            Long resumeId, JSONObject resumeItem) {
        DownloadDiagnostics.recordExtraction(activity, pageUrl,
                "تم اكتشاف أن الرابط المرسل صفحة مصدر وليس ملف وسائط؛ يجري التقاط رابط الفيديو الحقيقي من جلسة المتصفح.");
        UniversalBrowserCapture.show(activity, pageUrl, new UniversalBrowserCapture.Callback() {
            @Override public void onProgress(int attempt, int total, String label) {
                DownloadDiagnostics.recordExtraction(activity, pageUrl, label);
            }

            @Override public void onCaptured(List<String> videoUrls,
                    List<Map<String, String>> headersList, List<String> audioUrls,
                    List<Map<String, String>> audioHeadersList) {
                if (activity.isFinishing()) return;
                boolean audioRequest = "audio".equalsIgnoreCase(type);
                List<String> candidates = audioRequest ? audioUrls : videoUrls;
                List<Map<String, String>> candidateHeaders = audioRequest
                        ? audioHeadersList : headersList;
                if (candidates == null || candidates.isEmpty()) {
                    String reason = audioRequest
                            ? "لم يعثر المتصفح على مسار صوت مباشر صالح في صفحة المصدر."
                            : "لم يعثر المتصفح على مسار فيديو مباشر صالح في صفحة المصدر.";
                    DownloadDiagnostics.recordExtraction(activity, pageUrl, reason);
                    if (resumeId != null) updateFailed(activity.getApplicationContext(),
                            resumeId, reason);
                    activity.runOnUiThread(() -> DownloadDiagnostics.showLatest(activity));
                    return;
                }
                String mediaUrl = candidates.get(0);
                Map<String, String> headers = candidateHeaders != null
                        && !candidateHeaders.isEmpty() && candidateHeaders.get(0) != null
                        ? new LinkedHashMap<>(candidateHeaders.get(0))
                        : new LinkedHashMap<>();
                String title = contentTitle == null || contentTitle.trim().isEmpty()
                        ? (audioRequest ? "ملف صوتي" : "فيديو") : contentTitle.trim();
                DownloadDiagnostics.recordExtraction(activity, pageUrl,
                        "التقط المتصفح رابط وسائط مباشرًا صالحًا؛ يجري تحويل المهمة إلى التنزيل باستخدام ترويسات الجلسة.");
                if (isAdaptiveOrLive(mediaUrl)) {
                    if (audioRequest) {
                        String reason = "المصدر المستخرج صوت/فيديو متكيف ولا يمكن تمريره إلى تنزيل صوت مباشر.";
                        DownloadDiagnostics.recordExtraction(activity, pageUrl, reason);
                        activity.runOnUiThread(() -> DownloadDiagnostics.showLatest(activity));
                    } else {
                        startAdaptiveVideo(activity, mediaUrl, pageUrl, title, headers);
                    }
                    return;
                }
                String mime = hintedMime == null || hintedMime.trim().isEmpty()
                        ? (audioRequest ? "audio/mp4" : "video/mp4") : hintedMime;
                startInternal(activity, mediaUrl, type, mime, pageUrl, title,
                        posterUrl, headers, resumeId, resumeItem, false);
            }

            @Override public void onFailed(String reason) {
                if (activity.isFinishing()) return;
                String detail = "تعذر استخراج ملف الوسائط من صفحة المصدر عبر المتصفح: "
                        + (reason == null || reason.trim().isEmpty() ? "لم يتم التقاط رابط صالح" : reason);
                DownloadDiagnostics.recordExtraction(activity, pageUrl, detail);
                if (resumeId != null) updateFailed(activity.getApplicationContext(), resumeId, detail);
                activity.runOnUiThread(() -> {
                    if (!activity.isFinishing()) DownloadDiagnostics.showLatest(activity);
                });
            }
        });
    }

    private static void startInternal(Activity activity, String url, String type, String hintedMime, String referer,
                      String contentTitle, String posterUrl, Map<String, String> capturedHeaders,
                      Long resumeId, JSONObject resumeItem, boolean allowPageCapture) {
        if (activity == null || url == null || url.trim().isEmpty()) {
            reportImmediateFailure(activity, url, "رابط التنزيل غير صالح أو فارغ");
            return;
        }
        cleanTemporaryWork(activity.getApplicationContext());
        final String target = url.trim();
        if (!(target.startsWith("http://") || target.startsWith("https://"))) {
            reportImmediateFailure(activity, target, "نوع الرابط غير مدعوم للتنزيل المباشر");
            return;
        }
        if (isAdaptiveOrLive(target)) {
            reportImmediateFailure(activity, target, "مصدر HLS/DASH أو بث مباشر تم تمريره إلى مسار التنزيل العادي بدلاً من مسار الدمج");
            return;
        }

        // Some share handlers accidentally pass a YouTube storyboard/thumbnail URL
        // as the media URL for a video. Re-open the actual source page and capture
        // a verified video stream instead of saving the image with a .jpg extension.
        if ("video".equalsIgnoreCase(type) && isImageCandidate(target)) {
            if (allowPageCapture && isHttpUrl(referer) && !isImageCandidate(referer)) {
                capturePageAndStartDownload(activity, referer.trim(), type, hintedMime,
                        contentTitle, posterUrl, resumeId, resumeItem);
            } else {
                reportImmediateFailure(activity, target,
                        "تم رفض رابط صورة/Storyboard باعتباره فيديو؛ أعد مشاركة رابط صفحة الفيديو.");
            }
            return;
        }

        // A shared page URL is not a downloadable media file. When the page URL
        // itself was passed as the media URL (as happens with sites such as XNXX),
        // capture the real stream from the site's own browser session first.
        // Never enqueue the HTML page as an MP4 download.
        if (allowPageCapture && looksLikeUnresolvedMediaPage(target, referer)) {
            capturePageAndStartDownload(activity, target, type, hintedMime,
                    contentTitle, posterUrl, resumeId, resumeItem);
            return;
        }

        String extension = extensionFromUrl(target);
        String mime;
        if ("audio".equals(type) && (extension.isEmpty() || ".mp4".equals(extension))) {
            mime = hintedMime != null && hintedMime.toLowerCase(Locale.ROOT).startsWith("audio/")
                    ? normalizeMime(hintedMime, "", type) : "audio/mp4";
            extension = extensionForMime(mime, type);
            if (extension.isEmpty() || ".mp4".equals(extension)) extension = ".m4a";
        } else {
            mime = normalizeMime(hintedMime, extension, type);
            if (extension.isEmpty()) extension = extensionForMime(mime, type);
        }
        long id = resumeId == null ? nextDownloadId() : resumeId;
        String fallbackTitle = "image".equals(type) ? "صورة" : "audio".equals(type) ? "ملف صوتي" : "فيديو";
        String title = contentTitle == null || contentTitle.trim().isEmpty() ? fallbackTitle : contentTitle.trim();
        String fileName = safeFileBase(title) + "_" + id + extension;
        JSONObject item;
        try {
            item = resumeItem == null ? new JSONObject() : new JSONObject(resumeItem.toString());
            item.put("id", id);
            item.put("title", title);
            item.put("file", fileName);
            item.put("type", type);
            item.put("mime", mime);
            item.put("url", target);
            String savedReferer = referer == null || referer.trim().isEmpty()
                    ? (isTikTokMediaHost(target) ? "https://www.tiktok.com/" : "") : referer.trim();
            item.put("source_url", savedReferer.isEmpty() ? target : savedReferer);
            item.put("referer", savedReferer);
            if (posterUrl != null && (posterUrl.startsWith("http://") || posterUrl.startsWith("https://"))) item.put("poster", posterUrl);
            item.put("status", "queued");
            item.put("error", "");
            if (resumeItem == null) {
                item.put("bytes", 0L);
                item.put("total", -1L);
                item.put("progress", -1);
                item.put("created", System.currentTimeMillis());
            }
            saveItem(activity, item);
        } catch (Exception ignored) { item = new JSONObject(); }
        openDownloadManager(activity, referer);
        BackgroundWorkService.start(activity, "download:" + id, "جارٍ تنزيل الملف");

        final String finalName = fileName;
        final String finalMime = mime;
        final long recordId = id;
        final String finalType = type;
        final boolean tikTokMedia = isTikTokMediaHost(target);
        final String finalReferer = referer == null || referer.trim().isEmpty()
                ? (tikTokMedia ? "https://www.tiktok.com/" : "") : referer.trim();
        final Map<String, String> mediaHeaders = capturedHeaders == null
                ? java.util.Collections.emptyMap() : new LinkedHashMap<>(capturedHeaders);
        String cookieValue = headerValue(mediaHeaders, "cookie");
        if (cookieValue == null || cookieValue.isEmpty()) cookieValue = CookieManager.getInstance().getCookie(target);
        if (tikTokMedia && (cookieValue == null || cookieValue.isEmpty())) {
            String siteCookie = CookieManager.getInstance().getCookie("https://www.tiktok.com/");
            if (siteCookie != null && !siteCookie.isEmpty()) cookieValue = siteCookie;
        }
        final String cookie = cookieValue;
        String capturedAgent = headerValue(mediaHeaders, "user-agent");
        final String userAgent = capturedAgent != null && !capturedAgent.isEmpty()
                ? capturedAgent : (tikTokMedia
                ? WebSettings.getDefaultUserAgent(activity) : WebSettings.getDefaultUserAgent(activity));
        String capturedReferer = headerValue(mediaHeaders, "referer");
        final String downloadReferer = capturedReferer != null && !capturedReferer.isEmpty()
                ? capturedReferer : finalReferer;
        final String acceptHeader = headerValue(mediaHeaders, "accept");
        final String languageHeader = headerValue(mediaHeaders, "accept-language");
        final String capturedOrigin = headerValue(mediaHeaders, "origin");
        final String originHeader = capturedOrigin != null && !capturedOrigin.isEmpty()
                ? capturedOrigin : (tikTokMedia ? "https://www.tiktok.com" : null);
        final Context app = activity.getApplicationContext();

        AsyncTask.execute(() -> {
            if (!markStarted(app, recordId)) return;
            Uri destination = null;
            boolean published = false;
            long received = 0L;
            try {
                Request.Builder requestBuilder = new Request.Builder()
                        .url(target)
                        .get()
                        .header("User-Agent", userAgent)
                        .header("Accept", acceptHeader == null || acceptHeader.isEmpty() ? "*/*" : acceptHeader)
                        .header("Accept-Encoding", "identity");
                if (cookie != null && !cookie.isEmpty()) requestBuilder.header("Cookie", cookie);
                if (!downloadReferer.isEmpty()
                        && (downloadReferer.startsWith("http://") || downloadReferer.startsWith("https://"))) {
                    requestBuilder.header("Referer", downloadReferer);
                }
                if (languageHeader != null && !languageHeader.isEmpty()) {
                    requestBuilder.header("Accept-Language", languageHeader);
                }
                if (originHeader != null && !originHeader.isEmpty()) {
                    requestBuilder.header("Origin", originHeader);
                }

                File partial = partialFile(app, recordId);
                long offset = partial.isFile() ? partial.length() : 0L;
                JSONObject saved = findItem(app, recordId);
                String validator = saved == null ? "" : saved.optString("etag", "");
                String modified = saved == null ? "" : saved.optString("last_modified", "");
                if (offset > 0 && validator.isEmpty() && modified.isEmpty()) {
                    partial.delete();
                    offset = 0L;
                }
                if (offset > 0) {
                    requestBuilder.header("Range", "bytes=" + offset + "-");
                    requestBuilder.header("If-Range", !validator.isEmpty() ? validator : modified);
                }
                Call activeCall = CLIENT.newCall(requestBuilder.build());
                ACTIVE_CALLS.put(recordId, activeCall);
                try (Response response = activeCall.execute()) {
                    String responseEtag = response.header("ETag", "");
                    String responseModified = response.header("Last-Modified", "");
                    if (response.code() == 416) {
                        partial.delete();
                        throw new java.io.IOException("انتهت صلاحية نقطة الاستكمال؛ أُعيد ضبط الجزء المؤقت، اضغط إعادة المحاولة");
                    }
                    if (!response.isSuccessful()) throw new java.io.IOException("HTTP " + response.code());
                    if (offset > 0 && response.code() == 200) {
                        partial.delete();
                        offset = 0L;
                        JSONObject reset = findItem(app, recordId);
                        if (reset != null) {
                            reset.remove("etag");
                            reset.remove("last_modified");
                            saveItem(app, reset);
                        }
                    } else if (response.code() == 206) {
                        if ((!validator.isEmpty() && !responseEtag.isEmpty() && !validator.equals(responseEtag))
                                || (validator.isEmpty() && !modified.isEmpty()
                                && !responseModified.isEmpty() && !modified.equals(responseModified))) {
                            partial.delete();
                            JSONObject reset = findItem(app, recordId);
                            if (reset != null) {
                                reset.remove("etag");
                                reset.remove("last_modified");
                                saveItem(app, reset);
                            }
                            throw new java.io.IOException("تغيّر الملف على الخادم؛ أُزيل الجزء القديم لمنع تلف الفيديو، أعد المحاولة من البداية");
                        }
                        String range = response.header("Content-Range", "");
                        java.util.regex.Matcher matcher = java.util.regex.Pattern
                                .compile("^bytes\\s+(\\d+)-\\d+/(?:\\d+|\\*)$", java.util.regex.Pattern.CASE_INSENSITIVE)
                                .matcher(range.trim());
                        if (!matcher.matches() || Long.parseLong(matcher.group(1)) != offset) {
                            partial.delete();
                            throw new java.io.IOException("رفض السيرفر نقطة الاستكمال؛ أُعيد ضبط الجزء المؤقت، أعد المحاولة");
                        }
                    }
                    ResponseBody body = response.body();
                    if (body == null) throw new java.io.IOException("السيرفر أرسل استجابة فارغة");
                    String responseMime = body.contentType() == null ? "" : body.contentType().toString().toLowerCase(Locale.ROOT);
                    if (responseMime.startsWith("text/html") || responseMime.startsWith("application/json")
                            || responseMime.startsWith("text/plain") && body.contentLength() < 1024) {
                        throw new java.io.IOException("الموقع أرسل صفحة ويب بدلاً من ملف الوسائط؛ قد يحتاج تسجيل دخول أو رابطاً صالحاً");
                    }
                    JSONObject current = findItem(app, recordId);
                    if (current != null) {
                        if (!responseEtag.isEmpty()) current.put("etag", responseEtag);
                        if (!responseModified.isEmpty()) current.put("last_modified", responseModified);
                        current.put("partial_file", partial.getAbsolutePath());
                        saveItem(app, current);
                    }
                    long bodyLength = body.contentLength();
                    long total = bodyLength > 0 ? offset + bodyLength : -1L;
                    updateProgress(app, recordId, offset, total);
                    File parent = partial.getParentFile();
                    if (parent != null && !parent.isDirectory() && !parent.mkdirs())
                        throw new java.io.IOException("تعذر إنشاء مساحة الاستكمال المؤقتة");
                    try (InputStream input = body.byteStream();
                         FileOutputStream output = new FileOutputStream(partial, offset > 0)) {
                        byte[] buffer = new byte[256 * 1024];
                        int count;
                        long lastUpdate = 0L;
                        while ((count = input.read(buffer)) != -1) {
                            if (activeCall.isCanceled()) throw new java.io.IOException("تم إلغاء التنزيل");
                            output.write(buffer, 0, count);
                            received += count;
                            long now = System.currentTimeMillis();
                            if (now - lastUpdate >= 500) {
                                updateProgress(app, recordId, offset + received, total);
                                lastUpdate = now;
                            }
                        }
                        output.flush();
                    }
                    long finalLength = partial.length();
                    if (finalLength <= 0) throw new java.io.IOException("الملف المستلم حجمه صفر بايت");
                    if (total > 0 && finalLength != total) {
                        throw new java.io.IOException("التنزيل غير مكتمل: وصل " + finalLength + " من " + total + " بايت");
                    }
                    destination = createDestination(app, finalName, finalMime);
                    if (destination == null) throw new java.io.IOException("تعذر إنشاء ملف في مجلد التنزيلات");
                    try (InputStream input = new FileInputStream(partial);
                         OutputStream output = openDestination(app, destination)) {
                        if (output == null) throw new java.io.IOException("تعذر فتح ملف التنزيل النهائي");
                        byte[] copyBuffer = new byte[256 * 1024];
                        int copied;
                        while ((copied = input.read(copyBuffer)) != -1) output.write(copyBuffer, 0, copied);
                        output.flush();
                    }
                    received = finalLength;
                    if (Build.VERSION.SDK_INT >= 29) {
                        ContentValues ready = new ContentValues();
                        ready.put(MediaStore.MediaColumns.IS_PENDING, 0);
                        app.getContentResolver().update(destination, ready, null, null);
                    }
                    published = true;
                    updateComplete(app, recordId, destination, received);
                    try { partialFile(app, recordId).delete(); } catch (Exception ignored) { }
                    Uri finalUri = destination;
                    long finalBytes = received;
                    if (activity != null) activity.runOnUiThread(() ->
                            Toast.makeText(activity, "اكتمل التنزيل ✓ (" + formatBytes(finalBytes) + ")", Toast.LENGTH_LONG).show());
                }
            } catch (Exception error) {
                if (destination != null && !published) {
                    try { app.getContentResolver().delete(destination, null, null); } catch (Exception ignored) {}
                }
                String failureReason = error.getMessage() == null ? "فشل التنزيل" : error.getMessage();
                boolean wasCancelled = activeCallWasCancelled(recordId, failureReason);
                if (wasCancelled) {
                    updateCancelled(app, recordId);
                    if (activity != null) activity.runOnUiThread(() ->
                            Toast.makeText(activity, "تم إلغاء التنزيل", Toast.LENGTH_SHORT).show());
                    return;
                }
                updateFailed(app, recordId, failureReason);
                // Persist only genuine HTTP/network failures. User cancellation is
                // a normal terminal state, not a diagnostic failure.
                JSONObject failedItem = findItem(app, recordId);
                DownloadDiagnostics.recordDownloadFailure(app, failedItem, failureReason);
                String sourcePage = failedItem == null ? finalReferer
                        : failedItem.optString("source_url", finalReferer);
                boolean tiktokPage = isTikTokPageUrl(sourcePage);
                boolean youtubeRefresh = maybeRefreshYouTubeAfter403(activity, sourcePage, failureReason);
                boolean hiddenTikTokFallback = tikTokMedia && tiktokPage
                        && failureReason.contains("403") && activity != null
                        && !activity.isFinishing();
                if (hiddenTikTokFallback) {
                    // Keep the retry entirely silent; the hidden capture owns the next UI
                    // transition and only opens the quality chooser after validation.
                    activity.runOnUiThread(() ->
                            SocialMediaDownloadFlow.startTikTokBrowserCapture(activity, sourcePage));
                } else if (activity != null && !tikTokMedia && !youtubeRefresh) {
                    activity.runOnUiThread(() -> DownloadDiagnostics.showLatest(activity));
                }
                if (activity != null && !hiddenTikTokFallback && !youtubeRefresh) {
                    String message = error.getMessage() == null ? "فشل التنزيل" : error.getMessage();
                    activity.runOnUiThread(() ->
                            Toast.makeText(activity, "لم يكتمل التنزيل: " + message, Toast.LENGTH_LONG).show());
                }
            } finally {
                ACTIVE_CALLS.remove(recordId);
            }
        });
    }


    /** Downloads an HLS/DASH master or rendition and remuxes it into a playable MP4. */
    static void startAdaptiveVideo(Activity activity, String sourceUrl, String referer, String title) {
        startAdaptiveVideo(activity, sourceUrl, referer, title, null);
    }

    static void startAdaptiveVideo(Activity activity, String sourceUrl, String referer, String title,
                                   Map<String, String> capturedHeaders) {
        startAdaptiveVideo(activity, sourceUrl, referer, title, capturedHeaders, 0d, -1d, title);
    }

    /** Downloads a selected chapter from an adaptive stream without re-encoding its media. */
    static void startAdaptiveVideo(Activity activity, String sourceUrl, String referer, String title,
                                   Map<String, String> capturedHeaders, double chapterStart,
                                   double chapterEnd, String chapterTitle) {
        boolean trimChapter = Double.isFinite(chapterStart) && Double.isFinite(chapterEnd)
                && chapterStart >= 0d && chapterEnd > chapterStart;
        if (chapterStart < 0d || (chapterEnd >= 0d && chapterEnd <= chapterStart)
                || !Double.isFinite(chapterStart) || !Double.isFinite(chapterEnd)) {
            reportImmediateFailure(activity, sourceUrl, "نطاق الفصل المحدد غير صالح");
            return;
        }
        if (activity == null || !isHttpUrl(sourceUrl)) {
            reportImmediateFailure(activity, sourceUrl, "رابط الفيديو المتكيف غير صالح");            return;
        }
        final Context app = activity.getApplicationContext();
        cleanTemporaryWork(app);
        final String source = sourceUrl.trim();
        final String pageReferer = referer == null ? "" : referer;
        final String baseTitle = title == null || title.trim().isEmpty() ? "فيديو" : title.trim();
        final String safeTitle = trimChapter && chapterTitle != null && !chapterTitle.trim().isEmpty()
                ? baseTitle + " - " + chapterTitle.trim() : baseTitle;
        final long id = nextDownloadId();
        final String fileName = safeFileBase(safeTitle) + "_" + id + ".mp4";
        JSONObject record = new JSONObject();
        try {
            record.put("id", id); record.put("title", safeTitle); record.put("file", fileName);
            record.put("type", "video"); record.put("mime", "video/mp4"); record.put("url", source);
            record.put("source_url", pageReferer.isEmpty() ? source : pageReferer); record.put("referer", pageReferer);
            record.put("status", "queued"); record.put("bytes", 0L); record.put("total", -1L);
            record.put("progress", -1); record.put("created", System.currentTimeMillis());
            record.put("operation", trimChapter ? "adaptive-video-chapter" : "adaptive-video");
            if (trimChapter) {
                record.put("chapter_start", chapterStart);
                record.put("chapter_end", chapterEnd);
                record.put("chapter_title", chapterTitle == null ? "" : chapterTitle.trim());
                record.put("base_title", baseTitle);
            }
            saveItem(activity, record);
        } catch (Exception ignored) { }
        openDownloadManager(activity, pageReferer);
        BackgroundWorkService.start(activity, "download:" + id, "جارٍ تنزيل الفيديو ودمج الصوت والصورة");
        Toast.makeText(activity, "بدأ تنزيل الفيديو المتكيف ودمج الصوت والصورة", Toast.LENGTH_SHORT).show();
        final Map<String, String> adaptiveHeaders = capturedHeaders == null
                ? java.util.Collections.emptyMap() : new java.util.LinkedHashMap<>(capturedHeaders);
        String capturedAgent = headerValue(adaptiveHeaders, "user-agent");
        final String ua = capturedAgent == null || capturedAgent.trim().isEmpty()
                ? WebSettings.getDefaultUserAgent(activity) : capturedAgent.trim();
        AsyncTask.execute(() -> {
            if (!markStarted(app, id)) return;
            File output = null;
            Uri destination = null;
            boolean published = false;
            try {
                File work = new File(app.getCacheDir(), "media_downloads");
                if (!work.exists() && !work.mkdirs()) throw new java.io.IOException("تعذر إنشاء مجلد العمل");
                output = File.createTempFile("adaptive_video_", ".mp4", work);
                StringBuilder headers = new StringBuilder();
                String capturedReferer = headerValue(adaptiveHeaders, "referer");
                String requestReferer = capturedReferer == null || capturedReferer.trim().isEmpty()
                        ? pageReferer : capturedReferer.trim();
                if (isHttpUrl(requestReferer)) headers.append("Referer: ").append(requestReferer).append("\r\n");
                String cookie = headerValue(adaptiveHeaders, "cookie");
                if (cookie == null || cookie.isEmpty()) cookie = CookieManager.getInstance().getCookie(source);
                if (cookie != null && !cookie.isEmpty()) headers.append("Cookie: ").append(cookie).append("\r\n");
                String origin = headerValue(adaptiveHeaders, "origin");
                if (origin != null && !origin.isEmpty()) headers.append("Origin: ").append(origin).append("\r\n");
                String accept = headerValue(adaptiveHeaders, "accept");
                if (accept != null && !accept.isEmpty()) headers.append("Accept: ").append(accept).append("\r\n");
                String language = headerValue(adaptiveHeaders, "accept-language");
                if (language != null && !language.isEmpty()) headers.append("Accept-Language: ").append(language).append("\r\n");
                String headerArg = headers.length() == 0 ? "" : " -headers " + ffmpegQuote(headers.toString());
                updateProgressStage(app, id, 0L, "قراءة جودة الفيديو ودمج المسارات");
                String trimArgs = trimChapter ? " -ss " + String.format(Locale.US, "%.3f", chapterStart)
                        + " -t " + String.format(Locale.US, "%.3f", chapterEnd - chapterStart) : "";
                String command = "-y -user_agent " + ffmpegQuote(ua) + headerArg
                        + " -i " + ffmpegQuote(source) + trimArgs
                        + " -map 0:v:0? -map 0:a:0? -c copy -metadata title=" + ffmpegQuote(safeTitle)
                        + " -movflags +faststart " + ffmpegQuote(output.getAbsolutePath());
                com.arthenica.ffmpegkit.FFmpegSession session = FFmpegKit.execute(command);
                if (!ReturnCode.isSuccess(session.getReturnCode()) || !output.isFile() || output.length() <= 0) {
                    String details = session.getFailStackTrace();
                    String logs = session.getAllLogsAsString();
                    if (details == null || details.trim().isEmpty()) details = logs;
                    if (details == null || details.trim().isEmpty()) details = String.valueOf(session.getReturnCode());
                    if (details.length() > 5000) details = details.substring(details.length() - 5000);
                    throw new java.io.IOException("تعذر دمج فيديو HLS/DASH (FFmpeg "
                            + session.getReturnCode() + "): " + details);
                }
                // FFmpeg can exit successfully after receiving only a playlist fragment.
                // Never publish an invalid or trackless MP4 as a completed download.
                verifySourceTrack(output, "video/", "ملف HLS/DASH الناتج");
                long bytes = output.length();
                updateProgressStage(app, id, bytes, "حفظ الفيديو في مجلد التنزيلات");
                destination = createDestination(app, fileName, "video/mp4");
                if (destination == null) throw new java.io.IOException("تعذر إنشاء ملف الفيديو النهائي");
                try (InputStream in = new FileInputStream(output);
                     OutputStream out = openDestination(app, destination)) {
                    if (out == null) throw new java.io.IOException("تعذر فتح ملف الفيديو النهائي");
                    byte[] buffer = new byte[64 * 1024]; int count;
                    while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                    out.flush();
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues ready = new ContentValues();
                    ready.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    app.getContentResolver().update(destination, ready, null, null);
                }
                published = true;
                updateComplete(app, id, destination, bytes);
                activity.runOnUiThread(() -> Toast.makeText(activity,
                        "اكتمل تنزيل الفيديو ✓ (" + formatBytes(bytes) + ")", Toast.LENGTH_LONG).show());
            } catch (Exception error) {
                if (destination != null && !published) {
                    try { app.getContentResolver().delete(destination, null, null); } catch (Exception ignored) { }
                }
                String message = error.getMessage() == null ? "فشل تنزيل الفيديو" : error.getMessage();
                updateFailed(app, id, message);
                DownloadDiagnostics.recordDownloadFailure(app, findItem(app, id), message);
                if (activity != null) activity.runOnUiThread(() -> DownloadDiagnostics.showLatest(activity));
                activity.runOnUiThread(() -> Toast.makeText(activity, "تعذر تنزيل الفيديو: " + message,
                        Toast.LENGTH_LONG).show());
            } finally {
                if (output != null) output.delete();
                cleanTemporaryWork(app);
            }
        });
    }

    private static String mp3InputSuffix(String sourceUrl) {
        try {
            String mime = Uri.parse(sourceUrl).getQueryParameter("mime");
            if (mime != null) {
                mime = mime.toLowerCase(Locale.ROOT);
                if (mime.contains("webm")) return ".webm";
                if (mime.contains("mp4") || mime.contains("m4a")) return ".m4a";
                if (mime.contains("ogg")) return ".ogg";
                if (mime.contains("mpeg")) return ".mp3";
                if (mime.contains("opus")) return ".opus";
            }
        } catch (Exception ignored) { }
        return ".media";
    }

    /** Extracts audio from either a muxed video file or a standalone audio rendition and saves MP3. */
    static void startMp3(Activity activity, String sourceUrl, String referer, String title) {
        startMp3(activity, sourceUrl, referer, title, null);
    }

    static void startMp3(Activity activity, String sourceUrl, String referer, String title,
                         Map<String, String> capturedHeaders) {
        if (activity == null || !isHttpUrl(sourceUrl)) {
            reportImmediateFailure(activity, sourceUrl, "رابط مصدر الصوت غير صالح");
            return;
        }
        final String source = sourceUrl.trim();
        // Adaptive HLS/DASH sources must be read by FFmpeg itself; downloading
        // the playlist as a regular file would only save a tiny manifest.
        final boolean adaptiveSource = isAdaptiveOrLive(source);
        final Context app = activity.getApplicationContext();
        cleanTemporaryWork(app);
        final long id = nextDownloadId();
        final String safeTitle = title == null || title.trim().isEmpty() ? "صوت" : title.trim();
        final String fileName = safeFileBase(safeTitle) + "_" + id + ".mp3";
        final String pageReferer = referer == null ? "" : referer;
        final Map<String, String> mp3Headers = capturedHeaders == null
                ? java.util.Collections.emptyMap() : new LinkedHashMap<>(capturedHeaders);
        String capturedAgent = headerValue(mp3Headers, "user-agent");
        final String userAgent = capturedAgent == null || capturedAgent.isEmpty()
                ? WebSettings.getDefaultUserAgent(activity) : capturedAgent;
        JSONObject record = new JSONObject();
        try {
            record.put("id", id); record.put("title", safeTitle); record.put("file", fileName);
            record.put("type", "audio"); record.put("mime", "audio/mpeg");
            record.put("url", source); record.put("source_url", pageReferer.isEmpty() ? source : pageReferer); record.put("referer", pageReferer); record.put("status", "queued");
            record.put("bytes", 0L); record.put("total", -1L); record.put("progress", -1);
            record.put("created", System.currentTimeMillis()); record.put("operation", "mp3");
            saveItem(activity, record);
        } catch (Exception ignored) {}
        openDownloadManager(activity, pageReferer);
        BackgroundWorkService.start(activity, "download:" + id, "جارٍ استخراج الصوت وتنزيله");
        Toast.makeText(activity, "بدأ استخراج الصوت وتحويله إلى MP3", Toast.LENGTH_SHORT).show();
        AsyncTask.execute(() -> {
            if (!markStarted(app, id)) return;
            File input = null, output = null;
            Uri destination = null;
            boolean published = false;
            try {
                File work = new File(app.getCacheDir(), "media_downloads");
                if (!work.exists() && !work.mkdirs()) throw new java.io.IOException("تعذر إنشاء مجلد العمل");
                // Preserve the media container suffix from YouTube's signed MIME hint.
                input = File.createTempFile("mp3_source_", mp3InputSuffix(source), work);
                output = File.createTempFile("mp3_output_", ".mp3", work);
                long bytes = 0L;
                String inputArgument;
                String inputHeaders = "";
                if (adaptiveSource) {
                    updateProgressStage(app, id, 0L, "قراءة بث HLS/DASH واستخراج الصوت");
                    String cookie = headerValue(mp3Headers, "cookie");
                    if (cookie == null || cookie.isEmpty()) cookie = CookieManager.getInstance().getCookie(source);
                    String capturedReferer = headerValue(mp3Headers, "referer");
                    if (capturedReferer == null || capturedReferer.isEmpty()) capturedReferer = pageReferer;
                    String origin = headerValue(mp3Headers, "origin");
                    String accept = headerValue(mp3Headers, "accept");
                    String language = headerValue(mp3Headers, "accept-language");
                    StringBuilder headers = new StringBuilder();
                    if (isHttpUrl(capturedReferer)) headers.append("Referer: ").append(capturedReferer).append("\r\n");
                    if (cookie != null && !cookie.isEmpty()) headers.append("Cookie: ").append(cookie).append("\r\n");
                    if (origin != null && !origin.isEmpty()) headers.append("Origin: ").append(origin).append("\r\n");
                    if (accept != null && !accept.contains("\r") && !accept.contains("\n")) headers.append("Accept: ").append(accept).append("\r\n");
                    if (language != null && !language.contains("\r") && !language.contains("\n")) headers.append("Accept-Language: ").append(language).append("\r\n");
                    if (headers.length() > 0) inputHeaders = " -headers " + ffmpegQuote(headers.toString());
                    inputArgument = ffmpegQuote(source);
                } else {
                    bytes = downloadToTemp(source, input, pageReferer, userAgent, app, id, 0L,
                            "تنزيل مصدر الصوت", mp3Headers);
                    inputArgument = ffmpegQuote(input.getAbsolutePath());
                }
                updateProgressStage(app, id, bytes, "تحويل الصوت إلى MP3");
                String command = "-y -user_agent " + ffmpegQuote(userAgent) + inputHeaders
                        + " -i " + inputArgument
                        + " -map 0:a:0 -vn -c:a libmp3lame -q:a 2 -metadata title=" + ffmpegQuote(safeTitle)
                        + " " + ffmpegQuote(output.getAbsolutePath());
                com.arthenica.ffmpegkit.FFmpegSession session = FFmpegKit.execute(command);
                if (!ReturnCode.isSuccess(session.getReturnCode()) || !output.isFile() || output.length() <= 0) {
                    String details = session.getFailStackTrace();
                    String logs = session.getAllLogsAsString();
                    if (logs != null && !logs.trim().isEmpty()) {
                        String cleanLogs = logs.trim();
                        details = cleanLogs.length() > 7000
                                ? cleanLogs.substring(cleanLogs.length() - 7000) : cleanLogs;
                    }
                    if (details == null || details.trim().isEmpty())
                        details = "FFmpeg return code " + session.getReturnCode();
                    android.util.Log.e("AboAdamMP3", "MP3 conversion failed. input="
                            + input.getAbsolutePath() + ", bytes=" + input.length()
                            + ", command=" + command + ", details=" + details);
                    throw new java.io.IOException("تعذر تحويل مسار الصوت إلى MP3: " + details);
                }
                long outputBytes = output.length();
                destination = createDestination(app, fileName, "audio/mpeg");
                if (destination == null) throw new java.io.IOException("تعذر إنشاء ملف MP3 في التنزيلات");
                try (InputStream in = new FileInputStream(output); OutputStream out = openDestination(app, destination)) {
                    if (out == null) throw new java.io.IOException("تعذر فتح ملف MP3 النهائي");
                    byte[] buffer = new byte[64 * 1024]; int count;
                    while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                    out.flush();
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues ready = new ContentValues();
                    ready.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    app.getContentResolver().update(destination, ready, null, null);
                }
                published = true;
                updateComplete(app, id, destination, outputBytes);
                activity.runOnUiThread(() -> Toast.makeText(activity,
                        "اكتمل استخراج الصوت وحفظ MP3 ✓ (" + formatBytes(outputBytes) + ")",
                        Toast.LENGTH_LONG).show());
            } catch (Exception error) {
                if (destination != null && !published) {
                    try { app.getContentResolver().delete(destination, null, null); } catch (Exception ignored) {}
                }
                String message = error.getMessage() == null ? "فشل تحويل الصوت إلى MP3" : error.getMessage();
                updateFailed(app, id, message);
                DownloadDiagnostics.recordDownloadFailure(app, findItem(app, id), message);
                if (activity != null) activity.runOnUiThread(() -> DownloadDiagnostics.showLatest(activity));                activity.runOnUiThread(() -> Toast.makeText(activity, "تعذر إنشاء MP3: " + message, Toast.LENGTH_LONG).show());
            } finally {
                if (input != null) input.delete();
                if (output != null) output.delete();
                cleanTemporaryWork(app);
            }
        });
    }

    /**
     * Downloads the selected video and separate audio rendition, then muxes them
     * into one MP4 without re-encoding. Unsupported codecs/containers fail clearly.
     */
    static void startMux(Activity activity, String videoUrl, String audioUrl, String referer, String title) {
        startMux(activity, videoUrl, audioUrl, referer, title, null, null);
    }

    static void startMux(Activity activity, String videoUrl, String audioUrl, String referer, String title, String posterUrl) {
        startMux(activity, videoUrl, audioUrl, referer, title, posterUrl, null);
    }

    static void startMux(Activity activity, String videoUrl, String audioUrl, String referer, String title,
                         String posterUrl, Map<String, String> capturedHeaders) {
        if (activity == null || videoUrl == null || videoUrl.trim().isEmpty()
                || audioUrl == null || audioUrl.trim().isEmpty()) {
            if (activity != null) Toast.makeText(activity, "حدد مسار فيديو ومسار صوت أولاً", Toast.LENGTH_LONG).show();
            return;
        }
        final String video = videoUrl.trim();
        final String audio = audioUrl.trim();
        if (!isHttpUrl(video) || !isHttpUrl(audio)) {
            Toast.makeText(activity, "رابط الفيديو أو الصوت غير صالح", Toast.LENGTH_LONG).show();
            return;
        }
        if (isAdaptiveOrLive(video) || isAdaptiveOrLive(audio)) {
            Toast.makeText(activity, "المسارات المباشرة أو المتكيفة تحتاج معالجة مقاطع خاصة؛ لم يبدأ تنزيل ملف ناقص", Toast.LENGTH_LONG).show();
            return;
        }

        final long recordId = nextDownloadId();
        final String safeTitle = title == null || title.trim().isEmpty() ? "فيديو بصوت وصورة" : title.trim();
        final String fileName = safeFileBase(safeTitle) + "_" + recordId + "_merged.mp4";
        JSONObject record = new JSONObject();
        try {
            record.put("id", recordId);
            record.put("title", safeTitle);
            record.put("file", fileName);
            record.put("type", "video");
            record.put("mime", "video/mp4");
            record.put("url", video);
            record.put("audio_url", audio);
            record.put("source_url", referer == null || referer.trim().isEmpty() ? video : referer.trim());
            record.put("referer", referer == null ? "" : referer.trim());
            record.put("status", "queued");
            record.put("bytes", 0L);
            record.put("total", -1L);
            record.put("progress", 0);
            record.put("created", System.currentTimeMillis());
            record.put("operation", "mux");
            if (posterUrl != null && (posterUrl.startsWith("http://") || posterUrl.startsWith("https://"))) record.put("poster", posterUrl);
            saveItem(activity, record);
        } catch (Exception ignored) {}
        openDownloadManager(activity, referer);
        BackgroundWorkService.start(activity, "download:" + recordId, "جارٍ تنزيل الفيديو والصوت ودمجهما");
        Toast.makeText(activity, "بدأ تنزيل مسار الفيديو والصوت ودمجهما في ملف واحد", Toast.LENGTH_LONG).show();
        final Context app = activity.getApplicationContext();
        cleanTemporaryWork(app);
        final String pageReferer = referer == null ? "" : referer.trim();
        final Map<String, String> muxHeaders = capturedHeaders == null
                ? java.util.Collections.emptyMap() : new LinkedHashMap<>(capturedHeaders);
        final String capturedMuxAgent = headerValue(muxHeaders, "user-agent");
        final String userAgent = capturedMuxAgent == null || capturedMuxAgent.isEmpty()
                ? WebSettings.getDefaultUserAgent(activity) : capturedMuxAgent;
        AsyncTask.execute(() -> {
            if (!markStarted(app, recordId)) return;
            File videoTemp = null;
            File audioTemp = null;
            File mergedTemp = null;
            Uri destination = null;
            boolean published = false;
            try {
                File work = new File(app.getCacheDir(), "media_mux");
                if (!work.exists() && !work.mkdirs()) throw new java.io.IOException("تعذر إنشاء مجلد العمل المؤقت");
                videoTemp = File.createTempFile("video_", ".bin", work);
                audioTemp = File.createTempFile("audio_", ".bin", work);                mergedTemp = File.createTempFile("merged_", ".mp4", work);

                updateProgressStage(app, recordId, 0L, "تنزيل مسار الفيديو");
                long videoBytes = downloadToTemp(video, videoTemp, pageReferer, userAgent, app, recordId, 0L,
                        "تنزيل مسار الفيديو", muxHeaders);
                verifySourceTrack(videoTemp, "video/", "رابط الفيديو");
                updateProgressStage(app, recordId, videoBytes, "تنزيل مسار الصوت");
                long audioBytes = downloadToTemp(audio, audioTemp, pageReferer, userAgent, app, recordId, videoBytes,
                        "تنزيل مسار الصوت", muxHeaders);
                verifySourceTrack(audioTemp, "audio/", "رابط الصوت");

                updateProgressStage(app, recordId, videoBytes + audioBytes, "دمج مساري الفيديو والصوت");
                muxTracks(videoTemp, audioTemp, mergedTemp);
                verifyMuxedOutput(mergedTemp);
                long mergedBytes = mergedTemp.length();
                if (mergedBytes <= 0) throw new java.io.IOException("ملف الدمج الناتج فارغ");

                updateProgressStage(app, recordId, videoBytes + audioBytes, "حفظ ملف الفيديو النهائي");
                destination = createDestination(app, fileName, "video/mp4");
                if (destination == null) throw new java.io.IOException("تعذر إنشاء ملف MP4 في التنزيلات");
                try (InputStream input = new FileInputStream(mergedTemp);
                     OutputStream output = openDestination(app, destination)) {
                    if (output == null) throw new java.io.IOException("تعذر فتح ملف MP4 النهائي");
                    byte[] buffer = new byte[64 * 1024];
                    int count;
                    long copied = 0L;
                    while ((count = input.read(buffer)) != -1) {
                        output.write(buffer, 0, count);
                        copied += count;
                        if (copied % (1024 * 1024) < buffer.length) updateProgress(app, recordId, copied, mergedBytes);
                    }
                    output.flush();
                    if (copied != mergedBytes) throw new java.io.IOException("نسخ ملف MP4 النهائي لم يكتمل");
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues ready = new ContentValues();
                    ready.put(MediaStore.MediaColumns.IS_PENDING, 0);
                    app.getContentResolver().update(destination, ready, null, null);
                }
                published = true;
                updateComplete(app, recordId, destination, mergedBytes);
                if (activity != null) {
                    long done = mergedBytes;
                    activity.runOnUiThread(() -> Toast.makeText(activity,
                            "اكتمل دمج الفيديو والصوت في ملف واحد ✓ (" + formatBytes(done) + ")",
                            Toast.LENGTH_LONG).show());
                }
            } catch (Exception error) {
                if (destination != null && !published) {
                    try { app.getContentResolver().delete(destination, null, null); } catch (Exception ignored) {}
                    if ("file".equalsIgnoreCase(destination.getScheme())) {
                        try { new File(destination.getPath()).delete(); } catch (Exception ignored) {}
                    }
                }
                String message = error.getMessage() == null ? "فشل تنزيل أو دمج المسارات" : error.getMessage();
                updateFailed(app, recordId, message);
                JSONObject failedItem = findItem(app, recordId);
                DownloadDiagnostics.recordDownloadFailure(app, failedItem, message);
                String sourcePage = failedItem == null ? pageReferer
                        : failedItem.optString("source_url", pageReferer);
                boolean refreshYouTube = maybeRefreshYouTubeAfter403(activity, sourcePage, message);
                if (activity != null && !refreshYouTube)
                    activity.runOnUiThread(() -> DownloadDiagnostics.showLatest(activity));
                if (activity != null && !refreshYouTube)
                    activity.runOnUiThread(() ->                        Toast.makeText(activity, "تعذر إنشاء فيديو بصوت وصورة: " + message, Toast.LENGTH_LONG).show());
            } finally {
                if (videoTemp != null) videoTemp.delete();
                if (audioTemp != null) audioTemp.delete();
                if (mergedTemp != null) mergedTemp.delete();
                cleanTemporaryWork(app);
            }
        });
    }

    private static boolean maybeRefreshYouTubeAfter403(Activity activity, String sourcePage, String reason) {
        if (activity == null || activity.isFinishing() || reason == null
                || !reason.contains("403") || !isYouTubePageUrl(sourcePage)) return false;
        String key = sourcePage.trim();
        Long previous = YOUTUBE_403_REFRESHED.putIfAbsent(key, System.currentTimeMillis());
        if (previous != null) return false;
        activity.runOnUiThread(() -> {
            if (activity.isFinishing()) return;
            Toast.makeText(activity, "انتهت صلاحية رابط يوتيوب أو رُفض؛ جارٍ استخراج رابط جديد…",
                    Toast.LENGTH_LONG).show();
            SocialMediaDownloadFlow.start(activity, key);
        });
        return true;
    }

    private static boolean isYouTubePageUrl(String value) {
        try {
            String host = Uri.parse(value).getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("youtu.be") || host.equals("youtube.com")
                    || host.endsWith(".youtube.com") || host.equals("youtube-nocookie.com")
                    || host.endsWith(".youtube-nocookie.com");
        } catch (Exception ignored) { return false; }
    }

    private static boolean isHttpUrl(String url) {
        return url != null && (url.startsWith("http://") || url.startsWith("https://"));
    }

    private static boolean isAdaptiveOrLive(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        try {
            Uri parsed = Uri.parse(url);
            String path = parsed.getPath();
            String lowerPath = path == null ? "" : path.toLowerCase(Locale.ROOT);
            String lastSegment = lowerPath.substring(lowerPath.lastIndexOf('/') + 1);
            return lastSegment.endsWith(".m3u8") || lastSegment.endsWith(".mpd")
                    || lastSegment.endsWith(".flv") || lastSegment.contains("pull-");
        } catch (Exception ignored) {
            return false;
        }
    }

    private static long downloadToTemp(String url, File target, String referer, String userAgent,
                                       Context app, long recordId, long baseBytes, String stage) throws Exception {
        return downloadToTemp(url, target, referer, userAgent, app, recordId, baseBytes, stage, null);
    }

    private static long downloadToTemp(String url, File target, String referer, String userAgent,
                                       Context app, long recordId, long baseBytes, String stage,
                                       Map<String, String> capturedHeaders) throws Exception {
        String cookie = headerValue(capturedHeaders, "cookie");
        if (cookie == null || cookie.isEmpty()) cookie = CookieManager.getInstance().getCookie(url);
        String capturedReferer = headerValue(capturedHeaders, "referer");
        if (capturedReferer == null || capturedReferer.isEmpty()) capturedReferer = referer;
        String capturedAccept = headerValue(capturedHeaders, "accept");
        String capturedLanguage = headerValue(capturedHeaders, "accept-language");
        String capturedOrigin = headerValue(capturedHeaders, "origin");
        String capturedAgent = headerValue(capturedHeaders, "user-agent");
        Request.Builder builder = new Request.Builder().url(url).get()
                .header("User-Agent", capturedAgent == null || capturedAgent.isEmpty() ? userAgent : capturedAgent)
                .header("Accept", capturedAccept == null || capturedAccept.isEmpty() ? "*/*" : capturedAccept)
                .header("Accept-Encoding", "identity");
        if (cookie != null && !cookie.isEmpty()) builder.header("Cookie", cookie);
        if (isHttpUrl(capturedReferer)) builder.header("Referer", capturedReferer);
        if (capturedLanguage != null && !capturedLanguage.isEmpty()) builder.header("Accept-Language", capturedLanguage);
        if (capturedOrigin != null && !capturedOrigin.isEmpty()) builder.header("Origin", capturedOrigin);
        try (Response response = CLIENT.newCall(builder.build()).execute()) {
            if (!response.isSuccessful()) throw new java.io.IOException("HTTP " + response.code() + " أثناء تنزيل أحد المسارات");
            ResponseBody body = response.body();
            if (body == null) throw new java.io.IOException("استجابة مسار الوسائط فارغة");
            String mime = body.contentType() == null ? "" : body.contentType().toString().toLowerCase(Locale.ROOT);
            if (mime.startsWith("text/html") || mime.startsWith("application/json")
                    || mime.startsWith("text/plain") && body.contentLength() >= 0 && body.contentLength() < 1024) {
                throw new java.io.IOException("الموقع أعاد صفحة ويب بدلاً من مسار الوسائط؛ تحقق من تسجيل الدخول");
            }
            long received = 0L;
            try (InputStream input = body.byteStream(); OutputStream output = new FileOutputStream(target)) {
                byte[] buffer = new byte[64 * 1024];
                int count;
                long lastUpdate = 0L;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                    received += count;                    long now = System.currentTimeMillis();
                    if (now - lastUpdate >= 500) {
                        updateProgressStage(app, recordId, baseBytes + received, stage);
                        lastUpdate = now;
                    }
                }
                output.flush();
                updateProgressStage(app, recordId, baseBytes + received, stage);
            }
            if (received <= 0) throw new java.io.IOException("أحد مسارات الوسائط وصل فارغاً");
            if (body.contentLength() > 0 && received != body.contentLength()) {
                throw new java.io.IOException("أحد مسارات الوسائط لم يكتمل تنزيله");
            }
            return received;
        }
    }

    private static void muxTracks(File videoFile, File audioFile, File outputFile) throws Exception {
        // First try a fast, lossless remux. If the source codecs cannot be
        // written to MP4, retry with broadly compatible H.264/AAC encoding.
        String inputs = "-i " + ffmpegQuote(videoFile.getAbsolutePath())
                + " -i " + ffmpegQuote(audioFile.getAbsolutePath());
        String copy = "-y " + inputs
                + " -map 0:v:0 -map 1:a:0 -c copy -shortest -movflags +faststart "
                + ffmpegQuote(outputFile.getAbsolutePath());
        com.arthenica.ffmpegkit.FFmpegSession session = FFmpegKit.execute(copy);
        if (ReturnCode.isSuccess(session.getReturnCode()) && outputFile.isFile() && outputFile.length() > 0) return;

        outputFile.delete();
        String transcode = "-y " + inputs
                + " -map 0:v:0 -map 1:a:0 -c:v libx264 -preset veryfast -crf 23"
                + " -c:a aac -b:a 192k -shortest -movflags +faststart "
                + ffmpegQuote(outputFile.getAbsolutePath());
        session = FFmpegKit.execute(transcode);
        if (!ReturnCode.isSuccess(session.getReturnCode()) || !outputFile.isFile() || outputFile.length() <= 0) {
            String details = session.getFailStackTrace();
            throw new java.io.IOException("فشل دمج/تحويل مساري الفيديو والصوت: "
                    + (details == null || details.trim().isEmpty()
                    ? String.valueOf(session.getReturnCode()) : details));
        }
    }

    private static String ffmpegQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static int findTrack(MediaExtractor extractor, String prefix) {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            MediaFormat format = extractor.getTrackFormat(i);
            String mime = format.containsKey(MediaFormat.KEY_MIME) ? format.getString(MediaFormat.KEY_MIME) : null;
            if (mime != null && mime.startsWith(prefix)) return i;
        }
        return -1;
    }

    private static int sampleCapacity(MediaFormat format) {
        int size = format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)
                ? format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) : 1024 * 1024;
        return Math.max(1024 * 1024, Math.min(size, 16 * 1024 * 1024));
    }

    private static OutputStream openDestination(Context context, Uri destination) throws Exception {
        if ("file".equalsIgnoreCase(destination.getScheme())) {
            return new FileOutputStream(new File(destination.getPath()));        }
        return context.getContentResolver().openOutputStream(destination, "w");
    }

    private static Uri createDestination(Context context, String name, String mime) throws Exception {
        // Keep the stable Downloads collection for Android/MIUI compatibility.
        // Media type remains explicit in MIME and the filename extension.
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AboAdam Share");
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            return context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        }
        java.io.File folder = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (folder == null) throw new java.io.IOException("مجلد التنزيلات غير متاح");
        if (!folder.exists() && !folder.mkdirs()) throw new java.io.IOException("تعذر إنشاء مجلد التنزيلات");
        java.io.File file = new java.io.File(folder, name);
        return Uri.fromFile(file);
    }

    private static String headerValue(Map<String, String> headers, String name) {
        if (headers == null || name == null) return null;
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() != null && name.equalsIgnoreCase(entry.getKey())) return entry.getValue();
        }
        return null;
    }

    private static boolean isTikTokPageUrl(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("tiktok.com") || host.endsWith(".tiktok.com")
                    || host.equals("vt.tiktok.com");
        } catch (Exception ignored) { return false; }
    }

    private static boolean isTikTokMediaHost(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("tiktok.com") || host.endsWith(".tiktok.com")
                    || host.equals("tiktokcdn.com") || host.endsWith(".tiktokcdn.com");
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void verifySourceTrack(File sourceFile, String prefix, String label) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(sourceFile.getAbsolutePath());
            if (findTrack(extractor, prefix) < 0) {
                throw new java.io.IOException(label + " الذي أرسله الموقع لا يحتوي على مسار وسائط صالح؛ نوع الملف أو الرابط غير صحيح");
            }
        } finally {
            try { extractor.release(); } catch (Exception ignored) {}
        }
    }

    private static void verifyMuxedOutput(File outputFile) throws Exception {
        MediaExtractor check = new MediaExtractor();
        try {
            check.setDataSource(outputFile.getAbsolutePath());
            boolean hasVideo = findTrack(check, "video/") >= 0;
            boolean hasAudio = findTrack(check, "audio/") >= 0;
            if (!hasVideo || !hasAudio) {
                throw new java.io.IOException("فحص الملف النهائي فشل: "
                        + (hasVideo ? "" : "مسار الفيديو مفقود ")
                        + (hasAudio ? "" : "مسار الصوت مفقود"));
            }
        } finally {
            try { check.release(); } catch (Exception ignored) {}
        }
    }

    private static boolean markStarted(Context context, long id) {
        JSONObject item = findItem(context, id);
        if (item == null || "cancelled".equals(item.optString("status"))) return false;
        try {
            item.put("status", "downloading");
            item.put("stage", "جارٍ بدء التنزيل");
            saveItem(context, item);            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static void updateProgress(Context context, long id, long bytes, long total) {
        JSONObject item = findItem(context, id);
        if (item == null) return;
        try {
            item.put("bytes", bytes);
            item.put("total", total);
            item.put("progress", total > 0 ? (int) Math.min(99, bytes * 100L / total) : -1);
            item.put("status", "downloading");
            saveItem(context, item);
            BackgroundWorkService.update(context, "download:" + id,
                    total > 0 ? humanBytes(bytes) + " من " + humanBytes(total) : humanBytes(bytes) + " تم تنزيلها");
        } catch (Exception ignored) {}
    }

    private static void updateProgressStage(Context context, long id, long bytes, String stage) {
        JSONObject item = findItem(context, id);
        if (item == null) return;
        try {
            item.put("bytes", bytes);
            item.put("total", -1L);
            item.put("progress", -1);
            item.put("stage", stage == null ? "جارٍ العمل" : stage);
            item.put("status", "downloading");
            saveItem(context, item);
            BackgroundWorkService.update(context, "download:" + id,
                    (stage == null ? "جارٍ تجهيز الملف" : stage) + " • " + humanBytes(bytes));
        } catch (Exception ignored) {}
    }

    private static void updateComplete(Context context, long id, Uri uri, long bytes) {
        JSONObject item = findItem(context, id);
        if (item == null) return;
        try {
            item.put("uri", uri.toString());
            item.put("bytes", bytes);
            item.put("total", bytes);
            item.put("progress", 100);
            item.put("status", "complete");
            saveItem(context, item);
            // Explicit cancellation is terminal: remove its private resumable bytes.
            try { partialFile(context, id).delete(); } catch (Exception ignored) { }
            BackgroundWorkService.finish(context, "download:" + id);
        } catch (Exception ignored) {}
    }

    private static void updateCancelled(Context context, long id) {
        JSONObject item = findItem(context, id);
        if (item == null) return;
        try {
            item.put("status", "cancelled");
            item.put("error", "تم إلغاء التنزيل");
            item.put("progress", 0);
            saveItem(context, item);
            BackgroundWorkService.finish(context, "download:" + id);
        } catch (Exception ignored) {}
    }

    private static boolean activeCallWasCancelled(long id, String reason) {
        Call call = ACTIVE_CALLS.get(id);        return (call != null && call.isCanceled())
                || (reason != null && (reason.equalsIgnoreCase("Canceled")
                || reason.toLowerCase(Locale.ROOT).contains("cancelled")
                || reason.contains("تم إلغاء التنزيل")));
    }

    private static void updateFailed(Context context, long id, String error) {
        JSONObject item = findItem(context, id);
        if (item == null) return;
        try {
            item.put("status", "failed");
            item.put("error", error);
            item.put("progress", 0);
            saveItem(context, item);
            BackgroundWorkService.finish(context, "download:" + id);
        } catch (Exception ignored) {}
    }

    private static String humanBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double value = bytes;
        String[] units = {"KB", "MB", "GB"};
        int index = -1;
        do { value /= 1024.0; index++; } while (value >= 1024 && index < units.length - 1);
        return String.format(Locale.US, "%.1f %s", value, units[index]);
    }

    private static synchronized JSONObject findItem(Context context, long id) {
        JSONArray items = readItems(context);
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item != null && item.optLong("id", -1) == id) return item;
        }
        return null;
    }

    private static synchronized void saveItem(Context context, JSONObject updated) {
        JSONArray old = readItems(context);
        JSONArray next = new JSONArray();
        boolean found = false;
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.optJSONObject(i);
            if (item == null) continue;
            if (item.optLong("id", -1) == updated.optLong("id", -2)) {
                next.put(updated);
                found = true;
            } else next.put(item);
        }
        if (!found) next.put(updated);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, next.toString()).apply();
    }

    private static JSONArray readItems(Context context) {
        try { return new JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]")); }
        catch (Exception ignored) { return new JSONArray(); }
    }

    private static File partialFile(Context context, long id) {
        File directory = new File(context.getFilesDir(), "download_partials");
        return new File(directory, id + ".part");
    }

    static void discardPartial(Context context, JSONObject item) {
        if (context == null || item == null) return;
        try { partialFile(context, item.optLong("id", -1L)).delete(); } catch (Exception ignored) { }
    }

    static void deleteFile(Context context, JSONObject item) {
        String value = item == null ? "" : item.optString("uri", "");
        if (!value.isEmpty()) {
            try { context.getContentResolver().delete(Uri.parse(value), null, null); } catch (Exception ignored) {}
        }
        if (item != null) {
            try { partialFile(context, item.optLong("id", -1L)).delete(); } catch (Exception ignored) {}
        }
    }

    private static String safeFileBase(String value) {
        String name = value == null ? "" : value.trim();
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        name = name.replaceAll("\\s+", " ").trim();
        if (name.isEmpty()) name = "AboAdam_Download";
        if (name.length() > 90) name = name.substring(0, 90).trim();
        return name;
    }

    private static String extensionFromUrl(String url) {
        try {
            String path = Uri.parse(url).getPath();
            if (path == null) return "";
            int dot = path.lastIndexOf('.');
            if (dot < 0) return "";
            String ext = path.substring(dot).toLowerCase(Locale.ROOT);            return ext.matches("\\.[a-z0-9]{2,7}") ? ext : "";
        } catch (Exception ignored) { return ""; }
    }

    private static String normalizeMime(String hinted, String ext, String type) {
        if (hinted != null && !hinted.trim().isEmpty() && !hinted.contains("*")
                && !hinted.equalsIgnoreCase("application/octet-stream")) {
            int semi = hinted.indexOf(';');
            return (semi >= 0 ? hinted.substring(0, semi) : hinted).trim().toLowerCase(Locale.ROOT);
        }
        if (!ext.isEmpty()) {
            String guessed = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.substring(1));
            if (guessed != null) return guessed;
        }
        return "image".equals(type) ? "image/jpeg" : "audio".equals(type) ? "audio/mpeg" : "video/mp4";
    }

    private static String extensionForMime(String mime, String type) {
        String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
        if (ext != null && !ext.isEmpty()) return "." + ext;
        return "image".equals(type) ? ".jpg" : "audio".equals(type) ? ".mp3" : ".mp4";
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }
}