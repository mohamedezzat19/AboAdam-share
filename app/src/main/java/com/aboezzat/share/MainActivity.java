package com.aboezzat.share;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.util.Log;
import android.os.Environment;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.animation.AlphaAnimation;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.ValueCallback;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.NetworkInterface;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URLEncoder;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int BG = Color.rgb(16, 16, 20);
    private static final int PANEL = Color.rgb(27, 28, 35);
    private static final int PANEL2 = Color.rgb(38, 40, 51);
    private static final int WHITE = Color.rgb(255, 255, 255);
    private static final int MUTED = Color.rgb(158, 158, 158);
    private static final int BLUE = Color.rgb(0, 176, 255);
    private static final int GOLD = Color.rgb(255, 215, 0);
    private static final String PREFS = "aboezzat_browser";
    private static final int PICK_IMAGE_REQUEST = 901;
    private static final int PICK_BROWSER_FILE_REQUEST = 903;
    private static final int CREATE_BACKUP_REQUEST = 905;
    private static final int RESTORE_BACKUP_REQUEST = 906;
    private ValueCallback<Uri[]> browserFileCallback;
    private View fullscreenVideoView;
    private WebChromeClient.CustomViewCallback fullscreenVideoCallback;
    private int orientationBeforeFullscreen = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
    private static final int REQUEST_MICROPHONE = 904;
    private static final int REQUEST_NOTIFICATIONS = 907;
    private static final int REQUEST_NATIVE_VOICE = 908;
    private android.speech.SpeechRecognizer nativeSpeechRecognizer;
    private EditText pendingVoiceTarget;
    private static final String EXTRACTION_CHANNEL = "aboezzat_extraction_progress";
    private static final int EXTRACTION_NOTIFICATION_ID = 4708;
    private volatile boolean extractionTracking = false;
    private android.webkit.PermissionRequest pendingWebPermissionRequest;
    private LinearLayout root, header, content, bottom, browserTools, mediaPanel, browserLanding;
    private FrameLayout contentFrame, shellOverlay;
    private LinearLayout drawerPanel;
    private View drawerScrim;
    private float drawerTouchStartX, drawerTouchStartY;
    private boolean drawerGestureTracking = false;
    private EditText address;
    private WebView web;
    // Hidden WebView used only for ACTION_SEND extraction; it never replaces the visible Share UI.
    private WebView sharedCaptureWebView;
    private Runnable sharedCaptureFinishRunnable;
    private int sharedCaptureGeneration = 0;
    private boolean sharedCaptureSent = false;
    private android.widget.ProgressBar browserProgressBar;
    private static final LinkedHashMap<String, Bitmap> SITE_ICON_CACHE = new LinkedHashMap<>();
    private final ArrayList<WebView> browserTabs = new ArrayList<>();
    private final ArrayList<String> browserTabTitles = new ArrayList<>();
    private int activeBrowserTab = -1;
    private TextView pageTitle, connectionLabel, mediaLabel, castActionButton;
    private final LinkedHashMap<String,String> media = new LinkedHashMap<>();
    private final ArrayList<String> mediaOrder = new ArrayList<>();
    // Keep readable page metadata beside each detected media URL, following the proven legacy browser flow.
    private final LinkedHashMap<String,String> mediaTitles = new LinkedHashMap<>();
    private final LinkedHashMap<String,String> mediaPosters = new LinkedHashMap<>();
    private final LinkedHashMap<String, java.util.Map<String,String>> mediaRequestHeaders = new LinkedHashMap<>();
    // URLs confirmed by the actual HTML5 video player, including extensionless social CDN streams.
    private final java.util.Set<String> confirmedPlayerVideoUrls = java.util.Collections.newSetFromMap(
            new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
    private volatile boolean pendingExternalShareCapture = false;
    private volatile String lastPageMediaTitle = "";
    private volatile String lastPageMediaPoster = "";
    // Stable identity and metadata for the currently active HTML5 video in the visible browser.
    private volatile String currentPlayingVideoPoster = "";
    private volatile String currentPlayingVideoTitle = "";
    private final LinkedHashMap<String, Boolean> selectedTrackUrls = new LinkedHashMap<>();
    private String currentPage = "home";
    private String receiverIp = "";
    private boolean receiverConnected = false;
    private boolean discoveryInProgress = false;
    private int receiverMonitorCycles = 0;
    private String pendingPlatformUrl;
    // Preserve an extracted stream and its authentication headers while Receiver discovery runs.
    private volatile String pendingExtractedMediaUrl = "";
    private volatile java.util.Map<String, String> pendingExtractedMediaHeaders = java.util.Collections.emptyMap();
    private volatile int pendingExtractedMediaGeneration = 0;
    // Prevent endless rediscovery loops: one verified LAN rediscovery per media generation.
    private volatile int receiverRediscoveryAttemptGeneration = -1;
    private String pendingAutoCastPageUrl = "";
    private final Runnable autoCastDetectedMediaRunnable = () -> {
        if (web == null || isFinishing() || !"browser".equals(currentPage)) return;
        String activePage = web.getUrl();
        if (activePage == null || !activePage.equals(pendingAutoCastPageUrl)
                || !isDirectPlatformUrl(activePage)) return;
        // Wait for the page to expose its available quality variants, then choose a direct stream.
        castBestQuality();
    };
    private final android.os.Handler receiverMonitorHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable receiverMonitorRunnable = new Runnable() {
        @Override public void run() {
            monitorReceiverConnection();
            receiverMonitorHandler.postDelayed(this, 7000);
        }
    };
    private SharedPreferences prefs;
    private boolean loadingHome = false;
    private Uri selectedImageUri;
    private volatile Uri selectedMediaUri;
    private final java.util.concurrent.ConcurrentHashMap<String, Uri> localMediaSessions = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.ArrayList<Uri> localMediaQueue = new java.util.ArrayList<>();
    private final java.util.ArrayList<Uri> slideshowQueue = new java.util.ArrayList<>();
    private int currentSlideIndex = 0;
    private final android.os.Handler slideshowHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean slideshowRunning = false;
    private final Runnable slideshowRunnable = new Runnable() {
        @Override public void run() {
            if (!slideshowRunning || slideshowQueue.isEmpty()) return;
            currentSlideIndex = (currentSlideIndex + 1) % slideshowQueue.size();
            prefs.edit().putInt("slideshow_index", currentSlideIndex).apply();
            selectedImageUri = slideshowQueue.get(currentSlideIndex);
            showPhoneGallery();
            serveSelectedImageAndCast();
            slideshowHandler.postDelayed(this,
                    Math.max(1, prefs.getInt("slideshow_interval_seconds", 5)) * 1000L);
        }
    };
    private int currentLocalMediaIndex = 0;
    private static final int PICK_LOCAL_MEDIA_REQUEST = 902;
    private static final int PICK_TRANSFER_FILES_REQUEST = 909;
    private static final int PICK_TRANSFER_FOLDER_REQUEST = 910;
    private volatile ServerSocket localMediaServer;
    private volatile boolean localMediaServerRunning = false;
    private boolean transferEventsRegistered = false;
    private final BroadcastReceiver transferEventsReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String type = intent.getStringExtra(com.aboezzat.share.transfer.TransferForegroundService.EXTRA_TYPE);
            if ("started".equals(type)) {
                String host = intent.getStringExtra("host");
                int port = intent.getIntExtra("port", 0);
                if (transferStatusView != null) transferStatusView.setText("الاستقبال يعمل على " + host + ":" + port);
                if (transferInviteView != null) transferInviteView.setText(intent.getStringExtra("invite"));
                updateTransferQr(intent.getStringExtra("invite"));
            } else if ("progress".equals(type)) {
                String path = intent.getStringExtra("detail");
                long received = intent.getLongExtra("received", 0);
                long total = intent.getLongExtra("total", 0);
                boolean complete = intent.getBooleanExtra("complete", false);
                if (transferStatusView != null) transferStatusView.setText((complete ? "اكتمل: " : "جارٍ الاستقبال: ") + path + "\n" + received + " / " + total + " بايت");
                if (transferProgressBar != null) transferProgressBar.setProgress(total <= 0 ? (complete ? 1000 : 0) : (int)Math.min(1000L, received * 1000L / total));
            } else if ("error".equals(type)) {
                String message = intent.getStringExtra("detail");
                Toast.makeText(MainActivity.this, message == null ? "حدث خطأ في النقل" : message, Toast.LENGTH_LONG).show();
            } else if ("stopped".equals(type)) {
                if (transferStatusView != null) transferStatusView.setText("الاستقبال متوقف");
                if (transferProgressBar != null) transferProgressBar.setProgress(0);
                if (transferInviteView != null) transferInviteView.setText("انتهى رمز الاقتران. ابدأ الاستقبال لإنشاء رمز جديد.");
                updateTransferQr("");
            }
        }
    };
    private TextView transferStatusView, transferInviteView;
    private ImageView transferQrView;
    private android.widget.ProgressBar transferProgressBar;
    private String pendingTransferInvite = "";
    private com.aboezzat.share.transfer.TransferLanClient activeTransferClient;

    @Override @SuppressLint("SetJavaScriptEnabled")
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        CastingManager.setReceiverPort(prefs.getInt("receiver_port", 8081));
        prepareExtractionNotifications();
        // Keep the user-selected Receiver across launches; never erase a valid selection on startup.
        receiverIp = prefs.getString("receiver_ip", "").trim();
        receiverConnected = false;
        restoreSavedMediaQueues();
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        buildShell();
        setContentView(shellOverlay);
        showHome();
        new AppUpdater(this).checkForUpdate(false);
        handleSharedIntent(getIntent());
        // If Android killed the process while the browser was in the background,
        // reopen the last page on a normal launcher restart (not on an incoming share).
        Intent launchIntent = getIntent();
        boolean incomingShare = launchIntent != null &&
                (Intent.ACTION_VIEW.equals(launchIntent.getAction()) ||
                 Intent.ACTION_SEND.equals(launchIntent.getAction()) ||
                 Intent.ACTION_SEND_MULTIPLE.equals(launchIntent.getAction()));
        if (state == null && !incomingShare &&
                prefs.getBoolean("browser_was_active", false)) {
            String lastUrl = prefs.getString("last_browser_url", "");
            if (BrowserEngine.isWebUrl(lastUrl)) {
                showBrowser();
                if (web != null) web.loadUrl(lastUrl);
            }
        }
        receiverMonitorHandler.post(receiverMonitorRunnable);
    }

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleSharedIntent(intent);
    }

    private void handleSharedIntent(android.content.Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();

        // Accept links opened from other apps as well as shared text/files.
        if (android.content.Intent.ACTION_VIEW.equals(action)) {
            Uri data = intent.getData();
            if (data == null) return;

            String scheme = data.getScheme();
            if ("aboadamshare".equalsIgnoreCase(scheme) && "pair".equalsIgnoreCase(data.getHost())) {
                pendingTransferInvite = data.toString();
                showTransferCenter();
                Toast.makeText(this, "تم استلام رابط الاقتران؛ اختر إرسال ملفات أو مجلد.", Toast.LENGTH_LONG).show();
                return;
            }
            if ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) {
                String sharedUrl = BrowserEngine.normalizeAddress(data.toString());
                sendPlatformLinkToScreen(sharedUrl);
                return;
            }

            if ("content".equalsIgnoreCase(scheme) || "file".equalsIgnoreCase(scheme)) {
                acceptSharedMedia(java.util.Collections.singletonList(data));
                return;
            }
        } else if (android.content.Intent.ACTION_SEND.equals(action)) {
            // Providers may put the attachment in EXTRA_STREAM, ClipData, or both.
            // Collect both forms before considering accompanying text so a file is never
            // accidentally treated as a webpage URL.
            java.util.LinkedHashSet<Uri> attachments = new java.util.LinkedHashSet<>();
            Uri attachedStream = intent.getParcelableExtra(android.content.Intent.EXTRA_STREAM);
            if (attachedStream != null) attachments.add(attachedStream);
            android.content.ClipData clip = intent.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri itemUri = clip.getItemAt(i).getUri();
                    if (itemUri != null) attachments.add(itemUri);
                }
            }
            if (!attachments.isEmpty()) {
                acceptSharedMedia(new java.util.ArrayList<>(attachments));
                return;
            }

            CharSequence sharedText = intent.getCharSequenceExtra(android.content.Intent.EXTRA_TEXT);
            String shared = sharedText == null ? null : sharedText.toString();
            if (shared != null && !shared.trim().isEmpty()) {
                java.util.regex.Matcher matcher = java.util.regex.Pattern
                        .compile("(?i)https?://[^\\s<>\\\"']+")
                        .matcher(shared);
                if (matcher.find()) {
                    String sharedUrl = matcher.group().replaceAll("[),.?!;،؛؟\\]}]+$", "");
                    String normalized = BrowserEngine.normalizeAddress(sharedUrl);
                    sendPlatformLinkToScreen(normalized);
                    return;
                }
            }
        } else if (android.content.Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            // Handle both the standard Parcelable ArrayList and ClipData variants.
            java.util.LinkedHashSet<Uri> attachments = new java.util.LinkedHashSet<>();
            java.util.ArrayList<Uri> streams =
                    intent.getParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM);
            if (streams != null) {
                for (Uri uri : streams) if (uri != null) attachments.add(uri);
            }
            android.content.ClipData clip = intent.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri itemUri = clip.getItemAt(i).getUri();
                    if (itemUri != null) attachments.add(itemUri);
                }
            }
            if (!attachments.isEmpty()) {
                acceptSharedMedia(new java.util.ArrayList<>(attachments));
            }
        }
    }

    private int authenticatedResolveGeneration = 0;

    private void sendPlatformLinkToScreen(String url) {
        // Share owns remote extraction; Receiver remains a media playback endpoint.
        receiverMonitorHandler.removeCallbacks(autoCastDetectedMediaRunnable);
        pendingAutoCastPageUrl = "";
        if (url == null || !BrowserEngine.isWebUrl(url)) {
            sendPlatformLinkToReceiver(url);
            return;
        }
        if (isImageUrl(url)) {
            updateExtractionNotification("تم استلام رابط الصورة", "جاري إرسال الصورة مباشرة إلى شاشة Receiver…", true);
            sendPlatformLinkToReceiver(url);
            return;
        }
        startSharedLinkExtraction(url);
    }

    /** The background legacy capture owns its timeout and starts optional fallbacks only once. */
    private void startSharedLinkExtraction(String pageUrl) {
        final int generation = ++extractionGeneration;
        openSharedPageForCapture(pageUrl, generation);
    }

    /** External shares use all configured Share extractors; RapidAPI remains optional. */
    private void startConfiguredFallbackExtractors(String pageUrl, int generation) {
        final boolean useFast = isEngineEnabled("fast");
        final boolean useOkHttp = isEngineEnabled("okhttp");
        final String apiKey = prefs == null ? "" : prefs.getString("rapid_api_key", "").trim();
        final boolean useRapid = isEngineEnabled("rapidapi") && !apiKey.isEmpty();
        final String configuredApi = prefs == null ? "" : prefs.getString("extractor_api_base", "").trim();
        final String socialEngineToken = prefs == null ? "" : prefs.getString("social_engine_token", "").trim();
        final boolean usePlatformApi = isEngineEnabled("socialengine")
                && !configuredApi.isEmpty() && socialEngineToken.length() >= 32;
        final int enabled = (useFast ? 1 : 0) + (useOkHttp ? 1 : 0)
                + (useRapid ? 1 : 0) + (usePlatformApi ? 1 : 0);

        if (enabled == 0) {
            updateExtractionNotification("طريقة الالتقاط القديمة مفعّلة", "لا توجد محركات احتياطية مفعّلة.", false);
            return;
        }

        updateExtractionNotification("استخراج رابط المشاركة",
                "تشغيل " + enabled + " محرك/محركات متاحة بالتوازي…", true);
        final ParallelExtractionRun run =
                new ParallelExtractionRun(pageUrl, generation, enabled, false, true);
        run.setTimeout(5000L);

        if (useFast) {
            FastMediaExtractor.extractDirectMedia(pageUrl, android.webkit.CookieManager.getInstance().getCookie(pageUrl), new FastMediaExtractor.ExtractorCallback() {
                @Override public void onSuccess(String mediaUrl, String platform) {
                    run.candidate(mediaUrl, "FastMediaExtractor / " + platform);
                }
                @Override public void onError(String error) { run.failed(); }
            });
        }
        if (useOkHttp) {
            OkHttpPageExtractor.extract(pageUrl, android.webkit.CookieManager.getInstance().getCookie(pageUrl), new OkHttpPageExtractor.Callback() {
                @Override public void onSuccess(String mediaUrl) {
                    run.candidate(mediaUrl, "OkHttp Page Parser");
                }
                @Override public void onError(String reason) { run.failed(); }
            });
        }
        if (useRapid) {
            RapidApiExtractor.resolve(apiKey, pageUrl, (mediaUrl, mediaType, message) -> {
                if (mediaUrl != null && !mediaUrl.trim().isEmpty()
                        && BrowserEngine.isWebUrl(mediaUrl) && !mediaUrl.equals(pageUrl)) {
                    run.candidate(mediaUrl, "RapidAPI");
                } else {
                    run.failed();
                }
            });
        }
        if (usePlatformApi) {
            PlatformExtractor.resolve(configuredApi, socialEngineToken, pageUrl,
                    android.webkit.CookieManager.getInstance().getCookie(pageUrl), (result, message) -> {
                if (result != null && result.url != null && !result.url.trim().isEmpty()
                        && BrowserEngine.isWebUrl(result.url) && !result.url.equals(pageUrl)) {
                    run.candidate(result.url, "Social Engine", result.headers);
                } else {
                    run.failed();
                }
            });
        }
    }

    private void promptForRapidApiKey(String pageUrl) {
        EditText keyInput = new EditText(this);
        keyInput.setSingleLine(true);
        keyInput.setHint("RapidAPI key");
        keyInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout box = column();
        box.setPadding(dp(20), dp(10), dp(20), 0);
        box.addView(text("للاستخراج المباشر، أدخل مفتاح RapidAPI لخدمة Social Download All In One. سيُحفظ المفتاح على هذا الجهاز داخل Share فقط.", 13, MUTED, false));
        box.addView(keyInput, lp(-1, 52));
        new AlertDialog.Builder(this)
                .setTitle("إعداد محرك استخراج Black Hole")
                .setView(box)
                .setPositiveButton("حفظ واستخراج", (dialog, which) -> {
                    String key = keyInput.getText().toString().trim();
                    if (key.isEmpty()) {
                        Toast.makeText(this, "أدخل مفتاح RapidAPI أو أرسل الرابط للريسيفر بدون استخراج الخدمة.", Toast.LENGTH_LONG).show();
                        sendPlatformLinkToReceiver(pageUrl);
                        return;
                    }
                    prefs.edit().putString("rapid_api_key", key).apply();
                    extractWithRapidApi(pageUrl, key);
                })
                .setNeutralButton("إرسال الرابط بدون استخراج", (dialog, which) -> sendPlatformLinkToReceiver(pageUrl))
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void extractWithRapidApi(String pageUrl, String apiKey) {
        Toast.makeText(this, "Share بيستخرج رابط الوسائط من خدمة Black Hole…", Toast.LENGTH_LONG).show();
        RapidApiExtractor.resolve(apiKey, pageUrl, (mediaUrl, mediaType, message) -> runOnUiThread(() -> {
            if (isFinishing()) return;
            if (mediaUrl != null && !mediaUrl.isEmpty()
                    && BrowserEngine.isWebUrl(mediaUrl) && !mediaUrl.equals(pageUrl)) {
                currentPlayingVideoUrl = mediaUrl;
                Toast.makeText(this, "تم استخراج " + mediaType + " مباشر؛ جاري إرساله إلى Receiver…", Toast.LENGTH_LONG).show();
                castDetectedMedia(mediaUrl, "RapidAPI extraction");
            } else {
                Toast.makeText(this, message + " هبعت الرابط الأصلي للريسيفر من غير فتح متصفح Share.", Toast.LENGTH_LONG).show();
                sendPlatformLinkToReceiver(pageUrl);
            }
        }));
    }

    private void resolveSharedVideoFromBrowser(String pageUrl, int generation, int attempt) {
        if (generation != authenticatedResolveGeneration || web == null || isFinishing()) return;
        final String js = "(function(){"
                + "var out=[];function add(u){if(u&&typeof u==='string'&&/^https?:\\/\\//i.test(u)&&out.indexOf(u)<0)out.push(u);}"
                + "var vs=[].slice.call(document.querySelectorAll('video'));"
                + "vs.sort(function(a,b){return (Number(!a.paused&& !a.ended)*2+a.readyState)-(Number(!b.paused&&!b.ended)*2+b.readyState);}).reverse();"
                + "vs.forEach(function(v){add(v.currentSrc);add(v.src);[].slice.call(v.querySelectorAll('source')).forEach(function(s){add(s.src);});});"
                + "var rs=performance.getEntriesByType('resource')||[];"
                + "for(var i=rs.length-1;i>=0&&out.length<40;i--){var u=rs[i].name||'';"
                + "if(/\\.(mp4|m4v|webm|mov|m3u8|mpd)([?#]|$)/i.test(u)||/videoplayback|video_playback|mime=video|type=video|contenttype=video|bytevc|\\bavc1\\b|hevc|\\bdash\\b/i.test(u))add(u);}"
                + "return JSON.stringify(out.slice(0,40));})()";
        web.evaluateJavascript(js, value -> {
            if (generation != authenticatedResolveGeneration || isFinishing()) return;
            try {
                Object parsed = new org.json.JSONTokener(value == null ? "\"[]\"" : value).nextValue();
                String listJson = parsed == null ? "[]" : String.valueOf(parsed);
                JSONArray candidates = new JSONArray(listJson);
                for (int i = 0; i < candidates.length(); i++) {
                    String mediaUrl = candidates.optString(i, "");
                    if (!mediaUrl.isEmpty() && !mediaUrl.equals(pageUrl)
                            && !mediaUrl.startsWith("blob:") && !mediaUrl.startsWith("data:")
                            && BrowserEngine.isWebUrl(mediaUrl) && isVideoCandidate(mediaUrl)) {
                        currentPlayingVideoUrl = mediaUrl;
                        Toast.makeText(this, "تم العثور على رابط فيديو من موارد الصفحة؛ جاري إرساله للشاشة…", Toast.LENGTH_LONG).show();
                        castDetectedMedia(mediaUrl, "Browser page media capture");
                        return;
                    }
                }
            } catch (Exception ignored) { }
            // The WebView request interceptor may already have captured a CDN stream
            // even when JavaScript cannot see it in the DOM/performance resource list.
            String captured = currentPlayingVideoUrl;
            if (captured == null || captured.isEmpty() || !isVideoCandidate(captured)
                    || captured.equals(pageUrl) || captured.startsWith("blob:")
                    || captured.startsWith("data:")) {
                captured = null;
                for (int i = mediaOrder.size() - 1; i >= 0; i--) {
                    String candidate = mediaOrder.get(i);
                    if (isVideoCandidate(candidate) && !candidate.equals(pageUrl)
                            && !candidate.startsWith("blob:") && !candidate.startsWith("data:")) {
                        captured = candidate;
                        break;
                    }
                }
            }
            if (captured != null && !captured.isEmpty()) {
                currentPlayingVideoUrl = captured;
                Toast.makeText(this, "تم التقاط رابط البث من طلبات الفيديو؛ جاري إرساله للشاشة…", Toast.LENGTH_LONG).show();
                castUrl(captured);
                return;
            }
            // Poll the authenticated page for longer because social players can load streams late.
            // Never send the page URL itself.
            if (attempt < 40) {
                receiverMonitorHandler.postDelayed(() -> resolveSharedVideoFromBrowser(pageUrl, generation, attempt + 1), 500L);
            } else {
                startRemoteExtractionFallback(pageUrl, generation);
            }
        });
    }

    private void startRemoteExtractionFallback(String pageUrl, int generation) {
        if (generation != authenticatedResolveGeneration || isFinishing()) return;
        String configuredApi = prefs == null ? "" : prefs.getString("extractor_api_base", "").trim();
        if (configuredApi.isEmpty()) {
            // Do not silently send shared links to a third-party extraction service.
            // Let Receiver try its own configured resolver, then use its TV webpage fallback.
            Toast.makeText(this,
                    "لم يظهر رابط مباشر في Share؛ جاري إرسال الرابط للريسيفر ليجرب الاستخراج والتشغيل على الشاشة…",
                    Toast.LENGTH_LONG).show();
            sendPlatformLinkToReceiver(pageUrl);
            return;
        }
        Toast.makeText(this, "لم يظهر رابط مباشر محليًا؛ بجرب محرك الاستخراج الذي ضبطته…", Toast.LENGTH_LONG).show();
        runRemoteExtraction(pageUrl, generation, configuredApi);
    }

    private void runRemoteExtraction(String pageUrl, int generation, String apiBase) {
        Toast.makeText(this, "المحرك الأول لم يعثر على رابط؛ جاري تجربة محرك الاستخراج الإضافي…", Toast.LENGTH_LONG).show();
        String token = prefs == null ? "" : prefs.getString("social_engine_token", "").trim();
        PlatformExtractor.resolve(apiBase, token, pageUrl,
                android.webkit.CookieManager.getInstance().getCookie(pageUrl), (result, message) -> runOnUiThread(() -> {
            if (generation != authenticatedResolveGeneration || isFinishing()) return;
            if (result != null && result.url != null && !result.url.isEmpty()
                    && BrowserEngine.isWebUrl(result.url) && !result.url.equals(pageUrl)
                    && !result.url.startsWith("blob:") && !result.url.startsWith("data:")) {
                currentPlayingVideoUrl = result.url;
                Toast.makeText(this, "تم استخراج رابط من Social Engine؛ جاري إرساله إلى Receiver…", Toast.LENGTH_LONG).show();
                CastingManager.sendWithHeaders(receiverIp, result.url, result.headers, (success, status) -> runOnUiThread(() -> {
                    if (success) trackReceiverExtraction(receiverIp);
                    updateExtractionNotification(success ? "تم إرسال الفيديو" : "فشل إرسال الفيديو", status, false);
                }));
            } else {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                updateExtractionNotification("فشل استخراج الفيديو", message, false);
            }
        }));
    }

    private boolean isImageUrl(String value) {
        if (value == null) return false;
        try {
            Uri uri = Uri.parse(value);
            String path = uri.getPath();
            String lowerPath = path == null ? "" : path.toLowerCase(Locale.ROOT);
            String query = uri.getQuery();
            String lowerQuery = query == null ? "" : query.toLowerCase(Locale.ROOT);
            return lowerPath.endsWith(".jpg") || lowerPath.endsWith(".jpeg")
                    || lowerPath.endsWith(".png") || lowerPath.endsWith(".webp")
                    || lowerPath.endsWith(".gif") || lowerPath.endsWith(".bmp")
                    || lowerPath.endsWith(".avif") || lowerPath.endsWith(".heic")
                    || lowerPath.endsWith(".heif") || lowerPath.endsWith(".tif")
                    || lowerPath.endsWith(".tiff")
                    || lowerQuery.matches(".*(?:format|fm|type)=(?:jpg|jpeg|png|webp|gif|bmp|avif|heic|heif)(?:&.*)?")
                    || value.toLowerCase(Locale.ROOT).contains("mime=image%2f");
        } catch (Exception ignored) { return false; }
    }

    /**
     * Run the legacy Share sniffer in an attached, full-size WebView behind the app UI.
     * The user stays on the Share home screen; the browser is shown only after capture fails.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private void openSharedPageForCapture(String pageUrl, int generation) {
        if (generation != extractionGeneration || isFinishing()) return;
        if (isYouTubeUrl(pageUrl)) {
            updateExtractionNotification("YouTube", "سيتم تمرير الرابط إلى مسار SmartTube أو تطبيق YouTube على الشاشة.", false);
            sendPlatformLinkToReceiver(pageUrl);
            return;
        }
        destroySharedCaptureWebView();
        pendingExternalShareCapture = true;
        sharedCaptureSent = false;
        // Instagram and Threads: start direct extractors immediately in parallel with the hidden page.
        // This avoids waiting for the legacy WebView timeout before attempting a direct stream.
        final boolean fastSocialShare = isInstagramOrThreadsUrl(pageUrl);
        if (fastSocialShare) startConfiguredFallbackExtractors(pageUrl, generation);
        synchronized (mediaOrder) {
            media.clear(); mediaOrder.clear(); mediaRequestHeaders.clear();
            mediaTitles.clear(); mediaPosters.clear();
        }
        lastPageMediaTitle = "";
        lastPageMediaPoster = "";
        currentPlayingVideoUrl = "";
        updateExtractionNotification("التقاط الفيديو في الخلفية",
                "جاري فحص صفحة المشاركة وإرسال أول رابط فيديو صالح إلى الشاشة…", true);

        runOnUiThread(() -> {
            if (generation != extractionGeneration || isFinishing() || shellOverlay == null) return;
            try {
                WebView capture = new WebView(this);
                sharedCaptureWebView = capture;
                sharedCaptureGeneration = generation;
                BrowserEngine.configure(capture);
                WebSettings settings = capture.getSettings();
                settings.setJavaScriptEnabled(true);
                settings.setDomStorageEnabled(true);
                settings.setDatabaseEnabled(true);
                settings.setMediaPlaybackRequiresUserGesture(false);
                settings.setUseWideViewPort(true);
                settings.setLoadWithOverviewMode(true);
                settings.setUserAgentString("Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36");
                CookieManager cookies = CookieManager.getInstance();
                cookies.setAcceptCookie(true);
                cookies.setAcceptThirdPartyCookies(capture, true);
                capture.addJavascriptInterface(new LegacyMediaCaptureBridge(), "AboEzzatBridge");
                capture.setBackgroundColor(Color.BLACK);
                capture.setAlpha(0.01f);
                capture.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                capture.setWebChromeClient(new WebChromeClient());
                capture.setWebViewClient(new WebViewClient() {
                    @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                        String requestUrl = request == null || request.getUrl() == null
                                ? "" : request.getUrl().toString();
                        try {
                            if (prefs != null && prefs.getBoolean("browser_adblock", true)
                                    && isKnownAdRequest(requestUrl)) {
                                return new WebResourceResponse("text/plain", "UTF-8",
                                        new ByteArrayInputStream(new byte[0]));
                            }
                            if (BrowserEngine.isWebUrl(requestUrl)) {
                                detectMedia(requestUrl, request.getRequestHeaders());
                                // Classic Share sniffed the actual CDN request, not only the
                                // HTML5 currentSrc. Restore that path for ACTION_SEND links:
                                // Facebook and X often expose a playable stream only here.
                                if (pendingExternalShareCapture
                                        && view == sharedCaptureWebView
                                        && sharedCaptureGeneration == generation
                                        && !sharedCaptureSent
                                        && isVideoCandidate(requestUrl)
                                        && !isObviousNonVideoMedia(requestUrl)) {
                                    final String interceptedVideoUrl = requestUrl;
                                    final java.util.Map<String, String> interceptedHeaders =
                                            new java.util.LinkedHashMap<>(request.getRequestHeaders());
                                    runOnUiThread(() -> {
                                        if (generation != extractionGeneration
                                                || view != sharedCaptureWebView
                                                || sharedCaptureSent
                                                || !pendingExternalShareCapture) return;
                                        sharedCaptureSent = true;
                                        pendingExternalShareCapture = false;
                                        updateExtractionNotification("تم التقاط رابط الفيديو",
                                                "قنص Share رابط البث من طلبات الصفحة القديمة؛ جاري إرساله إلى Receiver…", true);
                                        destroySharedCaptureWebView();
                                        castExtractedUrlSilently(interceptedVideoUrl, generation, interceptedHeaders);
                                    });
                                }
                            }
                        } catch (Exception ignored) { }
                        return super.shouldInterceptRequest(view, request);
                    }
                    @Override public void onPageFinished(WebView view, String loadedUrl) {
                        super.onPageFinished(view, loadedUrl);
                        if (generation != extractionGeneration || view != sharedCaptureWebView) return;
                        // Use the same proven legacy play() hook as the visible browser.
                        // Without this, background shares only poll for already-playing
                        // videos and miss players that expose their stream during play().
                        installLegacyMediaCaptureHooks(view);
                        scanPageMediaAndSkipAds(view);
                        scanSharedCapturePage(view, generation);
                    }
                });
                // Keep a real viewport so social sites initialize their player and CDN requests.
                shellOverlay.addView(capture, 0, new FrameLayout.LayoutParams(-1, -1));
                capture.loadUrl(pageUrl);

                sharedCaptureFinishRunnable = () -> {
                    if (generation != extractionGeneration || isFinishing() || sharedCaptureSent) return;
                    // A CDN request alone is not proof that the active video was captured.
                    // Always end the hidden WebView session at timeout and run configured
                    // extractors if the active-player bridge did not confirm a playable URL.
                    boolean sawVideoRequests = hasCapturedVideoMedia();
                    destroySharedCaptureWebView();
                    pendingExternalShareCapture = false;
                    updateExtractionNotification(
                            sawVideoRequests ? "تم رصد مصادر دون تأكيد الفيديو" : "لم ينجح الالتقاط المباشر",
                            sawVideoRequests
                                    ? "تم رصد طلبات فيديو، لكن لم يتم تأكيد رابط التشغيل النشط. جاري تجربة المحركات الاحتياطية…"
                                    : "لم يظهر بث فيديو مباشر بعد فحص الصفحة. جاري تجربة المحركات الاحتياطية…",
                            true);
                    if (!fastSocialShare) startConfiguredFallbackExtractors(pageUrl, generation);
                };
                receiverMonitorHandler.postDelayed(sharedCaptureFinishRunnable, 5000L);
            } catch (Exception error) {
                destroySharedCaptureWebView();
                pendingExternalShareCapture = false;
                updateExtractionNotification("تعذّر تشغيل الالتقاط الخلفي",
                        "تعذّر تشغيل الالتقاط في الخلفية. افتح الرابط يدويًا من المتصفح إذا أردت المحاولة مرة أخرى.", false);
            }
        });
    }

    private void scanSharedCapturePage(WebView view, int generation) {
        if (view == null || view != sharedCaptureWebView || generation != extractionGeneration) return;
        // Background shares use the active-visible-video scan below; do not hook every play()
        // call because social pages also autoplay advertisements and preview clips.
        String js = "(function(){try{var vs=document.querySelectorAll('video');var best=null;var bestArea=0;"
                + "for(var i=0;i<vs.length;i++){var v=vs[i];var r=v.getBoundingClientRect();"
                + "var visible=r.width>80&&r.height>60&&r.bottom>0&&r.right>0&&r.top<innerHeight&&r.left<innerWidth;"
                + "var ad=!!v.closest('[class*=\\\"ad-\\\"],[id*=\\\"ad-\\\"],[data-ad-preview]');"
                + "var active=!v.paused&&!v.ended&&v.currentTime>0&&v.readyState>=2;"
                + "var area=Math.min(r.width,innerWidth)*Math.min(r.height,innerHeight);"
                + "var hasSource=!!(v.currentSrc||v.src);"
                + "if(visible&&!ad&&hasSource&&v.readyState>=1&&!active){try{v.muted=true;var attempt=v.play();if(attempt&&attempt.catch)attempt.catch(function(){});}catch(e){}}"
                + "if(visible&&!ad&&active&&area>bestArea){best=v;bestArea=area;}}"
                + "if(best){var u=best.currentSrc||best.src||'';"
                + "if(!/^https?:/i.test(u)){var entries=performance.getEntriesByType('resource');var now=performance.now();"
                + "for(var j=entries.length-1;j>=0;j--){var x=entries[j].name||'';"
                + "var fresh=now-entries[j].startTime<90000;"
                + "var stream=/\\.(mp4|m3u8|mpd|webm)(?:[?#]|$)|video_playback|\\/videoplayback|\\/ext_tw_video\\/|\\/amplify_video\\/|\\/tweet_video\\/|\\/v\\/t(15|16|39|42)\\./i.test(x);"
                + "if(fresh&&stream&&/^https?:/i.test(x)){u=x;break;}}}"
                + "if(/^https?:/i.test(u)&&window.AboEzzatBridge)"
                + "window.AboEzzatBridge.onActiveVideoFound(u,document.title||'',best.poster||'');}"
                + "}catch(e){}})()";
        try { view.evaluateJavascript(js, null); } catch (Exception ignored) { }
        receiverMonitorHandler.postDelayed(() -> {
            if (generation == extractionGeneration && view == sharedCaptureWebView && !sharedCaptureSent) {
                scanSharedCapturePage(view, generation);
            }
        }, 1200L);
    }

    private void destroySharedCaptureWebView() {
        if (sharedCaptureFinishRunnable != null) {
            receiverMonitorHandler.removeCallbacks(sharedCaptureFinishRunnable);
            sharedCaptureFinishRunnable = null;
        }
        WebView old = sharedCaptureWebView;
        sharedCaptureWebView = null;
        if (old != null) {
            try { old.stopLoading(); } catch (Exception ignored) { }
            try { if (shellOverlay != null) shellOverlay.removeView(old); } catch (Exception ignored) { }
            try { old.removeJavascriptInterface("AboEzzatBridge"); } catch (Exception ignored) { }
            try { old.destroy(); } catch (Exception ignored) { }
        }
    }

    private void sendPlatformLinkToReceiver(String url) {
        // Prefer the receiver explicitly selected by the user. Only discover when none is saved.
        if (receiverIp != null && !receiverIp.trim().isEmpty()) {
            castUrl(url);
            return;
        }
        pendingPlatformUrl = url;
        discoverReceiverInBackground();
    }

    private boolean isDirectPlatformUrl(String value) {
        if (isYouTubeUrl(value)) return true;
        if (value == null || value.trim().isEmpty()) return false;
        try {
            Uri uri = Uri.parse(value.trim());
            String host = uri.getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("tiktok.com") || host.endsWith(".tiktok.com")
                    || host.equals("instagram.com") || host.endsWith(".instagram.com")
                    || host.equals("threads.net") || host.endsWith(".threads.net")
                    || host.equals("threads.com") || host.endsWith(".threads.com")
                    || host.equals("facebook.com") || host.endsWith(".facebook.com")
                    || host.equals("fb.watch") || host.endsWith(".fb.watch")
                    || host.equals("fb.me") || host.endsWith(".fb.me")
                    || host.equals("m.facebook.com") || host.equals("lm.facebook.com")
                    || host.equals("x.com") || host.endsWith(".x.com")
                    || host.equals("twitter.com") || host.endsWith(".twitter.com")
                    || host.equals("vimeo.com") || host.endsWith(".vimeo.com")
                    || host.equals("twitch.tv") || host.endsWith(".twitch.tv")
                    || host.equals("clips.twitch.tv")
                    || host.equals("dailymotion.com") || host.endsWith(".dailymotion.com")
                    || host.equals("reddit.com") || host.endsWith(".reddit.com")
                    || host.equals("redd.it")
                    || host.equals("snapchat.com") || host.endsWith(".snapchat.com")
                    || host.equals("streamable.com") || host.endsWith(".streamable.com")
                    || host.equals("rumble.com") || host.endsWith(".rumble.com")
                    || host.equals("bilibili.com") || host.endsWith(".bilibili.com")
                    || host.equals("pinterest.com") || host.endsWith(".pinterest.com")
                    || host.equals("likee.video") || host.endsWith(".likee.video")
                    || host.equals("kick.com") || host.endsWith(".kick.com")
                    || host.equals("odysee.com") || host.endsWith(".odysee.com");
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean isYouTubeUrl(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            Uri uri = Uri.parse(value.trim());
            String host = uri.getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("youtu.be")
                    || host.equals("youtube.com")
                    || host.endsWith(".youtube.com")
                    || host.equals("youtube-nocookie.com")
                    || host.endsWith(".youtube-nocookie.com");
        } catch (Exception ignored) {
            return false;
        }
    }

    private void acceptSharedMedia(java.util.List<Uri> streams) {
        // Validate and de-duplicate the incoming share before replacing the user's queue.
        // Some apps send duplicate EXTRA_STREAM + ClipData entries or an empty URI.
        java.util.LinkedHashSet<Uri> incoming = new java.util.LinkedHashSet<>();
        if (streams != null) {
            for (Uri uri : streams) {
                if (uri == null) continue;
                String scheme = uri.getScheme();
                if (!"content".equalsIgnoreCase(scheme) && !"file".equalsIgnoreCase(scheme)) continue;
                incoming.add(uri);
            }
        }
        if (incoming.isEmpty()) {
            Toast.makeText(this, "المشاركة لا تحتوي على ملفات قابلة للفتح؛ قائمة التشغيل الحالية محفوظة", Toast.LENGTH_LONG).show();
            return;
        }

        // Keep only URIs that this app can actually open now. A few share providers
        // hand out stale or write-only content URIs; queuing those would make the TV
        // receive a URL that can never be served. Do not replace the current queue
        // unless at least one incoming item is readable.
        java.util.ArrayList<Uri> readable = new java.util.ArrayList<>();
        for (Uri uri : incoming) {
            try {
                getContentResolver().takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
                // ACTION_SEND grants are often temporary; use the granted URI for this session.
            }
            try (android.content.res.AssetFileDescriptor descriptor =
                         getContentResolver().openAssetFileDescriptor(uri, "r")) {
                if (descriptor != null) readable.add(uri);
            } catch (Exception unreadable) {
                android.util.Log.w("AboEzzatShare", "Shared media URI is not readable: " + uri, unreadable);
            }
        }
        if (readable.isEmpty()) {
            Toast.makeText(this,
                    "التطبيق المرسل لم يمنح إذن قراءة الملفات؛ قائمة التشغيل الحالية محفوظة",
                    Toast.LENGTH_LONG).show();
            return;
        }

        localMediaQueue.clear();
        localMediaQueue.addAll(readable);
        currentLocalMediaIndex = 0;
        selectedMediaUri = localMediaQueue.get(0);
        // Persist the queue/index just like files selected through the document picker.
        saveUriQueue("local_media_queue", localMediaQueue);
        prefs.edit().putInt("local_media_index", 0).apply();

        showHome();
        Toast.makeText(this, "تم استلام " + localMediaQueue.size() + " ملف؛ جاري تجهيز الإرسال", Toast.LENGTH_SHORT).show();
        playSelectedLocalMedia();
    }

    private int dp(float n) {
        return (int)(n * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable shape(int color, int stroke, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        t.setPadding(dp(2), dp(2), dp(2), dp(2));
        return t;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h));
    }

    private void buildShell() {
        shellOverlay = new FrameLayout(this);
        shellOverlay.setBackgroundColor(BG);
        root = column();
        root.setBackgroundColor(BG);
        header = column();
        header.setPadding(dp(18), dp(12), dp(18), dp(12));
        header.setBackgroundColor(BG);
        LinearLayout brandRow = row();
        TextView logo = text("▶", 24, GOLD, true);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(shape(PANEL2, GOLD, 15));
        brandRow.addView(logo, lp(48,48));
        LinearLayout brandText = column();
        brandText.setPadding(dp(12),0,0,0);
        brandText.addView(text("Abo Ezzat Cast", 19, WHITE, true));
        brandText.addView(text("SHARE NEW  •  النسخة المطوّرة", 11, MUTED, false));
        brandRow.addView(brandText, new LinearLayout.LayoutParams(0, -2, 1));
        TextView receiver = button("☰", PANEL2, WHITE);
        receiver.setContentDescription("القائمة");
        receiver.setOnClickListener(v -> showToolsMenu());
        brandRow.addView(receiver, lp(46,44));
        header.addView(brandRow);
        connectionLabel = text("", 12, MUTED, false);
        connectionLabel.setPadding(dp(4),dp(8),0,0);
        header.addView(connectionLabel);
        root.addView(header);
        contentFrame = new FrameLayout(this);
        content = column();
        contentFrame.addView(content, new FrameLayout.LayoutParams(-1,-1));
        root.addView(contentFrame, new LinearLayout.LayoutParams(-1,0,1));
        bottom = row();
        bottom.setPadding(dp(5),dp(7),dp(5),dp(7));
        bottom.setBackgroundColor(PANEL);
        root.addView(bottom, lp(-1,64));
        nav("⌂\nالرئيسية", "home");
        nav("▣\nالوسائط", "media");
        nav("☆\nالمكتبة", "library");
        refreshConnectionLabel();
        shellOverlay.addView(root, new FrameLayout.LayoutParams(-1, -1));
        buildSideDrawer();
        installDrawerGestures();
    }

    private TextView button(String label, int color, int fg) {
        TextView b = text(label, 14, fg, true);
        b.setGravity(Gravity.CENTER);
        b.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        b.setIncludeFontPadding(false);
        b.setContentDescription(label);
        b.setBackground(shape(color, color == PANEL ? 0 : PANEL2, 13));
        b.setPadding(dp(12),dp(8),dp(12),dp(8));
        b.setClickable(true);
        b.setFocusable(true);
        // Keep focus clearly visible when navigating with an Android TV / Fire TV remote.
        b.setOnFocusChangeListener((v, focused) ->
                v.setBackground(shape(focused ? PANEL2 : color,
                        focused ? BLUE : (color == PANEL ? 0 : PANEL2), 13)));
        return b;
    }

    private void nav(String label, String page) {
        TextView b = text(label, 11, MUTED, true);
        b.setGravity(Gravity.CENTER);
        b.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        b.setIncludeFontPadding(false);
        b.setContentDescription(label.replace("\n", " "));
        bottom.addView(b, new LinearLayout.LayoutParams(0,-1,1));
        b.setClickable(true);
        b.setFocusable(true);
        b.setPadding(dp(2), dp(3), dp(2), dp(3));
        b.setBackground(shape(PANEL, 0, 10));
        b.setOnFocusChangeListener((v, focused) ->
                v.setBackground(shape(focused ? PANEL2 : PANEL,
                        focused ? BLUE : 0, 10)));
        b.setOnClickListener(v -> {
            if ("home".equals(page)) showHome();
            else if ("browser".equals(page)) showBrowser();
            else if ("media".equals(page)) showMedia();
            else showLibrary();
        });
    }

    private void buildSideDrawer() {
        drawerScrim = new View(this);
        drawerScrim.setBackgroundColor(0x99000000);
        drawerScrim.setVisibility(View.GONE);
        drawerScrim.setOnClickListener(v -> closeSideDrawer());
        shellOverlay.addView(drawerScrim, new FrameLayout.LayoutParams(-1, -1));

        drawerPanel = column();
        drawerPanel.setPadding(dp(16), dp(22), dp(16), dp(18));
        drawerPanel.setBackgroundColor(Color.rgb(30, 30, 36));
        drawerPanel.setElevation(dp(20));
        drawerPanel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        FrameLayout.LayoutParams drawerLp = new FrameLayout.LayoutParams(dp(300), -1, Gravity.RIGHT | Gravity.TOP);
        shellOverlay.addView(drawerPanel, drawerLp);
        drawerPanel.setTranslationX(dp(310));

        LinearLayout brand = row();
        TextView mark = text("▶", 24, GOLD, true);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(shape(PANEL2, GOLD, 14));
        brand.addView(mark, lp(48, 48));
        LinearLayout brandText = column();
        brandText.setPadding(dp(10), 0, 0, 0);
        brandText.addView(text("Abo Ezzat Cast", 17, WHITE, true), lp(-1, 27));
        brandText.addView(text("القائمة الرئيسية", 11, MUTED, false), lp(-1, 22));
        brand.addView(brandText, new LinearLayout.LayoutParams(0, -2, 1));
        drawerPanel.addView(brand, lp(-1, 52));

        ScrollView scroll = new ScrollView(this);
        LinearLayout items = column();
        String[][] entries = {
            {"🌐", "المتصفح وقناص الفيديو", "browser"},
            {"📡", "جهاز الاستقبال", "receiver"},
            {"📤", "نقل الملفات بين الأجهزة", "transfer"},
            {"📁", "وسائط الهاتف", "phone_media"},
            {"📺", "تشغيل IPTV", "iptv"},
            {"🕒", "الوسائط الأخيرة", "recent"},
            {"📑", "قائمة التشغيل", "playlist"},
            {"🎞️", "الوسائط المحفوظة", "saved_media"},
            {"⭐", "العلامات المرجعية", "bookmarks"},
            {"📜", "سجل التصفح", "history"},
            {"🔥", "المواقع الأكثر زيارة", "popular"},
            {"📥", "التنزيلات", "downloads"},
            {"⚙️", "الإعدادات", "settings"},
            {"💾", "نسخة احتياطية واستعادة", "backup"},
            {"🚪", "خروج", "exit"}
        };
        for (String[] entry : entries) {
            LinearLayout item = row();
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(12), dp(4), dp(12), dp(4));
            item.setBackground(shape(PANEL, PANEL2, 12));
            TextView icon = text(entry[0], 21, GOLD, true);
            icon.setGravity(Gravity.CENTER);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            item.addView(icon, lp(38, 44));
            TextView title = text(entry[1], 13, "exit".equals(entry[2]) ? Color.rgb(255, 100, 100) : WHITE, true);
            title.setGravity(Gravity.CENTER_VERTICAL);
            item.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
            LinearLayout.LayoutParams itemLp = lp(-1, 48);
            itemLp.bottomMargin = dp(5);
            items.addView(item, itemLp);
            item.setContentDescription(entry[1]);
            item.setFocusable(true);
            // Make keyboard / Android TV remote focus visible in the side drawer.
            item.setOnFocusChangeListener((v, focused) ->
                    v.setBackground(shape(focused ? PANEL2 : PANEL,
                            focused ? BLUE : PANEL2, 12)));
            item.setOnClickListener(v -> handleDrawerItem(entry[2]));
        }
        scroll.addView(items);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(-1, 0, 1);
        scrollLp.topMargin = dp(4);
        drawerPanel.addView(scroll, scrollLp);
    }

    private void openSideDrawer() {
        if (drawerPanel == null || drawerScrim == null || drawerScrim.getVisibility() == View.VISIBLE) return;
        drawerScrim.setVisibility(View.VISIBLE);
        drawerPanel.animate().translationX(0).setDuration(220).start();
    }

    private void closeSideDrawer() {
        if (drawerPanel == null || drawerScrim == null || drawerScrim.getVisibility() != View.VISIBLE) return;
        drawerPanel.animate().translationX(dp(310)).setDuration(180).withEndAction(() -> {
            if (drawerScrim != null) drawerScrim.setVisibility(View.GONE);
        }).start();
    }

    private void installDrawerGestures() {
        View.OnTouchListener listener = (v, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                drawerTouchStartX = event.getRawX();
                drawerTouchStartY = event.getRawY();
                drawerGestureTracking = drawerTouchStartX > getResources().getDisplayMetrics().widthPixels - dp(36)
                        || (drawerScrim != null && drawerScrim.getVisibility() == View.VISIBLE);
                return false;
            }
            if (event.getAction() == android.view.MotionEvent.ACTION_UP && drawerGestureTracking) {
                float dx = event.getRawX() - drawerTouchStartX;
                float dy = event.getRawY() - drawerTouchStartY;
                if (Math.abs(dx) > dp(70) && Math.abs(dx) > Math.abs(dy) * 1.25f) {
                    if (dx < 0) openSideDrawer(); else closeSideDrawer();
                }
                drawerGestureTracking = false;
            }
            return false;
        };
        contentFrame.setOnTouchListener(listener);
        header.setOnTouchListener(listener);
        shellOverlay.setOnTouchListener(listener);
    }

    private void handleDrawerItem(String key) {
        closeSideDrawer();
        if ("browser".equals(key)) showBrowser();
        else if ("phone_media".equals(key)) openLocalMediaPicker();
        else if ("iptv".equals(key)) showIptvDialog();
        else if ("recent".equals(key)) showRecentCastDialog();
        else if ("playlist".equals(key)) showLocalPlaylist();
        else if ("saved_media".equals(key)) showSavedMedia();
        else if ("bookmarks".equals(key)) showLibrary("bookmarks");
        else if ("history".equals(key)) showLibrary("history");
        else if ("popular".equals(key)) showPopularSites();
        else if ("downloads".equals(key)) openDownloads();
        else if ("receiver".equals(key)) showReceiverPicker();
        else if ("transfer".equals(key)) showTransferCenter();
        else if ("settings".equals(key)) showAppSettings();
        else if ("backup".equals(key)) showBackupOptions();
        else if ("exit".equals(key)) finish();
    }


    private void updateTransferQr(String invite) {
        if (transferQrView == null) return;
        if (invite == null || !invite.startsWith("aboadamshare://pair?")) {
            transferQrView.setImageDrawable(null);
            transferQrView.setVisibility(View.GONE);
            return;
        }
        try {
            java.util.EnumMap<EncodeHintType, Object> hints = new java.util.EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 2);
            BitMatrix matrix = new MultiFormatWriter().encode(invite, BarcodeFormat.QR_CODE, 512, 512, hints);
            Bitmap bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
            for (int y = 0; y < 512; y++) {
                for (int x = 0; x < 512; x++) bitmap.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
            }
            transferQrView.setImageBitmap(bitmap);
            transferQrView.setVisibility(View.VISIBLE);
        } catch (Exception error) {
            transferQrView.setImageDrawable(null);
            transferQrView.setVisibility(View.GONE);
            Log.w("AboAdamShare", "Could not generate pairing QR", error);
        }
    }

    private void showTransferCenter() {
        hideKeyboard();
        if (browserTools != null) browserTools.setVisibility(View.GONE);
        header.setVisibility(View.VISIBLE);
        bottom.setVisibility(View.VISIBLE);
        currentPage = "transfer";
        resetContent();

        ScrollView scroll = new ScrollView(this);
        LinearLayout page = column();
        page.setPadding(dp(18), dp(18), dp(18), dp(24));
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scroll.addView(page);
        content.addView(scroll, lp(-1, -1));

        page.addView(text("نقل الملفات بين الأجهزة", 21, WHITE, true), lp(-1, 42));
        TextView description = text("استقبال الملفات عبر شبكة Wi‑Fi المحلية بتشفير AES‑GCM والتحقق من سلامة كل ملف ببصمة SHA‑256.", 13, MUTED, false);
        description.setGravity(Gravity.TOP | Gravity.RIGHT);
        description.setPadding(0, dp(4), 0, dp(14));
        page.addView(description, lp(-1, -2));

        LinearLayout statusCard = column();
        statusCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        statusCard.setBackground(shape(PANEL, PANEL2, 14));
        statusCard.addView(text("حالة الاستقبال", 14, GOLD, true), lp(-1, 28));
        SharedPreferences transferPrefs = getSharedPreferences("transfer_service_state", MODE_PRIVATE);
        boolean receiverRunning = transferPrefs.getBoolean("running", false);
        transferStatusView = text(receiverRunning
                ? "الاستقبال يعمل على " + transferPrefs.getString("host", "") + ":" + transferPrefs.getInt("port", 0)
                : "الاستقبال متوقف", 13, WHITE, false);
        transferStatusView.setTextIsSelectable(true);
        statusCard.addView(transferStatusView, lp(-1, -2));
        transferProgressBar = new android.widget.ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        transferProgressBar.setMax(1000);
        transferProgressBar.setProgress(0);
        LinearLayout.LayoutParams transferProgressLp = lp(-1, 8);
        transferProgressLp.topMargin = dp(10);
        statusCard.addView(transferProgressBar, transferProgressLp);
        LinearLayout actions = row();
        TextView start = button("بدء الاستقبال", BLUE, WHITE);
        TextView stop = button("إيقاف", PANEL2, WHITE);
        actions.addView(start, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(0, dp(48), 1);
        stopLp.setMargins(dp(8), 0, 0, 0);
        actions.addView(stop, stopLp);
        LinearLayout.LayoutParams actionsLp = lp(-1, 48);
        actionsLp.topMargin = dp(12);
        statusCard.addView(actions, actionsLp);
        page.addView(statusCard, lp(-1, -2));

        LinearLayout inviteCard = column();
        inviteCard.setPadding(dp(14), dp(14), dp(14), dp(14));
        inviteCard.setBackground(shape(PANEL, PANEL2, 14));
        inviteCard.addView(text("رابط الاقتران الآمن", 14, GOLD, true), lp(-1, 28));
        transferInviteView = text(receiverRunning
                ? transferPrefs.getString("invite", "رمز الاقتران غير متاح")
                : "ابدأ الاستقبال لإنشاء رمز اقتران جديد. شارك الرمز مع الجهاز المرسل فقط.", 11, WHITE, false);
        transferInviteView.setTextIsSelectable(true);
        transferInviteView.setGravity(Gravity.TOP | Gravity.LEFT);
        transferInviteView.setPadding(dp(8), dp(8), dp(8), dp(8));
        transferInviteView.setBackground(shape(BG, PANEL2, 8));
        inviteCard.addView(transferInviteView, lp(-1, -2));
        transferQrView = new ImageView(this);
        transferQrView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        transferQrView.setAdjustViewBounds(true);
        transferQrView.setContentDescription("رمز QR للاقتران الآمن");
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(dp(220), dp(220));
        qrLp.gravity = Gravity.CENTER_HORIZONTAL;
        qrLp.topMargin = dp(12);
        inviteCard.addView(transferQrView, qrLp);
        updateTransferQr(receiverRunning ? transferPrefs.getString("invite", "") : "");
        TextView copy = button("نسخ رابط الاقتران", PANEL2, WHITE);
        LinearLayout.LayoutParams copyLp = lp(-1, 46);
        copyLp.topMargin = dp(10);
        inviteCard.addView(copy, copyLp);
        copy.setOnClickListener(v -> {
            String invite = transferInviteView == null ? "" : transferInviteView.getText().toString();
            if (!invite.startsWith("aboadamshare://")) {
                Toast.makeText(this, "ابدأ الاستقبال أولاً", Toast.LENGTH_SHORT).show();
                return;
            }
            android.content.ClipboardManager clipboard =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("AboAdam Share pairing", invite));
                Toast.makeText(this, "تم نسخ رابط الاقتران. لا تشاركه إلا مع جهازك الآخر.", Toast.LENGTH_LONG).show();
            }
        });

        TextView shareInvite = button("مشاركة رابط الاقتران", PANEL2, WHITE);
        LinearLayout.LayoutParams shareInviteLp = lp(-1, 46);
        shareInviteLp.topMargin = dp(8);
        inviteCard.addView(shareInvite, shareInviteLp);
        shareInvite.setOnClickListener(v -> {
            String invite = transferInviteView == null ? "" : transferInviteView.getText().toString();
            if (!invite.startsWith("aboadamshare://")) {
                Toast.makeText(this, "ابدأ الاستقبال أولاً", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT, invite);
            startActivity(Intent.createChooser(share, "مشاركة رابط اقتران AboAdam Share"));
        });
        LinearLayout.LayoutParams inviteLp = lp(-1, -2);
        inviteLp.topMargin = dp(12);
        page.addView(inviteCard, inviteLp);

        TextView sendFiles = button("إرسال ملفات إلى جهاز آخر", PANEL2, WHITE);
        LinearLayout.LayoutParams sendFilesLp = lp(-1, 48);
        sendFilesLp.topMargin = dp(12);
        page.addView(sendFiles, sendFilesLp);
        sendFiles.setOnClickListener(v -> {
            EditText inviteInput = new EditText(this);
            inviteInput.setSingleLine(true);
            inviteInput.setTextSize(12);
            inviteInput.setTextColor(WHITE);
            inviteInput.setHintTextColor(MUTED);
            inviteInput.setHint("الصق رابط aboadamshare://pair هنا");
            inviteInput.setText(pendingTransferInvite);
            new AlertDialog.Builder(this)
                    .setTitle("الاقتران بالجهاز المستقبِل")
                    .setMessage("انسخ رابط الاقتران من الجهاز الآخر والصقه هنا. الرابط يحتوي مفتاحًا سريًا؛ لا تشاركه إلا مع جهازك.")
                    .setView(inviteInput)
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton("اختيار الملفات", (dialog, which) -> {
                        pendingTransferInvite = inviteInput.getText().toString().trim();
                        try {
                            android.net.Uri parsed = android.net.Uri.parse(pendingTransferInvite);
                            if (!"aboadamshare".equals(parsed.getScheme())
                                    || !"pair".equals(parsed.getHost())) {
                                throw new IllegalArgumentException("رابط الاقتران غير صالح");
                            }
                            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                            picker.addCategory(Intent.CATEGORY_OPENABLE);
                            picker.setType("*/*");
                            picker.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                            picker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                            startActivityForResult(picker, PICK_TRANSFER_FILES_REQUEST);
                        } catch (Exception error) {
                            Toast.makeText(this, "رابط الاقتران غير صالح", Toast.LENGTH_LONG).show();
                        }
                    }).show();
        });

        TextView sendFolder = button("إرسال مجلد كامل مع المجلدات الفرعية", PANEL2, WHITE);
        LinearLayout.LayoutParams sendFolderLp = lp(-1, 48);
        sendFolderLp.topMargin = dp(8);
        page.addView(sendFolder, sendFolderLp);
        sendFolder.setOnClickListener(v -> {
            EditText inviteInput = new EditText(this);
            inviteInput.setSingleLine(true);
            inviteInput.setTextSize(12);
            inviteInput.setTextColor(WHITE);
            inviteInput.setHintTextColor(MUTED);
            inviteInput.setHint("الصق رابط aboadamshare://pair هنا");
            inviteInput.setText(pendingTransferInvite);
            new AlertDialog.Builder(this)
                    .setTitle("إرسال مجلد")
                    .setMessage("الصق رابط الاقتران من الجهاز المستقبِل، ثم اختر المجلد المطلوب. سيتم الحفاظ على بنية المجلدات الفرعية.")
                    .setView(inviteInput)
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton("اختيار المجلد", (dialog, which) -> {
                        pendingTransferInvite = inviteInput.getText().toString().trim();
                        try {
                            android.net.Uri parsed = android.net.Uri.parse(pendingTransferInvite);
                            if (!"aboadamshare".equals(parsed.getScheme())
                                    || !"pair".equals(parsed.getHost())) {
                                throw new IllegalArgumentException("رابط الاقتران غير صالح");
                            }
                            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                            picker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                            startActivityForResult(picker, PICK_TRANSFER_FOLDER_REQUEST);
                        } catch (Exception error) {
                            Toast.makeText(this, "رابط الاقتران غير صالح", Toast.LENGTH_LONG).show();
                        }
                    }).show();
        });

        TextView note = text("ملاحظة: يمكن إرسال الملفات باختيارها بعد لصق رابط الاقتران من الجهاز المستقبِل. يظل النقل محليًا ومشفّرًا، ويجب أن يكون الجهازان على نفس شبكة Wi‑Fi.", 12, MUTED, false);
        note.setGravity(Gravity.TOP | Gravity.RIGHT);
        note.setPadding(0, dp(12), 0, 0);
        page.addView(note, lp(-1, -2));

        start.setOnClickListener(v -> {
            SharedPreferences state = getSharedPreferences("transfer_service_state", MODE_PRIVATE);
            if (state.getBoolean("running", false)) {
                Toast.makeText(this, "الاستقبال يعمل بالفعل", Toast.LENGTH_SHORT).show();
                return;
            }
            transferStatusView.setText("جارٍ تشغيل الاستقبال الآمن...");
            com.aboezzat.share.transfer.TransferForegroundService.start(this);
        });
        stop.setOnClickListener(v -> com.aboezzat.share.transfer.TransferForegroundService.stop(this));
    }

    private void showBackupOptions() {
        new AlertDialog.Builder(this).setTitle("النسخ الاحتياطي والاستعادة")
                .setItems(new String[]{"تصدير نسخة احتياطية", "استعادة نسخة احتياطية"}, (dialog, which) -> {
                    if (which == 0) {
                        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("application/json");
                        intent.putExtra(Intent.EXTRA_TITLE, "AboEzzat-Share-backup.json");
                        startActivityForResult(intent, CREATE_BACKUP_REQUEST);
                    } else {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("*/*");
                        startActivityForResult(intent, RESTORE_BACKUP_REQUEST);
                    }
                }).setNegativeButton("إلغاء", null).show();
    }

    private JSONObject createBackupJson() throws org.json.JSONException {
        JSONObject backup = new JSONObject();
        backup.put("format", "AboEzzatShareBackup");
        backup.put("version", 1);
        for (String key : new String[]{"bookmarks", "history", "saved_media_urls", "recent_cast_urls", "local_media_queue", "slideshow_queue", "custom_sites_json"}) {
            backup.put(key, prefs.getString(key, key.endsWith("_queue") || key.equals("history") || key.equals("bookmarks") || key.equals("saved_media_urls") || key.equals("recent_cast_urls") || key.equals("custom_sites_json") ? "[]" : ""));
        }
        backup.put("local_media_index", prefs.getInt("local_media_index", 0));
        backup.put("slideshow_index", prefs.getInt("slideshow_index", 0));
        return backup;
    }

    private void exportBackup(Uri destination) {
        try (OutputStream out = getContentResolver().openOutputStream(destination, "wt")) {
            if (out == null) throw new java.io.IOException("تعذر فتح ملف النسخة");
            out.write(createBackupJson().toString(2).getBytes(StandardCharsets.UTF_8));
            out.flush();
            Toast.makeText(this, "تم تصدير النسخة الاحتياطية", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "فشل تصدير النسخة: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void importBackup(Uri source) {
        try (InputStream in = getContentResolver().openInputStream(source)) {
            if (in == null) throw new java.io.IOException("تعذر قراءة الملف");
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int count;
            while ((count = in.read(chunk)) != -1) buffer.write(chunk, 0, count);
            JSONObject backup = new JSONObject(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
            if (!"AboEzzatShareBackup".equals(backup.optString("format"))) throw new IllegalArgumentException("الملف ليس نسخة احتياطية متوافقة");
            SharedPreferences.Editor edit = prefs.edit();
            for (String key : new String[]{"bookmarks", "history", "saved_media_urls", "recent_cast_urls", "local_media_queue", "slideshow_queue", "custom_sites_json"}) {
                String value = backup.optString(key, "[]");
                new JSONArray(value);
                edit.putString(key, value);
            }
            edit.putInt("local_media_index", Math.max(0, backup.optInt("local_media_index", 0)));
            edit.putInt("slideshow_index", Math.max(0, backup.optInt("slideshow_index", 0)));
            // Keep the selected receiver separate from media/browser backup contents.
            edit.apply();
            restoreSavedMediaQueues();
            Toast.makeText(this, "تمت استعادة البيانات. راجع صلاحيات الملفات المحلية إذا لم تفتح بعض العناصر.", Toast.LENGTH_LONG).show();
            showHome();
        } catch (Exception e) {
            Toast.makeText(this, "فشلت الاستعادة: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showPopularSites() {
        java.util.LinkedHashMap<String, Integer> counts = new java.util.LinkedHashMap<>();
        JSONArray history;
        try { history = new JSONArray(prefs.getString("history", "[]")); }
        catch (Exception e) { history = new JSONArray(); }
        for (int i = 0; i < history.length(); i++) {
            String url = history.optString(i, "");
            if (!BrowserEngine.isWebUrl(url)) continue;
            String host = Uri.parse(url).getHost();
            if (host == null || host.trim().isEmpty()) continue;
            host = host.toLowerCase(Locale.ROOT);
            Integer oldCount = counts.get(host);
            counts.put(host, oldCount == null ? 1 : oldCount + 1);
        }
        java.util.ArrayList<java.util.Map.Entry<String, Integer>> sorted = new java.util.ArrayList<>(counts.entrySet());
        java.util.Collections.sort(sorted, (a, b) -> b.getValue().compareTo(a.getValue()));
        if (sorted.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("المواقع الأكثر زيارة")
                    .setMessage("لسه مفيش سجل تصفح كفاية لعرض المواقع الأكثر زيارة.")
                    .setPositiveButton("فتح المتصفح", (d, w) -> showBrowser())
                    .setNegativeButton("إغلاق", null).show();
            return;
        }
        String[] labels = new String[sorted.size()];
        for (int i = 0; i < sorted.size(); i++)
            labels[i] = (i + 1) + ". " + sorted.get(i).getKey() + " — " + sorted.get(i).getValue() + " زيارة";
        new AlertDialog.Builder(this).setTitle("المواقع الأكثر زيارة")
                .setItems(labels, (d, which) -> {
                    showBrowser();
                    address.setText("https://" + sorted.get(which).getKey());
                    loadAddress();
                }).setNegativeButton("إغلاق", null).show();
    }

    private void showIptvDialog() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("http:// أو https:// رابط قناة IPTV");
        new AlertDialog.Builder(this).setTitle("تشغيل IPTV").setMessage("أدخل رابط بث مباشر يدعمه جهاز الاستقبال.")
                .setView(input).setPositiveButton("إرسال للتلفزيون", (d, w) -> {
                    String url = input.getText().toString().trim();
                    if (BrowserEngine.isWebUrl(url)) castUrl(url);
                    else Toast.makeText(this, "أدخل رابطًا صحيحًا يبدأ بـ http أو https", Toast.LENGTH_LONG).show();
                }).setNegativeButton("إلغاء", null).show();
    }

    private void showToolsMenu() {
        openSideDrawer();
    }

    private boolean isEngineEnabled(String key) {
        return prefs == null || prefs.getBoolean("engine_enabled_" + key, true);
    }

    private void showAppSettings() {
        new AlertDialog.Builder(this)
                .setTitle("إعدادات AboEzzat Share")
                .setItems(new String[]{"المحركات", "إعدادات المتصفح", "جهاز الاستقبال", "البحث عن التحديثات", "تشخيص المتصفح", "إعدادات أندرويد للتطبيق"},
                        (dialog, which) -> {
                            if (which == 0) showExtractorEngines();
                            else if (which == 1) showBrowserSettingsDialog();
                            else if (which == 2) showReceiverPicker();
                            else if (which == 3) new AppUpdater(this).checkForUpdate(true);
                            else if (which == 4) showBrowserDiagnostics();
                            else openAppPermissionSettings();
                        })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private void showBrowserDiagnostics() {
        boolean adBlock = prefs != null && prefs.getBoolean("browser_adblock", true);
        boolean safeBrowsing = false;
        try { safeBrowsing = web != null && web.getSettings().getSafeBrowsingEnabled(); }
        catch (Exception ignored) { }
        String lastUrl = prefs == null ? "" : prefs.getString("last_browser_url", "");
        String host = "لا توجد صفحة محفوظة";
        try {
            String parsedHost = Uri.parse(lastUrl).getHost();
            if (parsedHost != null && !parsedHost.trim().isEmpty()) host = parsedHost;
        } catch (Exception ignored) { }
        String message = "حالة المتصفح\n"
                + "• Safe Browsing: " + (safeBrowsing ? "مفعّل" : "غير متاح/متوقف") + "\n"
                + "• مانع الإعلانات: " + (adBlock ? "مفعّل" : "متوقف") + "\n"
                + "• منع النوافذ غير المطلوبة: مفعّل\n"
                + "• علامات التبويب المفتوحة: " + browserTabs.size() + "\n"
                + "• آخر موقع: " + host + "\n"
                + "• حماية استخراج الفيديو: تعمل بشكل مستقل عن مانع الإعلانات";
        new AlertDialog.Builder(this).setTitle("تشخيص المتصفح")
                .setMessage(message).setPositiveButton("حسنًا", null).show();
    }

    private void showSocialEngineSettings() {
        EditText baseInput = new EditText(this);
        baseInput.setSingleLine(true);
        baseInput.setHint("http://192.168.1.x:8000");
        baseInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        baseInput.setText(prefs.getString("extractor_api_base", ""));

        EditText tokenInput = new EditText(this);
        tokenInput.setSingleLine(true);
        tokenInput.setHint("مفتاح API الخاص");
        tokenInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenInput.setText(prefs.getString("social_engine_token", ""));

        LinearLayout box = column();
        box.setPadding(dp(18), dp(8), dp(18), dp(4));
        box.addView(text("عنوان الجهاز الذي يشغّل Social Engine على شبكتك الخاصة. لا تحتاج إلى شراء استضافة.", 12, MUTED, false));
        box.addView(baseInput, lp(-1, 50));
        box.addView(text("Bearer token — يُحفظ محليًا داخل التطبيق ولا يُرسل إلى Receiver.", 12, MUTED, false));
        box.addView(tokenInput, lp(-1, 50));

        new AlertDialog.Builder(this)
                .setTitle("اتصال AboEzzat Social Engine")
                .setView(box)
                .setPositiveButton("حفظ", (dialog, which) -> {
                    String base = baseInput.getText().toString().trim();
                    String token = tokenInput.getText().toString().trim();
                    if (base.isEmpty() && token.isEmpty()) {
                        prefs.edit().remove("extractor_api_base").remove("social_engine_token").apply();
                        Toast.makeText(this, "تم مسح إعداد اتصال Social Engine", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (!(base.startsWith("http://") || base.startsWith("https://"))
                            || token.length() < 32) {
                        Toast.makeText(this, "أدخل عنوان HTTP/HTTPS ومفتاحًا قويًا (32 حرفًا على الأقل).", Toast.LENGTH_LONG).show();
                        return;
                    }
                    prefs.edit().putString("extractor_api_base", base)
                            .putString("social_engine_token", token).apply();
                    Toast.makeText(this, "تم حفظ اتصال Social Engine على هذا الجهاز.", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void showExtractorEngines() {
        String[] keys = {"socialengine", "fast", "okhttp", "rapidapi", "webview"};
        String[] labels = {"AboEzzat Social Engine — المحرك الأساسي",
                "FastMediaExtractor — المحرك السريع",
                "OkHttp Page Parser — تحليل الصفحة",
                "RapidAPI — محرك الاستخراج الخارجي (اختياري)",
                "WebView Capture — التقاط البث من المتصفح"};
        LinearLayout panel = column();
        panel.setPadding(dp(16), dp(8), dp(16), dp(4));
        for (int i = 0; i < keys.length; i++) {
            final String key = keys[i];
            LinearLayout line = row();
            line.setPadding(0, dp(6), 0, dp(6));
            TextView label = text(labels[i], 13, WHITE, true);
            line.addView(label, new LinearLayout.LayoutParams(0, dp(48), 1));
            android.widget.Switch toggle = new android.widget.Switch(this);
            toggle.setText(isEngineEnabled(key) ? "شغال" : "متوقف");
            toggle.setTextColor(isEngineEnabled(key) ? Color.rgb(92, 230, 154) : MUTED);
            toggle.setChecked(isEngineEnabled(key));
            toggle.setOnCheckedChangeListener((buttonView, checked) -> {
                prefs.edit().putBoolean("engine_enabled_" + key, checked).apply();
                buttonView.setText(checked ? "شغال" : "متوقف");
                buttonView.setTextColor(checked ? Color.rgb(92, 230, 154) : MUTED);
            });
            line.addView(toggle);
            panel.addView(line, lp(-1, 54));
            if (i < keys.length - 1) {
                View divider = new View(this);
                divider.setBackgroundColor(PANEL2);
                panel.addView(divider, lp(-1, 1));
            }
        }
        TextView note = text("الأزرار الخضراء مفعّلة. Social Engine هو المحرك الأساسي عند ضبط عنوانه ومفتاحه؛ بقية المحركات بدائل اختيارية.", 11, MUTED, false);
        panel.addView(note, lp(-1, -2));
        TextView socialConfig = button("⚙ إعداد اتصال Social Engine", PANEL2, WHITE);
        socialConfig.setOnClickListener(v -> showSocialEngineSettings());
        panel.addView(socialConfig, lp(-1, 46));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        new AlertDialog.Builder(this)
                .setTitle("محركات استخراج الفيديو")
                .setView(scroll)
                .setPositiveButton("تم", null)
                .setNeutralButton("البحث عن التحديثات", (d, w) -> new AppUpdater(this).checkForUpdate(true))
                .show();
    }

    private void exitVideoFullscreen() {
        if (fullscreenVideoView == null) return;
        try { shellOverlay.removeView(fullscreenVideoView); } catch (Exception ignored) { }
        fullscreenVideoView = null;
        if (fullscreenVideoCallback != null) {
            try { fullscreenVideoCallback.onCustomViewHidden(); } catch (Exception ignored) { }
            fullscreenVideoCallback = null;
        }
        setRequestedOrientation(orientationBeforeFullscreen);
        header.setVisibility(View.VISIBLE);
        bottom.setVisibility(View.VISIBLE);
        content.setVisibility(View.VISIBLE);
        getWindow().getDecorView().setSystemUiVisibility(0);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_NATIVE_VOICE) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            if (granted) {
                startNativeVoiceRecognition();
            } else {
                pendingVoiceTarget = null;
                Toast.makeText(this, "اسمح للميكروفون من إعدادات أندرويد لاستخدام البحث الصوتي داخل التطبيق.", Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQUEST_MICROPHONE) {
            android.webkit.PermissionRequest request = pendingWebPermissionRequest;
            pendingWebPermissionRequest = null;
            boolean granted = grantResults.length > 0
                    && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            if (granted) {
                if (request != null) {
                    // WebView PermissionRequest is short-lived and may expire while
                    // Android displays its runtime permission dialog. Do not reuse it:
                    // deny the old request safely and let the user trigger a fresh one.
                    try { request.deny(); } catch (Exception ignored) { }
                    Toast.makeText(this,
                            "تم السماح بميكروفون التطبيق. ارجع للموقع واضغط زر الميكروفون مرة أخرى للسماح للموقع.",
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this,
                            "تم السماح بميكروفون التطبيق. ارجع للصفحة واضغط البحث الصوتي مرة أخرى.",
                            Toast.LENGTH_LONG).show();
                }
            } else {
                if (request != null) {
                    try { request.deny(); } catch (Exception ignored) { }
                }
                Toast.makeText(this,
                        "الميكروفون غير مسموح للتطبيق. فعّله من إعدادات Android ثم أعد محاولة البحث الصوتي.",
                        Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQUEST_NOTIFICATIONS) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            if (!granted) {
                Toast.makeText(this,
                        "إشعارات تقدم الاستخراج متوقفة. افتح إعدادات التطبيق وفعّل الإشعارات للسماح بظهورها في لوحة إشعارات أندرويد.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void resetContent() {
        content.removeAllViews();
        content.setPadding(dp(16),dp(4),dp(16),dp(10));
    }

    private void addSection(LinearLayout parent, String title, String subtitle) {
        parent.addView(text(title,19,WHITE,true), lp(-1,34));
        if (subtitle != null) parent.addView(text(subtitle,12,MUTED,false), lp(-1,28));
    }

    private TextView actionCard(String icon, String title, String desc, Runnable action) {
        LinearLayout card = column();
        card.setPadding(dp(14),dp(12),dp(14),dp(12));
        card.setBackground(shape(PANEL, PANEL2, 17));
        TextView i = text(icon,22,GOLD,true);
        card.addView(i, lp(-1,30));
        card.addView(text(title,15,WHITE,true), lp(-1,28));
        card.addView(text(desc,11,MUTED,false), lp(-1,-2));
        card.setOnClickListener(v -> action.run());
        return cardAsText(card);
    }

    private TextView cardAsText(LinearLayout card) {
        // A card is embedded in a TextView-compatible click surface through its parent.
        TextView proxy = text("", 1, WHITE, false);
        proxy.setVisibility(View.GONE);
        card.setTag(proxy);
        return proxy;
    }

    private void addCard(LinearLayout parent, String icon, String title, String desc, Runnable action) {
        LinearLayout card = column();
        card.setPadding(dp(14),dp(12),dp(14),dp(12));
        card.setBackground(shape(PANEL, PANEL2, 17));
        card.addView(text(icon,22,GOLD,true), lp(-1,30));
        card.addView(text(title,15,WHITE,true), lp(-1,28));
        card.addView(text(desc,11,MUTED,false), lp(-1,-2));
        card.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,-2,1);
        p.setMargins(dp(4),dp(4),dp(4),dp(4));
        parent.addView(card,p);
    }

    private View makeSocialIcon(int index) {
        // Draw recognizable platform marks locally: no remote icon downloads or font dependencies.
        return new View(this) {
            private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Path path = new android.graphics.Path();
            private final android.graphics.RectF rect = new android.graphics.RectF();

            private void fill(android.graphics.Canvas canvas, int color) {
                paint.setStyle(android.graphics.Paint.Style.FILL);
                paint.setColor(color);
                paint.setShader(null);
                canvas.drawRoundRect(rect, dp(11), dp(11), paint);
            }

            @Override protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                float scale = Math.min(getWidth(), getHeight()) / 100f;
                canvas.save();
                canvas.translate((getWidth() - 100f * scale) / 2f, (getHeight() - 100f * scale) / 2f);
                canvas.scale(scale, scale);
                rect.set(0, 0, 100, 100);
                int black = Color.rgb(0, 0, 0);
                int white = Color.WHITE;
                switch (index) {
                    case 0: // YouTube
                        fill(canvas, Color.rgb(255, 0, 0));
                        path.reset();
                        path.moveTo(40, 29); path.lineTo(69, 50); path.lineTo(40, 71); path.close();
                        paint.setColor(white); paint.setStyle(android.graphics.Paint.Style.FILL);
                        canvas.drawPath(path, paint);
                        break;
                    case 1: // Facebook
                        fill(canvas, Color.rgb(24, 119, 242));
                        paint.setColor(white); paint.setTextSize(82); paint.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
                        paint.setTextAlign(android.graphics.Paint.Align.CENTER);
                        canvas.drawText("f", 52, 79, paint);
                        break;
                    case 2: // TikTok
                        fill(canvas, Color.rgb(8, 8, 8));
                        paint.setStyle(android.graphics.Paint.Style.STROKE); paint.setStrokeWidth(11); paint.setStrokeCap(android.graphics.Paint.Cap.ROUND); paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                        path.reset(); path.moveTo(58, 20); path.lineTo(58, 65); path.cubicTo(58, 80, 35, 83, 30, 69); path.cubicTo(25, 54, 42, 46, 53, 52);
                        paint.setColor(Color.rgb(37, 244, 238)); canvas.save(); canvas.translate(-4, 1); canvas.drawPath(path, paint); canvas.restore();
                        paint.setColor(Color.rgb(254, 44, 85)); canvas.save(); canvas.translate(4, -1); canvas.drawPath(path, paint); canvas.restore();
                        paint.setColor(white); canvas.drawPath(path, paint);
                        break;
                    case 3: // Instagram
                        paint.setShader(new android.graphics.LinearGradient(10, 90, 90, 5,
                                new int[]{Color.rgb(255, 196, 72), Color.rgb(245, 75, 106), Color.rgb(193, 53, 132), Color.rgb(88, 81, 219)},
                                null, android.graphics.Shader.TileMode.CLAMP));
                        paint.setStyle(android.graphics.Paint.Style.FILL);
                        rect.set(0, 0, 100, 100); canvas.drawRoundRect(rect, 23, 23, paint); paint.setShader(null);
                        paint.setColor(white); paint.setStyle(android.graphics.Paint.Style.STROKE); paint.setStrokeWidth(7);
                        rect.set(22, 22, 78, 78); canvas.drawRoundRect(rect, 16, 16, paint);
                        canvas.drawCircle(50, 50, 13, paint);
                        paint.setStyle(android.graphics.Paint.Style.FILL); canvas.drawCircle(68, 32, 4, paint);
                        break;
                    case 4: // X
                        fill(canvas, black);
                        paint.setColor(white); paint.setStyle(android.graphics.Paint.Style.STROKE); paint.setStrokeWidth(9); paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                        path.reset(); path.moveTo(23, 20); path.lineTo(75, 80); canvas.drawPath(path, paint);
                        path.reset(); path.moveTo(75, 20); path.lineTo(23, 80); canvas.drawPath(path, paint);
                        break;
                    default: // Threads
                        fill(canvas, Color.rgb(18, 18, 18));
                        paint.setColor(white); paint.setStyle(android.graphics.Paint.Style.STROKE); paint.setStrokeWidth(6); paint.setStrokeCap(android.graphics.Paint.Cap.ROUND); paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                        path.reset(); path.moveTo(69, 37); path.cubicTo(60, 17, 31, 18, 25, 42); path.cubicTo(16, 73, 42, 88, 64, 74); path.cubicTo(83, 61, 69, 42, 50, 42); path.cubicTo(34, 42, 31, 58, 43, 63); path.cubicTo(55, 68, 69, 58, 69, 48);
                        canvas.drawPath(path, paint);
                        break;
                }
                canvas.restore();
            }
        };
    }

    private void showHome() {
        hideKeyboard();
        if (browserTools != null) browserTools.setVisibility(View.GONE);
        header.setVisibility(View.VISIBLE);
        bottom.setVisibility(View.VISIBLE);
        currentPage = "home";
        resetContent();

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout page = column();
        page.setPadding(dp(16), dp(8), dp(16), dp(18));
        scroll.addView(page);
        content.addView(scroll, lp(-1, -1));

        // Keep Share New's direct search/address entry while restoring Cast's home layout.
        LinearLayout homeSearch = row();
        homeSearch.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        homeSearch.setPadding(dp(8), dp(4), dp(6), dp(4));
        homeSearch.setGravity(Gravity.CENTER_VERTICAL);
        homeSearch.setBackground(shape(PANEL, PANEL2, 14));
        EditText homeAddress = new EditText(this);
        homeAddress.setSingleLine(true);
        homeAddress.setTextSize(14);
        homeAddress.setTextColor(WHITE);
        homeAddress.setHintTextColor(MUTED);
        homeAddress.setHint("ابحث في جوجل أو اكتب رابط موقع");
        homeAddress.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        homeAddress.setImeOptions(EditorInfo.IME_ACTION_GO);
        homeAddress.setBackgroundColor(Color.TRANSPARENT);
        homeAddress.setPadding(dp(8), 0, dp(8), 0);
        homeSearch.addView(homeAddress, new LinearLayout.LayoutParams(0, dp(46), 1f));
        TextView voiceSearch = button("🎙", PANEL2, GOLD);
        voiceSearch.setContentDescription("البحث الصوتي");
        homeSearch.addView(voiceSearch, lp(40, 40));
        voiceSearch.setOnClickListener(v -> beginNativeVoiceSearch(homeAddress));
        TextView clearHomeSearch = button("×", PANEL2, MUTED);
        homeSearch.addView(clearHomeSearch, lp(34, 40));
        clearHomeSearch.setOnClickListener(v -> homeAddress.setText(""));
        TextView goHomeSearch = button("➜", BLUE, WHITE);
        LinearLayout.LayoutParams goHomeParams = lp(38, 40);
        goHomeParams.setMargins(dp(4), 0, 0, 0);
        homeSearch.addView(goHomeSearch, goHomeParams);
        Runnable submitHomeSearch = () -> {
            hideKeyboard();
            String query = homeAddress.getText().toString().trim();
            if (query.isEmpty()) { homeAddress.setError("اكتب كلمة للبحث أو رابط الموقع"); return; }
            showBrowser();
            address.setText(query);
            loadAddress();
        };
        goHomeSearch.setOnClickListener(v -> submitHomeSearch.run());
        homeAddress.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                submitHomeSearch.run(); return true;
            }
            return false;
        });
        LinearLayout.LayoutParams homeSearchParams = lp(-1, 54);
        homeSearchParams.bottomMargin = dp(10);
        page.addView(homeSearch, 0, homeSearchParams);

        // Social shortcuts sit directly below search and above local media.
        LinearLayout socialShortcuts = row();
        socialShortcuts.setGravity(Gravity.CENTER);
        socialShortcuts.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        int[] homeSocialOrder = {2, 3, 0, 4, 5}; // TikTok, Instagram, YouTube, X, Threads
        String[] homeSocialNames = {"TikTok", "Instagram", "YouTube", "X", "Threads"};
        String[] homeSocialUrls = {
                "https://www.tiktok.com/", "https://www.instagram.com/",
                "https://m.youtube.com/", "https://x.com/", "https://www.threads.net/"
        };
        for (int i = 0; i < homeSocialOrder.length; i++) {
            final String socialUrl = homeSocialUrls[i];
            LinearLayout socialItem = column();
            socialItem.setGravity(Gravity.CENTER);
            socialItem.setPadding(dp(2), dp(3), dp(2), dp(3));
            View socialIcon = makeSocialIcon(homeSocialOrder[i]);
            socialItem.addView(socialIcon, lp(46, 46));
            TextView socialName = text(homeSocialNames[i], 10, WHITE, true);
            socialName.setGravity(Gravity.CENTER);
            socialItem.addView(socialName, lp(-1, 20));
            socialItem.setContentDescription("فتح " + homeSocialNames[i]);
            socialItem.setFocusable(true);
            socialItem.setOnClickListener(v -> {
                hideKeyboard();
                showBrowser();
                if (address != null) address.setText(socialUrl);
                loadAddress();
            });
            LinearLayout.LayoutParams socialParams = new LinearLayout.LayoutParams(0, -2, 1f);
            socialParams.setMargins(dp(2), 0, dp(2), dp(4));
            socialShortcuts.addView(socialItem, socialParams);
        }
        page.addView(socialShortcuts, lp(-1, 74));

        // Receiver connection controls are centralized in the side drawer.

        LinearLayout mediaRow = row();
        LinearLayout localCard = legacyHomeCard("🎬", "وسائط الهاتف", "", false);
        LinearLayout slideCard = legacyHomeCard("🖼️", "معرض الصور", "", false);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, dp(112), 1);
        half.setMargins(0, dp(10), dp(5), 0);
        mediaRow.addView(localCard, half);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, dp(112), 1);
        half2.setMargins(dp(5), dp(10), 0, 0);
        mediaRow.addView(slideCard, half2);
        localCard.setOnClickListener(v -> openLocalMediaPicker());
        slideCard.setOnClickListener(v -> showPhoneGallery());
        page.addView(mediaRow, lp(-1, -2));

        addSection(page, "التحكم بالشاشة (Quick Remote)", null);
        LinearLayout remote = column();
        remote.setPadding(dp(10), dp(10), dp(10), dp(10));
        remote.setBackground(shape(PANEL, PANEL2, 10));
        LinearLayout transport = row();
        transport.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        addLegacyRemoteButton(transport, "⏮️ السابق", PANEL2, () -> sendRemoteCommand("previous"), 1f);
        addLegacyRemoteButton(transport, "⏯️ تشغيل", BLUE, () -> sendRemoteCommand("play_pause"), 1.2f);
        addLegacyRemoteButton(transport, "التالي ⏭️", PANEL2, () -> sendRemoteCommand("next"), 1f);
        remote.addView(transport, lp(-1, 42));
        LinearLayout seek = row();
        seek.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        addLegacyRemoteButton(seek, "⏪ 10s تأخير", PANEL2, () -> sendRemoteCommand("rw"), 1f);
        addLegacyRemoteButton(seek, "10s تقديم ⏩", PANEL2, () -> sendRemoteCommand("ff"), 1f);
        LinearLayout.LayoutParams seekParams = lp(-1, 42);
        seekParams.topMargin = dp(7);
        remote.addView(seek, seekParams);
        LinearLayout volume = row();
        volume.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        addLegacyRemoteButton(volume, "🔉 تقليل", PANEL2, () -> sendRemoteCommand("volume_down"), 1f);
        addLegacyRemoteButton(volume, "🔇 كتم", Color.rgb(211, 47, 47), () -> sendRemoteCommand("mute"), 1f);
        addLegacyRemoteButton(volume, "🔊 تعلية", PANEL2, () -> sendRemoteCommand("volume_up"), 1f);
        addLegacyRemoteButton(volume, "■", Color.rgb(190, 35, 45), () -> sendRemoteCommand("stop"), 0.65f);
        LinearLayout.LayoutParams volumeParams = lp(-1, 42);
        volumeParams.topMargin = dp(7);
        remote.addView(volume, volumeParams);
        LinearLayout.LayoutParams remoteParams = lp(-1, -2);
        remoteParams.topMargin = dp(8);
        page.addView(remote, remoteParams);

    }

    private LinearLayout legacyHomeCard(String icon, String title, String description, boolean wide) {
        LinearLayout card = column();
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(10), dp(10), dp(10), dp(10));
        card.setBackground(shape(PANEL, PANEL2, 10));
        TextView iconView = text(icon, 27, GOLD, true);
        iconView.setGravity(Gravity.CENTER);
        card.addView(iconView, lp(-1, 38));
        TextView titleView = text(title, 16, WHITE, true);
        titleView.setGravity(Gravity.CENTER);
        titleView.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        card.addView(titleView, lp(-1, 30));
        card.setFocusable(true);
        card.setClickable(true);
        return card;
    }

    private void addLegacyRemoteButton(LinearLayout parent, String label, int color, Runnable action, float weight) {
        TextView control = button(label, color, WHITE);
        control.setTextSize(11);
        control.setGravity(Gravity.CENTER);
        control.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        control.setIncludeFontPadding(false);
        control.setPadding(dp(2), 0, dp(2), 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, weight);
        params.setMargins(0, 0, 0, 0);
        parent.addView(control, params);
        control.setOnClickListener(v -> action.run());
    }

    private JSONArray readCustomSites() {
        try { return new JSONArray(prefs.getString("custom_sites_json", "[]")); }
        catch (Exception ignored) { return new JSONArray(); }
    }

    private void showAddCustomSiteDialog() {
        EditText url = new EditText(this);
        url.setSingleLine(true);
        url.setHint("الصق رابط الموقع هنا");
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        url.setTextColor(WHITE);
        url.setHintTextColor(MUTED);
        url.setPadding(dp(12), 0, dp(12), 0);
        new AlertDialog.Builder(this).setTitle("إضافة موقع إلى البطاقات").setMessage("الصق الرابط فقط؛ سيُستخرج اسم الموقع وأيقونته تلقائيًا.")
                .setView(url)
                .setPositiveButton("إضافة", (d, which) -> {
                    String siteUrl = BrowserEngine.normalizeAddress(url.getText().toString().trim());
                    if (!BrowserEngine.isWebUrl(siteUrl)) {
                        Toast.makeText(this, "اكتب رابطًا صحيحًا يبدأ بـ http أو https", Toast.LENGTH_LONG).show();
                        return;
                    }
                    String siteName = siteHostLabel(siteUrl);
                    JSONArray oldSites = readCustomSites();
                    JSONArray updated = new JSONArray();
                    for (int i = 0; i < oldSites.length(); i++) {
                        JSONObject item = oldSites.optJSONObject(i);
                        if (item == null) continue;
                        if (siteUrl.equalsIgnoreCase(item.optString("url", ""))) continue;
                        updated.put(item);
                    }
                    JSONObject item = new JSONObject();
                    try { item.put("name", siteName); item.put("url", siteUrl); updated.put(item); }
                    catch (org.json.JSONException ignored) { }
                    prefs.edit().putString("custom_sites_json", updated.toString()).apply();
                    showHome();
                    Toast.makeText(this, "اتضاف الموقع مع بطاقات المنصات", Toast.LENGTH_SHORT).show();
                }).setNegativeButton("إلغاء", null).show();
    }

    private String siteHostLabel(String siteUrl) {
        try {
            String host = Uri.parse(siteUrl).getHost();
            if (host == null || host.trim().isEmpty()) return "موقع جديد";
            host = host.toLowerCase(Locale.ROOT);
            if (host.startsWith("www.")) host = host.substring(4);
            if (host.startsWith("m.")) host = host.substring(2);
            String[] parts = host.split("\\.");
            String base = parts.length > 1 ? parts[parts.length - 2] : parts[0];
            if (base.isEmpty()) return host;
            return base.substring(0, 1).toUpperCase(Locale.ROOT) + base.substring(1);
        } catch (Exception ignored) { return "موقع جديد"; }
    }

    private void addWebsiteCard(LinearLayout parent, String name, String siteUrl, int customIndex, boolean custom) {
        LinearLayout card = column();
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(5), dp(8), dp(5), dp(8));
        card.setBackground(shape(PANEL, PANEL2, 16));
        ImageView logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setPadding(dp(2), dp(2), dp(2), dp(2));
        logo.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(dp(42), dp(42));
        logoParams.gravity = Gravity.CENTER_HORIZONTAL;
        card.addView(logo, logoParams);
        loadWebsiteFavicon(logo, siteUrl);
        TextView label = text(name, 11, WHITE, true);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelParams = lp(-1, 22);
        labelParams.topMargin = dp(4);
        card.addView(label, labelParams);
        card.setContentDescription("فتح " + name);
        card.setOnClickListener(v -> openQuickSite(siteUrl));
        card.setOnLongClickListener(v -> {
            String[] actions = custom
                    ? new String[]{"نقل لأعلى", "نقل لأسفل", "حذف الموقع", "إلغاء"}
                    : new String[]{"نقل لأعلى", "نقل لأسفل", "إخفاء الموقع", "إلغاء"};
            new AlertDialog.Builder(this).setTitle("إدارة " + name)
                    .setItems(actions, (dialog, which) -> {
                        if (which == 0) moveSite(siteUrl, -1);
                        else if (which == 1) moveSite(siteUrl, 1);
                        else if (which == 2) {
                            if (custom) removeCustomSiteByUrl(siteUrl);
                            else hideBuiltInSite(siteUrl);
                        }
                    }).show();
            return true;
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(94), 1);
        cp.setMargins(dp(3), dp(4), dp(3), dp(4));
        parent.addView(card, cp);
    }

    private void loadWebsiteFavicon(ImageView target, String siteUrl) {
        target.setTag(siteUrl);
        target.setScaleType(ImageView.ScaleType.FIT_CENTER);
        target.setBackgroundColor(Color.TRANSPARENT);
        String host = "";
        try {
            host = Uri.parse(siteUrl).getHost();
            if (host != null) host = host.toLowerCase(Locale.ROOT);
        } catch (Exception ignored) { }
        int icon = 0;
        if (host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtu.be")) {
            icon = R.drawable.app_icon_youtube;
        } else if (host.equals("facebook.com") || host.endsWith(".facebook.com")) {
            icon = R.drawable.app_icon_facebook;
        } else if (host.equals("tiktok.com") || host.endsWith(".tiktok.com")) {
            icon = R.drawable.app_icon_tiktok;
        } else if (host.equals("instagram.com") || host.endsWith(".instagram.com")) {
            icon = R.drawable.app_icon_instagram;
        } else if (host.equals("x.com") || host.endsWith(".x.com")
                || host.equals("twitter.com") || host.endsWith(".twitter.com")) {
            icon = R.drawable.app_icon_x;
        } else if (host.equals("threads.net") || host.endsWith(".threads.net")
                || host.equals("threads.com") || host.endsWith(".threads.com")) {
            icon = R.drawable.app_icon_threads;
        } else if (host.equals("web.whatsapp.com") || host.endsWith(".whatsapp.com") || host.equals("whatsapp.com")) {
            icon = R.drawable.app_icon_whatsapp;
        } else if (host.equals("telegram.org") || host.endsWith(".telegram.org") || host.equals("t.me")) {
            icon = R.drawable.app_icon_telegram;
        }
        if (icon != 0) {
            target.setPadding(dp(3), dp(3), dp(3), dp(3));
            target.setImageResource(icon);
        } else {
            target.setPadding(dp(2), dp(2), dp(2), dp(2));
            target.setImageBitmap(createFallbackSiteBitmap(siteHostLabel(siteUrl)));
        }
    }

    private Bitmap createFallbackSiteBitmap(String label) {
        String cacheKey = label == null ? "" : label.toLowerCase(Locale.ROOT);
        synchronized (SITE_ICON_CACHE) {
            Bitmap cached = SITE_ICON_CACHE.get(cacheKey);
            if (cached != null) return cached;
        }
        int size = dp(96);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        String lower = label == null ? "" : label.toLowerCase(Locale.ROOT);
        int brand = lower.contains("youtube") ? Color.rgb(255,0,0)
                : lower.contains("facebook") ? Color.rgb(24,119,242)
                : lower.contains("tiktok") ? Color.rgb(20,20,20)
                : lower.contains("instagram") ? Color.rgb(193,53,132)
                : lower.contains("twitter") || lower.equals("x") ? Color.BLACK
                : lower.contains("threads") ? Color.rgb(35,35,35) : BLUE;
        paint.setColor(brand);
        canvas.drawRoundRect(dp(7), dp(7), size-dp(7), size-dp(7), dp(22), dp(22), paint);
        paint.setColor(Color.WHITE);
        paint.setTextAlign(android.graphics.Paint.Align.CENTER);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        paint.setTextSize(size * 0.42f);
        String glyph = lower.contains("youtube") ? "▶"
                : lower.contains("facebook") ? "f"
                : lower.contains("tiktok") ? "♪"
                : lower.contains("instagram") ? "◎"
                : lower.contains("twitter") || lower.equals("x") ? "X"
                : lower.contains("threads") ? "@"
                : label == null || label.isEmpty() ? "W" : label.substring(0, 1).toUpperCase(Locale.ROOT);
        android.graphics.Rect bounds = new android.graphics.Rect();
        paint.getTextBounds(glyph, 0, glyph.length(), bounds);
        canvas.drawText(glyph, size / 2f, size / 2f - bounds.exactCenterY(), paint);
        synchronized (SITE_ICON_CACHE) {
            if (SITE_ICON_CACHE.size() >= 24) SITE_ICON_CACHE.remove(SITE_ICON_CACHE.keySet().iterator().next());
            SITE_ICON_CACHE.put(cacheKey, bitmap);
        }
        return bitmap;
    }

    private void persistSiteOrder(ArrayList<String> urls) {
        JSONArray array = new JSONArray();
        for (String url : urls) array.put(url);
        prefs.edit().putString("site_order_json", array.toString()).apply();
    }

    private void moveSite(String url, int delta) {
        ArrayList<String> urls = new ArrayList<>();
        JSONArray hidden;
        try { hidden = new JSONArray(prefs.getString("hidden_builtin_sites", "[]")); }
        catch (Exception ignored) { hidden = new JSONArray(); }
        java.util.HashSet<String> hiddenSet = new java.util.HashSet<>();
        for (int i = 0; i < hidden.length(); i++) hiddenSet.add(hidden.optString(i));
        String[][] builtins = {{"YouTube","https://m.youtube.com"},{"Facebook","https://m.facebook.com"},{"TikTok","https://www.tiktok.com"},{"Instagram","https://www.instagram.com"},{"X / Twitter","https://x.com"},{"Threads","https://www.threads.net"}};
        for (String[] site : builtins) if (!hiddenSet.contains(site[1])) urls.add(site[1]);
        JSONArray custom = readCustomSites();
        for (int i = 0; i < custom.length(); i++) {
            JSONObject item = custom.optJSONObject(i);
            if (item != null) urls.add(item.optString("url", ""));
        }
        JSONArray saved;
        try { saved = new JSONArray(prefs.getString("site_order_json", "[]")); }
        catch (Exception ignored) { saved = new JSONArray(); }
        ArrayList<String> ordered = new ArrayList<>();
        for (int i = 0; i < saved.length(); i++) {
            String value = saved.optString(i);
            if (urls.remove(value)) ordered.add(value);
        }
        ordered.addAll(urls);
        int from = ordered.indexOf(url), to = from + delta;
        if (from < 0 || to < 0 || to >= ordered.size()) return;
        java.util.Collections.swap(ordered, from, to);
        persistSiteOrder(ordered);
        showHome();
    }

    private void removeCustomSiteByUrl(String url) {
        JSONArray old = readCustomSites(), updated = new JSONArray();
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.optJSONObject(i);
            if (item != null && !url.equalsIgnoreCase(item.optString("url", ""))) updated.put(item);
        }
        prefs.edit().putString("custom_sites_json", updated.toString()).apply();
        showHome();
    }

    private void hideBuiltInSite(String url) {
        JSONArray hidden;
        try { hidden = new JSONArray(prefs.getString("hidden_builtin_sites", "[]")); }
        catch (Exception ignored) { hidden = new JSONArray(); }
        boolean exists = false;
        for (int i = 0; i < hidden.length(); i++) if (url.equals(hidden.optString(i))) exists = true;
        if (!exists) hidden.put(url);
        prefs.edit().putString("hidden_builtin_sites", hidden.toString()).apply();
        showHome();
    }

    private void removeCustomSite(int removeIndex) {
        JSONArray oldSites = readCustomSites();
        JSONArray updated = new JSONArray();
        for (int i = 0; i < oldSites.length(); i++) {
            if (i == removeIndex) continue;
            JSONObject item = oldSites.optJSONObject(i);
            if (item != null) updated.put(item);
        }
        prefs.edit().putString("custom_sites_json", updated.toString()).apply();
        showHome();
    }

    private void openQuickSite(String url) {
        showBrowser();
        address.setText(url);
        loadAddress();
    }

    private void showPhoneGallery() {
        currentPage = "gallery";
        resetContent();
        addSection(content, "معرض الصور", null);
        TextView open = button("اختيار عدة صور", BLUE, WHITE);
        content.addView(open, lp(-1, 48));
        open.setOnClickListener(v -> {
            try {
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.setType("image/*");
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                startActivityForResult(intent, PICK_IMAGE_REQUEST);
            } catch (Exception e) {
                Toast.makeText(this, "مفيش تطبيق لاختيار الصور متاح على الجهاز", Toast.LENGTH_LONG).show();
            }
        });
        if (selectedImageUri != null) {
            android.widget.ImageView preview = new android.widget.ImageView(this);
            preview.setImageURI(selectedImageUri);
            preview.setAdjustViewBounds(true);
            preview.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            LinearLayout.LayoutParams pp = lp(-1, 280);
            pp.topMargin = dp(12);
            content.addView(preview, pp);
        }
        TextView send = button("إرسال الصورة إلى التلفزيون", GOLD, BG);
        LinearLayout.LayoutParams sp = lp(-1, 48); sp.topMargin = dp(10);
        content.addView(send, sp);
        send.setEnabled(selectedImageUri != null);
        send.setAlpha(selectedImageUri != null ? 1f : 0.5f);
        send.setOnClickListener(v -> {
            if (selectedImageUri == null) {
                Toast.makeText(this, "اختار صورة الأول", Toast.LENGTH_SHORT).show();
                return;
            }
            serveSelectedImageAndCast();
        });
        TextView slideSettings = button("⚙ إعدادات عرض الصور", PANEL2, WHITE);
        LinearLayout.LayoutParams settingsLp = lp(-1, 42);
        settingsLp.topMargin = dp(8);
        content.addView(slideSettings, settingsLp);
        slideSettings.setOnClickListener(v -> showSlideshowSettings());

        if (slideshowQueue.size() > 1) {
            int slideSeconds = Math.max(1, prefs.getInt("slideshow_interval_seconds", 5));
            TextView slide = button(slideshowRunning ? "إيقاف عرض الشرائح" : "عرض الشرائح تلقائيًا كل " + slideSeconds + " ثوانٍ", PANEL2, GOLD);
            LinearLayout.LayoutParams slp=lp(-1,46); slp.topMargin=dp(8); content.addView(slide,slp);
            slide.setOnClickListener(v -> {
                if (slideshowRunning) {
                    slideshowRunning = false;
                    slideshowHandler.removeCallbacks(slideshowRunnable);
                    slide.setText("عرض الشرائح تلقائيًا كل " + Math.max(1, prefs.getInt("slideshow_interval_seconds", 5)) + " ثوانٍ");
                } else {
                    slideshowRunning = true;
                    currentSlideIndex = 0;
                    selectedImageUri = slideshowQueue.get(0);
                    serveSelectedImageAndCast();
                    slideshowHandler.postDelayed(slideshowRunnable,
                            Math.max(1, prefs.getInt("slideshow_interval_seconds", 5)) * 1000L);
                    slide.setText("إيقاف عرض الشرائح");
                }
            });
        }
        TextView back = button("الرجوع للرئيسية", PANEL2, WHITE);
        LinearLayout.LayoutParams bp = lp(-1, 44); bp.topMargin = dp(8);
        content.addView(back, bp);
        back.setOnClickListener(v -> showHome());
    }

    private void showSlideshowSettings() {
        final String[] labels = {"3 ثوانٍ", "5 ثوانٍ", "10 ثوانٍ", "15 ثانية", "30 ثانية", "60 ثانية"};
        final int[] values = {3, 5, 10, 15, 30, 60};
        int selected = 1;
        int current = Math.max(1, prefs.getInt("slideshow_interval_seconds", 5));
        for (int i = 0; i < values.length; i++) if (values[i] == current) selected = i;
        new AlertDialog.Builder(this)
                .setTitle("مدة عرض كل صورة")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    prefs.edit().putInt("slideshow_interval_seconds", values[which]).apply();
                    dialog.dismiss();
                    showPhoneGallery();
                    Toast.makeText(this, "تم ضبط مدة الصورة على " + labels[which], Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private void quickLink(LinearLayout parent,String title,String url) {
        TextView t=button(title+"     ↗",PANEL,WHITE);
        LinearLayout.LayoutParams p=lp(-1,48);p.topMargin=dp(6);
        parent.addView(t,p);
        t.setOnClickListener(v->{showBrowser(); address.setText(url);loadAddress();});
    }

    private void showQuickSitesDialog() {
        ArrayList<JSONObject> sites = new ArrayList<>();
        String[][] builtIns = {
                {"YouTube", "https://m.youtube.com"}, {"Facebook", "https://m.facebook.com"},
                {"TikTok", "https://www.tiktok.com"}, {"Instagram", "https://www.instagram.com"},
                {"X / Twitter", "https://x.com"}, {"Threads", "https://www.threads.net"}
        };
        JSONArray hidden;
        try { hidden = new JSONArray(prefs.getString("hidden_builtin_sites", "[]")); }
        catch (Exception ignored) { hidden = new JSONArray(); }
        java.util.HashSet<String> hiddenUrls = new java.util.HashSet<>();
        for (int i = 0; i < hidden.length(); i++) hiddenUrls.add(hidden.optString(i));
        for (String[] site : builtIns) {
            if (hiddenUrls.contains(site[1])) continue;
            JSONObject item = new JSONObject();
            try { item.put("name", site[0]); item.put("url", site[1]); sites.add(item); }
            catch (org.json.JSONException ignored) { }
        }
        JSONArray custom = readCustomSites();
        for (int i = 0; i < custom.length(); i++) {
            JSONObject item = custom.optJSONObject(i);
            if (item != null && BrowserEngine.isWebUrl(item.optString("url", ""))) sites.add(item);
        }
        if (sites.isEmpty()) {
            Toast.makeText(this, "لا توجد مواقع سريعة", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[sites.size()];
        for (int i = 0; i < sites.size(); i++) labels[i] = sites.get(i).optString("name", siteHostLabel(sites.get(i).optString("url", "")));
        new AlertDialog.Builder(this).setTitle("المواقع السريعة")
                .setItems(labels, (dialog, which) -> {
                    String url = sites.get(which).optString("url", "");
                    showBrowser();
                    address.setText(url);
                    loadAddress();
                })
                .setPositiveButton("إضافة موقع", (dialog, which) -> showAddCustomSiteDialog())
                .setNegativeButton("إغلاق", null).show();
    }

    private void showBrowser() {
        hideKeyboard();
        header.setVisibility(View.VISIBLE); bottom.setVisibility(View.VISIBLE);
        currentPage="browser";
        resetContent();
        if(web==null) createWebView();
        ensureBrowserTabRegistered();
        browserTools=column();
        LinearLayout addressRow=row();
        address=new EditText(this);
        address.setSingleLine(true);
        address.setTextSize(14);
        address.setTextColor(WHITE);
        address.setHintTextColor(MUTED);
        address.setHint("ابحث أو اكتب رابط الموقع");
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        address.setPadding(dp(12),0,dp(12),0);
        address.setBackground(shape(PANEL2,BLUE,14));
        TextView capture=button("🎯",Color.rgb(105,35,45),WHITE);
        capture.setTextSize(16);
        capture.setIncludeFontPadding(false);
        capture.setGravity(Gravity.CENTER);
        capture.setPadding(0,0,0,0);
        capture.setContentDescription("عرض روابط الفيديو والصوت التي التقطها المتصفح");
        capture.setBackground(shape(Color.rgb(105,35,45),Color.rgb(220,45,60),50));
        LinearLayout.LayoutParams cap=lp(38,38);cap.setMargins(0,0,dp(5),0);addressRow.addView(capture,cap);
        capture.setOnClickListener(v -> showDetectedMediaDialog());
        addressRow.addView(address,new LinearLayout.LayoutParams(0,dp(48),1));
        TextView voice=button("🎙",PANEL2,GOLD);
        voice.setTextSize(18);
        voice.setIncludeFontPadding(false);
        voice.setGravity(Gravity.CENTER);
        voice.setPadding(0,0,0,0);
        voice.setContentDescription("البحث الصوتي باستخدام الميكروفون");
        LinearLayout.LayoutParams voiceParams=lp(42,42);voiceParams.setMargins(0,0,dp(4),0);
        addressRow.addView(voice,voiceParams);
        voice.setOnClickListener(v -> beginNativeVoiceSearch(address));
        TextView clear=button("×",PANEL2,WHITE);
        clear.setContentDescription("مسح عنوان الرابط");
        LinearLayout.LayoutParams clp=lp(32,42);clp.setMargins(dp(3),0,0,0);addressRow.addView(clear,clp);
        clear.setOnClickListener(v -> address.setText(""));
        TextView go=button("↵",BLUE,WHITE);
        go.setContentDescription("فتح الرابط أو تنفيذ البحث");
        LinearLayout.LayoutParams gp=lp(34,42);gp.setMargins(dp(3),0,0,0);addressRow.addView(go,gp);
        browserTools.addView(addressRow);
        browserLanding = buildInstalledSocialLanding();
        browserTools.addView(browserLanding, lp(-1, -2));
        browserProgressBar = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        browserProgressBar.setMax(100);
        browserProgressBar.setProgress(0);
        browserProgressBar.setVisibility(View.GONE);
        if (Build.VERSION.SDK_INT >= 21) {
            browserProgressBar.setProgressTintList(android.content.res.ColorStateList.valueOf(GOLD));
            browserProgressBar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(PANEL2));
        }
        LinearLayout.LayoutParams browserProgressParams = lp(-1,3);
        browserProgressParams.setMargins(dp(4),0,dp(4),dp(3));
        browserTools.addView(browserProgressBar,browserProgressParams);
        LinearLayout controls=row();
        controls.setGravity(Gravity.CENTER_VERTICAL);
        // Fixed visual order from left to right: refresh, back, home, forward, more.
        controls.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        addSmallControl(controls,"↻",()->web.reload());
        addSmallControl(controls,"‹",()->{if(web.canGoBack())web.goBack();else Toast.makeText(this,"مفيش صفحة سابقة",Toast.LENGTH_SHORT).show();});
        addSmallControl(controls,"⌂",()->showHome());
        addSmallControl(controls,"›",()->{if(web.canGoForward())web.goForward();else Toast.makeText(this,"مفيش صفحة تالية",Toast.LENGTH_SHORT).show();});
        TextView more = button("⋮", PANEL2, GOLD);
        more.setContentDescription("المزيد من أدوات المتصفح");
        controls.addView(more, new LinearLayout.LayoutParams(0, dp(34), 1f));
        more.setOnClickListener(v -> {
            android.widget.PopupMenu menu = new android.widget.PopupMenu(this, more);
            menu.getMenu().add("إضافة تبويب").setOnMenuItemClickListener(item -> { openNewBrowserTab(); return true; });
            menu.getMenu().add("علامات التبويب").setOnMenuItemClickListener(item -> { showBrowserTabsDialog(); return true; });
            menu.getMenu().add("المواقع السريعة").setOnMenuItemClickListener(item -> { showQuickSitesDialog(); return true; });
            menu.getMenu().add("المفضلة").setOnMenuItemClickListener(item -> { saveBookmark(); return true; });
            menu.getMenu().add("الإعدادات").setOnMenuItemClickListener(item -> { showBrowserSettingsDialog(); return true; });
            menu.getMenu().add("القائمة الجانبية").setOnMenuItemClickListener(item -> { openSideDrawer(); return true; });
            menu.show();
        });
        content.addView(browserTools,lp(-1,-2));
        pageTitle=text("جاهز للتصفح",11,MUTED,false);
        pageTitle.setVisibility(View.GONE);
        content.addView(pageTitle,lp(-1,0));
        if(web.getParent()!=null) ((android.view.ViewGroup)web.getParent()).removeView(web);
        content.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        boolean hasPage = web.getUrl() != null && !web.getUrl().trim().isEmpty()
                && !"about:blank".equalsIgnoreCase(web.getUrl());
        web.setVisibility(hasPage ? View.VISIBLE : View.GONE);
        browserLanding.setVisibility(hasPage ? View.GONE : View.VISIBLE);
        // Keep browser navigation controls, but move video capture into the compact TV icon beside the URL.
        castActionButton = capture;
        capture.setText("🎯" + (mediaOrder.isEmpty() ? "" : " " + mediaOrder.size()));
        if (!mediaOrder.isEmpty()) {
            capture.setBackground(shape(Color.rgb(190,25,45), Color.rgb(255,70,80), 50));
            capture.setContentDescription("تم التقاط " + mediaOrder.size() + " رابط وسائط؛ اضغط لعرضها");
        }
        mediaLabel = null;
        mediaPanel = null;
        LinearLayout.LayoutParams navParams = lp(-1,44);
        navParams.topMargin = dp(2);
        content.addView(controls, navParams);
        go.setOnClickListener(v->{hideKeyboard();loadAddress();});
        address.setOnEditorActionListener((v,id,event)->{
            if(id==EditorInfo.IME_ACTION_GO || id==EditorInfo.IME_ACTION_SEARCH || (event!=null && event.getKeyCode()==KeyEvent.KEYCODE_ENTER && event.getAction()==KeyEvent.ACTION_DOWN)){hideKeyboard();loadAddress();return true;} return false;
        });
        if(hasPage) address.setText(web.getUrl());
        refreshConnectionLabel();
    }

    private LinearLayout buildInstalledSocialLanding() {
        // Website shortcuts, never launchers for installed native apps.
        LinearLayout landing = column();
        landing.setPadding(dp(8), dp(12), dp(8), dp(8));
        TextView heading = text("افتح المنصة داخل متصفح AboEzzat", 15, WHITE, true);
        heading.setGravity(Gravity.CENTER);
        landing.addView(heading, lp(-1, 34));

        String[][] sites = {
                {"YouTube", "https://m.youtube.com/", "com.google.android.youtube", "▶"},
                {"Facebook", "https://m.facebook.com/", "com.facebook.katana", "f"},
                {"TikTok", "https://www.tiktok.com/", "com.zhiliaoapp.musically", "♪"},
                {"Instagram", "https://www.instagram.com/", "com.instagram.android", "◎"},
                {"X", "https://x.com/", "com.twitter.android", "𝕏"},
                {"Threads", "https://www.threads.net/", "com.instagram.barcelona", "@"}
        };

        HorizontalScrollView horizontal = new HorizontalScrollView(this);
        horizontal.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = row();
        strip.setGravity(Gravity.CENTER_VERTICAL);
        for (String[] site : sites) {
            final String siteName = site[0];
            final String siteUrl = site[1];
            LinearLayout tile = column();
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(5), dp(4), dp(5), dp(4));
            try {
                android.graphics.drawable.Drawable installedIcon =
                        getPackageManager().getApplicationIcon(site[2]);
                ImageView icon = new ImageView(this);
                icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                icon.setImageDrawable(installedIcon);
                tile.addView(icon, lp(48, 48));
            } catch (Exception notInstalled) {
                TextView icon = text(site[3], 25, GOLD, true);
                icon.setGravity(Gravity.CENTER);
                icon.setBackground(shape(PANEL2, BLUE, 14));
                tile.addView(icon, lp(48, 48));
            }
            TextView label = text(siteName, 10, WHITE, true);
            label.setGravity(Gravity.CENTER);
            tile.addView(label, lp(62, 22));
            tile.setContentDescription("فتح " + siteName + " داخل المتصفح");
            tile.setFocusable(true);
            tile.setOnClickListener(v -> {
                hideKeyboard();
                if (web == null) showBrowser();
                if (web != null) {
                    browserLanding.setVisibility(View.GONE);
                    web.setVisibility(View.VISIBLE);
                    web.loadUrl(siteUrl);
                } else {
                    Toast.makeText(MainActivity.this, "تعذّر تجهيز المتصفح الداخلي", Toast.LENGTH_SHORT).show();
                }
            });
            strip.addView(tile, lp(68, 82));
        }
        horizontal.addView(strip);
        landing.addView(horizontal, lp(-1, 90));
        return landing;
    }

    private void ensureBrowserTabRegistered() {
        if (web == null) return;
        int existing = browserTabs.indexOf(web);
        if (existing >= 0) {
            activeBrowserTab = existing;
            return;
        }
        browserTabs.add(web);
        browserTabTitles.add("تبويب " + browserTabs.size());
        activeBrowserTab = browserTabs.size() - 1;
    }

    private void openNewBrowserTab() {
        if (web != null) ensureBrowserTabRegistered();
        resetContent();
        createWebView();
        ensureBrowserTabRegistered();
        showBrowser();
        if (address != null) address.setText("");
    }

    private void switchBrowserTab(int index) {
        if (index < 0 || index >= browserTabs.size()) return;
        activeBrowserTab = index;
        web = browserTabs.get(index);
        showBrowser();
    }

    private void showBrowserTabsDialog() {
        if (web != null) ensureBrowserTabRegistered();
        if (browserTabs.isEmpty()) {
            openNewBrowserTab();
            return;
        }
        String[] labels = new String[browserTabs.size()];
        for (int i = 0; i < browserTabs.size(); i++) {
            WebView tab = browserTabs.get(i);
            String title = i < browserTabTitles.size() ? browserTabTitles.get(i) : "";
            if (tab.getUrl() != null && !tab.getUrl().trim().isEmpty() && !"about:blank".equals(tab.getUrl())) {
                labels[i] = (i == activeBrowserTab ? "● " : "") + (title == null || title.trim().isEmpty() ? tab.getUrl() : title);
            } else {
                labels[i] = (i == activeBrowserTab ? "● " : "") + "تبويب جديد " + (i + 1);
            }
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle("علامات التبويب المفتوحة (" + browserTabs.size() + ")")
                .setItems(labels, (d, which) -> switchBrowserTab(which))
                .setPositiveButton("＋ تبويب جديد", (d, which) -> openNewBrowserTab());
        if (browserTabs.size() > 1) {
            dialog.setNegativeButton("إغلاق التبويب الحالي", (d, which) -> closeCurrentBrowserTab());
        }
        dialog.setNeutralButton("إلغاء", null).show();
    }

    private void closeCurrentBrowserTab() {
        if (browserTabs.size() <= 1) {
            Toast.makeText(this, "لازم تسيب تبويب واحد مفتوح على الأقل", Toast.LENGTH_SHORT).show();
            return;
        }
        int index = Math.max(0, Math.min(activeBrowserTab, browserTabs.size() - 1));
        WebView removed = browserTabs.remove(index);
        if (index < browserTabTitles.size()) browserTabTitles.remove(index);
        try { removed.stopLoading(); removed.destroy(); } catch (Exception ignored) { }
        activeBrowserTab = Math.max(0, index - 1);
        web = browserTabs.get(activeBrowserTab);
        showBrowser();
    }

    private void createWebView() {
        web=new WebView(this);
        BrowserEngine.configure(web);
        SharedPreferences browserPrefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        WebSettings browserSettings = web.getSettings();
        browserSettings.setJavaScriptEnabled(browserPrefs.getBoolean("browser_javascript", true));
        browserSettings.setUseWideViewPort(true);
        browserSettings.setLoadWithOverviewMode(true);
        browserSettings.setSupportZoom(true);
        browserSettings.setBuiltInZoomControls(true);
        browserSettings.setDisplayZoomControls(false);
        boolean televisionUi = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_TYPE_MASK)
                == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
                || getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK);
        browserSettings.setTextZoom(Math.max(75, Math.min(100,
                browserPrefs.getInt("browser_text_zoom", televisionUi ? 82 : 88))));
        if (televisionUi) web.setInitialScale(85);
        boolean acceptCookies = browserPrefs.getBoolean("browser_cookies", true);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(acceptCookies);
        cookies.setAcceptThirdPartyCookies(web, acceptCookies);
        if (browserPrefs.getBoolean("browser_desktop_mode", false)) {
            browserSettings.setUserAgentString("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
        }
        browserSettings.setMediaPlaybackRequiresUserGesture(
                !browserPrefs.getBoolean("browser_autoplay", true));
        web.setBackgroundColor(BG);
        // Compatibility bridge for the proven legacy BrowserActivity media-capture hooks.
        web.addJavascriptInterface(new LegacyMediaCaptureBridge(), "AboEzzatBridge");
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onShowCustomView(View view, CustomViewCallback callback) {
                if (fullscreenVideoView != null) { callback.onCustomViewHidden(); return; }
                fullscreenVideoView = view;
                fullscreenVideoCallback = callback;
                orientationBeforeFullscreen = getRequestedOrientation();
                setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR);
                header.setVisibility(View.GONE);
                bottom.setVisibility(View.GONE);
                content.setVisibility(View.GONE);
                shellOverlay.addView(view, new FrameLayout.LayoutParams(-1, -1));
                getWindow().getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
            }
            @Override public void onHideCustomView() { exitVideoFullscreen(); }
            @Override public void onPermissionRequest(android.webkit.PermissionRequest request) {
                runOnUiThread(() -> requestBrowserMicrophonePermission(request));
            }
            @Override public void onPermissionRequestCanceled(android.webkit.PermissionRequest request) {
                runOnUiThread(() -> {
                    if (pendingWebPermissionRequest == request) {
                        pendingWebPermissionRequest = null;
                        Log.i("AboEzzatBrowser", "Website canceled its microphone permission request");
                    }
                });
            }
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                if (browserFileCallback != null) {
                    browserFileCallback.onReceiveValue(null);
                    browserFileCallback = null;
                }
                browserFileCallback = filePathCallback;
                try {
                    Intent picker = new Intent(Intent.ACTION_GET_CONTENT);
                    picker.addCategory(Intent.CATEGORY_OPENABLE);
                    picker.setType("*/*");
                    picker.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, fileChooserParams != null && fileChooserParams.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                    startActivityForResult(Intent.createChooser(picker, "اختار ملفًا"), PICK_BROWSER_FILE_REQUEST);
                    return true;
                } catch (Exception e) {
                    browserFileCallback.onReceiveValue(null);
                    browserFileCallback = null;
                    Toast.makeText(MainActivity.this, "تعذّر فتح اختيار الملفات", Toast.LENGTH_SHORT).show();
                    return false;
                }
            }
            @Override public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, android.os.Message resultMsg) {
                if (!isUserGesture) {
                    Toast.makeText(MainActivity.this, "تم منع نافذة منبثقة غير مطلوبة", Toast.LENGTH_SHORT).show();
                    return false;
                }
                final WebView popupWeb = new WebView(MainActivity.this);
                WebSettings popupSettings = popupWeb.getSettings();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    popupSettings.setSafeBrowsingEnabled(true);
                }
                popupSettings.setJavaScriptEnabled(true);
                popupSettings.setAllowFileAccess(false);
                popupSettings.setAllowContentAccess(true);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
                    popupSettings.setAllowFileAccessFromFileURLs(false);
                    popupSettings.setAllowUniversalAccessFromFileURLs(false);
                }
                popupSettings.setDomStorageEnabled(true);
                popupSettings.setDatabaseEnabled(true);
                popupSettings.setJavaScriptCanOpenWindowsAutomatically(false);
                popupSettings.setSupportMultipleWindows(true);
                popupSettings.setUserAgentString(view.getSettings().getUserAgentString());
                popupSettings.setMediaPlaybackRequiresUserGesture(
                        view.getSettings().getMediaPlaybackRequiresUserGesture());
                CookieManager.getInstance().setAcceptCookie(true);
                CookieManager.getInstance().setAcceptThirdPartyCookies(popupWeb, true);
                // Video sites frequently move the actual player into target=_blank.
                // Give that popup the exact same capture bridge as the main browser.
                popupWeb.addJavascriptInterface(new LegacyMediaCaptureBridge(), "AboEzzatBridge");

                final android.app.Dialog dialog = new android.app.Dialog(MainActivity.this);
                dialog.setContentView(popupWeb);
                dialog.setOnDismissListener(d -> {
                    try { popupWeb.stopLoading(); popupWeb.destroy(); } catch (Exception ignored) { }
                });
                dialog.show();
                if (dialog.getWindow() != null) {
                    dialog.getWindow().setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT);
                }
                popupWeb.setWebViewClient(new WebViewClient() {
                    @Override public WebResourceResponse shouldInterceptRequest(WebView child, WebResourceRequest request) {
                        String requestUrl = request == null || request.getUrl() == null ? "" : request.getUrl().toString();
                        if (prefs.getBoolean("browser_adblock", true) && isKnownAdRequest(requestUrl)) {
                            return new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(new byte[0]));
                        }
                        // The popup player is a separate WebView: without this call its
                        // extensionless Facebook/Instagram/TikTok/X CDN streams were invisible.
                        if (BrowserEngine.isWebUrl(requestUrl)) {
                            java.util.Map<String,String> headers = request == null
                                    ? java.util.Collections.emptyMap() : request.getRequestHeaders();
                            detectMedia(requestUrl, headers);
                        }
                        return super.shouldInterceptRequest(child, request);
                    }
                    @Override public void onPageFinished(WebView child, String loadedUrl) {
                        super.onPageFinished(child, loadedUrl);
                        if (child == popupWeb && BrowserEngine.isWebUrl(loadedUrl)) {
                            installLegacyMediaCaptureHooks(child);
                            scanPageMediaAndSkipAds(child);
                        }
                    }
                    @Override public void onSafeBrowsingHit(WebView child, WebResourceRequest request,
                            int threatType, android.webkit.SafeBrowsingResponse response) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                            response.backToSafety(true);
                            runOnUiThread(() -> Toast.makeText(MainActivity.this,
                                    "تم حظر موقع تحذر منه ميزة التصفح الآمن", Toast.LENGTH_LONG).show());
                        }
                    }
                    @Override public boolean shouldOverrideUrlLoading(WebView child, WebResourceRequest request) {
                        Uri uri = request.getUrl();
                        String scheme = uri != null ? uri.getScheme() : null;
                        if (prefs.getBoolean("browser_adblock", true) && uri != null && isKnownAdRequest(uri.toString())) return true;
                        return scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
                    }
                    @Override public boolean onRenderProcessGone(WebView child, android.webkit.RenderProcessGoneDetail detail) {
                        try { child.destroy(); } catch (Exception ignored) { }
                        if (!isFinishing() && dialog.isShowing()) dialog.dismiss();
                        Toast.makeText(MainActivity.this, "تم إغلاق نافذة الويب بعد تعطلها", Toast.LENGTH_SHORT).show();
                        return true;
                    }
                });
                popupWeb.setWebChromeClient(new WebChromeClient() {
                    @Override public void onCloseWindow(WebView window) {
                        if (!isFinishing() && dialog.isShowing()) dialog.dismiss();
                    }
                    @Override public void onPermissionRequest(android.webkit.PermissionRequest request) {
                        runOnUiThread(() -> requestBrowserMicrophonePermission(request));
                    }
                    @Override public void onPermissionRequestCanceled(android.webkit.PermissionRequest request) {
                        runOnUiThread(() -> {
                            if (pendingWebPermissionRequest == request) {
                                pendingWebPermissionRequest = null;
                                Log.i("AboEzzatBrowser", "Popup website canceled its microphone permission request");
                            }
                        });
                    }
                });
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popupWeb);
                resultMsg.sendToTarget();
                return true;
            }
            @Override public void onProgressChanged(WebView view,int progress){
                if (view != web || !"browser".equals(currentPage) || browserProgressBar == null) return;
                browserProgressBar.setProgress(progress);
                browserProgressBar.setVisibility(progress >= 100 ? View.GONE : View.VISIBLE);
                if(pageTitle!=null) pageTitle.setText(progress<100?"تحميل الصفحة… "+progress+"%":"تم تحميل الصفحة");
                if (progress >= 85) installLegacyMediaCaptureHooks(view);
            }
        });
        web.setWebViewClient(new WebViewClient(){
            @Override public void onPageStarted(WebView view, String url, Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                if (view == web && browserLanding != null) {
                    browserLanding.setVisibility(View.GONE);
                    web.setVisibility(View.VISIBLE);
                }
                if (view == web && BrowserEngine.isWebUrl(url)) {
                    // Each new page/video must get fresh title, poster and stream rows.
                    // Otherwise the previous Facebook/Instagram clip can remain selected.
                    lastPageMediaTitle = "";
                    lastPageMediaPoster = "";
                    currentPlayingVideoTitle = "";
                    currentPlayingVideoPoster = "";
                    currentPlayingVideoUrl = "";
                    clearDetectedMedia();
                }
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request == null ? null : request.getUrl();
                if (uri == null) return true;
                String target = uri.toString();
                if (prefs.getBoolean("browser_adblock", true) && isKnownAdRequest(target)) return true;
                String scheme = uri.getScheme();
                // Keep web navigation in WebView; block app/deep-link schemes.
                return scheme == null || !("http".equalsIgnoreCase(scheme)
                        || "https".equalsIgnoreCase(scheme));
            }
            @Override @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url == null) return true;
                String scheme = Uri.parse(url).getScheme();
                return scheme == null || !("http".equalsIgnoreCase(scheme)
                        || "https".equalsIgnoreCase(scheme));
            }
            @Override public void onSafeBrowsingHit(WebView view, WebResourceRequest request,
                    int threatType, android.webkit.SafeBrowsingResponse response) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    response.backToSafety(true);
                    runOnUiThread(() -> Toast.makeText(MainActivity.this,
                            "تم حظر موقع تحذر منه ميزة التصفح الآمن", Toast.LENGTH_LONG).show());
                }
            }
            @Override public boolean onRenderProcessGone(WebView crashedView, android.webkit.RenderProcessGoneDetail detail) {
                final int crashedIndex = browserTabs.indexOf(crashedView);
                if (crashedIndex >= 0) {
                    // Android may terminate a renderer shared by more than one WebView.
                    // Rebuild every tab to avoid retaining sibling WebViews backed by a dead renderer.
                    java.util.ArrayList<String> savedUrls = new java.util.ArrayList<>();
                    java.util.ArrayList<String> savedTitles = new java.util.ArrayList<>();
                    for (int i = 0; i < browserTabs.size(); i++) {
                        WebView tab = browserTabs.get(i);
                        String url = "";
                        try {
                            String candidate = tab.getUrl();
                            if (BrowserEngine.isWebUrl(candidate)) url = candidate;
                        } catch (Exception ignored) { }
                        if (url.isEmpty() && i == activeBrowserTab) {
                            String lastKnownUrl = prefs.getString("last_browser_url", "");
                            if (BrowserEngine.isWebUrl(lastKnownUrl)) url = lastKnownUrl;
                        }
                        savedUrls.add(url);
                        savedTitles.add(i < browserTabTitles.size() ? browserTabTitles.get(i) : "تبويب " + (i + 1));
                    }
                    final int restoreIndex = Math.max(0, Math.min(activeBrowserTab, savedUrls.size() - 1));
                    for (WebView tab : new java.util.ArrayList<>(browserTabs)) {
                        try { tab.stopLoading(); } catch (Exception ignored) { }
                        try { tab.destroy(); } catch (Exception ignored) { }
                    }
                    browserTabs.clear();
                    browserTabTitles.clear();

                    for (int i = 0; i < savedUrls.size(); i++) {
                        createWebView();
                        WebView freshTab = web;
                        browserTabs.add(freshTab);
                        browserTabTitles.add(savedTitles.get(i));
                    }
                    activeBrowserTab = restoreIndex;
                    web = browserTabs.get(activeBrowserTab);
                    showBrowser();

                    // Renderer termination is often caused by memory pressure. Reopening every
                    // heavy page at once can immediately trigger another crash. Keep the other
                    // tabs available as fresh tabs, but restore only the page the user was viewing.
                    final WebView activeFreshTab = browserTabs.get(restoreIndex);
                    final String activeRestoreUrl = savedUrls.get(restoreIndex);
                    if (!activeRestoreUrl.isEmpty()) {
                        receiverMonitorHandler.postDelayed(() -> {
                            if (!isFinishing() && browserTabs.contains(activeFreshTab)
                                    && BrowserEngine.isWebUrl(activeRestoreUrl)) {
                                try { activeFreshTab.loadUrl(activeRestoreUrl); } catch (Exception ignored) { }
                            }
                        }, 500L);
                    }
                    Toast.makeText(MainActivity.this,
                            "أندرويد أوقف عملية عرض الصفحة؛ أعدنا تجهيز المتصفح ومحاولة استعادة الصفحة",
                            Toast.LENGTH_LONG).show();
                    return true;
                }

                // A crashed popup is isolated and closed; it is not part of the tab collection.
                try { crashedView.stopLoading(); } catch (Exception ignored) { }
                try { crashedView.destroy(); } catch (Exception ignored) { }
                Toast.makeText(MainActivity.this, "تعذّر عرض نافذة الويب وتم إغلاقها", Toast.LENGTH_SHORT).show();
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                String requestUrl = request.getUrl().toString();
                if (prefs.getBoolean("browser_adblock", true) && isKnownAdRequest(requestUrl)) {
                    return new WebResourceResponse("text/plain", "UTF-8", new ByteArrayInputStream(new byte[0]));
                }
                java.util.Map<String,String> requestHeaders = request.getRequestHeaders();
                detectMedia(requestUrl, requestHeaders);
                return super.shouldInterceptRequest(view,request);
            }
            @Override public void onPageFinished(WebView view,String url){
                if (BrowserEngine.isWebUrl(url)) {
                    // Keep a lightweight recovery point so a renderer crash cannot erase
                    // the only copy of the active page URL.
                    prefs.edit().putString("last_browser_url", url).apply();
                }
                if (view == web) {
                    if(address!=null && "browser".equals(currentPage)) address.setText(url);
                    int tabIndex = browserTabs.indexOf(view);
                    if (tabIndex >= 0) {
                        String title = view.getTitle();
                        browserTabTitles.set(tabIndex, title == null || title.trim().isEmpty() ? url : title);
                    }
                }
                try { CookieManager.getInstance().flush(); } catch (Exception ignored) { }
                saveHistory(url);
                saveHistoryTitle(url, view.getTitle());
                // Reuse the legacy BrowserActivity's play() hook alongside the current page scanner.
                installLegacyMediaCaptureHooks(view);
                scanPageMediaAndSkipAds(view);
                if (view == web) refreshCurrentVideoIndicator();
            }
        });
        web.setDownloadListener((url,ua,disposition,mime,length)->downloadUrl(url,mime));
    }

    private String currentPlayingVideoUrl = "";

    private void refreshCurrentVideoIndicator() {
        if (web == null) return;
        String js = "(function(){var vs=[].slice.call(document.querySelectorAll('video'));"
                + "var v=vs.find(function(x){return !x.paused&&!x.ended&&x.readyState>=2&&(x.currentSrc||x.src);})"
                + "||vs.find(function(x){return !x.paused&&!x.ended&&(x.currentSrc||x.src);});"
                + "return v?(v.currentSrc||v.src||''):'';})()";
        web.evaluateJavascript(js, value -> {
            try {
                Object parsed = new org.json.JSONTokener(value == null ? "\"\"" : value).nextValue();
                String url = parsed == null ? "" : String.valueOf(parsed);
                if (!url.isEmpty() && !"null".equals(url)
                        && !url.startsWith("blob:") && isVideoCandidate(url)) {
                    currentPlayingVideoUrl = url;
                    if (castActionButton != null) {
                        castActionButton.clearAnimation();
                        castActionButton.setText("▶");
                        castActionButton.setTextColor(WHITE);
                        castActionButton.setBackground(shape(GOLD, GOLD, 50));
                        castActionButton.setContentDescription("تم العثور على فيديو قابل للإرسال");
                    }
                }
            } catch (Exception ignored) { }
        });
    }

    private interface ExtractionResult {
        void success(String mediaUrl, String engine);
        void failure(String reason);
    }

    private int extractionGeneration = 0;

    private void captureCurrentPlayingVideo() {
        if (web == null || !"browser".equals(currentPage)) {
            updateExtractionNotification("مشاركة AboEzzat", "افتح صفحة الفيديو في المتصفح أولًا.", false);
            return;
        }
        final String pageUrl = web.getUrl();
        if (!BrowserEngine.isWebUrl(pageUrl)) {
            updateExtractionNotification("مشاركة AboEzzat", "رابط الصفحة غير صالح.", false);
            return;
        }
        final int generation = ++extractionGeneration;
        if (castActionButton != null) {
            castActionButton.clearAnimation();
            castActionButton.setText("▶");
            castActionButton.setTextColor(WHITE);
            castActionButton.setBackground(shape(GOLD, GOLD, 50));
        }

        final String configuredApi = prefs == null ? "" : prefs.getString("extractor_api_base", "").trim();
        final String socialEngineToken = prefs == null ? "" : prefs.getString("social_engine_token", "").trim();
        final boolean useSocialEngine = isEngineEnabled("socialengine")
                && !configuredApi.isEmpty() && socialEngineToken.length() >= 32;
        final String apiKey = prefs == null ? "" : prefs.getString("rapid_api_key", "").trim();
        final boolean useRapid = isEngineEnabled("rapidapi") && !apiKey.isEmpty();
        final boolean useFast = isEngineEnabled("fast");
        final boolean useOkHttp = isEngineEnabled("okhttp");
        final boolean useWebView = isEngineEnabled("webview");
        int enabled = (useFast ? 1 : 0) + (useOkHttp ? 1 : 0)
                + (useRapid ? 1 : 0) + (useWebView ? 1 : 0) + (useSocialEngine ? 1 : 0);
        if (enabled == 0) {
            String message = isEngineEnabled("socialengine")
                    ? "اضبط عنوان Social Engine والتوكن من الإعدادات، أو فعّل محركًا بديلًا بإعداداته."
                    : "كل محركات الاستخراج متوقفة. فعّل محركًا واحدًا على الأقل من الإعدادات.";
            updateExtractionNotification("لا توجد محركات جاهزة", message, false);
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            return;
        }

        updateExtractionNotification("جاري البحث عن الفيديوهات",
                "تشغيل " + enabled + " محرك/محركات بالتوازي… سيتم تحديث النتائج عند وصولها.", true);
        final ParallelExtractionRun run = new ParallelExtractionRun(pageUrl, generation, enabled);
        run.setTimeout(8000L);

        // Start every configured and ready extractor, including the local Social Engine.
        if (useFast) {
            FastMediaExtractor.extractDirectMedia(pageUrl, android.webkit.CookieManager.getInstance().getCookie(pageUrl), new FastMediaExtractor.ExtractorCallback() {
                @Override public void onSuccess(String videoUrl, String platform) {
                    run.candidate(videoUrl, "FastMediaExtractor");
                }
                @Override public void onError(String error) { run.failed(); }
            });
        }
        if (useOkHttp) {
            OkHttpPageExtractor.extract(pageUrl, android.webkit.CookieManager.getInstance().getCookie(pageUrl), new OkHttpPageExtractor.Callback() {
                @Override public void onSuccess(String mediaUrl) {
                    run.candidate(mediaUrl, "OkHttp Page Parser");
                }
                @Override public void onError(String reason) { run.failed(); }
            });
        }
        if (useRapid) {
            RapidApiExtractor.resolve(apiKey, pageUrl, (mediaUrl, mediaType, message) -> {
                if (mediaUrl != null && !mediaUrl.trim().isEmpty()
                        && BrowserEngine.isWebUrl(mediaUrl) && !mediaUrl.equals(pageUrl)) {
                    run.candidate(mediaUrl, "RapidAPI");
                } else {
                    run.failed();
                }
            });
        }
        if (useSocialEngine) {
            PlatformExtractor.resolve(configuredApi, socialEngineToken, pageUrl,
                    android.webkit.CookieManager.getInstance().getCookie(pageUrl), (result, message) -> {
                if (result != null && result.url != null && !result.url.trim().isEmpty()
                        && BrowserEngine.isWebUrl(result.url) && !result.url.equals(pageUrl)
                        && !result.url.startsWith("blob:") && !result.url.startsWith("data:")) {
                    run.candidate(result.url, "Social Engine", result.headers);
                } else {
                    run.failed();
                }
            });
        }
        if (useWebView) {
            captureCurrentPlayingVideoFallback(new ExtractionResult() {
                @Override public void success(String mediaUrl, String engine) {
                    run.candidate(mediaUrl, "WebView Capture");
                }
                @Override public void failure(String reason) { run.failed(); }
            });
        }
    }

    /**
     * Collects parallel results briefly, then selects the candidate with the
     * clearest quality hint in its URL. Unknown-quality candidates remain valid.
     * Late callbacks are ignored after the winning result is dispatched.
     */
    private final class ParallelExtractionRun {
        private final String pageUrl;
        private final int generation;
        private int pending;
        private String bestUrl;
        private String bestEngine;
        private java.util.Map<String, String> bestHeaders = java.util.Collections.emptyMap();
        private int bestScore = -1;
        private final ArrayList<String> candidateUrls = new ArrayList<>();
        private final ArrayList<String> candidateEngines = new ArrayList<>();
        private final ArrayList<java.util.Map<String, String>> candidateHeaders = new ArrayList<>();
        private boolean finishScheduled;
        private boolean finished;
        private final boolean fallbackToReceiver;
        private final boolean autoSend;
        private final android.os.Handler handler =
                new android.os.Handler(android.os.Looper.getMainLooper());
        private final Runnable finishRunnable = this::finish;

        void setTimeout(long delayMs) {
            if (!finishScheduled) {
                finishScheduled = true;
                handler.postDelayed(finishRunnable, delayMs);
            }
        }

        ParallelExtractionRun(String pageUrl, int generation, int pending) {
            this(pageUrl, generation, pending, false, false);
        }

        ParallelExtractionRun(String pageUrl, int generation, int pending, boolean fallbackToReceiver) {
            this(pageUrl, generation, pending, fallbackToReceiver, false);
        }

        ParallelExtractionRun(String pageUrl, int generation, int pending, boolean fallbackToReceiver, boolean autoSend) {
            this.pageUrl = pageUrl;
            this.generation = generation;
            this.pending = pending;
            this.fallbackToReceiver = fallbackToReceiver;
            this.autoSend = autoSend;
        }

        void candidate(String url, String engine) {
            candidate(url, engine, java.util.Collections.emptyMap());
        }

        void candidate(String url, String engine, java.util.Map<String, String> headers) {
            runOnUiThread(() -> {
                if (finished || generation != extractionGeneration || isFinishing()) return;
                if (url == null || !BrowserEngine.isWebUrl(url) || url.equals(pageUrl)) {
                    failedOnMain();
                    return;
                }
                if (!candidateUrls.contains(url)) {
                    candidateUrls.add(url);
                    candidateEngines.add(engine == null ? "محرك غير معروف" : engine);
                    candidateHeaders.add(headers == null ? java.util.Collections.emptyMap()
                            : new java.util.LinkedHashMap<>(headers));
                }
                int score = mediaQualityHintScore(url);
                if (bestUrl == null || score > bestScore) {
                    bestUrl = url;
                    bestEngine = engine;
                    bestHeaders = headers == null ? java.util.Collections.emptyMap() : new java.util.LinkedHashMap<>(headers);
                    bestScore = score;
                }
                // Count this engine's response and wait for the other engines.
                // A bounded timeout below prevents a slow extractor from holding the UI forever.
                if (pending > 0) pending--;
                if (pending <= 0) finish();
            });
        }

        void failed() {
            runOnUiThread(this::failedOnMain);
        }

        private void failedOnMain() {
            if (finished || generation != extractionGeneration || isFinishing()) return;
            if (pending > 0) pending--;
            if (pending == 0) finish();
        }

        private void finish() {
            if (finished || generation != extractionGeneration || isFinishing()) return;
            finished = true;
            handler.removeCallbacks(finishRunnable);
            if (!candidateUrls.isEmpty()) {
                if (autoSend) {
                    extractionSucceeded(bestUrl, bestEngine, generation, bestHeaders);
                    return;
                }
                final String[] labels = new String[candidateUrls.size()];
                for (int i = 0; i < candidateUrls.size(); i++) {
                    int quality = mediaQualityHintScore(candidateUrls.get(i));
                    String qualityLabel = quality >= 1080 ? quality + "p"
                            : quality >= 700 ? "جودة عالية" : quality >= 400 ? "جودة متوسطة" : "الجودة غير محددة";
                    labels[i] = (i + 1) + ". " + candidateEngines.get(i) + " — " + qualityLabel;
                }
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("الفيديوهات التي التقطها Share (" + candidateUrls.size() + ")")
                        .setItems(labels, (dialog, which) -> {
                            if (which >= 0 && which < candidateUrls.size()) {
                                String selected = candidateUrls.get(which);
                                String engine = candidateEngines.get(which);
                                Toast.makeText(MainActivity.this,
                                        "تم اختيار المصدر " + (which + 1) + " من " + engine + " — جاري الإرسال…",
                                        Toast.LENGTH_SHORT).show();
                                extractionSucceeded(selected, engine, generation, candidateHeaders.get(which));
                            }
                        })
                        .setNegativeButton("إلغاء", (dialog, which) ->
                                updateExtractionNotification("تم إلغاء الإرسال", "لم يتم إرسال أي فيديو إلى Receiver.", false))
                        .show();
                updateExtractionNotification("تم العثور على فيديوهات",
                        "تم التقاط " + candidateUrls.size() + " مصدر. اختار الفيديو والجودة لإرسالهما إلى Receiver.", false);
                return;
            }
            if (autoSend) {
                // All background capture and configured extractor attempts have finished.
                // Do not restart the hidden WebView here: that created an endless retry loop
                // whenever every extractor returned no playable direct URL.
                pendingExternalShareCapture = false;
                updateExtractionNotification("تعذّر استخراج رابط مباشر",
                        "انتهت محاولات الالتقاط والمحركات المفعّلة دون العثور على بث قابل للتشغيل. يمكنك فتح الرابط يدويًا داخل Share والمحاولة من مشغل الصفحة.",
                        false);
                return;
            }
            if (fallbackToReceiver) {
                updateExtractionNotification("تجربة محركات Receiver",
                        "لم يعثر Share على رابط مباشر؛ جاري تجربة محركات الاستخراج على شاشة Receiver.", true);
                sendPlatformLinkToReceiver(pageUrl);
                return;
            }
            if (castActionButton != null) castActionButton.clearAnimation();
            updateExtractionNotification("فشل استخراج الفيديو",
                    "لم يعثر أي محرك مفعّل على رابط فيديو مباشر. قد يحتاج الموقع لتسجيل دخول أو يستخدم بثًا محميًا/غير مباشر.",
                    false);
        }
    }

    private int mediaQualityHintScore(String mediaUrl) {
        if (mediaUrl == null) return 0;
        String value = mediaUrl.toLowerCase(Locale.ROOT);
        // Use the same quality label shown in the classic-style list first.
        String detected = MediaDetector.quality(mediaUrl);
        java.util.regex.Matcher qualityMatcher =
                java.util.regex.Pattern.compile("(2160|1440|1080|720|540|480|360|240)p").matcher(detected);
        if (qualityMatcher.find()) {
            try { return Integer.parseInt(qualityMatcher.group(1)); } catch (Exception ignored) { }
        }
        int[] heights = {2160, 1440, 1080, 720, 540, 480, 360, 240};
        for (int height : heights) {
            String number = String.valueOf(height);
            if (value.contains(number + "p") || value.contains("height=" + number)
                    || value.contains("quality=" + number) || value.contains("res=" + number)
                    || value.contains("resolution=" + number)) return height;
        }
        if (value.contains("quality=hd") || value.contains("high")) return 700;
        if (value.contains("quality=sd") || value.contains("medium")) return 400;
        return 0;
    }

    private void extractionSucceeded(String mediaUrl, String engine, int generation) {
        extractionSucceeded(mediaUrl, engine, generation, java.util.Collections.emptyMap());
    }

    private void extractionSucceeded(String mediaUrl, String engine, int generation, java.util.Map<String, String> headers) {
        if (generation != extractionGeneration || mediaUrl == null || !BrowserEngine.isWebUrl(mediaUrl)) return;
        currentPlayingVideoUrl = mediaUrl;
        if (pendingExternalShareCapture && generation == extractionGeneration) {
            sharedCaptureSent = true;
            pendingExternalShareCapture = false;
            destroySharedCaptureWebView();
        }
        if (castActionButton != null) castActionButton.clearAnimation();
        updateExtractionNotification("تم استخراج الفيديو", "نجح " + engine + "؛ جاري إرسال الرابط إلى Receiver…", true);
        castExtractedUrlSilently(mediaUrl, generation, headers);
    }

    private void castExtractedUrlSilently(String mediaUrl, int generation) {
        castExtractedUrlSilently(mediaUrl, generation, java.util.Collections.emptyMap());
    }

    private void castExtractedUrlSilently(String mediaUrl, int generation, java.util.Map<String, String> headers) {
        if (generation != extractionGeneration || mediaUrl == null || !BrowserEngine.isWebUrl(mediaUrl)) return;
        currentPlayingVideoUrl = mediaUrl;
        if (castActionButton != null) castActionButton.clearAnimation();
        if (receiverIp == null || receiverIp.trim().isEmpty()) {
            pendingExtractedMediaUrl = mediaUrl;
            pendingExtractedMediaHeaders = headers == null ? java.util.Collections.emptyMap()
                    : new java.util.LinkedHashMap<>(headers);
            pendingExtractedMediaGeneration = generation;
            updateExtractionNotification("تم استخراج الفيديو",
                    "جاري البحث عن جهاز Receiver لإرسال الفيديو المستخرج…", true);
            discoverReceiverInBackground();
            return;
        }
        sendExtractedMediaToReceiver(receiverIp.trim(), mediaUrl, generation, headers);
    }

    private void sendPendingExtractedMediaToReceiver(String ip) {
        String mediaUrl = pendingExtractedMediaUrl;
        int generation = pendingExtractedMediaGeneration;
        java.util.Map<String, String> headers = pendingExtractedMediaHeaders;
        pendingExtractedMediaUrl = "";
        pendingExtractedMediaHeaders = java.util.Collections.emptyMap();
        if (!mediaUrl.isEmpty()) sendExtractedMediaToReceiver(ip, mediaUrl, generation, headers);
    }

    private void sendExtractedMediaToReceiver(String ip, String mediaUrl, int generation,
                                               java.util.Map<String, String> headers) {
        if (generation != extractionGeneration || ip == null || ip.trim().isEmpty()) return;
        rememberCastUrl(mediaUrl);
        CapturedMedia captured = new CapturedMedia(mediaUrl,
                lastPageMediaTitle, lastPageMediaPoster, "", "", headers);
        CastingManager.sendWithHeaders(ip, captured, (success, message) -> runOnUiThread(() -> {
            if (generation != extractionGeneration || isFinishing()) return;
            receiverConnected = success;
            refreshConnectionLabel();
            if (success) {
                receiverRediscoveryAttemptGeneration = -1;
                updateExtractionNotification("تم إرسال الفيديو",
                        "Receiver استلم الرابط؛ جاري التحقق من بدء تشغيل الفيديو على الشاشة.", false);
                trackReceiverExtraction(ip);
            } else {
                String error = message == null ? "تعذر إرسال الرابط إلى Receiver." : message;
                // A saved IP/port can become stale after the TV changes network or port.
                // Keep the exact stream and its headers, then perform one verified rescan.
                if (receiverRediscoveryAttemptGeneration != generation) {
                    receiverRediscoveryAttemptGeneration = generation;
                    pendingExtractedMediaUrl = mediaUrl;
                    pendingExtractedMediaHeaders = headers == null
                            ? java.util.Collections.emptyMap() : new java.util.LinkedHashMap<>(headers);
                    pendingExtractedMediaGeneration = generation;
                    updateExtractionNotification("إعادة البحث عن Receiver",
                            "فشل الاتصال بالعنوان المحفوظ؛ جاري البحث عن الشاشة مرة أخرى قبل إعلان الفشل.", true);
                    discoverReceiverInBackground();
                } else {
                    receiverRediscoveryAttemptGeneration = -1;
                    updateExtractionNotification("فشل إرسال الفيديو", error, false);
                    Toast.makeText(this, "تعذر الاتصال بالريسيفر بعد إعادة البحث: " + error,
                            Toast.LENGTH_LONG).show();
                }
            }
        }));
    }

    /** True only for the two platforms whose share-intent extraction needs the fast path. */
    private boolean isInstagramOrThreadsUrl(String value) {
        if (value == null || value.trim().isEmpty()) return false;
        try {
            String host = Uri.parse(value.trim()).getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("instagram.com") || host.endsWith(".instagram.com")
                    || host.equals("threads.net") || host.endsWith(".threads.net")
                    || host.equals("threads.com") || host.endsWith(".threads.com");
        } catch (Exception ignored) {
            return false;
        }
    }

    private boolean isFastExtractorPlatform(String value) {
        if (value == null) return false;
        try {
            String host = Uri.parse(value).getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("facebook.com") || host.endsWith(".facebook.com")
                    || host.equals("fb.watch") || host.endsWith(".fb.watch")
                    || host.equals("threads.net") || host.endsWith(".threads.net")
                    || host.equals("threads.com") || host.endsWith(".threads.com")
                    || host.equals("instagram.com") || host.endsWith(".instagram.com")
                    || host.equals("tiktok.com") || host.endsWith(".tiktok.com");
        } catch (Exception ignored) { return false; }
    }

    private void captureCurrentPlayingVideoFallback() {
        captureCurrentPlayingVideoFallback(new ExtractionResult() {
            @Override public void success(String mediaUrl, String engine) { castDetectedMedia(mediaUrl, engine); }
            @Override public void failure(String reason) {
                updateExtractionNotification("فشل التقاط الفيديو", reason, false);
            }
        });
    }

    private void captureCurrentPlayingVideoFallback(ExtractionResult callback) {
        final java.util.concurrent.atomic.AtomicBoolean completed = new java.util.concurrent.atomic.AtomicBoolean(false);
        final android.os.Handler timeoutHandler = new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable timeout = () -> {
            if (completed.compareAndSet(false, true)) callback.failure("انتهت مهلة التقاط WebView.");
        };
        if (web == null || !"browser".equals(currentPage)) {
            if (completed.compareAndSet(false, true)) callback.failure("المتصفح غير مفتوح.");
            return;
        }
        timeoutHandler.postDelayed(timeout, 7000L);
        String js = "(function(){var vs=[].slice.call(document.querySelectorAll('video'));"
                + "var v=vs.find(function(x){return !x.paused&&!x.ended&&x.readyState>=2;})"
                + "||vs.find(function(x){return !x.paused&&!x.ended;});"
                + "return v?(v.currentSrc||v.src||''):'';})()";
        web.evaluateJavascript(js, value -> {
            try {
                Object parsed = new org.json.JSONTokener(value == null ? "\"\"" : value).nextValue();
                String url = parsed == null ? "" : String.valueOf(parsed);
                if (!url.isEmpty() && !url.startsWith("blob:") && isVideoCandidate(url)) {
                    currentPlayingVideoUrl = url;
                    if (completed.compareAndSet(false, true)) {
                        timeoutHandler.removeCallbacks(timeout);
                        callback.success(url, "WebView");
                    }
                    return;
                }
                String candidate = null;
                if (currentPlayingVideoUrl != null && isVideoCandidate(currentPlayingVideoUrl)
                        && !currentPlayingVideoUrl.startsWith("blob:")) candidate = currentPlayingVideoUrl;
                if (candidate == null) {
                    for (int i = mediaOrder.size() - 1; i >= 0; i--) {
                        String found = mediaOrder.get(i);
                        if (isVideoCandidate(found) && !found.startsWith("blob:")
                                && !found.startsWith("data:")) { candidate = found; break; }
                    }
                }
                if (candidate != null) {
                    currentPlayingVideoUrl = candidate;
                    if (completed.compareAndSet(false, true)) {
                        timeoutHandler.removeCallbacks(timeout);
                        callback.success(candidate, "WebView");
                    }
                } else {
                    if (completed.compareAndSet(false, true)) { timeoutHandler.removeCallbacks(timeout); callback.failure("لم يكشف مشغّل الصفحة عن رابط فيديو مباشر."); }
                }
            } catch (Exception e) {
                if (completed.compareAndSet(false, true)) { timeoutHandler.removeCallbacks(timeout); callback.failure("تعذر تحليل مصدر الفيديو من WebView."); }
            }
        });
    }

    private void addSmallControl(LinearLayout row,String label,Runnable run){
        TextView b=button(label,PANEL,WHITE);
        String description = "‹".equals(label) ? "رجوع للصفحة السابقة"
                : "›".equals(label) ? "تقدم للصفحة التالية"
                : "↻".equals(label) ? "إعادة تحميل الصفحة"
                : "⌂".equals(label) ? "العودة للرئيسية"
                : "☆".equals(label) ? "إضافة للمفضلة" : label;
        if ("▣".equals(label)) description = "عرض علامات التبويب المفتوحة";
        else if ("＋".equals(label)) description = "فتح تبويب جديد";
        else if ("⚙".equals(label)) description = "إعدادات المتصفح";
        b.setContentDescription(description);
        b.setFocusable(true);
        b.setFocusableInTouchMode(true);
        b.setOnFocusChangeListener((view, focused) -> {
            // Clear, high-contrast focus feedback for Android TV / Fire TV remotes.
            b.setBackground(shape(focused ? PANEL2 : PANEL,
                    focused ? BLUE : PANEL2, 13));
            b.setTextColor(focused ? GOLD : WHITE);
            b.setElevation(focused ? dp(3) : 0);
        });
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(40),1);
        p.setMargins(dp(2),dp(2),dp(2),dp(2));
        row.addView(b,p);
        b.setOnClickListener(v->run.run());
        if ("⌂".equals(label)) {
            b.setOnLongClickListener(v -> {
                hideKeyboard();
                if (web != null) {
                    try { web.stopLoading(); web.setVisibility(View.GONE); } catch (Exception ignored) { }
                }
                if (browserTools != null) browserTools.setVisibility(View.GONE);
                clearDetectedMedia();
                currentPlayingVideoUrl = "";
                lastPageMediaTitle = "";
                lastPageMediaPoster = "";
                showHome();
                return true;
            });
        }
    }

    private void hideKeyboard() {
        try {
            View focused = getCurrentFocus();
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && focused != null) imm.hideSoftInputFromWindow(focused.getWindowToken(), 0);
            if (focused != null) focused.clearFocus();
        } catch (Exception ignored) { }
    }

    private void loadAddress(){
        hideKeyboard();
        if(address==null)return;
        String input=address.getText().toString().trim();
        if(input.isEmpty())return;
        String url=BrowserEngine.normalizeAddress(input);
        saveHistory(url);
        address.setText(url);
        if(web!=null) {
            web.setVisibility(View.VISIBLE);
            if (browserLanding != null) browserLanding.setVisibility(View.GONE);
            // Match the proven legacy browser search behavior and request language.
            java.util.Map<String, String> navigationHeaders = new java.util.HashMap<>();
            navigationHeaders.put("Accept-Language", "ar-EG,ar;q=0.9,en-US;q=0.8");
            web.loadUrl(url, navigationHeaders);
        }
    }

    /**
     * Restores the old browser's passive media scan and YouTube skip-ad helper.
     * It only records HTTP(S) video sources exposed by the page; it does not try
     * to bypass DRM, login checks, or protected blob streams.
     */
    private boolean isKnownAdRequest(String requestUrl) {
        if (requestUrl == null || requestUrl.trim().isEmpty()) return false;
        try {
            Uri uri = Uri.parse(requestUrl);
            String host = uri.getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            String[] adDomains = {
                    "doubleclick.net", "adservice.google.com", "googlesyndication.com",
                    "adcolony.com", "criteo.com", "adnxs.com", "outbrain.com",
                    "taboola.com", "popads.net", "popcash.net", "propellerads.com",
                    "exoclick.com", "smartadserver.com", "scorecardresearch.com",
                    "zedo.com", "adroll.com", "pubmatic.com", "rubiconproject.com",
                    "adsrvr.org", "advertising.com", "adform.net", "amazon-adsystem.com",
                    "bidswitch.net", "casalemedia.com", "contextweb.com", "demdex.net",
                    "everesttech.net", "flashtalking.com", "lijit.com", "media.net",
                    "moatads.com", "openx.net", "quantserve.com", "rlcdn.com",
                    "sharethrough.com", "simpli.fi", "teads.tv", "thetradedesk.com",
                    "triplelift.com", "undertone.com", "yieldmo.com", "33across.com",
                    "adsterra.com", "trafficstars.com", "hilltopads.net", "adcash.com",
                    "clickadu.com", "admaven.com", "monetag.com", "mgid.com",
                    "revcontent.com", "trafficjunky.net", "juicyads.com", "exdynsrv.com"
            };
            for (String domain : adDomains) {
                if (host.equals(domain) || host.endsWith("." + domain)) return true;
            }
            String path = uri.getPath();
            String lowerPath = path == null ? "" : path.toLowerCase(Locale.ROOT);
            return (host.equals("pagead2.googlesyndication.com")
                    || host.equals("googleads.g.doubleclick.net")
                    || host.equals("www.googleadservices.com"))
                    && (lowerPath.contains("pagead") || lowerPath.contains("ads"));
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Receives legacy browser candidates and separately confirmed background-player captures. */
    private final class LegacyMediaCaptureBridge {
        @android.webkit.JavascriptInterface
        public void onMetaFound(String title, String posterUrl) {
            if (title != null && !title.trim().isEmpty()) {
                lastPageMediaTitle = title.replace("Instagram: ", "").replace("on Instagram", "").trim();
            }
            if (posterUrl != null && BrowserEngine.isWebUrl(posterUrl)) {
                lastPageMediaPoster = posterUrl;
            }
        }

        @android.webkit.JavascriptInterface
        public void onVideoPlayingWithPoster(String mediaUrl, String title, String posterUrl) {
            handleCapturedVideo(mediaUrl, title, posterUrl, false);
        }

        @android.webkit.JavascriptInterface
        public void onActiveVideoFound(String mediaUrl, String title, String posterUrl) {
            // This callback is used only by scanSharedCapturePage after checking that
            // the largest visible, non-ad HTML5 video is actively playing.
            handleCapturedVideo(mediaUrl, title, posterUrl, true);
        }

        private void handleCapturedVideo(String mediaUrl, String title, String posterUrl,
                                         boolean activePlayerConfirmed) {
            if (mediaUrl == null || !BrowserEngine.isWebUrl(mediaUrl) || isObviousNonVideoMedia(mediaUrl)) return;
            final String incomingTitle = title == null ? "" : title.trim();
            final String incomingPoster = posterUrl != null && BrowserEngine.isWebUrl(posterUrl) ? posterUrl : "";
            if (!incomingTitle.isEmpty()) lastPageMediaTitle = incomingTitle;
            if (!incomingPoster.isEmpty()) lastPageMediaPoster = incomingPoster;
            // Preserve the classic Share behavior: once the legacy WebView exposes a
            // recognizable direct stream (MP4/HLS/social video URL), send it without
            // requiring the newer active-player heuristic. That heuristic often fails
            // for Facebook/Threads players whose video element stays paused in WebView.
            final boolean legacyDirectCandidate = isVideoCandidate(mediaUrl)
                    && !isObviousNonVideoMedia(mediaUrl);

            // JavascriptInterface methods run on a WebView background thread. Keep all
            // WebView teardown, notifications, Toasts and casting state on Android's UI thread.
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                boolean changedVideo = false;
                if (currentPlayingVideoUrl != null && !currentPlayingVideoUrl.isEmpty()) {
                    String previousKey = mediaIdentityKey(currentPlayingVideoUrl);
                    String incomingKey = mediaIdentityKey(mediaUrl);
                    changedVideo = !previousKey.equals(incomingKey);
                    // Some social CDNs reuse a generic stream path; a changed player poster/title
                    // is an additional signal that the user moved to a different clip.
                    if (!changedVideo && !incomingPoster.isEmpty() && !currentPlayingVideoPoster.isEmpty()
                            && !incomingPoster.equals(currentPlayingVideoPoster)) changedVideo = true;
                    if (!changedVideo && !incomingTitle.isEmpty() && !currentPlayingVideoTitle.isEmpty()
                            && !incomingTitle.equals(currentPlayingVideoTitle)) changedVideo = true;
                }
                if (changedVideo) {
                    clearDetectedMedia();
                    currentPlayingVideoPoster = "";
                    currentPlayingVideoTitle = "";
                }
                confirmedPlayerVideoUrls.add(mediaUrl);
                currentPlayingVideoUrl = mediaUrl;
                if (!incomingPoster.isEmpty()) currentPlayingVideoPoster = incomingPoster;
                if (!incomingTitle.isEmpty()) currentPlayingVideoTitle = incomingTitle;
                detectMedia(mediaUrl);

                // Do not auto-cast a page's OG video, preload, preview, or generic play() event.
                // Background auto-cast is allowed only after the active visible player scan confirms it.
                if ((activePlayerConfirmed || legacyDirectCandidate) && pendingExternalShareCapture
                        && sharedCaptureWebView != null
                        && sharedCaptureGeneration == extractionGeneration && !sharedCaptureSent) {
                    sharedCaptureSent = true;
                    pendingExternalShareCapture = false;
                    updateExtractionNotification("تم التقاط الفيديو",
                            "تم تأكيد الفيديو الجاري تشغيله؛ جاري إرساله إلى Receiver…", true);
                    // Preserve the headers captured from the actual CDN request.
                    // Signed/social media streams may reject Receiver requests without
                    // the originating Referer, User-Agent or session Cookie.
                    java.util.Map<String, String> capturedHeaders = mediaRequestHeaders.get(mediaUrl);
                    java.util.Map<String, String> safeHeaders = capturedHeaders == null
                            ? java.util.Collections.emptyMap()
                            : new java.util.LinkedHashMap<>(capturedHeaders);
                    int captureGeneration = sharedCaptureGeneration;
                    destroySharedCaptureWebView();
                    castExtractedUrlSilently(mediaUrl, captureGeneration, safeHeaders);
                }
            });
        }
    }

    /** Legacy BrowserActivity capture mechanism: OG metadata + HTMLMediaElement.play() hook. */
    private void installLegacyMediaCaptureHooks(WebView view) {
        if (view == null) return;
        String js = "(function(){try{"
                + "var title='',poster='';"
                + "var mt=document.querySelector('meta[property=\"og:title\"],meta[name=\"twitter:title\"]');"
                + "if(mt&&mt.content)title=mt.content;"
                + "var mi=document.querySelector('meta[property=\"og:image\"],meta[name=\"twitter:image\"]');"
                + "if(mi&&mi.content)poster=mi.content;"
                + "if(window.AboEzzatBridge)window.AboEzzatBridge.onMetaFound(title,poster);"
                + "if(!window.__aboEzzatLegacyPlayHook&&window.HTMLMediaElement){"
                + "window.__aboEzzatLegacyPlayHook=true;"
                + "var originalPlay=HTMLMediaElement.prototype.play;"
                + "HTMLMediaElement.prototype.play=function(){try{"
                + "var src=this.currentSrc||this.src||'';"
                + "if(/^https?:/i.test(src)&&!this.classList.contains('ad-interrupting')&&window.AboEzzatBridge)"
                + "window.AboEzzatBridge.onVideoPlayingWithPoster(src,title||document.title,poster);"
                + "}catch(e){}return originalPlay.apply(this,arguments);};}"
                + "var videos=document.querySelectorAll('video');"
                + "for(var i=0;i<videos.length;i++){var v=videos[i];"
                + "try{v.muted=true;var p=v.play();if(p&&p.catch)p.catch(function(){});}catch(e){}"
                + "var src=v.currentSrc||v.src||'';"
                + "if(/^https?:/i.test(src)&&window.AboEzzatBridge)"
                + "window.AboEzzatBridge.onVideoPlayingWithPoster(src,title||document.title,poster);}"
                + "var ov=document.querySelector('meta[property=\"og:video\"],meta[property=\"og:video:secure_url\"]');"
                + "if(ov&&ov.content&&window.AboEzzatBridge)"
                + "window.AboEzzatBridge.onVideoPlayingWithPoster(ov.content,title||document.title,poster);"
                + "}catch(e){}})()";
        try { view.evaluateJavascript(js, null); } catch (Exception ignored) { }
    }

    private void scanPageMediaAndSkipAds(WebView view) {
        if (view == null) return;
        String js = "(function(){try{" +
                "if(!window.__aboezzatAdSkipTimer){" +
                "window.__aboezzatAdSkipTimer=setInterval(function(){try{" +
                "var selectors=['.ytp-ad-skip-button','.ytp-ad-skip-button-modern','.ytp-skip-ad-button','.ytp-ad-skip-button-slot','.ytp-ad-overlay-close-button'];" +
                "for(var s=0;s<selectors.length;s++){var nodes=document.querySelectorAll(selectors[s]);" +
                "for(var i=0;i<nodes.length;i++){var n=nodes[i];if(n&&n.offsetParent!==null&&!n.disabled){n.click();}}}" +
                "}catch(e){}},700);}" +
                "var out=[];var videos=document.querySelectorAll('video');" +
                "for(var j=0;j<videos.length;j++){var v=videos[j];var u=v.currentSrc||v.src;" +
                "if(u&&/^https?:/i.test(u)&&out.indexOf(u)<0)out.push(u);}" +
                "var meta=document.querySelector(\"meta[property='og:video'],meta[property='og:video:secure_url']\");" +
                "if(meta&&meta.content&&/^https?:/i.test(meta.content)&&out.indexOf(meta.content)<0)out.push(meta.content);" +
                "var title=(document.querySelector(\"meta[property='og:title'],meta[name='twitter:title']\")||{}).content||document.title||'';" +
                "var poster=(document.querySelector(\"meta[property='og:image'],meta[name='twitter:image']\")||{}).content||'';" +
                "return JSON.stringify({urls:out,title:title,poster:poster});}catch(e){return JSON.stringify({urls:[],title:'',poster:''});}})()";
        view.evaluateJavascript(js, value -> {
            try {
                Object decoded = new org.json.JSONTokener(value == null ? "\"{}\"" : value).nextValue();
                if (!(decoded instanceof String)) return;
                org.json.JSONObject result = new org.json.JSONObject((String) decoded);
                String title = result.optString("title", "").trim();
                String poster = result.optString("poster", "").trim();
                if (!title.isEmpty()) lastPageMediaTitle = title;
                if (BrowserEngine.isWebUrl(poster)) lastPageMediaPoster = poster;
                // Interception can discover a CDN URL before the DOM exposes its title/poster.
                // Backfill metadata for those already-captured URLs so the list stays useful.
                if (!title.isEmpty() || BrowserEngine.isWebUrl(poster)) {
                    for (String existingUrl : mediaOrder) {
                        if (!title.isEmpty()) {
                            String oldTitle = mediaTitles.get(existingUrl);
                            if (oldTitle == null || oldTitle.trim().isEmpty() || "فيديو مكتشف".equals(oldTitle)) {
                                mediaTitles.put(existingUrl, title);
                            }
                        }
                        if (BrowserEngine.isWebUrl(poster) && !mediaPosters.containsKey(existingUrl)) {
                            mediaPosters.put(existingUrl, poster);
                        }
                    }
                }
                org.json.JSONArray urls = result.optJSONArray("urls");
                if (urls == null) return;
                for (int i = 0; i < urls.length(); i++) {
                    String url = urls.optString(i, "");
                    if (isVideoCandidate(url)) detectMedia(url);
                }
            } catch (Exception ignored) { }
        });
    }

    private boolean hasCapturedVideoMedia() {
        synchronized (mediaOrder) {
            for (String candidate : mediaOrder) {
                if (isVideoCandidate(candidate)) return true;
            }
        }
        return false;
    }

    private String mediaIdentityKey(String url) {
        try {
            Uri uri = Uri.parse(url);
            String query = uri.getQuery();
            if (query != null) {
                for (String pair : query.split("&")) {
                    int equals = pair.indexOf('=');
                    if (equals <= 0) continue;
                    String key = pair.substring(0, equals).toLowerCase(Locale.ROOT);
                    if (key.equals("video_id") || key.equals("media_id") || key.equals("aweme_id")
                            || key.equals("item_id") || key.equals("fbid") || key.equals("tweet_id")) {
                        return key + "=" + pair.substring(equals + 1);
                    }
                }
            }
            String host = uri.getHost();
            String path = uri.getPath();
            if (path == null) path = "";
            path = path.toLowerCase(Locale.ROOT);
            // Quality suffixes are variants of the same media, not separate videos.
            path = path.replaceAll("_(?:2160p|1440p|1080p|720p|540p|480p|360p|240p|hd|sd|hq|n|s)(?=\\.[a-z0-9]+$)", "");
            // Include the CDN host in fallback identity: unrelated providers can
            // legitimately expose the same generic path (for example /video.mp4).
            return (host == null ? "" : host.toLowerCase(Locale.ROOT)) + path;
        } catch (Exception ignored) {
            return url == null ? "" : url.toLowerCase(Locale.ROOT).split("\\?")[0];
        }
    }

    private void clearDetectedMedia() {
        synchronized (mediaOrder) {
            media.clear();
            mediaOrder.clear();
            mediaRequestHeaders.clear();
            mediaTitles.clear();
            mediaPosters.clear();
            selectedTrackUrls.clear();
            confirmedPlayerVideoUrls.clear();
        }
        // This callback can arrive from WebView's JavaScript thread. Keep all
        // view mutations on the main thread and preserve the newly-playing URL.
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (mediaLabel != null) mediaLabel.setText("المصادر المكتشفة: 0");
            if (mediaPanel != null) mediaPanel.setVisibility(View.GONE);
            if (castActionButton != null) {
                castActionButton.clearAnimation();
                castActionButton.setText("🎯 0");
                castActionButton.setContentDescription("لا توجد مصادر ملتقطة حاليًا");
            }
        });
    }

    private synchronized void detectMedia(String url){ detectMedia(url, java.util.Collections.emptyMap()); }

    private synchronized void detectMedia(String url, java.util.Map<String,String> requestHeaders){
        if(url==null||url.trim().isEmpty()||url.startsWith("blob:")||url.startsWith("data:"))return;
        // Only keep actual video candidates. Images, audio, posters, thumbnails,
        // analytics and unrelated page requests must never enter the detected-media list.
        if (!isVideoCandidate(url) && !isAudioTrackCandidate(url)
                && !confirmedPlayerVideoUrls.contains(url)) return;
        java.util.LinkedHashMap<String,String> safe = new java.util.LinkedHashMap<>();
        if (requestHeaders != null && !requestHeaders.isEmpty()) {
            for (java.util.Map.Entry<String,String> entry : requestHeaders.entrySet()) {
                String key = entry.getKey() == null ? "" : entry.getKey().toLowerCase(Locale.ROOT);
                String value = entry.getValue();
                if (("user-agent".equals(key) || "referer".equals(key) || "origin".equals(key)
                        || "accept".equals(key) || "accept-language".equals(key) || "cookie".equals(key))
                        && value != null && value.length() <= ("cookie".equals(key) ? 8192 : 2048)
                        && !value.contains("\\r") && !value.contains("\\n")) safe.put(key, value);
            }
        }
        // WebView may omit Cookie from WebResourceRequest headers; retrieve the
        // matching site's session cookie for this exact media URL as a fallback.
        if (!safe.containsKey("cookie")) {
            try {
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null && !cookie.trim().isEmpty() && cookie.length() <= 8192
                        && !cookie.contains("\\r") && !cookie.contains("\\n")) safe.put("cookie", cookie);
            } catch (Exception ignored) { }
        }
        if (!safe.isEmpty()) mediaRequestHeaders.put(url, safe);
        if (media.containsKey(url)) return;
        runOnUiThread(()->{
            if(media.containsKey(url))return;
            // Keep at most two quality variants for the same underlying video.
            // Prefer a candidate with a known higher resolution; unknown duplicates
            // never displace an already captured working candidate.
            if (isVideoCandidate(url)) {
                String identity = mediaIdentityKey(url);
                ArrayList<String> sameVideo = new ArrayList<>();
                for (String existing : mediaOrder) {
                    if (isVideoCandidate(existing) && identity.equals(mediaIdentityKey(existing))) {
                        sameVideo.add(existing);
                    }
                }
                if (sameVideo.size() >= 2) {
                    String lowest = sameVideo.get(0);
                    int lowestScore = mediaQualityHintScore(lowest);
                    for (String existing : sameVideo) {
                        int score = mediaQualityHintScore(existing);
                        if (score < lowestScore) { lowest = existing; lowestScore = score; }
                    }
                    int newScore = mediaQualityHintScore(url);
                    if (newScore <= lowestScore) return;
                    media.remove(lowest);
                    mediaOrder.remove(lowest);
                    mediaRequestHeaders.remove(lowest);
                    mediaTitles.remove(lowest);
                    mediaPosters.remove(lowest);
                    selectedTrackUrls.remove(lowest);
                }
            }
            media.put(url,url);mediaOrder.add(url);
            String pageTitle = lastPageMediaTitle;
            if ((pageTitle == null || pageTitle.trim().isEmpty()) && web != null) {
                try { pageTitle = web.getTitle(); } catch (Exception ignored) { }
            }
            if (pageTitle == null || pageTitle.trim().isEmpty()) pageTitle = "فيديو مكتشف";
            mediaTitles.put(url, pageTitle.trim());
            if (lastPageMediaPoster != null && BrowserEngine.isWebUrl(lastPageMediaPoster)) {
                mediaPosters.put(url, lastPageMediaPoster);
            }
            autoSelectDetectedTrack(url);
            // Detection is passive: never cast merely because a URL was discovered.
            // The user explicitly chooses "إرسال المحدد" in the media list.
            if(mediaLabel!=null)mediaLabel.setText("المصادر المكتشفة: "+mediaOrder.size());
            if(mediaPanel!=null)mediaPanel.setVisibility(View.VISIBLE);
            if (castActionButton != null) {
                castActionButton.clearAnimation();
                castActionButton.setText("🎯 " + mediaOrder.size());
                castActionButton.setTextColor(WHITE);
                castActionButton.setBackground(shape(Color.rgb(190,25,45), Color.rgb(255,70,80), 50));
                castActionButton.setContentDescription("تم التقاط " + mediaOrder.size() + " رابط وسائط؛ اضغط لعرضها");
                android.view.animation.AlphaAnimation pulse = new android.view.animation.AlphaAnimation(0.35f, 1.0f);
                pulse.setDuration(420);
                pulse.setRepeatMode(android.view.animation.Animation.REVERSE);
                pulse.setRepeatCount(3);
                castActionButton.startAnimation(pulse);
            }
        });
    }

    private void showDetectedMediaDialog() {
        final ArrayList<String> snapshot;
        synchronized (mediaOrder) { snapshot = new ArrayList<>(mediaOrder); }
        snapshot.removeIf(url -> url == null || !BrowserEngine.isWebUrl(url)
                || !isVideoCandidate(url) || isObviousNonVideoMedia(url));
        if (snapshot.isEmpty()) {
            Toast.makeText(this, "لم يتم العثور على رابط فيديو مباشر صالح بعد. شغّل الفيديو وانتظر تحميله ثم أعد المحاولة.", Toast.LENGTH_LONG).show();
            return;
        }

        // Remove duplicate stream URLs and rank the best available quality first.
        java.util.LinkedHashSet<String> unique = new java.util.LinkedHashSet<>(snapshot);
        snapshot.clear();
        snapshot.addAll(unique);
        java.util.Collections.sort(snapshot, (left, right) ->
                Integer.compare(mediaQualityHintScore(right), mediaQualityHintScore(left)));

        String title = lastPageMediaTitle == null || lastPageMediaTitle.trim().isEmpty()
                ? "مصادر الفيديو المكتشفة" : lastPageMediaTitle.trim();
        LinearLayout list = column();
        final View[] firstChoice = new View[1];
        list.setPadding(dp(10), dp(4), dp(10), dp(4));
        for (int i = 0; i < snapshot.size(); i++) {
            final String selectedUrl = snapshot.get(i);
            final int position = i;
            LinearLayout item = row();
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(4), dp(3), dp(4), dp(3));
            item.setBackground(shape(PANEL2, PANEL, 12));
            item.setFocusable(true);
            item.setClickable(true);
            item.setContentDescription("اختيار مصدر الفيديو رقم " + (i + 1));
            if (i == 0) firstChoice[0] = item;

            ImageView poster = new ImageView(this);
            poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            poster.setBackground(shape(Color.rgb(48, 50, 60), Color.rgb(75, 78, 92), 5));
            // Compact single-line media row: tiny thumbnail beside the title.
            LinearLayout.LayoutParams posterParams = lp(dp(38), dp(28));
            posterParams.setMargins(0, 0, dp(6), 0);
            item.addView(poster, posterParams);
            String posterUrl = mediaPosters.get(selectedUrl);
            if (posterUrl == null || posterUrl.trim().isEmpty()) posterUrl = lastPageMediaPoster;
            if (posterUrl != null && !posterUrl.trim().isEmpty()) loadDetectedPoster(posterUrl, poster);

            LinearLayout details = column();
            details.setGravity(Gravity.CENTER_VERTICAL);
            String mediaTitle = mediaTitles.get(selectedUrl);
            if (mediaTitle == null || mediaTitle.trim().isEmpty()) mediaTitle = title;
            TextView name = text(mediaTitle, 11, WHITE, true);
            name.setSingleLine(true);
            name.setMaxLines(1);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            details.addView(name, lp(-1, -2));

            int height = mediaQualityHintScore(selectedUrl);
            String quality = height > 0 ? height + "p" : "الجودة غير محددة";
            String format = MediaDetector.kind(selectedUrl);
            String subtitle = (position == 0 ? "الأفضل المتاح  •  " : "")
                    + quality + "  •  " + format;
            TextView meta = text(subtitle, 10, position == 0 ? GOLD : BLUE, true);
            details.addView(meta, lp(-1, -2));
            item.addView(details, new LinearLayout.LayoutParams(0, -2, 1f));

            item.setOnClickListener(v -> {
                currentPlayingVideoUrl = selectedUrl;
                java.util.Map<String,String> headers = mediaRequestHeaders.get(selectedUrl);
                Toast.makeText(this, "جاري إرسال " + (mediaQualityHintScore(selectedUrl) > 0
                        ? mediaQualityHintScore(selectedUrl) + "p" : "مصدر الفيديو") + " إلى الشاشة…",
                        Toast.LENGTH_SHORT).show();
                castExtractedUrlSilently(selectedUrl, extractionGeneration,
                        headers == null ? java.util.Collections.emptyMap() : headers);
            });
            item.setOnFocusChangeListener((v, focused) ->
                    v.setBackground(shape(focused ? PANEL2 : PANEL, focused ? BLUE : PANEL, 12)));
            LinearLayout.LayoutParams itemParams = lp(-1, -2);
            itemParams.setMargins(0, 0, 0, dp(7));
            list.addView(item, itemParams);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("مصادر الفيديو المتاحة")
                .setView(scroll)
                .setPositiveButton("▶ بث أفضل جودة تلقائياً", (d, which) -> {
                    String bestUrl = snapshot.get(0);
                    currentPlayingVideoUrl = bestUrl;
                    java.util.Map<String,String> headers = mediaRequestHeaders.get(bestUrl);
                    castExtractedUrlSilently(bestUrl, extractionGeneration,
                            headers == null ? java.util.Collections.emptyMap() : headers);
                })
                .setNegativeButton("إغلاق", null)
                .create();
        dialog.setOnShowListener(ignored -> {
            if (firstChoice[0] != null) firstChoice[0].requestFocus();
        });
        dialog.show();
    }

    private LinearLayout.LayoutParams remoteButtonParams() {
        // No gaps between remote buttons; equal-width controls touch edge-to-edge.
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(32), 1f);
        p.setMargins(0, 0, 0, 0);
        return p;
    }

    private void compactRemoteButton(TextView button) {
        button.setTextSize(12);
        button.setGravity(Gravity.CENTER);
        button.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        button.setIncludeFontPadding(false);
        button.setPadding(dp(2), dp(1), dp(2), dp(1));
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setMaxLines(1);
        button.setHorizontallyScrolling(false);
    }

    private void sendRemoteCommand(String command) {
        if (receiverIp == null || receiverIp.trim().isEmpty()) {
            Toast.makeText(this, "حدّد عنوان IP للريسيفر أولًا من إعدادات الاستقبال.", Toast.LENGTH_LONG).show();
            return;
        }
        CastingManager.sendCommand(receiverIp.trim(), command, (success, message) ->
                runOnUiThread(() -> {
                    if (!success) {
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                    }
                }));
    }

    private void loadDetectedPoster(String posterUrl, ImageView target) {
        if (posterUrl == null || posterUrl.trim().isEmpty() || target == null) return;
        target.setTag(posterUrl);
        Thread worker = new Thread(() -> {
            Bitmap bitmap = null;
            java.net.HttpURLConnection connection = null;
            try {
                URL url = new URL(posterUrl);
                connection = (java.net.HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(4000);
                connection.setReadTimeout(5000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "Mozilla/5.0");
                try (InputStream input = connection.getInputStream()) {
                    bitmap = BitmapFactory.decodeStream(input);
                }
            } catch (Exception ignored) {
            } finally {
                if (connection != null) connection.disconnect();
            }
            final Bitmap result = bitmap;
            if (result != null && !isFinishing()) runOnUiThread(() -> {
                if (posterUrl.equals(target.getTag())) target.setImageBitmap(result);
            });
        }, "media-poster-loader");
        worker.setDaemon(true);
        worker.start();
    }

    private void showMedia(){
        header.setVisibility(View.VISIBLE); bottom.setVisibility(View.VISIBLE);
        currentPage="media";resetContent();
        addSection(content,"مركز الوسائط",null);
        TextView pickLocal = button("اختيار فيديوهات أو ملفات صوتية من الهاتف", BLUE, WHITE);
        content.addView(pickLocal,lp(-1,48));
        pickLocal.setOnClickListener(v -> openLocalMediaPicker());
        TextView recentCast = button("الوسائط المرسلة مؤخرًا", PANEL2, WHITE);
        LinearLayout.LayoutParams recentParams = lp(-1, 44);
        recentParams.topMargin = dp(6);
        content.addView(recentCast, recentParams);
        recentCast.setOnClickListener(v -> showRecentCastDialog());
        LinearLayout mediaActions = row();
        TextView playlist = button("قائمة التشغيل (" + localMediaQueue.size() + ")", PANEL2, GOLD);
        TextView playSelected = button("▶ تشغيل المحدد", BLUE, WHITE);
        mediaActions.addView(playlist, new LinearLayout.LayoutParams(0, dp(46), 1));
        mediaActions.addView(playSelected, new LinearLayout.LayoutParams(0, dp(46), 1));
        LinearLayout.LayoutParams qlp=lp(-1,48); qlp.topMargin=dp(6); content.addView(mediaActions,qlp);
        playlist.setOnClickListener(v -> showLocalPlaylist());
        playSelected.setOnClickListener(v -> {
            if (localMediaQueue.isEmpty()) {
                Toast.makeText(this, "اختار فيديو أو ملف صوتي من الهاتف أولاً", Toast.LENGTH_LONG).show();
                openLocalMediaPicker();
            } else {
                playSelectedLocalMedia();
            }
        });
        addSection(content,"التحكم بالشاشة (Quick Remote)",null);
        LinearLayout remote = column();
        remote.setPadding(dp(10), dp(10), dp(10), dp(10));
        remote.setBackground(shape(PANEL, PANEL2, 10));
        LinearLayout transport = row();
        transport.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        addLegacyRemoteButton(transport, "⏮️ السابق", PANEL2,
                () -> {
                    if (!localMediaQueue.isEmpty()) playAdjacentLocalMedia(-1);
                    else sendRemoteCommand("previous");
                }, 1f);
        addLegacyRemoteButton(transport, "⏯️ تشغيل", BLUE,
                () -> sendRemoteCommand("play_pause"), 1.2f);
        addLegacyRemoteButton(transport, "التالي ⏭️", PANEL2,
                () -> {
                    if (!localMediaQueue.isEmpty()) playAdjacentLocalMedia(1);
                    else sendRemoteCommand("next");
                }, 1f);
        remote.addView(transport, lp(-1, 42));

        LinearLayout seek = row();
        seek.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        addLegacyRemoteButton(seek, "⏪ 10s تأخير", PANEL2,
                () -> sendRemoteCommand("rw"), 1f);
        addLegacyRemoteButton(seek, "10s تقديم ⏩", PANEL2,
                () -> sendRemoteCommand("ff"), 1f);
        LinearLayout.LayoutParams seekParams = lp(-1, 42);
        seekParams.topMargin = dp(7);
        remote.addView(seek, seekParams);

        LinearLayout volume = row();
        volume.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        addLegacyRemoteButton(volume, "🔉 تقليل", PANEL2,
                () -> sendRemoteCommand("volume_down"), 1f);
        addLegacyRemoteButton(volume, "🔇 كتم", Color.rgb(211, 47, 47),
                () -> sendRemoteCommand("mute"), 1f);
        addLegacyRemoteButton(volume, "🔊 تعلية", PANEL2,
                () -> sendRemoteCommand("volume_up"), 1f);
        addLegacyRemoteButton(volume, "■", Color.rgb(190, 35, 45),
                () -> sendRemoteCommand("stop"), 0.65f);
        LinearLayout.LayoutParams volumeParams = lp(-1, 42);
        volumeParams.topMargin = dp(7);
        remote.addView(volume, volumeParams);

        LinearLayout.LayoutParams remoteParams = lp(-1, -2);
        remoteParams.topMargin = dp(8);
        content.addView(remote, remoteParams);

        TextView open=button("الرجوع للمتصفح",PANEL2,WHITE);content.addView(open,lp(-1,46));open.setOnClickListener(v->showBrowser());
    }

    private JSONArray readSavedMedia() {
        try { return new JSONArray(prefs.getString("saved_media_urls", "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }

    private boolean isInSavedMedia(String url) {
        JSONArray items = readSavedMedia();
        for (int i = 0; i < items.length(); i++) if (url.equals(items.optString(i))) return true;
        return false;
    }

    private void saveMediaUrl(String url) {
        JSONArray items = readSavedMedia();
        if (isInSavedMedia(url)) {
            Toast.makeText(this, "الرابط محفوظ بالفعل", Toast.LENGTH_SHORT).show();
            return;
        }
        items.put(url);
        prefs.edit().putString("saved_media_urls", items.toString()).apply();
        Toast.makeText(this, "تم حفظ رابط الوسائط", Toast.LENGTH_SHORT).show();
    }

    private void showSavedMedia() {
        currentPage = "saved_media";
        resetContent();
        addSection(content, "الوسائط المحفوظة", "روابط محفوظة تقدر ترسلها أو تنزلها لاحقًا");
        JSONArray items = readSavedMedia();
        if (items.length() == 0) {
            content.addView(text("مفيش روابط محفوظة لسه. احفظ أي مصدر من مركز الوسائط.", 14, MUTED, false), lp(-1, 60));
        } else {
            for (int i = 0; i < items.length(); i++) {
                final String url = items.optString(i);
                if (url.isEmpty()) continue;
                LinearLayout card = column();
                card.setPadding(dp(12), dp(10), dp(12), dp(10));
                card.setBackground(shape(PANEL, PANEL2, 14));
                String host = Uri.parse(url).getHost();
                card.addView(text(mediaType(url) + " • " + (host == null ? url : host), 14, WHITE, true), lp(-1, 28));
                TextView link = text(url, 10, MUTED, false);
                link.setMaxLines(2);
                link.setEllipsize(android.text.TextUtils.TruncateAt.END);
                card.addView(link, lp(-1, 36));
                LinearLayout actions = row();
                TextView send = button("إرسال", BLUE, WHITE);
                TextView download = button("تنزيل", PANEL2, WHITE);
                TextView remove = button("حذف", PANEL2, GOLD);
                actions.addView(send, new LinearLayout.LayoutParams(0, dp(40), 1));
                actions.addView(download, new LinearLayout.LayoutParams(0, dp(40), 1));
                actions.addView(remove, new LinearLayout.LayoutParams(0, dp(40), 1));
                card.addView(actions, lp(-1, 42));
                send.setOnClickListener(v -> castUrl(url));
                download.setOnClickListener(v -> downloadUrl(url, null));
                remove.setOnClickListener(v -> {
                    JSONArray latest = readSavedMedia();
                    JSONArray kept = new JSONArray();
                    for (int j = 0; j < latest.length(); j++) {
                        String candidate = latest.optString(j);
                        if (!url.equals(candidate)) kept.put(candidate);
                    }
                    prefs.edit().putString("saved_media_urls", kept.toString()).apply();
                    showSavedMedia();
                });
                LinearLayout.LayoutParams cp = lp(-1, -2);
                cp.topMargin = dp(7);
                content.addView(card, cp);
            }
        }
        TextView back = button("الرجوع لمركز الوسائط", PANEL2, WHITE);
        LinearLayout.LayoutParams bp = lp(-1, 44);
        bp.topMargin = dp(12);
        content.addView(back, bp);
        back.setOnClickListener(v -> showMedia());
    }

    private boolean isAudioTrackCandidate(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        return "صوت".equals(mediaType(url)) || lower.contains("mime=audio")
                || lower.contains("type=audio") || lower.contains("audio_playback")
                || lower.contains("dash_ln_heaac");
    }

    // Match the legacy browser behavior: preselect one video and one separate audio track when found.
    private void autoSelectDetectedTrack(String url) {
        boolean hasVideo = false;
        boolean hasAudio = false;
        for (String selected : selectedTrackUrls.keySet()) {
            if (isVideoCandidate(selected)) hasVideo = true;
            if (isAudioTrackCandidate(selected)) hasAudio = true;
        }
        if (!hasVideo && isVideoCandidate(url)) selectedTrackUrls.put(url, true);
        if (!hasAudio && isAudioTrackCandidate(url)) selectedTrackUrls.put(url, true);
    }

    private void sendSelectedMediaTracks() {
        String videoUrl = null;
        String audioUrl = null;
        for (String url : new ArrayList<>(selectedTrackUrls.keySet())) {
            if (!Boolean.TRUE.equals(selectedTrackUrls.get(url))) continue;
            String lower = url.toLowerCase(Locale.ROOT);
            boolean audioTrack = "صوت".equals(mediaType(url))
                    || lower.contains("mime=audio") || lower.contains("type=audio")
                    || lower.contains("audio_playback") || lower.contains("dash_ln_heaac");
            if (audioTrack && audioUrl == null) audioUrl = url;
            else if (isVideoCandidate(url) && videoUrl == null) videoUrl = url;
        }
        if (videoUrl == null) {
            Toast.makeText(this, "اختار مسار فيديو أولًا، ويمكنك تحديد مسار صوت إضافي معه", Toast.LENGTH_LONG).show();
            return;
        }
        if (audioUrl == null) {
            castUrl(videoUrl);
            return;
        }
        if (receiverIp.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("إعداد الاستقبال")
                    .setMessage("لازم تكتشف جهاز AboEzzat Receiver أو تضبط عنوانه قبل دمج المسارات.")
                    .setPositiveButton("ضبط الآن", (d, w) -> receiverSettings())
                    .setNegativeButton("إلغاء", null).show();
            return;
        }
        final String ip = receiverIp;
        final String selectedVideoUrl = videoUrl;
        final String selectedAudioUrl = audioUrl;
        Toast.makeText(this, "جاري إرسال مساري الفيديو والصوت معًا…", Toast.LENGTH_SHORT).show();
        CastingManager.sendTracks(ip, selectedVideoUrl, selectedAudioUrl, (success, message) -> runOnUiThread(() -> {
            receiverConnected = success;
            refreshConnectionLabel();
            if (!success) Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            if (success) {
                rememberCastUrl(selectedVideoUrl);
                rememberCastUrl(selectedAudioUrl);
                trackReceiverExtraction(ip);
            } else if (receiverIp == null || receiverIp.trim().isEmpty()) {
                discoverReceiverInBackground();
            }
        }));
    }

    private String mediaType(String url){
        String path = Uri.parse(url).getPath();
        String u = (path == null ? url : path).toLowerCase(Locale.ROOT);
        if(u.endsWith(".m3u8"))return "فيديو (HLS)";
        if(u.endsWith(".mpd"))return "فيديو (DASH)";
        if(u.endsWith(".jpg")||u.endsWith(".jpeg")||u.endsWith(".png")||u.endsWith(".webp")||u.endsWith(".gif")||u.endsWith(".bmp")||u.endsWith(".avif"))return "صورة";
        if(u.endsWith(".mp3")||u.endsWith(".m4a")||u.endsWith(".aac")||u.endsWith(".ogg")||u.endsWith(".oga")||u.endsWith(".opus")||u.endsWith(".wav")||u.endsWith(".flac")||u.endsWith(".mid")||u.endsWith(".midi"))return "صوت";
        if(u.endsWith(".mp4")||u.endsWith(".m4v")||u.endsWith(".webm")||u.endsWith(".mov")||u.endsWith(".avi")||u.endsWith(".mkv")||u.endsWith(".3gp")||u.endsWith(".ts"))return "فيديو";
        if (isVideoCandidate(url)) return "فيديو";
        return "وسائط";
    }

    private void showReceiverPicker() {
        new AlertDialog.Builder(this)
                .setTitle("جهاز الاستقبال")
                .setItems(new String[]{"فحص الشاشة تلقائيًا", "إدخال IP يدويًا", "إعادة البحث"}, (dialog, which) -> {
                    if (which == 0 || which == 2) discoverReceiverDevices();
                    else receiverSettings();
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void discoverReceiverDevices() {
        Toast.makeText(this, "جاري البحث عن أجهزة الاستقبال على الشبكة…", Toast.LENGTH_SHORT).show();
        CastingManager.discover(this, devices -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            if (devices == null || devices.isEmpty()) {
                new AlertDialog.Builder(this)
                        .setTitle("لم يتم العثور على جهاز")
                        .setMessage("تأكد أن تطبيق AboEzzat Receiver مفتوح وأن الهاتف والتلفزيون على شبكة Wi-Fi نفسها.")
                        .setPositiveButton("إعادة البحث", (d, w) -> showReceiverPicker())
                        .setNeutralButton("إدخال IP يدويًا", (d, w) -> receiverSettings())
                        .setNegativeButton("إلغاء", null)
                        .show();
                return;
            }
            java.util.ArrayList<String> valid = new java.util.ArrayList<>();
            for (String device : devices) {
                String ip = normalizeReceiverIp(device);
                if (ip != null && !valid.contains(ip)) valid.add(ip);
            }
            if (valid.isEmpty()) {
                Toast.makeText(this, "لم يتم العثور على عنوان IP صالح", Toast.LENGTH_LONG).show();
                return;
            }
            // One picker only: each row identifies the Receiver and its IP.
            String[] choices = new String[valid.size()];
            for (int i = 0; i < valid.size(); i++) {
                choices[i] = "AboEzzat Receiver  •  " + valid.get(i);
            }
            new AlertDialog.Builder(this)
                    .setTitle("جهاز الاستقبال — اختر الجهاز")
                    .setItems(choices, (dialog, which) -> {
                        String selectedIp = valid.get(which);
                        receiverIp = selectedIp;
                        receiverConnected = true;
                        prefs.edit().putString("receiver_ip", selectedIp).apply();
                        refreshConnectionLabel();
                    })
                    .setNeutralButton("إعادة البحث", (dialog, which) -> showReceiverPicker())
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton("إدخال IP يدويًا", (dialog, which) -> receiverSettings())
                    .show();
        }));
    }

    private void receiverSettings(){
        EditText input=new EditText(this);
        input.setSingleLine(true);input.setHint("مثال: 192.168.1.20");
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        input.setText(receiverIp);
        LinearLayout box=column();box.setPadding(dp(20),dp(10),dp(20),0);
        box.addView(text("اكتب عنوان IP الظاهر في تطبيق AboEzzat Receiver على نفس شبكة الواي فاي.",13,MUTED,false));
        box.addView(input,lp(-1,52));
        EditText portInput = new EditText(this);
        portInput.setSingleLine(true);
        portInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        portInput.setHint("Port الريسيفر (افتراضي 8081)");
        portInput.setText(String.valueOf(prefs.getInt("receiver_port", 8081)));
        box.addView(text("اكتب نفس رقم البورت الظاهر في Receiver. مثال: 8080 أو 8081.",13,MUTED,false));
        box.addView(portInput, lp(-1, 48));
        new AlertDialog.Builder(this).setTitle("إعداد جهاز الاستقبال").setView(box)
            .setPositiveButton("حفظ", (d,w)->{
                if (!saveReceiverPort(portInput.getText().toString())) return;
                String normalized = normalizeReceiverIp(input.getText().toString());
                if (normalized == null) {
                    Toast.makeText(this, "اكتب عنوان IPv4 صحيح مثل 192.168.1.20", Toast.LENGTH_LONG).show();
                    return;
                }
                testReceiver(normalized);
            }).setNeutralButton("اختبار الاتصال",(d,w)->{
                if (!saveReceiverPort(portInput.getText().toString())) return;
                String ip = normalizeReceiverIp(input.getText().toString());
                if (ip == null) {
                    Toast.makeText(this, "اكتب عنوان IPv4 صحيح مثل 192.168.1.20", Toast.LENGTH_LONG).show();
                    return;
                }
                testReceiver(ip);
            }).setNegativeButton("إلغاء",null).show();
    }

    private boolean saveReceiverPort(String raw) {
        int port;
        try { port = Integer.parseInt(raw == null ? "" : raw.trim()); }
        catch (Exception e) { port = -1; }
        if (port < 1024 || port > 65535) {
            Toast.makeText(this, "اختَر بورتًا بين 1024 و65535", Toast.LENGTH_LONG).show();
            return false;
        }
        prefs.edit().putInt("receiver_port", port).apply();
        CastingManager.setReceiverPort(port);
        refreshConnectionLabel();
        return true;
    }

    private void beginNativeVoiceSearch(EditText target) {
        if (target == null) return;
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "خدمة التعرف على الكلام غير متاحة على الجهاز. ثبّت أو فعّل تطبيق Google.", Toast.LENGTH_LONG).show();
            return;
        }
        pendingVoiceTarget = target;
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQUEST_NATIVE_VOICE);
            return;
        }
        startNativeVoiceRecognition();
    }

    private void startNativeVoiceRecognition() {
        final EditText target = pendingVoiceTarget;
        if (target == null || isFinishing()) return;
        try {
            if (nativeSpeechRecognizer != null) {
                try { nativeSpeechRecognizer.destroy(); } catch (Exception ignored) { }
                nativeSpeechRecognizer = null;
            }
            nativeSpeechRecognizer = android.speech.SpeechRecognizer.createSpeechRecognizer(this);
            nativeSpeechRecognizer.setRecognitionListener(new android.speech.RecognitionListener() {
                @Override public void onReadyForSpeech(android.os.Bundle params) {
                    runOnUiThread(() -> Toast.makeText(MainActivity.this, "اتكلم دلوقتي…", Toast.LENGTH_SHORT).show());
                }
                @Override public void onBeginningOfSpeech() { }
                @Override public void onRmsChanged(float rmsdB) { }
                @Override public void onBufferReceived(byte[] buffer) { }
                @Override public void onEndOfSpeech() { }
                @Override public void onError(int error) {
                    runOnUiThread(() -> {
                        String message = error == android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                                ? "إذن الميكروفون غير متاح. راجع أذونات التطبيق."
                                : error == android.speech.SpeechRecognizer.ERROR_NO_MATCH
                                || error == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                                ? "لم أسمع كلمات واضحة. اضغط الميكروفون وحاول مرة أخرى."
                                : "تعذّر تشغيل البحث الصوتي. تأكد من الإنترنت وتفعيل خدمة Google للصوت.";
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                        releaseNativeSpeechRecognizer();
                    });
                }
                @Override public void onResults(android.os.Bundle results) {
                    java.util.ArrayList<String> matches = results == null ? null
                            : results.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
                    if (matches != null && !matches.isEmpty() && pendingVoiceTarget == target) {
                        target.setText(matches.get(0));
                        target.setSelection(target.length());
                        target.requestFocus();
                        Toast.makeText(MainActivity.this, "تم تحويل كلامك إلى نص. اضغط بحث للمتابعة.", Toast.LENGTH_SHORT).show();
                    }
                    releaseNativeSpeechRecognizer();
                }
                @Override public void onPartialResults(android.os.Bundle partialResults) { }
                @Override public void onEvent(int eventType, android.os.Bundle params) { }
            });
            android.content.Intent intent = new android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag());
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, Locale.getDefault().toLanguageTag());
            intent.putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            nativeSpeechRecognizer.startListening(intent);
        } catch (Exception e) {
            Log.e("AboEzzatVoice", "Unable to start native voice search", e);
            releaseNativeSpeechRecognizer();
            Toast.makeText(this, "تعذّر بدء البحث الصوتي. تأكد من تفعيل خدمة التعرف على الكلام.", Toast.LENGTH_LONG).show();
        }
    }

    private void releaseNativeSpeechRecognizer() {
        if (nativeSpeechRecognizer != null) {
            try { nativeSpeechRecognizer.cancel(); } catch (Exception ignored) { }
            try { nativeSpeechRecognizer.destroy(); } catch (Exception ignored) { }
            nativeSpeechRecognizer = null;
        }
    }

    private String microphoneOriginKey(android.webkit.PermissionRequest request) {
        if (request == null || request.getOrigin() == null) return null;
        Uri origin = request.getOrigin();
        String scheme = origin.getScheme();
        String host = origin.getHost();
        if (host == null || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) return null;
        return "browser_mic_origin_" + scheme.toLowerCase(Locale.ROOT) + "://" + host.toLowerCase(Locale.ROOT)
                + (origin.getPort() > 0 ? ":" + origin.getPort() : "");
    }

    private void grantWebsiteMicrophone(android.webkit.PermissionRequest request) {
        if (request == null) return;
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try { request.deny(); } catch (Exception ignored) { }
            Toast.makeText(this, "إذن المايك للتطبيق غير مسموح من أندرويد", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            String key = microphoneOriginKey(request);
            if (key == null) {
                request.deny();
                Log.w("AboEzzatBrowser", "Denied microphone request from a non-HTTP(S) origin");
                return;
            }
            request.grant(new String[]{android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE});
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(key, true).apply();
            Log.i("AboEzzatBrowser", "Granted WebView microphone permission for " + key);
        } catch (Exception e) {
            Log.e("AboEzzatBrowser", "WebView microphone grant failed", e);
            try { request.deny(); } catch (Exception ignored) { }
            Toast.makeText(this,
                    "أندرويد رفض طلب المايك من داخل الصفحة. جرّب إعادة تحميل YouTube أو فتحه في Chrome.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void confirmWebsiteMicrophonePermission(android.webkit.PermissionRequest request) {
        if (request == null) return;
        // The website already initiated this request (e.g. YouTube voice search).
        // Avoid a second app dialog: WebView PermissionRequest may expire while it is shown.
        // Android RECORD_AUDIO is checked independently in requestBrowserMicrophonePermission.
        grantWebsiteMicrophone(request);
    }

    private void requestBrowserMicrophonePermission(android.webkit.PermissionRequest request) {
        if (request == null) return;
        boolean wantsAudio = false;
        boolean requestsOtherResource = false;
        String[] resources = request.getResources();
        if (resources != null) {
            for (String resource : resources) {
                if (android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) {
                    wantsAudio = true;
                } else {
                    requestsOtherResource = true;
                }
            }
        }
        // Only approve a microphone-only request from a normal web origin.
        if (!wantsAudio || requestsOtherResource || microphoneOriginKey(request) == null) {
            try { request.deny(); } catch (Exception ignored) { }
            Log.w("AboEzzatBrowser", "Denied unsupported WebView permission request");
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            // Keep only the latest live website request while Android asks the user.
            if (pendingWebPermissionRequest != null && pendingWebPermissionRequest != request) {
                try { pendingWebPermissionRequest.deny(); } catch (Exception ignored) { }
            }
            pendingWebPermissionRequest = request;
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQUEST_MICROPHONE);
            return;
        }
        confirmWebsiteMicrophonePermission(request);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void showBrowserSettingsDialog() {
        boolean micGranted = android.os.Build.VERSION.SDK_INT < 23
                || checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
        boolean javaScript = web != null && web.getSettings().getJavaScriptEnabled();
        boolean cookies = CookieManager.getInstance().acceptCookie();
        boolean desktop = web != null && web.getSettings().getUserAgentString() != null
                && web.getSettings().getUserAgentString().toLowerCase(Locale.ROOT).contains("x11");
        boolean autoplay = web != null && !web.getSettings().getMediaPlaybackRequiresUserGesture();
        String[] items = {
                (micGranted ? "🎙 المايك: إذن أندرويد مسموح" : "🎙 المايك: فتح/طلب الإذن"),
                "🎙 إرشادات إذن المايك للمواقع",
                "JavaScript: " + (javaScript ? "مفعّل" : "متوقف"),
                "ملفات تعريف الارتباط Cookies: " + (cookies ? "مفعّلة" : "متوقفة"),
                "وضع سطح المكتب: " + (desktop ? "مفعّل" : "متوقف"),
                "تشغيل الفيديو والصوت تلقائيًا: " + (autoplay ? "مفعّل" : "يتطلب ضغط تشغيل"),
                "مسح ذاكرة الصفحات المؤقتة",
                "مسح ملفات تعريف الارتباط وتسجيلات المواقع",
                "إعدادات أذونات Android للتطبيق",
                "مانع الإعلانات: " + (getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("browser_adblock", true) ? "مفعّل" : "متوقف")
        };
        new AlertDialog.Builder(this).setTitle("إعدادات المتصفح")
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        if (micGranted) {
                            new AlertDialog.Builder(this).setTitle("إذن المايك")
                                    .setMessage("إذن المايك للتطبيق مسموح من Android. لازم كمان توافق على طلب الموقع نفسه عند استخدام البحث أو التسجيل الصوتي.")
                                    .setPositiveButton("حسنًا", null)
                                    .setNeutralButton("إعدادات Android", (d, w) -> openAppPermissionSettings()).show();
                        } else if (android.os.Build.VERSION.SDK_INT >= 23) {
                            // Request runtime permission on first use as well. Android
                            // returns immediately when permission is permanently denied;
                            // the result callback then guides the user to app settings.
                            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQUEST_MICROPHONE);
                        }
                    } else if (which == 1) {
                        new AlertDialog.Builder(this).setTitle("إذن المايك للمواقع")
                                .setMessage("فيه إذنان منفصلان: إذن الميكروفون للتطبيق من Android، وإذن الموقع من داخل المتصفح. اسمح فقط للموقع اللي بتثق فيه، ثم أعد تحميل الصفحة إذا لم يظهر طلب الإذن.")
                                .setPositiveButton("حسنًا", null).show();
                    } else if (which == 2) {
                        boolean enabled = !javaScript;
                        for (WebView tab : browserTabs) if (tab != null) tab.getSettings().setJavaScriptEnabled(enabled);
                        if (web != null) web.getSettings().setJavaScriptEnabled(enabled);
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("browser_javascript", enabled).apply();
                        Toast.makeText(this, "JavaScript " + (enabled ? "مفعّل" : "متوقف") + "؛ أعد تحميل الصفحة لتطبيق التغيير", Toast.LENGTH_LONG).show();
                    } else if (which == 3) {
                        boolean enabled = !cookies;
                        CookieManager.getInstance().setAcceptCookie(enabled);
                        for (WebView tab : browserTabs) if (tab != null) CookieManager.getInstance().setAcceptThirdPartyCookies(tab, enabled);
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("browser_cookies", enabled).apply();
                        Toast.makeText(this, "تم تحديث إعدادات Cookies؛ قد تحتاج لتسجيل الدخول مرة أخرى", Toast.LENGTH_LONG).show();
                    } else if (which == 4) {
                        boolean enableDesktop = !desktop;
                        String ua = enableDesktop
                                ? "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                                : WebSettings.getDefaultUserAgent(this);
                        for (WebView tab : browserTabs) if (tab != null) tab.getSettings().setUserAgentString(ua);
                        if (web != null) web.getSettings().setUserAgentString(ua);
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("browser_desktop_mode", enableDesktop).apply();
                        Toast.makeText(this, "تم تحديث وضع سطح المكتب؛ أعد تحميل الصفحة", Toast.LENGTH_LONG).show();
                    } else if (which == 5) {
                        boolean enabled = !autoplay;
                        for (WebView tab : browserTabs) if (tab != null) tab.getSettings().setMediaPlaybackRequiresUserGesture(!enabled);
                        if (web != null) web.getSettings().setMediaPlaybackRequiresUserGesture(!enabled);
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("browser_autoplay", enabled).apply();
                        Toast.makeText(this, "تم تحديث التشغيل التلقائي للوسائط", Toast.LENGTH_SHORT).show();
                    } else if (which == 6) {
                        for (WebView tab : browserTabs) if (tab != null) tab.clearCache(true);
                        if (web != null) web.clearCache(true);
                        Toast.makeText(this, "تم مسح ذاكرة الصفحات المؤقتة", Toast.LENGTH_SHORT).show();
                    } else if (which == 7) {
                        new AlertDialog.Builder(this).setTitle("مسح بيانات المواقع")
                                .setMessage("سيتم حذف Cookies وبيانات تسجيل الدخول للمواقع من المتصفح.")
                                .setPositiveButton("مسح", (d, w) -> {
                                    CookieManager.getInstance().removeAllCookies(null);
                                    CookieManager.getInstance().flush();
                                    for (WebView tab : browserTabs) if (tab != null) tab.clearHistory();
                                    Toast.makeText(this, "تم مسح Cookies وسجل التصفح", Toast.LENGTH_LONG).show();
                                }).setNegativeButton("إلغاء", null).show();
                    } else if (which == 8) {
                        openAppPermissionSettings();
                    } else if (which == 9) {
                        boolean enabled = !getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("browser_adblock", true);
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean("browser_adblock", enabled).apply();
                        Toast.makeText(this, "مانع الإعلانات " + (enabled ? "مفعّل" : "متوقف")
                                + "؛ أعد تحميل الصفحة لتطبيق التغيير", Toast.LENGTH_LONG).show();
                    }
                }).setNegativeButton("إغلاق", null).show();
    }

    private void openAppPermissionSettings() {
        try {
            Intent intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "افتح إعدادات أندرويد > التطبيقات > AboEzzat Share > الأذونات", Toast.LENGTH_LONG).show();
        }
    }

    private String normalizeReceiverIp(String raw) {
        if (raw == null) return null;
        String ip = raw.trim().replace("http://", "").replace("https://", "");
        int slash = ip.indexOf('/');
        if (slash >= 0) ip = ip.substring(0, slash);
        int colon = ip.indexOf(':');
        if (colon >= 0) ip = ip.substring(0, colon);
        if (!ip.matches("(25[0-5]|2[0-4]\\d|1?\\d?\\d)(\\.(25[0-5]|2[0-4]\\d|1?\\d?\\d)){3}")) return null;
        return ip;
    }

    private void refreshConnectionLabel(){
        if (connectionLabel == null) return;
        if (receiverIp == null || receiverIp.isEmpty()) {
            connectionLabel.setText("● لا يوجد جهاز محدد — اضغط «جهاز الاستقبال» لاختيار شاشة");
        } else {
            connectionLabel.setText((receiverConnected ? "● الريسيفر متاح: " : "● الجهاز المختار (إعادة المحاولة على نفس العنوان): ") + receiverIp + ":" + CastingManager.getReceiverPort());
        }
    }

    private void monitorReceiverConnection() {
        final String ip = receiverIp == null ? "" : receiverIp.trim();
        // No background discovery loop when the user has not selected a device.
        // Discovery is initiated explicitly from Receiver settings instead.
        if (ip.isEmpty()) {
            receiverConnected = false;
            refreshConnectionLabel();
            return;
        }
        new Thread(() -> {
            boolean connected = CastingManager.isReceiver(ip);
            runOnUiThread(() -> {
                // A temporary ping failure must not erase the selected IP or trigger
                // a scan that silently switches the user to a different receiver.
                receiverConnected = connected;
                refreshConnectionLabel();
            });
        }, "ReceiverConnectionMonitor").start();
    }

    private synchronized void discoverReceiverInBackground() {
        if (discoveryInProgress || isFinishing() || isDestroyed()) return;
        discoveryInProgress = true;
        CastingManager.discover(this, devices -> {
            if (devices == null || devices.isEmpty()) {
                runOnUiThread(() -> {
                    discoveryInProgress = false;
                    if (pendingPlatformUrl != null) {
                        pendingPlatformUrl = null;
                        Toast.makeText(this,
                                "لم يتم العثور على الريسيفر الصحيح. تأكد أن الجهازين على نفس شبكة Wi-Fi.",
                                Toast.LENGTH_LONG).show();
                    }
                    if (!pendingExtractedMediaUrl.isEmpty()) {
                        pendingExtractedMediaUrl = "";
                        pendingExtractedMediaHeaders = java.util.Collections.emptyMap();
                        updateExtractionNotification("تعذر العثور على Receiver",
                                "تم استخراج الفيديو، لكن لم يتم العثور على جهاز Receiver على نفس شبكة Wi-Fi.", false);
                    }
                });
                return;
            }
            // CastingManager.discover() returns only addresses that already passed
            // the receiver's protocol-level ping, including its subnet-scan fallback.
            // Avoid probing the same verified devices a second time here.
            String verifiedIp = null;
            for (String candidate : devices) {
                if (candidate != null && !candidate.trim().isEmpty()) {
                    verifiedIp = candidate;
                    break;
                }
            }
            if (verifiedIp != null) {
                final String receiverAddress = verifiedIp;
                runOnUiThread(() -> {
                    receiverIp = receiverAddress;
                    receiverConnected = true;
                    prefs.edit().putString("receiver_ip", receiverAddress).apply();
                    refreshConnectionLabel();
                    discoveryInProgress = false;
                    String pendingUrl = pendingPlatformUrl;
                    pendingPlatformUrl = null;
                    if (pendingUrl != null) castUrl(pendingUrl);
                    sendPendingExtractedMediaToReceiver(receiverAddress);
                });
                return;
            }
            runOnUiThread(() -> {
                discoveryInProgress = false;
                // A discovery callback may contain stale or malformed candidates.
                // Never leave a pending cast silently stranded after all candidates fail
                // the Receiver's protocol-level ping verification.
                if (pendingPlatformUrl != null) {
                    pendingPlatformUrl = null;
                    Toast.makeText(this,
                            "تم العثور على عناوين غير مؤكدة لكن لم يستجب أيٌّ منها كريسيفر AboEzzat. تأكد من نفس شبكة Wi-Fi وأن تطبيق Receiver يعمل.",
                            Toast.LENGTH_LONG).show();
                }
                if (!pendingExtractedMediaUrl.isEmpty()) {
                    pendingExtractedMediaUrl = "";
                    pendingExtractedMediaHeaders = java.util.Collections.emptyMap();
                    updateExtractionNotification("تعذر الاتصال بـ Receiver",
                            "تم استخراج الفيديو، لكن جهاز Receiver لم يستجب لفحص الاتصال.", false);
                }
            });
        });
    }

    private void testReceiver(String ip){
        if(ip.isEmpty()){Toast.makeText(this,"اكتب عنوان IP أولاً",Toast.LENGTH_SHORT).show();return;}
        new Thread(()->{
            boolean ok=false;
             ok = CastingManager.isReceiver(ip);
            final boolean result=ok;
            runOnUiThread(()->{
                if (result) {
                    receiverConnected = true;
                    receiverIp = ip;
                    prefs.edit().putString("receiver_ip", ip).apply();
                    refreshConnectionLabel();
                } else {
                    receiverConnected = false;
                    // Preserve the current saved selection; do not replace it on a failed test.
                    refreshConnectionLabel();
                }
                Toast.makeText(this,result?"تم التحقق من الريسيفر وحفظ عنوانه للاستخدام لاحقًا":"العنوان لا يستجيب كتطبيق AboEzzat Receiver على المنفذ " + CastingManager.getReceiverPort() + ". راجع الشبكة أو جرّب العنوان مرة أخرى.",Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    private boolean isObviousNonVideoMedia(String candidate) {
        if (candidate == null || candidate.trim().isEmpty()) return true;
        try {
            Uri uri = Uri.parse(candidate);
            String path = uri.getPath();
            String lower = ((path == null ? candidate : path)).toLowerCase(Locale.ROOT);
            if (lower.matches("(?s).*\\.(jpg|jpeg|png|webp|gif|bmp|avif|mp3|m4a|aac|ogg|oga|opus|wav|flac)(?:[?#].*)?$")) return true;
            String query = uri.getQuery();
            String q = query == null ? "" : query.toLowerCase(Locale.ROOT);
            return q.contains("mime=image") || q.contains("type=image")
                    || q.contains("mime=audio") || q.contains("type=audio");
        } catch (Exception ignored) { return false; }
    }

    private boolean isVideoCandidate(String candidate) {
        if (candidate == null || candidate.trim().isEmpty()) return false;
        if (confirmedPlayerVideoUrls.contains(candidate)) return true;
        Uri uri = Uri.parse(candidate);
        String path = uri.getPath();
        String lowerPath = (path == null ? "" : path).toLowerCase(Locale.ROOT);
        if (lowerPath.endsWith(".mp4") || lowerPath.endsWith(".m4v")
                || lowerPath.endsWith(".webm") || lowerPath.endsWith(".mov")
                || lowerPath.endsWith(".flv") || lowerPath.endsWith(".m3u8") || lowerPath.endsWith(".mpd")) return true;
        if (lowerPath.endsWith(".mp3") || lowerPath.endsWith(".m4a")
                || lowerPath.endsWith(".aac") || lowerPath.endsWith(".ogg")
                || lowerPath.endsWith(".oga") || lowerPath.endsWith(".opus")
                || lowerPath.endsWith(".wav") || lowerPath.endsWith(".flac")
                || lowerPath.endsWith(".jpg") || lowerPath.endsWith(".jpeg")
                || lowerPath.endsWith(".png") || lowerPath.endsWith(".webp")
                || lowerPath.endsWith(".gif") || lowerPath.endsWith(".bmp")
                || lowerPath.endsWith(".avif")) return false;
        String lower = candidate.toLowerCase(Locale.ROOT);
        if (lower.contains("mime=audio") || lower.contains("type=audio")
                || lower.contains("mime=image") || lower.contains("type=image")) return false;
        if (lower.contains("mime=video") || lower.contains("video_playback")
                || lower.contains("/videoplayback") || lower.contains("format=mp4")
                || lower.contains("type=video") || lower.contains("contenttype=video")
                || lower.contains("content-type=video") || lower.contains("pull-") || lower.contains(".flv") || lower.contains("bytevc")
                || lower.contains("avc1") || lower.contains("hevc") || lower.contains("dash")) return true;
        String host = uri.getHost();
        String lowerHost = host == null ? "" : host.toLowerCase(Locale.ROOT);
        // Social platforms often use signed, extensionless CDN URLs. Only accept known
        // video-CDN hosts when the URL also carries a video/playback codec marker.
        boolean socialCdn = lowerHost.contains("tiktokcdn") || lowerHost.contains("tiktokv.com")
                || lowerHost.contains("byteoversea") || lowerHost.contains("ibytedtos")
                || lowerHost.contains("muscdn") || lowerHost.contains("fbcdn.net")
                || lowerHost.contains("fbsbx.com") || lowerHost.contains("cdninstagram.com");
        // CDN links from Meta/X often have no file extension. Recognize their
        // known video path families, while excluding image/audio URLs above.
        // Threads/Instagram CDN often use extensionless paths such as
        // /o1/v/t16/f1/... or /v/t39/f1/... (without the dot used by Facebook's
        // older /v/t39.XXXX paths). The previous matcher missed these real streams.
        boolean knownVideoPath = lower.contains("/v/t42.") || lower.contains("/v/t39.")
                || lower.contains("/v/t16.") || lower.contains("/v/t15.")
                || lower.contains("/v/t42/") || lower.contains("/v/t39/")
                || lower.contains("/v/t16/") || lower.contains("/v/t15/")
                || lower.contains("/o1/v/t42/") || lower.contains("/o1/v/t39/")
                || lower.contains("/o1/v/t16/") || lower.contains("/o1/v/t15/")
                || lower.contains("/ext_tw_video/") || lower.contains("/amplify_video/")
                || lower.contains("/tweet_video/") || lower.contains("/video/t/");
        boolean hasVideoMarker = lower.contains("video") || lower.contains("playback")
                || lower.contains("bytevc") || lower.contains("avc1") || lower.contains("hevc")
                || lower.contains("dash") || lower.contains("v/t16") || lower.contains("v/t39")
                || lower.contains("v/t42") || lower.contains("v/t15") || knownVideoPath;
        // Facebook's signed CDN paths commonly use /v/t15, /v/t39 or /v/t42;
        // Instagram/TikTok/X use their own video path/codec markers.
        // The legacy browser accepted Facebook CDN URLs even when the path omitted a codec marker.
        // Keep that fallback; explicit image/audio checks above still exclude obvious non-video files.
        // Do not classify every fbcdn.net request as video: Facebook serves
        // posters, avatars and thumbnails from the same CDN. Require a video
        // path/codec marker for extensionless CDN URLs.
        return (socialCdn && hasVideoMarker)
                || ("video.twimg.com".equals(lowerHost) && knownVideoPath);
    }

    private boolean isHlsOrLiveUrl(String candidate) {
        if (candidate == null) return false;
        try {
            Uri uri = Uri.parse(candidate);
            String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
            String full = candidate.toLowerCase(Locale.ROOT);
            return path.endsWith(".m3u8") || path.contains("/live/")
                    || path.startsWith("/live") || full.contains("format=m3u8")
                    || full.contains("type=live") || full.contains("manifest.m3u8");
        } catch (Exception ignored) { return false; }
    }

    private void castBestQuality() {
        String best = null;
        int bestScore = -1;
        int bestFormatScore = -1;
        for (String candidate : mediaOrder) {
            if (!isVideoCandidate(candidate)) continue;
            if (isHlsOrLiveUrl(candidate)) { best = candidate; break; }
            String path = Uri.parse(candidate).getPath();
            String lower = (path == null ? candidate : path).toLowerCase(Locale.ROOT);
            int formatScore;
            if (lower.endsWith(".mp4") || lower.endsWith(".m4v")) formatScore = 3;
            else if (lower.endsWith(".webm") || lower.endsWith(".mov")) formatScore = 2;
            else if (lower.endsWith(".m3u8") || lower.endsWith(".mpd")) formatScore = 1;
            else formatScore = 0; // Extensionless direct platform streams (for example videoplayback).
            String quality = MediaDetector.quality(candidate);
            int score = 0;
            try { score = Integer.parseInt(quality.replace("p", "")); } catch (Exception ignored) {}
            if (score > bestScore || (score == bestScore && formatScore > bestFormatScore)) {
                bestScore = score;
                bestFormatScore = formatScore;
                best = candidate;
            }
        }
        if (best == null) {
            Toast.makeText(this, "ملقيناش مصدر فيديو مباشر مناسب للاختيار التلقائي. اختار مصدرًا من القائمة أو جرّب تشغيل المقطع من الموقع أولًا.", Toast.LENGTH_LONG).show();
            return;
        }
        if (pendingExternalShareCapture) {
            pendingExternalShareCapture = false;
            int generation = extractionGeneration;
            java.util.Map<String,String> headers = mediaRequestHeaders.get(best);
            updateExtractionNotification("تم التقاط بث الفيديو", "تم العثور على طلب وسائط مباشر من صفحة الموقع؛ جاري إرساله إلى Receiver…", true);
            extractionSucceeded(best, "WebView Network Capture", generation,
                    headers == null ? java.util.Collections.emptyMap() : headers);
        } else castDetectedMedia(best, "Browser quality selection");
    }

    private void castCurrent(){
        String pageUrl=web==null?null:web.getUrl();
        if(pageUrl==null||pageUrl.isEmpty()){Toast.makeText(this,"افتح صفحة أولاً",Toast.LENGTH_SHORT).show();return;}
        String best=null;
        int bestScore=-1;
        int bestFormatScore=-1;
        for(String candidate:mediaOrder){
            if(!isVideoCandidate(candidate))continue;
            if(isHlsOrLiveUrl(candidate)){best=candidate;break;}
            String path=Uri.parse(candidate).getPath();
            String lower=(path==null?candidate:path).toLowerCase(Locale.ROOT);
            int formatScore;
            if(lower.endsWith(".mp4")||lower.endsWith(".m4v"))formatScore=3;
            else if(lower.endsWith(".webm")||lower.endsWith(".mov"))formatScore=2;
            else if(lower.endsWith(".m3u8")||lower.endsWith(".mpd"))formatScore=1;
            else continue;
            String quality=MediaDetector.quality(candidate);
            int score=0;
            try{score=Integer.parseInt(quality.replace("p",""));}catch(Exception ignored){}
            if(score>bestScore||(score==bestScore&&formatScore>bestFormatScore)){
                bestScore=score;bestFormatScore=formatScore;best=candidate;
            }
        }
        if (best == null) {
            Toast.makeText(this, "الصفحة الحالية مش رابط وسائط مباشر. شغّل المقطع واختار مصدرًا من قائمة المصادر المكتشفة.", Toast.LENGTH_LONG).show();
            return;
        }
        castDetectedMedia(best, "Browser current-page selection");
    }

    private void showIptvUrlDialog() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://example.com/live.m3u8");
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setSelectAllOnFocus(true);

        new AlertDialog.Builder(this)
                .setTitle("بث مباشر IPTV")
                .setMessage("أدخل رابط بث مباشر متاحًا بدون حماية تمنع التشغيل.")
                .setView(input)
                .setPositiveButton("إرسال إلى التلفزيون", (dialog, which) -> {
                    String url = input.getText() == null ? "" : input.getText().toString().trim();
                    Uri parsed = Uri.parse(url);
                    String scheme = parsed.getScheme();
                    if (url.isEmpty() || parsed.getHost() == null ||
                            !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
                        Toast.makeText(this, "أدخل رابطًا صحيحًا يبدأ بـ http:// أو https://", Toast.LENGTH_LONG).show();
                        return;
                    }
                    castUrl(url);
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private void rememberCastUrl(String url) {
        try {
            JSONArray old = new JSONArray(prefs.getString("recent_cast_urls", "[]"));
            JSONArray updated = new JSONArray();
            updated.put(url);
            for (int i = 0; i < old.length() && updated.length() < 20; i++) {
                String previous = old.optString(i);
                if (!url.equals(previous)) updated.put(previous);
            }
            prefs.edit().putString("recent_cast_urls", updated.toString()).apply();
        } catch (Exception ignored) { }
    }

    private void showRecentCastDialog() {
        JSONArray recent;
        try {
            recent = new JSONArray(prefs.getString("recent_cast_urls", "[]"));
        } catch (Exception e) {
            recent = new JSONArray();
        }
        if (recent.length() == 0) {
            new AlertDialog.Builder(this).setTitle("الوسائط المرسلة مؤخرًا")
                    .setMessage("لسه ما بعتش روابط وسائط من التطبيق.")
                    .setPositiveButton("حسنًا", null).show();
            return;
        }
        String[] labels = new String[recent.length()];
        String[] urls = new String[recent.length()];
        for (int i = 0; i < recent.length(); i++) {
            urls[i] = recent.optString(i);
            labels[i] = urls[i];
        }
        new AlertDialog.Builder(this).setTitle("الوسائط المرسلة مؤخرًا")
                .setItems(labels, (dialog, which) -> castUrl(urls[which]))
                .setNeutralButton("مسح السجل", (dialog, which) -> {
                    prefs.edit().remove("recent_cast_urls").apply();
                    Toast.makeText(this, "تم مسح سجل الوسائط المرسلة", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("إغلاق", null).show();
    }


    private void prepareExtractionNotifications() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager != null) {
                NotificationChannel channel = new NotificationChannel(
                        EXTRACTION_CHANNEL, "استخراج الفيديو", NotificationManager.IMPORTANCE_LOW);
                channel.setDescription("حالة محاولات استخراج الفيديو المرسل إلى الريسيفر");
                channel.setSound(null, null);
                channel.enableVibration(false);
                channel.setShowBadge(false);
                manager.createNotificationChannel(channel);
            }
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_NOTIFICATIONS);
        }
    }

    private void updateExtractionNotification(String title, String message, boolean ongoing) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) return;
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, EXTRACTION_CHANNEL)
                : new Notification.Builder(this);
        // This is a status notification, not a download: no transfer arrow,
        // no fake percentage bar, and never leave it permanently ongoing.
        builder.setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(title == null ? "AboEzzat Share" : title)
                .setContentText(message)
                .setStyle(new Notification.BigTextStyle().bigText(message))
                .setOngoing(ongoing)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_STATUS)
                .setAutoCancel(!ongoing);
        // Reuse one notification ID for the whole share operation. Progress stays
        // in the shade; terminal states disappear automatically after a short delay.
        if (!ongoing) builder.setTimeoutAfter(4500L);
        manager.notify(EXTRACTION_NOTIFICATION_ID, builder.build());
    }

    private void trackReceiverExtraction(String ip) {
        extractionTracking = true;
        updateExtractionNotification("تم إرسال الرابط", "Receiver استلم الطلب؛ في انتظار تأكيد بدء التشغيل…", true);
        Thread tracker = new Thread(() -> {
            long deadline = System.currentTimeMillis() + 25000L;
            boolean receivedStatus = false;
            String lastState = "waiting";
            while (extractionTracking && System.currentTimeMillis() < deadline) {
                HttpURLConnection connection = null;
                try {
                    int statusPort = prefs == null
                            ? CastingManager.getReceiverPort()
                            : prefs.getInt("receiver_port", CastingManager.getReceiverPort());
                    URL statusUrl = new URL("http://" + ip + ":" + statusPort + "/?command=status");
                    connection = (HttpURLConnection) statusUrl.openConnection();
                    connection.setConnectTimeout(1800);
                    connection.setReadTimeout(1800);
                    connection.setRequestProperty("Accept", "application/json");
                    if (connection.getResponseCode() == 200) {
                        StringBuilder body = new StringBuilder();
                        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                                new java.io.InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = reader.readLine()) != null && body.length() < 8192) body.append(line);
                        }
                        JSONObject status = new JSONObject(body.toString());
                        String stage = status.optString("status", "waiting");
                        String detail = status.optString("message", "");
                        if (!stage.equals(lastState)) {
                            lastState = stage;
                            receivedStatus = true;
                        }
                        if ("playing".equals(stage) || "direct_playback".equals(stage)) {
                            updateExtractionNotification("Receiver بدأ التشغيل", "تم استلام الرابط وبدأ الفيديو على الشاشة.", false);
                            extractionTracking = false;
                            return;
                        }
                        if ("error".equals(stage) || "playback_error".equals(stage)) {
                            updateExtractionNotification("تعذّر تشغيل الفيديو على Receiver",
                                    detail.isEmpty() ? "Receiver استلم الرابط لكن مشغّل الفيديو أبلغ عن خطأ." : detail, false);
                            extractionTracking = false;
                            return;
                        }
                        if ("preparing".equals(stage) || "buffering".equals(stage) || "resolved".equals(stage)) {
                            updateExtractionNotification("Receiver استلم الرابط",
                                    detail.isEmpty() ? "جاري تجهيز الفيديو وبدء تشغيله…" : detail, true);
                        }
                    }
                } catch (Exception ignored) {
                    // A short network pause must not turn an accepted request into a false success.
                } finally {
                    if (connection != null) connection.disconnect();
                }
                try { Thread.sleep(1000L); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
            if (extractionTracking) {
                updateExtractionNotification(receivedStatus ? "Receiver استلم الرابط" : "لم يصل تأكيد من Receiver",
                        receivedStatus
                                ? "Receiver استلم الطلب، لكن لم يؤكد بدء تشغيل الفيديو خلال المهلة."
                                : "تم إرسال الرابط، لكن لم تصل حالة الاستقبال من Receiver. تأكد من تشغيل التطبيق وخدمة الاستقبال.",
                        false);
            }
            extractionTracking = false;
        }, "ReceiverPlaybackStatus");
        tracker.setDaemon(true);
        tracker.start();
    }

    /**
     * Send a detected browser media URL through the JSON /play endpoint so the
     * request headers captured from the social CDN (especially Facebook cookies,
     * Referer and User-Agent) are not discarded by the legacy URL-only GET path.
     */
    private void castDetectedMedia(String mediaUrl, String source) {
        if (mediaUrl == null || !BrowserEngine.isWebUrl(mediaUrl)) {
            Toast.makeText(this, "رابط الفيديو المكتشف غير صالح", Toast.LENGTH_LONG).show();
            return;
        }
        java.util.Map<String, String> headers;
        synchronized (mediaOrder) {
            java.util.Map<String, String> found = mediaRequestHeaders.get(mediaUrl);
            headers = found == null ? java.util.Collections.emptyMap()
                    : new java.util.LinkedHashMap<>(found);
        }
        int generation = extractionGeneration;
        extractionSucceeded(mediaUrl, source == null ? "Browser capture" : source,
                generation, headers);
    }

    private void castUrl(String url){
        if(receiverIp.isEmpty()){new AlertDialog.Builder(this).setTitle("إعداد الاستقبال").setMessage("لازم تحفظ عنوان IP الظاهر في تطبيق AboEzzat Receiver أولاً.").setPositiveButton("ضبط الآن",(d,w)->receiverSettings()).setNegativeButton("إلغاء",null).show();return;}
        final String ip=receiverIp;
        rememberCastUrl(url);
        Toast.makeText(this,"جاري إرسال الوسائط إلى الشاشة…",Toast.LENGTH_SHORT).show();
        CastingManager.send(ip, url, (success, message) -> runOnUiThread(() -> {
            receiverConnected = success;
            refreshConnectionLabel();
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            if (success) {
                if (isImageUrl(url)) {
                    updateExtractionNotification("تم إرسال الصورة", "تم إرسال رابط الصورة مباشرة إلى Receiver لعرضها.", false);
                } else {
                    trackReceiverExtraction(ip);
                }
            }
            if (!success && (receiverIp == null || receiverIp.trim().isEmpty())) discoverReceiverInBackground();
        }));
    }

    private void saveBookmark(){
        String url=web==null?null:web.getUrl();if(url==null)return;
        JSONArray a;
        try{a=new JSONArray(prefs.getString("bookmarks","[]"));}catch(Exception e){a=new JSONArray();}
        for(int i=0;i<a.length();i++)if(url.equals(a.optString(i))){Toast.makeText(this,"الموقع موجود في المفضلة",Toast.LENGTH_SHORT).show();return;}
        a.put(url);prefs.edit().putString("bookmarks",a.toString()).apply();
        Toast.makeText(this,"اتضاف للمفضلة ☆",Toast.LENGTH_SHORT).show();
    }

    private void saveHistory(String url){
        if(url==null||(!url.startsWith("http://")&&!url.startsWith("https://")))return;
        try{
            JSONArray a=new JSONArray(prefs.getString("history","[]"));
            JSONArray b=new JSONArray();b.put(url);
            for(int i=0;i<a.length()&&i<99;i++)if(!url.equals(a.optString(i)))b.put(a.optString(i));
            prefs.edit().putString("history",b.toString()).apply();
        }catch(Exception ignored){}
    }

    private void showLibrary() {
        showLibrary(null);
    }

    private void showLibrary(String focusKey) {
        header.setVisibility(View.VISIBLE);
        bottom.setVisibility(View.VISIBLE);
        currentPage = "library";
        resetContent();

        boolean showBookmarks = focusKey == null || "bookmarks".equals(focusKey);
        boolean showHistory = focusKey == null || "history".equals(focusKey);
        String title = "bookmarks".equals(focusKey) ? "العلامات المرجعية"
                : "history".equals(focusKey) ? "سجل التصفح" : "مكتبتك";

        // The history actions remain fixed while the list itself scrolls.
        LinearLayout page = column();
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.addView(page, new ScrollView.LayoutParams(-1, -2));
        content.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        addSection(page, title, "افتح عنصرًا للرجوع إليه، واضغط مطولًا لحذفه");
        if (showBookmarks) addUrlCollection(page, "☆ المفضلة", "bookmarks", focusKey);
        if (showHistory) addUrlCollection(page, "◷ سجل التصفح", "history", focusKey);

        if (showHistory) {
            TextView clear = button("🗑  مسح سجل التصفح بالكامل", PANEL2, WHITE);
            clear.setContentDescription("مسح سجل التصفح بالكامل");
            LinearLayout.LayoutParams p = lp(-1, 50);
            p.topMargin = dp(8);
            p.bottomMargin = dp(8);
            content.addView(clear, p);
            clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("مسح سجل التصفح")
                    .setMessage("هل تريد حذف سجل التصفح بالكامل؟ لن يتم حذف المفضلة.")
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton("مسح الكل", (d, w) -> {
                        prefs.edit().remove("history").remove("history_titles").apply();
                        showLibrary("history".equals(focusKey) ? "history" : null);
                        Toast.makeText(this, "تم مسح سجل التصفح بالكامل", Toast.LENGTH_SHORT).show();
                    }).show());
        }
    }

    private void saveHistoryTitle(String url, String pageTitle) {
        if (url == null || pageTitle == null || pageTitle.trim().isEmpty()) return;
        try {
            org.json.JSONObject titles = new org.json.JSONObject(prefs.getString("history_titles", "{}"));
            titles.put(url, pageTitle.trim());
            JSONArray history = new JSONArray(prefs.getString("history", "[]"));
            org.json.JSONObject bounded = new org.json.JSONObject();
            for (int i = 0; i < history.length(); i++) {
                String historyUrl = history.optString(i, "");
                if (titles.has(historyUrl)) bounded.put(historyUrl, titles.optString(historyUrl));
            }
            prefs.edit().putString("history_titles", bounded.toString()).apply();
        } catch (Exception ignored) { }
    }

    private String historyDisplayName(String url, String key) {
        if ("history".equals(key)) {
            try {
                org.json.JSONObject titles = new org.json.JSONObject(prefs.getString("history_titles", "{}"));
                String pageTitle = titles.optString(url, "").trim();
                if (!pageTitle.isEmpty() && !"null".equalsIgnoreCase(pageTitle)) return pageTitle;
            } catch (Exception ignored) { }
        }
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            String path = uri.getPath();
            if (host == null || host.trim().isEmpty()) return url;
            String cleanHost = host.toLowerCase(Locale.ROOT);
            if (cleanHost.startsWith("www.")) cleanHost = cleanHost.substring(4);
            if (path == null || path.isEmpty() || "/".equals(path)) return cleanHost;
            String[] parts = path.split("/");
            for (int i = parts.length - 1; i >= 0; i--) {
                String part = parts[i].replace('-', ' ').replace('_', ' ').trim();
                if (!part.isEmpty() && !part.matches("index\\.(html?|php)")) {
                    try { part = java.net.URLDecoder.decode(part, "UTF-8"); } catch (Exception ignored) { }
                    return part + " — " + cleanHost;
                }
            }
            return cleanHost;
        } catch (Exception ignored) { return url; }
    }

    private void addUrlCollection(LinearLayout parent, String title, String key, String focusKey){
        parent.addView(text(title,16,GOLD,true),lp(-1,38));
        JSONArray a;
        try{a=new JSONArray(prefs.getString(key,"[]"));}catch(Exception e){a=new JSONArray();}
        if(a.length()==0){parent.addView(text("لا توجد عناصر بعد",12,MUTED,false),lp(-1,30));return;}
        for(int i=0;i<a.length();i++){
            String url=a.optString(i);
            String displayName=historyDisplayName(url,key);
            TextView item=button(displayName,PANEL,WHITE);
            item.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            item.setMaxLines(2);
            item.setEllipsize(android.text.TextUtils.TruncateAt.END);
            item.setContentDescription(displayName + " — " + url);
            LinearLayout.LayoutParams p=lp(-1,52);p.setMargins(0,dp(3),0,dp(3));parent.addView(item,p);
            item.setOnClickListener(v->{showBrowser();address.setText(url);loadAddress();});
            item.setOnLongClickListener(v->{new AlertDialog.Builder(this).setMessage("حذف من القائمة؟").setPositiveButton("حذف",(d,w)->{removeSaved(key,url);showLibrary(focusKey);}).setNegativeButton("إلغاء",null).show();return true;});
        }
    }

    private void removeSaved(String key,String url){
        try{JSONArray old=new JSONArray(prefs.getString(key,"[]"));JSONArray next=new JSONArray();for(int i=0;i<old.length();i++)if(!url.equals(old.optString(i)))next.put(old.optString(i));prefs.edit().putString(key,next.toString()).apply();}catch(Exception ignored){}
    }

    private void openDownloads() {
        DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm != null) {
            android.database.Cursor cursor = null;
            try {
                cursor = dm.query(new DownloadManager.Query());
                java.util.ArrayList<Long> ids = new java.util.ArrayList<>();
                java.util.ArrayList<String> labels = new java.util.ArrayList<>();
                java.util.ArrayList<String> titles = new java.util.ArrayList<>();
                if (cursor != null) {
                    int idCol = cursor.getColumnIndex(DownloadManager.COLUMN_ID);
                    int titleCol = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE);
                    int statusCol = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS);
                    int localUriCol = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI);
                    while (cursor.moveToNext()) {
                        String title = titleCol >= 0 ? cursor.getString(titleCol) : "";
                        if (title == null || !title.startsWith("AboEzzat Share")) continue;
                        long id = idCol >= 0 ? cursor.getLong(idCol) : -1;
                        int status = statusCol >= 0 ? cursor.getInt(statusCol) : -1;
                        String state = status == DownloadManager.STATUS_SUCCESSFUL ? "اكتمل" :
                                status == DownloadManager.STATUS_FAILED ? "فشل التنزيل" :
                                status == DownloadManager.STATUS_RUNNING ? "جارٍ التنزيل" :
                                status == DownloadManager.STATUS_PENDING ? "في الانتظار" : "قيد المعالجة";
                        ids.add(id);
                        titles.add(title);
                        labels.add(title + " — " + state);
                    }
                }
                if (!ids.isEmpty()) {
                    String[] choices = labels.toArray(new String[0]);
                    new AlertDialog.Builder(this).setTitle("تنزيلات AboEzzat Share")
                            .setItems(choices, (dialog, which) -> {
                                long id = ids.get(which);
                                try {
                                    int status = -1;
                                    android.database.Cursor q = dm.query(new DownloadManager.Query().setFilterById(id));
                                    if (q != null) {
                                        try { if (q.moveToFirst()) status = q.getInt(q.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)); }
                                        finally { q.close(); }
                                    }
                                    if (status != DownloadManager.STATUS_SUCCESSFUL) {
                                        Toast.makeText(this, "الملف لسه ما اكتملش تنزيله", Toast.LENGTH_SHORT).show();
                                        return;
                                    }
                                    Uri uri = dm.getUriForDownloadedFile(id);
                                    if (uri == null) throw new IllegalStateException("download uri unavailable");
                                    android.content.Intent open = new android.content.Intent(android.content.Intent.ACTION_VIEW);
                                    open.setDataAndType(uri, "*/*");
                                    open.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                    startActivity(open);
                                } catch (Exception ex) {
                                    Toast.makeText(this, "تعذّر فتح الملف؛ جرّب من إشعار التنزيل", Toast.LENGTH_LONG).show();
                                }
                            }).setNegativeButton("إغلاق", null).show();
                    return;
                }
            } catch (Exception ignored) {
            } finally {
                if (cursor != null) cursor.close();
            }
        }
        new AlertDialog.Builder(this).setTitle("التنزيلات")
                .setMessage("مفيش تنزيلات مسجلة من AboEzzat Share لحد دلوقتي. بعد ما تبدأ تنزيل، هتظهر هنا، وتقدر كمان تفتح إشعار التنزيل.")
                .setPositiveButton("فتح تنزيلات الجهاز", (d, w) -> {
                    try { startActivity(new android.content.Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)); }
                    catch (Exception e) { Toast.makeText(this, "تعذّر فتح تنزيلات الجهاز", Toast.LENGTH_LONG).show(); }
                }).setNegativeButton("إغلاق", null).show();
    }

    private void downloadCurrent(){
        String url=web==null?null:web.getUrl();
        if(url==null){Toast.makeText(this,"مفيش صفحة مفتوحة",Toast.LENGTH_SHORT).show();return;}
        downloadUrl(url,"application/octet-stream");
    }

    private String downloadMimeType(String url) {
        String path = Uri.parse(url).getPath();
        String u = (path == null ? url : path).toLowerCase(Locale.ROOT);
        if (u.endsWith(".jpg") || u.endsWith(".jpeg")) return "image/jpeg";
        if (u.endsWith(".png")) return "image/png";
        if (u.endsWith(".webp")) return "image/webp";
        if (u.endsWith(".gif")) return "image/gif";
        if (u.endsWith(".avif")) return "image/avif";
        if (u.endsWith(".mp3")) return "audio/mpeg";
        if (u.endsWith(".m4a")) return "audio/mp4";
        if (u.endsWith(".aac")) return "audio/aac";
        if (u.endsWith(".ogg") || u.endsWith(".oga")) return "audio/ogg";
        if (u.endsWith(".opus")) return "audio/opus";
        if (u.endsWith(".wav")) return "audio/wav";
        if (u.endsWith(".flac")) return "audio/flac";
        if (u.endsWith(".mp4") || u.endsWith(".m4v")) return "video/mp4";
        if (u.endsWith(".webm")) return "video/webm";
        if (u.endsWith(".mov")) return "video/quicktime";
        if (u.endsWith(".avi")) return "video/x-msvideo";
        if (u.endsWith(".mkv")) return "video/x-matroska";
        if (u.endsWith(".3gp")) return "video/3gpp";
        if (u.endsWith(".m3u8")) return "application/vnd.apple.mpegurl";
        if (u.endsWith(".mpd")) return "application/dash+xml";
        return "application/octet-stream";
    }

    private void downloadUrl(String url,String mime){
        try{
            Uri source=Uri.parse(url);
            if(!("http".equalsIgnoreCase(source.getScheme())||"https".equalsIgnoreCase(source.getScheme()))||source.getHost()==null){
                Toast.makeText(this,"رابط التنزيل لازم يكون HTTP أو HTTPS صالحًا",Toast.LENGTH_LONG).show();
                return;
            }
            String sourcePath = source.getPath();
            String lowerSourcePath = sourcePath == null ? "" : sourcePath.toLowerCase(Locale.ROOT);
            if (lowerSourcePath.endsWith(".m3u8") || lowerSourcePath.endsWith(".mpd")) {
                Toast.makeText(this,
                        "ده رابط قائمة بث متجزّئ مش ملف فيديو كامل؛ استخدم «إرسال» لتشغيله على التلفزيون.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            DownloadManager dm=(DownloadManager)getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Request req=new DownloadManager.Request(source);
            // Reuse the browser session for media URLs that require cookies or a page referrer.
            try {
                String cookie = android.webkit.CookieManager.getInstance().getCookie(url);
                if (cookie != null && !cookie.trim().isEmpty()) req.addRequestHeader("Cookie", cookie);
            } catch (Exception ignored) {}
            try {
                String pageUrl = web == null ? null : web.getUrl();
                if (pageUrl != null && (pageUrl.startsWith("http://") || pageUrl.startsWith("https://"))) {
                    req.addRequestHeader("Referer", pageUrl);
                }
            } catch (Exception ignored) {}
            String downloadUserAgent = null;
            try { if (web != null) downloadUserAgent = web.getSettings().getUserAgentString(); } catch (Exception ignored) {}
            if (downloadUserAgent == null || downloadUserAgent.trim().isEmpty()) downloadUserAgent = System.getProperty("http.agent", "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 Chrome/124 Mobile Safari/537.36");
            req.addRequestHeader("User-Agent", downloadUserAgent);
            String fileName=source.getLastPathSegment();
            if(fileName==null||fileName.trim().isEmpty()||".".equals(fileName)||"..".equals(fileName))fileName="media_download";
            fileName=fileName.replaceAll("[^a-zA-Z0-9._-]","_");
            if(fileName.length()>100)fileName=fileName.substring(fileName.length()-100);
            if(fileName.isEmpty()||".".equals(fileName)||"..".equals(fileName))fileName="media_download";
            // Avoid DownloadManager replacing an earlier file with the same name.
            int dot = fileName.lastIndexOf('.');
            String stamp = "_" + System.currentTimeMillis();
            fileName = dot > 0 ? fileName.substring(0, dot) + stamp + fileName.substring(dot) : fileName + stamp;
            req.setTitle("AboEzzat Share download");
            req.setDescription("تنزيل من المتصفح");
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setAllowedOverMetered(true);
            req.setAllowedOverRoaming(false);
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,fileName);
            String resolvedMime = mime;
            if (resolvedMime == null || resolvedMime.trim().isEmpty() || "application/octet-stream".equalsIgnoreCase(resolvedMime)) {
                String path = source.getPath();
                String lower = path == null ? "" : path.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".mp4") || lower.endsWith(".m4v")) resolvedMime = "video/mp4";
                else if (lower.endsWith(".webm")) resolvedMime = "video/webm";
                else if (lower.endsWith(".m3u8")) resolvedMime = "application/vnd.apple.mpegurl";
                else if (lower.endsWith(".mpd")) resolvedMime = "application/dash+xml";
                else if (lower.endsWith(".mp3")) resolvedMime = "audio/mpeg";
                else if (lower.endsWith(".m4a")) resolvedMime = "audio/mp4";
                else if (lower.endsWith(".aac")) resolvedMime = "audio/aac";
                else if (lower.endsWith(".ogg")) resolvedMime = "audio/ogg";
                else if (lower.endsWith(".wav")) resolvedMime = "audio/wav";
                else if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) resolvedMime = "image/jpeg";
                else if (lower.endsWith(".png")) resolvedMime = "image/png";
                else if (lower.endsWith(".webp")) resolvedMime = "image/webp";
                else if (lower.endsWith(".gif")) resolvedMime = "image/gif";
                else resolvedMime = "application/octet-stream";
            }
            req.setMimeType(resolvedMime);
            dm.enqueue(req);
            Toast.makeText(this,"بدأ التنزيل — هتلاقيه في إشعارات الجهاز",Toast.LENGTH_LONG).show();
        }catch(Exception e){Toast.makeText(this,"تعذّر بدء التنزيل: "+e.getMessage(),Toast.LENGTH_LONG).show();}
    }


    private void serveSelectedImageAndCast() {
        if (receiverIp == null || receiverIp.trim().isEmpty()) {
            new AlertDialog.Builder(this).setTitle("إعداد الاستقبال")
                    .setMessage("احفظ عنوان IP الظاهر في تطبيق AboEzzat Receiver أولاً.")
                    .setPositiveButton("ضبط الآن", (d,w) -> receiverSettings())
                    .setNegativeButton("إلغاء", null).show();
            return;
        }
        try {
            if (localMediaServer == null || localMediaServer.isClosed()) {
                localMediaServer = new ServerSocket(8082, 8, InetAddress.getByName("0.0.0.0"));
                localMediaServerRunning = true;
                new Thread(() -> {
                    while (localMediaServerRunning && localMediaServer != null && !localMediaServer.isClosed()) {
                        try {
                            Socket client = localMediaServer.accept();
                            new Thread(() -> serveLocalImage(client), "LocalImageClient").start();
                        } catch (Exception e) {
                            if (localMediaServerRunning) android.util.Log.w("AboEzzatShare", "Local media server", e);
                        }
                    }
                }, "LocalMediaServer").start();
            }
            String phoneIp = findLocalIpv4();
            if (phoneIp == null) {
                Toast.makeText(this, "اتأكد إن الموبايل والتلفزيون على نفس شبكة الواي فاي", Toast.LENGTH_LONG).show();
                return;
            }
            String localUrl = "http://" + phoneIp + ":8082/photo.jpg" + (slideshowQueue.size() > 1 ? "?index=" + currentSlideIndex + "&t=" + System.currentTimeMillis() : "");
            Toast.makeText(this, "جاري إرسال الصورة إلى التلفزيون…", Toast.LENGTH_SHORT).show();
            CastingManager.send(receiverIp.trim(), localUrl, (success, message) -> runOnUiThread(() -> {
                    receiverConnected = success;
                    refreshConnectionLabel();
                    Toast.makeText(this, success ? "تم إرسال رابط الصورة. لو ما ظهرتش، اتأكد إن الجهازين على نفس الشبكة." : message, Toast.LENGTH_LONG).show();
                    if (!success) discoverReceiverInBackground();
            }));
        } catch (Exception e) {
            Toast.makeText(this, "تعذّر تجهيز مشاركة الصورة: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private long queryLocalMediaSize(Uri uri) {
        try (android.database.Cursor cursor = getContentResolver().query(
                uri, new String[]{android.provider.OpenableColumns.SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int sizeColumn = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE);
                if (sizeColumn >= 0 && !cursor.isNull(sizeColumn)) {
                    long size = cursor.getLong(sizeColumn);
                    if (size >= 0) return size;
                }
            }
        } catch (Exception e) {
            android.util.Log.d("AboEzzatShare", "Unable to query local media size", e);
        }
        return -1L;
    }

    private void serveLocalImage(Socket client) {
        try (Socket socket = client) {
            socket.setSoTimeout(15000);
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            String request = reader.readLine();
            if (request == null) return;
            String rangeHeader = null;
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0 && "range".equalsIgnoreCase(line.substring(0, colon).trim())) {
                    rangeHeader = line.substring(colon + 1).trim();
                }
            }

            boolean isPhoto = request.startsWith("GET /photo.jpg ");
            if (!isPhoto && request.startsWith("GET /photo.jpg?")) isPhoto = true;
            boolean isMedia = request.startsWith("GET /media ") || request.startsWith("GET /media?");
            String mediaSessionId = null;
            if (isMedia) {
                try {
                    int pathStart = request.indexOf("GET ") + 4;
                    int pathEnd = request.indexOf(' ', pathStart);
                    String path = request.substring(pathStart, pathEnd);
                    int queryStart = path.indexOf('?');
                    if (queryStart >= 0) {
                        for (String param : path.substring(queryStart + 1).split("&")) {
                            if (param.startsWith("id=")) {
                                mediaSessionId = java.net.URLDecoder.decode(param.substring(3), "UTF-8");
                                break;
                            }
                        }
                    }
                } catch (Exception ignored) { mediaSessionId = null; }
            }
            int requestedSlideIndex = -1;
            if (isPhoto && slideshowQueue.size() > 1) {
                try {
                    int pathStart = request.indexOf("GET ") + 4;
                    int pathEnd = request.indexOf(' ', pathStart);
                    String path = request.substring(pathStart, pathEnd);
                    int queryStart = path.indexOf('?');
                    if (queryStart >= 0) {
                        String[] params = path.substring(queryStart + 1).split("&");
                        for (String param : params) {
                            if (param.startsWith("index=")) {
                                requestedSlideIndex = Integer.parseInt(param.substring(6));
                                break;
                            }
                        }
                    }
                } catch (Exception ignored) { requestedSlideIndex = -1; }
            }
            OutputStream out = socket.getOutputStream();
            if (!isPhoto && !isMedia) {
                byte[] body = "Not Found".getBytes(StandardCharsets.UTF_8);
                out.write(("HTTP/1.1 404 Not Found\r\nConnection: close\r\nContent-Length: "
                        + body.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(body);
                out.flush();
                return;
            }

            // Capture one URI per request. Media URLs carry a session id so later playlist
            // changes cannot make subsequent range requests read a different file.
            final Uri uri = isMedia
                    ? (mediaSessionId == null ? selectedMediaUri : localMediaSessions.get(mediaSessionId))
                    : (requestedSlideIndex >= 0 && requestedSlideIndex < slideshowQueue.size()
                        ? slideshowQueue.get(requestedSlideIndex) : selectedImageUri);
            if (uri == null) {
                out.write("HTTP/1.1 404 Not Found\r\nConnection: close\r\nContent-Length: 0\r\n\r\n"
                        .getBytes(StandardCharsets.US_ASCII));
                out.flush();
                return;
            }

            String mime = resolveLocalMediaMimeType(uri);
            if (mime == null || mime.trim().isEmpty()
                    || "application/octet-stream".equalsIgnoreCase(mime)) {
                mime = isPhoto ? "image/jpeg" : "application/octet-stream";
            }

            try (android.content.res.AssetFileDescriptor afd =
                         getContentResolver().openAssetFileDescriptor(uri, "r")) {
                if (afd == null) throw new java.io.IOException("تعذّر فتح الملف");

                long length = afd.getLength();
                // Some document providers report UNKNOWN_LENGTH from the descriptor even
                // when OpenableColumns exposes the real size. Recover it so Range requests
                // can return 206 instead of an unseekable chunked response.
                if (length < 0) length = queryLocalMediaSize(uri);
                long start = 0L;
                long end = length >= 0 ? length - 1 : -1L;
                boolean partial = false;

                if (rangeHeader != null && rangeHeader.startsWith("bytes=") && length > 0) {
                    String spec = rangeHeader.substring(6).trim();
                    int comma = spec.indexOf(',');
                    if (comma >= 0) spec = spec.substring(0, comma).trim(); // Serve the first requested range.
                    int dash = spec.indexOf('-');
                    try {
                        if (dash < 0) throw new NumberFormatException("invalid range");
                        String left = spec.substring(0, dash).trim();
                        String right = spec.substring(dash + 1).trim();
                        if (left.isEmpty()) {
                            long suffixLength = Long.parseLong(right);
                            if (suffixLength <= 0) throw new NumberFormatException("invalid suffix range");
                            start = Math.max(0L, length - suffixLength);
                            end = length - 1;
                        } else {
                            start = Long.parseLong(left);
                            end = right.isEmpty() ? length - 1 : Long.parseLong(right);
                        }
                        if (start < 0 || start >= length || end < start) throw new NumberFormatException("range out of bounds");
                        end = Math.min(end, length - 1);
                        partial = true;
                    } catch (Exception invalidRange) {
                        out.write(("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */"
                                + length + "\r\nConnection: close\r\nContent-Length: 0\r\n\r\n")
                                .getBytes(StandardCharsets.US_ASCII));
                        out.flush();
                        return;
                    }
                }

                long contentLength = length >= 0 ? (end - start + 1L) : -1L;
                String status = partial ? "206 Partial Content" : "200 OK";
                StringBuilder headers = new StringBuilder("HTTP/1.1 ").append(status).append("\r\n")
                        .append("Content-Type: ").append(mime).append("\r\n")
                        .append("Accept-Ranges: bytes\r\n")
                        .append("Cache-Control: no-store\r\n")
                        .append("Connection: close\r\n");
                if (partial && length >= 0) {
                    headers.append("Content-Range: bytes ").append(start).append('-').append(end)
                            .append('/').append(length).append("\r\n");
                }
                if (contentLength >= 0) {
                    headers.append("Content-Length: ").append(contentLength).append("\r\n");
                } else {
                    headers.append("Transfer-Encoding: chunked\r\n");
                }
                headers.append("\r\n");
                out.write(headers.toString().getBytes(StandardCharsets.US_ASCII));

                try (InputStream in = afd.createInputStream()) {
                    long toSkip = start;
                    while (toSkip > 0) {
                        long skipped = in.skip(toSkip);
                        if (skipped <= 0) {
                            if (in.read() == -1) throw new java.io.IOException("تعذّر الوصول إلى موضع الملف المطلوب");
                            skipped = 1;
                        }
                        toSkip -= skipped;
                    }

                    byte[] buffer = new byte[32 * 1024];
                    int n;
                    if (contentLength >= 0) {
                        long remaining = contentLength;
                        while (remaining > 0 && (n = in.read(buffer, 0, (int) Math.min(buffer.length, remaining))) != -1) {
                            out.write(buffer, 0, n);
                            remaining -= n;
                        }
                    } else {
                        while ((n = in.read(buffer)) != -1) {
                            out.write(Integer.toHexString(n).getBytes(StandardCharsets.US_ASCII));
                            out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
                            out.write(buffer, 0, n);
                            out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
                        }
                        out.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    }
                    out.flush();
                }
            }
        } catch (Exception e) {
            android.util.Log.w("AboEzzatShare", "Serving local media failed", e);
        }
    }

    private String findLocalIpv4() {
        // Prefer a private LAN IPv4 address on the Wi-Fi interface; avoid VPN/mobile
        // interfaces where possible so the receiver can actually reach this phone.
        String fallback = null;
        try {
            java.util.Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                String interfaceName = ni.getName() == null ? "" : ni.getName().toLowerCase(java.util.Locale.ROOT);
                boolean likelyWifi = interfaceName.contains("wlan") || interfaceName.contains("wifi")
                        || interfaceName.contains("swlan") || interfaceName.equals("ap0");
                // Avoid advertising VPN/tunnel or cellular addresses to the TV. Those
                // addresses can reach the internet but are commonly unreachable from LAN peers.
                boolean likelyTunnelOrCellular = interfaceName.startsWith("tun")
                        || interfaceName.startsWith("tap") || interfaceName.startsWith("wg")
                        || interfaceName.startsWith("ppp") || interfaceName.startsWith("rmnet")
                        || interfaceName.startsWith("ccmni") || interfaceName.startsWith("pdp")
                        || interfaceName.startsWith("clat") || interfaceName.startsWith("ipsec");
                java.util.Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (!(address instanceof Inet4Address) || address.isLoopbackAddress() || address.isLinkLocalAddress()) continue;
                    String ip = address.getHostAddress();
                    if (ip == null || ip.startsWith("10.0.2.")) continue;
                    boolean privateLan = ip.startsWith("192.168.") || ip.startsWith("10.")
                            || ip.matches("172\\.(1[6-9]|2[0-9]|3[0-1])\\..*");
                    if (privateLan && likelyWifi) return ip;
                    if (likelyTunnelOrCellular) continue;
                    if (privateLan && fallback == null) fallback = ip;
                    if (fallback == null) fallback = ip;
                }
            }
        } catch (Exception ignored) { }
        return fallback;
    }

    private void openLocalMediaPicker() {
        try {
            // Do not clear the current playlist before the user confirms a new selection.
            // Android may return RESULT_CANCELED; in that case the existing queue must survive.
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            // Show the Android document picker for supported media while allowing mixed multi-select.
            intent.setType("*/*");
            intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "audio/*", "image/*"});
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, PICK_LOCAL_MEDIA_REQUEST);
        } catch (Exception e) {
            Toast.makeText(this, "تعذّر فتح مستعرض الملفات", Toast.LENGTH_LONG).show();
        }
    }

    private String safeTransferName(String value) {
        String name = value == null ? "file" : value.trim();
        name = name.replace('/', '_').replace('\\\\', '_').replace(':', '_');
        if (name.isEmpty() || ".".equals(name) || "..".equals(name)) return "file";
        return name;
    }

    private java.util.ArrayList<com.aboezzat.share.transfer.TransferLanClient.SourceFile>
    collectTransferFolder(Uri treeUri) throws Exception {
        getContentResolver().takePersistableUriPermission(treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION);
        java.util.ArrayList<com.aboezzat.share.transfer.TransferLanClient.SourceFile> result =
                new java.util.ArrayList<>();
        java.util.ArrayDeque<String[]> pending = new java.util.ArrayDeque<>();
        java.util.HashSet<String> visitedDirectories = new java.util.HashSet<>();
        java.util.HashSet<String> usedPaths = new java.util.HashSet<>();
        String rootId = android.provider.DocumentsContract.getTreeDocumentId(treeUri);
        pending.add(new String[]{rootId, ""});
        while (!pending.isEmpty()) {
            String[] current = pending.removeFirst();
            String parentId = current[0];
            String parentPath = current[1];
            if (!visitedDirectories.add(parentId)) continue;
            Uri childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri, parentId);
            String[] projection = {
                    android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE
            };
            try (android.database.Cursor cursor = getContentResolver().query(
                    childrenUri, projection, null, null, null)) {
                if (cursor == null) throw new java.io.IOException("مزود الملفات لم يُرجع محتويات المجلد");
                int idColumn = cursor.getColumnIndexOrThrow(
                        android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                int nameColumn = cursor.getColumnIndexOrThrow(
                        android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME);
                int mimeColumn = cursor.getColumnIndexOrThrow(
                        android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE);
                while (cursor.moveToNext()) {
                    String documentId = cursor.getString(idColumn);
                    String name = safeTransferName(cursor.getString(nameColumn));
                    String relativePath = parentPath.isEmpty() ? name : parentPath + "/" + name;
                    String mime = cursor.getString(mimeColumn);
                    if (android.provider.DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        if (visitedDirectories.size() + pending.size() >=
                                com.aboezzat.share.transfer.TransferManifest.MAX_ENTRIES) {
                            throw new java.io.IOException("المجلد يحتوي على عناصر أكثر من الحد المسموح");
                        }
                        pending.addLast(new String[]{documentId, relativePath});
                    } else {
                        if (result.size() >= com.aboezzat.share.transfer.TransferManifest.MAX_ENTRIES) {
                            throw new java.io.IOException("عدد الملفات يتجاوز الحد المسموح");
                        }
                        if (!usedPaths.add(relativePath)) {
                            throw new java.io.IOException("يوجد اسمان متكرران داخل المجلد: " + relativePath);
                        }
                        Uri fileUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(
                                treeUri, documentId);
                        result.add(new com.aboezzat.share.transfer.TransferLanClient.SourceFile(
                                fileUri, relativePath));
                    }
                }
            }
        }
        return result;
    }

    private String getDisplayName(Uri uri) {
        String name = uri.getLastPathSegment();
        try (android.database.Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (index >= 0) name = cursor.getString(index);
            }
        } catch (Exception ignored) { }
        return name == null ? "ملف وسائط" : name;
    }

    private void playAdjacentLocalMedia(int direction) {
        if (localMediaQueue.isEmpty()) {
            Toast.makeText(this, "قائمة التشغيل فارغة؛ اختار ملفات من الهاتف أولاً", Toast.LENGTH_SHORT).show();
            openLocalMediaPicker();
            return;
        }
        int nextIndex = currentLocalMediaIndex + (direction < 0 ? -1 : 1);
        if (nextIndex < 0 || nextIndex >= localMediaQueue.size()) {
            Toast.makeText(this, direction < 0 ? "أنت عند أول عنصر في القائمة" : "وصلت إلى آخر عنصر في القائمة", Toast.LENGTH_SHORT).show();
            return;
        }
        currentLocalMediaIndex = nextIndex;
        prefs.edit().putInt("local_media_index", currentLocalMediaIndex).apply();
        playSelectedLocalMedia();
        if ("media".equals(currentPage)) showMedia();
    }

    private void playSelectedLocalMedia() {
        if (localMediaQueue.isEmpty()) return;
        if (receiverIp == null || receiverIp.trim().isEmpty()) {
            receiverSettings();
            Toast.makeText(this, "اضبط عنوان IP للريسيفر أولاً", Toast.LENGTH_LONG).show();
            return;
        }
        currentLocalMediaIndex = Math.max(0, Math.min(currentLocalMediaIndex, localMediaQueue.size()-1));
        prefs.edit().putInt("local_media_index", currentLocalMediaIndex).apply();
        selectedMediaUri = localMediaQueue.get(currentLocalMediaIndex);
        final Uri mediaToPlay = selectedMediaUri;
        final String mediaName = getDisplayName(mediaToPlay);
        final String mediaSessionId = java.util.UUID.randomUUID().toString();
        // Keep a bounded set of sessions for seek/range requests from the receiver.
        if (localMediaSessions.size() >= 20) localMediaSessions.clear();
        localMediaSessions.put(mediaSessionId, mediaToPlay);
        try {
            ensureLocalMediaServer();
            String phoneIp = findLocalIpv4();
            if (phoneIp == null) {
                Toast.makeText(this, "اتأكد إن الموبايل والتلفزيون على نفس شبكة الواي فاي", Toast.LENGTH_LONG).show();
                return;
            }
            String mediaType = resolveLocalMediaMimeType(mediaToPlay);
            boolean imageMedia = mediaType != null
                    && mediaType.toLowerCase(Locale.ROOT).startsWith("image/");
            String url = "http://" + phoneIp + ":8082/media?id=" + mediaSessionId
                    + (imageMedia ? "&media_type=" + Uri.encode(mediaType) : "");
            CastingManager.send(receiverIp.trim(), url, (success, message) -> runOnUiThread(() -> {
                receiverConnected = success;
                refreshConnectionLabel();
                Toast.makeText(this, success ? "تم إرسال " + mediaName + " للريسيفر" : (message + "\nالجهاز المحدد محفوظ؛ لو عايز تبحث عن جهاز آخر افتح «جهاز الاستقبال» بنفسك."), Toast.LENGTH_LONG).show();
                // Do not silently switch to another Receiver after a transient send failure.
                // The user explicitly controls when a new discovery scan is requested.
            }));
        } catch (Exception e) {
            Toast.makeText(this, "تعذّر تجهيز الملف: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String resolveLocalMediaMimeType(Uri uri) {
        String mime = null;
        try { mime = getContentResolver().getType(uri); } catch (Exception ignored) { }
        if (mime != null && !mime.trim().isEmpty()
                && !"application/octet-stream".equalsIgnoreCase(mime)) return mime;
        String name = getDisplayName(uri);
        if (name != null) {
            int dot = name.lastIndexOf('.');
            if (dot >= 0 && dot < name.length() - 1) {
                String extension = name.substring(dot + 1).toLowerCase(Locale.ROOT);
                String guessed = android.webkit.MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(extension);
                if (guessed != null && !guessed.isEmpty()) return guessed;
            }
        }
        return mime;
    }

    private void ensureLocalMediaServer() throws java.io.IOException {
        if (localMediaServer != null && !localMediaServer.isClosed()) return;
        localMediaServer = new ServerSocket(8082, 8, InetAddress.getByName("0.0.0.0"));
        localMediaServerRunning = true;
        new Thread(() -> {
            while (localMediaServerRunning && localMediaServer != null && !localMediaServer.isClosed()) {
                try {
                    Socket client = localMediaServer.accept();
                    new Thread(() -> serveLocalImage(client), "LocalMediaClient").start();
                } catch (Exception e) {
                    if (localMediaServerRunning) android.util.Log.w("AboEzzatShare", "Local media server", e);
                }
            }
        }, "LocalMediaServer").start();
    }

    private void restoreSavedMediaQueues() {
        restoreUriQueue("local_media_queue", localMediaQueue);
        restoreUriQueue("slideshow_queue", slideshowQueue);
        currentLocalMediaIndex = Math.max(0, Math.min(prefs.getInt("local_media_index", 0), Math.max(0, localMediaQueue.size() - 1)));
        currentSlideIndex = Math.max(0, Math.min(prefs.getInt("slideshow_index", 0), Math.max(0, slideshowQueue.size() - 1)));
        if (!slideshowQueue.isEmpty()) selectedImageUri = slideshowQueue.get(currentSlideIndex);
    }

    private void restoreUriQueue(String key, java.util.ArrayList<Uri> target) {
        target.clear();
        try {
            JSONArray saved = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < saved.length(); i++) {
                String value = saved.optString(i, "");
                if (value.isEmpty()) continue;
                Uri uri = Uri.parse(value);
                try (InputStream stream = getContentResolver().openInputStream(uri)) {
                    if (stream != null) target.add(uri);
                } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
    }

    private void saveUriQueue(String key, java.util.ArrayList<Uri> queue) {
        JSONArray saved = new JSONArray();
        for (Uri uri : queue) if (uri != null) saved.put(uri.toString());
        prefs.edit().putString(key, saved.toString()).apply();
    }

    private void showLocalPlaylist() {
        if (localMediaQueue.isEmpty()) {
            Toast.makeText(this, "قائمة التشغيل فارغة؛ اختار ملفات من الهاتف أولاً", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] names = new String[localMediaQueue.size()];
        for (int i=0; i<names.length; i++) names[i] = (i == currentLocalMediaIndex ? "▶ " : "") + (i+1) + ". " + getDisplayName(localMediaQueue.get(i));
        new AlertDialog.Builder(this).setTitle("قائمة التشغيل ("+names.length+")")
            .setItems(names, (d, which) -> {
                currentLocalMediaIndex = which;
                playSelectedLocalMedia();
                showMedia();
            })
            .setNeutralButton("مسح القائمة", (d, which) -> new AlertDialog.Builder(this)
                .setTitle("مسح قائمة التشغيل؟")
                .setMessage("سيتم حذف الملفات من قائمة التطبيق فقط، ولن تُحذف الملفات الأصلية من الهاتف.")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("مسح", (confirm, selected) -> {
                    localMediaQueue.clear();
                    currentLocalMediaIndex = 0;
                    selectedMediaUri = null;
                    prefs.edit().remove("local_media_queue").putInt("local_media_index", 0).apply();
                    showMedia();
                    Toast.makeText(this, "تم مسح قائمة التشغيل", Toast.LENGTH_SHORT).show();
                }).show())
            .setNegativeButton("إغلاق", null).show();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == CREATE_BACKUP_REQUEST) { if (resultCode == RESULT_OK && data != null && data.getData() != null) exportBackup(data.getData()); return; }
        if (requestCode == RESTORE_BACKUP_REQUEST) { if (resultCode == RESULT_OK && data != null && data.getData() != null) importBackup(data.getData()); return; }
        if (requestCode == PICK_BROWSER_FILE_REQUEST) {
            if (browserFileCallback != null) {
                Uri[] results = null;
                if (resultCode == RESULT_OK && data != null) {
                    if (data.getClipData() != null) {
                        android.content.ClipData clips = data.getClipData();
                        results = new Uri[clips.getItemCount()];
                        for (int i = 0; i < clips.getItemCount(); i++) results[i] = clips.getItemAt(i).getUri();
                    } else if (data.getData() != null) {
                        results = new Uri[]{data.getData()};
                    }
                }
                browserFileCallback.onReceiveValue(results);
                browserFileCallback = null;
            }
            return;
        }
        if (requestCode == PICK_TRANSFER_FILES_REQUEST || requestCode == PICK_TRANSFER_FOLDER_REQUEST) {
            if (resultCode != RESULT_OK || data == null) return;
            if (requestCode == PICK_TRANSFER_FOLDER_REQUEST && data.getData() == null) return;
            java.util.ArrayList<com.aboezzat.share.transfer.TransferLanClient.SourceFile> sources;
            try {
                if (requestCode == PICK_TRANSFER_FOLDER_REQUEST) {
                    sources = collectTransferFolder(data.getData());
                } else {
                    java.util.LinkedHashSet<Uri> chosen = new java.util.LinkedHashSet<>();
                    if (data.getClipData() != null) {
                        android.content.ClipData clips = data.getClipData();
                        for (int i = 0; i < clips.getItemCount(); i++) {
                            Uri uri = clips.getItemAt(i) == null ? null : clips.getItemAt(i).getUri();
                            if (uri != null) chosen.add(uri);
                        }
                    } else if (data.getData() != null) {
                        chosen.add(data.getData());
                    }
                    if (chosen.isEmpty()) {
                        Toast.makeText(this, "لم يتم اختيار ملفات", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    sources = new java.util.ArrayList<>();
                    java.util.HashMap<String, Integer> usedNames = new java.util.HashMap<>();
                    for (Uri uri : chosen) {
                        try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                        catch (Exception ignored) { }
                        String name = safeTransferName(getDisplayName(uri));
                        Integer count = usedNames.get(name);
                        int number = count == null ? 1 : count + 1;
                        usedNames.put(name, number);
                        if (number > 1) {
                            int dot = name.lastIndexOf('.');
                            name = dot > 0 ? name.substring(0, dot) + "_" + number + name.substring(dot)
                                    : name + "_" + number;
                        }
                        sources.add(new com.aboezzat.share.transfer.TransferLanClient.SourceFile(uri, name));
                    }
                }
            } catch (Exception error) {
                Toast.makeText(this, "تعذر قراءة المجلد: " + error.getMessage(), Toast.LENGTH_LONG).show();
                return;
            }
            if (sources.isEmpty()) {
                Toast.makeText(this, "المجلد لا يحتوي على ملفات قابلة للإرسال", Toast.LENGTH_LONG).show();
                return;
            }
            if (activeTransferClient != null) activeTransferClient.cancel();
            activeTransferClient = new com.aboezzat.share.transfer.TransferLanClient();
            if (transferStatusView != null) transferStatusView.setText("جارٍ تجهيز " + sources.size() + " ملف...");
            if (transferProgressBar != null) transferProgressBar.setProgress(0);
            activeTransferClient.send(getApplicationContext(), pendingTransferInvite, sources,
                    "AboAdam Share", new com.aboezzat.share.transfer.TransferLanClient.Listener() {
                @Override public void onProgress(String path, long fileBytes, long fileSize,
                                                 long totalSentBytes, long totalBytes) {
                    runOnUiThread(() -> {
                        if (transferStatusView != null) transferStatusView.setText(
                                "جارٍ إرسال: " + path + "\n" + fileBytes + " / " + fileSize
                                        + " بايت\nالإجمالي: " + totalSentBytes + " / " + totalBytes);
                        if (transferProgressBar != null) {
                            int progress = totalBytes <= 0 ? 0
                                    : (int) Math.min(1000L, (totalSentBytes * 1000L) / totalBytes);
                            transferProgressBar.setProgress(progress);
                        }
                    });
                }
                @Override public void onComplete(int fileCount, long totalBytes) {
                    runOnUiThread(() -> {
                        if (transferStatusView != null) transferStatusView.setText(
                                "اكتمل إرسال " + fileCount + " ملف (" + totalBytes + " بايت)");
                        if (transferProgressBar != null) transferProgressBar.setProgress(1000);
                        Toast.makeText(MainActivity.this, "تم إرسال الملفات بنجاح", Toast.LENGTH_LONG).show();
                    });
                }
                @Override public void onError(String message) {
                    runOnUiThread(() -> {
                        if (transferStatusView != null) transferStatusView.setText(message);
                        if (transferProgressBar != null) transferProgressBar.setProgress(0);
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                    });
                }
            });
            return;
        }
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == PICK_LOCAL_MEDIA_REQUEST) {
            // Build the replacement selection first. Some document providers can return
            // RESULT_OK with empty/null ClipData items; never erase a working playlist then.
            java.util.LinkedHashSet<Uri> selectedUris = new java.util.LinkedHashSet<>();
            if (data.getClipData() != null) {
                android.content.ClipData clips = data.getClipData();
                for (int i = 0; i < clips.getItemCount(); i++) {
                    Uri uri = clips.getItemAt(i) == null ? null : clips.getItemAt(i).getUri();
                    if (uri != null) selectedUris.add(uri);
                }
            } else if (data.getData() != null) {
                selectedUris.add(data.getData());
            }
            if (selectedUris.isEmpty()) {
                Toast.makeText(this, "لم يتم اختيار ملفات؛ قائمة التشغيل الحالية كما هي", Toast.LENGTH_SHORT).show();
                return;
            }

            for (Uri uri : selectedUris) {
                try {
                    getContentResolver().takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) {
                    // ACTION_OPEN_DOCUMENT providers may grant temporary-only access.
                }
            }
            localMediaQueue.clear();
            localMediaQueue.addAll(selectedUris);
            slideshowQueue.clear();
            selectedImageUri = null;
            saveUriQueue("slideshow_queue", slideshowQueue);
            currentLocalMediaIndex = 0;
            saveUriQueue("local_media_queue", localMediaQueue);
            prefs.edit().putInt("local_media_index", 0).apply();
            showMedia();
            Toast.makeText(this, "تمت إضافة " + localMediaQueue.size() + " ملف إلى قائمة التشغيل", Toast.LENGTH_SHORT).show();
        } else if (requestCode == PICK_IMAGE_REQUEST) {
            slideshowQueue.clear();
            localMediaQueue.clear();
            selectedMediaUri = null;
            prefs.edit().putString("local_media_queue", "[]").putInt("local_media_index", 0).apply();
            if (data.getClipData() != null) {
                android.content.ClipData clips = data.getClipData();
                for (int i=0; i<clips.getItemCount(); i++) {
                    Uri uri = clips.getItemAt(i).getUri();
                    if (uri != null) {
                        slideshowQueue.add(uri);
                        try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                        catch (Exception ignored) { /* Some providers grant temporary-only access. */ }
                    }
                }
            } else if (data.getData() != null) {
                Uri uri = data.getData();
                slideshowQueue.add(uri);
                try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                catch (Exception ignored) { /* Some providers grant temporary-only access. */ }
            }
            saveUriQueue("slideshow_queue", slideshowQueue);
            if (!slideshowQueue.isEmpty()) {
                currentSlideIndex = 0;
                prefs.edit().putInt("slideshow_index", 0).apply();
                selectedImageUri = slideshowQueue.get(0);
                showPhoneGallery();
                if (slideshowQueue.size() > 1) Toast.makeText(this, "تم اختيار " + slideshowQueue.size() + " صور. تقدر تبدأ عرض الشرائح تلقائيًا من نفس الصفحة.", Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override public void onBackPressed(){
        if (fullscreenVideoView != null) { exitVideoFullscreen(); return; }
        if("browser".equals(currentPage)&&web!=null&&web.canGoBack()){web.goBack();return;}
        if(!"home".equals(currentPage)){showHome();return;}
        super.onBackPressed();
    }

    @Override protected void onPause() {
        if (transferEventsRegistered) {
            try { unregisterReceiver(transferEventsReceiver); } catch (Exception ignored) { }
            transferEventsRegistered = false;
        }
        // Pause visual interaction for each tab, but do NOT call WebView.pauseTimers().
        // pauseTimers() is process-wide for WebViews and can freeze unrelated WebViews
        // or leave background/return transitions in a bad state. Android may reclaim a
        // renderer under memory pressure; onRenderProcessGone handles that separately.
        for (WebView tab : new ArrayList<>(browserTabs)) {
            try { tab.onPause(); } catch (Exception ignored) { }
        }
        if ("browser".equals(currentPage) && web != null) {
            try {
                String url = web.getUrl();
                if (BrowserEngine.isWebUrl(url)) {
                    prefs.edit().putString("last_browser_url", url).apply();
                }
            } catch (Exception ignored) { }
        }
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!transferEventsRegistered) {
            IntentFilter filter = new IntentFilter(com.aboezzat.share.transfer.TransferForegroundService.ACTION_EVENT);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(transferEventsReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(transferEventsReceiver, filter);
            transferEventsRegistered = true;
        }
        for (WebView tab : new ArrayList<>(browserTabs)) {
            try { tab.onResume(); } catch (Exception ignored) { }
        }
        // Do not reload the current page on every resume: preserve the live session and
        // avoid restarting media/login flows unless Android actually killed the renderer.
        prefs.edit().putBoolean("browser_was_active", false).apply();
    }

    @Override protected void onStop() {
        if ("browser".equals(currentPage) && web != null) {
            try {
                String url = web.getUrl();
                if (BrowserEngine.isWebUrl(url)) {
                    prefs.edit()
                            .putString("last_browser_url", url)
                            .putBoolean("browser_was_active", true)
                            .apply();
                }
            } catch (Exception ignored) { }
        } else {
            prefs.edit().putBoolean("browser_was_active", false).apply();
        }
        super.onStop();
    }

    @Override protected void onDestroy(){
        if (activeTransferClient != null) {
            activeTransferClient.cancel();
            activeTransferClient = null;
        }
        // Invalidate pending authenticated WebView URL-resolution retries before
        // destroying tabs so late JavaScript callbacks cannot act on stale pages.
        authenticatedResolveGeneration++;
        pendingVoiceTarget = null;
        releaseNativeSpeechRecognizer();
        receiverMonitorHandler.removeCallbacks(receiverMonitorRunnable);
        sharedCaptureGeneration++;
        destroySharedCaptureWebView();
        slideshowRunning = false;
        slideshowHandler.removeCallbacks(slideshowRunnable);
        if (browserFileCallback != null) { browserFileCallback.onReceiveValue(null); browserFileCallback = null; }
        if (!browserTabs.isEmpty()) {
            for (WebView tab : new ArrayList<>(browserTabs)) {
                try { tab.stopLoading(); tab.destroy(); } catch (Exception ignored) { }
            }
            browserTabs.clear();
            browserTabTitles.clear();
            web = null;
        } else if(web!=null) {
            web.stopLoading();
            web.destroy();
            web=null;
        }
        localMediaServerRunning = false;
        try { if (localMediaServer != null) localMediaServer.close(); } catch (Exception ignored) { }
        super.onDestroy();
    }
}