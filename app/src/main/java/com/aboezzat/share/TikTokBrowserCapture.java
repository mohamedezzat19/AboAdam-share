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
final class TikTokBrowserCapture {
    interface Callback {
        void onProgress(int attempt, int total, String label);
        void onCaptured(List<String> videoUrls, List<Map<String, String>> headersList);
        void onFailed(String reason);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private TikTokBrowserCapture() {}

    static void show(Activity activity, String pageUrl, Callback callback) {
        if (activity == null || activity.isFinishing() || callback == null
                || pageUrl == null || pageUrl.trim().isEmpty()) return;

        final LinkedHashMap<String, Map<String, String>> candidates = new LinkedHashMap<>();
        final Set<String> checked = new HashSet<>();
        final LinkedHashMap<String, Map<String, String>> verifiedCandidates = new LinkedHashMap<>();
        final AtomicBoolean finishScheduled = new AtomicBoolean(false);
        final Object lock = new Object();
        final AtomicBoolean validating = new AtomicBoolean(false);
        final AtomicBoolean finished = new AtomicBoolean(false);
        final String fallbackAgent = ExtractorPreferences.userAgent(activity);
        final boolean visibleBrowser = ExtractorPreferences.isBrowserVisible(activity);
        final WebView webView = new WebView(activity);
        final android.view.ViewGroup decor = (android.view.ViewGroup) activity.getWindow().getDecorView();

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setLoadsImagesAutomatically(true);
        ExtractorPreferences.configure(activity, webView);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        // Keep a full browser viewport for TikTok's responsive player, but make
        // the WebView completely transparent and non-interactive to the user.
        webView.setAlpha(visibleBrowser ? 1f : 0f);
        webView.setClickable(visibleBrowser);
        webView.setFocusable(visibleBrowser);
        webView.setImportantForAccessibility(visibleBrowser ? android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO : android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        decor.addView(webView, new android.view.ViewGroup.LayoutParams(-1, -1));
        ExtractorPreferences.attachClose(activity, decor, webView);

        final Runnable[] poll = new Runnable[1];
        final Runnable timeout = () -> {
            if (finished.compareAndSet(false, true)) {
                MAIN.removeCallbacks(poll[0]);
                if (!visibleBrowser) cleanupHiddenWebView(decor, webView);
                DownloadDiagnostics.recordExtraction(activity, pageUrl,
                        "فشلت المحاولة الأولى: الالتقاط المخفي لم يعثر على مسار فيديو صالح خلال المهلة.");
                callback.onFailed("انتهت مهلة الالتقاط المخفي دون العثور على مسار فيديو صالح من جلسة TikTok");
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
                        callback.onProgress(1, 3, "الطريقة 1 من 3: تحليل صفحة TikTok في المتصفح المخفي");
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
                for (Map.Entry<String, Map<String, String>> entry : snapshot) {
                    Map<String, String> headers = new LinkedHashMap<>(entry.getValue());
                    if (header(headers, "user-agent") == null) headers.put("User-Agent", fallbackAgent);
                    if (header(headers, "referer") == null) headers.put("Referer", pageUrl);
                    String cookie = CookieManager.getInstance().getCookie(entry.getKey());
                    if ((cookie == null || cookie.isEmpty()) && isTikTokDomain(entry.getKey())) {
                        cookie = CookieManager.getInstance().getCookie("https://www.tiktok.com/");
                    }
                    if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);
                    if (header(headers, "origin") == null) headers.put("Origin", "https://www.tiktok.com");
                    if (verify(entry.getKey(), headers)) newlyVerified.put(entry.getKey(), headers);
                }
                MAIN.post(() -> {
                    validating.set(false);
                    if (finished.get() || activity.isFinishing()) return;
                    synchronized (lock) {
                        for (Map.Entry<String, Map<String, String>> entry : newlyVerified.entrySet()) {
                            if (verifiedCandidates.size() < 32 && !verifiedCandidates.containsKey(entry.getKey())) {
                                verifiedCandidates.put(entry.getKey(), new LinkedHashMap<>(entry.getValue()));
                            }
                        }
                    }
                    // Keep the hidden session alive briefly after the first valid stream
                    // so additional renditions can be requested and captured.
                    if (!verifiedCandidates.isEmpty() && finishScheduled.compareAndSet(false, true)) {
                        MAIN.postDelayed(() -> {
                            if (!finished.compareAndSet(false, true) || activity.isFinishing()) return;
                            MAIN.removeCallbacks(poll[0]);
                            MAIN.removeCallbacks(timeout);
                            ArrayList<String> urls = new ArrayList<>();
                            ArrayList<Map<String, String>> capturedHeaders = new ArrayList<>();
                            synchronized (lock) {
                                for (Map.Entry<String, Map<String, String>> entry : verifiedCandidates.entrySet()) {
                                    urls.add(entry.getKey());
                                    capturedHeaders.add(new LinkedHashMap<>(entry.getValue()));
                                }
                            }
                            if (!visibleBrowser) cleanupHiddenWebView(decor, webView);
                            callback.onCaptured(urls, capturedHeaders);
                        }, 4500L);
                    }
                });
            }, "AboAdam-TikTok-Hidden-Capture").start();
        };

        poll[0] = new Runnable() {
            @Override public void run() {
                if (finished.get() || activity.isFinishing()) return;
                // TikTok often inserts its player after the initial page-finished event.
                // Re-run muted autoplay and bring the player into the viewport on every poll.
                webView.evaluateJavascript("(function(){try{var p=HTMLMediaElement.prototype;if(!p.__aboSilentPlay){var original=p.play;p.play=function(){this.muted=true;this.volume=0;if(this.tagName==='AUDIO'){this.pause();return Promise.resolve();}this.playsInline=true;return original.apply(this,arguments);};p.__aboSilentPlay=true;}if(!document.__aboAudioGuard){document.addEventListener('play',function(e){var m=e.target;if(m&&m.tagName==='AUDIO'){m.muted=true;m.defaultMuted=true;m.volume=0;try{m.pause();}catch(x){}}else if(m&&m.tagName==='VIDEO'){m.muted=true;m.defaultMuted=true;m.volume=0;}},true);document.__aboAudioGuard=true;}document.querySelectorAll('audio').forEach(function(a){a.muted=true;a.volume=0;a.pause();});document.querySelectorAll('video').forEach(function(v){v.muted=true;v.volume=0;v.playsInline=true;var r=v.play();if(r&&r.catch)r.catch(function(){});});}catch(e){}})();", null);
                webView.evaluateJavascript(BrowserOverlayDismissal.script(), null);
                validate.run();
                MAIN.postDelayed(this, 1800L);
            }
        };

        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                // Ask the page's own player to start without exposing a browser UI.
                webView.evaluateJavascript("(function(){try{var p=HTMLMediaElement.prototype;if(!p.__aboSilentPlay){var original=p.play;p.play=function(){this.muted=true;this.volume=0;if(this.tagName==='AUDIO'){this.pause();return Promise.resolve();}this.playsInline=true;return original.apply(this,arguments);};p.__aboSilentPlay=true;}if(!document.__aboAudioGuard){document.addEventListener('play',function(e){var m=e.target;if(m&&m.tagName==='AUDIO'){m.muted=true;m.defaultMuted=true;m.volume=0;try{m.pause();}catch(x){}}else if(m&&m.tagName==='VIDEO'){m.muted=true;m.defaultMuted=true;m.volume=0;}},true);document.__aboAudioGuard=true;}document.querySelectorAll('audio').forEach(function(a){a.muted=true;a.volume=0;a.pause();});document.querySelectorAll('video').forEach(function(v){v.muted=true;v.volume=0;v.playsInline=true;var r=v.play();if(r&&r.catch)r.catch(function(){});});}catch(e){}})();", null);
                MAIN.postDelayed(poll[0], 1200L);
            }

            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(
                    WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return super.shouldInterceptRequest(view, request);
                String candidate = request.getUrl().toString();
                if (isVideoCandidate(candidate)) {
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
                    if (header(headers, "accept-language") == null)
                        headers.put("Accept-Language", "ar,en-US;q=0.9,en;q=0.8");
                    if (header(headers, "origin") == null) headers.put("Origin", "https://www.tiktok.com");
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
        LinkedHashMap<String, String> languageHeaders = new LinkedHashMap<>();
        languageHeaders.put("Accept-Language", "ar,en-US;q=0.9,en;q=0.8");
        webView.loadUrl(pageUrl, languageHeaders);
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

    private static boolean verify(String mediaUrl, Map<String, String> headers) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(mediaUrl).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(7000);
            connection.setReadTimeout(9000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Range", "bytes=0-2047");
            connection.setRequestProperty("Accept",
                    "video/*,application/vnd.apple.mpegurl,application/dash+xml,*/*;q=0.5");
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
            if (code != 200 && code != 206) return false;
            String type = connection.getContentType();
            if (type != null && (type.toLowerCase(Locale.ROOT).contains("text/html")
                    || type.toLowerCase(Locale.ROOT).contains("application/json"))) return false;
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
            boolean hls = mime.contains("mpegurl") || mime.contains("vnd.apple")
                    || (count >= 7 && new String(data, 0, count, StandardCharsets.UTF_8).startsWith("#EXTM3U"));
            return mp4 || mime.startsWith("video/") || hls;
        } catch (Exception ignored) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static boolean isVideoCandidate(String value) {
        try {
            Uri uri = Uri.parse(value);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
            boolean tiktokHost = isTikTokDomain(value) || host.contains("byteoversea")
                    || host.contains("ibytedtos") || host.contains("tiktokv");
            return tiktokHost && (path.contains("/video/") || path.contains("/tos/")
                    || value.toLowerCase(Locale.ROOT).contains("mime_type=video_mp4"));
        } catch (Exception ignored) { return false; }
    }

    private static boolean isTikTokDomain(String value) {
        try {
            String host = Uri.parse(value).getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("tiktok.com") || host.endsWith(".tiktok.com")
                    || host.equals("tiktokcdn.com") || host.endsWith(".tiktokcdn.com");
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
