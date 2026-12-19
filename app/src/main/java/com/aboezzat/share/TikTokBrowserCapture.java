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
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * WebView-session media capture modeled on Receiver's working browser fallback.
 * Cookies and request context stay in memory and are never written to diagnostics.
 */
final class TikTokBrowserCapture {
    interface Callback {
        void onCaptured(String videoUrl, Map<String, String> headers);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private TikTokBrowserCapture() {}

    static void show(Activity activity, String pageUrl, Callback callback) {
        if (activity == null || activity.isFinishing() || callback == null) return;
        final LinkedHashMap<String, Map<String, String>> candidates = new LinkedHashMap<>();
        final Set<String> checked = new HashSet<>();
        final Object lock = new Object();
        final AtomicBoolean validating = new AtomicBoolean(false);
        final String fallbackAgent = WebSettings.getDefaultUserAgent(activity);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 12), dp(activity, 10));
        root.setBackgroundColor(Color.rgb(17, 27, 42));

        TextView status = new TextView(activity);
        status.setText("افتح الفيديو داخل الصفحة وانتظر حتى يبدأ؛ سيتم التقاط طلب الوسائط من نفس جلسة TikTok.");
        status.setTextColor(Color.WHITE);
        status.setTextSize(13);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(activity, 8), dp(activity, 8), dp(activity, 8), dp(activity, 10));
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));

        WebView webView = new WebView(activity);
        webView.setBackgroundColor(Color.BLACK);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setLoadsImagesAutomatically(true);
        settings.setUserAgentString(fallbackAgent);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);
        LinearLayout.LayoutParams webParams = new LinearLayout.LayoutParams(-1, dp(activity, 430));
        root.addView(webView, webParams);

        Button retry = new Button(activity);
        retry.setText("فحص مسارات الفيديو الآن");
        root.addView(retry, new LinearLayout.LayoutParams(-1, -2));

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("التقاط فيديو TikTok من جلسة المتصفح")
                .setView(root)
                .setNegativeButton("إغلاق", null)
                .create();

        final Runnable[] scheduled = new Runnable[1];
        final Runnable validate = () -> {
            if (!dialog.isShowing() || !validating.compareAndSet(false, true)) return;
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
                status.setText("لم يظهر طلب فيديو بعد. شغّل الفيديو داخل الصفحة ثم اضغط فحص المسارات.");
                return;
            }
            status.setText("تم التقاط " + snapshot.size() + " طلب محتمل؛ جارٍ التحقق من استجابة الفيديو الفعلية…");
            new Thread(() -> {
                String verifiedUrl = null;
                Map<String, String> verifiedHeaders = null;
                for (Map.Entry<String, Map<String, String>> entry : snapshot) {
                    Map<String, String> headers = new LinkedHashMap<>(entry.getValue());
                    if (header(headers, "user-agent") == null) headers.put("User-Agent", fallbackAgent);
                    if (header(headers, "referer") == null) headers.put("Referer", pageUrl);
                    String cookie = CookieManager.getInstance().getCookie(entry.getKey());
                    if ((cookie == null || cookie.isEmpty()) && isTikTokDomain(entry.getKey())) {
                        cookie = CookieManager.getInstance().getCookie("https://www.tiktok.com/");
                    }
                    if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);
                    if (verify(entry.getKey(), headers)) {
                        verifiedUrl = entry.getKey();
                        verifiedHeaders = headers;
                        break;
                    }
                }
                final String resultUrl = verifiedUrl;
                final Map<String, String> resultHeaders = verifiedHeaders;
                MAIN.post(() -> {
                    validating.set(false);
                    if (!dialog.isShowing()) return;
                    if (resultUrl != null) {
                        status.setText("تم التحقق من رابط الفيديو بنجاح.");
                        dialog.dismiss();
                        callback.onCaptured(resultUrl, resultHeaders);
                    } else {
                        status.setText("الطلبات الملتقطة لم تُرجع ملف فيديو صالحًا بعد. شغّل الفيديو أو اضغط فحص مرة أخرى.");
                    }
                });
            }, "AboAdam-TikTok-Capture").start();
        };
        scheduled[0] = () -> {
            if (dialog.isShowing()) validate.run();
        };
        retry.setOnClickListener(v -> validate.run());

        webView.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                status.setText("جاري فتح صفحة TikTok داخل جلسة المتصفح…");
            }

            @Override public void onPageFinished(WebView view, String url) {
                status.setText("شغّل الفيديو داخل الصفحة؛ سنلتقط طلب الفيديو ونستخدم نفس ترويسات الجلسة.");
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
                                    || value.contains("\r") || value.contains("\n")) continue;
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
                    String cookie = CookieManager.getInstance().getCookie(candidate);
                    if (cookie != null && !cookie.isEmpty()) headers.put("Cookie", cookie);
                    synchronized (lock) {
                        if (candidates.size() < 24 && !candidates.containsKey(candidate)) {
                            candidates.put(candidate, headers);
                        }
                    }
                    MAIN.removeCallbacks(scheduled[0]);
                    MAIN.postDelayed(scheduled[0], 1800L);
                }
                return super.shouldInterceptRequest(view, request);
            }
        });

        dialog.setOnDismissListener(ignored -> {
            MAIN.removeCallbacks(scheduled[0]);
            try {
                webView.stopLoading();
                webView.loadUrl("about:blank");
                webView.destroy();
            } catch (Exception ignoredError) { }
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(
                    Math.min(activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 20),
                            dp(activity, 560)),
                    Math.min(activity.getResources().getDisplayMetrics().heightPixels - dp(activity, 90),
                            dp(activity, 650)));
        }
        webView.loadUrl(pageUrl);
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
            return mp4 || mime.startsWith("video/");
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
