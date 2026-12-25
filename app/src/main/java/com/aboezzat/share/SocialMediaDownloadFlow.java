package com.aboezzat.share;

import android.app.Activity;
import android.app.Dialog;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.VideoView;
import android.widget.MediaController;
import android.widget.TextView;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.dash.DashMediaSource;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Reuses the proven Receiver/Cast extraction paths for links shared into AboAdam Share. */
final class SocialMediaDownloadFlow {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORKER = Executors.newFixedThreadPool(2);
    private static final Map<AlertDialog, TextView> EXTRACTION_COUNTERS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final Map<AlertDialog, TextView> EXTRACTION_STAGES =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final Map<AlertDialog, TextView> EXTRACTION_ENGINES =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final Map<AlertDialog, View> EXTRACTION_ROOTS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final Map<AlertDialog, TextView> EXTRACTION_CHIPS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final Map<String, ArrayList<Option>> PENDING_OPTIONS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, ArrayList<YoutubeDirectExtractor.QualityOption>> PENDING_CAPTURED_AUDIO =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, ArrayList<YoutubeDirectExtractor.QualityOption>> PENDING_AUDIO_OPTIONS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Set<String> AUDIO_EXTRACTION_ACTIVE =
            java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final Map<String, Map<String, Map<String, String>>> PENDING_AUDIO_HEADERS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, List<ExtractionResult.Subtitle>> PENDING_SUBTITLES =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, ExtractionResult> PENDING_METADATA =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static final class Option {
        final String label, video, audio, title;
        final Map<String, String> headers;
        final String sourceDetails;
        String sourceEngine;
        Option(String label, String video, String audio, String title) {
            this(label, video, audio, title, null, "");
        }
        Option(String label, String video, String audio, String title, Map<String, String> headers) {
            this(label, video, audio, title, headers, "");
        }
        Option(String label, String video, String audio, String title,
               Map<String, String> headers, String sourceDetails) {
            this.label = label; this.video = video; this.audio = audio; this.title = title;
            this.headers = headers == null ? null : new LinkedHashMap<>(headers);
            this.sourceDetails = sourceDetails == null ? "" : sourceDetails;
        }
    }

    private SocialMediaDownloadFlow() {}

    static String findUrl(CharSequence shared) {
        if (shared == null) return null;
        String value = shared.toString();
        if (value.length() > 8192) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?i)(https?://[^\\s<>\\\"']+|www\\.[^\\s<>\\\"']+)").matcher(value);
        if (!matcher.find()) return null;
        String url = matcher.group(1).replaceAll("[),.؛،]+$", "");
        if (url.regionMatches(true, 0, "www.", 0, 4)) url = "https://" + url;
        try {
            Uri uri = Uri.parse(url);
            String scheme = uri.getScheme();
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    ? url : null;
        } catch (Exception ignored) { return null; }
    }

    private static boolean isTikTokPage(String url) {
        try {
            String host = Uri.parse(url).getHost();
            return host != null && (host.equalsIgnoreCase("tiktok.com")
                    || host.toLowerCase(Locale.ROOT).endsWith(".tiktok.com"));
        } catch (Exception ignored) { return false; }
    }

    private static boolean isThreadsPage(String url) {
        try {
            String host = Uri.parse(url).getHost();
            return host != null && (host.equalsIgnoreCase("threads.com")
                    || host.toLowerCase(Locale.ROOT).endsWith(".threads.com")
                    || host.equalsIgnoreCase("threads.net")
                    || host.toLowerCase(Locale.ROOT).endsWith(".threads.net"));
        } catch (Exception ignored) { return false; }
    }

    static boolean isSupportedPage(String url) {
        if (url == null) return false;
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("youtube.com") || host.endsWith(".youtube.com")
                    || host.equals("youtu.be") || host.equals("youtube-nocookie.com")
                    || host.equals("facebook.com") || host.endsWith(".facebook.com")
                    || host.equals("fb.watch") || host.endsWith(".fb.watch")
                    || host.equals("instagram.com") || host.endsWith(".instagram.com")
                    || host.equals("tiktok.com") || host.endsWith(".tiktok.com")
                    || host.equals("x.com") || host.endsWith(".x.com")
                    || host.equals("twitter.com") || host.endsWith(".twitter.com")
                    || host.equals("threads.net") || host.endsWith(".threads.net")
                    || host.equals("threads.com") || host.endsWith(".threads.com")
                    || host.equals("vimeo.com") || host.endsWith(".vimeo.com")
                    || host.equals("dailymotion.com") || host.endsWith(".dailymotion.com")
                    || host.equals("dai.ly")
                    || host.equals("reddit.com") || host.endsWith(".reddit.com")
                    || host.equals("redd.it")
                    || host.equals("twitch.tv") || host.endsWith(".twitch.tv")
                    || host.equals("pinterest.com") || host.endsWith(".pinterest.com")
                    || host.equals("pin.it")
                    || host.equals("snapchat.com") || host.endsWith(".snapchat.com")
                    || host.equals("soundcloud.com") || host.endsWith(".soundcloud.com");
        } catch (Exception ignored) { return false; }
    }

    static final class FormatChoice {
        final int index;
        final String details;
        FormatChoice(int index, String details) {
            this.index = index;
            this.details = details == null ? "جودة متاحة" : details;
        }
    }

    interface PreviewListener {
        void onPreviewReady(String title, String thumbnailUrl, String mediaUrl, String audioUrl, Map<String, String> headers);
        void onOptionsReady(List<FormatChoice> choices, boolean audioAvailable);
    }

    static void start(Activity activity, String pageUrl) {
        start(activity, pageUrl, null);
    }

    static void startAudioOnly(Activity activity, String pageUrl) {
        if (activity == null || activity.isFinishing() || !isSupportedPage(pageUrl)) {
            if (activity != null)
                Toast.makeText(activity, "رابط المنصة غير مدعوم", Toast.LENGTH_LONG).show();
            return;
        }
        startAudioExtraction(activity, pageUrl, java.util.Collections.emptyList(), true);
    }

    static void preloadAudio(Activity activity, String pageUrl) {
        if (activity == null || activity.isFinishing() || !isSupportedPage(pageUrl)) return;
        ArrayList<YoutubeDirectExtractor.QualityOption> cached = PENDING_AUDIO_OPTIONS.get(pageUrl);
        if (cached != null && !cached.isEmpty()) return;
        if (!AUDIO_EXTRACTION_ACTIVE.add(pageUrl)) return;
        startAudioExtraction(activity, pageUrl, java.util.Collections.emptyList(), false);
    }

    static void downloadOption(Activity activity, String referer, int index) {
        if (activity == null || activity.isFinishing() || referer == null) return;
        ArrayList<Option> options = PENDING_OPTIONS.get(referer);
        if (options == null) return;
        final Option selected;
        synchronized (options) {
            if (index < 0 || index >= options.size()) return;
            selected = options.get(index);
        }
        // TikTok's CDN rejects a bare/stale URL even when the page is public.
        // Re-open the page in its browser session and download the newly captured
        // media URL with the exact request headers captured from that session.
        if (isTikTokPage(referer)) {
            Toast.makeText(activity, "جاري تحديث جلسة TikTok قبل التنزيل…", Toast.LENGTH_SHORT).show();
            TikTokBrowserCapture.show(activity, referer, new TikTokBrowserCapture.Callback() {
                @Override public void onProgress(int attempt, int total, String label) {
                    DownloadDiagnostics.recordExtraction(activity, referer, label);
                }
                @Override public void onCaptured(List<String> urls, List<Map<String, String>> headersList) {
                    if (activity.isFinishing() || urls == null || urls.isEmpty()) return;
                    int chosenIndex = 0;
                    int wantedHeight = qualityRank(selected.label);
                    int bestDistance = Integer.MAX_VALUE;
                    for (int i = 0; i < urls.size(); i++) {
                        String inferred = inferCapturedQuality(urls.get(i), i, urls.size());
                        int rank = qualityRank(inferred);
                        int distance = wantedHeight > 0 && rank > 0
                                ? Math.abs(wantedHeight - rank) : i;
                        if (distance < bestDistance) {
                            bestDistance = distance;
                            chosenIndex = i;
                        }
                    }
                    String freshUrl = urls.get(chosenIndex);
                    Map<String, String> freshHeaders = headersList != null && chosenIndex < headersList.size()
                            ? headersList.get(chosenIndex) : java.util.Collections.emptyMap();
                    DownloadDiagnostics.recordExtraction(activity, referer,
                            "تم استبدال رابط TikTok القديم برابط جلسة جديد قبل بدء التنزيل.");
                    downloadVideo(activity, referer, new Option(selected.label, freshUrl, null,
                            selected.title, freshHeaders, "رابط جلسة TikTok محدّث"));
                }
                @Override public void onFailed(String reason) {
                    DownloadDiagnostics.recordExtraction(activity, referer,
                            "فشل تحديث جلسة TikTok قبل التنزيل: " + reason);
                    MAIN.post(() -> {
                        if (!activity.isFinishing())
                            Toast.makeText(activity, "تعذّر تحديث رابط TikTok. أعد مشاركة رابط الصفحة وحاول مجددًا.",
                                    Toast.LENGTH_LONG).show();
                    });
                }
            });
            return;
        }
        // CDN media URLs are frequently short-lived. Refresh the selected quality
        // at the moment the user taps it so an expired URL does not become HTTP 403.
        Toast.makeText(activity, "جاري تحديث رابط الجودة قبل التنزيل…", Toast.LENGTH_SHORT).show();
        WORKER.execute(() -> YtDlpPackageEngine.extract(activity.getApplicationContext(), referer,
                new YtDlpPackageEngine.Callback() {
            private final java.util.concurrent.atomic.AtomicBoolean delivered =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            private void finish(Option option, ExtractionResult metadata) {
                if (!delivered.compareAndSet(false, true)) return;
                MAIN.post(() -> {
                    if (activity.isFinishing()) return;
                    if (metadata != null) PENDING_METADATA.put(referer, metadata);
                    Option chosen = option == null ? selected : option;
                    String name = resolveOutputTemplate("", chosen,
                            metadata == null ? PENDING_METADATA.get(referer) : metadata);
                    downloadVideo(activity, referer, chosen, name);
                });
            }
            @Override public void onProgress(String stage) { }
            @Override public void onSuccess(ExtractionResult result) {
                Option refreshed = null;
                if (result != null && result.formats != null) {
                    int wantedHeight = 0;
                    java.util.regex.Matcher wanted = java.util.regex.Pattern
                            .compile("(?i)(\\d{3,4})p").matcher(selected.label == null ? "" : selected.label);
                    if (wanted.find()) try { wantedHeight = Integer.parseInt(wanted.group(1)); }
                    catch (Exception ignored) { }
                    int bestDistance = Integer.MAX_VALUE;
                    for (ExtractionResult.Format format : result.formats) {
                        if (format == null || format.audioOnly || format.url == null
                                || !format.url.startsWith("http")) continue;
                        int distance = wantedHeight > 0 && format.height > 0
                                ? Math.abs(format.height - wantedHeight)
                                : (format.height > 0 ? 0 : Integer.MAX_VALUE - 1);
                        if (wantedHeight == 0 && format.height == 0) distance = 0;
                        if (distance < bestDistance) {
                            bestDistance = distance;
                            refreshed = new Option(format.label, format.url,
                                    format.audioUrl == null || format.audioUrl.isEmpty() ? null : format.audioUrl,
                                    result.title, format.headers, "رابط محدّث من yt-dlp");
                        }
                        if (wantedHeight > 0 && format.height == wantedHeight) break;
                    }
                }
                finish(refreshed, result);
            }
            @Override public void onPlaylist(String title, List<YtDlpPackageEngine.PlaylistEntry> entries,
                    boolean limited) { finish(null, null); }
            @Override public void onFailure(String reason) { finish(null, null); }
        }));
    }

    static void start(Activity activity, String pageUrl, PreviewListener previewListener) {
        if (activity == null || activity.isFinishing()) return;
        if (!isSupportedPage(pageUrl)) {
            Toast.makeText(activity, "رابط المنصة غير مدعوم", Toast.LENGTH_LONG).show();
            return;
        }
        DownloadDiagnostics.beginExtraction(activity, pageUrl);
        PENDING_OPTIONS.remove(pageUrl);
        PENDING_CAPTURED_AUDIO.remove(pageUrl);
        PENDING_AUDIO_HEADERS.remove(pageUrl);
        PENDING_SUBTITLES.remove(pageUrl);
        PENDING_METADATA.remove(pageUrl);
        // TikTok CDN URLs need the browser session's request headers. Use the
        // dedicated WebView capture for both preview and quality results instead
        // of exposing a bare FastMediaExtractor URL that commonly returns HTTP 403.
        PreviewListener combinedListener = previewListener;
        if (previewListener != null && !isTikTokPage(pageUrl)) {
            final java.util.concurrent.atomic.AtomicBoolean previewDelivered =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            combinedListener = new PreviewListener() {
                private final java.util.Set<String> deliveredPreviewKeys =
                        java.util.concurrent.ConcurrentHashMap.newKeySet();
                @Override public void onPreviewReady(String title, String thumbnailUrl,
                        String mediaUrl, String audioUrl, Map<String, String> headers) {
                    if (mediaUrl == null || mediaUrl.trim().isEmpty()) return;
                    String key = mediaUrl + "|" + (audioUrl == null ? "" : audioUrl);
                    if (!deliveredPreviewKeys.add(key)) return;
                    previewListener.onPreviewReady(title, thumbnailUrl, mediaUrl, audioUrl, headers);
                }
                @Override public void onOptionsReady(List<FormatChoice> choices, boolean audioAvailable) {
                    previewListener.onOptionsReady(choices, audioAvailable);
                }
            };
            final PreviewListener fastListener = combinedListener;
            FastMediaExtractor.extractDirectMedia(pageUrl, new FastMediaExtractor.ExtractorCallback() {
                @Override public void onSuccess(String videoUrl, String audioUrl, String platform) {
                    if (activity.isFinishing() || videoUrl == null || videoUrl.trim().isEmpty()) return;
                    java.util.LinkedHashMap<String, String> headers = new java.util.LinkedHashMap<>();
                    headers.put("Referer", pageUrl);
                    headers.put("Accept-Language", "ar,en-US;q=0.9,en;q=0.8");
                    MAIN.post(() -> {
                        if (!activity.isFinishing()) fastListener.onPreviewReady(
                                "", "", videoUrl, audioUrl, headers);
                    });
                }
                @Override public void onError(String reason) {
                    DownloadDiagnostics.recordExtraction(activity, pageUrl,
                            "محرك المعاينة السريع لم يجد رابط تشغيل مستقلًا؛ سيستخدم أول رابط من محركات الاستخراج.");
                }
            });
        }
        if (isTikTokPage(pageUrl)) {
            startTikTokBrowserCapture(activity, pageUrl, combinedListener);
            return;
        }
        // Download extraction continues independently and still collects all qualities.
        startUniversalBrowserCapture(activity, pageUrl, combinedListener);
    }

    // Extraction overlay with live phase, attempt counter and active extractor.
    private static AlertDialog showExtractionLoading(Activity activity) {
        final int bg = Color.rgb(17, 24, 39);
        final int panel = Color.rgb(28, 39, 58);
        final int accent = Color.rgb(91, 190, 220);
        final int muted = Color.rgb(166, 181, 199);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(activity, 24), dp(activity, 25), dp(activity, 24), dp(activity, 22));
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(bg);
        surface.setCornerRadius(dp(activity, 24));
        root.setBackground(surface);

        TextView brand = new TextView(activity);
        brand.setText("ABOADAM  •  SHARE");
        brand.setTextColor(accent);
        brand.setTextSize(11);
        brand.setLetterSpacing(0.12f);
        brand.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(brand, centeredParams());

        TextView title = new TextView(activity);
        title.setText("جاري استخراج الوسائط");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = centeredParams();
        titleParams.topMargin = dp(activity, 11);
        root.addView(title, titleParams);

        TextView subtitle = new TextView(activity);
        subtitle.setText("نفحص الصفحة ونبحث عن روابط الفيديو والصوت والجودات المتاحة");
        subtitle.setTextColor(muted);
        subtitle.setTextSize(13);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setLineSpacing(dp(activity, 3), 1f);
        LinearLayout.LayoutParams subParams = centeredParams();
        subParams.topMargin = dp(activity, 7);
        root.addView(subtitle, subParams);

        FrameLayout spinnerHolder = new FrameLayout(activity);
        LinearLayout.LayoutParams spinnerParams = new LinearLayout.LayoutParams(dp(activity, 64), dp(activity, 64));
        spinnerParams.gravity = Gravity.CENTER_HORIZONTAL;
        spinnerParams.topMargin = dp(activity, 22);
        ProgressBar spinner = new ProgressBar(activity);
        spinner.setIndeterminate(true);
        spinnerHolder.addView(spinner, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        root.addView(spinnerHolder, spinnerParams);

        LinearLayout status = new LinearLayout(activity);
        status.setOrientation(LinearLayout.HORIZONTAL);
        status.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setPadding(dp(activity, 16), dp(activity, 13), dp(activity, 16), dp(activity, 13));
        GradientDrawable statusBg = new GradientDrawable();
        statusBg.setColor(panel);
        statusBg.setCornerRadius(dp(activity, 14));
        status.setBackground(statusBg);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = dp(activity, 20);
        root.addView(status, statusParams);

        TextView attemptCounter = new TextView(activity);
        attemptCounter.setText("1");
        attemptCounter.setTextColor(accent);
        attemptCounter.setTextSize(22);
        attemptCounter.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        TextView engine = new TextView(activity);
        engine.setText("WebView Android");
        engine.setTextColor(Color.WHITE);
        engine.setTextSize(14);
        engine.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        engine.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams engineParams = new LinearLayout.LayoutParams(0, -2, 1f);
        engineParams.rightMargin = dp(activity, 14);
        status.addView(engine, engineParams);
        status.addView(attemptCounter, new LinearLayout.LayoutParams(-2, -2));

        TextView footer = new TextView(activity);
        footer.setText("ستظهر خيارات الفيديو وMP3 تلقائيًا عند اكتمال الاستخراج");
        footer.setTextColor(muted);
        footer.setTextSize(11);
        footer.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams footerParams = centeredParams();
        footerParams.topMargin = dp(activity, 15);
        root.addView(footer, footerParams);

        TextView hide = new TextView(activity);
        hide.setText("إخفاء نافذة الاستخراج  −");
        hide.setTextColor(accent);
        hide.setTextSize(13);
        hide.setGravity(Gravity.CENTER);
        hide.setPadding(dp(activity, 12), dp(activity, 13), dp(activity, 12), dp(activity, 2));
        root.addView(hide, centeredParams());

        AlertDialog dialog = new AlertDialog.Builder(activity).setView(root).create();
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(d -> {
            EXTRACTION_COUNTERS.remove(dialog);
            EXTRACTION_STAGES.remove(dialog);
            EXTRACTION_ENGINES.remove(dialog);
            EXTRACTION_ROOTS.remove(dialog);
            TextView chip = EXTRACTION_CHIPS.remove(dialog);
            if (chip != null && chip.getParent() instanceof ViewGroup) ((ViewGroup) chip.getParent()).removeView(chip);
        });
        dialog.show();
        EXTRACTION_COUNTERS.put(dialog, attemptCounter);
        EXTRACTION_ENGINES.put(dialog, engine);
        EXTRACTION_ROOTS.put(dialog, root);
        hide.setOnClickListener(v -> {
            View content = EXTRACTION_ROOTS.get(dialog);
            if (content == null || !dialog.isShowing()) return;
            content.setVisibility(View.GONE);
            Window hiddenWindow = dialog.getWindow();
            if (hiddenWindow != null) hiddenWindow.setLayout(1, 1);
            if (EXTRACTION_CHIPS.get(dialog) != null) return;
            TextView chip = new TextView(activity);
            chip.setText("جاري الاستخراج  •  إظهار");
            chip.setTextColor(Color.WHITE);
            chip.setTextSize(12);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(activity, 16), dp(activity, 11), dp(activity, 16), dp(activity, 11));
            GradientDrawable chipBg = new GradientDrawable();
            chipBg.setColor(Color.rgb(18, 139, 170));
            chipBg.setCornerRadius(dp(activity, 22));
            chip.setBackground(chipBg);
            ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
            FrameLayout.LayoutParams chipParams = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            int bottomInset = 0;
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                android.view.WindowInsets insets = decor.getRootWindowInsets();
                if (insets != null) bottomInset = insets.getSystemWindowInsetBottom();
            }
            chipParams.bottomMargin = bottomInset + dp(activity, 88);
            decor.addView(chip, chipParams);
            EXTRACTION_CHIPS.put(dialog, chip);
            chip.setOnClickListener(view -> {
                content.setVisibility(View.VISIBLE);
                TextView current = EXTRACTION_CHIPS.remove(dialog);
                if (current != null && current.getParent() instanceof ViewGroup) ((ViewGroup) current.getParent()).removeView(current);
                Window restored = dialog.getWindow();
                if (restored != null) restored.setLayout(Math.min(dp(activity, 360),
                        activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 36)),
                        WindowManager.LayoutParams.WRAP_CONTENT);
            });
        });
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.dimAmount = 0f;
            attributes.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            window.setAttributes(attributes);
            window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            window.setLayout(1, 1);
            window.getDecorView().setAlpha(0f);
        }
        return dialog;
    }

    private static void rememberCapturedAudio(Activity activity, String pageUrl, List<String> audioUrls,
                                               List<Map<String, String>> audioHeaders) {
        if (pageUrl == null || audioUrls == null || audioUrls.isEmpty()) return;
        // Browser request captures do not expose a reliable audio language field.
        // For YouTube, unknown-language captures must never enter the audio picker.
        if (isYoutubeUrl(pageUrl)) {
            DownloadDiagnostics.recordExtraction(activity, pageUrl,
                    "تم تجاهل مسارات الصوت الملتقطة من WebView لأن لغتها غير مؤكدة؛ لا يُسمح إلا بمسارات عربية موثقة.");
            return;
        }
        ArrayList<YoutubeDirectExtractor.QualityOption> options = new ArrayList<>();
        LinkedHashMap<String, Map<String, String>> headers = new LinkedHashMap<>();
        for (int i = 0; i < audioUrls.size(); i++) {
            String url = audioUrls.get(i);
            if (url == null || url.trim().isEmpty()) continue;
            options.add(new YoutubeDirectExtractor.QualityOption(url, null,
                    "صوت من جلسة المتصفح المخفي", "مسار صوتي " + (options.size() + 1)));
            if (audioHeaders != null && i < audioHeaders.size() && audioHeaders.get(i) != null)
                headers.put(url, new LinkedHashMap<>(audioHeaders.get(i)));
        }
        if (!options.isEmpty()) {
            PENDING_CAPTURED_AUDIO.put(pageUrl, options);
            PENDING_AUDIO_HEADERS.put(pageUrl, headers);
            DownloadDiagnostics.recordExtraction(activity, pageUrl,
                    "التقط المتصفح المخفي " + options.size() + " مسار صوت منفصل؛ سيتم عرضها كخيارات صوت دون ربطها عشوائياً بأي فيديو.");
        }
    }

    private static String mediaIdentity(String mediaUrl) {
        if (mediaUrl == null) return "";
        try {
            Uri uri = Uri.parse(mediaUrl);
            String[] keys = {"video_id", "videoid", "videoId", "aweme_id", "awemeId",
                    "item_id", "itemId", "media_id", "mediaId", "clip_id", "clipId",
                    "story_id", "storyId", "reel_id", "reelId", "post_id", "postId",
                    "playback_id", "content_id", "v", "id"};
            for (String key : keys) {
                String value = uri.getQueryParameter(key);
                if (value != null && value.trim().length() >= 5) return value.trim();
            }
            String path = uri.getPath();
            if (path != null) {
                java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(
                        "(?i)/(?:video|videos|clip|reel|watch|media|item)/([A-Za-z0-9_-]{5,})").matcher(path);
                if (matcher.find()) return matcher.group(1);
            }
        } catch (Exception ignored) { }
        return "";
    }

    private static Map<String, String> mergeCompatibleMediaHeaders(Map<String, String> video,
                                                                    Map<String, String> audio) {
        LinkedHashMap<String, String> merged = new LinkedHashMap<>();
        if (video != null) merged.putAll(video);
        if (audio == null) return merged;
        String[] sensitive = {"cookie", "user-agent", "referer", "origin"};
        for (String key : sensitive) {
            String left = null, right = null;
            if (video != null) for (Map.Entry<String, String> entry : video.entrySet())
                if (key.equalsIgnoreCase(entry.getKey())) left = entry.getValue();
            for (Map.Entry<String, String> entry : audio.entrySet())
                if (key.equalsIgnoreCase(entry.getKey())) right = entry.getValue();
            if (left != null && right != null && !left.equals(right)) return null;
        }
        for (Map.Entry<String, String> entry : audio.entrySet()) {
            boolean exists = false;
            for (String key : merged.keySet()) if (key.equalsIgnoreCase(entry.getKey())) { exists = true; break; }
            if (!exists) merged.put(entry.getKey(), entry.getValue());
        }
        return merged;
    }

    private static ArrayList<Option> attachOnlyIdentityMatchedAudio(String pageUrl, List<Option> videoOptions) {
        ArrayList<Option> result = new ArrayList<>();
        ArrayList<YoutubeDirectExtractor.QualityOption> audioOptions = PENDING_CAPTURED_AUDIO.get(pageUrl);
        Map<String, Map<String, String>> audioHeaders = PENDING_AUDIO_HEADERS.get(pageUrl);
        if (videoOptions == null) return result;
        for (Option video : videoOptions) {
            if (video == null || video.audio != null) { result.add(video); continue; }
            String videoId = mediaIdentity(video.video);
            YoutubeDirectExtractor.QualityOption match = null;
            int matches = 0;
            if (!videoId.isEmpty() && audioOptions != null) {
                for (YoutubeDirectExtractor.QualityOption audio : audioOptions) {
                    if (audio == null || audio.videoUrl == null) continue;
                    if (videoId.equals(mediaIdentity(audio.videoUrl))) { match = audio; matches++; }
                }
            }
            if (matches == 1) {
                Map<String, String> audioHeader = audioHeaders == null ? null : audioHeaders.get(match.videoUrl);
                Map<String, String> merged = mergeCompatibleMediaHeaders(video.headers, audioHeader);
                if (merged != null) {
                    result.add(new Option(video.label, video.video, match.videoUrl, video.title, merged));
                    continue;
                }
            }
            // If the same capture session exposed separate audio streams but none
            // carries the exact same media identity, do not advertise this video as complete.
            // Never attach an unrelated soundtrack merely because it is the only audio URL.
            if (audioOptions == null || audioOptions.isEmpty()) result.add(video);
        }
        return result;
    }

    private static void addPendingOptions(String pageUrl, List<Option> options) {
        addPendingOptions(pageUrl, options, null);
    }

    private static void addPendingOptions(String pageUrl, List<Option> options, String sourceEngine) {
        if (pageUrl == null || options == null || options.isEmpty()) return;
        ArrayList<Option> bucket = PENDING_OPTIONS.computeIfAbsent(pageUrl,
                key -> new ArrayList<>());
        synchronized (bucket) {
            for (Option option : options) {
                if (option != null && option.video != null && !option.video.trim().isEmpty()) {
                    // Every YouTube video option must be paired with the verified Arabic
                    // audio URL supplied by the strict NewPipe/yt-dlp language filter.
                    if (isYoutubeUrl(pageUrl) && (option.audio == null || option.audio.trim().isEmpty())) {
                        continue;
                    }
                    if (sourceEngine != null && !sourceEngine.trim().isEmpty())
                        option.sourceEngine = sourceEngine;
                    bucket.add(option);
                }
            }
        }
    }

    private static void finishPendingOptions(Activity activity, String pageUrl,
                                             AlertDialog loading, String platform) {
        finishPendingOptions(activity, pageUrl, loading, platform, null, null);
    }

    private static void finishPendingOptions(Activity activity, String pageUrl,
                                             AlertDialog loading, String platform, String successfulEngine) {
        finishPendingOptions(activity, pageUrl, loading, platform, successfulEngine, null);
    }

    private static void finishPendingOptions(Activity activity, String pageUrl,
                                             AlertDialog loading, String platform, String successfulEngine,
                                             PreviewListener previewListener) {
        if (activity == null || activity.isFinishing()) return;
        ArrayList<Option> collected = PENDING_OPTIONS.remove(pageUrl);
        LinkedHashMap<String, Option> unique = new LinkedHashMap<>();
        if (collected != null) synchronized (collected) {
            for (Option option : collected) {
                String key = option.video + "|" + (option.audio == null ? "" : option.audio);
                unique.put(key, option);
            }
        }
        ArrayList<Option> finalOptions = new ArrayList<>(unique.values());
        // Highest available resolution first, followed by smaller renditions.
        finalOptions.sort((left, right) -> Integer.compare(
                qualityRank(right.label), qualityRank(left.label)));
        if (loading != null && loading.isShowing()) loading.dismiss();
        if (finalOptions.isEmpty()) {
            ArrayList<YoutubeDirectExtractor.QualityOption> audioOnly = PENDING_CAPTURED_AUDIO.get(pageUrl);
            if (audioOnly != null && !audioOnly.isEmpty()) {
                new AlertDialog.Builder(activity)
                        .setTitle("تم العثور على صوت")
                        .setMessage("لم يتوفر مسار فيديو قابل للاختيار، لكن تم التقاط مسارات صوت. هل تريد عرض خيارات الصوت؟")
                        .setPositiveButton("عرض خيارات الصوت", (dialog, which) ->
                                startAudioExtraction(activity, pageUrl, java.util.Collections.emptyList()))
                        .setNegativeButton("إلغاء", null)
                        .show();
            } else {
                showFailure(activity, pageUrl, "فشلت طرق الاستخراج؛ تم حفظ تفاصيل المحاولات في تقرير التشخيص.");
            }
        } else {
            showChooser(activity, pageUrl, finalOptions, platform, successfulEngine, previewListener);
        }
    }

    private static void updateExtractionAttempt(AlertDialog dialog, int attempt, int total, String label) {
        if (dialog == null || !dialog.isShowing()) return;
        TextView counter = EXTRACTION_COUNTERS.get(dialog);
        if (counter != null) counter.setText(String.valueOf(Math.max(0, attempt)));
        TextView engine = EXTRACTION_ENGINES.get(dialog);
        if (engine != null) {
            String name = engineDisplayName(label, attempt);
            engine.setText(name);
        }
    }

    private static String engineDisplayName(String id, int attempt) {
        if (id == null) return "محرك الاستخراج";
        String value = id.trim();
        if (value.startsWith("web_android")) return "WebView Android";
        if (value.startsWith("web_windows")) return "WebView Windows";
        if (value.startsWith("yt_dlp")) return "yt-dlp • المحرك الشامل";
        if (value.startsWith("youtube_native")) return "YouTube QuickJS";
        if (value.startsWith("newpipe")) return "NewPipe";
        if (value.startsWith("fast")) return "FastMediaExtractor";
        if (value.startsWith("youtube")) return "YouTube Direct";
        if (value.startsWith("instagram")) return "Instagram Capture";
        if (value.startsWith("tiktok")) return "TikTok Capture";
        if (value.matches("\\d+")) return "محرك الاستخراج " + attempt;
        return value;
    }

    private static GradientDrawable pillBackground(int color, int radiusPx) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radiusPx);
        return drawable;
    }

    private static LinearLayout.LayoutParams centeredParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        return params;
    }

    private static int dp(Activity activity, int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static final class OrderedExtraction {
        final Activity activity;
        final String pageUrl;
        final AlertDialog loading;
        final List<String> order;
        final PreviewListener previewListener;
        final List<String> skipped = new ArrayList<>();
        final OrderedExtraction parallelParent;
        final int attemptOffset;
        final int totalEngines;
        final java.util.concurrent.atomic.AtomicInteger remainingEngines;
        final List<String> successfulEngines = java.util.Collections.synchronizedList(new ArrayList<>());
        int index = 0;
        String successfulEngine = null;
        OrderedExtraction(Activity a, String url, AlertDialog dialog, PreviewListener listener) {
            this(a, url, dialog, listener, null, null, 0, null);
        }
        OrderedExtraction(Activity a, String url, AlertDialog dialog, PreviewListener listener,
                          List<String> selectedOrder, OrderedExtraction parent, int offset,
                          java.util.concurrent.atomic.AtomicInteger remaining) {
            activity = a; pageUrl = url; loading = dialog; previewListener = listener;
            parallelParent = parent; attemptOffset = offset;
            totalEngines = parent == null ? 0 : parent.order.size();
            remainingEngines = remaining;
            if (selectedOrder != null) {
                order = new ArrayList<>(selectedOrder);
                return;
            }
            List<String> configured = ExtractorSettingsDialog.enabledOrderForUrl(a, url);
            ArrayList<String> supported = new ArrayList<>();
            for (String id : configured) {
                if ("newpipe".equals(id) && !NewPipeDirectExtractor.supportsUrl(url)) {
                    // NewPipe's generic service registry does not advertise YouTube;
                    // the dedicated YouTube extractor is invoked by youtube_native below.
                    skipped.add(id);
                } else if ("youtube_native".equals(id) && !isYoutubeUrl(url)) {
                    // The dedicated native extractor is YouTube-only.
                    skipped.add(id);
                } else if ("yt_dlp".equals(id) && isThreadsPage(url)) {
                    // The reported Threads share redirect resolves to an Instagram-style
                    // canonical URL that yt-dlp rejects as Unsupported URL. Avoid spending
                    // several seconds on a known unsupported route; WebView + native parser
                    // remain enabled and can still capture the public media request.
                    skipped.add(id);
                } else {
                    supported.add(id);
                }
            }
            // Never rewrite the order configured by the user for any platform.
            order = supported;
        }
    }

    static void startUniversalBrowserCapture(Activity activity, String pageUrl) {
        startUniversalBrowserCapture(activity, pageUrl, null);
    }

    private static void startUniversalBrowserCapture(Activity activity, String pageUrl, PreviewListener previewListener) {
        if (activity == null || activity.isFinishing()) return;
        OrderedExtraction state = new OrderedExtraction(activity, pageUrl, showExtractionLoading(activity), previewListener);
        DownloadDiagnostics.recordExtraction(activity, pageUrl,
                "ترتيب التنفيذ الفعلي للمحركات المدعومة: " + state.order);
        for (String skipped : state.skipped) {
            DownloadDiagnostics.recordExtraction(activity, pageUrl,
                    "تم تجاوز " + skipped + " لأنه لا يدعم رابط المنصة؛ لم يدخل في الترقيم أو عدد المحاولات.");
        }
        // The order list is retained only for compatibility. Every enabled,
        // supported engine starts immediately and contributes all of its formats.
        if (state.order.isEmpty()) {
            finishPendingOptions(activity, pageUrl, state.loading, "وسائط", null, previewListener);
            return;
        }
        DownloadDiagnostics.recordExtraction(activity, pageUrl,
                "بدء تشغيل " + state.order.size() + " محرك/محركات مفعّلة بالتوازي لجمع كل الجودات.");
        java.util.concurrent.atomic.AtomicInteger remaining =
                new java.util.concurrent.atomic.AtomicInteger(state.order.size());
        for (int i = 0; i < state.order.size(); i++) {
            String engine = state.order.get(i);
            OrderedExtraction child = new OrderedExtraction(activity, pageUrl, state.loading,
                    previewListener, java.util.Collections.singletonList(engine), state, i, remaining);
            runNextOrderedEngine(child);
        }
    }

    private static void completeParallelEngine(OrderedExtraction child) {
        OrderedExtraction parent = child.parallelParent;
        if (parent == null || child.remainingEngines == null) return;
        boolean succeeded = child.successfulEngine != null && !child.successfulEngine.trim().isEmpty();
        if (succeeded) synchronized (parent.successfulEngines) {
            if (!parent.successfulEngines.contains(child.successfulEngine))
                parent.successfulEngines.add(child.successfulEngine);
        }

        // Keep collecting every configured extractor result. Showing the chooser
        // after the first hit used to discard later YouTube resolutions and WebView captures.
        int remaining = child.remainingEngines.decrementAndGet();
        notifyPartialOptions(parent);
        if (remaining == 0 && parent.loading != null && parent.loading.isShowing()) {
            String names;
            synchronized (parent.successfulEngines) {
                names = parent.successfulEngines.isEmpty() ? null
                        : android.text.TextUtils.join("، ", parent.successfulEngines);
            }
            DownloadDiagnostics.recordExtraction(parent.activity, parent.pageUrl,
                    "اكتمل جمع نتائج كل محركات الاستخراج المتوازية؛ إجمالي المصادر المجمعة: "
                            + (PENDING_OPTIONS.containsKey(parent.pageUrl)
                            ? PENDING_OPTIONS.get(parent.pageUrl).size() : 0));
            finishPendingOptions(parent.activity, parent.pageUrl, parent.loading,
                    "وسائط", names, parent.previewListener);
        }
    }

    private static void showYtDlpPlaylistPicker(Activity activity, String title,
            List<YtDlpPackageEngine.PlaylistEntry> entries, boolean limited) {
        if (activity == null || activity.isFinishing() || entries == null || entries.isEmpty()) return;
        String[] labels = new String[entries.size()];
        boolean[] checked = new boolean[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            YtDlpPackageEngine.PlaylistEntry entry = entries.get(i);
            String duration = entry.duration > 0
                    ? " • " + (entry.duration / 60) + ":" + String.format(Locale.ROOT, "%02d", entry.duration % 60)
                    : "";
            labels[i] = (i + 1) + ". " + entry.title + duration;
        }
        String heading = (title == null || title.trim().isEmpty() ? "قائمة تشغيل" : title)
                + "\nحدد فيديو واحدًا أو أكثر لإضافتهم إلى مدير التنزيلات."
                + "\nسيتم اختيار أفضل جودة متاحة تلقائيًا لكل فيديو."
                + (limited ? "\nتم عرض أول 50 عنصرًا فقط لتجنب استهلاك الذاكرة." : "");
        AlertDialog picker = new AlertDialog.Builder(activity)
                .setTitle("قائمة التشغيل")
                .setMessage(heading)
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("تنزيل المحدد", null)
                .setNeutralButton("معاينة فيديو", null)
                .setNegativeButton("إغلاق", null)
                .create();
        picker.setOnShowListener(ignored -> {
            android.widget.Button download = picker.getButton(AlertDialog.BUTTON_POSITIVE);
            android.widget.Button preview = picker.getButton(AlertDialog.BUTTON_NEUTRAL);
            download.setTextColor(Color.WHITE);
            preview.setTextColor(Color.WHITE);
            picker.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(Color.WHITE);
            download.setOnClickListener(v -> {
                ArrayList<Integer> selected = new ArrayList<>();
                for (int i = 0; i < checked.length; i++) if (checked[i]) selected.add(i);
                if (selected.isEmpty()) {
                    Toast.makeText(activity, "حدد فيديو واحدًا على الأقل", Toast.LENGTH_SHORT).show();
                    return;
                }
                picker.dismiss();
                Toast.makeText(activity, "تمت إضافة " + selected.size() + " فيديو إلى تجهيز قائمة التنزيل", Toast.LENGTH_SHORT).show();
                enqueuePlaylistEntries(activity, entries, selected, 0, 0, 0);
            });
            preview.setOnClickListener(v -> {
                int index = -1;
                for (int i = 0; i < checked.length; i++) if (checked[i]) { index = i; break; }
                if (index < 0) {
                    Toast.makeText(activity, "حدد فيديو واحدًا للمعاينة أولاً", Toast.LENGTH_SHORT).show();
                    return;
                }
                picker.dismiss();
                start(activity, entries.get(index).url);
            });
        });
        picker.show();
    }

    private static void enqueuePlaylistEntries(Activity activity,
            List<YtDlpPackageEngine.PlaylistEntry> entries, List<Integer> selected,
            int cursor, int queued, int failed) {
        if (activity == null || activity.isFinishing()) return;
        if (cursor >= selected.size()) {
            final int added = queued;
            final int skipped = failed;
            MAIN.post(() -> {
                if (!activity.isFinishing()) Toast.makeText(activity,
                        "اكتمل تجهيز القائمة: أُضيف " + added + " وفشل " + skipped,
                        Toast.LENGTH_LONG).show();
            });
            return;
        }
        int entryIndex = selected.get(cursor);
        if (entryIndex < 0 || entryIndex >= entries.size()) {
            enqueuePlaylistEntries(activity, entries, selected, cursor + 1, queued, failed + 1);
            return;
        }
        YtDlpPackageEngine.PlaylistEntry entry = entries.get(entryIndex);
        DownloadDiagnostics.recordExtraction(activity, entry.url,
                "بدء تجهيز عنصر قائمة التشغيل " + (cursor + 1) + "/" + selected.size());
        WORKER.execute(() -> YtDlpPackageEngine.extract(activity, entry.url,
                new YtDlpPackageEngine.Callback() {
            @Override public void onProgress(String stage) {
                DownloadDiagnostics.recordExtraction(activity, entry.url, "yt-dlp playlist: " + stage);
            }
            @Override public void onSuccess(ExtractionResult result) {
                ExtractionResult.Format best = choosePlaylistFormat(result);
                MAIN.post(() -> {
                    if (activity.isFinishing()) return;
                    if (best == null) {
                        DownloadDiagnostics.recordExtraction(activity, entry.url,
                                "لم يتم العثور على صيغة فيديو أو صوت قابلة للتنزيل.");
                        enqueuePlaylistEntries(activity, entries, selected, cursor + 1, queued, failed + 1);
                        return;
                    }
                    String title = result.title == null || result.title.trim().isEmpty()
                            ? entry.title : result.title;
                    String referer = entry.url;
                    String lower = best.url.toLowerCase(Locale.ROOT);
                    if (lower.contains(".m3u8") || lower.contains(".mpd")) {
                        BrowserFileDownloader.startAdaptiveVideo(activity, best.url, referer, title, best.headers);
                    } else if (best.audioOnly) {
                        BrowserFileDownloader.startMp3(activity, best.url, referer, title, best.headers);
                    } else if (!best.audioUrl.isEmpty()) {
                        BrowserFileDownloader.startMux(activity, best.url, best.audioUrl, referer,
                                title, result.thumbnailUrl, best.headers);
                    } else {
                        BrowserFileDownloader.start(activity, best.url, "video", best.mimeType,
                                referer, title, result.thumbnailUrl, best.headers);
                    }
                    DownloadDiagnostics.recordExtraction(activity, entry.url,
                            "تم إرسال العنصر إلى طابور التنزيل باستخدام الصيغة: " + best.label);
                    enqueuePlaylistEntries(activity, entries, selected, cursor + 1, queued + 1, failed);
                });
            }
            @Override public void onPlaylist(String nestedTitle,
                    List<YtDlpPackageEngine.PlaylistEntry> nested, boolean nestedLimited) {
                MAIN.post(() -> enqueuePlaylistEntries(activity, entries, selected,
                        cursor + 1, queued, failed + 1));
            }
            @Override public void onFailure(String reason) {
                DownloadDiagnostics.recordExtraction(activity, entry.url, "فشل تجهيز عنصر القائمة: " + reason);
                MAIN.post(() -> enqueuePlaylistEntries(activity, entries, selected,
                        cursor + 1, queued, failed + 1));
            }
        }));
    }

    private static ExtractionResult.Format choosePlaylistFormat(ExtractionResult result) {
        if (result == null || result.formats == null || result.formats.isEmpty()) return null;
        ExtractionResult.Format bestVideo = null;
        ExtractionResult.Format bestAudio = null;
        for (ExtractionResult.Format format : result.formats) {
            if (format == null || format.url.isEmpty()) continue;
            if (format.audioOnly) {
                if (bestAudio == null || format.bitrate > bestAudio.bitrate) bestAudio = format;
                continue;
            }
            if (bestVideo == null
                    || format.height > bestVideo.height
                    || (format.height == bestVideo.height && !format.videoOnly && bestVideo.videoOnly)
                    || (format.height == bestVideo.height && format.videoOnly == bestVideo.videoOnly
                        && format.bitrate > bestVideo.bitrate)) {
                bestVideo = format;
            }
        }
        return bestVideo != null ? bestVideo : bestAudio;
    }

    private static void notifyPartialOptions(OrderedExtraction state) {
        if (state == null || state.previewListener == null || state.activity.isFinishing()) return;
        ArrayList<Option> bucket = PENDING_OPTIONS.get(state.pageUrl);
        if (bucket == null || bucket.isEmpty()) return;
        LinkedHashMap<String, Option> unique = new LinkedHashMap<>();
        synchronized (bucket) {
            for (Option option : bucket) {
                if (option == null || option.video == null || option.video.trim().isEmpty()) continue;
                unique.put(option.video + "|" + (option.audio == null ? "" : option.audio), option);
            }
            bucket.clear();
            bucket.addAll(unique.values());
        }
        ArrayList<Option> snapshot = new ArrayList<>(unique.values());
        snapshot.sort((left, right) -> Integer.compare(
                qualityRank(right.label), qualityRank(left.label)));
        synchronized (bucket) {
            bucket.clear();
            bucket.addAll(snapshot);
        }
        ArrayList<FormatChoice> choices = new ArrayList<>();
        boolean audioAvailable = PENDING_CAPTURED_AUDIO.containsKey(state.pageUrl)
                && !PENDING_CAPTURED_AUDIO.get(state.pageUrl).isEmpty();
        for (int i = 0; i < snapshot.size(); i++) {
            Option option = snapshot.get(i);
            String label = option.label == null || option.label.trim().isEmpty()
                    ? inferCapturedQuality(option.video, i, snapshot.size()) : option.label.trim();
            String extension = mediaExtension(option.video).toUpperCase(Locale.ROOT);
            String details = label + " • " + (extension.isEmpty() ? "صيغة المصدر" : extension);
            if (option.sourceDetails != null && !option.sourceDetails.trim().isEmpty())
                details += " • " + option.sourceDetails.trim();
            else if (!label.matches("(?i).*\\d+(?:\\.\\d+)?\\s*(?:KB|MB|GB).*"))
                details += " • الحجم غير محدد";
            if (option.sourceEngine != null && !option.sourceEngine.trim().isEmpty())
                details += " • المحرك: " + option.sourceEngine.trim();
            choices.add(new FormatChoice(i, details));
            if (option.audio != null && !option.audio.trim().isEmpty()) audioAvailable = true;
        }
        final boolean hasAudio = audioAvailable;
        MAIN.post(() -> {
            if (!state.activity.isFinishing())
                state.previewListener.onOptionsReady(choices, hasAudio);
        });
    }

    private static void runNextOrderedEngine(OrderedExtraction state) {
        notifyPartialOptions(state);
        Activity activity = state.activity;
        if (activity.isFinishing() || !state.loading.isShowing()) return;
        if (state.index >= state.order.size()) {
            if (state.parallelParent != null) completeParallelEngine(state);
            else finishPendingOptions(activity, state.pageUrl, state.loading, "وسائط", state.successfulEngine, state.previewListener);
            return;
        }
        String engine = state.order.get(state.index++);
        int attempt = state.index + state.attemptOffset;
        updateExtractionAttempt(state.loading, attempt, state.totalEngines > 0 ? state.totalEngines : state.order.size(), engine);
        DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                "بدء المحرك بالتوازي " + attempt + "/"
                        + (state.totalEngines > 0 ? state.totalEngines : state.order.size())
                        + ": " + engine);
        if ("yt_dlp".equals(engine)) {
            // yt-dlp is embedded in this APK; no companion package installation is required.
            WORKER.execute(() -> YtDlpPackageEngine.extract(activity, state.pageUrl,
                    new YtDlpPackageEngine.Callback() {
                @Override public void onProgress(String stage) {
                    DownloadDiagnostics.recordExtraction(activity, state.pageUrl, "yt-dlp: " + stage);
                }
                @Override public void onSuccess(ExtractionResult result) {
                    PENDING_SUBTITLES.put(state.pageUrl, result.subtitles);
                    PENDING_METADATA.put(state.pageUrl, result);
                    // Use yt-dlp metadata for the preview as well as the format chooser.
                    // Browser captures can lack thumbnails and may expose a default-language track.
                    if (state.previewListener != null && result.formats != null) {
                        ExtractionResult.Format bestSeparate = null;
                        ExtractionResult.Format bestMuxed = null;
                        for (ExtractionResult.Format candidate : result.formats) {
                            if (candidate == null || candidate.url == null || candidate.url.trim().isEmpty()
                                    || candidate.audioOnly) continue;
                            boolean hasSeparateAudio = candidate.audioUrl != null
                                    && !candidate.audioUrl.trim().isEmpty();
                            boolean muxed = !candidate.videoOnly && candidate.audioCodec != null
                                    && !candidate.audioCodec.trim().isEmpty()
                                    && !"none".equalsIgnoreCase(candidate.audioCodec.trim());
                            if (hasSeparateAudio && (bestSeparate == null
                                    || candidate.height > bestSeparate.height)) bestSeparate = candidate;
                            else if (muxed && (bestMuxed == null
                                    || candidate.height > bestMuxed.height)) bestMuxed = candidate;
                        }
                        // The yt-dlp bridge already rejects YouTube muxed formats unless
                        // their audio track is explicitly identified as Arabic. Therefore a
                        // verified Arabic muxed format is a safe preview fallback when the
                        // source exposes no separate video+Arabic-audio pair.
                        ExtractionResult.Format previewFormat = bestSeparate != null
                                ? bestSeparate : bestMuxed;
                        if (previewFormat != null) {
                            String previewAudio = bestSeparate == null ? null : previewFormat.audioUrl;
                            MAIN.post(() -> {
                                if (!state.activity.isFinishing() && state.previewListener != null) {
                                    state.previewListener.onPreviewReady(result.title, result.thumbnailUrl,
                                            previewFormat.url, previewAudio, previewFormat.headers);
                                    DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                                            "تم تجهيز معاينة يوتيوب من yt-dlp بصورة المصدر ومسار الصوت المفضّل بالعربية عند توفره.");
                                }
                            });
                        } else {
                            DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                                    "لم يعثر yt-dlp على صيغة فيديو صالحة للمعاينة؛ لن يتم استخدام مسار صوتي كفيديو.");
                        }
                    }
                    ArrayList<Option> options = new ArrayList<>();
                    for (ExtractionResult.Format format : result.formats) {
                        if (format == null) continue;
                        String media = format.url;
                        String audio = format.audioUrl;
                        if (media.isEmpty() && !audio.isEmpty()) {
                            ArrayList<YoutubeDirectExtractor.QualityOption> captured =
                                    PENDING_CAPTURED_AUDIO.computeIfAbsent(state.pageUrl,
                                            key -> new ArrayList<>());
                            synchronized (captured) {
                                captured.add(new YoutubeDirectExtractor.QualityOption(
                                        audio, null, result.title, "yt-dlp • " + format.label));
                            }
                            if (format.headers != null && !format.headers.isEmpty()) {
                                Map<String, Map<String, String>> audioHeaderMap =
                                        PENDING_AUDIO_HEADERS.computeIfAbsent(state.pageUrl,
                                                key -> new LinkedHashMap<>());
                                synchronized (audioHeaderMap) {
                                    audioHeaderMap.put(audio, new LinkedHashMap<>(format.headers));
                                }
                            }
                        } else if (!media.isEmpty()) {
                            boolean audioOnlyFormat = format.audioOnly
                                    || (("none".equalsIgnoreCase(format.videoCodec)
                                            || format.videoCodec.trim().isEmpty())
                                        && !format.audioCodec.trim().isEmpty());
                            if (audioOnlyFormat) {
                                ArrayList<YoutubeDirectExtractor.QualityOption> captured =
                                        PENDING_CAPTURED_AUDIO.computeIfAbsent(state.pageUrl,
                                                key -> new ArrayList<>());
                                synchronized (captured) {
                                    captured.add(new YoutubeDirectExtractor.QualityOption(
                                            media, null, result.title, "yt-dlp • " + format.label));
                                }
                                if (format.headers != null && !format.headers.isEmpty()) {
                                    Map<String, Map<String, String>> audioHeaderMap =
                                            PENDING_AUDIO_HEADERS.computeIfAbsent(state.pageUrl,
                                                    key -> new LinkedHashMap<>());
                                    synchronized (audioHeaderMap) {
                                        audioHeaderMap.put(media, new LinkedHashMap<>(format.headers));
                                    }
                                }
                                continue;
                            }
                            StringBuilder technical = new StringBuilder();
                            if (!format.formatNote.isEmpty()) technical.append(format.formatNote);
                            if (!format.videoCodec.isEmpty() && !"none".equals(format.videoCodec)) technical.append(" • فيديو: ").append(format.videoCodec);
                            if (!format.audioCodec.isEmpty() && !"none".equals(format.audioCodec)) technical.append(" • صوت: ").append(format.audioCodec);
                            if (format.fps > 0) technical.append(" • ").append(format.fps).append(" FPS");
                            if (!format.dynamicRange.isEmpty()) technical.append(" • ").append(format.dynamicRange);
                            if (format.audioChannels > 0) technical.append(" • ").append(format.audioChannels).append(" قنوات صوت");
                            if (format.fileSize > 0) technical.append(" • الحجم: ").append(formatSize(format.fileSize));
                            else technical.append(" • الحجم غير محدد من المصدر");
                            if (!format.language.isEmpty()) technical.append(" • ").append(format.language);
                            if (!format.protocol.isEmpty()) technical.append(" • بروتوكول: ").append(format.protocol);
                            if (format.bitrate > 0) technical.append(" • معدل النقل: ").append(format.bitrate).append(" kbps");
                            if (format.audioBitrate > 0) technical.append(" • ").append(format.audioBitrate).append(" kbps");
                            if (format.audioSampleRate > 0) technical.append(" • ").append(format.audioSampleRate).append(" Hz");
                            options.add(new Option(format.label, media,
                                    audio.isEmpty() ? null : audio, result.title, format.headers,
                                    technical.toString()));
                        }
                    }
                    MAIN.post(() -> {
                        if (state.activity.isFinishing() || !state.loading.isShowing()) return;
                        if (!options.isEmpty()) {
                            state.successfulEngine = "yt-dlp";
                            DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                                    "نجح yt-dlp وأعاد " + options.size() + " صيغة قابلة للاختيار.");
                            addPendingOptions(state.pageUrl, options, engineDisplayName(state.order.get(state.index - 1), state.index));
                            DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                                    "تم اعتماد نتائج yt-dlp؛ الانتقال للمحرك التالي حسب ترتيبك لاستكمال جمع الجودات.");
                            runNextOrderedEngine(state);
                        } else {
                            DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                                    "yt-dlp لم يُرجع صيغًا قابلة للاستخدام؛ الانتقال للمحركات الاحتياطية.");
                            runNextOrderedEngine(state);
                        }
                    });
                }
                @Override public void onPlaylist(String title,
                        List<YtDlpPackageEngine.PlaylistEntry> entries, boolean limited) {
                    MAIN.post(() -> {
                        if (state.activity.isFinishing() || !state.loading.isShowing()) return;
                        state.loading.dismiss();
                        showYtDlpPlaylistPicker(activity, title, entries, limited);
                        DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                                "اكتشف yt-dlp قائمة تشغيل بها " + entries.size()
                                        + " عنصرًا" + (limited ? " (تم تحديد أول 50 عنصرًا)." : "."));
                    });
                }
                @Override public void onFailure(String reason) {
                    MAIN.post(() -> {
                        DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                                "فشل yt-dlp: " + reason);
                        runNextOrderedEngine(state);
                    });
                }
            }));
            return;
        }
        if ("youtube_native".equals(engine)) {
            // The generic QuickJS bridge does not expose a trustworthy audio-language
            // field. Use the dedicated NewPipe-backed YouTube extractor instead so
            // English and unknown-language tracks can never leak into viewing/downloads.
            final java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean(false);
            final Runnable timeout = () -> {
                if (!done.compareAndSet(false, true)) return;
                DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                        "انتهت مهلة مستخرج YouTube الأصلي؛ الانتقال للمحرك التالي.");
                runNextOrderedEngine(state);
            };
            MAIN.postDelayed(timeout, 18000L);
            YoutubeDirectExtractor.extractAvailableQualities(state.pageUrl,
                    new YoutubeDirectExtractor.QualityCallback() {
                @Override public void onSuccess(List<YoutubeDirectExtractor.QualityOption> qualities) {
                    if (!done.compareAndSet(false, true)) return;
                    MAIN.removeCallbacks(timeout);
                    ArrayList<Option> options = new ArrayList<>();
                    if (qualities != null) for (YoutubeDirectExtractor.QualityOption quality : qualities) {
                        if (quality == null || quality.videoUrl == null
                                || quality.videoUrl.trim().isEmpty()) continue;
                        options.add(new Option(quality.quality, quality.videoUrl,
                                quality.audioUrl, quality.title));
                    }
                    if (!options.isEmpty() && state.successfulEngine == null)
                        state.successfulEngine = "YouTube Arabic Native";
                    addPendingOptions(state.pageUrl, options,
                            engineDisplayName(engine, attempt));
                    DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                            "مستخرج YouTube الأصلي أعاد " + options.size()
                                    + " جودة بعد التحقق من الصوت العربي فقط.");
                    MAIN.post(() -> runNextOrderedEngine(state));
                }
                @Override public void onError(String reason) {
                    if (!done.compareAndSet(false, true)) return;
                    MAIN.removeCallbacks(timeout);
                    DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                            "فشل مستخرج YouTube الأصلي: " + reason);
                    MAIN.post(() -> runNextOrderedEngine(state));
                }
            });
            return;
        }
        if ("web_android".equals(engine) || "web_windows".equals(engine)) {
            // The global User-Agent preference applies equally to both WebView engines.
            // "Windows" selects the engine label/order only; it must not silently override the user's choice.
            UniversalBrowserCapture.show(activity, state.pageUrl, new UniversalBrowserCapture.Callback() {
                @Override public void onProgress(int ignored, int total, String label) {
                    // Keep the visible attempt row limited to number + active engine name.
                }
                @Override public void onCaptured(List<String> videos, List<Map<String, String>> headers,
                                                 List<String> audios, List<Map<String, String>> audioHeaders) {
                    rememberCapturedAudio(activity, state.pageUrl, audios, audioHeaders);
                    collectCapturedOptions(state, videos, headers);
                }
                @Override public void onFailed(String reason) {
                    DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                            "فشل " + engine + ": " + reason);
                    MAIN.post(() -> runNextOrderedEngine(state));
                }
            }, "web_windows".equals(engine) ? ExtractorPreferences.windowsUserAgent() : null);
            return;
        }
        if ("newpipe".equals(engine)) {
            YoutubeDirectExtractor.initialize();
            final java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean(false);
            final Runnable timeout = () -> {
                if (!done.compareAndSet(false, true)) return;
                DownloadDiagnostics.recordExtraction(activity, state.pageUrl, "انتهت مهلة NewPipe؛ تجربة المحرك التالي.");
                runNextOrderedEngine(state);
            };
            MAIN.postDelayed(timeout, 6000L);
            NewPipeDirectExtractor.extractAvailableQualities(state.pageUrl, false,
                    new YoutubeDirectExtractor.QualityCallback() {
                @Override public void onSuccess(List<YoutubeDirectExtractor.QualityOption> qualities) {
                    if (!done.compareAndSet(false, true)) return;
                    MAIN.removeCallbacks(timeout);
                    if (qualities != null) {
                        ArrayList<Option> options = new ArrayList<>();
                        for (YoutubeDirectExtractor.QualityOption q : qualities)
                            if (q != null && q.videoUrl != null && !q.videoUrl.trim().isEmpty())
                                options.add(new Option(q.quality, q.videoUrl, q.audioUrl, q.title));
                        if (!options.isEmpty() && state.successfulEngine == null) state.successfulEngine = engineDisplayName(engine, attempt);
                        if (options.isEmpty()) DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                                "فشل NewPipe: انتهى الاستخراج دون إرجاع أي جودة فيديو صالحة.");
                        addPendingOptions(state.pageUrl, options, engineDisplayName(state.order.get(state.index - 1), state.index));
                    }
                    MAIN.post(() -> runNextOrderedEngine(state));
                }
                @Override public void onError(String reason) {
                    if (!done.compareAndSet(false, true)) return;
                    MAIN.removeCallbacks(timeout);
                    DownloadDiagnostics.recordExtraction(activity, state.pageUrl, "فشل NewPipe: " + reason);
                    MAIN.post(() -> runNextOrderedEngine(state));
                }
            });
            return;
        }
        if ("fast".equals(engine)) {
            FastMediaExtractor.extractDirectMedia(state.pageUrl, new FastMediaExtractor.ExtractorCallback() {
                @Override public void onSuccess(String videoUrl, String audioUrl, String platform) {
                    WORKER.execute(() -> {
                        ArrayList<Option> options = new ArrayList<>();
                        if (videoUrl != null && videoUrl.toLowerCase(Locale.ROOT).contains(".m3u8")) {
                            for (HlsVariantExtractor.Variant v : HlsVariantExtractor.extract(videoUrl, null))
                                options.add(new Option(v.label, v.url, v.audioUrl == null ? audioUrl : v.audioUrl, platform));
                        }
                        if (options.isEmpty() && videoUrl != null && !videoUrl.trim().isEmpty())
                            options.add(new Option("جودة المصدر الأصلية", videoUrl, audioUrl, platform));
                        MAIN.post(() -> {
                            if (!options.isEmpty() && state.successfulEngine == null) state.successfulEngine = engineDisplayName(engine, attempt);
                            if (options.isEmpty()) DownloadDiagnostics.recordExtraction(activity, state.pageUrl,
                                    "فشل FastMediaExtractor: لم يُرجع رابط فيديو قابلًا للاستخدام.");
                            addPendingOptions(state.pageUrl, options, engineDisplayName(engine, attempt));
                            runNextOrderedEngine(state);
                        });
                    });
                }
                @Override public void onError(String reason) {
                    DownloadDiagnostics.recordExtraction(activity, state.pageUrl, "فشل FastMediaExtractor: " + reason);
                    // The configured engine list is authoritative. A disabled WebView
                    // must never be started as an implicit Threads fallback.
                    MAIN.post(() -> runNextOrderedEngine(state));
                }
            });
            return;
        }
        runNextOrderedEngine(state);
    }

    private static void collectCapturedOptions(OrderedExtraction state, List<String> videoUrls,
                                               List<Map<String, String>> headersList) {
        if (state.activity.isFinishing() || !state.loading.isShowing()) return;
        WORKER.execute(() -> {
            ArrayList<Option> options = new ArrayList<>();
            if (videoUrls != null) for (int i = 0; i < videoUrls.size(); i++) {
                String video = videoUrls.get(i);
                Map<String, String> headers = headersList != null && i < headersList.size()
                        ? headersList.get(i) : null;
                if (video == null || video.trim().isEmpty()) continue;
                List<HlsVariantExtractor.Variant> variants = HlsVariantExtractor.extract(video, headers);
                if (!variants.isEmpty()) {
                    for (HlsVariantExtractor.Variant v : variants)
                        options.add(new Option(v.label, v.url, v.audioUrl, "وسائط المصدر", headers));
                } else {
                    options.add(new Option(inferCapturedQuality(video, i, videoUrls.size()),
                            video, null, "وسائط المصدر", headers));
                }
            }
            LinkedHashMap<String, Option> unique = new LinkedHashMap<>();
            for (Option option : options) unique.put(option.video, option);
            ArrayList<Option> matched = attachOnlyIdentityMatchedAudio(state.pageUrl,
                    new ArrayList<>(unique.values()));
            MAIN.post(() -> {
                if (state.activity.isFinishing() || !state.loading.isShowing()) return;
                if (!matched.isEmpty() && state.successfulEngine == null) state.successfulEngine = engineDisplayName(state.order.get(state.index - 1), state.index);
                addPendingOptions(state.pageUrl, matched, engineDisplayName(state.order.get(state.index - 1), state.index));
                runNextOrderedEngine(state);
            });
        });
    }

    // Receiver's proven fallback: let the platform's own WebView session request
    // the media, capture that request context, validate the actual CDN response,
    // then pass the exact headers to the downloader.
    static void startInstagramBrowserCapture(Activity activity, String pageUrl) {
        if (activity == null || activity.isFinishing() || pageUrl == null || pageUrl.trim().isEmpty()) return;
        final AlertDialog loading = showExtractionLoading(activity);
        final String[] resolvedPageUrl = new String[] { pageUrl };
        InstagramBrowserCapture.show(activity, pageUrl, new InstagramBrowserCapture.Callback() {
            @Override public void onResolvedUrl(String resolvedUrl) {
                if (resolvedUrl == null || resolvedUrl.trim().isEmpty()) return;
                String host = Uri.parse(resolvedUrl).getHost();
                if (host != null && (host.equalsIgnoreCase("instagram.com")
                        || host.toLowerCase(Locale.ROOT).endsWith(".instagram.com"))) {
                    resolvedPageUrl[0] = resolvedUrl;
                    DownloadDiagnostics.setResolvedExtractionUrl(activity, pageUrl, resolvedUrl);
                    if (!resolvedUrl.equals(pageUrl)) {
                        DownloadDiagnostics.recordExtraction(activity, pageUrl,
                                "تم حل رابط المشاركة المختصر إلى صفحة Instagram النهائية (" + host + ").");
                    }
                }
            }
            @Override public void onProgress(int attempt, int total, String label) {
                updateExtractionAttempt(loading, attempt, total, label);
            }
            @Override public void onCaptured(List<String> videoUrls, List<Map<String, String>> headersList) {
                if (activity.isFinishing() || videoUrls == null || videoUrls.isEmpty()) return;
                final String extractionUrl = resolvedPageUrl[0];
                WORKER.execute(() -> {
                    ArrayList<Option> captured = new ArrayList<>();
                    for (int i = 0; i < videoUrls.size(); i++) {
                        String videoUrl = videoUrls.get(i);
                        Map<String, String> headers = headersList != null && i < headersList.size()
                                ? headersList.get(i) : null;
                        if (videoUrl == null || videoUrl.trim().isEmpty()) continue;
                        List<HlsVariantExtractor.Variant> variants =
                                HlsVariantExtractor.extract(videoUrl, headers);
                        if (!variants.isEmpty()) {
                            for (int v = variants.size() - 1; v >= 0; v--) {
                                HlsVariantExtractor.Variant variant = variants.get(v);
                                captured.add(new Option(variant.label, variant.url,
                                        variant.audioUrl, "Instagram", headers));
                            }
                        } else {
                            captured.add(new Option(inferCapturedQuality(videoUrl, i, videoUrls.size()),
                                    videoUrl, null, "Instagram", headers));
                        }
                    }
                    LinkedHashMap<String, Option> unique = new LinkedHashMap<>();
                    for (Option option : captured) unique.put(option.video, option);
                    ArrayList<Option> finalOptions = new ArrayList<>(unique.values());
                    MAIN.post(() -> {
                        if (activity.isFinishing()) return;
                        // Keep the progress dialog alive: both fallback extractors
                        // require it to remain showing and finishPendingOptions owns dismissal.
                        if (!finalOptions.isEmpty()) addPendingOptions(extractionUrl, finalOptions);
                        DownloadDiagnostics.recordExtraction(activity, pageUrl,
                                "انتهى التقاط المتصفح المخفي؛ تم العثور على " + finalOptions.size()
                                        + " خيار فيديو. الانتقال للتحقق عبر NewPipe ثم FastMediaExtractor.");
                        tryInstagramNewPipeFallback(activity, extractionUrl, loading);
                    });
                });
            }
            @Override public void onFailed(String hiddenError) {
                if (activity.isFinishing()) return;
                DownloadDiagnostics.recordExtraction(activity, pageUrl,
                        "فشل WebView Android المخفي: " + hiddenError + "؛ تجربة WebView Windows الآن.");
                if (activity.isFinishing() || !loading.isShowing()) return;
                updateExtractionAttempt(loading, 2, 4, "WebView Windows");
                InstagramBrowserCapture.show(activity, resolvedPageUrl[0], new InstagramBrowserCapture.Callback() {
                    @Override public void onResolvedUrl(String resolvedUrl) {
                        if (resolvedUrl != null && !resolvedUrl.trim().isEmpty()) {
                            resolvedPageUrl[0] = resolvedUrl;
                            DownloadDiagnostics.setResolvedExtractionUrl(activity, pageUrl, resolvedUrl);
                        }
                    }
                    @Override public void onProgress(int attempt, int total, String label) {
                        updateExtractionAttempt(loading, 2, 4, "WebView Windows");
                    }
                    @Override public void onCaptured(List<String> videoUrls, List<Map<String, String>> headersList) {
                        if (activity.isFinishing() || videoUrls == null || videoUrls.isEmpty()) return;
                        WORKER.execute(() -> {
                            ArrayList<Option> captured = new ArrayList<>();
                            for (int i = 0; i < videoUrls.size(); i++) {
                                String videoUrl = videoUrls.get(i);
                                Map<String, String> headers = headersList != null && i < headersList.size()
                                        ? headersList.get(i) : null;
                                if (videoUrl == null || videoUrl.trim().isEmpty()) continue;
                                List<HlsVariantExtractor.Variant> variants = HlsVariantExtractor.extract(videoUrl, headers);
                                if (!variants.isEmpty()) {
                                    for (int v = variants.size() - 1; v >= 0; v--) {
                                        HlsVariantExtractor.Variant variant = variants.get(v);
                                        captured.add(new Option(variant.label, variant.url, variant.audioUrl, "Instagram", headers));
                                    }
                                } else {
                                    captured.add(new Option(inferCapturedQuality(videoUrl, i, videoUrls.size()),
                                            videoUrl, null, "Instagram", headers));
                                }
                            }
                            MAIN.post(() -> {
                                if (activity.isFinishing() || !loading.isShowing()) return;
                                if (!captured.isEmpty()) {
                                    addPendingOptions(resolvedPageUrl[0], captured);
                                    finishPendingOptions(activity, resolvedPageUrl[0], loading, "Instagram");
                                } else tryInstagramNewPipeFallback(activity, resolvedPageUrl[0], loading);
                            });
                        });
                    }
                    @Override public void onFailed(String windowsError) {
                        if (activity.isFinishing() || !loading.isShowing()) return;
                        DownloadDiagnostics.recordExtraction(activity, pageUrl,
                                "فشل WebView Windows المخفي: " + windowsError);
                        tryInstagramNewPipeFallback(activity, resolvedPageUrl[0], loading);
                    }
                }, true);
            }
        });
    }

    private static void tryInstagramNewPipeFallback(Activity activity, String pageUrl, AlertDialog loading) {
        updateExtractionAttempt(loading, 3, 4, "الطريقة 3: NewPipe");
        YoutubeDirectExtractor.initialize();
        if (!NewPipeDirectExtractor.supportsUrl(pageUrl)) {
            DownloadDiagnostics.recordExtraction(activity, pageUrl,
                    "تم تخطي NewPipe: هذا الإصدار لا يعلن دعماً لرابط Instagram النهائي.");
            tryInstagramFastFallback(activity, pageUrl, loading);
            return;
        }
        final java.util.concurrent.atomic.AtomicBoolean newPipeDone = new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable newPipeTimeout = () -> {
            if (!newPipeDone.compareAndSet(false, true) || activity.isFinishing()) return;
            DownloadDiagnostics.recordExtraction(activity, pageUrl,
                    "انتهت مهلة الطريقة 2 (NewPipe) دون رد؛ الانتقال للطريقة 3.");
            tryInstagramFastFallback(activity, pageUrl, loading);
        };
        MAIN.postDelayed(newPipeTimeout, 25000L);
        NewPipeDirectExtractor.extractAvailableQualities(pageUrl, false,
                new YoutubeDirectExtractor.QualityCallback() {
            @Override public void onSuccess(List<YoutubeDirectExtractor.QualityOption> qualities) {
                if (!newPipeDone.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(newPipeTimeout);
                if (activity.isFinishing() || !loading.isShowing()) return;
                ArrayList<Option> options = new ArrayList<>();
                if (qualities != null) for (YoutubeDirectExtractor.QualityOption q : qualities)
                    if (q != null && q.videoUrl != null && !q.videoUrl.trim().isEmpty())
                        options.add(new Option(q.quality, q.videoUrl, q.audioUrl, q.title));
                WORKER.execute(() -> {
                    ArrayList<Option> verified = new ArrayList<>();
                    for (Option option : options) {
                        Map<String, String> headers = new LinkedHashMap<>();
                        headers.put("Referer", pageUrl);
                        if (MediaStreamVerifier.isPlayableMedia(option.video, headers)) verified.add(option);
                        else DownloadDiagnostics.recordExtraction(activity, pageUrl,
                                "استُبعد خيار NewPipe لأنه ليس ملف فيديو/قائمة تشغيل صالحة: " + option.label);
                    }
                    MAIN.post(() -> {
                        if (activity.isFinishing() || !loading.isShowing()) return;
                        addPendingOptions(pageUrl, verified);
                        DownloadDiagnostics.recordExtraction(activity, pageUrl,
                                "تحقق NewPipe من " + verified.size() + " خيار صالح من أصل " + options.size() + ".");
                        tryInstagramFastFallback(activity, pageUrl, loading);
                    });
                });
            }
            @Override public void onError(String reason) {
                if (!newPipeDone.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(newPipeTimeout);
                DownloadDiagnostics.recordExtraction(activity, pageUrl,
                        "فشلت الطريقة 2 (NewPipe): " + reason);
                tryInstagramFastFallback(activity, pageUrl, loading);
            }
        });
    }

    private static void tryInstagramFastFallback(Activity activity, String pageUrl, AlertDialog loading) {
        if (activity.isFinishing() || loading == null || !loading.isShowing()) return;
        updateExtractionAttempt(loading, 4, 4, "الطريقة 4: FastMediaExtractor");
        DownloadDiagnostics.recordExtraction(activity, pageUrl,
                "جارٍ تنفيذ الطريقة 3 (FastMediaExtractor) بعد التحقق من نتائج المتصفح المخفي وNewPipe.");
        final java.util.concurrent.atomic.AtomicBoolean fastDone = new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable fastTimeout = () -> {
            if (!fastDone.compareAndSet(false, true) || activity.isFinishing()) return;
            DownloadDiagnostics.recordExtraction(activity, pageUrl,
                    "انتهت مهلة الطريقة 3 (FastMediaExtractor) دون رد؛ سيتم عرض أي نتائج جُمعت أو إظهار تقرير فشل.");
            finishPendingOptions(activity, pageUrl, loading, "Instagram");
        };
        MAIN.postDelayed(fastTimeout, 25000L);
        FastMediaExtractor.extractDirectMedia(pageUrl, new FastMediaExtractor.ExtractorCallback() {
            @Override public void onSuccess(String videoUrl, String audioUrl, String platform) {
                if (!fastDone.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(fastTimeout);
                if (activity.isFinishing() || !loading.isShowing()) return;
                WORKER.execute(() -> {
                    ArrayList<Option> options = new ArrayList<>();
                    Map<String, String> headers = new LinkedHashMap<>();
                    headers.put("Referer", pageUrl);
                    if (MediaStreamVerifier.isPlayableMedia(videoUrl, headers)) {
                        List<HlsVariantExtractor.Variant> variants =
                                HlsVariantExtractor.extract(videoUrl, headers);
                        if (!variants.isEmpty()) {
                            for (int i = variants.size() - 1; i >= 0; i--) {
                                HlsVariantExtractor.Variant v = variants.get(i);
                                if (MediaStreamVerifier.isPlayableMedia(v.url, headers)) {
                                    options.add(new Option(v.label, v.url, v.audioUrl, "Instagram", headers));
                                }
                            }
                        } else {
                            options.add(new Option("جودة المصدر الأصلية", videoUrl, audioUrl, "Instagram", headers));
                        }
                    } else {
                        DownloadDiagnostics.recordExtraction(activity, pageUrl,
                                "أعاد FastMediaExtractor رابطاً غير صالح كوسائط قابلة للتشغيل؛ تم رفضه قبل عرضه.");
                    }
                    MAIN.post(() -> {
                        if (activity.isFinishing() || !loading.isShowing()) return;
                        addPendingOptions(pageUrl, options);
                        DownloadDiagnostics.recordExtraction(activity, pageUrl,
                                "اكتملت الطريقة 3 (FastMediaExtractor)؛ عدد النتائج التي اجتازت فحص الوسائط: " + options.size() + ".");
                        finishPendingOptions(activity, pageUrl, loading, "Instagram");
                    });
                });
            }
            @Override public void onError(String reason) {
                if (!fastDone.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(fastTimeout);
                DownloadDiagnostics.recordExtraction(activity, pageUrl,
                        "فشلت الطريقة 3 (FastMediaExtractor): " + reason);
                if (activity.isFinishing() || !loading.isShowing()) return;
                finishPendingOptions(activity, pageUrl, loading, "Instagram");
            }
        });
    }

    static void startTikTokBrowserCapture(Activity activity, String pageUrl) {
        startTikTokBrowserCapture(activity, pageUrl, null);
    }

    private static void startTikTokBrowserCapture(Activity activity, String pageUrl,
                                                   PreviewListener previewListener) {
        if (activity == null || activity.isFinishing() || pageUrl == null || pageUrl.trim().isEmpty()) return;
        final AlertDialog loading = showExtractionLoading(activity);
        DownloadDiagnostics.recordExtraction(activity, pageUrl,
                "TikTok: استخدام جلسة WebView لالتقاط رابط صالح مع User-Agent وReferer وملفات تعريف الارتباط.");
        TikTokBrowserCapture.show(activity, pageUrl, new TikTokBrowserCapture.Callback() {
            @Override public void onProgress(int attempt, int total, String label) {
                updateExtractionAttempt(loading, attempt, total, label);
            }
            @Override public void onCaptured(List<String> videoUrls, List<Map<String, String>> headersList) {
                if (activity.isFinishing() || videoUrls == null || videoUrls.isEmpty()) return;
                WORKER.execute(() -> {
                    ArrayList<Option> captured = new ArrayList<>();
                    for (int i = 0; i < videoUrls.size(); i++) {
                        String videoUrl = videoUrls.get(i);
                        Map<String, String> headers = headersList != null && i < headersList.size()
                                ? headersList.get(i) : null;
                        if (videoUrl == null || videoUrl.trim().isEmpty()) continue;
                        List<HlsVariantExtractor.Variant> variants =
                                HlsVariantExtractor.extract(videoUrl, headers);
                        if (!variants.isEmpty()) {
                            for (int v = variants.size() - 1; v >= 0; v--) {
                                HlsVariantExtractor.Variant variant = variants.get(v);
                                captured.add(new Option(variant.label, variant.url,
                                        variant.audioUrl, "TikTok", headers));
                            }
                        } else {
                            captured.add(new Option(inferCapturedQuality(videoUrl, i, videoUrls.size()),
                                    videoUrl, null, "TikTok", headers));
                        }
                    }
                    LinkedHashMap<String, Option> unique = new LinkedHashMap<>();
                    for (Option option : captured) unique.put(option.video, option);
                    ArrayList<Option> finalOptions = new ArrayList<>(unique.values());
                    MAIN.post(() -> {
                        if (activity.isFinishing()) return;
                        if (!finalOptions.isEmpty()) {
                            finalOptions.sort((left, right) -> Integer.compare(
                                    qualityRank(right.label), qualityRank(left.label)));
                            Option best = finalOptions.get(0);
                            if (previewListener != null) {
                                previewListener.onPreviewReady("TikTok", "", best.video,
                                        best.audio, best.headers);
                            }
                            addPendingOptions(pageUrl, finalOptions);
                            DownloadDiagnostics.recordExtraction(activity, pageUrl,
                                    "نجح التقاط TikTok من جلسة المتصفح؛ سيتم استخدام نفس ترويسات الجلسة للمعاينة والتنزيل.");
                            finishPendingOptions(activity, pageUrl, loading,
                                    "TikTok", "TikTok WebView", previewListener);
                        } else {
                            tryTikTokNewPipeFallback(activity, pageUrl, loading);
                        }
                    });
                });
            }
            @Override public void onFailed(String hiddenError) {
                if (activity.isFinishing()) return;
                DownloadDiagnostics.recordExtraction(activity, pageUrl,
                        "فشلت الطريقة 1 (المتصفح المخفي): " + hiddenError);
                // Keep the same progress surface; intermediate failures are diagnostics only.
                tryTikTokNewPipeFallback(activity, pageUrl, loading);
            }
        });
    }

    private static void tryTikTokNewPipeFallback(Activity activity, String pageUrl, AlertDialog loading) {
        updateExtractionAttempt(loading, 2, 3, "الطريقة 2: NewPipe");
        YoutubeDirectExtractor.initialize();
        if (!NewPipeDirectExtractor.supportsUrl(pageUrl)) {
            tryTikTokFastFallback(activity, pageUrl, loading);
            return;
        }
        final java.util.concurrent.atomic.AtomicBoolean newPipeDone = new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable newPipeTimeout = () -> {
            if (!newPipeDone.compareAndSet(false, true) || activity.isFinishing()) return;
            DownloadDiagnostics.recordExtraction(activity, pageUrl,
                    "انتهت مهلة الطريقة 2 (NewPipe) دون رد؛ الانتقال للطريقة 3.");
            tryTikTokFastFallback(activity, pageUrl, loading);
        };
        MAIN.postDelayed(newPipeTimeout, 25000L);
        NewPipeDirectExtractor.extractAvailableQualities(pageUrl, false,
                new YoutubeDirectExtractor.QualityCallback() {
            @Override public void onSuccess(List<YoutubeDirectExtractor.QualityOption> qualities) {
                if (!newPipeDone.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(newPipeTimeout);
                if (activity.isFinishing() || !loading.isShowing()) return;
                ArrayList<Option> options = new ArrayList<>();
                for (YoutubeDirectExtractor.QualityOption q : qualities)
                    options.add(new Option(q.quality, q.videoUrl, q.audioUrl, q.title));
                addPendingOptions(pageUrl, options);
                tryTikTokFastFallback(activity, pageUrl, loading);
            }
            @Override public void onError(String reason) {
                if (!newPipeDone.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(newPipeTimeout);
                DownloadDiagnostics.recordExtraction(activity, pageUrl,
                        "فشلت الطريقة 2 (NewPipe): " + reason);
                tryTikTokFastFallback(activity, pageUrl, loading);
            }
        });
    }

    private static void tryTikTokFastFallback(Activity activity, String pageUrl, AlertDialog loading) {
        if (activity.isFinishing() || !loading.isShowing()) return;
        updateExtractionAttempt(loading, 3, 3, "الطريقة 3: FastMediaExtractor");
        DownloadDiagnostics.recordExtraction(activity, pageUrl,
                "جارٍ تنفيذ الطريقة 3 (FastMediaExtractor) بعد تعذر الطريقتين السابقتين.");
        FastMediaExtractor.extractDirectMedia(pageUrl, new FastMediaExtractor.ExtractorCallback() {
            @Override public void onSuccess(String videoUrl, String audioUrl, String platform) {
                if (activity.isFinishing() || !loading.isShowing()) return;
                WORKER.execute(() -> {
                    ArrayList<Option> options = new ArrayList<>();
                    List<HlsVariantExtractor.Variant> variants =
                            HlsVariantExtractor.extract(videoUrl, null);
                    if (!variants.isEmpty()) {
                        for (int i = variants.size() - 1; i >= 0; i--) {
                            HlsVariantExtractor.Variant v = variants.get(i);
                            options.add(new Option(v.label, v.url, v.audioUrl, "TikTok"));
                        }
                    } else if (videoUrl != null && !videoUrl.trim().isEmpty()) {
                        options.add(new Option("جودة المصدر الأصلية", videoUrl, audioUrl, "TikTok"));
                    }
                    MAIN.post(() -> {
                        if (activity.isFinishing() || !loading.isShowing()) return;
                        addPendingOptions(pageUrl, options);
                        finishPendingOptions(activity, pageUrl, loading, "TikTok");
                    });
                });
            }
            @Override public void onError(String reason) {
                DownloadDiagnostics.recordExtraction(activity, pageUrl,
                        "فشلت الطريقة 3 (FastMediaExtractor): " + reason);
                if (activity.isFinishing() || !loading.isShowing()) return;
                finishPendingOptions(activity, pageUrl, loading, "TikTok");
            }
        });
    }

    private static int qualityRank(String label) {
        if (label == null) return 0;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?i)(\\d{3,4})\\s*p").matcher(label);
        if (matcher.find()) try { return Integer.parseInt(matcher.group(1)); }
        catch (Exception ignored) { }
        return 0;
    }

    private static String formatSize(long bytes) {
        if (bytes <= 0) return "غير محدد";
        double mb = bytes / 1048576.0d;
        if (mb >= 1024.0d) return String.format(Locale.ROOT, "%.2f GB", mb / 1024.0d);
        if (mb >= 1.0d) return String.format(Locale.ROOT, "%.1f MB", mb);
        return String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0d);
    }

    private static String inferCapturedQuality(String url, int index, int total) {
        String lower = url == null ? "" : url.toLowerCase(Locale.ROOT);
        java.util.regex.Matcher resolution = java.util.regex.Pattern
                .compile("(?:height|resolution|video_height)[=:_-](\\d{3,4})").matcher(lower);
        if (resolution.find()) return resolution.group(1) + "p";
        java.util.regex.Matcher bitrate = java.util.regex.Pattern
                .compile("(?:bitrate|br|bandwidth)[=:_-](\\d{4,8})").matcher(lower);
        if (bitrate.find()) {
            try {
                long bits = Long.parseLong(bitrate.group(1));
                return String.format(Locale.US, "%.1f Mbps", bits / 1000000.0);
            } catch (Exception ignored) { }
        }
        return total > 1 ? "نسخة مصدر متاحة " + (index + 1) : "جودة المصدر الأصلية";
    }

    private static void showFailure(Activity activity, String pageUrl, String reason) {
        DownloadDiagnostics.recordExtraction(activity, pageUrl, reason);
        new AlertDialog.Builder(activity).setTitle("تعذر استخراج الفيديو")
                .setMessage((reason == null ? "لم يتم العثور على رابط وسائط مباشر." : reason)
                        + "\nتم حفظ تقرير تشخيص يتضمن الرابط والجهاز والشبكة ومرحلة الفشل.")
                .setPositiveButton("إعادة المحاولة", (d, w) -> start(activity, pageUrl))
                .setNeutralButton("نسخ / مشاركة التقرير", (d, w) -> DownloadDiagnostics.showLatest(activity))
                .setNegativeButton("إغلاق", null).show();
    }

    private static void showChooser(Activity activity, String referer, ArrayList<Option> options, String platform) {
        showChooser(activity, referer, options, platform, null, null);
    }

    private static void showChooser(Activity activity, String referer, ArrayList<Option> options, String platform, String successfulEngine) {
        showChooser(activity, referer, options, platform, successfulEngine, null);
    }

    private static void showChooser(Activity activity, String referer, ArrayList<Option> options, String platform, String successfulEngine, PreviewListener previewListener) {
        if (options == null || options.isEmpty()) {
            showFailure(activity, referer, "لم تُرجع المنصة أي جودة قابلة للتنزيل");
            return;
        }
        final int ink = Color.rgb(245, 246, 252);
        final int muted = Color.rgb(174, 178, 194);
        final int accent = Color.rgb(184, 157, 255);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 14), dp(activity, 12), dp(activity, 14), dp(activity, 12));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.rgb(29, 29, 39));
        background.setCornerRadius(dp(activity, 22));
        root.setBackground(background);

        TextView brand = new TextView(activity);
        brand.setText("ABOADAM SHARE  •  " + platform.toUpperCase(Locale.ROOT));
        brand.setTextColor(accent);
        brand.setTextSize(10);
        brand.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        brand.setLetterSpacing(0.08f);
        root.addView(brand, centeredParams());

        TextView heading = new TextView(activity);
        heading.setText("اختيار التنسيق والجودة");
        heading.setTextColor(ink);
        heading.setTextSize(18);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams headingParams = centeredParams();
        headingParams.topMargin = dp(activity, 10);
        root.addView(heading, headingParams);

        TextView hint = new TextView(activity);
        hint.setText("راجع بيانات الوسائط، ثم اختر صيغة الفيديو أو الصوت والجودة المناسبة");
        hint.setTextColor(muted);
        hint.setTextSize(12);
        hint.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams hintParams = centeredParams();
        hintParams.topMargin = dp(activity, 4);
        root.addView(hint, hintParams);

        LinearLayout tabs = new LinearLayout(activity);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(dp(activity, 3), dp(activity, 3), dp(activity, 3), dp(activity, 3));
        tabs.setBackgroundColor(Color.rgb(43, 43, 57));
        LinearLayout.LayoutParams tabsParams = new LinearLayout.LayoutParams(-1, dp(activity, 44));
        tabsParams.topMargin = dp(activity, 12);
        root.addView(tabs, tabsParams);
        TextView videoTab = new TextView(activity);
        videoTab.setText("فيديو");
        videoTab.setContentDescription("عرض صيغ وجودات الفيديو");
        videoTab.setGravity(Gravity.CENTER);
        videoTab.setTextColor(Color.WHITE);
        videoTab.setTextSize(13);
        videoTab.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        videoTab.setBackground(pillBackground(Color.rgb(18, 139, 170), dp(activity, 12)));
        TextView audioTab = new TextView(activity);
        audioTab.setText("صوت MP3");
        audioTab.setContentDescription("عرض خيارات تنزيل الصوت");
        audioTab.setGravity(Gravity.CENTER);
        audioTab.setTextColor(ink);
        audioTab.setTextSize(13);
        audioTab.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        audioTab.setBackground(pillBackground(Color.TRANSPARENT, dp(activity, 12)));
        tabs.addView(videoTab, new LinearLayout.LayoutParams(0, -1, 1));
        tabs.addView(audioTab, new LinearLayout.LayoutParams(0, -1, 1));
        android.widget.ScrollView qualityScroll = new android.widget.ScrollView(activity);
        qualityScroll.setVerticalScrollBarEnabled(false);
        qualityScroll.setFillViewport(false);
        LinearLayout videoResults = new LinearLayout(activity);
        videoResults.setOrientation(LinearLayout.VERTICAL);
        videoResults.setGravity(Gravity.TOP);
        qualityScroll.addView(videoResults, new android.widget.ScrollView.LayoutParams(-1, -2));
        LinearLayout audioPanel = new LinearLayout(activity);
        audioPanel.setOrientation(LinearLayout.VERTICAL);
        audioPanel.setVisibility(View.GONE);
        TextView audioInfo = new TextView(activity);
        audioInfo.setText("اختر تنزيل الصوت فقط. سيُستخرج أفضل مسار صوت متاح من المصدر.");
        audioInfo.setMaxLines(3);
        audioInfo.setTextColor(muted);
        audioInfo.setTextSize(12);
        audioInfo.setGravity(Gravity.RIGHT);
        audioInfo.setPadding(dp(activity, 4), dp(activity, 14), dp(activity, 4), dp(activity, 8));
        audioPanel.addView(audioInfo, centeredParams());
        Runnable showVideoTab = () -> {
            videoResults.setVisibility(View.VISIBLE);
            audioPanel.setVisibility(View.GONE);
            videoTab.setTextColor(Color.WHITE);
            videoTab.setBackground(pillBackground(Color.rgb(18, 139, 170), dp(activity, 12)));
            audioTab.setTextColor(ink);
            audioTab.setBackground(pillBackground(Color.TRANSPARENT, dp(activity, 12)));
        };
        Runnable showAudioTab = () -> {
            videoResults.setVisibility(View.GONE);
            audioPanel.setVisibility(View.VISIBLE);
            audioTab.setTextColor(Color.WHITE);
            audioTab.setBackground(pillBackground(Color.rgb(18, 139, 170), dp(activity, 12)));
            videoTab.setTextColor(ink);
            videoTab.setBackground(pillBackground(Color.TRANSPARENT, dp(activity, 12)));
        };
        videoTab.setOnClickListener(v -> showVideoTab.run());
        audioTab.setOnClickListener(v -> showAudioTab.run());

        // Select only a video URL for the video preview; audio-only streams must never reach VideoView.
        Option previewOption = null;
        int bestPreviewScore = Integer.MIN_VALUE;
        for (Option candidate : options) {
            if (candidate == null || candidate.video == null || candidate.video.trim().isEmpty()) continue;
            String candidateUrl = candidate.video.toLowerCase(Locale.ROOT);
            if (candidateUrl.matches(".*\\.(mp3|m4a|aac|opus|ogg)(\\?.*)?$")) continue;
            int score = 0;
            // The inline VideoView accepts one media URL. Prefer a muxed/self-contained
            // source so its audio track is present; a video-only URL would play silently.
            if (candidate.audio == null || candidate.audio.trim().isEmpty()) score += 100;
            else score -= 80;
            if (candidateUrl.contains(".mp4")) score += 50;
            if (candidateUrl.contains(".m3u8")) score += 35;
            if (candidateUrl.contains(".webm")) score -= 15;
            if (candidateUrl.contains(".mpd")) score -= 25;
            if (score > bestPreviewScore) {
                bestPreviewScore = score;
                previewOption = candidate;
            }
        }
        final Option selectedPreviewOption = previewOption;
        if (previewListener != null) {
            if (previewOption != null) {
                try {
                    previewListener.onPreviewReady(
                            previewOption.title == null ? "" : previewOption.title,
                            PENDING_METADATA.containsKey(referer)
                                    ? PENDING_METADATA.get(referer).thumbnailUrl : "",
                            previewOption.video, previewOption.audio, previewOption.headers);
                } catch (Exception ignored) { }
            }
            ArrayList<Option> retained = new ArrayList<>(options);
            PENDING_OPTIONS.put(referer, retained);
            ArrayList<FormatChoice> choices = new ArrayList<>();
            boolean audioAvailable = PENDING_CAPTURED_AUDIO.containsKey(referer)
                    && !PENDING_CAPTURED_AUDIO.get(referer).isEmpty();
            for (int i = 0; i < retained.size(); i++) {
                Option option = retained.get(i);
                String label = option.label == null || option.label.trim().isEmpty()
                        ? inferCapturedQuality(option.video, i, retained.size()) : option.label.trim();
                String extension = mediaExtension(option.video).toUpperCase(Locale.ROOT);
                String details = label + " • " + (extension.isEmpty() ? "صيغة المصدر" : extension);
                if (option.sourceDetails != null && !option.sourceDetails.trim().isEmpty())
                    details += " • " + option.sourceDetails.trim();
                else if (!label.matches("(?i).*\\d+(?:\\.\\d+)?\\s*(?:KB|MB|GB).*"))
                    details += " • الحجم غير محدد";
                choices.add(new FormatChoice(i, details));
                if (option.audio != null && !option.audio.trim().isEmpty()) audioAvailable = true;
            }
            previewListener.onOptionsReady(choices, audioAvailable);
            return;
        }
        if (previewOption != null) {
            if (previewListener != null) {
                try {
                    previewListener.onPreviewReady(
                            previewOption.title == null ? "" : previewOption.title,
                            PENDING_METADATA.containsKey(referer)
                                    ? PENDING_METADATA.get(referer).thumbnailUrl : "",
                            previewOption.video, previewOption.audio, previewOption.headers);
                } catch (Exception ignored) { }
            }
            LinearLayout previewCard = new LinearLayout(activity);
            previewCard.setOrientation(LinearLayout.VERTICAL);
            previewCard.setPadding(dp(activity, 10), dp(activity, 10), dp(activity, 10), dp(activity, 10));
            GradientDrawable previewBg = new GradientDrawable();
            previewBg.setColor(Color.rgb(39, 39, 52));
            previewBg.setCornerRadius(dp(activity, 16));
            previewCard.setBackground(previewBg);
            LinearLayout.LayoutParams previewCardParams = new LinearLayout.LayoutParams(-1, -2);
            previewCardParams.topMargin = dp(activity, 13);
            root.addView(previewCard, previewCardParams);

            TextView previewTitle = new TextView(activity);
            previewTitle.setText("معاينة الوسائط");
            previewTitle.setContentDescription("اضغط على المعاينة لفتح المشغل الكامل");
            previewTitle.setTextColor(ink);
            previewTitle.setTextSize(13);
            previewTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            previewCard.addView(previewTitle);

            FrameLayout videoFrame = new FrameLayout(activity);
            videoFrame.setBackgroundColor(Color.BLACK);
            LinearLayout.LayoutParams videoFrameParams = new LinearLayout.LayoutParams(-1, dp(activity, 156));
            videoFrameParams.topMargin = dp(activity, 7);
            previewCard.addView(videoFrame, videoFrameParams);
            videoFrame.setFocusable(true);
            videoFrame.setContentDescription("فتح مشغل الفيديو الكامل");
            VideoView videoPreview = new VideoView(activity);
            videoFrame.addView(videoPreview, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
            // Android MediaController creates a separate floating window which can
            // cover the quality chooser. Keep preview controls inside the preview frame.
            TextView previewControl = new TextView(activity);
            previewControl.setText("▶  تشغيل المعاينة");
            previewControl.setTextColor(Color.WHITE);
            previewControl.setTextSize(12);
            previewControl.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            previewControl.setGravity(Gravity.CENTER);
            previewControl.setPadding(dp(activity, 16), dp(activity, 9), dp(activity, 16), dp(activity, 9));
            GradientDrawable controlBg = new GradientDrawable();
            controlBg.setColor(0xCC172333);
            controlBg.setCornerRadius(dp(activity, 20));
            previewControl.setBackground(controlBg);
            FrameLayout.LayoutParams controlParams = new FrameLayout.LayoutParams(-2, -2,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            controlParams.bottomMargin = dp(activity, 12);
            videoFrame.addView(previewControl, controlParams);
            final android.media.MediaPlayer[] previewPlayer = {null};
            previewControl.setOnClickListener(v -> {
                if (videoPreview.isPlaying()) {
                    videoPreview.pause();
                    previewControl.setText("▶  استكمال المعاينة");
                } else {
                    if (previewPlayer[0] != null) previewPlayer[0].setVolume(1.0f, 1.0f);
                    videoPreview.start();
                    previewControl.setText("Ⅱ  إيقاف المعاينة");
                }
            });
            try {
                if (previewOption.headers != null && !previewOption.headers.isEmpty())
                    videoPreview.setVideoURI(Uri.parse(previewOption.video), previewOption.headers);
                else videoPreview.setVideoURI(Uri.parse(previewOption.video));
                videoPreview.setOnPreparedListener(player -> {
                    previewPlayer[0] = player;
                    player.setLooping(false);
                    // Never autoplay a hidden/chooser preview: it caused a short,
                    // unexplained audio burst when the quality list appeared.
                    player.setVolume(0.0f, 0.0f);
                    previewControl.setVisibility(View.VISIBLE);
                    previewControl.setText("▶  تشغيل المعاينة");
                });
                videoPreview.setOnCompletionListener(player ->
                        previewControl.setText("↻  إعادة المعاينة"));
                videoPreview.setOnErrorListener((player, what, extra) -> {
                    previewControl.setText("المعاينة غير مدعومة لهذا المسار");
                    previewControl.setEnabled(false);
                    Toast.makeText(activity, "تعذرت معاينة هذا المسار؛ يمكنك تجربة جودة أخرى.", Toast.LENGTH_LONG).show();
                    return true;
                });
            } catch (Exception previewError) {
                previewControl.setText("المعاينة غير متاحة لهذا المسار");
                previewControl.setEnabled(false);
            }
            TextView previewName = new TextView(activity);
            previewName.setText(previewOption.title == null || previewOption.title.trim().isEmpty()
                    ? "وسائط المصدر" : previewOption.title);
            previewName.setTextColor(ink);
            previewName.setTextSize(12);
            previewName.setOnClickListener(v -> showFullscreenPreviewPlayer(activity, selectedPreviewOption, referer, mediaMetadataFor(referer)));
            previewName.setMaxLines(2);
            LinearLayout.LayoutParams previewNameParams = new LinearLayout.LayoutParams(-1, -2);
            previewNameParams.topMargin = dp(activity, 7);
            previewCard.addView(previewName, previewNameParams);
            videoFrame.setOnClickListener(v -> showFullscreenPreviewPlayer(activity, selectedPreviewOption, referer, mediaMetadataFor(referer)));
            if (previewOption.audio != null && !previewOption.audio.trim().isEmpty()) {
                TextView silentHint = new TextView(activity);
                silentHint.setText("قد تعمل المعاينة بدون صوت لأن الصوت يُنزّل كمسار منفصل.");
                silentHint.setTextColor(muted);
                silentHint.setTextSize(10);
                previewCard.addView(silentHint);
            }
        }

        // Keep internal extractor names and retry details out of the user-facing chooser.
        final AlertDialog[] chooserHolder = new AlertDialog[1];
        final Option[] selectedVideoOption = {null};
        final View[] selectedVideoView = {null};
        EditText outputName = new EditText(activity);
        outputName.setSingleLine(true);
        outputName.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        outputName.setTextColor(ink);
        outputName.setHintTextColor(muted);
        outputName.setTextSize(13);
        outputName.setHint("اسم الملف: {title}_{uploader}_{date}_{id}_{resolution}");
        outputName.setContentDescription("اسم الملف الناتج أو قالب التسمية");
        outputName.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        outputName.setBackground(pillBackground(Color.rgb(35, 39, 54), dp(activity, 12)));
        LinearLayout.LayoutParams outputNameParams = new LinearLayout.LayoutParams(-1, -2);
        outputNameParams.topMargin = dp(activity, 9);
        root.addView(outputName, outputNameParams);

        TextView selectedDetails = new TextView(activity);
        selectedDetails.setText("لم يتم اختيار صيغة بعد. اضغط على إحدى الجودات لعرض التفاصيل.");
        selectedDetails.setTextColor(muted);
        selectedDetails.setTextSize(12);
        selectedDetails.setGravity(Gravity.RIGHT);
        selectedDetails.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        selectedDetails.setBackground(pillBackground(Color.rgb(35, 39, 54), dp(activity, 12)));
        TextView downloadSelected = new TextView(activity);
        downloadSelected.setText("تنزيل الفيديو بالجودة المحددة");
        downloadSelected.setContentDescription("بدء تنزيل الفيديو بعد اختيار الجودة");
        downloadSelected.setTextColor(Color.WHITE);
        downloadSelected.setTextSize(14);
        downloadSelected.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        downloadSelected.setGravity(Gravity.CENTER);
        downloadSelected.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        downloadSelected.setBackground(pillBackground(Color.rgb(91, 72, 151), dp(activity, 14)));
        downloadSelected.setAlpha(0.45f);
        downloadSelected.setEnabled(false);
        LinearLayout currentGridRow = null;
        for (int i = 0; i < options.size(); i++) {
            final Option option = options.get(i);
            LinearLayout item = new LinearLayout(activity);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(activity, 7), dp(activity, 8), dp(activity, 7), dp(activity, 8));
            item.setGravity(Gravity.CENTER);
            item.setMinimumHeight(dp(activity, 82));
            GradientDrawable itemBg = new GradientDrawable();
            itemBg.setColor(Color.rgb(43, 43, 57));
            itemBg.setCornerRadius(dp(activity, 14));
            itemBg.setStroke(dp(activity, 1), Color.rgb(67, 67, 86));
            item.setBackground(itemBg);

            LinearLayout labels = new LinearLayout(activity);
            labels.setOrientation(LinearLayout.VERTICAL);
            TextView quality = new TextView(activity);
            quality.setText(option.label == null || option.label.trim().isEmpty()
                    ? "جودة متاحة" : option.label);
            quality.setTextColor(ink);
            quality.setTextSize(13);
            quality.setGravity(Gravity.CENTER);
            quality.setMaxLines(2);
            quality.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            labels.addView(quality);
            TextView desc = new TextView(activity);
            String sizeText = option.sourceDetails != null && option.sourceDetails.contains("الحجم:")
                    ? option.sourceDetails.substring(option.sourceDetails.indexOf("الحجم:"))
                            .split(" • ")[0] : "الحجم غير محدد";
            desc.setText(sizeText);
            desc.setGravity(Gravity.CENTER);
            desc.setMaxLines(2);
            desc.setTextColor(muted);
            desc.setTextSize(10);
            LinearLayout.LayoutParams descParams = centeredParams();
            descParams.topMargin = dp(activity, 3);
            labels.addView(desc, descParams);
            item.addView(labels, new LinearLayout.LayoutParams(-1, -2));
            if (i % 3 == 0) {
                currentGridRow = new LinearLayout(activity);
                currentGridRow.setOrientation(LinearLayout.HORIZONTAL);
                currentGridRow.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
                rowParams.topMargin = dp(activity, 5);
                videoResults.addView(currentGridRow, rowParams);
            }
            float tileWeight = 1f;
            int remaining = options.size() % 3;
            if (remaining != 0 && i >= options.size() - remaining)
                tileWeight = 3f / remaining;
            LinearLayout.LayoutParams itemParams = new LinearLayout.LayoutParams(0, dp(activity, 78), tileWeight);
            itemParams.leftMargin = dp(activity, 3);
            itemParams.rightMargin = dp(activity, 3);
            currentGridRow.addView(item, itemParams);
            item.setOnClickListener(v -> {
                selectedVideoOption[0] = option;
                String defaultName = option.title == null ? "" : option.title.trim();
                if (outputName.getText().toString().trim().isEmpty()
                        || selectedVideoView[0] == null) outputName.setText(defaultName);
                String extension = mediaExtension(option.video);
                String formatDetails = "الجودة: " +
                        (option.label == null || option.label.trim().isEmpty() ? "غير محددة من المصدر" : option.label) +
                        "\nالامتداد: " + (extension.isEmpty() ? "غير موضح من المصدر" : extension.toUpperCase(Locale.ROOT)) +
                        "\nالصوت: " + (option.audio != null && !option.audio.trim().isEmpty()
                                ? "مسار منفصل سيتم دمجه مع الفيديو" : "ضمن المسار أو غير موضح من المصدر") +
                        "\nالعنوان: " + (option.title == null || option.title.trim().isEmpty()
                                ? "غير متاح" : option.title)
                        + (option.sourceDetails.isEmpty() ? "" : "\nتفاصيل المصدر: " + option.sourceDetails);
                selectedDetails.setText(formatDetails);
                selectedDetails.setContentDescription("تفاصيل الصيغة المختارة: " + formatDetails);
                if (selectedVideoView[0] != null) {
                    GradientDrawable oldBg = new GradientDrawable();
                    oldBg.setColor(Color.rgb(43, 43, 57));
                    oldBg.setCornerRadius(dp(activity, 14));
                    oldBg.setStroke(dp(activity, 1), Color.rgb(67, 67, 86));
                    selectedVideoView[0].setBackground(oldBg);
                }
                GradientDrawable selectedBg = new GradientDrawable();
                selectedBg.setColor(Color.rgb(58, 49, 82));
                selectedBg.setCornerRadius(dp(activity, 14));
                selectedBg.setStroke(dp(activity, 2), accent);
                item.setBackground(selectedBg);
                selectedVideoView[0] = item;
                downloadSelected.setEnabled(true);
                downloadSelected.setAlpha(1f);
            });
        }

        LinearLayout.LayoutParams qualityScrollParams = new LinearLayout.LayoutParams(-1, dp(activity, 210));
        qualityScrollParams.topMargin = dp(activity, 5);
        root.addView(qualityScroll, qualityScrollParams);
        LinearLayout.LayoutParams selectedDownloadParams = new LinearLayout.LayoutParams(-1, -2);
        selectedDownloadParams.topMargin = dp(activity, 8);
        root.addView(downloadSelected, selectedDownloadParams);
        LinearLayout.LayoutParams selectedDetailsParams = new LinearLayout.LayoutParams(-1, -2);
        selectedDetailsParams.topMargin = dp(activity, 8);
        root.addView(selectedDetails, selectedDetailsParams);
        ExtractionResult mediaMetadata = PENDING_METADATA.get(referer);
        if (mediaMetadata != null && (!mediaMetadata.chapters.isEmpty()
                || !mediaMetadata.uploader.isEmpty() || !mediaMetadata.description.isEmpty())) {
            TextView metadataButton = new TextView(activity);
            metadataButton.setText("بيانات المصدر والفصول  •  " + mediaMetadata.chapters.size());
            metadataButton.setTextColor(Color.WHITE);
            metadataButton.setTextSize(13);
            metadataButton.setGravity(Gravity.CENTER);
            metadataButton.setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12));
            metadataButton.setBackground(pillBackground(Color.rgb(58, 67, 92), dp(activity, 12)));
            LinearLayout.LayoutParams metadataParams = new LinearLayout.LayoutParams(-1, -2);
            metadataParams.topMargin = dp(activity, 9);
            root.addView(metadataButton, metadataParams);
            metadataButton.setOnClickListener(v -> {
                StringBuilder details = new StringBuilder();
                if (!mediaMetadata.uploader.isEmpty()) details.append("القناة / الناشر: ").append(mediaMetadata.uploader).append("\n");
                if (!mediaMetadata.uploadDate.isEmpty()) details.append("تاريخ النشر: ").append(mediaMetadata.uploadDate).append("\n");
                if (mediaMetadata.viewCount > 0) details.append("المشاهدات: ").append(mediaMetadata.viewCount).append("\n");
                if (!mediaMetadata.mediaId.isEmpty()) details.append("معرّف المصدر: ").append(mediaMetadata.mediaId).append("\n");
                if (!mediaMetadata.description.isEmpty()) {
                    details.append("\nالوصف:\n").append(mediaMetadata.description, 0,
                            Math.min(mediaMetadata.description.length(), 900)).append("\n");
                }
                if (!mediaMetadata.chapters.isEmpty()) {
                    details.append("\nالفصول المتاحة (معلومات من المصدر):\n");
                    for (ExtractionResult.Chapter chapter : mediaMetadata.chapters) {
                        details.append(formatChapterTimestamp(chapter.startSeconds))
                                .append("  ").append(chapter.title).append("\n");
                    }
                }
                new AlertDialog.Builder(activity).setTitle("بيانات الوسائط")
                        .setMessage(details.toString()).setPositiveButton("إغلاق", null).show();
            });
        }
        List<ExtractionResult.Chapter> validChapters = validChapters(mediaMetadata);
        if (!validChapters.isEmpty()) {
            TextView chapterDownload = new TextView(activity);
            chapterDownload.setText("تنزيل فصل محدد من الفيديو");
            chapterDownload.setTextColor(Color.WHITE);
            chapterDownload.setTextSize(13);
            chapterDownload.setGravity(Gravity.CENTER);
            chapterDownload.setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12));
            chapterDownload.setBackground(pillBackground(Color.rgb(72, 83, 116), dp(activity, 12)));
            LinearLayout.LayoutParams chapterParams = new LinearLayout.LayoutParams(-1, -2);
            chapterParams.topMargin = dp(activity, 8);
            root.addView(chapterDownload, chapterParams);
            chapterDownload.setOnClickListener(v -> {
                String[] chapterLabels = new String[validChapters.size()];
                for (int i = 0; i < validChapters.size(); i++) {
                    ExtractionResult.Chapter chapter = validChapters.get(i);
                    String chapterTitle = chapter.title.trim().isEmpty() ? "فصل بدون عنوان" : chapter.title.trim();
                    chapterLabels[i] = formatChapterTimestamp(chapter.startSeconds) + "  •  " + chapterTitle;
                }
                new AlertDialog.Builder(activity).setTitle("اختر الفصل المراد تنزيله")
                        .setItems(chapterLabels, (dialog, which) -> {
                            if (which < 0 || which >= validChapters.size()) return;
                            Option chosen = selectedVideoOption[0];
                            if (chosen == null || !isAdaptiveManifestUrl(chosen.video)) {
                                Toast.makeText(activity, "اختر صيغة HLS أو DASH أولاً لتنزيل فصل منفصل", Toast.LENGTH_LONG).show();
                                return;
                            }
                            ExtractionResult.Chapter chapter = validChapters.get(which);
                            double chapterEnd = mediaMetadata.durationSeconds > 0
                                    ? Math.min(chapter.endSeconds, (double) mediaMetadata.durationSeconds)
                                    : chapter.endSeconds;
                            if (chapterEnd - chapter.startSeconds < 0.25d) {
                                Toast.makeText(activity, "مدة الفصل غير صالحة للتنزيل", Toast.LENGTH_LONG).show();
                                return;
                            }
                            BrowserFileDownloader.startAdaptiveVideo(activity, chosen.video, referer,
                                    resolveOutputTemplate(outputName.getText().toString(), chosen, mediaMetadata),
                                    chosen.headers, chapter.startSeconds, chapterEnd, chapter.title);
                            if (chooserHolder[0] != null) chooserHolder[0].dismiss();
                        }).setNegativeButton("إلغاء", null).show();
            });
        }
        List<ExtractionResult.Subtitle> subtitleTracks = PENDING_SUBTITLES.get(referer);
        if (subtitleTracks != null && !subtitleTracks.isEmpty()) {
            TextView subtitles = new TextView(activity);
            subtitles.setText("تنزيل الترجمة المتاحة");
            subtitles.setTextColor(Color.WHITE);
            subtitles.setTextSize(13);
            subtitles.setGravity(Gravity.CENTER);
            subtitles.setPadding(dp(activity, 12), dp(activity, 12), dp(activity, 12), dp(activity, 12));
            subtitles.setBackground(pillBackground(Color.rgb(47, 91, 83), dp(activity, 12)));
            LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-1, -2);
            subtitleParams.topMargin = dp(activity, 9);
            root.addView(subtitles, subtitleParams);
            subtitles.setOnClickListener(v -> {
                String[] labels = new String[subtitleTracks.size()];
                for (int i = 0; i < subtitleTracks.size(); i++) {
                    ExtractionResult.Subtitle track = subtitleTracks.get(i);
                    labels[i] = track.language + " • " + track.extension.toUpperCase(Locale.ROOT)
                            + (track.automatic ? " • تلقائية" : " • مرفقة");
                }
                new AlertDialog.Builder(activity).setTitle("اختر ملف الترجمة")
                        .setItems(labels, (dialog, which) -> {
                            if (which < 0 || which >= subtitleTracks.size()) return;
                            ExtractionResult.Subtitle track = subtitleTracks.get(which);
                            String base = options.isEmpty() ? "ترجمة" : options.get(0).title;
                            String name = (base == null || base.trim().isEmpty() ? "ترجمة" : base)
                                    + "_" + track.language;
                            BrowserFileDownloader.start(activity, track.url, "video",
                                    "text/" + track.extension, referer, name, null, null);
                        }).setNegativeButton("إلغاء", null).show();
            });
        }
        downloadSelected.setOnClickListener(v -> {
            Option option = selectedVideoOption[0];
            if (option == null) return;
            if (chooserHolder[0] != null) chooserHolder[0].dismiss();
            String requestedName = outputName.getText() == null ? "" : outputName.getText().toString().trim();
            downloadVideo(activity, referer, option,
                    resolveOutputTemplate(requestedName, option, mediaMetadata));
        });
        TextView audio = new TextView(activity);
        audio.setText("♫     تنزيل صوت فقط  •  MP3");
        audio.setTextColor(Color.WHITE);
        audio.setTextSize(13);
        audio.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        audio.setGravity(Gravity.CENTER);
        audio.setPadding(dp(activity, 10), dp(activity, 10), dp(activity, 10), dp(activity, 10));
        GradientDrawable audioBg = new GradientDrawable();
        audioBg.setColor(Color.rgb(29, 111, 130));
        audioBg.setCornerRadius(dp(activity, 14));
        audio.setBackground(audioBg);
        LinearLayout.LayoutParams audioParams = new LinearLayout.LayoutParams(-1, -2);
        audioParams.topMargin = dp(activity, 8);
        audioPanel.addView(audio, audioParams);
        root.addView(audioPanel, new LinearLayout.LayoutParams(-1, -2));
        audio.setOnClickListener(v -> {
            if (chooserHolder[0] != null) chooserHolder[0].dismiss();
            startAudioExtraction(activity, referer, options);
        });

        TextView manage = new TextView(activity);
        manage.setText("فتح إدارة التنزيلات");
        manage.setContentDescription("عرض التنزيلات الحالية والسابقة");
        manage.setTextColor(muted);
        manage.setTextSize(12);
        manage.setGravity(Gravity.CENTER);
        manage.setPadding(dp(activity, 8), dp(activity, 8), dp(activity, 8), dp(activity, 3));
        root.addView(manage, centeredParams());
        manage.setOnClickListener(v -> DownloadManagerDialog.show(activity, "all", referer));

        // Keep every quality and action reachable on short phone screens.
        android.widget.ScrollView chooserScroll = new android.widget.ScrollView(activity);
        chooserScroll.setFillViewport(true);
        chooserScroll.setClipToPadding(false);
        chooserScroll.addView(root, new ViewGroup.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(activity).setView(chooserScroll).create();
        chooserHolder[0] = dialog;
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            // The reference chooser is a full-height customization screen, not a small modal.
            // Keep system status/navigation bars visible while allowing the content to use the full app area.
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
        }
    }


    private static ExtractionResult mediaMetadataFor(String referer) {
        return referer == null ? null : PENDING_METADATA.get(referer);
    }

    /**
     * Full-screen playback surface modeled on the supplied YTDLnis player reference.
     * Uses the selected source stream and its request headers; all controls operate on
     * the actual VideoView rather than being decorative.
     */
    private static String previewSourceSummary(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return "empty";
        try {
            Uri uri = Uri.parse(rawUrl);
            String path = uri.getPath();
            String host = uri.getHost();
            String suffix = path == null ? "" : path.substring(Math.max(0, path.lastIndexOf('/') + 1));
            int dot = suffix.lastIndexOf('.');
            String extension = dot >= 0 ? suffix.substring(dot + 1) : "no-extension";
            return (host == null ? "unknown-host" : host) + "/" + extension.toLowerCase(Locale.ROOT);
        } catch (Exception ignored) { return "unparseable-url"; }
    }

    @androidx.media3.common.util.UnstableApi
    private static MediaSource createPreviewMediaSource(Activity activity, String url,
            Map<String, String> headers) {
        LinkedHashMap<String, String> safeHeaders = new LinkedHashMap<>();
        if (headers != null) for (Map.Entry<String, String> entry : headers.entrySet()) {
            String key = entry.getKey(), value = entry.getValue();
            if (key == null || value == null || value.isEmpty()
                    || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) continue;
            String lower = key.toLowerCase(Locale.ROOT);
            if ("user-agent".equals(lower) || "referer".equals(lower)
                    || "origin".equals(lower) || "cookie".equals(lower)
                    || "accept".equals(lower) || "accept-language".equals(lower)) {
                safeHeaders.put(key, value);
            }
        }
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(safeHeaders.containsKey("User-Agent")
                        ? safeHeaders.get("User-Agent") : "AboAdam Share")
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(safeHeaders);
        DefaultDataSource.Factory data = new DefaultDataSource.Factory(activity, http);
        MediaItem item = MediaItem.fromUri(url);
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.contains(".m3u8") || lower.contains("/manifest/hls_playlist/")) {
            return new HlsMediaSource.Factory(data).createMediaSource(item);
        }
        if (lower.contains(".mpd")) {
            return new DashMediaSource.Factory(data).createMediaSource(item);
        }
        return new ProgressiveMediaSource.Factory(data).createMediaSource(item);
    }

    @androidx.media3.common.util.UnstableApi
    private static MediaSource createPreviewMediaSource(Activity activity, Option option) {
        MediaSource video = createPreviewMediaSource(activity, option.video, option.headers);
        if (option.audio == null || option.audio.trim().isEmpty()) return video;
        MediaSource audio = createPreviewMediaSource(activity, option.audio, option.headers);
        // YouTube adaptive renditions are separate video/audio URLs. Merge them in
        // Media3 so the preview never tries to decode a video-only stream by itself.
        return new MergingMediaSource(video, audio);
    }

    private static void showFullscreenPreviewPlayer(Activity activity, Option option,
            String referer, ExtractionResult metadata) {
        if (activity == null || activity.isFinishing() || option == null
                || option.video == null || option.video.trim().isEmpty()) return;

        final Dialog playerDialog = new Dialog(activity);
        // Track every attempted Threads stream so a malformed first and second
        // candidate do not prevent trying the remaining captured renditions.
        final java.util.Set<String> attemptedThreadsPreviewSources =
                java.util.concurrent.ConcurrentHashMap.newKeySet();
        attemptedThreadsPreviewSources.add(option.video);
        if (option.audio != null) attemptedThreadsPreviewSources.add(option.audio);
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Color.rgb(29, 29, 39));
        page.setPadding(dp(activity, 10), dp(activity, 12), dp(activity, 10), dp(activity, 10));
        page.setKeepScreenOn(true);

        TextView title = new TextView(activity);
        title.setText(option.title == null || option.title.trim().isEmpty()
                ? "معاينة الفيديو" : option.title);
        title.setTextColor(Color.WHITE);
        title.setTextSize(16);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(2);
        title.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        page.addView(title, new LinearLayout.LayoutParams(-1, dp(activity, 52)));

        FrameLayout videoStage = new FrameLayout(activity);
        videoStage.setBackgroundColor(Color.BLACK);
        LinearLayout.LayoutParams stageParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        stageParams.topMargin = dp(activity, 8);
        page.addView(videoStage, stageParams);
        PlayerView video = new PlayerView(activity);
        video.setUseController(false);
        video.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        videoStage.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        ExoPlayer player = new ExoPlayer.Builder(activity).build();
        video.setPlayer(player);
        videoStage.setContentDescription("منطقة تشغيل الفيديو");

        LinearLayout controls = new LinearLayout(activity);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(activity, 8), dp(activity, 8), dp(activity, 8), dp(activity, 8));
        controls.setBackgroundColor(Color.rgb(18, 18, 23));
        controls.setFocusable(true);
        FrameLayout.LayoutParams controlsParams = new FrameLayout.LayoutParams(-1, -2,
                Gravity.BOTTOM);
        videoStage.addView(controls, controlsParams);

        SeekBar seek = new SeekBar(activity);
        seek.setMax(1000);
        controls.addView(seek, new LinearLayout.LayoutParams(-1, dp(activity, 28)));

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setGravity(Gravity.CENTER);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        controls.addView(buttons, new LinearLayout.LayoutParams(-1, dp(activity, 58)));

        TextView previous = playerControl(activity, "Ⅰ◀", "السابق");
        TextView back15 = playerControl(activity, "↶ 15", "رجوع 15 ثانية");
        TextView playPause = playerControl(activity, "Ⅱ", "إيقاف مؤقت");
        TextView forward15 = playerControl(activity, "15 ↷", "تقديم 15 ثانية");
        TextView next = playerControl(activity, "▶Ⅰ", "التالي");
        TextView settings = playerControl(activity, "⚙", "إعدادات المشغل");
        TextView[] actions = {previous, back15, playPause, forward15, next, settings};
        previous.setContentDescription("العودة إلى بداية الفيديو");
        next.setContentDescription("الانتقال إلى نهاية الفيديو");
        for (TextView action : actions) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1f);
            p.leftMargin = dp(activity, 2);
            p.rightMargin = dp(activity, 2);
            buttons.addView(action, p);
        }

        LinearLayout timeline = new LinearLayout(activity);
        timeline.setGravity(Gravity.CENTER_VERTICAL);
        timeline.setOrientation(LinearLayout.HORIZONTAL);
        TextView elapsed = new TextView(activity);
        elapsed.setTextColor(Color.WHITE);
        elapsed.setTextSize(12);
        elapsed.setText("00:00");
        TextView duration = new TextView(activity);
        duration.setTextColor(Color.rgb(180, 182, 194));
        duration.setTextSize(12);
        duration.setText("00:00");
        timeline.addView(elapsed, new LinearLayout.LayoutParams(0, -2, 1f));
        timeline.addView(duration);
        controls.addView(timeline);

        LinearLayout footer = new LinearLayout(activity);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(activity, 4), dp(activity, 10), dp(activity, 4), dp(activity, 2));
        TextView videoAction = playerControl(activity, "▣  فيديو", "تنزيل الفيديو");
        TextView audioAction = playerControl(activity, "♫  صوت", "تنزيل الصوت");
        footer.addView(videoAction, new LinearLayout.LayoutParams(0, dp(activity, 48), 1f));
        footer.addView(audioAction, new LinearLayout.LayoutParams(0, dp(activity, 48), 1f));
        page.addView(footer);

        playerDialog.setContentView(page);
        playerDialog.setCancelable(true);
        playerDialog.setCanceledOnTouchOutside(false);
        playerDialog.show();
        Window window = playerDialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            window.setStatusBarColor(Color.rgb(12, 12, 16));
            window.setNavigationBarColor(Color.rgb(12, 12, 16));
        }

        final boolean[] repeatEnabled = {false};
        final Runnable[] updater = new Runnable[1];
        updater[0] = new Runnable() {
            @Override public void run() {
                if (!playerDialog.isShowing()) return;
                try {
                    long total = player.getDuration();
                    long current = player.getCurrentPosition();
                    if (total > 0) {
                        seek.setProgress(Math.max(0, Math.min(1000, (int) ((current * 1000L) / total))));
                        duration.setText(formatPlayerTime((int) Math.min(Integer.MAX_VALUE, total)));
                        elapsed.setText(formatPlayerTime((int) Math.min(Integer.MAX_VALUE, current)));
                    }
                } catch (Exception ignored) { }
                MAIN.postDelayed(this, 450L);
            }
        };
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) elapsed.setText(formatPlayerTime(
                        (int) Math.min(Integer.MAX_VALUE, player.getDuration() * (progress / 1000f))));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                long total = player.getDuration();
                if (total > 0) {
                    long target = (long) (total * (bar.getProgress() / 1000f));
                    player.seekTo(Math.max(0L, Math.min(total, target)));
                }
            }
        });
        playPause.setOnClickListener(v -> {
            if (player.isPlaying()) {
                player.pause();
                playPause.setText("▶");
                playPause.setContentDescription("تشغيل");
            } else {
                player.play();
                playPause.setText("Ⅱ");
                playPause.setContentDescription("إيقاف مؤقت");
            }
        });
        back15.setOnClickListener(v -> player.seekTo(Math.max(0L, player.getCurrentPosition() - 15000L)));
        forward15.setOnClickListener(v -> {
            long total = player.getDuration();
            if (total > 0) player.seekTo(Math.min(total, player.getCurrentPosition() + 15000L));
        });
        previous.setOnClickListener(v -> player.seekTo(0L));
        next.setOnClickListener(v -> {
            long total = player.getDuration();
            if (total > 0) player.seekTo(total);
        });
        settings.setOnClickListener(v -> new AlertDialog.Builder(activity)
                .setTitle("إعدادات المشغل")
                 .setItems(new String[]{"إعادة تشغيل الفيديو", "إيقاف المعاينة",
                        repeatEnabled[0] ? "إلغاء التكرار" : "تكرار الفيديو", "معلومات الصيغة"}, (d, which) -> {
                    if (which == 0) { player.seekTo(0L); player.play(); playPause.setText("Ⅱ"); }
                    else if (which == 1) { player.pause(); playPause.setText("▶"); }
                    else if (which == 2) {
                        repeatEnabled[0] = !repeatEnabled[0];
                        player.setRepeatMode(repeatEnabled[0] ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
                        Toast.makeText(activity, repeatEnabled[0] ? "تم تفعيل تكرار الفيديو" : "تم إيقاف تكرار الفيديو", Toast.LENGTH_SHORT).show();
                    } else {
                        StringBuilder info = new StringBuilder();
                        info.append("العنوان: ").append(metadata == null ? option.title : metadata.title);
                        info.append("\nالجودة: ").append(option.label == null || option.label.trim().isEmpty() ? "غير محددة" : option.label);
                        info.append("\nالصيغة: ").append(mediaExtension(option.video).toUpperCase(Locale.ROOT));
                        if (metadata != null) {
                            if (metadata.durationSeconds > 0) info.append("\nالمدة: ").append(formatPlayerTime((int) Math.min(Integer.MAX_VALUE, metadata.durationSeconds * 1000L)));
                            if (!metadata.uploader.isEmpty()) info.append("\nالناشر: ").append(metadata.uploader);
                            if (!metadata.uploadDate.isEmpty()) info.append("\nتاريخ النشر: ").append(metadata.uploadDate);
                            if (metadata.viewCount > 0) info.append("\nالمشاهدات: ").append(metadata.viewCount);
                            if (!metadata.mediaId.isEmpty()) info.append("\nمعرّف المصدر: ").append(metadata.mediaId);
                            if (!metadata.chapters.isEmpty()) info.append("\nالفصول: ").append(metadata.chapters.size());
                            if (!metadata.subtitles.isEmpty()) info.append("\nالترجمات: ").append(metadata.subtitles.size());
                        }
                        new AlertDialog.Builder(activity).setTitle("معلومات الفيديو والصيغة")
                                .setMessage(info.toString()).setPositiveButton("إغلاق", null).show();
                    }
                }).show());
        videoAction.setOnClickListener(v -> {
            playerDialog.dismiss();
            downloadVideo(activity, referer, option,
                    resolveOutputTemplate(option.title, option, metadata));
        });
        audioAction.setOnClickListener(v -> {
            playerDialog.dismiss();
            startAudioExtraction(activity, referer, PENDING_OPTIONS.get(referer));
        });
        player.addListener(new Player.Listener() {
            @Override public void onPlaybackStateChanged(int playbackState) {
                if (!playerDialog.isShowing()) return;
                if (playbackState == Player.STATE_READY) {
                    playPause.setEnabled(true);
                    playPause.setText("Ⅱ");
                    MAIN.removeCallbacks(updater[0]);
                    MAIN.post(updater[0]);
                } else if (playbackState == Player.STATE_ENDED) {
                    playPause.setText("↻");
                    playPause.setContentDescription("إعادة تشغيل الفيديو");
                    seek.setProgress(1000);
                }
            }
            @Override public void onPlayerError(PlaybackException error) {
                String errorText = error.getErrorCodeName() + " • "
                        + (error.getMessage() == null ? "no details" : error.getMessage());
                DownloadDiagnostics.recordExtraction(activity, referer,
                        "فشل تشغيل معاينة Media3: " + errorText
                                + "؛ المصدر=" + previewSourceSummary(option.video)
                                + "؛ المحرك=" + (option.sourceEngine == null ? "غير محدد" : option.sourceEngine)
                                + "؛ التفاصيل=" + option.sourceDetails);
                // Threads capture can return more than one CDN candidate. A captured
                // request is not necessarily a complete, muxed MP4; try the next
                // distinct candidate once instead of leaving the preview permanently broken.
                if (isThreadsPage(referer)) {
                    ArrayList<Option> candidates = PENDING_OPTIONS.get(referer);
                    ArrayList<Option> remainingCandidates = new ArrayList<>();
                    if (candidates != null) synchronized (candidates) {
                        for (Option candidate : candidates) {
                            if (candidate == null || candidate.video == null
                                    || candidate.video.trim().isEmpty()
                                    || attemptedThreadsPreviewSources.contains(candidate.video)
                                    || candidate.video.equals(option.audio)) continue;
                            remainingCandidates.add(candidate);
                        }
                    }
                    Option fallback = null;
                    if (candidates != null) synchronized (candidates) {
                        for (Option candidate : candidates) {
                            if (candidate == null || candidate.video == null
                                    || candidate.video.trim().isEmpty()
                                    || candidate.video.equals(option.audio)) continue;
                            if (attemptedThreadsPreviewSources.add(candidate.video)) {
                                fallback = candidate;
                                break;
                            }
                        }
                    }
                    if (fallback != null) {
                        final Option retry = fallback;
                        DownloadDiagnostics.recordExtraction(activity, referer,
                                "فشلت معاينة Threads؛ تجربة مرشح إضافي رقم "
                                        + (attemptedThreadsPreviewSources.size() - 1)
                                        + "؛ المتبقي قبل المحاولة=" + remainingCandidates.size()
                                        + "؛ المحرك=" + (retry.sourceEngine == null ? "غير محدد" : retry.sourceEngine)
                                        + "؛ المصدر=" + previewSourceSummary(retry.video));
                        try {
                            player.setMediaSource(createPreviewMediaSource(activity, retry));
                            player.prepare();
                            player.play();
                            playPause.setEnabled(true);
                            Toast.makeText(activity, "جاري تجربة مصدر معاينة بديل…", Toast.LENGTH_SHORT).show();
                            return;
                        } catch (Exception retryError) {
                            DownloadDiagnostics.recordExtraction(activity, referer,
                                    "تعذر تجهيز مرشح Threads البديل: "
                                            + retryError.getClass().getSimpleName() + " • "
                                            + (retryError.getMessage() == null ? "" : retryError.getMessage()));
                        }
                    } else {
                        DownloadDiagnostics.recordExtraction(activity, referer,
                                "فشلت معاينة Threads؛ لا توجد مرشحات فيديو إضافية غير مجرّبة.");
                    }
                }
                playPause.setText("▶");
                playPause.setEnabled(false);
                Toast.makeText(activity, "تعذّر تشغيل المعاينة؛ تم تسجيل تفاصيل المصدر وتجربة البديل إن توفر.", Toast.LENGTH_LONG).show();
            }
        });
        try {
            player.setMediaSource(createPreviewMediaSource(activity, option));
            player.setVolume(1.0f);
            player.prepare();
            player.play();
        } catch (Exception error) {
            DownloadDiagnostics.recordExtraction(activity, referer,
                    "تعذر تجهيز مصدر معاينة Media3: " + error.getClass().getSimpleName()
                            + " • " + (error.getMessage() == null ? "" : error.getMessage()));
            Toast.makeText(activity, "رابط المعاينة غير صالح.", Toast.LENGTH_LONG).show();
            playerDialog.dismiss();
        }
        playerDialog.setOnDismissListener(d -> {
            MAIN.removeCallbacks(updater[0]);
            try { player.release(); } catch (Exception ignored) { }
        });
    }

    private static TextView playerControl(Activity activity, String label, String description) {
        TextView control = new TextView(activity);
        control.setText(label);
        control.setTextColor(Color.WHITE);
        control.setTextSize(14);
        control.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        control.setGravity(Gravity.CENTER);
        control.setBackground(pillBackground(Color.rgb(43, 43, 57), dp(activity, 13)));
        control.setContentDescription(description);
        control.setFocusable(true);
        return control;
    }

    private static String formatPlayerTime(int milliseconds) {
        if (milliseconds < 0) milliseconds = 0;
        int seconds = milliseconds / 1000;
        int hours = seconds / 3600;
        int minutes = (seconds / 60) % 60;
        int remainder = seconds % 60;
        return hours > 0 ? String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, remainder)
                : String.format(Locale.ROOT, "%02d:%02d", minutes, remainder);
    }

    private static String mediaExtension(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return "";
        try {
            String path = Uri.parse(rawUrl).getPath();
            if (path == null) return "";
            int dot = path.lastIndexOf('.');
            if (dot < 0 || dot == path.length() - 1) return "";
            String extension = path.substring(dot + 1).toLowerCase(Locale.ROOT);
            return extension.matches("[a-z0-9]{2,6}") ? extension : "";
        } catch (Exception ignored) { return ""; }
    }

    private static Map<String, String> youtubeMediaHeaders(String pageUrl) {
        LinkedHashMap<String, String> headers = new LinkedHashMap<>();
        String agent = YoutubeDirectExtractor.getStreamUserAgent();
        if (agent != null && !agent.trim().isEmpty()) headers.put("user-agent", agent.trim());
        headers.put("referer", pageUrl == null || pageUrl.trim().isEmpty() ? "https://www.youtube.com/" : pageUrl.trim());
        headers.put("origin", "https://www.youtube.com");
        headers.put("accept", "*/*");
        headers.put("accept-language", "ar,en-US;q=0.9,en;q=0.8");
        return headers;
    }

    private static boolean isYoutubeUrl(String url) {
        try {
            String host = Uri.parse(url).getHost();
            return host != null && (host.equalsIgnoreCase("youtu.be")
                    || host.equalsIgnoreCase("youtube.com")
                    || host.toLowerCase(Locale.ROOT).endsWith(".youtube.com")
                    || host.equalsIgnoreCase("youtube-nocookie.com"));
        } catch (Exception ignored) { return false; }
    }

    private static void startAudioExtraction(Activity activity, String referer, List<Option> videoOptions) {
        if (activity == null || activity.isFinishing()) return;
        if (!AUDIO_EXTRACTION_ACTIVE.add(referer)) {
            Toast.makeText(activity, "جاري جمع جودات الصوت بالفعل…", Toast.LENGTH_SHORT).show();
            return;
        }
        startAudioExtraction(activity, referer, videoOptions, true);
    }

    private static void startAudioExtraction(Activity activity, String referer, List<Option> videoOptions,
                                              boolean showChooser) {
        if (activity == null || activity.isFinishing()) return;
        // A direct "audio only" entry point may not pass the chooser's local
        // video list. Threads WebView capture stores its streams in PENDING_OPTIONS;
        // recover them here before attempting page-level extractors (yt-dlp does not
        // support Threads URLs and cannot discover audio from the share wrapper).
        if (isThreadsPage(referer) && (videoOptions == null || videoOptions.isEmpty())) {
            ArrayList<Option> pendingVideo = PENDING_OPTIONS.get(referer);
            if (pendingVideo != null) {
                synchronized (pendingVideo) {
                    videoOptions = new ArrayList<>(pendingVideo);
                }
                DownloadDiagnostics.recordExtraction(activity, referer,
                        "Threads audio: استعادة " + videoOptions.size()
                                + " مسار فيديو ملتقط من جلسة WebView لاستخدامه كمدخل لاستخراج الصوت.");
            }
        }
        final AlertDialog loading = showExtractionLoading(activity);
        updateExtractionAttempt(loading, 1, isYoutubeUrl(referer) ? 4 : 3,
                "الطريقة 1: الصوت الملتقط من جلسة المتصفح");
        final ArrayList<YoutubeDirectExtractor.QualityOption> found = new ArrayList<>();
        // Audio engines run concurrently; share only thread-safe URL/header collections.
        Map<String, Map<String, String>> previousHeaders = PENDING_AUDIO_HEADERS.get(referer);
        Map<String, Map<String, String>> capturedHeaders =
                java.util.Collections.synchronizedMap(new LinkedHashMap<>());
        if (previousHeaders != null) synchronized (previousHeaders) {
            capturedHeaders.putAll(previousHeaders);
        }
        ArrayList<YoutubeDirectExtractor.QualityOption> capturedAudio = PENDING_CAPTURED_AUDIO.get(referer);
        if (capturedAudio != null) synchronized (capturedAudio) { found.addAll(capturedAudio); }
        final java.util.Set<String> seen = java.util.concurrent.ConcurrentHashMap.newKeySet();
        for (YoutubeDirectExtractor.QualityOption option : found)
            if (option != null && option.videoUrl != null) seen.add(option.videoUrl);
        if (videoOptions != null) for (Option option : videoOptions) {
            if (option == null || option.audio == null || option.audio.trim().isEmpty()) continue;
            if (seen.add(option.audio)) found.add(new YoutubeDirectExtractor.QualityOption(
                    option.audio, null, option.title, "صوت منفصل من المصدر"));
            if (option.headers != null)
                capturedHeaders.put(option.audio, new LinkedHashMap<>(option.headers));
        }
        if (isThreadsPage(referer) && videoOptions != null && !videoOptions.isEmpty()) {
            // Keep standalone audio first, but always offer a muxed-video fallback.
            // This handles Threads posts whose captured player exposes no separate audio URL.
            appendMuxedVideoAudioFallback(videoOptions, found, seen, capturedHeaders);
            PENDING_AUDIO_HEADERS.put(referer, capturedHeaders);
            if (!found.isEmpty()) {
                DownloadDiagnostics.recordExtraction(activity, referer,
                        "Threads: تم تجهيز المسارات الملتقطة؛ استكمال FastMediaExtractor قبل عرض جميع خيارات الصوت.");
            }
        }
        final List<Option> audioVideoOptions = videoOptions;
        final Map<String, Map<String, String>> audioHeadersForFallback = capturedHeaders;
        ArrayList<String> audioEngines = new ArrayList<>();
        List<String> enabledEngines = ExtractorSettingsDialog.enabledOrderForUrl(activity, referer);
        for (String engine : enabledEngines) {
            if ("yt_dlp".equals(engine) || "newpipe".equals(engine)
                    || "youtube_native".equals(engine) || "fast".equals(engine)) {
                audioEngines.add(engine);
            }
        }
        DownloadDiagnostics.recordExtraction(activity, referer,
                "تشغيل محركات الصوت المفعّلة بالتوازي: " + audioEngines
                        + "؛ دمج النتائج وإزالة الروابط المكررة قبل العرض.");
        if (audioEngines.isEmpty()) {
            if (found.isEmpty() && audioVideoOptions != null && !audioVideoOptions.isEmpty()) {
                appendVideoAudioConversionFallback(audioVideoOptions, found, seen, audioHeadersForFallback);
            }
            PENDING_AUDIO_HEADERS.put(referer, audioHeadersForFallback);
            finishAudioExtraction(activity, referer, loading, found, audioHeadersForFallback, showChooser);
            return;
        }
        java.util.concurrent.atomic.AtomicInteger remaining =
                new java.util.concurrent.atomic.AtomicInteger(audioEngines.size());
        for (String engine : audioEngines) {
            final java.util.concurrent.atomic.AtomicBoolean engineFinished =
                    new java.util.concurrent.atomic.AtomicBoolean(false);
            final Runnable[] timeout = new Runnable[1];
            Runnable engineDone = () -> {
                if (!engineFinished.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(timeout[0]);
                if (remaining.decrementAndGet() == 0) {
                    MAIN.post(() -> {
                        if (activity.isFinishing() || !loading.isShowing()) return;
                        if (found.isEmpty() && audioVideoOptions != null && !audioVideoOptions.isEmpty()) {
                            appendVideoAudioConversionFallback(audioVideoOptions, found, seen,
                                    audioHeadersForFallback);
                        }
                        PENDING_AUDIO_HEADERS.put(referer, audioHeadersForFallback);
                        DownloadDiagnostics.recordExtraction(activity, referer,
                                "اكتمل تشغيل محركات الصوت بالتوازي؛ عدد المسارات الفريدة: " + found.size());
                        finishAudioExtraction(activity, referer, loading, found, audioHeadersForFallback, showChooser);
                    });
                }
            };
            timeout[0] = () -> {
                DownloadDiagnostics.recordExtraction(activity, referer,
                        "انتهت مهلة المحرك الصوتي " + engine + "؛ بقية المحركات مستمرة.");
                engineDone.run();
            };
            MAIN.postDelayed(timeout[0], "yt_dlp".equals(engine) ? 18000L : 14000L);
            if ("yt_dlp".equals(engine)) {
                extractAudioWithYtDlp(activity, referer, loading, found, seen,
                        audioHeadersForFallback, engineDone);
            } else if ("newpipe".equals(engine)) {
                extractAudioWithNewPipe(activity, referer, loading, found, seen, engineDone);
            } else if ("youtube_native".equals(engine)) {
                extractAudioWithYoutube(activity, referer, loading, found, seen, engineDone);
            } else if ("fast".equals(engine)) {
                extractAudioWithFastMedia(activity, referer, loading, found, seen,
                        audioHeadersForFallback, engineDone);
            }
        }
    }

    private static void appendMuxedVideoAudioFallback(List<Option> videoOptions,
            ArrayList<YoutubeDirectExtractor.QualityOption> found, java.util.Set<String> seen,
            Map<String, Map<String, String>> capturedHeaders) {
        appendVideoAudioConversionFallback(videoOptions, found, seen, capturedHeaders);
    }

    private static void appendVideoAudioConversionFallback(List<Option> videoOptions,
            ArrayList<YoutubeDirectExtractor.QualityOption> found, java.util.Set<String> seen,
            Map<String, Map<String, String>> capturedHeaders) {
        if (videoOptions == null || found == null) return;
        for (Option option : videoOptions) {
            if (option == null || option.video == null || option.video.trim().isEmpty()) continue;
            if (option.audio != null && !option.audio.trim().isEmpty()) continue;
            if (!seen.add(option.video)) continue;
            if (capturedHeaders != null && option.headers != null)
                capturedHeaders.put(option.video, new LinkedHashMap<>(option.headers));
            found.add(new YoutubeDirectExtractor.QualityOption(option.video, null,
                    option.title == null ? "فيديو المصدر" : option.title,
                    "تحويل من الفيديو إلى MP3 عبر FFmpeg"));
            return;
        }
    }

    private static void extractAudioWithYtDlp(Activity activity, String referer, AlertDialog loading,
            ArrayList<YoutubeDirectExtractor.QualityOption> found, java.util.Set<String> seen,
            Map<String, Map<String, String>> capturedHeaders, Runnable next) {
        if (activity == null || activity.isFinishing() || loading == null || !loading.isShowing()) return;
        // This engine is launched concurrently with the other enabled audio extractors.
        WORKER.execute(() -> YtDlpPackageEngine.extract(activity, referer,
                new YtDlpPackageEngine.Callback() {
            @Override public void onProgress(String stage) {
                DownloadDiagnostics.recordExtraction(activity, referer, "yt-dlp audio: " + stage);
            }
            @Override public void onSuccess(ExtractionResult result) {
                int added = 0;
                for (ExtractionResult.Format format : result.formats) {
                    if (format == null) continue;
                    String audioUrl = format.audioOnly ? format.url : format.audioUrl;
                    if (audioUrl == null || audioUrl.trim().isEmpty() || !seen.add(audioUrl)) continue;
                    synchronized (found) {
                        found.add(new YoutubeDirectExtractor.QualityOption(audioUrl, null,
                                result.title, "yt-dlp • " + format.label));
                    }
                    if (capturedHeaders != null && format.headers != null && !format.headers.isEmpty())
                        capturedHeaders.put(audioUrl, new LinkedHashMap<>(format.headers));
                    added++;
                }
                final int addedCount = added;
                MAIN.post(() -> {
                    if (activity.isFinishing() || !loading.isShowing()) return;
                    if (addedCount > 0) {
                        PENDING_AUDIO_HEADERS.put(referer, capturedHeaders);
                        DownloadDiagnostics.recordExtraction(activity, referer,
                                "نجح yt-dlp في تجهيز " + addedCount
                                        + " مسار صوت؛ استكمال بقية المحركات لجمع الجودات غير المكررة.");
                    } else {
                        DownloadDiagnostics.recordExtraction(activity, referer,
                                "yt-dlp لم يُرجع مسار صوت مستقل؛ تجربة المحرك التالي.");
                    }
                    next.run();
                });
            }
            @Override public void onPlaylist(String title,
                    List<YtDlpPackageEngine.PlaylistEntry> entries, boolean limited) {
                MAIN.post(next);
            }
            @Override public void onFailure(String reason) {
                DownloadDiagnostics.recordExtraction(activity, referer, "فشل yt-dlp audio: " + reason);
                MAIN.post(next);
            }
        }));
    }

    private static void extractAudioWithNewPipe(Activity activity, String referer, AlertDialog loading,
            ArrayList<YoutubeDirectExtractor.QualityOption> found, java.util.Set<String> seen, Runnable next) {
        if (!NewPipeDirectExtractor.supportsUrl(referer)) { next.run(); return; }
        // This engine is launched concurrently with the other enabled audio extractors.
        final java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable timeout = () -> {
            if (done.compareAndSet(false, true)) next.run();
        };
        MAIN.postDelayed(timeout, 7500L);
        NewPipeDirectExtractor.extractAvailableQualities(referer, true,
                new YoutubeDirectExtractor.QualityCallback() {
            @Override public void onSuccess(List<YoutubeDirectExtractor.QualityOption> options) {
                if (!done.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(timeout);
                if (options != null) for (YoutubeDirectExtractor.QualityOption option : options)
                    if (option != null && option.videoUrl != null && seen.add(option.videoUrl))
                        synchronized (found) { found.add(option); }
                MAIN.post(next);
            }
            @Override public void onError(String reason) {
                if (!done.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(timeout);
                DownloadDiagnostics.recordExtraction(activity, referer,
                        "فشل NewPipe في استخراج الصوت: " + reason);
                MAIN.post(next);
            }
        });
    }

    private static void extractAudioWithYoutube(Activity activity, String referer, AlertDialog loading,
            ArrayList<YoutubeDirectExtractor.QualityOption> found, java.util.Set<String> seen, Runnable next) {
        if (!isYoutubeUrl(referer)) { next.run(); return; }
        // This engine is launched concurrently with the other enabled audio extractors.
        final java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable timeout = () -> {
            if (done.compareAndSet(false, true)) next.run();
        };
        MAIN.postDelayed(timeout, 12000L);
        YoutubeDirectExtractor.initialize();
        YoutubeDirectExtractor.extractAvailableAudioQualities(referer,
                new YoutubeDirectExtractor.QualityCallback() {
            @Override public void onSuccess(List<YoutubeDirectExtractor.QualityOption> options) {
                if (!done.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(timeout);
                if (options != null) for (YoutubeDirectExtractor.QualityOption option : options)
                    if (option != null && option.videoUrl != null && seen.add(option.videoUrl))
                        synchronized (found) { found.add(option); }
                MAIN.post(next);
            }
            @Override public void onError(String reason) {
                if (!done.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(timeout);
                DownloadDiagnostics.recordExtraction(activity, referer,
                        "فشل YouTube Direct في استخراج الصوت: " + reason);
                MAIN.post(next);
            }
        });
    }

    private static void extractAudioWithFastMedia(Activity activity, String referer, AlertDialog loading,
            ArrayList<YoutubeDirectExtractor.QualityOption> found, java.util.Set<String> seen,
            Map<String, Map<String, String>> capturedHeaders, Runnable next) {
        if (activity.isFinishing() || !loading.isShowing()) { next.run(); return; }
        // This engine is launched concurrently with the other enabled audio extractors.
        final java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable timeout = () -> {
            if (done.compareAndSet(false, true)) {
                DownloadDiagnostics.recordExtraction(activity, referer,
                        "انتهت مهلة FastMediaExtractor للصوت؛ عرض المسارات التي جُمعت حتى الآن.");
                next.run();
            }
        };
        MAIN.postDelayed(timeout, 10000L);
        FastMediaExtractor.extractDirectMedia(referer, new FastMediaExtractor.ExtractorCallback() {
            @Override public void onSuccess(String videoUrl, String audioUrl, String platform) {
                if (!done.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(timeout);
                if (audioUrl != null && !audioUrl.trim().isEmpty() && seen.add(audioUrl))
                    synchronized (found) {
                        found.add(new YoutubeDirectExtractor.QualityOption(audioUrl, null,
                                platform == null ? "صوت المصدر" : platform, "صوت المصدر"));
                    }
                MAIN.post(next);
            }
            @Override public void onError(String reason) {
                if (!done.compareAndSet(false, true)) return;
                MAIN.removeCallbacks(timeout);
                DownloadDiagnostics.recordExtraction(activity, referer,
                        "فشل FastMediaExtractor في استخراج الصوت: " + reason);
                MAIN.post(next);
            }
        });
    }

    private static void finishAudioExtraction(Activity activity, String referer, AlertDialog loading,
            ArrayList<YoutubeDirectExtractor.QualityOption> found,
            Map<String, Map<String, String>> capturedHeaders, boolean showChooser) {
        AUDIO_EXTRACTION_ACTIVE.remove(referer);
        if (activity == null || activity.isFinishing()) return;
        if (loading != null && loading.isShowing()) loading.dismiss();
        if (found.isEmpty()) {
            DownloadDiagnostics.recordExtraction(activity, referer,
                    "لم تعثر طرق استخراج الصوت الثلاث على مسار صوت مستقل صالح.");
            if (showChooser)
                Toast.makeText(activity, "لم يتم العثور على مسار صوت مستقل قابل للتنزيل", Toast.LENGTH_LONG).show();
            return;
        }
        ArrayList<YoutubeDirectExtractor.QualityOption> cached = new ArrayList<>(found);
        cached.sort((left, right) -> Integer.compare(
                audioBitrate(right == null ? "" : right.quality),
                audioBitrate(left == null ? "" : left.quality)));
        PENDING_AUDIO_OPTIONS.put(referer, cached);
        if (showChooser) showAudioQualityChooser(activity, referer, cached, capturedHeaders);
    }

    private static int audioBitrate(String quality) {
        if (quality == null) return 0;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(\\d{2,5})\\s*(?:kbps|kbit)", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(quality);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    private static void showAudioQualityChooser(Activity activity, String referer,
            List<YoutubeDirectExtractor.QualityOption> audioOptions,
            Map<String, Map<String, String>> capturedHeaders) {
        if (audioOptions == null || audioOptions.isEmpty()) {
            DownloadDiagnostics.recordExtraction(activity, referer, "لم يوفر المصدر أي جودة صوت MP3");
            Toast.makeText(activity, "لا توجد جودات صوت متاحة", Toast.LENGTH_LONG).show();
            return;
        }
        final int[] selectedIndex = {-1};
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        root.setBackgroundColor(Color.rgb(17, 24, 39));

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(activity);
        title.setText("جودات الصوت");
        title.setTextColor(Color.rgb(245, 246, 252));
        title.setTextSize(18);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(activity, 42), 1f));
        TextView close = new TextView(activity);
        close.setText("×");
        close.setTextSize(24);
        close.setTextColor(Color.rgb(210, 216, 230));
        close.setGravity(Gravity.CENTER);
        close.setBackground(pillBackground(Color.rgb(43, 54, 75), dp(activity, 10)));
        header.addView(close, new LinearLayout.LayoutParams(dp(activity, 38), dp(activity, 38)));
        root.addView(header);

        TextView subtitle = new TextView(activity);
        subtitle.setText(audioOptions.size() + " مسار صوت • مرتبة حسب الجودة ومعدل البت");
        subtitle.setTextColor(Color.rgb(174, 184, 202));
        subtitle.setTextSize(11);
        root.addView(subtitle, new LinearLayout.LayoutParams(-1, dp(activity, 28)));

        android.widget.ScrollView scroll = new android.widget.ScrollView(activity);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        android.widget.GridLayout grid = new android.widget.GridLayout(activity);
        grid.setColumnCount(2);
        grid.setUseDefaultMargins(false);
        scroll.addView(grid, new android.widget.ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        for (int i = 0; i < audioOptions.size(); i++) {
            final int index = i;
            YoutubeDirectExtractor.QualityOption option = audioOptions.get(i);
            LinearLayout tile = new LinearLayout(activity);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(activity, 7), dp(activity, 8), dp(activity, 7), dp(activity, 8));
            tile.setBackground(pillBackground(Color.rgb(36, 49, 70), dp(activity, 12)));

            TextView quality = new TextView(activity);
            quality.setText(option.quality == null || option.quality.trim().isEmpty()
                    ? "مسار صوت متاح" : option.quality.trim());
            quality.setTextColor(Color.rgb(245, 246, 252));
            quality.setTextSize(13);
            quality.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            quality.setGravity(Gravity.CENTER);
            quality.setMaxLines(1);
            tile.addView(quality, new LinearLayout.LayoutParams(-1, -2));

            String name = option.title == null || option.title.trim().isEmpty()
                    ? "صوت من المصدر" : option.title.trim();
            String format = audioFormatFromUrl(option.videoUrl);
            TextView meta = new TextView(activity);
            meta.setText(name + " • " + format + " • " + (i + 1) + "/" + audioOptions.size());
            meta.setTextColor(Color.rgb(174, 184, 202));
            meta.setTextSize(9);
            meta.setGravity(Gravity.CENTER);
            meta.setMaxLines(2);
            LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
            metaParams.topMargin = dp(activity, 4);
            tile.addView(meta, metaParams);

            android.widget.GridLayout.LayoutParams tileParams =
                    new android.widget.GridLayout.LayoutParams();
            tileParams.width = 0;
            tileParams.height = dp(activity, 78);
            tileParams.columnSpec = android.widget.GridLayout.spec(i % 2, 1f);
            tileParams.rowSpec = android.widget.GridLayout.spec(i / 2);
            tileParams.setMargins(dp(activity, 3), dp(activity, 3),
                    dp(activity, 3), dp(activity, 3));
            grid.addView(tile, tileParams);
            tile.setOnClickListener(v -> {
                selectedIndex[0] = index;
                for (int j = 0; j < grid.getChildCount(); j++)
                    grid.getChildAt(j).setBackground(pillBackground(
                            j == index ? Color.rgb(74, 65, 119) : Color.rgb(36, 49, 70),
                            dp(activity, 12)));
            });
        }

        EditText outputName = new EditText(activity);
        outputName.setSingleLine(true);
        outputName.setTextColor(Color.rgb(245, 246, 252));
        outputName.setHintTextColor(Color.rgb(174, 184, 202));
        outputName.setTextSize(12);
        outputName.setHint("اسم ملف الصوت (اختياري)");
        outputName.setPadding(dp(activity, 12), dp(activity, 8),
                dp(activity, 12), dp(activity, 8));
        outputName.setBackground(pillBackground(Color.rgb(36, 49, 70), dp(activity, 10)));
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-1, dp(activity, 44));
        nameParams.topMargin = dp(activity, 7);
        root.addView(outputName, nameParams);

        TextView download = new TextView(activity);
        download.setText("تنزيل الصوت المحدد");
        download.setTextColor(Color.WHITE);
        download.setTextSize(14);
        download.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        download.setGravity(Gravity.CENTER);
        download.setBackground(pillBackground(Color.rgb(18, 139, 170), dp(activity, 12)));
        LinearLayout.LayoutParams downloadParams = new LinearLayout.LayoutParams(-1, dp(activity, 46));
        downloadParams.topMargin = dp(activity, 7);
        root.addView(download, downloadParams);

        AlertDialog dialog = new AlertDialog.Builder(activity).setView(root).create();
        close.setOnClickListener(v -> dialog.dismiss());
        download.setOnClickListener(v -> {
            int index = selectedIndex[0];
            if (index < 0 || index >= audioOptions.size()) {
                Toast.makeText(activity, "اختر جودة الصوت أولًا", Toast.LENGTH_SHORT).show();
                return;
            }
            YoutubeDirectExtractor.QualityOption selected = audioOptions.get(index);
            String audioUrl = selected.videoUrl;
            Map<String, String> headers = capturedHeaders == null ? null : capturedHeaders.get(audioUrl);
            if (headers == null) headers = isYoutubeUrl(referer)
                    ? youtubeMediaHeaders(referer) : java.util.Collections.emptyMap();
            String requestedName = outputName.getText() == null ? "" : outputName.getText().toString().trim();
            String finalName = resolveOutputTemplate(requestedName,
                    new Option("", "", null, selected.title), PENDING_METADATA.get(referer));
            dialog.dismiss();
            BrowserFileDownloader.startMp3(activity, audioUrl, referer, finalName, headers);
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
        }
    }

    private static String audioFormatFromUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return "صيغة غير محددة";
        try {
            String path = Uri.parse(rawUrl).getLastPathSegment();
            if (path != null) {
                int dot = path.lastIndexOf('.');
                if (dot >= 0 && dot < path.length() - 1) {
                    String extension = path.substring(dot + 1).replaceAll("[^A-Za-z0-9]", "");
                    if (!extension.isEmpty() && extension.length() <= 8)
                        return extension.toUpperCase(Locale.ROOT);
                }
            }
        } catch (Exception ignored) { }
        String lower = rawUrl.toLowerCase(Locale.ROOT);
        if (lower.contains("mime=audio%2fwebm") || lower.contains("mime=audio/webm")) return "WEBM";
        if (lower.contains("mime=audio%2fmp4") || lower.contains("mime=audio/mp4")) return "M4A";
        return "صيغة المصدر";
    }

    private static boolean isAdaptiveManifestUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return false;
        try {
            String path = Uri.parse(rawUrl).getPath();
            if (path == null) return false;
            String lowerPath = path.toLowerCase(Locale.ROOT);
            return lowerPath.endsWith(".m3u8") || lowerPath.endsWith(".mpd");
        } catch (Exception ignored) {
            return false;
        }
    }

    private static List<ExtractionResult.Chapter> validChapters(ExtractionResult metadata) {
        ArrayList<ExtractionResult.Chapter> valid = new ArrayList<>();
        if (metadata == null || metadata.chapters == null) return valid;
        for (ExtractionResult.Chapter chapter : metadata.chapters) {
            if (chapter == null || !Double.isFinite(chapter.startSeconds)
                    || !Double.isFinite(chapter.endSeconds) || chapter.startSeconds < 0.0d
                    || chapter.endSeconds - chapter.startSeconds < 0.25d) continue;
            if (metadata.durationSeconds > 0 && chapter.startSeconds >= metadata.durationSeconds) continue;
            valid.add(chapter);
        }
        return valid;
    }

    private static String formatChapterTimestamp(double seconds) {
        long millis = Math.max(0L, Math.round(seconds * 1000.0));
        long hours = millis / 3600000L;
        long minutes = (millis / 60000L) % 60L;
        long wholeSeconds = (millis / 1000L) % 60L;
        long fraction = millis % 1000L;
        return hours > 0
                ? String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", hours, minutes, wholeSeconds, fraction)
                : String.format(Locale.ROOT, "%02d:%02d.%03d", minutes, wholeSeconds, fraction);
    }

    private static String resolveOutputTemplate(String template, Option option, ExtractionResult metadata) {
        if (template == null || template.trim().isEmpty()) return option == null ? "" : option.title;
        String title = option == null || option.title == null ? "" : option.title;
        String uploader = metadata == null ? "" : metadata.uploader;
        String date = metadata == null ? "" : metadata.uploadDate;
        String id = metadata == null ? "" : metadata.mediaId;
        String duration = metadata == null ? "" : String.valueOf(metadata.durationSeconds);
        String resolution = "";
        if (option != null && option.label != null) {
            java.util.regex.Matcher match = java.util.regex.Pattern.compile("(\\d{3,4}p)").matcher(option.label);
            if (match.find()) resolution = match.group(1);
        }
        return template.trim().replace("{title}", title).replace("{uploader}", uploader)
                .replace("{date}", date).replace("{id}", id).replace("{duration}", duration)
                .replace("{resolution}", resolution);
    }

    private static void downloadVideo(Activity activity, String referer, Option option) {
        downloadVideo(activity, referer, option, option == null ? null : option.title);
    }

    private static void downloadVideo(Activity activity, String referer, Option option, String outputTitle) {
        if (option == null || option.video == null) return;
        String finalTitle = outputTitle == null || outputTitle.trim().isEmpty()
                ? option.title : outputTitle.trim();
        if (finalTitle != null && finalTitle.length() > 180)
            finalTitle = finalTitle.substring(0, 180).trim();
        boolean adaptive = isAdaptiveManifestUrl(option.video);
        if (adaptive) {
            BrowserFileDownloader.startAdaptiveVideo(activity, option.video, referer, finalTitle, option.headers);
        } else if (option.audio != null && !option.audio.trim().isEmpty()) {
            BrowserFileDownloader.startMux(activity, option.video, option.audio, referer, finalTitle,
                    null, option.headers);
        } else {
            BrowserFileDownloader.start(activity, option.video, "video", "video/mp4",
                    referer, finalTitle, null, option.headers);
        }
    }
}
