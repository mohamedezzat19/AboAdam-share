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
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONTokener;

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
import java.util.concurrent.atomic.AtomicReference;

/**
 * WebView-session media capture modeled on Receiver's working browser fallback.
 * Cookies and request context stay in memory and are never written to diagnostics.
 */
final class InstagramBrowserCapture {
    interface Callback {
        void onProgress(int attempt, int total, String label);
        void onCaptured(List<String> videoUrls, List<Map<String, String>> headersList);
        void onFailed(String reason);
        default void onResolvedUrl(String resolvedUrl) { }
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private InstagramBrowserCapture() {}

    static void show(Activity activity, String pageUrl, Callback callback) {
        show(activity, pageUrl, callback, false);
    }

    static void show(Activity activity, String pageUrl, Callback callback, boolean windowsUserAgent) {
        if (activity == null || activity.isFinishing() || callback == null
                || pageUrl == null || pageUrl.trim().isEmpty()) return;

        final LinkedHashMap<String, Map<String, String>> candidates = new LinkedHashMap<>();
        final Set<String> checked = new HashSet<>();
        final LinkedHashMap<String, Map<String, String>> verifiedCandidates = new LinkedHashMap<>();
        final AtomicBoolean finishScheduled = new AtomicBoolean(false);
        final Object lock = new Object();
        final AtomicBoolean validating = new AtomicBoolean(false);
        final AtomicBoolean finished = new AtomicBoolean(false);
        final AtomicReference<String> resolvedPageUrl = new AtomicReference<>(pageUrl);
        android.content.SharedPreferences extractorPrefs =
                activity.getSharedPreferences("extractor_preferences", Activity.MODE_PRIVATE);
        final boolean visibleBrowser = extractorPrefs.getBoolean("browser_visible", false);
        final String fallbackAgent = resolveUserAgent(activity, extractorPrefs, windowsUserAgent);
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

        // Hidden capture remains the default. When the user enables visible mode,
        // the same authenticated WebView session becomes interactive and can be closed.
        webView.setAlpha(visibleBrowser ? 1f : 0f);
        webView.setClickable(visibleBrowser);
        webView.setFocusable(visibleBrowser);
        webView.setImportantForAccessibility(visibleBrowser
                ? android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                : android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        decor.addView(webView, new android.view.ViewGroup.LayoutParams(-1, -1));
        final AtomicReference<TextView> closeControl = new AtomicReference<>();
        if (visibleBrowser) attachCloseControl(activity, decor, webView, closeControl);

        final Runnable[] poll = new Runnable[1];
        final Runnable timeout = () -> {
            if (finished.compareAndSet(false, true)) {
                MAIN.removeCallbacks(poll[0]);
                if (visibleBrowser || windowsUserAgent) {
                    // Keep the interactive page available; the user can close it explicitly.
                    webView.setAlpha(1f);
                    webView.setClickable(true);
                    webView.setFocusable(true);
                    webView.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                    if (closeControl.get() == null) attachCloseControl(activity, decor, webView, closeControl);
                } else {
                    cleanupHiddenWebView(decor, webView);
                }
                int capturedCandidates;
                int checkedCandidates;
                int playableCount;
                synchronized (lock) {
                    capturedCandidates = candidates.size();
                    checkedCandidates = checked.size();
                    playableCount = verifiedCandidates.size();
                }
                DownloadDiagnostics.recordExtraction(activity, resolvedPageUrl.get(),
                        "انتهت مهلة الالتقاط المخفي دون العثور على مسار فيديو صالح من جلسة Instagram."
                                + " إحصائيات الالتقاط: candidates=" + capturedCandidates
                                + ", checked=" + checkedCandidates + ", playable=" + playableCount + ".");
                callback.onFailed("انتهت مهلة الالتقاط المخفي دون العثور على مسار فيديو صالح من جلسة Instagram");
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
                        callback.onProgress(1, 3, "الطريقة 1 من 3: تحليل صفحة Instagram في المتصفح المخفي");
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
                    if ((cookie == null || cookie.isEmpty()) && isInstagramDomain(entry.getKey())) {
                        cookie = CookieManager.getInstance().getCookie("https://www.instagram.com/");
                    }
                    if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);
                    if (header(headers, "origin") == null) headers.put("Origin", "https://www.instagram.com");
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
                            else if (closeControl.get() == null) attachCloseControl(activity, decor, webView, closeControl);
                            callback.onCaptured(urls, capturedHeaders);
                        }, 4500L);
                    }
                });
            }, "AboAdam-Instagram-Hidden-Capture").start();
        };

        poll[0] = new Runnable() {
            @Override public void run() {
                if (finished.get() || activity.isFinishing()) return;
                // Instagram often inserts its player after the initial page-finished event.
                // Re-run muted autoplay and bring the player into the viewport on every poll.
                webView.evaluateJavascript("(function(){try{var vs=document.querySelectorAll('video');vs.forEach(function(v){v.muted=true;v.playsInline=true;v.scrollIntoView({block:'center',inline:'nearest'});var p=v.play();if(p&&p.catch)p.catch(function(){});});}catch(e){}})();", null);
                collectPageCandidates(webView, candidates, lock, fallbackAgent, resolvedPageUrl.get());
                validate.run();
                MAIN.postDelayed(this, 1800L);
            }
        };

        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                String finalUrl = url;
                try {
                    String currentUrl = view.getUrl();
                    if (currentUrl != null && !currentUrl.trim().isEmpty()) finalUrl = currentUrl;
                } catch (Exception ignored) { }
                if (isSafeInstagramPageUrl(finalUrl)) {
                    resolvedPageUrl.set(finalUrl);
                    callback.onResolvedUrl(finalUrl);
                }
                // Record only non-sensitive page state (no cookies, post text or media URLs).
                view.evaluateJavascript("(function(){var t=document.body?document.body.innerText:'';return JSON.stringify({ready:document.readyState,videos:document.querySelectorAll('video').length,loginWall:/log in|sign up|تسجيل الدخول/i.test(t),host:location.hostname});})()", value -> {
                    DownloadDiagnostics.recordExtraction(activity, pageUrl,
                            "حالة صفحة Instagram داخل WebView: " + String.valueOf(value));
                });
                // Ask the page's own player to start without exposing a browser UI.
                view.evaluateJavascript("(function(){try{document.querySelectorAll('video').forEach(function(v){v.muted=true;v.playsInline=true;var p=v.play();if(p&&p.catch)p.catch(function(){});});}catch(e){}})();", null);
                MAIN.postDelayed(poll[0], 1200L);
            }

            @Override public void onReceivedError(WebView view, android.webkit.WebResourceRequest request,
                                                  android.webkit.WebResourceError error) {
                if (request != null && request.isForMainFrame() && error != null) {
                    DownloadDiagnostics.recordExtraction(activity, pageUrl,
                            "فشل تحميل صفحة Instagram داخل WebView: " + error.getErrorCode()
                                    + " / " + String.valueOf(error.getDescription()));
                }
            }

            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                                       android.webkit.WebResourceResponse response) {
                if (request != null && request.isForMainFrame() && response != null) {
                    DownloadDiagnostics.recordExtraction(activity, pageUrl,
                            "صفحة Instagram أعادت HTTP " + response.getStatusCode()
                                    + " داخل WebView.");
                }
            }

            @Override public void onReceivedSslError(WebView view, android.webkit.SslErrorHandler handler,
                                                     android.net.http.SslError error) {
                handler.cancel();
                DownloadDiagnostics.recordExtraction(activity, pageUrl,
                        "فشل تحقق TLS/SSL أثناء فتح Instagram داخل WebView.");
            }

            @Override public void onLoadResource(WebView view, String url) {
                captureCandidate(url, candidates, lock, fallbackAgent, resolvedPageUrl.get(), null);
            }

            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(
                    WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return super.shouldInterceptRequest(view, request);
                String requestedUrl = request.getUrl().toString();
                if (isVideoCandidate(requestedUrl)) {
                    // Instagram may request the same MP4 as many byte-range chunks.
                    // These are transport fragments, not separate downloadable qualities.
                    String candidate = stripByteRangeParameters(requestedUrl);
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
                    if (header(headers, "origin") == null) headers.put("Origin", "https://www.instagram.com");
                    String cookie = CookieManager.getInstance().getCookie(candidate);
                    if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);
                    captureCandidate(candidate, candidates, lock, fallbackAgent, resolvedPageUrl.get(), headers);
                }
                return super.shouldInterceptRequest(view, request);
            }
        });

        MAIN.postDelayed(timeout, 30000L);
        callback.onProgress(1, 3, windowsUserAgent ? "WebView Windows" : "WebView Android");
        webView.loadUrl(pageUrl);
    }

    private static String resolveUserAgent(Activity activity,
                                             android.content.SharedPreferences prefs,
                                             boolean forceWindows) {
        if (forceWindows) {
            return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
        }
        String id = prefs.getString("agent_id", "android_default");
        if ("custom".equals(id)) {
            String custom = prefs.getString("custom_agent", "").trim();
            if (custom.length() >= 20 && custom.length() <= 1024
                    && !custom.contains("\\r") && !custom.contains("\\n")) return custom;
        }
        if ("chrome_android".equals(id))
            return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
        if ("chrome_windows".equals(id))
            return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
        if ("chrome_macos".equals(id))
            return "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Chrome/131.0.0.0 Safari/605.1.15";
        if ("safari_iphone".equals(id))
            return "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1";
        return WebSettings.getDefaultUserAgent(activity);
    }

    private static void attachCloseControl(Activity activity, android.view.ViewGroup parent,
                                           WebView webView, AtomicReference<TextView> holder) {
        TextView close = new TextView(activity);
        close.setText("إغلاق المتصفح  ×");
        close.setTextColor(Color.WHITE);
        close.setTextSize(14);
        close.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(activity, 16), dp(activity, 10), dp(activity, 16), dp(activity, 10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.rgb(18, 139, 170));
        bg.setCornerRadius(dp(activity, 22));
        close.setBackground(bg);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2,
                Gravity.TOP | Gravity.END);
        lp.topMargin = dp(activity, 28);
        lp.rightMargin = dp(activity, 14);
        parent.addView(close, lp);
        holder.set(close);
        close.setOnClickListener(v -> {
            try {
                webView.stopLoading();
                webView.loadUrl("about:blank");
                if (webView.getParent() == parent) parent.removeView(webView);
                webView.destroy();
            } catch (Exception ignored) { }
            if (close.getParent() == parent) parent.removeView(close);
            holder.set(null);
        });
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
        return MediaStreamVerifier.isPlayableMedia(mediaUrl, headers);
    }

    private static String stripByteRangeParameters(String value) {
        if (value == null) return null;
        String cleaned = value.replaceAll("(?i)([?&])bytestart=[^&]*", "$1")
                .replaceAll("(?i)([?&])byteend=[^&]*", "$1")
                .replaceAll("[?&]+$", "");
        cleaned = cleaned.replace("?&", "?");
        if (cleaned.endsWith("?")) cleaned = cleaned.substring(0, cleaned.length() - 1);
        return cleaned;
    }

    private static void collectPageCandidates(WebView webView,
                                               LinkedHashMap<String, Map<String, String>> candidates,
                                               Object lock, String userAgent, String referer) {
        if (webView == null) return;
        String script = "(function(){try{var out=[],seen={};"
                + "function add(u){if(!u)return;u=String(u).replace(/\\\\\\//g,'/').replace(/&amp;/g,'&').replace(/\\\\u0026/g,'&');"
                + "if(/^https?:\\/\\//i.test(u)&&!seen[u]){seen[u]=1;out.push(u);}}"
                + "function scan(t){if(!t)return;var re=/(https?:\\/\\/[^ ]+)/gi,m;while((m=re.exec(t))!==null)add(m[1].replace(/[\\\"'<>]+$/g,''));}"
                + "document.querySelectorAll('video,video source,source').forEach(function(v){add(v.currentSrc||v.src||v.getAttribute('src'));});"
                + "performance.getEntriesByType('resource').forEach(function(e){add(e.name);});"
                + "document.querySelectorAll('script[type=\\\"application/json\\\"],script:not([src])').forEach(function(s){scan(s.textContent||'');});"
                + "['__additionalDataLoaded','__INITIAL_STATE__','__NEXT_DATA__'].forEach(function(k){try{scan(JSON.stringify(window[k]||''));}catch(e){}});"
                + "return JSON.stringify(out.slice(-240));}catch(e){return '[]';}})()";
        webView.evaluateJavascript(script, value -> {
            try {
                Object decoded = new JSONTokener(value == null ? "\"\"" : value).nextValue();
                if (!(decoded instanceof String)) return;
                JSONArray array = new JSONArray((String) decoded);
                for (int i = 0; i < array.length(); i++) {
                    String url = array.optString(i, "");
                    if (isVideoCandidate(url)) {
                        captureCandidate(url, candidates, lock, userAgent, referer, null);
                    }
                }
            } catch (Exception ignored) { }
        });
    }

    private static void captureCandidate(String value,
                                         LinkedHashMap<String, Map<String, String>> candidates,
                                         Object lock, String userAgent, String referer,
                                         Map<String, String> suppliedHeaders) {
        if (!isVideoCandidate(value) || candidates == null || lock == null) return;
        String candidate = stripByteRangeParameters(value);
        if (candidate == null || candidate.isEmpty()) return;
        LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        if (suppliedHeaders != null) headers.putAll(suppliedHeaders);
        if (header(headers, "user-agent") == null) headers.put("User-Agent", userAgent);
        if (header(headers, "referer") == null) headers.put("Referer", referer);
        if (header(headers, "origin") == null) headers.put("Origin", "https://www.instagram.com");
        String cookie = CookieManager.getInstance().getCookie(candidate);
        if ((cookie == null || cookie.isEmpty()) && isInstagramDomain(candidate)) {
            cookie = CookieManager.getInstance().getCookie("https://www.instagram.com/");
        }
        if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);
        synchronized (lock) {
            if (candidates.size() < 64 && !candidates.containsKey(candidate)) {
                candidates.put(candidate, headers);
            }
        }
    }

    private static boolean isVideoCandidate(String value) {
        try {
            Uri uri = Uri.parse(value);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
            String lower = value.toLowerCase(Locale.ROOT);
            boolean mediaHost = host.equals("cdninstagram.com") || host.endsWith(".cdninstagram.com")
                    || host.equals("fbcdn.net") || host.endsWith(".fbcdn.net")
                    || host.equals("instagram.com") || host.endsWith(".instagram.com");
            boolean mediaPath = path.contains("/video/") || path.contains("/v/")
                    || path.endsWith(".mp4") || path.endsWith(".m3u8")
                    || lower.contains("mime_type=video_mp4")
                    // Current Instagram CDN URLs commonly use opaque paths such as
                    // /o1/v/t16/f1/m82/... without a .mp4 suffix.
                    || path.contains("/o1/v/") || path.contains("/t16/f1/")
                    || path.contains("/t50.2886-16/") || path.contains("/t39.2545-6/")
                    || path.contains("/v/t16/") || path.contains("/v/t50.2886-16/");
            return mediaHost && mediaPath;
        } catch (Exception ignored) { return false; }
    }

    private static boolean isSafeInstagramPageUrl(String value) {
        try {
            Uri uri = Uri.parse(value);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(scheme) || host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("instagram.com") || host.endsWith(".instagram.com");
        } catch (Exception ignored) { return false; }
    }

    private static boolean isInstagramDomain(String value) {
        try {
            String host = Uri.parse(value).getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("instagram.com") || host.endsWith(".instagram.com")
                    || host.equals("cdninstagram.com") || host.endsWith(".cdninstagram.com")
                    || host.equals("fbcdn.net") || host.endsWith(".fbcdn.net");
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
