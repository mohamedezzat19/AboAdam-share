package com.aboezzat.share;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.net.Proxy;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.FormBody;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import org.json.JSONArray;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Fallback extractor for public social pages; does not bypass login or DRM. */
public final class FastMediaExtractor {
    public interface ExtractorCallback {
        void onSuccess(String videoUrl, String audioUrl, String platform);
        void onError(String error);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build();
    private static final String DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String MOBILE_UA = "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";
    private static final Pattern META_TAG = Pattern.compile("<meta\\b[^>]*>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern PROP = Pattern.compile("(?:property|name)\\s*=\\s*['\\\"]([^'\\\"]+)['\\\"]", Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTENT = Pattern.compile("content\\s*=\\s*['\\\"]([^'\\\"]*)['\\\"]", Pattern.CASE_INSENSITIVE);
    private static final Pattern JSON_VIDEO = Pattern.compile("['\\\"](browser_native_hd_url|browser_native_sd_url|playable_url_quality_hd|playable_url|playAddr|play_addr|downloadAddr|video_url|video_url_https|playbackUrl|hlsUrl|manifestUrl)['\\\"]\\s*:\\s*['\\\"]((?:\\\\.|[^'\\\"])*)['\\\"]", Pattern.CASE_INSENSITIVE);
    private static final Pattern JSON_AUDIO = Pattern.compile("\"(?:audio_url|audio_url_https|audioUrl|audioOnlyUrl|audio_play_url|audio_stream_url)\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"", Pattern.CASE_INSENSITIVE);
    // Threads embeds public video renditions as objects inside video_versions[].url.
    private static final Pattern THREADS_VIDEO_VERSION = Pattern.compile(
            "\"video_versions\"\\s*:\\s*\\[\\s*\\{[^}]{0,4096}?\"url\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    // Generic HTML5 and schema.org fallbacks cover many sites that do not expose
    // the same social-platform JSON field names.
    private static final Pattern HTML_VIDEO_SOURCE = Pattern.compile(
            "<(?:video|source)\\b[^>]*?\\b(?:src|data-src)\\s*=\\s*['\\\"]([^'\\\"]+)['\\\"]",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern JSON_LD_CONTENT_URL = Pattern.compile(
            "['\\\"](?:contentUrl|content_url|video_url|videoUrl)['\\\"]\\s*:\\s*['\\\"]((?:\\\\.|[^'\\\"])*)['\\\"]",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern MP4 = Pattern.compile("https?:\\\\?/\\\\?/[^\\\"'\\s<>]+?\\.(?:mp4|m3u8|mpd|webm)(?:[^\\\"'\\s<>]*)?", Pattern.CASE_INSENSITIVE);

    private FastMediaExtractor() {}

    public static void extractDirectMedia(String inputUrl, ExtractorCallback callback) {
        extractDirectMedia(inputUrl, null, callback);
    }

    public static void extractDirectMedia(String inputUrl, String cookies, ExtractorCallback callback) {
        if (callback == null) return;
        final String url = inputUrl == null ? "" : inputUrl.trim();
        final String platform = platformFor(url);
        if (platform == null || !isHttp(url)) {
            error(callback, "الرابط غير صالح أو المنصة غير مدعومة بالاستخراج السريع");
            return;
        }
        // If the shared item is already a direct media URL, don't download it as HTML
        // and attempt page parsing. Hand the exact stream to the same play/download menu.
        if (isDirectVideoUrl(url)) {
            MAIN.post(() -> callback.onSuccess(url, "", platform));
            return;
        }
        // Route YouTube through its fresh NewPipe extractor even when the caller
        // enters through the generic social extractor. This prevents stale
        // googlevideo URLs from HTML metadata being reused for playback/download.
        if ("YouTube".equals(platform)) {
            YoutubeDirectExtractor.extract(url, new YoutubeDirectExtractor.Callback() {
                @Override public void onSuccess(String videoUrl, String audioUrl,
                                                String title, String quality) {
                    if (!isHttp(videoUrl)) {
                        error(callback, "مستخرج YouTube لم يرجع رابط فيديو صالحًا");
                        return;
                    }
                    callback.onSuccess(videoUrl, audioUrl, "YouTube");
                }

                @Override public void onError(String reason) {
                    error(callback, reason == null || reason.trim().isEmpty()
                            ? "تعذر استخراج رابط YouTube حديث" : reason);
                }
            });
            return;
        }
        // NewPipe's bundled service registry also covers SoundCloud, PeerTube,
        // MediaCCC and Bandcamp. Keep unsupported social sites on the generic
        // extractor instead of claiming the library handles them.
        if (NewPipeDirectExtractor.supportsUrl(url) && !"TikTok".equals(platform)) {
            NewPipeDirectExtractor.extract(url, callback);
            return;
        }
        // X exposes public post media through the same syndication endpoint used
        // by its embed player. Prefer structured video variants over scraping the
        // HTML shell, which commonly contains no playable media URL.
        if ("X".equals(platform)) {
            extractXFromSyndication(url, callback);
            return;
        }
        String ua = "TikTok".equals(platform) ? MOBILE_UA : DESKTOP_UA;
        Request request;
        try {
            Request.Builder requestBuilder = new Request.Builder().url(url)
                    .header("User-Agent", ua)
                    .header("Referer", url);
            if (cookies != null && !cookies.trim().isEmpty()) {
                requestBuilder.header("Cookie", cookies);
            }
            request = requestBuilder
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.8")
                    .get().build();
        } catch (IllegalArgumentException ex) {
            error(callback, "الرابط غير صالح");
            return;
        }
        CLIENT.newCall(request).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                if ("Facebook".equals(platform)) {
                    tryFacebookFallback(url, cookies, callback, 0);
                } else if ("TikTok".equals(platform)) {
                    tryTikTokApiFallback(url, url, callback, "تعذر فتح صفحة TikTok: "
                            + (e.getMessage() == null ? "network-error" : e.getMessage()));
                } else {
                    error(callback, "فشل الاتصال: " + (e.getMessage() == null ? "خطأ شبكة" : e.getMessage()));
                }
            }
            @Override public void onResponse(Call call, Response response) {
                try (Response closeable = response) {
                    if (!closeable.isSuccessful() || closeable.body() == null) {
                        if ("Facebook".equals(platform)) {
                            tryFacebookFallback(url, cookies, callback, 0);
                        } else if ("TikTok".equals(platform)) {
                            tryTikTokApiFallback(url, closeable.request().url().toString(), callback,
                                    "صفحة TikTok أعادت HTTP " + closeable.code());
                        } else {
                            error(callback, "الرابط غير متاح أو قد يتطلب تسجيل الدخول");
                        }
                        return;
                    }
                    String contentType = closeable.header("Content-Type", "").toLowerCase(Locale.ROOT);
                    String resolvedUrl = closeable.request().url().toString();
                    // Some CDNs serve signed media URLs without a file extension.
                    // Trust the response MIME type and preserve the final redirected URL.
                    if (contentType.startsWith("video/")
                            || contentType.contains("mpegurl")
                            || contentType.contains("dash+xml")
                            || contentType.contains("vnd.apple.mpegurl")) {
                        MAIN.post(() -> callback.onSuccess(resolvedUrl, "", platform));
                        return;
                    }
                    // Never buffer an unbounded response: some share URLs redirect to
                    // large downloads or non-HTML payloads. Only parse page-like content,
                    // and cap the parser input so extraction cannot consume excessive RAM.
                    boolean pageLike = contentType.isEmpty()
                            || contentType.contains("text/html")
                            || contentType.contains("application/xhtml")
                            || contentType.contains("application/json")
                            || contentType.contains("text/plain")
                            || contentType.contains("javascript");
                    if (!pageLike) {
                        error(callback, "الرابط لا يعرض صفحة قابلة لاستخراج الفيديو منها");
                        return;
                    }
                    String html = readBodyLimited(closeable.body().byteStream(), 4 * 1024 * 1024);
                    if (html.isEmpty()) {
                        error(callback, "صفحة المصدر فارغة أو أكبر من الحد المسموح للتحليل");
                        return;
                    }
                    String media = findBestMedia(html, platform, resolvedUrl);
                    String audio = findBestAudio(html);
                    // Do not accept the first arbitrary .mp4 in the page: social pages can
                    // contain unrelated previews/ads, which caused the wrong short clip to play.
                    media = clean(media);
                    if (!isHttp(media)) {
                        if ("Facebook".equals(platform)) {
                            tryFacebookFallback(url, cookies, callback, 0);
                        } else if ("TikTok".equals(platform)) {
                            tryTikTokApiFallback(url, resolvedUrl, callback,
                                    "لم تتضمن صفحة TikTok رابط فيديو مباشرًا صالحًا");
                        } else {
                            error(callback, "لم يتم العثور على رابط فيديو مباشر صالح");
                        }
                        return;
                    }
                    final String result = media;
                    final String audioResult = isHttp(audio) ? audio : "";
                    MAIN.post(() -> callback.onSuccess(result, audioResult, platform));
                } catch (Exception e) {
                    if ("Facebook".equals(platform)) {
                        tryFacebookFallback(url, cookies, callback, 0);
                    } else if ("TikTok".equals(platform)) {
                        tryTikTokApiFallback(url, url, callback, "تعذر تحليل صفحة TikTok");
                    } else {
                        error(callback, "تعذر تحليل بيانات الفيديو");
                    }
                }
            }
        });
    }

    // Public-video fallback for TikTok short links and pages whose hydration JSON
    // no longer matches the generic HTML parser. It only asks for public media.
    private static void tryTikTokApiFallback(String originalUrl, String resolvedUrl,
                                             ExtractorCallback callback, String firstFailure) {
        Request request;
        try {
            FormBody body = new FormBody.Builder()
                    .add("url", resolvedUrl == null || resolvedUrl.isEmpty() ? originalUrl : resolvedUrl)
                    .add("hd", "1")
                    .build();
            request = new Request.Builder().url("https://www.tikwm.com/api/")
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("Referer", "https://www.tikwm.com/")
                    .post(body).build();
        } catch (Exception ex) {
            error(callback, firstFailure + "؛ تعذر تجهيز المصدر البديل");
            return;
        }
        CLIENT.newCall(request).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                error(callback, firstFailure + "؛ تعذر مصدر TikTok البديل: "
                        + (e.getMessage() == null ? "network-error" : e.getMessage()));
            }
            @Override public void onResponse(Call call, Response response) {
                try (Response closeable = response) {
                    if (!closeable.isSuccessful() || closeable.body() == null) {
                        error(callback, firstFailure + "؛ مصدر TikTok البديل أعاد HTTP "
                                + closeable.code());
                        return;
                    }
                    JSONObject root = new JSONObject(readBodyLimited(
                            closeable.body().byteStream(), 2 * 1024 * 1024));
                    String video = findTikTokApiVideo(root);
                    if (!isHttp(video)) {
                        error(callback, firstFailure
                                + "؛ المصدر البديل لم يرجع فيديو عامًا صالحًا. قد يكون الرابط خاصًا أو محذوفًا.");
                        return;
                    }
                    final String result = video;
                    MAIN.post(() -> callback.onSuccess(result, "", "TikTok"));
                } catch (Exception ex) {
                    error(callback, firstFailure + "؛ تعذر تحليل استجابة TikTok البديلة: "
                            + ex.getClass().getSimpleName());
                }
            }
        });
    }

    private static String findTikTokApiVideo(JSONObject root) {
        JSONObject data = root.optJSONObject("data");
        if (data == null) return "";
        String[] preferred = {"hdplay", "play", "wmplay", "play_url", "playUrl",
                "download", "download_url", "url"};
        for (String key : preferred) {
            String candidate = clean(data.optString(key, ""));
            if (isHttp(candidate) && !candidate.toLowerCase(Locale.ROOT).contains("music")) {
                return candidate;
            }
        }
        java.util.ArrayList<String> candidates = new java.util.ArrayList<>();
        collectTikTokApiVideos(data, candidates);
        return candidates.isEmpty() ? "" : candidates.get(0);
    }

    private static void collectTikTokApiVideos(Object value, java.util.List<String> out) {
        if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            java.util.Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                Object child = object.opt(key);
                if (child instanceof String && (key.toLowerCase(Locale.ROOT).contains("play")
                        || key.toLowerCase(Locale.ROOT).contains("video"))) {
                    String candidate = clean((String) child);
                    if (isHttp(candidate) && !candidate.toLowerCase(Locale.ROOT).contains("music")
                            && !out.contains(candidate)) out.add(candidate);
                } else {
                    collectTikTokApiVideos(child, out);
                }
            }
        } else if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int i = 0; i < array.length(); i++) collectTikTokApiVideos(array.opt(i), out);
        }
    }

    private static void extractXFromSyndication(String postUrl, ExtractorCallback callback) {
        final String postId;
        try {
            Matcher idMatcher = Pattern.compile("/status/(\\d+)").matcher(Uri.parse(postUrl).getPath());
            if (!idMatcher.find()) {
                error(callback, "رابط منشور X لا يحتوي على رقم منشور صالح");
                return;
            }
            postId = idMatcher.group(1);
        } catch (Exception ex) {
            error(callback, "تعذر قراءة رقم منشور X");
            return;
        }
        final String token = xSyndicationToken(postId);
        final String endpoint = "https://cdn.syndication.twimg.com/tweet-result?id="
                + postId + "&token=" + Uri.encode(token);
        Request request = new Request.Builder().url(endpoint)
                .header("User-Agent", "Googlebot")
                .header("Accept", "application/json,text/plain,*/*")
                .header("Referer", "https://platform.twitter.com/")
                .get().build();
        CLIENT.newCall(request).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                error(callback, "تعذر الاتصال بمصدر بيانات X العام: "
                        + (e.getMessage() == null ? "network-error" : e.getMessage()));
            }
            @Override public void onResponse(Call call, Response response) {
                try (Response closeable = response) {
                    if (!closeable.isSuccessful() || closeable.body() == null) {
                        tryXSyndicationFallback(postId, callback, "مصدر بيانات X أعاد HTTP " + closeable.code());
                        return;
                    }
                    String jsonText = readBodyLimited(closeable.body().byteStream(), 2 * 1024 * 1024);
                    JSONObject root = new JSONObject(jsonText);
                    String videoUrl = bestXSyndicationVideo(root);
                    if (!isHttp(videoUrl) || !isXMediaHost(videoUrl)) {
                        tryXSyndicationFallback(postId, callback, "بيانات X لم تتضمن رابط فيديو مباشرًا");
                        return;
                    }
                    final String result = videoUrl;
                    MAIN.post(() -> callback.onSuccess(result, "", "X"));
                } catch (Exception ex) {
                    error(callback, "تعذر تحليل بيانات فيديو X العامة: "
                            + ex.getClass().getSimpleName());
                }
            }
        });
    }


    // Public mirror fallback for cases where X syndication returns 403/429.
    // Protected posts still require legitimate viewer access.
    private static void tryXSyndicationFallback(String postId, ExtractorCallback callback, String firstFailure) {
        String endpoint = "https://api.fxtwitter.com/status/" + postId;
        Request request = new Request.Builder().url(endpoint)
                .header("User-Agent", DESKTOP_UA)
                .header("Accept", "application/json")
                .header("Referer", "https://x.com/")
                .get().build();
        CLIENT.newCall(request).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                error(callback, firstFailure + "؛ وتعذر المصدر البديل: "
                        + (e.getMessage() == null ? "network-error" : e.getMessage()));
            }
            @Override public void onResponse(Call call, Response response) {
                try (Response closeable = response) {
                    if (!closeable.isSuccessful() || closeable.body() == null) {
                        error(callback, firstFailure + "؛ المصدر البديل أعاد HTTP " + closeable.code()
                                + ". قد يكون المنشور خاصًا أو محجوبًا أو انتهت صلاحيته.");
                        return;
                    }
                    JSONObject root = new JSONObject(readBodyLimited(closeable.body().byteStream(), 2 * 1024 * 1024));
                    String video = findXVideoUrl(root);
                    if (!isHttp(video) || !isXMediaHost(video)) {
                        error(callback, firstFailure + "؛ لم يرجع المصدر البديل فيديو عامًا صالحًا.");
                        return;
                    }
                    final String result = video;
                    MAIN.post(() -> callback.onSuccess(result, "", "X"));
                } catch (Exception ex) {
                    error(callback, firstFailure + "؛ تعذر تحليل استجابة المصدر البديل.");
                }
            }
        });
    }

    private static String findXVideoUrl(Object value) {
        java.util.ArrayList<String> candidates = new java.util.ArrayList<>();
        collectXVideoUrls(value, candidates);
        if (candidates.isEmpty()) return "";
        candidates.sort((a, b) -> Long.compare(xUrlBitrate(b), xUrlBitrate(a)));
        return candidates.get(0);
    }

    private static void collectXVideoUrls(Object value, java.util.List<String> out) {
        if (value instanceof JSONObject) {
            JSONObject object = (JSONObject) value;
            java.util.Iterator<String> keys = object.keys();
            while (keys.hasNext()) collectXVideoUrls(object.opt(keys.next()), out);
        } else if (value instanceof JSONArray) {
            JSONArray array = (JSONArray) value;
            for (int i = 0; i < array.length(); i++) collectXVideoUrls(array.opt(i), out);
        } else if (value instanceof String) {
            String candidate = clean((String) value);
            if (isHttp(candidate) && isXMediaHost(candidate)
                    && candidate.toLowerCase(Locale.ROOT).contains(".mp4")
                    && !out.contains(candidate)) out.add(candidate);
        }
    }

    private static long xUrlBitrate(String url) {
        Matcher matcher = Pattern.compile("(?:bitrate|br)[=/_-](\\d+)", Pattern.CASE_INSENSITIVE).matcher(url);
        return matcher.find() ? Long.parseLong(matcher.group(1)) : 0L;
    }

    private static String xSyndicationToken(String postId) {
        // Mirrors X's embed token formula: ((Number(id) / 1e15) * Math.PI).toString(36),
        // with zeroes and the radix point removed.
        double value = (Double.parseDouble(postId) / 1.0e15d) * Math.PI;
        BigDecimal number = BigDecimal.valueOf(value).stripTrailingZeros();
        BigDecimal integerPart = number.setScale(0, RoundingMode.DOWN);
        StringBuilder token = new StringBuilder(integerPart.toBigInteger().toString(36));
        BigDecimal fraction = number.subtract(integerPart).abs();
        if (fraction.signum() != 0) {
            token.append('.');
            for (int i = 0; i < 24 && fraction.signum() != 0; i++) {
                fraction = fraction.multiply(BigDecimal.valueOf(36));
                int digit = fraction.intValue();
                token.append(Character.forDigit(digit, 36));
                fraction = fraction.subtract(BigDecimal.valueOf(digit));
            }
        }
        return token.toString().replace("0", "").replace(".", "");
    }

    private static String bestXSyndicationVideo(JSONObject root) {
        String bestUrl = null;
        long bestBitrate = Long.MIN_VALUE;
        JSONArray mediaLists = new JSONArray();
        JSONArray direct = root.optJSONArray("mediaDetails");
        if (direct != null) mediaLists.put(direct);
        JSONObject quoted = root.optJSONObject("quoted_tweet");
        if (quoted != null && quoted.optJSONArray("mediaDetails") != null) {
            mediaLists.put(quoted.optJSONArray("mediaDetails"));
        }
        for (int listIndex = 0; listIndex < mediaLists.length(); listIndex++) {
            JSONArray media = mediaLists.optJSONArray(listIndex);
            if (media == null) continue;
            for (int i = 0; i < media.length(); i++) {
                JSONObject item = media.optJSONObject(i);
                JSONObject videoInfo = item == null ? null : item.optJSONObject("video_info");
                JSONArray variants = videoInfo == null ? null : videoInfo.optJSONArray("variants");
                if (variants == null) continue;
                for (int j = 0; j < variants.length(); j++) {
                    JSONObject variant = variants.optJSONObject(j);
                    if (variant == null) continue;
                    String type = variant.optString("content_type", "").toLowerCase(Locale.ROOT);
                    String candidate = clean(variant.optString("url", ""));
                    if (!"video/mp4".equals(type) || !isHttp(candidate)
                            || !isXMediaHost(candidate)) continue;
                    long bitrate = variant.optLong("bitrate", 0L);
                    if (bitrate > bestBitrate) {
                        bestBitrate = bitrate;
                        bestUrl = candidate;
                    }
                }
            }
        }
        return bestUrl;
    }

    private static boolean isXMediaHost(String value) {
        try {
            String host = Uri.parse(value).getHost();
            return host != null && (host.equalsIgnoreCase("video.twimg.com")
                    || host.toLowerCase(Locale.ROOT).endsWith(".video.twimg.com"));
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * Facebook share/r links often return a shell/login-oriented desktop page
     * instead of the Reel payload. Retry the same share token through the
     * mobile and mbasic hosts, preserving the caller's WebView cookies.
     * These are ordinary public-page requests; no login or DRM is bypassed.
     */
    private static void tryFacebookFallback(String originalUrl, String cookies,
                                            ExtractorCallback callback, int attempt) {
        // The lightweight hosts frequently return HTTP 400 for short share URLs.
        // Try the public video embed endpoint as a third ordinary public-page route.
        // This does not bypass login, permissions, or DRM; it only asks Facebook's
        // own embed page to resolve the same URL before browser capture is needed.
        final String[] hosts = {"m.facebook.com", "mbasic.facebook.com", "facebook-video-embed"};
        tryFacebookFallbackAttempt(originalUrl, cookies, callback, attempt, "", hosts);
    }

    private static void tryFacebookFallbackAttempt(String originalUrl, String cookies,
                                                    ExtractorCallback callback, int attempt,
                                                    String diagnostics, String[] hosts) {
        if (attempt >= hosts.length) {
            error(callback, "تعذر استخراج فيديو Facebook من صفحة المشاركة أو صفحة التضمين." + diagnostics);
            return;
        }
        final String fallbackUrl;
        final String fallbackLabel = hosts[attempt];
        final String fallbackAgent = "facebook-video-embed".equals(fallbackLabel)
                ? DESKTOP_UA : MOBILE_UA;
        try {
            if ("facebook-video-embed".equals(fallbackLabel)) {
                fallbackUrl = Uri.parse("https://www.facebook.com/plugins/video.php")
                        .buildUpon()
                        .appendQueryParameter("href", originalUrl)
                        .appendQueryParameter("show_text", "0")
                        .build().toString();
            } else {
                fallbackUrl = Uri.parse(originalUrl).buildUpon()
                        .authority(fallbackLabel).build().toString();
            }
        } catch (Exception ex) {
            error(callback, "تعذر تجهيز رابط Facebook البديل");
            return;
        }
        Request.Builder builder = new Request.Builder().url(fallbackUrl)
                .header("User-Agent", fallbackAgent)
                .header("Referer", originalUrl)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.8")
                .get();
        if (cookies != null && !cookies.trim().isEmpty()) builder.header("Cookie", cookies);
        CLIENT.newCall(builder.build()).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                String detail = " | " + hosts[attempt] + ": network-error";
                tryFacebookFallbackAttempt(originalUrl, cookies, callback, attempt + 1,
                        diagnostics + detail, hosts);
            }

            @Override public void onResponse(Call call, Response response) {
                try (Response closeable = response) {
                    String type = closeable.header("Content-Type", "").toLowerCase(Locale.ROOT);
                    String resolvedUrl = closeable.request().url().toString();
                    if (!closeable.isSuccessful() || closeable.body() == null) {
                        String detail = " | " + hosts[attempt] + ": HTTP " + closeable.code()
                                + ", type=" + safeContentType(type);
                        tryFacebookFallbackAttempt(originalUrl, cookies, callback, attempt + 1,
                                diagnostics + detail, hosts);
                        return;
                    }
                    if (type.startsWith("video/") || type.contains("mpegurl")
                            || type.contains("dash+xml") || type.contains("vnd.apple.mpegurl")) {
                        MAIN.post(() -> callback.onSuccess(resolvedUrl, "", "Facebook"));
                        return;
                    }
                    boolean pageLike = type.isEmpty() || type.contains("text/html")
                            || type.contains("application/xhtml") || type.contains("application/json")
                            || type.contains("text/plain") || type.contains("javascript");
                    if (!pageLike) {
                        String detail = " | " + hosts[attempt] + ": HTTP " + closeable.code()
                                + ", type=" + safeContentType(type);
                        tryFacebookFallbackAttempt(originalUrl, cookies, callback, attempt + 1,
                                diagnostics + detail, hosts);
                        return;
                    }
                    String html = readBodyLimited(closeable.body().byteStream(), 4 * 1024 * 1024);
                    String media = clean(findBestMedia(html, "Facebook", resolvedUrl));
                    String audio = clean(findBestAudio(html));
                    if (!isHttp(media)) {
                        String lower = html.toLowerCase(Locale.ROOT);
                        String hint = lower.contains("login_form") || lower.contains("login.php")
                                || lower.contains("checkpoint") ? "login-or-checkpoint"
                                : (lower.contains("video_url") || lower.contains("playable_url")
                                || lower.contains("browser_native") ? "video-data-present-unparsed"
                                : "no-video-metadata");
                        String detail = " | " + hosts[attempt] + ": HTTP " + closeable.code()
                                + ", type=" + safeContentType(type) + ", chars=" + html.length()
                                + ", hint=" + hint + ", cookies="
                                + (cookies != null && !cookies.trim().isEmpty());
                        tryFacebookFallbackAttempt(originalUrl, cookies, callback, attempt + 1,
                                diagnostics + detail, hosts);
                        return;
                    }
                    final String result = media;
                    final String audioResult = isHttp(audio) ? audio : "";
                    MAIN.post(() -> callback.onSuccess(result, audioResult, "Facebook"));
                } catch (Exception ex) {
                    String detail = " | " + hosts[attempt] + ": parser-error="
                            + ex.getClass().getSimpleName();
                    tryFacebookFallbackAttempt(originalUrl, cookies, callback, attempt + 1,
                            diagnostics + detail, hosts);
                }
            }
        });
    }

    private static String safeContentType(String value) {
        if (value == null || value.isEmpty()) return "unknown";
        int semicolon = value.indexOf(';');
        String type = semicolon >= 0 ? value.substring(0, semicolon) : value;
        return type.replaceAll("[^A-Za-z0-9_./+-]", "").toLowerCase(Locale.ROOT);
    }

    private static String platformFor(String value) {
        try {
            String host = Uri.parse(value).getHost();
            if (host == null) return null;
            host = host.toLowerCase(Locale.ROOT);
            if (host.equals("fb.watch") || host.endsWith(".fb.watch") || host.equals("facebook.com") || host.endsWith(".facebook.com")) return "Facebook";
            if (host.equals("threads.net") || host.endsWith(".threads.net") || host.equals("threads.com") || host.endsWith(".threads.com")) return "Threads";
            if (host.equals("instagram.com") || host.endsWith(".instagram.com")) return "Instagram";
            if (host.equals("tiktok.com") || host.endsWith(".tiktok.com")) return "TikTok";
            if (host.equals("x.com") || host.endsWith(".x.com") || host.equals("twitter.com") || host.endsWith(".twitter.com")) return "X";
            if (host.equals("youtu.be") || host.equals("youtube.com") || host.endsWith(".youtube.com")) return "YouTube";
            if (host.equals("vimeo.com") || host.endsWith(".vimeo.com")) return "Vimeo";
            if (host.equals("dailymotion.com") || host.endsWith(".dailymotion.com")
                    || host.equals("dai.ly")) return "Dailymotion";
            if (host.equals("reddit.com") || host.endsWith(".reddit.com")
                    || host.equals("redd.it")) return "Reddit";
            if (host.equals("twitch.tv") || host.endsWith(".twitch.tv")) return "Twitch";
            if (host.equals("pinterest.com") || host.endsWith(".pinterest.com")
                    || host.equals("pin.it")) return "Pinterest";
            if (host.equals("snapchat.com") || host.endsWith(".snapchat.com")) return "Snapchat";
            if (host.equals("soundcloud.com") || host.endsWith(".soundcloud.com")) return "SoundCloud";
        } catch (Exception ignored) {}
        return "Web";
    }

    public static String requestUserAgent(String platform) {
        return "TikTok".equals(platform) ? MOBILE_UA : DESKTOP_UA;
    }

    /**
     * Compare social-page metadata and embedded JSON together. Previously any
     * metadata URL won immediately, even when the page also exposed a better
     * quality-specific playback URL in its JSON payload.
     */
    private static String findBestMedia(String html, String platform, String pageUrl) {
        String bestValue = null;
        int bestScore = Integer.MIN_VALUE;

        Matcher tags = META_TAG.matcher(html);
        while (tags.find()) {
            String tag = tags.group();
            Matcher p = PROP.matcher(tag), c = CONTENT.matcher(tag);
            if (!p.find() || !c.find()) continue;
            String key = p.group(1).toLowerCase(Locale.ROOT);
            int score;
            if (key.equals("og:video:secure_url")) score = 50;
            else if (key.equals("og:video:url") || key.equals("og:video")) score = 45;
            else if (key.equals("twitter:player:stream")) score = 40;
            else continue;

            String value = clean(c.group(1));
            if (!isHttp(value) || isPreviewUrl(value)) continue;
            score += mediaFormatBonus(value);
            if (score > bestScore) {
                bestScore = score;
                bestValue = value;
            }
        }

        Matcher json = JSON_VIDEO.matcher(html);
        while (json.find()) {
            String key = json.group(1).toLowerCase(Locale.ROOT);
            if ("TikTok".equals(platform) && !(key.equals("playaddr")
                    || key.equals("play_addr") || key.equals("downloadaddr"))) continue;
            String value = clean(json.group(2));
            if (!isHttp(value) || isPreviewUrl(value)) continue;

            int score;
            if (key.contains("quality_hd") || key.contains("native_hd")) score = 60;
            else if (key.equals("playaddr") || key.equals("play_addr")) score = 50;
            else if (key.equals("playbackurl") || key.equals("hlsurl")
                    || key.equals("manifesturl")) score = 45;
            else if (key.equals("playable_url")) score = 40;
            else if (key.equals("video_url") || key.equals("video_url_https")) score = 30;
            else if (key.equals("downloadaddr")) score = 20;
            else continue;
            score += mediaFormatBonus(value);
            if (score > bestScore) {
                bestScore = score;
                bestValue = value;
            }
        }
        // Threads server-rendered post payloads keep video URLs inside video_versions objects.
        // Parse only that named media field; do not select arbitrary CDN URLs from the page.
        if (bestValue == null && "Threads".equals(platform)) {
            Matcher versions = THREADS_VIDEO_VERSION.matcher(html);
            while (versions.find()) {
                String candidate = clean(versions.group(1));
                if (isHttp(candidate) && !isPreviewUrl(candidate)) {
                    bestValue = candidate;
                    break;
                }
            }
        }
        // Some sites expose only HTML5 video/source tags or schema.org JSON-LD.
        // Use these only after platform-specific metadata/JSON candidates.
        if (bestValue == null) {
            bestValue = findHtml5OrJsonLdMedia(html, pageUrl);
        }
        if (bestValue == null && "Threads".equals(platform)) {
            Matcher versions = THREADS_VIDEO_VERSION.matcher(html);
            while (versions.find()) {
                String candidate = clean(versions.group(1));
                if (isHttp(candidate) && !isPreviewUrl(candidate)) return candidate;
            }
        }
        return bestValue;
    }

    private static String findHtml5OrJsonLdMedia(String html, String pageUrl) {
        Matcher jsonLd = JSON_LD_CONTENT_URL.matcher(html);
        while (jsonLd.find()) {
            String candidate = resolveMediaUrl(clean(jsonLd.group(1)), pageUrl);
            if (isHttp(candidate) && !isPreviewUrl(candidate)) return candidate;
        }
        Matcher htmlSource = HTML_VIDEO_SOURCE.matcher(html);
        while (htmlSource.find()) {
            String candidate = resolveMediaUrl(clean(htmlSource.group(1)), pageUrl);
            if (isHttp(candidate) && !isPreviewUrl(candidate)) return candidate;
        }
        return null;
    }

    private static String resolveMediaUrl(String candidate, String pageUrl) {
        if (candidate == null || candidate.isEmpty()) return null;
        if (isHttp(candidate)) return candidate;
        try {
            return new java.net.URI(pageUrl).resolve(candidate).toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    /** Find an explicitly named audio rendition in embedded page data. */
    private static String findBestAudio(String html) {
        Matcher matcher = JSON_AUDIO.matcher(html);
        while (matcher.find()) {
            String candidate = clean(matcher.group(1));
            if (!isHttp(candidate) || isPreviewUrl(candidate)) continue;
            return candidate;
        }
        return null;
    }

    private static int mediaFormatBonus(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.contains(".m3u8") || lower.contains(".mpd")) return 8;
        if (lower.contains(".mp4") || lower.contains(".webm")) return 5;
        return 0;
    }

    private static boolean isPreviewUrl(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.contains("thumbnail") || lower.contains("preview")
                || lower.contains("cover")
                || lower.matches(".*\\\\.(jpg|jpeg|png|webp)([?#].*)?$");
    }

    private static String findMeta(String html) {
        Matcher tags = META_TAG.matcher(html);
        String bestValue = null;
        int bestScore = Integer.MIN_VALUE;
        while (tags.find()) {
            String tag = tags.group();
            Matcher p = PROP.matcher(tag), c = CONTENT.matcher(tag);
            if (!p.find() || !c.find()) continue;
            String key = p.group(1).toLowerCase(Locale.ROOT);
            int score;
            if (key.equals("og:video:secure_url")) score = 50;
            else if (key.equals("og:video:url") || key.equals("og:video")) score = 45;
            else if (key.equals("twitter:player:stream")) score = 40;
            else continue;

            String value = clean(c.group(1));
            if (!isHttp(value)) continue;
            String lower = value.toLowerCase(Locale.ROOT);
            if (lower.contains("thumbnail") || lower.contains("preview")
                    || lower.contains("cover") || lower.matches(".*\\.(jpg|jpeg|png|webp)([?#].*)?$")) {
                continue;
            }
            if (lower.contains(".m3u8") || lower.contains(".mpd")) score += 8;
            else if (lower.contains(".mp4") || lower.contains(".webm")) score += 5;
            if (score > bestScore) {
                bestScore = score;
                bestValue = value;
            }
        }
        return bestValue;
    }

    private static String findJson(String html, String platform) {
        Matcher m = JSON_VIDEO.matcher(html);
        String bestValue = null;
        int bestScore = Integer.MIN_VALUE;
        while (m.find()) {
            String key = m.group(1);
            String lowerKey = key.toLowerCase(Locale.ROOT);
            if ("TikTok".equals(platform) && !(lowerKey.equals("playaddr")
                    || lowerKey.equals("play_addr") || lowerKey.equals("downloadaddr"))) continue;
            String value = clean(m.group(2));
            if (!isHttp(value)) continue;

            String lowerValue = value.toLowerCase(Locale.ROOT);
            boolean mediaLike = lowerValue.contains(".mp4") || lowerValue.contains(".m3u8")
                    || lowerValue.contains(".mpd") || lowerValue.contains(".webm")
                    || lowerKey.contains("playable") || lowerKey.contains("playaddr")
                    || lowerKey.equals("downloadaddr") || lowerKey.equals("video_url")
                    || lowerKey.equals("video_url_https") || lowerKey.equals("playbackurl")
                    || lowerKey.equals("hlsurl") || lowerKey.equals("manifesturl");
            if (!mediaLike) continue;

            // Prefer explicitly high-quality/playback fields over generic or download fallbacks.
            int score = 0;
            if (lowerKey.contains("quality_hd") || lowerKey.contains("native_hd")) score += 60;
            else if (lowerKey.equals("playaddr") || lowerKey.equals("play_addr")) score += 50;
            else if (lowerKey.equals("playbackurl") || lowerKey.equals("hlsurl")
                    || lowerKey.equals("manifesturl")) score += 45;
            else if (lowerKey.equals("playable_url")) score += 40;
            else if (lowerKey.equals("video_url") || lowerKey.equals("video_url_https")) score += 30;
            else if (lowerKey.equals("downloadaddr")) score += 20;
            if (lowerValue.contains(".m3u8") || lowerValue.contains(".mpd")) score += 8;
            else if (lowerValue.contains(".mp4") || lowerValue.contains(".webm")) score += 5;
            if (lowerValue.contains("preview") || lowerValue.contains("thumbnail")
                    || lowerValue.contains("cover")) score -= 100;
            if (score > bestScore) {
                bestScore = score;
                bestValue = value;
            }
        }
        return bestValue;
    }

    private static String findMp4(String html) {
        Matcher m = MP4.matcher(html);
        return m.find() ? clean(m.group()) : null;
    }

    private static String readBodyLimited(java.io.InputStream input, int maxBytes)
            throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int total = 0;
        int count;
        while (total < maxBytes
                && (count = input.read(buffer, 0, Math.min(buffer.length, maxBytes - total))) != -1) {
            out.write(buffer, 0, count);
            total += count;
        }
        return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String clean(String value) {
        if (value == null) return null;
        return value.trim().replace("\\/", "/").replace("\\u002F", "/")
                .replace("\\u0026", "&").replace("\\u003D", "=")
                .replace("&amp;", "&");
    }

    private static boolean isDirectVideoUrl(String value) {
        if (value == null) return false;
        String path;
        try {
            path = Uri.parse(value).getPath();
        } catch (Exception ignored) {
            return false;
        }
        if (path == null) return false;
        String lower = path.toLowerCase(Locale.ROOT);
        return lower.endsWith(".mp4") || lower.endsWith(".m4v")
                || lower.endsWith(".webm") || lower.endsWith(".mov")
                || lower.endsWith(".mkv") || lower.endsWith(".m3u8")
                || lower.endsWith(".mpd") || lower.endsWith(".ism")
                || lower.endsWith(".isml");
    }

    private static boolean isHttp(String value) {
        if (value == null || value.isEmpty()) return false;
        try {
            Uri u = Uri.parse(value);
            String scheme = u.getScheme();
            return u.getHost() != null && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        } catch (Exception ignored) { return false; }
    }

    private static void error(ExtractorCallback callback, String message) {
        MAIN.post(() -> callback.onError(message));
    }
}
