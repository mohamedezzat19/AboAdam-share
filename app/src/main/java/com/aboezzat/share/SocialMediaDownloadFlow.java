package com.aboezzat.share;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Reuses the proven Receiver/Cast extraction paths for links shared into AboAdam Share. */
final class SocialMediaDownloadFlow {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORKER = Executors.newFixedThreadPool(2);

    private static final class Option {
        final String label, video, audio, title;
        Option(String label, String video, String audio, String title) {
            this.label = label; this.video = video; this.audio = audio; this.title = title;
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
                    || host.equals("threads.com") || host.endsWith(".threads.com");
        } catch (Exception ignored) { return false; }
    }

    static void start(Activity activity, String pageUrl) {
        if (activity == null || activity.isFinishing()) return;
        if (!isSupportedPage(pageUrl)) {
            Toast.makeText(activity, "رابط المنصة غير مدعوم", Toast.LENGTH_LONG).show();
            return;
        }
        final AlertDialog loading = showExtractionLoading(activity);
        String host = Uri.parse(pageUrl).getHost();
        boolean youtube = host != null && (host.equalsIgnoreCase("youtu.be")
                || host.toLowerCase(Locale.ROOT).endsWith("youtube.com")
                || host.equalsIgnoreCase("youtube-nocookie.com"));
        if (youtube) {
            YoutubeDirectExtractor.extractAvailableQualities(pageUrl, new YoutubeDirectExtractor.QualityCallback() {
                @Override public void onSuccess(List<YoutubeDirectExtractor.QualityOption> qualities) {
                    if (activity.isFinishing()) return;
                    loading.dismiss();
                    ArrayList<Option> options = new ArrayList<>();
                    for (YoutubeDirectExtractor.QualityOption q : qualities) {
                        options.add(new Option(q.quality, q.videoUrl, q.audioUrl, q.title));
                    }
                    showChooser(activity, pageUrl, options, "YouTube");
                }
                @Override public void onError(String reason) {
                    if (activity.isFinishing()) return;
                    loading.dismiss();
                    showFailure(activity, pageUrl, reason);
                }
            });
            return;
        }

        // Initialize the same NewPipe registry used by Receiver, then expose
        // every real rendition for services it supports (other than YouTube).
        YoutubeDirectExtractor.initialize();
        if (NewPipeDirectExtractor.supportsUrl(pageUrl)) {
            NewPipeDirectExtractor.extractAvailableQualities(pageUrl, false,
                    new YoutubeDirectExtractor.QualityCallback() {
                @Override public void onSuccess(List<YoutubeDirectExtractor.QualityOption> qualities) {
                    if (activity.isFinishing()) return;
                    loading.dismiss();
                    ArrayList<Option> options = new ArrayList<>();
                    for (YoutubeDirectExtractor.QualityOption q : qualities)
                        options.add(new Option(q.quality, q.videoUrl, q.audioUrl, q.title));
                    showChooser(activity, pageUrl, options, "NewPipe");
                }
                @Override public void onError(String reason) {
                    if (activity.isFinishing()) return;
                    loading.dismiss();
                    showFailure(activity, pageUrl, reason);
                }
            });
            return;
        }

        FastMediaExtractor.extractDirectMedia(pageUrl, new FastMediaExtractor.ExtractorCallback() {
            @Override public void onSuccess(String videoUrl, String audioUrl, String platform) {
                if (videoUrl == null || videoUrl.trim().isEmpty()) {
                    if (!activity.isFinishing()) { loading.dismiss(); showFailure(activity, pageUrl, "لم يتم العثور على رابط فيديو صالح"); }
                    return;
                }
                WORKER.execute(() -> {
                    ArrayList<Option> options = new ArrayList<>();
                    String title = platform == null ? "وسائط" : platform;
                    if (videoUrl.toLowerCase(Locale.ROOT).contains(".m3u8")) {
                        List<HlsVariantExtractor.Variant> variants = HlsVariantExtractor.extract(videoUrl, null);
                        for (HlsVariantExtractor.Variant variant : variants) {
                            options.add(new Option(variant.label, variant.url,
                                    variant.audioUrl == null ? audioUrl : variant.audioUrl, title));
                        }
                    }
                    if (options.isEmpty()) {
                        String quality = videoUrl.toLowerCase(Locale.ROOT).contains(".mpd")
                                ? "جودة تلقائية • DASH" : "أفضل جودة متاحة";
                        options.add(new Option(quality, videoUrl, audioUrl, title));
                    }
                    MAIN.post(() -> {
                        if (activity.isFinishing()) return;
                        loading.dismiss();
                        showChooser(activity, pageUrl, options, title);
                    });
                });
            }
            @Override public void onError(String error) {
                if (activity.isFinishing()) return;
                loading.dismiss();
                showFailure(activity, pageUrl, error);
            }
        });
    }

    // Modern extraction overlay with an elapsed-time counter.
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
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setPadding(dp(activity, 14), dp(activity, 11), dp(activity, 14), dp(activity, 11));
        GradientDrawable statusBg = new GradientDrawable();
        statusBg.setColor(panel);
        statusBg.setCornerRadius(dp(activity, 14));
        status.setBackground(statusBg);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = dp(activity, 20);
        root.addView(status, statusParams);

        TextView stage = new TextView(activity);
        stage.setText("المرحلة الحالية: تحليل صفحة المصدر");
        stage.setTextColor(Color.WHITE);
        stage.setTextSize(12);
        stage.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        status.addView(stage, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView elapsed = new TextView(activity);
        elapsed.setText("00:00");
        elapsed.setTextColor(accent);
        elapsed.setTextSize(13);
        elapsed.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        status.addView(elapsed);

        TextView footer = new TextView(activity);
        footer.setText("ستظهر خيارات الفيديو وMP3 تلقائيًا عند اكتمال الاستخراج");
        footer.setTextColor(muted);
        footer.setTextSize(11);
        footer.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams footerParams = centeredParams();
        footerParams.topMargin = dp(activity, 15);
        root.addView(footer, footerParams);

        AlertDialog dialog = new AlertDialog.Builder(activity).setView(root).create();
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        final long started = android.os.SystemClock.elapsedRealtime();
        final Runnable tick = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing()) return;
                long seconds = Math.max(0, (android.os.SystemClock.elapsedRealtime() - started) / 1000);
                elapsed.setText(String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60));
                MAIN.postDelayed(this, 1000);
            }
        };
        dialog.setOnDismissListener(d -> MAIN.removeCallbacks(tick));
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setLayout(Math.min(dp(activity, 360), activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 36)),
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
        MAIN.post(tick);
        return dialog;
    }

    private static LinearLayout.LayoutParams centeredParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        return params;
    }

    private static int dp(Activity activity, int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static void showFailure(Activity activity, String pageUrl, String reason) {
        DownloadDiagnostics.recordExtraction(activity, pageUrl, reason);
        new AlertDialog.Builder(activity).setTitle("تعذر استخراج الفيديو")
                .setMessage((reason == null ? "لم يتم العثور على رابط وسائط مباشر." : reason)
                        + "\\nتم حفظ تقرير تشخيص يتضمن الرابط والجهاز والشبكة ومرحلة الفشل.")
                .setPositiveButton("إعادة المحاولة", (d, w) -> start(activity, pageUrl))
                .setNeutralButton("نسخ / مشاركة التقرير", (d, w) -> DownloadDiagnostics.showLatest(activity))
                .setNegativeButton("إغلاق", null).show();
    }

    private static void showChooser(Activity activity, String referer, ArrayList<Option> options, String platform) {
        if (options == null || options.isEmpty()) {
            showFailure(activity, referer, "لم تُرجع المنصة أي جودة قابلة للتنزيل");
            return;
        }
        Option first = options.get(0);
        String[] labels = new String[options.size()];
        for (int i = 0; i < options.size(); i++) labels[i] = "فيديو • " + options.get(i).label;
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(platform + " • اختر صيغة التنزيل")
                .setItems(labels, (d, which) -> downloadVideo(activity, referer, options.get(which)))
                .setNeutralButton("تنزيل صوت MP3", (d, w) -> {
                    if ("YouTube".equals(platform)) {
                        YoutubeDirectExtractor.extractAvailableAudioQualities(referer,
                                new YoutubeDirectExtractor.QualityCallback() {
                            @Override public void onSuccess(List<YoutubeDirectExtractor.QualityOption> audioOptions) {
                                String[] audioLabels = new String[audioOptions.size()];
                                for (int i = 0; i < audioOptions.size(); i++)
                                    audioLabels[i] = "MP3 • " + audioOptions.get(i).quality;
                                new AlertDialog.Builder(activity).setTitle("اختر جودة الصوت")
                                        .setItems(audioLabels, (ad, index) -> BrowserFileDownloader.startMp3(
                                                activity, audioOptions.get(index).videoUrl, referer,
                                                audioOptions.get(index).title))
                                        .setNegativeButton("إغلاق", null).show();
                            }
                            @Override public void onError(String reason) {
                                Toast.makeText(activity, reason, Toast.LENGTH_LONG).show();
                            }
                        });
                    } else if (NewPipeDirectExtractor.supportsUrl(referer)) {
                        NewPipeDirectExtractor.extractAvailableQualities(referer, true,
                                new YoutubeDirectExtractor.QualityCallback() {
                            @Override public void onSuccess(List<YoutubeDirectExtractor.QualityOption> audioOptions) {
                                String[] audioLabels = new String[audioOptions.size()];
                                for (int i = 0; i < audioOptions.size(); i++)
                                    audioLabels[i] = "MP3 • " + audioOptions.get(i).quality;
                                new AlertDialog.Builder(activity).setTitle("اختر جودة الصوت")
                                        .setItems(audioLabels, (ad, index) -> BrowserFileDownloader.startMp3(
                                                activity, audioOptions.get(index).videoUrl, referer,
                                                audioOptions.get(index).title))
                                        .setNegativeButton("إغلاق", null).show();
                            }
                            @Override public void onError(String reason) {
                                Toast.makeText(activity, reason, Toast.LENGTH_LONG).show();
                            }
                        });
                    } else {
                        String audio = first.audio == null || first.audio.trim().isEmpty() ? first.video : first.audio;
                        BrowserFileDownloader.startMp3(activity, audio, referer, first.title);
                    }
                })
                .setPositiveButton("إدارة التنزيلات", (d, w) -> DownloadManagerDialog.show(activity, "all", referer))
                .setNegativeButton("إغلاق", null).create();
        dialog.show();
    }

    private static void downloadVideo(Activity activity, String referer, Option option) {
        if (option == null || option.video == null) return;
        boolean adaptive = option.video.toLowerCase(Locale.ROOT).contains(".m3u8")
                || option.video.toLowerCase(Locale.ROOT).contains(".mpd");
        if (adaptive) {
            BrowserFileDownloader.startAdaptiveVideo(activity, option.video, referer, option.title);
        } else if (option.audio != null && !option.audio.trim().isEmpty()) {
            BrowserFileDownloader.startMux(activity, option.video, option.audio, referer, option.title);
        } else {
            BrowserFileDownloader.start(activity, option.video, "video", "video/mp4", referer, option.title, null);
        }
    }
}
