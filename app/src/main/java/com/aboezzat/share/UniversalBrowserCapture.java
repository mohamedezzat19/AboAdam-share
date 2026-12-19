package com.aboezzat.share;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * WebView-session media capture modeled on Receiver's working browser fallback.
 * Cookies and request context stay in memory and are never written to diagnostics.
 */
final class UniversalBrowserCapture {
    interface Callback {
        void onProgress(int attempt, int total, String label);
        void onCaptured(List<String> videoUrls, List<Map<String, String>> headersList,
                        List<String> audioUrls, List<Map<String, String>> audioHeadersList);
        void onFailed(String reason);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private UniversalBrowserCapture() {}

    static void show(Activity activity, String pageUrl, Callback callback) {
        if (activity == null || activity.isFinishing() || callback == null
                || pageUrl == null || pageUrl.trim().isEmpty()) return;

        final LinkedHashMap<String, Map<String, String>> candidates = new LinkedHashMap<>();
        final Set<String> checked = new HashSet<>();
        final LinkedHashMap<String, Map<String, String>> verifiedCandidates = new LinkedHashMap<>();
        final LinkedHashMap<String, Map<String, String>> verifiedAudioCandidates = new LinkedHashMap<>();
        final AtomicBoolean finishScheduled = new AtomicBoolean(false);
        final Object lock = new Object();
        final AtomicBoolean validating = new AtomicBoolean(false);
        final AtomicBoolean finished = new AtomicBoolean(false);
        final String fallbackAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
        final WebView webView = new WebView(activity);
        final android.view.ViewGroup decor = (android.view.ViewGroup) activity.getWindow().getDecorView();

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setLoadsImagesAutomatically(true);
        settings.setUserAgentString(fallbackAgent);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        // Keep a full browser viewport for page's responsive player, but make
        // the WebView completely transparent and non-interactive to the user.
        webView.setAlpha(0f);
        webView.setClickable(false);
        webView.setFocusable(false);
        webView.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        decor.addView(webView, new android.view.ViewGroup.LayoutParams(-1, -1));

        final Runnable[] poll = new Runnable[1];
        final Runnable timeout = () -> {
            if (finished.compareAndSet(false, true)) {
                MAIN.removeCallbacks(poll[0]);
                cleanupHiddenWebView(decor, webView);
                DownloadDiagnostics.recordExtraction(activity, pageUrl,
                        "فشلت المحاولة الأولى: الالتقاط المخفي لم يعثر على مسار فيديو صالح خلال المهلة.");
                callback.onFailed("انتهت مهلة الالتقاط المخفي دون العثور على مسار فيديو صالح من جلسة المتصفح المخفي");
            }
        };

        final Runnable validate = () -> {
            if (finished.get() || !validating.compareAndSet(false, true)) return;
            final ArrayList<Map.Entry<String, Map<String, String>>> snapshot = new ArrayList<>();
            synchronized (lock) {
                for (Map.Entry<String, Map<String, String>> entry : candidates.entrySet()) {
                    if (!checked.contains(entry.getKey())) {
                        checked.add(entry.getKey());
                        snapshot.add(new java.util.AbstractMap.SimpleImmutableEntry<>(
                                entry.getKey(), new LinkedHashMap<>(entry.getValue())));
                    }
                }
            }
            if (snapshot.isEmpty()) {
                validating.set(false);
                MAIN.post(() -> {
                    if (!finished.get() && !activity.isFinishing()) {
                        callback.onProgress(1, 3, "الطريقة 1 من 3: تحليل صفحة المصدر في المتصفح المخفي");
                    }
                });
                return;
            }
            MAIN.post(() -> {
                if (!finished.get() && !activity.isFinishing()) {
                    callback.onProgress(1, 3, "الطريقة 1 من 3: فحص مسارات الوسائط المخفية");
                }
            });
            new Thread(() -> {
                final LinkedHashMap<String, Map<String, String>> newlyVerified = new LinkedHashMap<>();
                final LinkedHashMap<String, Map<String, String>> newlyVerifiedAudio = new LinkedHashMap<>();
                for (Map.Entry<String, Map<String, String>> entry : snapshot) {
                    Map<String, String> headers = new LinkedHashMap<>(entry.getValue());
                    if (header(headers, "user-agent") == null) headers.put("User-Agent", fallbackAgent);
                    if (header(headers, "referer") == null) headers.put("Referer", pageUrl);
                    String cookie = CookieManager.getInstance().getCookie(entry.getKey());
                    if (cookie == null || cookie.isEmpty()) {
                        try {
                            String sourceHost = Uri.parse(pageUrl).getHost();
                            if (sourceHost != null) cookie = CookieManager.getInstance()
                                    .getCookie("https://" + sourceHost + "/");
                        } catch (Exception ignored) { }
                    }
                    if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);
                    if (header(headers, "origin") == null) {
                        try {
                            Uri source = Uri.parse(pageUrl);
                            headers.put("Origin", source.getScheme() + "://" + source.getHost());
                        } catch (Exception ignored) { }
                    }
                    String mediaType = verifyMediaType(entry.getKey(), headers);
                    if ("audio".equals(mediaType)) newlyVerifiedAudio.put(entry.getKey(), headers);
                    else if ("video".equals(mediaType)) newlyVerified.put(entry.getKey(), headers);
                }
                MAIN.post(() -> {
                    validating.set(false);
                    if (finished.get() || activity.isFinishing()) return;
                    synchronized (lock) {
                        for (Map.Entry<String, Map<String, String>> entry : newlyVerified.entrySet()) {
                            if (verifiedCandidates.size() < 32 && !verifiedCandidates.containsKey(entry.getKey()))
                                verifiedCandidates.put(entry.getKey(), new LinkedHashMap<>(entry.getValue()));
                        }
                        for (Map.Entry<String, Map<String, String>> entry : newlyVerifiedAudio.entrySet()) {
                            if (verifiedAudioCandidates.size() < 24 && !verifiedAudioCandidates.containsKey(entry.getKey()))
                                verifiedAudioCandidates.put(entry.getKey(), new LinkedHashMap<>(entry.getValue()));
                        }
                    }
                    // Keep the hidden session alive briefly after the first valid stream
                    // so additional renditions can be requested and captured.
                    if ((!verifiedCandidates.isEmpty() || !verifiedAudioCandidates.isEmpty())
                            && finishScheduled.compareAndSet(false, true)) {
                        MAIN.postDelayed(() -> {
                            if (!finished.compareAndSet(false, true) || activity.isFinishing()) return;
                            MAIN.removeCallbacks(poll[0]);
                            MAIN.removeCallbacks(timeout);
                            ArrayList<String> urls = new ArrayList<>();
                            ArrayList<Map<String, String>> capturedHeaders = new ArrayList<>();
                            ArrayList<String> audioUrls = new ArrayList<>();
                            ArrayList<Map<String, String>> audioHeaders = new ArrayList<>();
                            synchronized (lock) {
                                for (Map.Entry<String, Map<String, String>> entry : verifiedCandidates.entrySet()) {
                                    urls.add(entry.getKey());
                                    capturedHeaders.add(new LinkedHashMap<>(entry.getValue()));
                                }
                                for (Map.Entry<String, Map<String, String>> entry : verifiedAudioCandidates.entrySet()) {
                                    audioUrls.add(entry.getKey());
                                    audioHeaders.add(new LinkedHashMap<>(entry.getValue()));
                                }
                            }
                            cleanupHiddenWebView(decor, webView);
                            callback.onCaptured(urls, capturedHeaders, audioUrls, audioHeaders);
                        }, 4500L);
                    }
                });
            }, "AboAdam-Universal-Hidden-Capture").start();
        };

        poll[0] = new Runnable() {
            @Override public void run() {
                if (finished.get() || activity.isFinishing()) return;
                // The platform often inserts its player after the initial page-finished event.
                // Re-run muted autoplay and bring the player into the viewport on every poll.
                webView.evaluateJavascript("(function(){try{var vs=document.querySelectorAll('video');vs.forEach(function(v){v.muted=true;v.playsInline=true;v.scrollIntoView({block:'center',inline:'nearest'});var p=v.play();if(p&&p.catch)p.catch(function(){});});}catch(e){}})();", null);
                validate.run();
                MAIN.postDelayed(this, 1800L);
            }
        };

        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                // Ask the page's own player to start without exposing a browser UI.
                view.evaluateJavascript("(function(){try{document.querySelectorAll('video').forEach(function(v){v.muted=true;var p=v.play();if(p&&p.catch)p.catch(function(){});});}catch(e){}})();", null);
                MAIN.postDelayed(poll[0], 1200L);
            }

            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(
                    WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return super.shouldInterceptRequest(view, request);
                String candidate = request.getUrl().toString();
                if (isVideoCandidate(candidate) || isAudioCandidate(candidate)) {
                    LinkedHashMap<String, String> headers = new LinkedHashMap<>();
                    Map<String, String> source = request.getRequestHeaders();
                    if (source != null) {
                        for (Map.Entry<String, String> entry : source.entrySet()) {
                            String key = entry.getKey(), value = entry.getValue();
                            if (key == null || value == null || value.length() > 8192
                                    || value.contains("\\r") || value.contains("\\n")) continue;
                            String lower = key.toLowerCase(Locale.ROOT);
                            if ("user-agent".equals(lower) || "referer".equals(lower)
                                    || "cookie".equals(lower) || "accept".equals(lower)
                                    || "accept-language".equals(lower) || "origin".equals(lower)) {
                                headers.put(key, value);
                            }
                        }
                    }
                    if (header(headers, "user-agent") == null) headers.put("User-Agent", fallbackAgent);
                    if (header(headers, "referer") == null) headers.put("Referer", pageUrl);
                    if (header(headers, "origin") == null) {
                        try { Uri sourceUri = Uri.parse(pageUrl); headers.put("Origin", sourceUri.getScheme() + "://" + sourceUri.getHost()); }
                        catch (Exception ignored) { }
                    }
                    String cookie = CookieManager.getInstance().getCookie(candidate);
                    if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);
                    synchronized (lock) {
                        if (candidates.size() < 48 && !candidates.containsKey(candidate)) {
                            candidates.put(candidate, headers);
                        }
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }
        });

        MAIN.postDelayed(timeout, 30000L);
        webView.loadUrl(pageUrl);
    }

    private static void cleanupHiddenWebView(android.view.ViewGroup parent, WebView webView) {
        MAIN.post(() -> {
            try {
                webView.stopLoading();
                webView.loadUrl("about:blank");
                if (webView.getParent() == parent) parent.removeView(webView);
                webView.destroy();
            } catch (Exception ignored) { }
        });
    }

    private static String verifyMediaType(String mediaUrl, Map<String, String> headers) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(mediaUrl).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(9000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Range", "bytes=0-2047");
            connection.setRequestProperty("Accept",
                    "video/*,audio/*,application/vnd.apple.mpegurl,application/dash+xml,*/*;q=0.5");
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                String key = entry.getKey(), value = entry.getValue();
                if (key == null || value == null || value.isEmpty()
                        || value.length() > 8192 || value.contains("\r") || value.contains("\n")) continue;
                String lower = key.toLowerCase(Locale.ROOT);
                if ("user-agent".equals(lower) || "referer".equals(lower)
                        || "cookie".equals(lower) || "accept-language".equals(lower)
                        || "accept".equals(lower) || "origin".equals(lower)) {
                    connection.setRequestProperty(key, value);
                }
            }
            int code = connection.getResponseCode();
            if (code != 200 && code != 206) return null;
            String type = connection.getContentType();
            if (type != null && (type.toLowerCase(Locale.ROOT).contains("text/html")
                    || type.toLowerCase(Locale.ROOT).contains("application/json"))) return null;
            byte[] data = new byte[2048];
            int count = 0;
            try (InputStream input = connection.getInputStream()) {
                while (count < data.length) {
                    int n = input.read(data, count, data.length - count);
                    if (n < 0) break;
                    count += n;
                }
            }
            boolean mp4 = count >= 8 && data[4] == 'f' && data[5] == 't'
                    && data[6] == 'y' && data[7] == 'p';
            String mime = type == null ? "" : type.toLowerCase(Locale.ROOT);
            String prefix = count > 0 ? new String(data, 0, count, StandardCharsets.UTF_8).trim() : "";
            boolean hls = mime.contains("mpegurl") || mime.contains("vnd.apple")
                    || prefix.startsWith("#EXTM3U");
            boolean dash = mime.contains("dash+xml") || prefix.contains("<MPD");
            if (mime.startsWith("audio/") || (isAudioCandidate(mediaUrl) && !mime.startsWith("video/")))
                return "audio";
            if (mp4 || mime.startsWith("video/") || hls || dash) return "video";
            return null;
        } catch (Exception ignored) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static boolean isAudioCandidate(String value) {
        try {
            Uri uri = Uri.parse(value);
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
            String lower = value.toLowerCase(Locale.ROOT);
            return path.endsWith(".m4a") || path.endsWith(".mp3") || path.endsWith(".aac")
                    || path.endsWith(".opus") || path.endsWith(".ogg") || path.endsWith(".oga")
                    || path.endsWith(".weba") || path.endsWith(".flac")
                    || lower.contains("mime_type=audio") || lower.contains("mime=audio")
                    || lower.contains("format=mp3") || lower.contains("contenttype=audio");
        } catch (Exception ignored) { return false; }
    }

    private static boolean isVideoCandidate(String value) {
        try {
            Uri uri = Uri.parse(value);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
            String lower = value.toLowerCase(Locale.ROOT);
            boolean mediaHost = host.contains("cdn") || host.contains("video")
                    || host.contains("media") || host.contains("stream")
                    || host.contains("fbcdn") || host.contains("cdninstagram")
                    || host.contains("googlevideo") || host.contains("akamaized")
                    || host.contains("cloudfront") || host.contains("byteoversea")
                    || host.contains("ibytedtos") || host.contains("tiktokv");
            boolean mediaPath = path.endsWith(".mp4") || path.endsWith(".m4v")
                    || path.endsWith(".webm") || path.endsWith(".mov")
                    || path.endsWith(".m3u8") || path.endsWith(".mpd")
                    || path.contains("/video/") || path.contains("/videoplayback")
                    || path.contains("/stream/") || path.contains("/media/")
                    || path.contains("/playback/");
            boolean mediaQuery = lower.contains("mime_type=video")
                    || lower.contains("mime=video") || lower.contains("format=mp4")
                    || lower.contains("contenttype=video");
            return mediaPath || mediaQuery || (mediaHost && (path.contains("/v/")
                    || path.contains("/media") || path.contains("/play")));
        } catch (Exception ignored) { return false; }
    }

    private static String header(Map<String, String> headers, String name) {
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() != null && name.equalsIgnoreCase(entry.getKey())) return entry.getValue();
        }
        return null;
    }

    private static int dp(Activity activity, int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }
}
