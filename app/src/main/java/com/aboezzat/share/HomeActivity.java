package com.aboezzat.share;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.Comparator;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.provider.MediaStore;
import android.database.Cursor;
import android.widget.GridLayout;
import android.provider.DocumentsContract;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.KeyEvent;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;
import android.widget.Toast;

import com.aboezzat.share.transfer.TransferForegroundService;
import com.aboezzat.share.transfer.TransferLanClient;
import com.aboezzat.share.transfer.NfcTapReader;
import com.aboezzat.share.transfer.WebShareServer;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;

import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import android.app.DownloadManager;
import android.os.Environment;

/**
 * New AboAdam Share experience. This screen replaces the legacy browser-first
 * home with a focused send/receive workflow designed for phones and TV remotes.
 */
public final class HomeActivity extends Activity {
    private static final int PICK_FILES = 7101;
    private static final int PICK_FOLDER = 7103;
    private static final int PICK_WEB_FILES = 7104;
    private static final int PICK_QR_IMAGE = 7106;
    private static final int PICK_VIDEO_FALLBACK = 7107;
    static final int PICK_YTDLP_COOKIES = 7110;
    private static final int REQUEST_NOTIFICATIONS = 7102;
    private static final int REQUEST_MEDIA_PERMISSIONS = 7105;
    private String pendingMediaKind = "";
    private static final int BG = Color.rgb(16, 29, 53);
    private static final int SURFACE = Color.rgb(19, 28, 48);
    private static final int SURFACE_2 = Color.rgb(25, 38, 63);
    private static final int TEXT = Color.WHITE;
    private static final int MUTED = Color.rgb(164, 179, 202);
    private static final int CYAN = Color.rgb(45, 212, 235);
    private static final int BLUE = Color.rgb(71, 119, 255);
    private static final int GREEN = Color.rgb(49, 211, 151);

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService mediaExecutor = Executors.newFixedThreadPool(2);
    private LinearLayout page;
    private LinearLayout root;
    private ScrollView pageScroll;
    private LinearLayout bottomNav;
    private boolean downloaderMode;
    private LinearLayout linkPreviewCard;
    private ImageView linkPreviewImage;
    private TextView linkPreviewPlaceholder;
    private TextView linkPreviewTitle;
    private TextView linkPreviewDuration;
    private LinearLayout extractedPreviewCard;
    private SeekBar previewSeekBar;
    private TextView previewTimeText;
    private TextView previewDurationText;
    private TextView previewPlayPauseButton;
    private TextView previewMuteButton;
    private ExoPlayer previewPlayer;
    private PlayerView extractedPreviewPlayerView;
    private boolean previewMuted;
    private boolean previewRepeatEnabled;
    private String previewAudioUrl = "";
    private String previewTitleValue = "";
    private String previewSourceUrl = "";
    private TextView previewVideoTitleBelow;
    private TextView previewSourceBelow;
    private final Runnable previewProgressUpdater = new Runnable() {
        @Override public void run() {
            if (previewPlayer == null || previewSeekBar == null) return;
            try {
                long duration = previewPlayer.getDuration();
                long position = previewPlayer.getCurrentPosition();
                if (duration > 0 && duration < Integer.MAX_VALUE) {
                    previewSeekBar.setMax((int) duration);
                    previewSeekBar.setProgress((int) Math.min(position, duration));
                    previewDurationText.setText(formatPreviewTime((int) duration));
                }
                previewTimeText.setText(formatPreviewTime((int) Math.max(0, position)));
                if (previewPlayer.isPlaying()) previewHandler.postDelayed(this, 400L);
            } catch (Exception ignored) { }
        }
    };
    private TextView extractedPreviewTitle;
    private TextView extractedPreviewSource;
    private String activePreviewKey = "";
    private TextView previewPlayButton;
    private View previewTransportControls;
    private View previewBottomControls;
    private final Runnable previewControlsHide = () -> {
        if (previewTransportControls != null) previewTransportControls.setVisibility(View.GONE);
        if (previewBottomControls != null) previewBottomControls.setVisibility(View.GONE);
    };
    private LinearLayout qualityOptionsPanel;
    private EditText downloaderUrlInput;
    private android.animation.ValueAnimator previewPulseAnimator;
    private String previewMediaUrl = "";
    private java.util.Map<String, String> previewMediaHeaders = java.util.Collections.emptyMap();

    private String previewRequestedUrl = "";
    private final Handler previewHandler = new Handler(Looper.getMainLooper());
    private final Runnable previewTask = new Runnable() {
        @Override public void run() {
            if (linkPreviewCard == null || !downloaderMode) return;
            View tag = linkPreviewCard.getTag() instanceof View ? (View) linkPreviewCard.getTag() : null;
            if (tag instanceof EditText) loadLinkPreview(((EditText) tag).getText().toString().trim());
        }
    };
    private final LruCache<String, Bitmap> thumbnailCache = new LruCache<>(32);
    private final Set<String> thumbnailLoading = ConcurrentHashMap.newKeySet();
    private TextView connectionText;
    private TransferProgressDialog senderTransferDialog;
    private TransferProgressDialog receiverTransferDialog;
    private AlertDialog receiveQrDialog;
    private NsdManager radarManager;
    private NsdManager.DiscoveryListener radarListener;
    private AlertDialog radarDialog;
    private LinearLayout radarDevices;
    private final java.util.HashSet<String> radarResolving = new java.util.HashSet<>();
    private final java.util.HashSet<String> radarResolved = new java.util.HashSet<>();
    private TextView selectedText;
    private final ArrayList<Uri> selectedUris = new ArrayList<>();
    private final ArrayList<String> selectedNames = new ArrayList<>();
    private String activeInvite = "";
    private TransferLanClient sender;
    private WebShareServer webShareServer;
    private boolean receiverRegistered;
    private NfcTapReader activeNfcTapReader;

    private final BroadcastReceiver transferEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null || !TransferForegroundService.ACTION_EVENT.equals(intent.getAction())) return;
            String type = intent.getStringExtra(TransferForegroundService.EXTRA_TYPE);
            if ("started".equals(type)) {
                String host = intent.getStringExtra("host");
                int port = intent.getIntExtra("port", 0);
                activeInvite = intent.getStringExtra("invite");
                setConnection("جهازك جاهز للاستقبال • " + host, true);
                showReceiveDialog(host, port, activeInvite);
            } else if ("progress".equals(type)) {
                long done = intent.getLongExtra("received", 0);
                long total = intent.getLongExtra("total", 0);
                String path = intent.getStringExtra("detail");
                boolean complete = intent.getBooleanExtra("complete", false);
                if (receiveQrDialog != null && receiveQrDialog.isShowing()) receiveQrDialog.dismiss();
                activeInvite = "";
                updateProgress(done, total, path == null ? "جارٍ استقبال الملفات" : "استقبال: " + path, complete);
            } else if ("error".equals(type)) {
                String message = intent.getStringExtra("detail");
                setConnection(message == null ? "تعذّر تشغيل الاستقبال" : message, false);
                showTransferErrorReport("تشغيل الاستقبال", new java.io.IOException(
                        message == null ? "تعذّر تشغيل الاستقبال" : message), activeInvite);
            } else if ("stopped".equals(type)) {
                setConnection("الاستقبال متوقف", false);
            }
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        BrowserFileDownloader.recoverInterrupted(getApplicationContext());
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        buildHome();
        new AppUpdater(this).checkForUpdate(false);
        refreshReceiverState();
        handlePairIntent(getIntent());
        handleIncomingFiles(getIntent());
        handleScheduledDownloadIntent(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handlePairIntent(intent);
        handleIncomingFiles(intent);
        handleScheduledDownloadIntent(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        registerTransferEvents();
        refreshReceiverState();
    }

    @Override protected void onPause() {
        if (activeNfcTapReader != null) {
            activeNfcTapReader.stop();
            activeNfcTapReader = null;
        }
        unregisterTransferEvents();
        // Do not leave the inline preview audio session playing behind another screen.
        if (previewPlayer != null) {
            try { previewPlayer.pause(); } catch (Exception ignored) { }
            previewPlayPauseButton.setText("▶");
            previewHandler.removeCallbacks(previewProgressUpdater);
        }
        super.onPause();
    }

    @Override public void onBackPressed() {
        if (downloaderDrawer != null && downloaderDrawer.isShowing()) {
            downloaderDrawer.dismiss();
            return;
        }
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        // The foreground work service owns the transfer lifetime; closing this UI
        // must not cancel an active sender or shut down its background worker.
        mediaExecutor.shutdown();
        if (downloaderDrawer != null) {
            try { downloaderDrawer.dismiss(); } catch (Exception ignored) { }
            downloaderDrawer = null;
        }
        previewHandler.removeCallbacks(previewTask);
        stopPreviewPulse();
        releasePreviewPlayer();
        if (activeNfcTapReader != null) { activeNfcTapReader.stop(); activeNfcTapReader = null; }
        if (webShareServer != null) webShareServer.close();
        super.onDestroy();
    }

    private void registerTransferEvents() {
        if (receiverRegistered) return;
        IntentFilter filter = new IntentFilter(TransferForegroundService.ACTION_EVENT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(transferEvents, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(transferEvents, filter);
        receiverRegistered = true;
    }

    private void unregisterTransferEvents() {
        if (!receiverRegistered) return;
        try { unregisterReceiver(transferEvents); } catch (Exception ignored) { }
        receiverRegistered = false;
    }

    private void buildHome() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(18), dp(16), dp(18), dp(18));
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        pageScroll = new ScrollView(this) {
            @Override public boolean onInterceptTouchEvent(android.view.MotionEvent event) {
                return !downloaderMode && super.onInterceptTouchEvent(event);
            }
            @Override public boolean onTouchEvent(android.view.MotionEvent event) {
                return !downloaderMode && super.onTouchEvent(event);
            }
        };
        pageScroll.setFillViewport(true);
        pageScroll.setClipToPadding(false);
        pageScroll.setVerticalScrollBarEnabled(false);
        pageScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        pageScroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        pageScroll.addView(page, new ScrollView.LayoutParams(-1, -2));
        root.addView(pageScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        bottomNav = new LinearLayout(this);
        root.addView(bottomNav, params(-1, 62, 0, 0, 0, 0));
        setContentView(root);
        switchHomeMode(false);
    }

    private void switchHomeMode(boolean downloader) {
        downloaderMode = downloader;
        page.setMinimumHeight(0);
        page.setGravity(Gravity.TOP);
        page.setPadding(dp(18), dp(16), dp(18), dp(18));
        page.setLayoutDirection(downloader ? View.LAYOUT_DIRECTION_LTR : View.LAYOUT_DIRECTION_RTL);
        page.removeAllViews();
        if (downloader) buildDownloaderHome();
        else buildShareHome();
        bottomNav.removeAllViews();
        // Keep Share and Download actions visible in both modes.
        bottomNav.setVisibility(View.VISIBLE);
        bottomNav.setOrientation(LinearLayout.HORIZONTAL);
        bottomNav.setGravity(Gravity.CENTER);
        bottomNav.setPadding(dp(8), dp(7), dp(8), dp(7));
        bottomNav.setBackground(round(SURFACE, 0, Color.rgb(42, 57, 83)));
        bottomNav.addView(navItem("المشاركة", R.drawable.ic_share_send,
                () -> switchHomeMode(false)), new LinearLayout.LayoutParams(0, -1, 1));
        bottomNav.addView(navItem("التنزيل", R.drawable.ic_share_download,
                () -> switchHomeMode(true)), new LinearLayout.LayoutParams(0, -1, 1));
    }

    private void buildShareHome() {
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setOrientation(LinearLayout.HORIZONTAL);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_share_phone);
        logo.setPadding(dp(10), dp(10), dp(10), dp(10));
        logo.setBackground(roundGradient(new int[]{Color.rgb(40, 120, 240), Color.rgb(31, 93, 210)}, 14));
        top.addView(logo, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setPadding(dp(10), 0, 0, 0);
        brand.addView(text("AboAdam Share", 19, TEXT, true));
        brand.addView(text("مشاركة ملفاتك وإدارتها بسهولة", 11, MUTED, false));
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));

        ImageView settings = new ImageView(this);
        settings.setImageResource(R.drawable.ic_share_settings);
        settings.setPadding(dp(10), dp(10), dp(10), dp(10));
        settings.setBackground(round(SURFACE_2, 14, Color.rgb(48, 67, 96)));
        settings.setFocusable(true);
        settings.setContentDescription("الإعدادات");
        settings.setOnClickListener(v -> showSettingsMenu());
        top.addView(settings, new LinearLayout.LayoutParams(dp(42), dp(42)));
        page.addView(top, params(-1, -2, 0, 0, 0, 18));

        page.addView(text("مشاركة سريعة", 24, TEXT, true),
                params(-1, -2, 0, 0, 0, 3));
        page.addView(text("اختر الإرسال أو الاستقبال، وباقي الأدوات مرتبة داخل قوائم متفرعة.",
                12, MUTED, false), params(-1, -2, 0, 0, 0, 14));

        LinearLayout primary = new LinearLayout(this);
        primary.setOrientation(LinearLayout.HORIZONTAL);
        primary.setGravity(Gravity.CENTER_VERTICAL);
        primary.addView(featureTile("إرسال", R.drawable.ic_share_send, this::openFilePicker),
                new LinearLayout.LayoutParams(0, dp(96), 1));
        primary.addView(space(10), new LinearLayout.LayoutParams(dp(10), 1));
        primary.addView(featureTile("استلام الملفات", R.drawable.ic_share_receive, this::startReceiver),
                new LinearLayout.LayoutParams(0, dp(96), 1));
        page.addView(primary, params(-1, -2, 0, 0, 0, 14));

        page.addView(actionGridSection("تصفح واختيار الملفات",
                new String[]{"الصور", "الفيديو", "الموسيقى والصوت", "المستندات", "التطبيقات", "المجلدات"},
                new int[]{R.drawable.ic_share_photos, R.drawable.ic_share_video, R.drawable.ic_share_music,
                        R.drawable.ic_share_documents, R.drawable.ic_share_apps, R.drawable.ic_share_folders},
                new Runnable[]{() -> showMediaLibrary("image"), () -> showMediaLibrary("video"),
                        () -> showMediaLibrary("audio"), () -> showMediaLibrary("document"),
                        this::showInstalledApps, this::openFolderPicker}),
                params(-1, -2, 0, 0, 0, 9));

        page.addView(actionGridSection("الملفات والسجل",
                new String[]{"الملفات المستلمة", "سجل النقل"},
                new int[]{R.drawable.ic_share_folders, R.drawable.ic_share_history},
                new Runnable[]{this::showReceivedFolder, this::showHistoryInfo}),
                params(-1, -2, 0, 0, 0, 9));

        LinearLayout status = new LinearLayout(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setPadding(dp(14), dp(12), dp(14), dp(12));
        status.setBackground(round(SURFACE_2, 16, Color.rgb(43, 62, 91)));
        status.addView(text("●", 12, GREEN, true));
        connectionText = text("  الاستقبال متوقف • جاهز للمشاركة", 12, MUTED, true);
        status.addView(connectionText);
        page.addView(status, params(-1, -2, 0, 0, 0, 10));
    }

    private void buildDownloaderHome() {
        page.setGravity(Gravity.TOP | Gravity.LEFT);
        page.setMinimumHeight(0);
        page.setPadding(dp(8), 0, dp(8), dp(2));
        if (pageScroll != null) pageScroll.scrollTo(0, 0);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);

        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        TextView brand = new TextView(this);
        android.text.SpannableString brandText = new android.text.SpannableString("AboAdam Downloader");
        brandText.setSpan(new android.text.style.ForegroundColorSpan(Color.rgb(190, 52, 65)),
                0, "AboAdam".length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        brandText.setSpan(new android.text.style.ForegroundColorSpan(Color.WHITE),
                "AboAdam ".length(), brandText.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        brand.setText(brandText);
        brand.setTextSize(20);
        brand.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        brandRow.addView(brand);
        View brandSpacer = new View(this);
        brandRow.addView(brandSpacer, new LinearLayout.LayoutParams(0, 1, 1f));
        TextView menu = text("☰", 22, MUTED, true);
        menu.setGravity(Gravity.CENTER);
        menu.setContentDescription("فتح قائمة Downloader");
        menu.setBackground(round(SURFACE_2, 12, Color.rgb(48, 67, 96)));
        menu.setFocusable(true);
        menu.setOnClickListener(v -> showDownloaderDrawer());
        final float[] drawerSwipeStartX = {0f};
        brandRow.setOnTouchListener((view, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                drawerSwipeStartX[0] = event.getX();
                return true;
            }
            if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                float swipe = drawerSwipeStartX[0] - event.getX();
                if (swipe > dp(48)) showDownloaderDrawer();
                return true;
            }
            return true;
        });
        LinearLayout.LayoutParams menuParams = new LinearLayout.LayoutParams(dp(28), dp(26));
        menuParams.leftMargin = dp(4);
        brandRow.addView(menu, menuParams);
        page.addView(brandRow, params(-1, dp(26), 0, 0, 0, 0));

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(dp(2), 0, dp(2), 0);
        inputRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        inputRow.setBackground(round(Color.rgb(24, 26, 33), 16, Color.rgb(48, 54, 68)));

        EditText url = new EditText(this);
        downloaderUrlInput = url;
        url.setSingleLine(true);
        url.setTextColor(TEXT);
        url.setHintTextColor(Color.rgb(126, 129, 139));
        url.setTextSize(13);
        url.setHint("ألصق رابط الفيديو هنا");
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        url.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        url.setBackgroundColor(Color.TRANSPARENT);
        url.setPadding(dp(7), 0, dp(7), 0);
        inputRow.addView(url, new LinearLayout.LayoutParams(0, dp(18), 1f));

        ImageView clear = new ImageView(this);
        clear.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);
        clear.setColorFilter(Color.rgb(224, 229, 238));
        clear.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        clear.setPadding(dp(4), dp(3), dp(4), dp(3));
        clear.setContentDescription("مسح رابط البحث");
        clear.setFocusable(true);
        clear.setClickable(true);
        clear.setBackground(round(Color.rgb(43, 47, 59), 9, Color.rgb(76, 83, 101)));
        LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(dp(20), dp(20));
        clearParams.setMargins(dp(3), 0, dp(3), 0);
        inputRow.addView(clear, clearParams);
        clear.setOnClickListener(v -> {
            url.setText("");
            previewRequestedUrl = "";
            previewMediaUrl = "";
            previewMediaHeaders = java.util.Collections.emptyMap();
            videoChoices = java.util.Collections.emptyList();
            audioAvailableForPreview = false;
            if (linkPreviewCard != null) linkPreviewCard.setVisibility(View.GONE);
            if (extractedPreviewCard != null) extractedPreviewCard.setVisibility(View.GONE);
            if (qualityOptionsPanel != null) qualityOptionsPanel.setVisibility(View.GONE);
            url.requestFocus();
        });

        ImageView search = new ImageView(this);
        search.setImageResource(android.R.drawable.ic_menu_search);
        search.setColorFilter(Color.WHITE);
        search.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        search.setPadding(dp(3), dp(2), dp(3), dp(2));
        search.setContentDescription("بحث واستخراج");
        search.setFocusable(true);
        search.setClickable(true);
        search.setBackground(round(Color.rgb(169, 39, 53), 9, Color.rgb(210, 65, 78)));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(dp(22), dp(20));
        searchParams.setMargins(dp(2), 0, dp(1), 0);
        inputRow.addView(search, searchParams);
        search.setOnClickListener(v -> startDownloadFromInput(url));
        inputRow.setTranslationY(-dp(2));
        page.addView(inputRow, params(-1, dp(21), 0, 0, 0, 0));

        linkPreviewCard = new LinearLayout(this);
        linkPreviewCard.setOrientation(LinearLayout.VERTICAL);
        linkPreviewCard.setBackground(round(SURFACE, 22, Color.rgb(48, 68, 98)));
        FrameLayout previewStage = new FrameLayout(this);
        previewStage.setBackground(round(Color.rgb(31, 35, 46), 20, Color.TRANSPARENT));
        previewStage.setClipToOutline(true);
        linkPreviewImage = new ImageView(this);
        linkPreviewImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        linkPreviewImage.setBackground(round(Color.rgb(31, 35, 46), 20, Color.TRANSPARENT));
        linkPreviewImage.setContentDescription("صورة مصغرة ثابتة للفيديو");
        previewStage.addView(linkPreviewImage, new FrameLayout.LayoutParams(-1, -1));
        linkPreviewPlaceholder = text("جاري تجهيز معاينة الفيديو…", 12, Color.rgb(205, 218, 235), true);
        linkPreviewPlaceholder.setGravity(Gravity.CENTER);
        linkPreviewPlaceholder.setBackground(round(Color.rgb(38, 48, 65), 20, Color.TRANSPARENT));
        previewStage.addView(linkPreviewPlaceholder, new FrameLayout.LayoutParams(-1, -1));
        linkPreviewPlaceholder.setClickable(false);
        int previewWidth = Math.max(1, getResources().getDisplayMetrics().widthPixels - dp(36));
        int previewHeight = Math.min(dp(190), Math.max(dp(136), previewWidth * 9 / 16));
        int previewPlayerHeight = Math.min(dp(226), Math.max(dp(180), previewWidth * 9 / 16));

        linkPreviewTitle = text("", 15, Color.WHITE, true);
        linkPreviewTitle.setMaxLines(1);
        linkPreviewTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        linkPreviewTitle.setShadowLayer(dp(3), 0, dp(1), Color.BLACK);
        linkPreviewTitle.setPadding(dp(12), dp(10), dp(12), dp(10));
        linkPreviewTitle.setBackground(round(0xB8000000, 11, 0x55FFFFFF));
        linkPreviewTitle.setGravity(Gravity.CENTER);
        linkPreviewTitle.setMaxLines(2);
        linkPreviewTitle.setVisibility(View.GONE);
        FrameLayout.LayoutParams titleOverlay = new FrameLayout.LayoutParams(-1, -2,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        titleOverlay.setMargins(dp(10), dp(9), dp(10), 0);
        previewStage.addView(linkPreviewTitle, titleOverlay);

        linkPreviewDuration = text("", 12, Color.WHITE, true);
        linkPreviewDuration.setPadding(dp(8), dp(5), dp(8), dp(5));
        linkPreviewDuration.setBackground(round(0x99000000, 8, Color.TRANSPARENT));
        linkPreviewDuration.setVisibility(View.GONE);

        LinearLayout mediaActions = new LinearLayout(this);
        mediaActions.setOrientation(LinearLayout.HORIZONTAL);
        mediaActions.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        mediaActions.setPadding(dp(14), dp(8), dp(14), dp(8));
        ImageView videoAction = new ImageView(this);
        videoAction.setImageResource(R.drawable.ic_share_video);
        videoAction.setScaleType(ImageView.ScaleType.FIT_CENTER);
        videoAction.setPadding(dp(9), dp(9), dp(9), dp(9));
        videoAction.setContentDescription("جودات الفيديو");
        videoAction.setBackground(round(0xDD19263F, 13, Color.rgb(65, 87, 125)));
        mediaActions.addView(videoAction, new LinearLayout.LayoutParams(dp(42), dp(42)));
        videoAction.setOnClickListener(v -> showQualityOptions(videoChoices, audioAvailableForPreview, previewRequestedUrl));
        ImageView audioAction = new ImageView(this);
        audioAction.setImageResource(R.drawable.ic_share_music);
        audioAction.setScaleType(ImageView.ScaleType.FIT_CENTER);
        audioAction.setPadding(dp(9), dp(9), dp(9), dp(9));
        audioAction.setContentDescription("جودات الصوت");
        audioAction.setBackground(round(0xDD19263F, 13, Color.rgb(65, 87, 125)));
        LinearLayout.LayoutParams audioLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        audioLp.leftMargin = dp(8);
        mediaActions.addView(audioAction, audioLp);
        audioAction.setOnClickListener(v -> showAudioChoices(previewRequestedUrl));
        FrameLayout.LayoutParams mediaActionsOverlay = new FrameLayout.LayoutParams(-2, -2, Gravity.LEFT | Gravity.BOTTOM);
        mediaActionsOverlay.setMargins(dp(10), 0, 0, dp(10));
        previewStage.addView(mediaActions, mediaActionsOverlay);
        linkPreviewCard.addView(previewStage, new LinearLayout.LayoutParams(-1, previewHeight));
        page.addView(linkPreviewCard, params(-1, -2, 0, 0, 0, 5));
        linkPreviewCard.setVisibility(View.GONE);
        // Tap the thumbnail to reveal a separate player below it.
        previewStage.setClickable(true);
        previewStage.setFocusable(true);
        previewStage.setOnClickListener(v -> revealPreviewPlayer());
        linkPreviewImage.setOnClickListener(v -> revealPreviewPlayer());
        linkPreviewPlaceholder.setOnClickListener(v -> revealPreviewPlayer());
        linkPreviewImage.setFocusable(true);
        linkPreviewImage.setClickable(true);

        extractedPreviewCard = new LinearLayout(this);
        extractedPreviewCard.setOrientation(LinearLayout.VERTICAL);
        extractedPreviewCard.setPadding(0, 0, 0, dp(5));
        extractedPreviewCard.setBackground(round(Color.BLACK, 12, Color.rgb(45, 61, 87)));

        // Match the YTDLnis reference: video surface with transport controls
        // centered over it, then the seek line and time/settings row at the bottom.
        FrameLayout playerSurface = new FrameLayout(this);
        playerSurface.setBackgroundColor(Color.BLACK);
        extractedPreviewPlayerView = new PlayerView(this);
        extractedPreviewPlayerView.setBackgroundColor(Color.BLACK);
        extractedPreviewPlayerView.setUseController(false);
        extractedPreviewPlayerView.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        extractedPreviewPlayerView.setKeepContentOnPlayerReset(true);
        extractedPreviewPlayerView.setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING);
        playerSurface.addView(extractedPreviewPlayerView,
                new FrameLayout.LayoutParams(-1, -1));

        LinearLayout transportButtons = new LinearLayout(this);
        transportButtons.setGravity(Gravity.CENTER);
        transportButtons.setOrientation(LinearLayout.HORIZONTAL);
        TextView previousButton = text("⏮", 27, Color.WHITE, true);
        TextView rewind = text("↶5", 17, Color.WHITE, true);
        previewPlayPauseButton = text("Ⅱ", 23, Color.BLACK, true);
        TextView forward = text("15↷", 17, Color.WHITE, true);
        TextView nextButton = text("⏭", 27, Color.WHITE, true);
        TextView[] transport = {previousButton, rewind, previewPlayPauseButton, forward, nextButton};
        for (int i = 0; i < transport.length; i++) {
            TextView control = transport[i];
            control.setGravity(Gravity.CENTER);
            control.setIncludeFontPadding(false);
            if (i == 2) {
                control.setBackground(round(Color.WHITE, 100, Color.WHITE));
                LinearLayout.LayoutParams controlLp = new LinearLayout.LayoutParams(dp(48), dp(48));
                controlLp.setMargins(dp(9), 0, dp(9), 0);
                transportButtons.addView(control, controlLp);
            } else {
                control.setBackgroundColor(Color.TRANSPARENT);
                LinearLayout.LayoutParams controlLp = new LinearLayout.LayoutParams(dp(i == 0 || i == 4 ? 38 : 42), dp(44));
                controlLp.setMargins(dp(3), 0, dp(3), 0);
                transportButtons.addView(control, controlLp);
            }
        }
        FrameLayout.LayoutParams transportLp = new FrameLayout.LayoutParams(-2, dp(54), Gravity.CENTER);
        playerSurface.addView(transportButtons, transportLp);

        LinearLayout playerBottomOverlay = new LinearLayout(this);
        playerBottomOverlay.setOrientation(LinearLayout.VERTICAL);
        playerBottomOverlay.setPadding(dp(8), dp(4), dp(8), dp(4));
        playerBottomOverlay.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00101010, 0xCC080808}));
        previewSeekBar = new SeekBar(this);
        previewSeekBar.setMax(1000);
        previewSeekBar.setPadding(0, 0, 0, 0);
        playerBottomOverlay.addView(previewSeekBar, new LinearLayout.LayoutParams(-1, dp(24)));
        LinearLayout timeSettingsRow = new LinearLayout(this);
        timeSettingsRow.setGravity(Gravity.CENTER_VERTICAL);
        previewTimeText = text("0:00", 12, Color.WHITE, true);
        previewDurationText = text("0:00", 12, Color.WHITE, true);
        TextView timeSeparator = text(" • ", 11, MUTED, false);
        LinearLayout timeGroup = new LinearLayout(this);
        timeGroup.setGravity(Gravity.CENTER_VERTICAL);
        timeGroup.addView(previewTimeText);
        timeGroup.addView(timeSeparator);
        timeGroup.addView(previewDurationText);
        timeSettingsRow.addView(timeGroup, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView settingsButton = text("⚙", 21, Color.WHITE, true);
        settingsButton.setGravity(Gravity.CENTER);
        timeSettingsRow.addView(settingsButton, new LinearLayout.LayoutParams(dp(34), dp(30)));
        playerBottomOverlay.addView(timeSettingsRow, new LinearLayout.LayoutParams(-1, dp(30)));
        FrameLayout.LayoutParams bottomOverlayLp = new FrameLayout.LayoutParams(-1, -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        playerSurface.addView(playerBottomOverlay, bottomOverlayLp);
        previewTransportControls = transportButtons;
        previewBottomControls = playerBottomOverlay;
        playerSurface.setOnClickListener(v -> togglePreviewControls());
        extractedPreviewPlayerView.setOnClickListener(v -> togglePreviewControls());
        extractedPreviewCard.addView(playerSurface,
                new LinearLayout.LayoutParams(-1, previewPlayerHeight));

        previewSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && previewPlayer != null) previewPlayer.seekTo(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {
                previewHandler.removeCallbacks(previewProgressUpdater);
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                previewHandler.removeCallbacks(previewProgressUpdater);
                previewHandler.post(previewProgressUpdater);
            }
        });

        previewVideoTitleBelow = text("عنوان الفيديو", 14, TEXT, true);
        previewVideoTitleBelow.setMaxLines(2);
        previewVideoTitleBelow.setEllipsize(android.text.TextUtils.TruncateAt.END);
        previewVideoTitleBelow.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        previewVideoTitleBelow.setPadding(dp(5), dp(5), dp(5), dp(3));
        extractedPreviewCard.addView(previewVideoTitleBelow, new LinearLayout.LayoutParams(-1, -2));
        previewSourceBelow = text("فتح رابط المصدر ↗", 11, CYAN, false);
        previewSourceBelow.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        previewSourceBelow.setPadding(dp(5), dp(2), dp(5), dp(5));
        previewSourceBelow.setMaxLines(1);
        previewSourceBelow.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        extractedPreviewCard.addView(previewSourceBelow, new LinearLayout.LayoutParams(-1, -2));
        previewSourceBelow.setOnClickListener(v -> openPreviewSource());

        previewSeekBar.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        previewSeekBar.setThumbTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        previousButton.setOnClickListener(v -> {
            if (previewPlayer != null) previewPlayer.seekTo(0L);
        });
        rewind.setOnClickListener(v -> {
            if (previewPlayer != null)
                previewPlayer.seekTo(Math.max(0L, previewPlayer.getCurrentPosition() - 5000L));
        });
        forward.setOnClickListener(v -> {
            if (previewPlayer != null) {
                long duration = previewPlayer.getDuration();
                long target = previewPlayer.getCurrentPosition() + 15000L;
                previewPlayer.seekTo(duration > 0 ? Math.min(duration, target) : target);
            }
        });
        nextButton.setOnClickListener(v ->
                toast("لا يوجد فيديو تالٍ في قائمة التشغيل الحالية."));
        previewPlayPauseButton.setOnClickListener(v -> {
            if (previewPlayer == null) return;
            showPreviewControls();
            if (previewPlayer.isPlaying()) {
                previewPlayer.pause();
                previewPlayPauseButton.setText("▶");
                previewPlayPauseButton.setTextColor(Color.BLACK);
                previewHandler.removeCallbacks(previewProgressUpdater);
            } else {
                previewPlayer.setVolume(previewMuted ? 0f : 1f);
                previewPlayer.play();
                showPreviewControls();
                previewPlayPauseButton.setText("Ⅱ");
                previewPlayPauseButton.setTextColor(Color.BLACK);
                previewHandler.removeCallbacks(previewProgressUpdater);
                previewHandler.post(previewProgressUpdater);
            }
        });
        settingsButton.setOnClickListener(v -> {
            showPreviewControls();
            final float[] speeds = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
            String[] labels = {"0.5×", "0.75×", "عادي 1×", "1.25×", "1.5×", "1.75×", "2×"};
            new AlertDialog.Builder(this).setTitle("سرعة التشغيل").setItems(labels, (dialog, which) -> {
                if (previewPlayer != null)
                    previewPlayer.setPlaybackParameters(new androidx.media3.common.PlaybackParameters(speeds[which]));
            }).show();
        });
        extractedPreviewCard.setVisibility(View.GONE);
        LinearLayout.LayoutParams playerParams = new LinearLayout.LayoutParams(-1, -2);
        playerParams.topMargin = dp(4);
        page.addView(extractedPreviewCard, playerParams);

        qualityOptionsPanel = new LinearLayout(this);
        qualityOptionsPanel.setOrientation(LinearLayout.VERTICAL);
        qualityOptionsPanel.setVisibility(View.GONE);
        page.addView(qualityOptionsPanel, params(-1, -2, 0, 0, 0, 0));

        linkPreviewCard.setTag(url);
        url.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                previewRequestedUrl = "";
                previewMediaUrl = "";
                previewAudioUrl = "";
                previewTitleValue = "";
                previewSourceUrl = "";
                linkPreviewTitle.setText("");
                linkPreviewTitle.setVisibility(View.GONE);
                releasePreviewPlayer();
                if (qualityOptionsDialog != null && qualityOptionsDialog.isShowing())
                    qualityOptionsDialog.dismiss();
                qualityOptionsSourceUrl = "";
                qualityOptionsTiles = null;
                qualityOptionsScroll = null;
                videoChoices = java.util.Collections.emptyList();
                audioAvailableForPreview = false;
                qualityOptionsPanel.setVisibility(View.GONE);
                extractedPreviewCard.setVisibility(View.GONE);
                linkPreviewCard.setVisibility(View.GONE);
                linkPreviewPlaceholder.setVisibility(View.VISIBLE);
                linkPreviewImage.setImageDrawable(null);
            }
            @Override public void afterTextChanged(android.text.Editable value) {}
        });
        url.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            boolean imeAction = actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_GO
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_ACTION_UNSPECIFIED;
            if (imeAction || enter) {
                startDownloadFromInput(url);
                return true;
            }
            return false;
        });
        // Use the IME action as the single submit path; a parallel key listener
        // caused duplicate extraction starts on keyboards that emit both callbacks.
    }

    private java.util.List<SocialMediaDownloadFlow.FormatChoice> videoChoices = java.util.Collections.emptyList();
    private boolean audioAvailableForPreview;

    private String formatPreviewTime(int milliseconds) {
        int seconds = Math.max(0, milliseconds / 1000);
        return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
    }

    private void showPreviewControls() {
        if (previewTransportControls == null || previewBottomControls == null) return;
        previewTransportControls.setVisibility(View.VISIBLE);
        previewBottomControls.setVisibility(View.VISIBLE);
        previewHandler.removeCallbacks(previewControlsHide);
        previewHandler.postDelayed(previewControlsHide, 3000L);
    }

    private void togglePreviewControls() {
        if (previewTransportControls == null || previewBottomControls == null) return;
        boolean visible = previewTransportControls.getVisibility() == View.VISIBLE
                || previewBottomControls.getVisibility() == View.VISIBLE;
        if (visible) {
            previewHandler.removeCallbacks(previewControlsHide);
            previewControlsHide.run();
        } else showPreviewControls();
    }

    private void revealPreviewPlayer() {
        if (previewMediaUrl == null || previewMediaUrl.trim().isEmpty()) {
            toast("انتظر حتى يكتمل استخراج معاينة الفيديو.");
            return;
        }
        extractedPreviewCard.setVisibility(View.VISIBLE);
        showPreviewControls();
        String key = previewMediaUrl + "|" + previewAudioUrl;
        if (previewPlayer == null || !key.equals(activePreviewKey)) {
            activePreviewKey = key;
            preparePreviewPlayer();
        } else {
            previewPlayer.pause();
            previewPlayPauseButton.setText("▶");
            previewHandler.removeCallbacks(previewProgressUpdater);
        }
    }

    private void showAudioChoices(String sourceUrl) {
        if (sourceUrl == null || sourceUrl.trim().isEmpty()) return;
        SocialMediaDownloadFlow.startAudioOnly(this, sourceUrl);
    }

    @androidx.annotation.OptIn(markerClass = UnstableApi.class)
    private void preparePreviewPlayer() {
        if (previewMediaUrl == null || previewMediaUrl.trim().isEmpty()
                || extractedPreviewPlayerView == null) return;
        try {
            releasePreviewPlayer();
            activePreviewKey = previewMediaUrl + "|" + previewAudioUrl;
            String previewUserAgent = "";
            if (previewMediaHeaders != null) for (java.util.Map.Entry<String, String> entry : previewMediaHeaders.entrySet()) {
                if (entry.getKey() != null && "user-agent".equalsIgnoreCase(entry.getKey())) {
                    previewUserAgent = entry.getValue() == null ? "" : entry.getValue();
                    break;
                }
            }
            if (previewUserAgent.trim().isEmpty())
                previewUserAgent = android.webkit.WebSettings.getDefaultUserAgent(this);
            DefaultHttpDataSource.Factory httpFactory = new DefaultHttpDataSource.Factory()
                    .setUserAgent(previewUserAgent)
                    .setAllowCrossProtocolRedirects(true)
                    .setConnectTimeoutMs(7000)
                    .setReadTimeoutMs(12000)
                    .setDefaultRequestProperties(previewMediaHeaders);
            DefaultDataSource.Factory dataFactory = new DefaultDataSource.Factory(this, httpFactory);
            DefaultMediaSourceFactory mediaFactory = new DefaultMediaSourceFactory(dataFactory);
            MediaSource videoSource = mediaFactory.createMediaSource(
                    buildPreviewMediaItem(previewMediaUrl, false));
            MediaSource playbackSource = videoSource;
            if (previewAudioUrl != null && !previewAudioUrl.trim().isEmpty()
                    && !previewAudioUrl.equals(previewMediaUrl)) {
                MediaSource audioSource = mediaFactory.createMediaSource(
                        buildPreviewMediaItem(previewAudioUrl, true));
                playbackSource = new MergingMediaSource(true, true, videoSource, audioSource);
            }
            previewPlayer = new ExoPlayer.Builder(this).build();
            previewPlayer.setTrackSelectionParameters(previewPlayer.getTrackSelectionParameters()
                    .buildUpon().setPreferredAudioLanguages("ar").build());
            extractedPreviewPlayerView.setPlayer(previewPlayer);
            // Keep the prepared preview muted until the user taps Play.
            previewPlayer.setVolume(0f);
            previewPlayer.setRepeatMode(previewRepeatEnabled ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
            previewPlayer.addListener(new Player.Listener() {
                @Override public void onPlaybackStateChanged(int state) {
                    if (state == Player.STATE_READY) {
                        previewPlayPauseButton.setText(previewPlayer.isPlaying() ? "Ⅱ" : "▶");
                        previewHandler.removeCallbacks(previewProgressUpdater);
                        previewHandler.post(previewProgressUpdater);
                    } else if (state == Player.STATE_ENDED) {
                        previewPlayPauseButton.setText("↻");
                        previewHandler.removeCallbacks(previewProgressUpdater);
                    }
                }
                @Override public void onIsPlayingChanged(boolean isPlaying) {
                    previewPlayPauseButton.setText(isPlaying ? "Ⅱ" : "▶");
                    if (isPlaying) {
                        previewHandler.removeCallbacks(previewProgressUpdater);
                        previewHandler.post(previewProgressUpdater);
                    } else previewHandler.removeCallbacks(previewProgressUpdater);
                }
                @Override public void onPlayerError(PlaybackException error) {
                    previewPlayPauseButton.setText("▶");
                    previewHandler.removeCallbacks(previewProgressUpdater);
                    DownloadDiagnostics.recordExtraction(HomeActivity.this, previewSourceUrl,
                            "فشل تشغيل المعاينة داخل Media3: " + error.getErrorCodeName()
                                    + " • " + (error.getMessage() == null ? "no details" : error.getMessage()));
                    toast("تعذّر تشغيل المعاينة. أعد استخراج الرابط للحصول على جلسة تشغيل جديدة.");
                }
            });
            previewPlayer.setMediaSource(playbackSource);
            previewPlayer.setPlayWhenReady(false);
            previewPlayer.prepare();
            previewPlayPauseButton.setText("▶");
        } catch (Exception error) {
            releasePreviewPlayer();
            toast("تعذّر تجهيز مشغل الفيديو لهذا الرابط.");
            android.util.Log.e("AboAdamPreview", "Media3 preview prepare failed", error);
        }
    }

    private MediaItem buildPreviewMediaItem(String rawUrl, boolean audio) {
        Uri uri = Uri.parse(rawUrl);
        String lower = rawUrl == null ? "" : rawUrl.toLowerCase(Locale.ROOT);
        String mime = null;
        if (lower.contains(".m3u8") || lower.contains("manifest/hls_playlist")) {
            mime = androidx.media3.common.MimeTypes.APPLICATION_M3U8;
        } else if (lower.contains(".mpd") || lower.contains("manifest/dash")) {
            mime = androidx.media3.common.MimeTypes.APPLICATION_MPD;
        } else if (lower.contains("mime=audio%2fwebm") || lower.contains("mime=audio/webm")) {
            mime = androidx.media3.common.MimeTypes.AUDIO_WEBM;
        } else if (lower.contains("mime=audio%2fmp4") || lower.contains("mime=audio/mp4")) {
            mime = androidx.media3.common.MimeTypes.AUDIO_MP4;
        } else if (lower.contains("mime=video%2fwebm") || lower.contains("mime=video/webm")) {
            mime = androidx.media3.common.MimeTypes.VIDEO_WEBM;
        } else if (lower.contains("mime=video%2fmp4") || lower.contains("mime=video/mp4")) {
            mime = androidx.media3.common.MimeTypes.VIDEO_MP4;
        }
        MediaItem.Builder item = new MediaItem.Builder().setUri(uri);
        if (mime != null) item.setMimeType(mime);
        return item.build();
    }

    private void releasePreviewPlayer() {
        previewHandler.removeCallbacks(previewProgressUpdater);
        previewHandler.removeCallbacks(previewControlsHide);
        if (previewPlayer != null) {
            try { previewPlayer.stop(); } catch (Exception ignored) { }
            try { previewPlayer.release(); } catch (Exception ignored) { }
            previewPlayer = null;
        }
        if (extractedPreviewPlayerView != null) extractedPreviewPlayerView.setPlayer(null);
        activePreviewKey = "";
    }

    private void openPreviewSource() {
        String source = previewSourceUrl == null || previewSourceUrl.trim().isEmpty()
                ? previewRequestedUrl : previewSourceUrl;
        if (source == null || source.trim().isEmpty()) return;
        try {
            Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(source));
            try { startActivity(view); }
            catch (Exception noHandler) {
                startActivity(Intent.createChooser(view, "فتح رابط المصدر"));
            }
        } catch (Exception error) {
            toast("تعذّر فتح رابط المصدر.");
        }
    }

    private void showQualityOptions(java.util.List<SocialMediaDownloadFlow.FormatChoice> choices,
                                    boolean audioAvailable, String sourceUrl) {
        if (sourceUrl == null || sourceUrl.trim().isEmpty()) return;
        if (qualityOptionsDialog != null && qualityOptionsDialog.isShowing()
                && sourceUrl.equals(qualityOptionsSourceUrl)) {
            rebuildQualityTiles(choices, sourceUrl);
            return;
        }
        if (choices == null || choices.isEmpty()) {
            toast("لسه المحركات بتجمع جودات الفيديو؛ انتظر لحظة واضغط فيديو مرة ثانية.");
            return;
        }
        qualityOptionsSourceUrl = sourceUrl;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(10), dp(12), dp(10));
        content.setBackgroundColor(SURFACE);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = text("جودات الفيديو", 15, TEXT, true);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView close = text("×", 22, MUTED, true);
        close.setGravity(Gravity.CENTER);
        close.setBackground(round(SURFACE_2, 9, Color.rgb(65, 72, 91)));
        header.addView(close, new LinearLayout.LayoutParams(dp(28), dp(28)));
        content.addView(header, params(-1, dp(30), 0, 0, 0, 2));

        TextView hint = text("مرتبة من الأعلى جودة • اختر بطاقة للتنزيل", 11, MUTED, false);
        content.addView(hint, params(-1, dp(25), 0, 0, 0, 4));

        qualityOptionsScroll = new ScrollView(this);
        qualityOptionsScroll.setFillViewport(false);
        qualityOptionsScroll.setVerticalScrollBarEnabled(true);
        qualityOptionsTiles = new GridLayout(this);
        qualityOptionsTiles.setColumnCount(2);
        qualityOptionsTiles.setUseDefaultMargins(false);
        qualityOptionsTiles.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
        qualityOptionsTiles.setPadding(0, dp(2), 0, dp(2));
        qualityOptionsScroll.addView(qualityOptionsTiles,
                new ScrollView.LayoutParams(-1, -2));
        content.addView(qualityOptionsScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        rebuildQualityTiles(choices, sourceUrl);

        qualityOptionsDialog = new AlertDialog.Builder(this).setView(content).create();
        close.setOnClickListener(v -> {
            if (qualityOptionsDialog != null) qualityOptionsDialog.dismiss();
        });
        qualityOptionsDialog.show();
        if (qualityOptionsDialog.getWindow() != null) {
            qualityOptionsDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            qualityOptionsDialog.getWindow().setLayout(
                    android.view.WindowManager.LayoutParams.MATCH_PARENT,
                    android.view.WindowManager.LayoutParams.MATCH_PARENT);
            qualityOptionsDialog.getWindow().setWindowAnimations(android.R.style.Animation_Activity);
        }
    }

    private void rebuildQualityTiles(java.util.List<SocialMediaDownloadFlow.FormatChoice> choices,
                                     String sourceUrl) {
        if (qualityOptionsTiles == null || choices == null) return;
        qualityOptionsTiles.removeAllViews();
        for (int i = 0; i < choices.size(); i++) {
            SocialMediaDownloadFlow.FormatChoice choice = choices.get(i);
            String details = choice.details == null ? "" : choice.details;
            String[] parts = details.split(" • ");
            String quality = parts.length == 0 ? "جودة متاحة" : parts[0];
            String size = "الحجم غير محدد";
            java.util.regex.Matcher sizeMatch = java.util.regex.Pattern
                    .compile("الحجم:\\s*[^•]+").matcher(details);
            if (sizeMatch.find()) size = sizeMatch.group().trim();
            String source = "مصدر الفيديو";
            java.util.regex.Matcher engineMatch = java.util.regex.Pattern
                    .compile("المحرك:\\s*([^•]+)").matcher(details);
            if (engineMatch.find()) source = engineMatch.group(1).trim();
            else if (details.contains("MP4")) source = "MP4";

            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(8), dp(8), dp(8), dp(8));
            tile.setBackground(round(SURFACE_2, 11, Color.rgb(68, 78, 101)));
            TextView qualityText = text(quality, 13, TEXT, true);
            qualityText.setGravity(Gravity.CENTER);
            qualityText.setMaxLines(1);
            tile.addView(qualityText, params(-1, -2, 0, 0, 0, 2));
            TextView sizeText = text(size, 9, MUTED, false);
            sizeText.setGravity(Gravity.CENTER);
            sizeText.setMaxLines(1);
            tile.addView(sizeText, params(-1, -2, 0, 0, 0, 1));
            TextView sourceText = text(source, 9, MUTED, false);
            sourceText.setGravity(Gravity.CENTER);
            sourceText.setMaxLines(1);
            sourceText.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tile.addView(sourceText, params(-1, -2, 0, 0, 0, 0));

            GridLayout.LayoutParams tileParams = new GridLayout.LayoutParams();
            tileParams.rowSpec = GridLayout.spec(i / 2);
            tileParams.columnSpec = GridLayout.spec(i % 2, 1f);
            tileParams.width = 0;
            tileParams.height = dp(76);
            tileParams.setMargins(dp(3), dp(3), dp(3), dp(3));
            qualityOptionsTiles.addView(tile, tileParams);
            tile.setOnClickListener(v -> {
                SocialMediaDownloadFlow.downloadOption(this, sourceUrl, choice.index);
                if (qualityOptionsDialog != null) qualityOptionsDialog.dismiss();
            });
        }
        if (qualityOptionsScroll != null)
            qualityOptionsScroll.post(() -> qualityOptionsScroll.scrollTo(0, 0));
    }

    private AlertDialog qualityOptionsDialog;
    private ScrollView qualityOptionsScroll;
    private GridLayout qualityOptionsTiles;
    private String qualityOptionsSourceUrl = "";

    private android.widget.PopupWindow downloaderDrawer;

    private void showDownloaderDrawer() {
        if (downloaderDrawer != null && downloaderDrawer.isShowing()) {
            downloaderDrawer.dismiss();
            return;
        }
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18), dp(24), dp(18), dp(18));
        panel.setBackground(round(SURFACE, 0, Color.rgb(76, 91, 119)));
        panel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        TextView heading = text("AboAdam Downloader", 18, TEXT, true);
        panel.addView(heading, params(-1, -2, 0, 0, 0, 20));
        panel.addView(drawerAction("التنزيلات والسجل", R.drawable.ic_share_history, () -> {
            if (downloaderDrawer != null) downloaderDrawer.dismiss();
            DownloadManagerDialog.show(this, "all", "");
        }));
        panel.addView(drawerAction("قائمة انتظار التنزيلات", R.drawable.ic_share_history, () -> {
            if (downloaderDrawer != null) downloaderDrawer.dismiss();
            DownloadManagerDialog.showQueued(this);
        }));
        panel.addView(drawerAction("جدولة التنزيلات", R.drawable.ic_share_history, () -> {
            if (downloaderDrawer != null) downloaderDrawer.dismiss();
            DownloadScheduler.show(this);
        }));
        panel.addView(drawerAction("محركات الاستخراج", R.drawable.ic_share_settings, () -> {
            if (downloaderDrawer != null) downloaderDrawer.dismiss();
            ExtractorSettingsDialog.show(this);
        }));
        panel.addView(drawerAction("تقارير الأعطال", R.drawable.ic_share_history, () -> {
            if (downloaderDrawer != null) downloaderDrawer.dismiss();
            showAllDiagnosticReports();
        }));
        panel.addView(drawerAction("الإعدادات", R.drawable.ic_share_settings, () -> {
            if (downloaderDrawer != null) downloaderDrawer.dismiss();
            showSettingsMenu();
        }));
        int drawerWidth = Math.min(dp(320), Math.max(dp(248),
                getResources().getDisplayMetrics().widthPixels - dp(48)));
        downloaderDrawer = new android.widget.PopupWindow(panel, drawerWidth,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, true);
        downloaderDrawer.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        downloaderDrawer.setOutsideTouchable(true);
        downloaderDrawer.setFocusable(true);
        downloaderDrawer.setTouchable(true);
        downloaderDrawer.setElevation(dp(18));
        downloaderDrawer.setAnimationStyle(android.R.style.Animation_Dialog);
        downloaderDrawer.showAtLocation(root, Gravity.RIGHT | Gravity.TOP, 0, 0);
    }

    private View drawerAction(String label, int icon, Runnable action) {
        LinearLayout item = new LinearLayout(this);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setPadding(dp(12), dp(13), dp(12), dp(13));
        item.setBackground(round(SURFACE_2, 13, Color.rgb(65, 81, 108)));
        ImageView image = new ImageView(this);
        image.setImageResource(icon);
        item.addView(image, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView title = text(label, 14, TEXT, true);
        title.setPadding(dp(12), 0, 0, 0);
        item.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams lp = params(-1, -2, 0, 0, 0, 9);
        item.setOnClickListener(v -> action.run());
        item.setFocusable(true);
        item.setClickable(true);
        item.setLayoutParams(lp);
        return item;
    }

    private void loadLinkPreview(String rawUrl) {
        String url = SocialMediaDownloadFlow.findUrl(rawUrl);
        if (url == null || linkPreviewCard == null) return;
        // startDownloadFromInput sets previewRequestedUrl before calling this method.
        // Do not skip metadata loading for that same URL, or the thumbnail never appears.
        previewRequestedUrl = url;
        // Metadata lookup is silent; only the thumbnail is rendered when ready.
        mediaExecutor.execute(() -> {
            String title = "";
            String imageUrl = "";
            String duration = "";
            java.net.HttpURLConnection connection = null;
            try {
                java.net.URL target = new java.net.URL(url);
                connection = (java.net.HttpURLConnection) target.openConnection();
                connection.setConnectTimeout(7000);
                connection.setReadTimeout(7000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36");
                connection.setRequestProperty("Accept", "text/html,application/xhtml+xml");
                connection.connect();
                StringBuilder html = new StringBuilder();
                try (java.io.InputStream in = connection.getInputStream()) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = in.read(buffer)) > 0 && html.length() < 512 * 1024)
                        html.append(new String(buffer, 0, count, java.nio.charset.StandardCharsets.UTF_8));
                }
                String source = html.toString();
                title = metaContent(source, "og:title");
                if (title.isEmpty()) title = htmlTitle(source);
                imageUrl = metaContent(source, "og:image");
                if (imageUrl.isEmpty()) imageUrl = metaContent(source, "twitter:image");
                duration = metaContent(source, "video:duration");
                if (duration.isEmpty()) duration = metaContent(source, "og:video:duration");
            } catch (Exception ignored) {
                title = "";
            } finally {
                if (connection != null) connection.disconnect();
            }
            final String foundTitle = title;
            final String foundImage = imageUrl;
            final String foundDuration = duration;
            main.post(() -> {
                if (isFinishing() || linkPreviewCard == null || !url.equals(previewRequestedUrl)) return;
                if (!foundTitle.isEmpty()) {
                    previewTitleValue = foundTitle.trim();
                    linkPreviewTitle.setText(previewTitleValue);
                    linkPreviewTitle.setVisibility(View.VISIBLE);
                    if (previewVideoTitleBelow != null)
                        previewVideoTitleBelow.setText(previewTitleValue);
                } else if (previewTitleValue.isEmpty()) {
                    linkPreviewTitle.setText("فيديو من " + (Uri.parse(url).getHost() == null ? "المصدر" : Uri.parse(url).getHost()));
                    linkPreviewTitle.setVisibility(View.VISIBLE);
                    previewTitleValue = linkPreviewTitle.getText().toString();
                    if (previewVideoTitleBelow != null)
                        previewVideoTitleBelow.setText(previewTitleValue);
                }
                String formattedDuration = formatPreviewDuration(foundDuration);
                if (!formattedDuration.isEmpty()) {
                    linkPreviewDuration.setText(formattedDuration);
                    linkPreviewDuration.setVisibility(View.VISIBLE);
                } else {
                    linkPreviewDuration.setText("");
                    linkPreviewDuration.setVisibility(View.GONE);
                }
                if (!foundImage.isEmpty()) loadPreviewImage(foundImage, url, linkPreviewPlaceholder);
            });
        });
    }

    private static String metaContent(String html, String property) {
        String escaped = java.util.regex.Pattern.quote(property);
        java.util.regex.Pattern p = java.util.regex.Pattern.compile(
                "(?is)<meta[^>]+(?:property|name)\\s*=\\s*['\\\"]" + escaped
                + "['\\\"][^>]+content\\s*=\\s*['\\\"]([^'\\\"]+)");
        java.util.regex.Matcher m = p.matcher(html);
        boolean found = m.find();
        if (!found) {
            p = java.util.regex.Pattern.compile("(?is)<meta[^>]+content\\s*=\\s*['\\\"]([^'\\\"]+)['\\\"][^>]+(?:property|name)\\s*=\\s*['\\\"]"
                    + escaped + "['\\\"]");
            m = p.matcher(html);
            found = m.find();
        }
        if (!found) return "";
        return android.text.Html.fromHtml(m.group(1), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim();
    }

    private static String htmlTitle(String html) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?is)<title[^>]*>(.*?)</title>").matcher(html);
        return m.find() ? android.text.Html.fromHtml(m.group(1), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim() : "";
    }

    private static String formatPreviewDuration(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        try {
            long seconds = Long.parseLong(value);
            return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
        } catch (Exception ignored) { }
        // Open Graph duration may be ISO-8601 (for example PT1H2M3S).
        java.util.regex.Matcher iso = java.util.regex.Pattern.compile(
                "(?i)^PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+(?:\\.\\d+)?)S)?$").matcher(value);
        if (iso.matches()) {
            try {
                long hours = iso.group(1) == null ? 0 : Long.parseLong(iso.group(1));
                long minutes = iso.group(2) == null ? 0 : Long.parseLong(iso.group(2));
                long secs = iso.group(3) == null ? 0 : (long) Double.parseDouble(iso.group(3));
                long total = hours * 3600L + minutes * 60L + secs;
                return hours > 0
                        ? String.format(Locale.ROOT, "%d:%02d:%02d", total / 3600, (total / 60) % 60, total % 60)
                        : String.format(Locale.ROOT, "%d:%02d", total / 60, total % 60);
            } catch (Exception ignored) { }
        }
        return value;
    }

    private void loadPreviewImage(String imageUrl, String pageUrl, TextView placeholder) {
        mediaExecutor.execute(() -> {
            Bitmap bitmap = null;
            java.net.HttpURLConnection connection = null;
            try {
                java.net.URL resolvedImage = new java.net.URL(new java.net.URL(pageUrl), imageUrl);
                connection = (java.net.HttpURLConnection) resolvedImage.openConnection();
                connection.setConnectTimeout(6000);
                connection.setReadTimeout(10000);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36");
                connection.setRequestProperty("Referer", pageUrl);
                connection.setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8");
                int declaredLength = connection.getContentLength();
                if (declaredLength < 0 || declaredLength <= 3 * 1024 * 1024) {
                    try (java.io.InputStream in = connection.getInputStream();
                         java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                        byte[] buffer = new byte[8192];
                        int count;
                        int total = 0;
                        while ((count = in.read(buffer)) != -1) {
                            total += count;
                            if (total > 3 * 1024 * 1024) break;
                            out.write(buffer, 0, count);
                        }
                        if (total <= 3 * 1024 * 1024) {
                            byte[] bytes = out.toByteArray();
                            BitmapFactory.Options bounds = new BitmapFactory.Options();
                            bounds.inJustDecodeBounds = true;
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
                            BitmapFactory.Options decode = new BitmapFactory.Options();
                            int largest = Math.max(bounds.outWidth, bounds.outHeight);
                            while (largest > 640) {
                                decode.inSampleSize *= 2;
                                largest /= 2;
                            }
                            bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, decode);
                        }
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (connection != null) connection.disconnect();
            }
            final Bitmap result = bitmap;
            main.post(() -> {
                if (result != null && linkPreviewCard != null && pageUrl.equals(previewRequestedUrl)) {
                    linkPreviewImage.setImageBitmap(result);
                    if (placeholder != null) placeholder.setVisibility(View.GONE);
                    stopPreviewPulse();
                }
            });
        });
    }

    private View actionCard(String title, String subtitle, int iconRes, int[] colors, Runnable action) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(15), dp(15), dp(15), dp(14));
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(roundGradient(colors, 23));
        card.setFocusable(true);
        card.setClickable(true);
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setPadding(dp(1), dp(1), dp(1), dp(1));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setBackground(round(Color.argb(42, 255, 255, 255), 10, Color.argb(60, 255, 255, 255)));
        card.addView(icon, params(dp(28), dp(28), 0, 0, 0, 7));
        card.addView(text(title, 21, Color.WHITE, true));
        TextView detail = text(subtitle, 10, Color.rgb(235, 244, 255), false);
        detail.setPadding(0, dp(4), 0, dp(7));
        card.addView(detail);
        card.addView(text("ابدأ الآن  ←", 11, Color.WHITE, true));
        card.setOnClickListener(v -> action.run());
        card.setOnFocusChangeListener((v, focused) -> v.setAlpha(focused ? 0.88f : 1f));
        return card;
    }

    private View featureTile(String title, int iconRes, Runnable action) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(5), dp(9), dp(5), dp(8));
        tile.setBackground(round(SURFACE_2, 18, Color.rgb(55, 76, 108)));
        tile.setFocusable(true);
        tile.setClickable(true);

        FrameLayout iconFrame = new FrameLayout(this);
        iconFrame.setBackground(round(SURFACE, 15, Color.rgb(58, 82, 116)));
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(CYAN);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(dp(27), dp(27), Gravity.CENTER);
        iconFrame.addView(icon, iconLp);
        LinearLayout.LayoutParams frameLp = new LinearLayout.LayoutParams(dp(48), dp(48));
        frameLp.gravity = Gravity.CENTER_HORIZONTAL;
        tile.addView(iconFrame, frameLp);

        TextView label = text(title, 11, TEXT, true);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setIncludeFontPadding(false);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(-1, -2);
        labelLp.topMargin = dp(8);
        tile.addView(label, labelLp);

        tile.setContentDescription(title);
        tile.setOnClickListener(v -> action.run());
        tile.setOnFocusChangeListener((v, focused) -> {
            tile.setBackground(round(focused ? SURFACE : SURFACE_2, 18,
                    focused ? CYAN : Color.rgb(55, 76, 108)));
            iconFrame.setBackground(round(focused ? SURFACE_2 : SURFACE, 15,
                    focused ? CYAN : Color.rgb(58, 82, 116)));
            tile.setAlpha(focused ? 0.92f : 1f);
        });
        return tile;
    }

    private View sectionTitle(String title, String subtitle) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(3), 0, dp(12));
        box.addView(text(title, 17, TEXT, true));
        box.addView(text(subtitle, 11, MUTED, false));
        return box;
    }

    private View navItem(String label, int iconRes, Runnable action) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setFocusable(true);
        item.setClickable(true);
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(CYAN);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        item.addView(icon, new LinearLayout.LayoutParams(dp(23), dp(23)));
        TextView title = text(label, 10, MUTED, true);
        title.setGravity(Gravity.CENTER);
        item.addView(title);
        item.setContentDescription(label);
        item.setOnClickListener(v -> action.run());
        item.setOnFocusChangeListener((v, focused) -> {
            v.setAlpha(focused ? 0.78f : 1f);
            title.setTextColor(focused ? TEXT : MUTED);
        });
        return item;
    }

    private View actionGridSection(String title, String[] labels, int[] icons, Runnable[] actions) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(11), dp(10), dp(11), dp(10));
        card.setBackground(round(SURFACE_2, 16, Color.rgb(48, 67, 96)));
        TextView heading = text(title, 15, TEXT, true);
        heading.setPadding(dp(3), 0, dp(3), dp(8));
        card.addView(heading);
        int count = Math.min(labels.length, Math.min(icons.length, actions.length));
        for (int i = 0; i < count; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            for (int col = i; col < Math.min(i + 2, count); col++) {
                final Runnable action = actions[col];
                LinearLayout tile = new LinearLayout(this);
                tile.setOrientation(LinearLayout.HORIZONTAL);
                tile.setGravity(Gravity.CENTER_VERTICAL);
                tile.setPadding(dp(11), dp(9), dp(9), dp(9));
                tile.setBackground(round(SURFACE, 12, Color.rgb(54, 73, 101)));
                ImageView icon = new ImageView(this);
                icon.setImageResource(icons[col]);
                icon.setColorFilter(CYAN);
                tile.addView(icon, new LinearLayout.LayoutParams(dp(23), dp(23)));
                TextView label = text(labels[col], 12, TEXT, true);
                label.setSingleLine(true);
                label.setPadding(dp(9), 0, 0, 0);
                tile.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
                tile.setFocusable(true);
                tile.setClickable(true);
                tile.setContentDescription(labels[col]);
                tile.setOnClickListener(v -> action.run());
                tile.setOnFocusChangeListener((v, focused) ->
                        tile.setBackground(round(focused ? SURFACE_2 : SURFACE, 12,
                                focused ? CYAN : Color.rgb(54, 73, 101))));
                LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(0, dp(54), 1);
                if (col > i) tileLp.leftMargin = dp(7);
                row.addView(tile, tileLp);
            }
            if ((count % 2) != 0 && i + 1 >= count) {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, dp(54), 1));
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) rowLp.topMargin = dp(7);
            card.addView(row, rowLp);
        }
        return card;
    }

    private View treeSection(String title, int iconRes, String subtitle, String[] labels,
                              int[] icons, Runnable[] actions) {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setBackground(round(SURFACE_2, 16, Color.rgb(48, 67, 96)));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(13), dp(11), dp(13), dp(11));

        ImageView leading = new ImageView(this);
        leading.setImageResource(iconRes);
        leading.setColorFilter(CYAN);
        header.addView(leading, new LinearLayout.LayoutParams(dp(25), dp(25)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(10), 0, dp(6), 0);
        titles.addView(text(title, 14, TEXT, true));
        titles.addView(text(subtitle, 10, MUTED, false));
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));

        TextView arrow = text("⌄", 22, CYAN, true);
        header.addView(arrow, new LinearLayout.LayoutParams(dp(28), -2));
        section.addView(header);

        LinearLayout children = new LinearLayout(this);
        children.setOrientation(LinearLayout.VERTICAL);
        children.setPadding(dp(10), 0, dp(10), dp(8));
        int count = Math.min(labels.length, Math.min(icons.length, actions.length));
        for (int i = 0; i < count; i++) {
            final Runnable action = actions[i];
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(12), dp(9), dp(12), dp(9));
            item.setBackground(round(SURFACE, 11, Color.rgb(54, 73, 101)));

            ImageView icon = new ImageView(this);
            icon.setImageResource(icons[i]);
            icon.setColorFilter(CYAN);
            item.addView(icon, new LinearLayout.LayoutParams(dp(22), dp(22)));

            TextView label = text(labels[i], 12, TEXT, true);
            label.setPadding(dp(10), 0, 0, 0);
            item.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            item.addView(text("‹", 18, MUTED, true));

            LinearLayout.LayoutParams rowParams = params(-1, dp(44), 0, 0, 0, 5);
            children.addView(item, rowParams);
            item.setFocusable(true);
            item.setClickable(true);
            item.setOnClickListener(v -> action.run());
            item.setOnFocusChangeListener((v, focused) ->
                    item.setBackground(round(focused ? SURFACE_2 : SURFACE, 11,
                            focused ? CYAN : Color.rgb(54, 73, 101))));
        }
        ScrollView childScroll = new ScrollView(this);
        childScroll.setFillViewport(false);
        childScroll.setVerticalScrollBarEnabled(true);
        childScroll.addView(children, new ScrollView.LayoutParams(-1, -2));
        int childHeight = Math.min(count * dp(49), dp(176));
        section.addView(childScroll, new LinearLayout.LayoutParams(-1, childHeight));
        childScroll.setVisibility(View.GONE);
        header.setFocusable(true);
        header.setClickable(true);
        header.setOnClickListener(v -> {
            boolean opening = childScroll.getVisibility() != View.VISIBLE;
            childScroll.setVisibility(opening ? View.VISIBLE : View.GONE);
            arrow.setText(opening ? "⌃" : "⌄");
        });
        return section;
    }

    private void showSettingsMenu() {
        new AlertDialog.Builder(this).setTitle("الإعدادات")
                .setItems(new String[]{"البحث عن التحديثات", "جدولة التنزيلات", "المحركات", "تقارير الأعطال", "مساحة التطبيق", "معلومات التطبيق"}, (dialog, which) -> {
                    if (which == 0) {
                        new AppUpdater(this).checkForUpdate(true);
                    } else if (which == 1) {
                        DownloadScheduler.show(this);
                    } else if (which == 2) {
                        ExtractorSettingsDialog.show(this);
                    } else if (which == 3) {
                        showAllDiagnosticReports();
                    } else if (which == 4) {
                        StorageUsageDialog.show(this);
                    } else {
                        new AlertDialog.Builder(this)
                                .setTitle("AboAdam Share")
                                .setMessage("مشاركة الملفات بسرعة وأمان عبر الشبكة المحلية.")
                                .setPositiveButton("حسنًا", null).show();
                    }
                }).show();
    }

    private void showAllDiagnosticReports() {
        String download = getSharedPreferences("AboEzzatSharePrefs", MODE_PRIVATE)
                .getString("latest_download_diagnostic", "");
        String transfer = getSharedPreferences("transfer_diagnostics", MODE_PRIVATE)
                .getString("last_report", "");
        String report = "AboAdam Share • آخر تقارير الأعطال\n\n"
                + "=== التنزيل والاستخراج ===\n"
                + (download.isEmpty() ? "لا توجد تقارير تنزيل محفوظة.\n" : download)
                + "\n=== المشاركة والنقل المحلي ===\n"
                + (transfer.isEmpty() ? "لا توجد تقارير نقل محفوظة.\n" : transfer);
        new AlertDialog.Builder(this).setTitle("تقارير الأعطال")
                .setMessage(report)
                .setPositiveButton("نسخ الكل", (d, w) -> {
                    android.content.ClipboardManager cb = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cb != null) cb.setPrimaryClip(android.content.ClipData.newPlainText("AboAdam Share diagnostics", report));
                    toast("تم نسخ تقارير الأعطال");
                })
                .setNeutralButton("مشاركة الكل", (d, w) -> {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_SUBJECT, "AboAdam Share • تقارير الأعطال");
                    share.putExtra(Intent.EXTRA_TEXT, report);
                    startActivity(Intent.createChooser(share, "مشاركة التقارير"));
                })
                .setNegativeButton("إغلاق", null).show();
    }

    private void startReceiver() {
        SharedPreferences prefs = getSharedPreferences("transfer_service_state", MODE_PRIVATE);
        if (prefs.getBoolean("running", false)) {
            if (TransferForegroundService.isTransferActive(this)) {
                toast("لا يمكن إيقاف بوابة الاستقبال أثناء نقل الملفات. ستتوقف تلقائيًا بعد اكتمال النقل.");
                return;
            }
            TransferForegroundService.stop(this);
            setConnection("جارٍ إيقاف الاستقبال…", false);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
            return;
        }
        setConnection("جارٍ تجهيز الاستقبال الآمن…", true);
        TransferForegroundService.start(this);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_NOTIFICATIONS) {
            // Android permits foreground-service startup even if notification display is declined.
            setConnection("جارٍ تجهيز الاستقبال…", true);
            TransferForegroundService.start(this);
        } else if (requestCode == REQUEST_MEDIA_PERMISSIONS) {
            String kind = pendingMediaKind;
            pendingMediaKind = "";
            boolean granted = false;
            if (kind != null) {
                String permission = "image".equals(kind) ? Manifest.permission.READ_MEDIA_IMAGES
                        : "video".equals(kind) ? Manifest.permission.READ_MEDIA_VIDEO
                        : "audio".equals(kind) ? Manifest.permission.READ_MEDIA_AUDIO
                        : Manifest.permission.READ_EXTERNAL_STORAGE;
                granted = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
                        || (Build.VERSION.SDK_INT >= 34
                        && ("image".equals(kind) || "video".equals(kind))
                        && checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
                        == PackageManager.PERMISSION_GRANTED);
            }
            if (granted && kind != null && !kind.isEmpty()) showMediaLibrary(kind);
            else toast("لازم تسمح بالوصول للملفات علشان نعرضها");
        }
    }

    private void refreshReceiverState() {
        SharedPreferences prefs = getSharedPreferences("transfer_service_state", MODE_PRIVATE);
        if (prefs.getBoolean("running", false)) {
            String host = prefs.getString("host", "");
            int port = prefs.getInt("port", 0);
            activeInvite = prefs.getString("invite", "");
            setConnection("الاستقبال يعمل • " + host, true);
            if (!activeInvite.isEmpty() && port > 0) {
                // The QR is shown only when the user taps Receive, not on every resume.
            }
        } else {
            setConnection("الاستقبال متوقف", false);
        }
    }

    private void showReceiveDialog(String host, int port, String invite) {
        if (isFinishing() || invite == null || invite.isEmpty()) return;
        LinearLayout content = dialogContent();
        TextView title = text("الاستقبال جاهز • NFC أو QR", 21, TEXT, true);
        title.setGravity(Gravity.CENTER);
        content.addView(title);
        TextView sub = text("افتح شاشة الإرسال على الهاتف الآخر، ثم قرّب ظهر الهاتفين من بعضهما. اترك هذه الشاشة مفتوحة. يمكنك أيضًا استخدام QR.", 12, MUTED, false);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(8), 0, dp(14));
        content.addView(sub);
        ImageView qr = new ImageView(this);
        String browserPairUrl = "http://" + host + ":" + port + "/pair?invite="
                + android.net.Uri.encode(invite);
        qr.setImageBitmap(makeQr(browserPairUrl));
        qr.setBackground(round(Color.WHITE, 18, Color.WHITE));
        qr.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(dp(236), dp(236));
        qrLp.gravity = Gravity.CENTER;
        content.addView(qr, qrLp);
        TextView address = text(host + ":" + port, 14, CYAN, true);
        address.setGravity(Gravity.CENTER);
        address.setPadding(0, dp(12), 0, dp(3));
        content.addView(address);
        TextView hint = text("NFC يبدأ الاقتران فقط؛ نقل الملفات يتم عبر اتصال Wi-Fi محلي مشفّر. لا تغلق الاستقبال أثناء النقل.", 11, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        content.addView(hint);
        Button webShare = new Button(this);
        webShare.setText("مشاركة ملفات عبر المتصفح");
        webShare.setOnClickListener(v -> {
            activeInvite = invite;
            openWebSharePicker();
        });
        content.addView(webShare, params(-1, -2, 0, 12, 0, 0));
        receiveQrDialog = new AlertDialog.Builder(this, R.style.ModernDialogTheme).setView(content)
                .setNegativeButton("إيقاف الاستقبال", (d, w) -> TransferForegroundService.stop(this))
                .setPositiveButton("إخفاء الرمز", null).create();
        receiveQrDialog.setOnDismissListener(d -> receiveQrDialog = null);
        receiveQrDialog.show();
        if (receiveQrDialog.getWindow() != null) {
            receiveQrDialog.getWindow().setBackgroundDrawable(round(SURFACE, 22, SURFACE));
            receiveQrDialog.getWindow().setLayout(-1, -2);
        }
    }

    private Bitmap makeQr(String value) {
        try {
            Hashtable<EncodeHintType, Object> hints = new Hashtable<>();
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            hints.put(EncodeHintType.MARGIN, 2);
            BitMatrix matrix = new MultiFormatWriter().encode(value, BarcodeFormat.QR_CODE, 640, 640, hints);
            Bitmap bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888);
            for (int x = 0; x < 640; x++) for (int y = 0; y < 640; y++)
                bitmap.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
            return bitmap;
        } catch (Exception error) { return null; }
    }

    /** Full-screen installed-app browser with live search and multi-select export. */
    private void showInstalledApps() {
        PackageManager pm = getPackageManager();
        Intent launchable = new Intent(Intent.ACTION_MAIN, null);
        launchable.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> activities = pm.queryIntentActivities(launchable, 0);
        java.util.LinkedHashMap<String, ApplicationInfo> unique = new java.util.LinkedHashMap<>();
        for (ResolveInfo item : activities) {
            if (item.activityInfo == null) continue;
            String packageName = item.activityInfo.packageName;
            if (packageName == null || packageName.equals(getPackageName())) continue;
            try { unique.put(packageName, pm.getApplicationInfo(packageName, 0)); }
            catch (PackageManager.NameNotFoundException ignored) { }
        }
        ArrayList<ApplicationInfo> apps = new ArrayList<>(unique.values());
        Collections.sort(apps, (a, b) -> pm.getApplicationLabel(a).toString()
                .compareToIgnoreCase(pm.getApplicationLabel(b).toString()));
        if (apps.isEmpty()) { toast("لم يتم العثور على تطبيقات قابلة للمشاركة"); return; }

        java.util.HashSet<String> checked = new java.util.HashSet<>();
        LinearLayout content = dialogContent();
        content.setBackgroundColor(BG);
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("ابحث عن تطبيق بالاسم…");
        search.setTextColor(TEXT);
        search.setHintTextColor(MUTED);
        search.setCompoundDrawablePadding(dp(8));
        content.addView(search, params(-1, 50, 0, 0, 0, 10));
        TextView count = text("0 تطبيق محدد • " + apps.size() + " تطبيق", 12, MUTED, true);
        content.addView(count, params(-1, -2, 0, 0, 0, 8));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(Math.max(2, Math.min(4, ((int)(getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density) - 40) / 104)));
        scroll.addView(grid);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.ModernDialogTheme)
                .setTitle("التطبيقات المثبتة").setView(content)
                .setNegativeButton("إغلاق", null).setPositiveButton("تصدير وإرسال", null).create();

        final Runnable[] renderHolder = new Runnable[1];
        renderHolder[0] = () -> {
            grid.removeAllViews();
            String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            int visible = 0;
            int columns = grid.getColumnCount();
            for (ApplicationInfo app : apps) {
                String label = pm.getApplicationLabel(app).toString();
                if (!query.isEmpty() && !label.toLowerCase(Locale.ROOT).contains(query)
                        && !app.packageName.toLowerCase(Locale.ROOT).contains(query)) continue;
                final String packageName = app.packageName;
                final boolean selected = checked.contains(packageName);
                LinearLayout tile = new LinearLayout(this);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);
                tile.setPadding(dp(6), dp(9), dp(6), dp(9));
                tile.setBackground(round(selected ? Color.rgb(30, 65, 86) : SURFACE_2, 14,
                        selected ? CYAN : Color.rgb(48, 68, 98)));
                ImageView icon = new ImageView(this);
                try { icon.setImageDrawable(pm.getApplicationIcon(app)); }
                catch (Exception ignored) { icon.setImageResource(R.drawable.ic_share_apps); }
                icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                tile.addView(icon, new LinearLayout.LayoutParams(dp(52), dp(52)));
                TextView name = text(label, 11, TEXT, true);
                name.setGravity(Gravity.CENTER);
                name.setMaxLines(2);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                tile.addView(name, new LinearLayout.LayoutParams(-1, -2));
                TextView packageLabel = text("APK • " + human(new File(app.sourceDir).length()),
                        9, MUTED, false);
                packageLabel.setGravity(Gravity.CENTER);
                tile.addView(packageLabel);
                tile.setOnClickListener(v -> {
                    if (!checked.add(packageName)) checked.remove(packageName);
                    renderHolder[0].run();
                });
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                        GridLayout.spec(visible / columns), GridLayout.spec(visible % columns, 1f));
                lp.width = 0; lp.height = -2;
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                grid.addView(tile, lp);
                visible++;
            }
            count.setText(checked.size() + " تطبيق محدد • " + visible + " نتيجة");
            if (visible == 0) {
                TextView empty = text("لا توجد تطبيقات مطابقة للبحث", 14, MUTED, false);
                empty.setGravity(Gravity.CENTER);
                grid.addView(empty, new GridLayout.LayoutParams(
                        GridLayout.spec(0), GridLayout.spec(0, columns)));
            }
        };
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int before, int count) { renderHolder[0].run(); }
            @Override public void afterTextChanged(android.text.Editable e) {}
        });
        renderHolder[0].run();
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                ArrayList<ApplicationInfo> selected = new ArrayList<>();
                for (ApplicationInfo app : apps) if (checked.contains(app.packageName)) selected.add(app);
                if (selected.isEmpty()) { toast("اختر تطبيقًا واحدًا على الأقل"); return; }
                dialog.dismiss();
                exportSelectedApps(selected);
            });
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(round(SURFACE, 18, SURFACE));
                dialog.getWindow().setLayout(-1, -1);
            }
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(round(SURFACE, 18, SURFACE));
            dialog.getWindow().setLayout(-1, -1);
        }
    }

    private void exportSelectedApps(ArrayList<ApplicationInfo> apps) {
        new Thread(() -> {
            ArrayList<Uri> exportedUris = new ArrayList<>();
            ArrayList<String> exportedNames = new ArrayList<>();
            try {
                File root = getExternalFilesDir("shared-apks");
                if (root == null) throw new java.io.IOException("مساحة التخزين غير متاحة");
                if (!root.exists() && !root.mkdirs()) throw new java.io.IOException("تعذّر إنشاء مجلد APK");
                for (ApplicationInfo app : apps) {
                    File source = new File(app.sourceDir);
                    String safePackage = app.packageName.replaceAll("[^A-Za-z0-9._-]", "_");
                    File target = new File(root, safePackage + ".apk");
                    try (FileInputStream input = new FileInputStream(source);
                         FileOutputStream output = new FileOutputStream(target, false)) {
                        byte[] buffer = new byte[64 * 1024];
                        int count;
                        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                        output.getFD().sync();
                    }
                    Uri contentUri = androidx.core.content.FileProvider.getUriForFile(
                            this, getPackageName() + ".fileprovider", target);
                    exportedUris.add(contentUri);
                    exportedNames.add(safePackage + ".apk");
                }
                main.post(() -> {
                    selectedUris.clear();
                    selectedNames.clear();
                    selectedUris.addAll(exportedUris);
                    selectedNames.addAll(exportedNames);
                    toast("تم تجهيز " + exportedUris.size() + " تطبيق للمشاركة");
                    showInviteEntry();
                });
            } catch (Exception error) {
                main.post(() -> toast("تعذّر تجهيز التطبيقات: " +
                        (error.getMessage() == null ? "خطأ غير معروف" : error.getMessage())));
            }
        }, "AboAdamApkExporter").start();
    }

    private void openWebSharePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(intent, PICK_WEB_FILES); }
        catch (Exception error) { toast("تعذّر فتح مدير الملفات"); }
    }

    private void startWebShare() {
        if (selectedUris.isEmpty()) { toast("اختر ملفات للمشاركة أولاً"); return; }
        if (webShareServer != null) webShareServer.close();
        ArrayList<WebShareServer.SharedFile> files = new ArrayList<>();
        for (int i = 0; i < selectedUris.size(); i++) {
            files.add(new WebShareServer.SharedFile(selectedUris.get(i), selectedNames.get(i)));
        }
        webShareServer = new WebShareServer(this, files, new WebShareServer.Listener() {
            @Override public void onStarted(String url) {
                runOnUiThread(() -> showWebShareDialog(url));
            }
            @Override public void onError(String message) {
                runOnUiThread(() -> toast(message));
            }
        });
        try { webShareServer.start(); }
        catch (Exception error) {
            toast(error.getMessage() == null ? "تعذّر تشغيل مشاركة الويب" : error.getMessage());
            webShareServer.close();
            webShareServer = null;
        }
    }

    private void showWebShareDialog(String url) {
        if (isFinishing()) return;
        LinearLayout box = dialogContent();
        TextView title = text("مشاركة بدون تثبيت التطبيق", 20, TEXT, true);
        title.setGravity(Gravity.CENTER);
        box.addView(title);
        TextView hint = text("امسح الرمز بكاميرا الهاتف الآخر. يجب أن يكون الجهازان على نفس Wi-Fi أو نقطة الاتصال.", 12, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(8), 0, dp(14));
        box.addView(hint);
        ImageView qr = new ImageView(this);
        qr.setImageBitmap(makeQr(url));
        qr.setBackground(round(Color.WHITE, 18, Color.WHITE));
        qr.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(dp(236), dp(236));
        qrLp.gravity = Gravity.CENTER;
        box.addView(qr, qrLp);
        TextView address = text(url, 12, CYAN, true);
        address.setGravity(Gravity.CENTER);
        address.setPadding(0, dp(12), 0, dp(4));
        box.addView(address);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(box)
                .setPositiveButton("إخفاء", null)
                .setNegativeButton("إيقاف المشاركة", (d, w) -> {
                    if (webShareServer != null) { webShareServer.close(); webShareServer = null; }
                    toast("تم إيقاف مشاركة الويب");
                }).setCancelable(false).create();
        dialog.show();
    }

    private void showDownloadCenter() {
        LinearLayout box = dialogContent();
        TextView intro = text("تنزيل فيديو أو صوت من الإنترنت", 17, TEXT, true);
        box.addView(intro);
        TextView hint = text("شارك رابط الفيديو من التطبيق الأصلي إلى AboAdam Share، أو الصق رابط الصفحة هنا لاستخراج الجودات والصوت.", 12, MUTED, false);
        hint.setPadding(0, dp(8), 0, dp(14));
        box.addView(hint);
        EditText url = new EditText(this);
        url.setSingleLine(true);
        url.setHint("رابط صفحة الفيديو أو ملف الوسائط");
        url.setTextColor(TEXT);
        url.setHintTextColor(MUTED);
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        url.setImeOptions(EditorInfo.IME_ACTION_GO);
        box.addView(urlInputRow(url), params(-1, 48, 0, 0, 0, 12));
        url.setOnEditorActionListener((v, actionId, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE
                    || actionId == EditorInfo.IME_ACTION_SEARCH || enter) {
                startDownloadFromInput(url);
                return true;
            }
            return false;
        });
        new AlertDialog.Builder(this).setTitle("قسم التنزيل")
                .setView(box).setNegativeButton("إغلاق", null)
                .setPositiveButton("تحليل الرابط", (d, w) -> startDownloadFromInput(url))
                .setNeutralButton("سجل التنزيلات", (d, w) -> DownloadManagerDialog.show(this, "all", ""))
                .show();
    }

    private LinearLayout urlInputRow(EditText editText) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(round(SURFACE, 12, Color.rgb(48, 68, 98)));
        editText.setBackgroundColor(Color.TRANSPARENT);
        editText.setPadding(dp(12), 0, dp(8), 0);
        row.addView(editText, new LinearLayout.LayoutParams(0, -1, 1f));
        TextView clear = new TextView(this);
        clear.setText("×");
        clear.setTextColor(TEXT);
        clear.setTextSize(25);
        clear.setGravity(Gravity.CENTER);
        clear.setContentDescription("مسح الرابط");
        clear.setFocusable(true);
        clear.setClickable(true);
        clear.setPadding(dp(12), 0, dp(12), 0);
        TextView paste = new TextView(this);
        paste.setText("لصق");
        paste.setTextColor(CYAN);
        paste.setTextSize(12);
        paste.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        paste.setGravity(Gravity.CENTER);
        paste.setContentDescription("لصق رابط من الحافظة");
        paste.setFocusable(true);
        paste.setClickable(true);
        paste.setPadding(dp(8), 0, dp(8), 0);
        row.addView(paste, new LinearLayout.LayoutParams(dp(48), -1));
        paste.setOnClickListener(v -> {
            try {
                android.content.ClipboardManager clipboard =
                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                android.content.ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
                if (clip == null || clip.getItemCount() == 0) {
                    toast("الحافظة لا تحتوي على رابط.");
                    return;
                }
                CharSequence value = clip.getItemAt(0).coerceToText(this);
                if (value == null || value.toString().trim().isEmpty()) {
                    toast("الحافظة لا تحتوي على نص.");
                    return;
                }
                editText.setText(value.toString().trim());
                editText.setSelection(editText.length());
                editText.requestFocus();
            } catch (Exception error) {
                toast("تعذر قراءة الحافظة.");
            }
        });
        row.addView(clear, new LinearLayout.LayoutParams(dp(42), -1));
        clear.setOnClickListener(v -> {
            editText.setText("");
            editText.requestFocus();
        });
        return row;
    }

    private void hideKeyboard(View view) {
        try {
            InputMethodManager keyboard = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (keyboard != null && view != null)
                keyboard.hideSoftInputFromWindow(view.getWindowToken(), 0);
        } catch (Exception ignored) { }
    }

    private void startDownloadFromInput(EditText editText) {
        if (editText == null) return;
        String raw = editText.getText() == null ? "" : editText.getText().toString().trim();
        String value = SocialMediaDownloadFlow.findUrl(raw);
        if (value == null) {
            toast("اكتب رابطًا صحيحًا يبدأ بـ https:// أو http://");
            editText.requestFocus();
            return;
        }
        hideKeyboard(editText);
        editText.clearFocus();
        // Keep the viewport anchored at the top; results are inserted directly
        // beneath the search field instead of jumping the whole page.
        previewRequestedUrl = value;
        previewMediaUrl = "";
        previewAudioUrl = "";
        previewTitleValue = "";
        previewSourceUrl = value;
        linkPreviewTitle.setText("");
        linkPreviewTitle.setVisibility(View.GONE);
        previewMediaHeaders = java.util.Collections.emptyMap();
        videoChoices = java.util.Collections.emptyList();
        startPreviewPulse();
        if (linkPreviewPlaceholder != null) {
            linkPreviewPlaceholder.setText("جاري البحث عن الفيديو وتجهيز المعاينة…");
            linkPreviewPlaceholder.setVisibility(View.VISIBLE);
        }
        if (linkPreviewImage != null) linkPreviewImage.setImageDrawable(null);
        audioAvailableForPreview = false;
        if (qualityOptionsPanel != null) qualityOptionsPanel.setVisibility(View.GONE);
        if (extractedPreviewCard != null) extractedPreviewCard.setVisibility(View.GONE);
        if (linkPreviewCard != null) linkPreviewCard.setVisibility(View.VISIBLE);

        try {
            if (SocialMediaDownloadFlow.isSupportedPage(value)) {
                loadLinkPreview(value);
                SocialMediaDownloadFlow.start(this, value, new SocialMediaDownloadFlow.PreviewListener() {
                    @Override public void onPreviewReady(String title, String thumbnailUrl, String mediaUrl,
                                                         String audioUrl, java.util.Map<String, String> headers) {
                        main.post(() -> {
                            if (!isFinishing() && value.equals(previewRequestedUrl)) {
                                showExtractedPreview(value, title, mediaUrl, audioUrl, headers);
                                if (thumbnailUrl != null && !thumbnailUrl.trim().isEmpty())
                                    loadPreviewImage(thumbnailUrl, value, linkPreviewPlaceholder);
                                if (linkPreviewCard != null) linkPreviewCard.setVisibility(View.VISIBLE);
                            }
                        });
                    }
                    @Override public void onOptionsReady(
                            java.util.List<SocialMediaDownloadFlow.FormatChoice> choices,
                            boolean audioAvailable) {
                        main.post(() -> {
                            if (!isFinishing() && value.equals(previewRequestedUrl)) {
                                videoChoices = choices == null ? java.util.Collections.emptyList()
                                        : new java.util.ArrayList<>(choices);
                                audioAvailableForPreview = audioAvailable;
                                // Start collecting audio qualities in the background as soon as
                                // video formats are ready; opening the music tab only displays cache.
                                SocialMediaDownloadFlow.preloadAudio(HomeActivity.this, value);
                                if (qualityOptionsDialog != null && qualityOptionsDialog.isShowing()
                                        && !videoChoices.isEmpty())
                                    showQualityOptions(videoChoices, audioAvailableForPreview, value);
                                if (previewMediaUrl != null && !previewMediaUrl.isEmpty()
                                        && (linkPreviewImage.getDrawable() == null)) {
                                    linkPreviewPlaceholder.setText("تم العثور على الفيديو • جاري تحميل الصورة");
                                }
                                if (videoChoices.isEmpty() && !audioAvailable)
                                    toast("لم تصل جودات من المصدر حتى الآن. راجع تقرير التشخيص.");
                            }
                        });
                    }
                });
            } else {
                BrowserFileDownloader.start(this, value, "video", "video/mp4", value);
            }
        } catch (Exception error) {
            android.util.Log.e("AboAdamDownloader", "Unable to start link extraction: " + value, error);
            toast("تعذّر بدء استخراج الرابط. افتح تقرير التشخيص لمعرفة السبب.");
        }
    }

    private void startPreviewPulse() {
        stopPreviewPulse();
        if (linkPreviewPlaceholder == null) return;
        linkPreviewPlaceholder.setAlpha(0.42f);
        previewPulseAnimator = android.animation.ValueAnimator.ofFloat(0.42f, 1.0f);
        previewPulseAnimator.setDuration(850L);
        previewPulseAnimator.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        previewPulseAnimator.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        previewPulseAnimator.addUpdateListener(animator -> {
            if (linkPreviewPlaceholder != null)
                linkPreviewPlaceholder.setAlpha((Float) animator.getAnimatedValue());
        });
        previewPulseAnimator.start();
    }

    private void stopPreviewPulse() {
        if (previewPulseAnimator != null) {
            previewPulseAnimator.cancel();
            previewPulseAnimator = null;
        }
        if (linkPreviewPlaceholder != null) linkPreviewPlaceholder.setAlpha(1f);
    }

    private void loadPreviewFrame(String mediaUrl, java.util.Map<String, String> headers, String sourceUrl) {
        if (mediaUrl == null || mediaUrl.trim().isEmpty()) return;
        mediaExecutor.execute(() -> {
            android.media.MediaMetadataRetriever retriever = new android.media.MediaMetadataRetriever();
            Bitmap frame = null;
            try {
                java.util.HashMap<String, String> requestHeaders = new java.util.HashMap<>();
                if (headers != null) requestHeaders.putAll(headers);
                if (!requestHeaders.containsKey("User-Agent") && !requestHeaders.containsKey("user-agent"))
                    requestHeaders.put("User-Agent", android.webkit.WebSettings.getDefaultUserAgent(this));
                if (!requestHeaders.containsKey("Referer") && !requestHeaders.containsKey("referer"))
                    requestHeaders.put("Referer", sourceUrl);
                retriever.setDataSource(mediaUrl, requestHeaders);
                frame = retriever.getFrameAtTime(1_000_000L,
                        android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (frame == null) frame = retriever.getFrameAtTime();
            } catch (Exception ignored) {
            } finally {
                try { retriever.release(); } catch (Exception ignored) { }
            }
            final Bitmap result = frame;
            main.post(() -> {
                if (isFinishing() || !sourceUrl.equals(previewRequestedUrl)
                        || !mediaUrl.equals(previewMediaUrl) || result == null
                        || linkPreviewImage == null) return;
                if (linkPreviewImage.getDrawable() == null) {
                    linkPreviewImage.setImageBitmap(result);
                    linkPreviewImage.setVisibility(View.VISIBLE);
                    if (linkPreviewPlaceholder != null) linkPreviewPlaceholder.setVisibility(View.GONE);
                }
            });
        });
    }

    private static boolean isYouTubePageUrl(String value) {
        try {
            String host = Uri.parse(value == null ? "" : value).getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("youtube.com") || host.endsWith(".youtube.com")
                    || host.equals("youtu.be") || host.equals("youtube-nocookie.com")
                    || host.endsWith(".youtube-nocookie.com");
        } catch (Exception ignored) { return false; }
    }

    private void showExtractedPreview(String sourceUrl, String title, String mediaUrl, String audioUrl,
                                      java.util.Map<String, String> headers) {
        if (isFinishing() || !sourceUrl.equals(previewRequestedUrl)
                || mediaUrl == null || mediaUrl.trim().isEmpty()
                || extractedPreviewPlayerView == null) return;
        if (isYouTubePageUrl(sourceUrl) && (audioUrl == null || audioUrl.trim().isEmpty())) {
            // Never preview a YouTube muxed/default-language stream when Arabic audio
            // was not explicitly resolved by the language-aware extractor.
            DownloadDiagnostics.recordExtraction(this, sourceUrl,
                    "تم رفض معاينة YouTube: لا يوجد رابط صوت عربي مستقل ومؤكد؛ لن يتم تشغيل المسار الافتراضي.");
            toast("لم يتم تأكيد الصوت العربي لهذا الفيديو؛ تم إيقاف المعاينة بدل تشغيل صوت بلغة أخرى.");
            return;
        }
        String oldKey = previewMediaUrl + "|" + previewAudioUrl;
        String newAudio = audioUrl == null ? "" : audioUrl.trim();
        String newKey = mediaUrl + "|" + newAudio;
        boolean changed = !oldKey.equals(newKey);
        previewMediaUrl = mediaUrl;
        previewAudioUrl = newAudio;
        previewSourceUrl = sourceUrl;
        previewMediaHeaders = headers == null
                ? java.util.Collections.emptyMap() : new java.util.LinkedHashMap<>(headers);
        if (title != null && !title.trim().isEmpty()) {
            previewTitleValue = title.trim();
            linkPreviewTitle.setText(previewTitleValue);
            linkPreviewTitle.setVisibility(View.VISIBLE);
        } else if (previewTitleValue.isEmpty()) {
            previewTitleValue = "فيديو من " + Uri.parse(sourceUrl).getHost();
            linkPreviewTitle.setText(previewTitleValue);
            linkPreviewTitle.setVisibility(View.VISIBLE);
        }
        if (previewVideoTitleBelow != null)
            previewVideoTitleBelow.setText(previewTitleValue);
        if (previewSourceBelow != null) {
            previewSourceBelow.setText("المصدر: " + sourceUrl + "  ↗");
        }
        if (changed) {
            releasePreviewPlayer();
            if (extractedPreviewCard.getVisibility() == View.VISIBLE) {
                activePreviewKey = newKey;
                preparePreviewPlayer();
            }
        }
        linkPreviewImage.setVisibility(View.VISIBLE);
        if (linkPreviewImage.getDrawable() == null)
            loadPreviewFrame(mediaUrl, previewMediaHeaders, sourceUrl);
        linkPreviewImage.setContentDescription(previewTitleValue + "؛ اضغط لفتح المشغّل أسفل الصورة");
        linkPreviewCard.setContentDescription("صورة الفيديو؛ اضغط عليها لفتح المشغل أسفلها");
    }

    private void showDirectDownloadForUrl(String value) {
        new AlertDialog.Builder(this).setTitle("تنزيل الملف")
                .setMessage("تم استلام رابط مباشر. هل تريد بدء تنزيله؟")
                .setPositiveButton("تنزيل", (d, w) -> BrowserFileDownloader.start(
                        this, value, "video", "video/mp4", value))
                .setNeutralButton("إدارة التنزيلات", (d, w) -> DownloadManagerDialog.show(this, "all", value))
                .setNegativeButton("إلغاء", null).show();
    }

    private static final class MediaEntry {
        final Uri uri;
        final String name;
        final String mime;
        final long size;
        final long modified;
        MediaEntry(Uri uri, String name, String mime, long size, long modified) {
            this.uri = uri; this.name = name; this.mime = mime;
            this.size = size; this.modified = modified;
        }
    }

    private void showMediaLibrary(String kind) {
        pendingMediaKind = kind;
        if (Build.VERSION.SDK_INT >= 33) {
            String permission = "image".equals(kind) ? Manifest.permission.READ_MEDIA_IMAGES
                    : "video".equals(kind) ? Manifest.permission.READ_MEDIA_VIDEO
                    : "audio".equals(kind) ? Manifest.permission.READ_MEDIA_AUDIO : null;
            if (permission != null && checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                ArrayList<String> requested = new ArrayList<>();
                requested.add(permission);
                if (Build.VERSION.SDK_INT >= 34
                        && ("image".equals(kind) || "video".equals(kind)))
                    requested.add("android.permission.READ_MEDIA_VISUAL_USER_SELECTED");
                requestPermissions(requested.toArray(new String[0]), REQUEST_MEDIA_PERMISSIONS);
                return;
            }
        } else if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQUEST_MEDIA_PERMISSIONS);
            return;
        }
        final AlertDialog loading = new AlertDialog.Builder(this).setTitle(titleForMediaKind(kind))
                .setMessage("جارٍ فهرسة الملفات…").setNegativeButton("إلغاء", null).create();
        loading.show();
        mediaExecutor.execute(() -> {
            ArrayList<MediaEntry> entries = new ArrayList<>();
            String selection = null;
            String[] selectionArgs = null;
            if ("document".equals(kind)) {
                selection = MediaStore.MediaColumns.MIME_TYPE + " IS NOT NULL AND "
                        + MediaStore.MediaColumns.MIME_TYPE + " NOT LIKE ? AND "
                        + MediaStore.MediaColumns.MIME_TYPE + " NOT LIKE ? AND "
                        + MediaStore.MediaColumns.MIME_TYPE + " NOT LIKE ?";
                selectionArgs = new String[]{"image/%", "video/%", "audio/%"};
            }
            String[] columns = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED};
            ArrayList<String> volumes = new ArrayList<>();
            if (Build.VERSION.SDK_INT >= 29) {
                try { volumes.addAll(MediaStore.getExternalVolumeNames(this)); }
                catch (Exception ignored) { }
            }
            if (volumes.isEmpty()) volumes.add("external");
            try {
                for (String volume : volumes) {
                    Uri collection;
                    if ("image".equals(kind)) collection = Build.VERSION.SDK_INT >= 29
                            ? MediaStore.Images.Media.getContentUri(volume) : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                    else if ("video".equals(kind)) collection = Build.VERSION.SDK_INT >= 29
                            ? MediaStore.Video.Media.getContentUri(volume) : MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
                    else if ("audio".equals(kind)) collection = Build.VERSION.SDK_INT >= 29
                            ? MediaStore.Audio.Media.getContentUri(volume) : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
                    else collection = MediaStore.Files.getContentUri(volume);
                    try (Cursor cursor = getContentResolver().query(collection, columns, selection, selectionArgs,
                            MediaStore.MediaColumns.DATE_MODIFIED + " DESC")) {
                        if (cursor == null) continue;
                        int idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID);
                        int nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME);
                        int mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE);
                        int sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE);
                        int dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED);
                        while (cursor.moveToNext()) {
                            String name = cursor.getString(nameCol);
                            if (name == null) continue;
                            long id = cursor.getLong(idCol);
                            entries.add(new MediaEntry(Uri.withAppendedPath(collection, String.valueOf(id)),
                                    name, cursor.getString(mimeCol) == null ? "" : cursor.getString(mimeCol),
                                    cursor.getLong(sizeCol), cursor.getLong(dateCol)));
                        }
                    }
                }
            } catch (Exception error) {
                main.post(() -> {
                    if (!isFinishing()) loading.dismiss();
                    showTransferErrorReport("فهرسة " + titleForMediaKind(kind), error, null);
                });
                return;
            }
            main.post(() -> {
                if (isFinishing()) return;
                loading.dismiss();
                if (entries.isEmpty()) {
                    if ("video".equals(kind)) showEmptyVideoLibraryDialog();
                    else toast("لا توجد ملفات في هذا القسم");
                    return;
                }
                showMediaLibraryResults(kind, entries);
            });
        });
    }

    private void showEmptyVideoLibraryDialog() {
        new AlertDialog.Builder(this)
                .setTitle("لم تظهر الفيديوهات في الفهرس")
                .setMessage("قد تكون الفيديوهات محفوظة في مجلد أو تطبيق لا يظهر في فهرس الوسائط. افتح مستعرض ملفات Android لاختيار الفيديوهات مباشرة.")
                .setPositiveButton("تصفح فيديوهات الجهاز", (d, w) -> openVideoFallbackPicker())
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private void openVideoFallbackPicker() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.setType("video/*");
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(pick, PICK_VIDEO_FALLBACK);
        } catch (Exception error) {
            showTransferErrorReport("فتح مستعرض فيديوهات الجهاز", error, null);
        }
    }

    private void showMediaLibraryResults(String kind, ArrayList<MediaEntry> entries) {
        final ArrayList<MediaEntry> all = entries;
        Collections.sort(all, (a, b) -> Long.compare(b.modified, a.modified));
        final ArrayList<MediaEntry> chosen = new ArrayList<>();
        LinearLayout content = dialogContent();
        content.setBackgroundColor(BG);
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setTextColor(TEXT);
        search.setHintTextColor(MUTED);
        search.setHint("ابحث في جميع " + titleForMediaKind(kind) + "…");
        content.addView(search, params(-1, 50, 0, 0, 0, 8));

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        TextView count = text("0 ملف محدد • الأحدث أولًا", 12, MUTED, true);
        toolbar.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        Button layoutToggle = new Button(this);
        layoutToggle.setText("عرض قائمة");
        toolbar.addView(layoutToggle);
        Button groupToggle = new Button(this);
        groupToggle.setText("تجميع بالتاريخ");
        toolbar.addView(groupToggle);
        content.addView(toolbar);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(holder);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        final boolean[] grid = {true};
        final boolean[] groupByDate = {false};
        final int[] visibleCount = {180};
        Button more = new Button(this);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(titleForMediaKind(kind))
                .setView(content).setNegativeButton("إغلاق", null)
                .setPositiveButton("إرسال المحدد", null).create();

        final Runnable[] renderHolder = new Runnable[1];
        renderHolder[0] = () -> {
            holder.removeAllViews();
            String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            ArrayList<MediaEntry> filtered = new ArrayList<>();
            for (MediaEntry entry : all) {
                if (query.isEmpty() || entry.name.toLowerCase(Locale.ROOT).contains(query)
                        || entry.mime.toLowerCase(Locale.ROOT).contains(query)) filtered.add(entry);
            }
            int countToShow = Math.min(visibleCount[0], filtered.size());
            boolean listMode = !grid[0];
            if (!listMode) {
                if (groupByDate[0]) {
                    java.util.LinkedHashMap<String, ArrayList<MediaEntry>> byDay = new java.util.LinkedHashMap<>();
                    for (int i = 0; i < countToShow; i++) {
                        MediaEntry entry = filtered.get(i);
                        String day = String.valueOf(android.text.format.DateFormat.format(
                                "yyyy/MM/dd", entry.modified * 1000L));
                        if (!byDay.containsKey(day)) byDay.put(day, new ArrayList<>());
                        byDay.get(day).add(entry);
                    }
                    int widthDp = (int) (getResources().getDisplayMetrics().widthPixels
                            / getResources().getDisplayMetrics().density);
                    int columns = Math.max(2, Math.min(5, (widthDp - 40) / 92));
                    for (java.util.Map.Entry<String, ArrayList<MediaEntry>> group : byDay.entrySet()) {
                        TextView heading = text(group.getKey(), 13, CYAN, true);
                        heading.setPadding(dp(8), dp(12), dp(8), dp(5));
                        holder.addView(heading);
                        GridLayout cells = new GridLayout(this);
                        cells.setColumnCount(columns);
                        cells.setUseDefaultMargins(false);
                        int index = 0;
                        for (MediaEntry entry : group.getValue()) {
                            GridLayout.LayoutParams cellLp = new GridLayout.LayoutParams(
                                    GridLayout.spec(index / columns), GridLayout.spec(index % columns, 1f));
                            cellLp.width = 0; cellLp.height = -2;
                            cellLp.setMargins(dp(3), dp(3), dp(3), dp(3));
                            cells.addView(mediaEntryView(entry, chosen, count, false), cellLp);
                            index++;
                        }
                        holder.addView(cells, new LinearLayout.LayoutParams(-1, -2));
                    }
                } else {
                    int widthDp = (int) (getResources().getDisplayMetrics().widthPixels
                            / getResources().getDisplayMetrics().density);
                    int columns = Math.max(2, Math.min(5, (widthDp - 40) / 92));
                    GridLayout cells = new GridLayout(this);
                    cells.setColumnCount(columns);
                    cells.setUseDefaultMargins(false);
                    for (int i = 0; i < countToShow; i++) {
                        int row = i / columns, col = i % columns;
                        GridLayout.LayoutParams cellLp = new GridLayout.LayoutParams(
                                GridLayout.spec(row), GridLayout.spec(col, 1f));
                        cellLp.width = 0; cellLp.height = -2;
                        cellLp.setMargins(dp(3), dp(3), dp(3), dp(3));
                        cells.addView(mediaEntryView(filtered.get(i), chosen, count, false), cellLp);
                    }
                    holder.addView(cells, new LinearLayout.LayoutParams(-1, -2));
                }
                layoutToggle.setText("عرض قائمة");
            } else {
                String lastDay = "";
                for (int i = 0; i < countToShow; i++) {
                    MediaEntry entry = filtered.get(i);
                    String day = String.valueOf(android.text.format.DateFormat.format(
                            "yyyy/MM/dd", entry.modified * 1000L));
                    if (groupByDate[0] && !day.equals(lastDay)) {
                        TextView heading = text(day, 13, CYAN, true);
                        heading.setPadding(dp(8), dp(12), dp(8), dp(5));
                        holder.addView(heading);
                        lastDay = day;
                    }
                    holder.addView(mediaEntryView(entry, chosen, count, true));
                }
                layoutToggle.setText("عرض شبكي");
            }
            count.setText(chosen.size() + " ملف محدد • " + filtered.size()
                    + " نتيجة • الأحدث أولًا");
            groupToggle.setText(groupByDate[0] ? "إلغاء التجميع" : "تجميع بالتاريخ");
            if (countToShow < filtered.size()) {
                more.setText("عرض المزيد (" + countToShow + " من " + filtered.size() + ")");
                holder.addView(more, new LinearLayout.LayoutParams(-1, -2));
                more.setVisibility(View.VISIBLE);
            } else more.setVisibility(View.GONE);
            if (filtered.isEmpty()) {
                TextView empty = text("لا توجد ملفات مطابقة للبحث", 14, MUTED, false);
                empty.setGravity(Gravity.CENTER);
                holder.addView(empty, new LinearLayout.LayoutParams(-1, dp(100)));
            }
        };
        more.setOnClickListener(v -> { visibleCount[0] += 180; renderHolder[0].run(); });
        layoutToggle.setOnClickListener(v -> { grid[0] = !grid[0]; renderHolder[0].run(); });
        groupToggle.setOnClickListener(v -> { groupByDate[0] = !groupByDate[0]; renderHolder[0].run(); });
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int before, int count) {
                visibleCount[0] = 180;
                renderHolder[0].run();
            }
            @Override public void afterTextChanged(android.text.Editable e) {}
        });
        renderHolder[0].run();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (chosen.isEmpty()) { toast("حدد ملفًا واحدًا على الأقل"); return; }
            selectedUris.clear(); selectedNames.clear();
            for (MediaEntry entry : chosen) { selectedUris.add(entry.uri); selectedNames.add(entry.name); }
            dialog.dismiss();
            showInviteEntry();
        }));
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(round(SURFACE, 20, SURFACE));
            dialog.getWindow().setLayout(-1, -1);
        }
    }

    private String titleForMediaKind(String kind) {
        if ("image".equals(kind)) return "الصور";
        if ("video".equals(kind)) return "الفيديو";
        if ("audio".equals(kind)) return "الموسيقى والصوت";
        return "المستندات";
    }

    private View mediaEntryView(MediaEntry entry, ArrayList<MediaEntry> chosen, TextView count, boolean listMode) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(listMode ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(dp(5), dp(7), dp(5), dp(7));
        item.setBackground(round(SURFACE_2, 12, Color.rgb(48, 68, 98)));
        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setImageResource(entry.mime.startsWith("audio/") ? R.drawable.ic_share_music
                : entry.mime.startsWith("video/") ? R.drawable.ic_share_video
                : entry.mime.startsWith("image/") ? R.drawable.ic_share_photos : R.drawable.ic_share_documents);
        thumb.setTag(entry.uri);
        LinearLayout.LayoutParams thumbLp = new LinearLayout.LayoutParams(listMode ? dp(68) : dp(78),
                listMode ? dp(68) : dp(78));
        if (listMode) thumbLp.setMargins(0, 0, dp(10), 0);
        else thumbLp.gravity = Gravity.CENTER_HORIZONTAL;
        item.addView(thumb, thumbLp);
        if (Build.VERSION.SDK_INT >= 29 && (entry.mime.startsWith("image/") || entry.mime.startsWith("video/"))) {
            String thumbKey = entry.uri.toString();
            Bitmap cached = thumbnailCache.get(thumbKey);
            if (cached != null) {
                thumb.setImageBitmap(cached);
            } else if (thumbnailLoading.add(thumbKey)) {
                mediaExecutor.execute(() -> {
                    Bitmap bitmap = null;
                    try { bitmap = getContentResolver().loadThumbnail(entry.uri,
                            new android.util.Size(dp(160), dp(160)), null); }
                    catch (Exception ignored) { }
                    final Bitmap loaded = bitmap;
                    thumbnailLoading.remove(thumbKey);
                    if (loaded != null) thumbnailCache.put(thumbKey, loaded);
                    main.post(() -> {
                        if (!isFinishing() && entry.uri.equals(thumb.getTag()) && loaded != null)
                            thumb.setImageBitmap(loaded);
                    });
                });
            }
        }
        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        TextView name = text(entry.name, listMode ? 14 : 12, TEXT, true);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setGravity(listMode ? Gravity.CENTER_VERTICAL : Gravity.CENTER);
        details.addView(name);
        TextView meta = text(human(entry.size) + "\n" +
                android.text.format.DateFormat.format("yyyy/MM/dd", entry.modified * 1000L), 9, MUTED, false);
        meta.setGravity(listMode ? Gravity.CENTER_VERTICAL : Gravity.CENTER);
        details.addView(meta);
        if (listMode) item.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        else {
            details.setGravity(Gravity.CENTER);
            details.setPadding(0, dp(4), 0, 0);
            item.addView(details, new LinearLayout.LayoutParams(-1, -2));
        }
        item.setOnClickListener(v -> {
            if (chosen.contains(entry)) chosen.remove(entry); else chosen.add(entry);
            boolean selected = chosen.contains(entry);
            item.setBackground(round(selected ? Color.rgb(30, 65, 86) : SURFACE_2,
                    12, selected ? CYAN : Color.rgb(48, 68, 98)));
            count.setText(chosen.size() + " ملف محدد • الأحدث أولًا");
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(listMode ? -1 : -2, -2);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        item.setLayoutParams(lp);
        return item;
    }

    private void openFilePicker() { openFilePickerForType("*/*"); }

    private void openFilePickerForType(String mimeType) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(mimeType == null ? "*/*" : mimeType);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(intent, PICK_FILES); }
        catch (Exception error) { toast("تعذّر فتح مدير الملفات"); }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        IntentResult scan = IntentIntegrator.parseActivityResult(requestCode, resultCode, data);
        if (scan != null) {
            if (scan.getContents() != null) handleScannedPairCode(scan.getContents());
            return;
        }
        if (requestCode == PICK_YTDLP_COOKIES) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null)
                importYtDlpCookies(data.getData());
            return;
        }
        if (requestCode == PICK_QR_IMAGE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null)
                decodeQrImage(data.getData());
            return;
        }
        if (requestCode == PICK_VIDEO_FALLBACK) {
            if (resultCode != RESULT_OK || data == null) return;
            selectedUris.clear();
            selectedNames.clear();
            if (data.getClipData() != null) {
                ClipData clip = data.getClipData();
                for (int i = 0; i < clip.getItemCount(); i++) addSelectedUri(clip.getItemAt(i).getUri(), data);
            } else if (data.getData() != null) {
                addSelectedUri(data.getData(), data);
            }
            if (selectedUris.isEmpty()) {
                toast("لم يتم اختيار فيديو");
            } else if (activeInvite != null && !activeInvite.isEmpty()) {
                confirmAndBeginSend(activeInvite, "الجهاز المستقبِل");
            } else {
                showInviteEntry();
            }
            return;
        }
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == PICK_FOLDER) {
            Uri tree = data.getData();
            if (tree == null) return;
            try {
                getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                selectedUris.clear();
                selectedNames.clear();
                collectFolder(tree, DocumentsContract.getTreeDocumentId(tree), "", 0);
                if (selectedUris.isEmpty()) toast("المجلد لا يحتوي على ملفات قابلة للإرسال");
                else showInviteEntry();
            } catch (Exception error) {
                toast("تعذّر قراءة المجلد: " + error.getMessage());
            }
            return;
        }
        if (requestCode == PICK_WEB_FILES) {
            selectedUris.clear();
            selectedNames.clear();
            if (data.getClipData() != null) {
                ClipData clip = data.getClipData();
                for (int i = 0; i < clip.getItemCount(); i++) addSelectedUri(clip.getItemAt(i).getUri(), data);
            } else if (data.getData() != null) addSelectedUri(data.getData(), data);
            if (!selectedUris.isEmpty()) startWebShare();
            return;
        }
        if (requestCode != PICK_FILES) return;
        selectedUris.clear();
        selectedNames.clear();
        if (data.getClipData() != null) {            ClipData clip = data.getClipData();
            for (int i = 0; i < clip.getItemCount(); i++) addSelectedUri(clip.getItemAt(i).getUri(), data);
        } else if (data.getData() != null) addSelectedUri(data.getData(), data);
        if (selectedUris.isEmpty()) return;
        if (activeInvite != null && !activeInvite.isEmpty())
            confirmAndBeginSend(activeInvite, "الجهاز المستقبِل");
        else showInviteEntry();
    }

    private void importYtDlpCookies(Uri uri) {
        File directory = new File(getFilesDir(), "yt-dlp");
        File temporary = new File(directory, "cookies.txt.tmp");
        File target = new File(directory, "cookies.txt");
        try {
            if (!directory.exists() && !directory.mkdirs())
                throw new IllegalStateException("تعذر إنشاء مجلد ملفات Cookies.");
            long copied = 0L;
            byte[] buffer = new byte[16 * 1024];
            try (java.io.InputStream input = getContentResolver().openInputStream(uri);
                 FileOutputStream output = new FileOutputStream(temporary, false)) {
                if (input == null) throw new IllegalStateException("تعذر قراءة الملف المختار.");
                int count;
                while ((count = input.read(buffer)) != -1) {
                    copied += count;
                    if (copied > 4L * 1024L * 1024L)
                        throw new IllegalArgumentException("ملف Cookies أكبر من الحد المسموح (4 ميجابايت).");
                    output.write(buffer, 0, count);
                }
                output.flush();
                output.getFD().sync();
            }
            byte[] header = new byte[8192];
            int length;
            try (FileInputStream input = new FileInputStream(temporary)) {
                length = input.read(header);
            }
            String preview = length <= 0 ? "" : new String(header, 0, length, java.nio.charset.StandardCharsets.UTF_8);
            if (!preview.contains("# Netscape HTTP Cookie File")
                    && !preview.contains("# HTTP Cookie File")) {
                temporary.delete();
                throw new IllegalArgumentException("الملف ليس بصيغة Netscape cookies.txt المدعومة.");
            }
            if (target.exists() && !target.delete()) throw new IllegalStateException("تعذر استبدال ملف Cookies القديم.");
            if (!temporary.renameTo(target)) throw new IllegalStateException("تعذر حفظ ملف Cookies.");
            getSharedPreferences("extractor_preferences", MODE_PRIVATE).edit()
                    .putBoolean("yt_dlp_cookies_enabled", true).apply();
            Toast.makeText(this, "تم استيراد ملف Cookies بنجاح", Toast.LENGTH_LONG).show();
        } catch (Exception error) {
            temporary.delete();
            Toast.makeText(this, "تعذر استيراد Cookies: "
                    + (error.getMessage() == null ? "ملف غير صالح" : error.getMessage()),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void addSelectedUri(Uri uri, Intent result) {
        if (uri == null) return;
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) { }
        selectedUris.add(uri);
        selectedNames.add(queryName(uri));
    }

    private void openFolderPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(intent, PICK_FOLDER); }
        catch (Exception error) { toast("مدير الملفات لا يدعم اختيار المجلدات"); }
    }

    private void collectFolder(Uri tree, String documentId, String parentPath, int depth) throws Exception {
        if (depth > 32) throw new IllegalArgumentException("المجلد متداخل بعمق غير آمن");
        if (selectedUris.size() >= 2000) throw new IllegalArgumentException("المجلد يحتوي على ملفات أكثر من الحد المسموح");
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId);
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE};
        try (android.database.Cursor cursor = getContentResolver().query(children, columns, null, null, null)) {
            if (cursor == null) throw new IllegalStateException("تعذّر قراءة محتويات المجلد");
            while (cursor.moveToNext()) {
                String id = cursor.getString(0);
                String name = cursor.getString(1);
                String mime = cursor.getString(2);
                if (name == null || name.trim().isEmpty()) continue;
                String relative = parentPath.isEmpty() ? name : parentPath + "/" + name;
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    collectFolder(tree, id, relative, depth + 1);
                } else {
                    selectedUris.add(DocumentsContract.buildDocumentUriUsingTree(tree, id));
                    selectedNames.add(relative);
                }
            }
        }
    }

    private String queryName(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) { }
        String last = uri.getLastPathSegment();
        return last == null ? "file" : last;
    }

    private void showInviteEntry() {
        LinearLayout box = dialogContent();
        TextView title = text("الاتصال بجهاز قريب", 20, TEXT, true);
        title.setGravity(Gravity.CENTER);
        box.addView(title);
        TextView hint = text(selectedUris.isEmpty()
                ? "وجّه الكاميرا إلى رمز QR الظاهر على جهاز الاستقبال."
                : "تم اختيار " + selectedUris.size() + " ملف. يمكنك استخدام NFC أو QR؛ يجب فتح الاستقبال على الهاتف الآخر أولاً.",
                13, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(10), 0, dp(14));
        box.addView(hint);
        Button radar = new Button(this);
        radar.setText("البحث عن جهاز قريب بالرادار");
        radar.setOnClickListener(v -> {
            AlertDialog current = (AlertDialog) v.getTag();
            if (current != null) current.dismiss();
            showNearbyRadar();
        });
        box.addView(radar, params(-1, 48, 0, 4, 0, 7));
        final AlertDialog[] chooserHolder = new AlertDialog[1];
        Button nfc = new Button(this);
        nfc.setText("إرسال باللمس NFC");
        nfc.setOnClickListener(v -> {
            if (selectedUris.isEmpty()) {
                toast("اختر الصور أو الملفات أولاً");
                return;
            }
            if (activeNfcTapReader != null) activeNfcTapReader.stop();
            activeNfcTapReader = new NfcTapReader(this, new NfcTapReader.Listener() {
                @Override public void onInvite(String invite) {
                    activeNfcTapReader = null;
                    activeInvite = invite;
                    if (chooserHolder[0] != null && chooserHolder[0].isShowing()) chooserHolder[0].dismiss();
                    confirmAndBeginSend(invite, "الجهاز القريب عبر NFC");
                }
                @Override public void onError(String message) { toast(message); }
                @Override public void onTimeout() {
                    activeNfcTapReader = null;
                    toast("لم يتم العثور على جهاز AboAdam Share. تأكد أن الاستقبال مفتوح ثم أعد المحاولة.");
                }
            });
            if (activeNfcTapReader.start()) toast("قرّب ظهر الهاتفين من بعضهما. افتح الاستقبال على الهاتف الآخر.");
            else activeNfcTapReader = null;
        });
        box.addView(nfc, params(-1, 50, 0, 0, 0, 7));
        Button scan = new Button(this);
        scan.setText("مسح QR بالكاميرا");
        scan.setOnClickListener(v -> {
            AlertDialog current = (AlertDialog) v.getTag();
            if (current != null) current.dismiss();
            scanPairQr();
        });
        box.addView(scan, params(-1, 48, 0, 0, 0, 0));
        AlertDialog chooser = new AlertDialog.Builder(this, R.style.ModernDialogTheme).setView(box)
                .setNegativeButton("إلغاء", null)
                .setNeutralButton("اختيار صورة QR", (d, w) -> pickQrImage())
                .create();
        chooserHolder[0] = chooser;
        chooser.setOnDismissListener(d -> {
            if (activeNfcTapReader != null) { activeNfcTapReader.stop(); activeNfcTapReader = null; }
        });
        radar.setTag(chooser);
        scan.setTag(chooser);
        chooser.show();
        if (chooser.getWindow() != null) {
            chooser.getWindow().setBackgroundDrawable(round(SURFACE, 20, SURFACE));
            chooser.getWindow().setLayout(-1, -2);
        }
    }

    private void showNearbyRadar() {
        LinearLayout content = dialogContent();
        LinearLayout radarHeader = new LinearLayout(this);
        radarHeader.setGravity(Gravity.CENTER_VERTICAL);
        ImageView radarIcon = new ImageView(this);
        radarIcon.setImageResource(R.drawable.ic_share_receive);
        radarIcon.setColorFilter(CYAN);
        radarHeader.addView(radarIcon, params(42, 42, 0, 0, 10, 0));
        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.addView(text("الأجهزة القريبة", 20, TEXT, true));
        heading.addView(text("جارٍ البحث عن أجهزة AboAdam Share المتاحة للاستقبال", 11, MUTED, false));
        radarHeader.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(radarHeader);
        ProgressBar scanning = new ProgressBar(this);
        scanning.setIndeterminate(true);
        content.addView(scanning, params(-1, 4, 0, 12, 0, 10));
        radarDevices = new LinearLayout(this);
        radarDevices.setOrientation(LinearLayout.VERTICAL);
        content.addView(radarDevices, params(-1, -2, 0, 0, 0, 8));
        TextView empty = text("نبحث عن أجهزة الاستقبال القريبة…", 13, MUTED, false);
        empty.setGravity(Gravity.CENTER);
        radarDevices.addView(empty, params(-1, 64, 0, 0, 0, 0));
        radarResolving.clear();
        radarResolved.clear();
        radarDialog = new AlertDialog.Builder(this, R.style.ModernDialogTheme)
                .setView(content).setNegativeButton("إغلاق", null)
                .setNeutralButton("استخدام QR بدلًا من ذلك", (d, w) -> scanPairQr()).create();
        radarDialog.setOnDismissListener(d -> stopRadarDiscovery());
        radarDialog.show();
        if (radarDialog.getWindow() != null) {
            radarDialog.getWindow().setBackgroundDrawable(round(SURFACE, 20, SURFACE));
            radarDialog.getWindow().setLayout(-1, -2);
        }
        try {
            radarManager = (NsdManager) getSystemService(NSD_SERVICE);
            if (radarManager == null) throw new IllegalStateException("خدمة اكتشاف الأجهزة غير متاحة");
            radarListener = new NsdManager.DiscoveryListener() {
                @Override public void onDiscoveryStarted(String serviceType) { }
                @Override public void onServiceFound(NsdServiceInfo serviceInfo) {
                    if (!"_aboadamshare._tcp.".equals(serviceInfo.getServiceType())) return;
                    String key = serviceInfo.getServiceName();
                    if (key == null || !radarResolving.add(key)) return;
                    try {
                        radarManager.resolveService(serviceInfo, new NsdManager.ResolveListener() {
                            @Override public void onResolveFailed(NsdServiceInfo service, int errorCode) {
                                radarResolving.remove(key);
                            }
                            @Override public void onServiceResolved(NsdServiceInfo service) {
                                radarResolving.remove(key);
                                byte[] inviteBytes = service.getAttributes().get("invite");
                                if (inviteBytes == null) return;
                                String invite = new String(inviteBytes, java.nio.charset.StandardCharsets.UTF_8);
                                if (!invite.startsWith("aboadamshare://pair?") || !radarResolved.add(key)) return;
                                byte[] deviceBytes = service.getAttributes().get("device");
                                String device = deviceBytes == null ? service.getServiceName()
                                        : new String(deviceBytes, java.nio.charset.StandardCharsets.UTF_8);
                                main.post(() -> addRadarDevice(device, invite));
                            }
                        });
                    } catch (Exception ignored) { radarResolving.remove(key); }
                }
                @Override public void onServiceLost(NsdServiceInfo serviceInfo) { }
                @Override public void onDiscoveryStopped(String serviceType) { }
                @Override public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                    main.post(() -> {
                        if (radarDevices != null) {
                            radarDevices.removeAllViews();
                            TextView failed = text("تعذّر البحث عن الأجهزة. تأكد أن الجهازين على نفس شبكة Wi-Fi.",
                                    12, MUTED, false);
                            failed.setGravity(Gravity.CENTER);
                            radarDevices.addView(failed, params(-1, 72, 0, 0, 0, 0));
                        }
                        stopRadarDiscovery();
                    });
                }
                @Override public void onStopDiscoveryFailed(String serviceType, int errorCode) { }
            };
            radarManager.discoverServices("_aboadamshare._tcp.", NsdManager.PROTOCOL_DNS_SD, radarListener);
        } catch (Exception error) {
            if (radarDevices != null) {
                radarDevices.removeAllViews();
                TextView failed = text("اكتشاف الأجهزة غير متاح على هذا الجهاز. استخدم مسح QR.",
                        12, MUTED, false);
                failed.setGravity(Gravity.CENTER);
                radarDevices.addView(failed, params(-1, 72, 0, 0, 0, 0));
            }
        }
    }

    private void addRadarDevice(String deviceName, String invite) {
        if (radarDialog == null || !radarDialog.isShowing() || radarDevices == null) return;
        if (radarResolved.size() == 1) radarDevices.removeAllViews();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(12), dp(12), dp(12));
        row.setBackground(round(SURFACE_2, 16, Color.rgb(48, 67, 96)));
        TextView avatar = text("📱", 23, TEXT, true);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(round(Color.rgb(34, 80, 125), 14, Color.rgb(52, 119, 180)));
        row.addView(avatar, params(48, 48, 0, 0, 11, 0));
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.addView(text(deviceName, 15, TEXT, true));
        info.addView(text("متاح للاستقبال • اضغط للاتصال", 10, GREEN, false));
        row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(text("اتصال  ‹", 12, CYAN, true));
        row.setFocusable(true);
        row.setClickable(true);
        row.setOnClickListener(v -> new AlertDialog.Builder(this, R.style.ModernDialogTheme)
                .setTitle("تأكيد الإرسال")
                .setMessage("هل تريد إرسال " + selectedUris.size() + " ملف إلى جهاز " + deviceName + "؟")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("إرسال الآن", (d, w) -> {
                    activeInvite = invite;
                    if (radarDialog != null) radarDialog.dismiss();
                    beginSend(invite);
                }).show());
        radarDevices.addView(row, params(-1, -2, 0, 0, 0, 8));
    }

    private void stopRadarDiscovery() {
        try {
            if (radarManager != null && radarListener != null)
                radarManager.stopServiceDiscovery(radarListener);
        } catch (Exception ignored) { }
        radarListener = null;
        radarManager = null;
        radarDevices = null;
    }

    private void pickQrImage() {
        Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
        pick.setType("image/*");
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(Intent.createChooser(pick, "اختيار صورة رمز QR"), PICK_QR_IMAGE); }
        catch (Exception error) { toast("تعذّر فتح معرض الصور"); }
    }

    private void decodeQrImage(Uri imageUri) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (java.io.InputStream stream = getContentResolver().openInputStream(imageUri)) {
                BitmapFactory.decodeStream(stream, null, bounds);
            }
            int sample = 1;
            while (bounds.outWidth / sample > 1800 || bounds.outHeight / sample > 1800) sample *= 2;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bitmap;
            try (java.io.InputStream stream = getContentResolver().openInputStream(imageUri)) {
                bitmap = BitmapFactory.decodeStream(stream, null, options);
            }
            if (bitmap == null) throw new IllegalArgumentException("تعذّر قراءة الصورة");
            int width = bitmap.getWidth(), height = bitmap.getHeight();
            int[] pixels = new int[width * height];
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
            bitmap.recycle();
            BinaryBitmap binary = new BinaryBitmap(new HybridBinarizer(
                    new RGBLuminanceSource(width, height, pixels)));
            com.google.zxing.Result result = new MultiFormatReader().decode(binary);
            if (result == null || result.getText() == null) throw new IllegalArgumentException("لم يتم العثور على رمز QR في الصورة");
            handleScannedPairCode(result.getText());
        } catch (Exception error) {
            showTransferErrorReport("قراءة صورة QR", error, null);
        }
    }

    private void scanPairQr() {
        IntentIntegrator scanner = new IntentIntegrator(this);
        scanner.setDesiredBarcodeFormats(IntentIntegrator.QR_CODE);
        scanner.setPrompt("امسح رمز AboAdam Share على الجهاز الآخر");
        scanner.setBeepEnabled(false);
        scanner.setOrientationLocked(true);
        scanner.initiateScan();
    }

    private void handleScannedPairCode(String value) {
        if (value == null) {
            toast("رمز الاقتران غير صالح");
            return;
        }
        String invite = value;
        try {
            Uri scanned = Uri.parse(value);
            if ("http".equalsIgnoreCase(scanned.getScheme()) && "/pair".equals(scanned.getPath())) {
                invite = scanned.getQueryParameter("invite");
            }
        } catch (Exception ignored) { }
        if (invite == null || !invite.startsWith("aboadamshare://pair?")) {
            toast("رمز الاقتران غير صالح");
            return;
        }
        if (selectedUris.isEmpty()) {
            activeInvite = invite;
            openFilePicker();
        } else {
            confirmAndBeginSend(invite, "الجهاز المستقبِل");
        }
    }

    private void confirmAndBeginSend(String invite, String deviceName) {
        new AlertDialog.Builder(this, R.style.ModernDialogTheme)
                .setTitle("تأكيد الإرسال")
                .setMessage("هل تريد إرسال " + selectedUris.size() + " ملف إلى " + deviceName + "؟")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("إرسال الآن", (d, w) -> beginSend(invite))
                .show();
    }

    private void beginSend(String invite) {
        if (selectedUris.isEmpty()) { toast("اختر الملفات أولاً"); return; }
        ArrayList<TransferLanClient.SourceFile> files = new ArrayList<>();
        for (int i = 0; i < selectedUris.size(); i++) {
            String name = selectedNames.get(i);
            try { files.add(new TransferLanClient.SourceFile(selectedUris.get(i), name)); }
            catch (Exception error) { toast("اسم ملف غير صالح: " + name); return; }
        }
        sender = new TransferLanClient();
        BackgroundWorkService.start(this, "share:send", "جارٍ إرسال الملفات إلى الجهاز الآخر");
        senderTransferDialog = TransferProgressDialog.show(this, "إرسال الملفات",
                "جارٍ تجهيز الملفات وفحص سلامتها…", "إلغاء النقل",
                () -> { if (sender != null) sender.cancel(); });
        sender.send(this, invite, files, Build.MODEL, new TransferLanClient.Listener() {
            @Override public void onProgress(String path, long fileBytes, long fileSize, long totalSent, long total) {
                main.post(() -> {
                    if (senderTransferDialog != null) senderTransferDialog.update(
                            "جارٍ إرسال " + path, totalSent, total, false);
                    BackgroundWorkService.update(HomeActivity.this, "share:send",
                            "إرسال " + path + " • " + human(totalSent) + " من " + human(total));
                });
            }
            @Override public void onComplete(int count, long totalBytes) {
                BackgroundWorkService.finish(HomeActivity.this, "share:send");
                saveHistory("إرسال", count + " ملف • " + human(totalBytes));
                main.post(() -> {
                    if (senderTransferDialog != null) senderTransferDialog.update(
                            "اكتمل إرسال " + count + " ملف", totalBytes, totalBytes, true);
                    toast("تم إرسال الملفات بنجاح");
                    selectedUris.clear();
                    selectedNames.clear();
                });
            }
            @Override public void onError(String message) {
                BackgroundWorkService.finish(HomeActivity.this, "share:send");
                main.post(() -> {
                    if (senderTransferDialog != null) senderTransferDialog.update(
                            "تعذّر إكمال الإرسال", 0L, 0L, true);
                    showTransferErrorReport("إرسال الملفات", new java.io.IOException(message), invite);
                });
            }
        });
    }

    private void showTransferErrorReport(String phase, Exception failure, String invite) {
        StringBuilder report = new StringBuilder();
        report.append("AboAdam Share Diagnostic Report\n")
                .append("Time: ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z",
                        java.util.Locale.US).format(new java.util.Date())).append('\n')
                .append("Phase: ").append(phase).append('\n')
                .append("Error: ").append(failure == null ? "Unknown" : failure.toString()).append('\n')
                .append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
                .append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
                .append("App: ");
        try {
            android.content.pm.PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            report.append(info.versionName).append(" / ").append(info.versionCode);
        } catch (Exception ignored) { report.append("unknown"); }
        report.append('\n').append("Package: ").append(getPackageName()).append('\n')
                .append("Selected files: ").append(selectedUris.size()).append('\n');
        for (int i = 0; i < selectedNames.size(); i++)
            report.append("File ").append(i + 1).append(": ").append(selectedNames.get(i)).append('\n');
        if (invite != null && !invite.isEmpty()) {
            try {
                Uri pair = Uri.parse(invite);
                report.append("Target IPv4: ").append(pair.getQueryParameter("host")).append('\n')
                        .append("Target port: ").append(pair.getQueryParameter("port")).append('\n')
                        .append("Protocol version: ").append(pair.getQueryParameter("version")).append('\n');
            } catch (Exception ignored) { report.append("Target: QR invite parse failed\n"); }
        }
        report.append("Network interfaces:\n");
        try {
            java.util.Enumeration<java.net.NetworkInterface> all = java.net.NetworkInterface.getNetworkInterfaces();
            while (all != null && all.hasMoreElements()) {
                java.net.NetworkInterface ni = all.nextElement();
                report.append(" - ").append(ni.getName()).append(" up=").append(ni.isUp())
                        .append(" loopback=").append(ni.isLoopback()).append(':');
                java.util.Enumeration<java.net.InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) report.append(' ').append(addresses.nextElement().getHostAddress());
                report.append('\n');
            }
        } catch (Exception networkError) {
            report.append("Network enumeration error: ").append(networkError).append('\n');
        }
        android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                getSystemService(CONNECTIVITY_SERVICE);
        if (cm != null) {
            android.net.Network active = cm.getActiveNetwork();
            android.net.NetworkCapabilities caps = active == null ? null : cm.getNetworkCapabilities(active);
            report.append("Active network: ").append(caps == null ? "unknown"
                    : caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi"
                    : caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ? "Cellular"
                    : caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) ? "VPN" : "Other").append('\n')
                    .append("VPN active: ").append(caps != null
                            && caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)).append('\n');
        }
        final String fullReport = report.toString();
        getSharedPreferences("transfer_diagnostics", MODE_PRIVATE).edit()
                .putString("last_report", fullReport).putLong("last_time", System.currentTimeMillis()).apply();
        new AlertDialog.Builder(this).setTitle("فشل النقل — تقرير التشخيص")
                .setMessage(fullReport)
                .setPositiveButton("نسخ التقرير", (d, w) -> {
                    android.content.ClipboardManager clipboard =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                                "AboAdam Share Diagnostic", fullReport));
                        toast("تم نسخ تقرير التشخيص");
                    }
                })
                .setNeutralButton("مشاركة التقرير", (d, w) -> {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_SUBJECT, "AboAdam Share Diagnostic Report");
                    share.putExtra(Intent.EXTRA_TEXT, fullReport);
                    startActivity(Intent.createChooser(share, "مشاركة تقرير التشخيص"));
                })
                .setNegativeButton("إغلاق", null).show();
    }

    private void showReceivedFolder() {
        org.json.JSONArray items;
        try {
            items = new org.json.JSONArray(getSharedPreferences("received_items", MODE_PRIVATE)
                    .getString("items", "[]"));
        } catch (Exception ignored) { items = new org.json.JSONArray(); }
        LinearLayout content = dialogContent();
        content.setPadding(dp(16), dp(14), dp(16), dp(12));
        content.addView(text("ملفاتك المستلمة", 21, TEXT, true));
        content.addView(text("افتح الملف أو شاركه أو احذفه. الصور والفيديوهات تُحفظ أيضًا في المعرض.",
                11, MUTED, false), params(-1, -2, 0, 5, 0, 12));
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        AlertDialog dialog = new AlertDialog.Builder(this, R.style.ModernDialogTheme)
                .setView(content).setPositiveButton("إغلاق", null).create();
        if (items.length() == 0) {
            TextView empty = text("لا توجد ملفات مستلمة حتى الآن", 14, MUTED, true);
            empty.setGravity(Gravity.CENTER);
            list.addView(empty, new LinearLayout.LayoutParams(-1, dp(140)));
        }
        for (int i = 0; i < items.length(); i++) {
            org.json.JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            final String name = item.optString("name", "ملف مستلم");
            final String storedUri = item.optString("uri", "");
            final String privatePath = item.optString("path", "");
            final long size = item.optLong("size", 0);
            final long time = item.optLong("time", 0);
            final int itemIndex = i;
            Uri fileUri = receivedUri(storedUri, privatePath);
            String mime = getReceivedMime(name);
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(9), dp(9), dp(9), dp(9));
            card.setBackground(round(SURFACE_2, 15, Color.rgb(48, 67, 96)));
            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setImageResource(receivedIcon(mime));
            if (fileUri != null && (mime.startsWith("image/") || mime.startsWith("video/"))) {
                final Uri thumbUri = fileUri;
                mediaExecutor.execute(() -> {
                    Bitmap bitmap = null;
                    try { bitmap = getContentResolver().loadThumbnail(thumbUri,
                            new android.util.Size(dp(144), dp(144)), null); }
                    catch (Exception ignored) { }
                    final Bitmap loaded = bitmap;
                    main.post(() -> { if (loaded != null && !isFinishing()) thumb.setImageBitmap(loaded); });
                });
            }
            card.addView(thumb, params(68, 68, 0, 0, 10, 0));
            LinearLayout details = new LinearLayout(this);
            details.setOrientation(LinearLayout.VERTICAL);
            TextView title = text(name, 13, TEXT, true);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            details.addView(title);
            details.addView(text(human(size) + " • " +
                    android.text.format.DateFormat.format("yyyy/MM/dd HH:mm", time), 10, MUTED, false));
            card.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
            card.setOnClickListener(v -> openReceivedFile(storedUri, privatePath, name));
            list.addView(card, params(-1, -2, 0, 0, 0, 7));
            LinearLayout actions = new LinearLayout(this);
            actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            Button open = new Button(this); open.setText("فتح");
            open.setOnClickListener(v -> openReceivedFile(storedUri, privatePath, name));
            Button share = new Button(this); share.setText("مشاركة");
            share.setOnClickListener(v -> shareReceivedFile(storedUri, privatePath, name));
            Button delete = new Button(this); delete.setText("حذف");
            delete.setOnClickListener(v -> new AlertDialog.Builder(this, R.style.ModernDialogTheme)
                    .setTitle("حذف الملف؟").setMessage(name)
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton("حذف", (d, w) -> {
                        deleteReceivedFile(storedUri, privatePath);
                        removeReceivedRecord(itemIndex);
                        dialog.dismiss();
                        showReceivedFolder();
                    }).show());
            actions.addView(open); actions.addView(share); actions.addView(delete);
            list.addView(actions, params(-1, 48, 0, 0, 0, 8));
        }
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(round(SURFACE, 20, SURFACE));
            dialog.getWindow().setLayout(-1, -1);
        }
    }

    private Uri receivedUri(String publicUri, String privatePath) {
        try { if (publicUri != null && !publicUri.isEmpty()) return Uri.parse(publicUri); }
        catch (Exception ignored) { }
        try {
            java.io.File file = new java.io.File(getFilesDir(), "received-transfers/" +
                    (privatePath == null ? "" : privatePath.replace("/", java.io.File.separator)));
            if (file.isFile()) return androidx.core.content.FileProvider.getUriForFile(
                    this, getPackageName() + ".fileprovider", file);
        } catch (Exception ignored) { }
        return null;
    }

    private String getReceivedMime(String name) {
        String ext = android.webkit.MimeTypeMap.getFileExtensionFromUrl(name);
        String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                ext == null ? "" : ext.toLowerCase(Locale.ROOT));
        return mime == null ? "application/octet-stream" : mime;
    }

    private int receivedIcon(String mime) {
        return mime.startsWith("video/") ? R.drawable.ic_share_video
                : mime.startsWith("image/") ? R.drawable.ic_share_photos
                : mime.startsWith("audio/") ? R.drawable.ic_share_music : R.drawable.ic_share_documents;
    }

    private void openReceivedFile(String publicUri, String privatePath, String name) {
        Uri uri = receivedUri(publicUri, privatePath);
        if (uri == null) { toast("الملف غير متاح"); return; }
        Intent view = new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(uri, getReceivedMime(name));
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(view, "فتح الملف")); }
        catch (Exception error) { toast("لا يوجد تطبيق مناسب لفتح هذا الملف"); }
    }

    private void shareReceivedFile(String publicUri, String privatePath, String name) {
        Uri uri = receivedUri(publicUri, privatePath);
        if (uri == null) { toast("الملف غير متاح"); return; }
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType(getReceivedMime(name));
        share.putExtra(Intent.EXTRA_STREAM, uri);
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(share, "مشاركة الملف"));
    }

    private void deleteReceivedFile(String publicUri, String privatePath) {
        try {
            if (publicUri != null && !publicUri.isEmpty())
                getContentResolver().delete(Uri.parse(publicUri), null, null);
        } catch (Exception ignored) { }
        try {
            java.io.File file = new java.io.File(getFilesDir(), "received-transfers/" +
                    (privatePath == null ? "" : privatePath.replace("/", java.io.File.separator)));
            if (file.isFile()) file.delete();
        } catch (Exception ignored) { }
    }

    private void removeReceivedRecord(int index) {
        try {
            org.json.JSONArray old = new org.json.JSONArray(getSharedPreferences("received_items", MODE_PRIVATE)
                    .getString("items", "[]"));
            org.json.JSONArray next = new org.json.JSONArray();
            for (int i = 0; i < old.length(); i++) if (i != index) next.put(old.getJSONObject(i));
            getSharedPreferences("received_items", MODE_PRIVATE).edit().putString("items", next.toString()).apply();
        } catch (Exception ignored) { }
    }

    private void saveHistory(String type, String details) {
        SharedPreferences prefs = getSharedPreferences("transfer_history", MODE_PRIVATE);
        org.json.JSONArray items;
        try { items = new org.json.JSONArray(prefs.getString("items", "[]")); }
        catch (Exception ignored) { items = new org.json.JSONArray(); }
        try {
            org.json.JSONObject entry = new org.json.JSONObject();
            entry.put("type", type);
            entry.put("details", details);
            entry.put("time", System.currentTimeMillis());
            org.json.JSONArray updated = new org.json.JSONArray();
            updated.put(entry);
            for (int i = 0; i < items.length() && i < 29; i++) updated.put(items.getJSONObject(i));
            prefs.edit().putString("items", updated.toString()).apply();
        } catch (Exception ignored) { }
    }

    private void showHistoryInfo() {
        org.json.JSONArray items;
        try {
            items = new org.json.JSONArray(getSharedPreferences("transfer_history", MODE_PRIVATE)
                    .getString("items", "[]"));
        } catch (Exception ignored) { items = new org.json.JSONArray(); }
        LinearLayout content = dialogContent();
        content.addView(text("سجل عمليات النقل", 20, TEXT, true));
        content.addView(text("آخر عمليات الإرسال والاستقبال", 11, MUTED, false),
                params(-1, -2, 0, 4, 0, 12));
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        content.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        if (items.length() == 0) {
            TextView empty = text("لسه مفيش عمليات نقل مكتملة", 14, MUTED, true);
            empty.setGravity(Gravity.CENTER);
            list.addView(empty, new LinearLayout.LayoutParams(-1, dp(130)));
        }
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat("yyyy/MM/dd  HH:mm",
                java.util.Locale.getDefault());
        for (int i = 0; i < items.length(); i++) {
            org.json.JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(11), dp(12), dp(11));
            row.setBackground(round(SURFACE_2, 14, Color.rgb(48, 67, 96)));
            ImageView icon = new ImageView(this);
            icon.setImageResource(item.optString("type").contains("استقبال")
                    ? R.drawable.ic_share_receive : R.drawable.ic_share_send);
            row.addView(icon, params(34, 34, 0, 0, 10, 0));
            if (item.optString("type").contains("استقبال")) {
                String receivedName = item.optString("details", "");
                int split = receivedName.indexOf(" • ");
                if (split >= 0) receivedName = receivedName.substring(0, split);
                try {
                    org.json.JSONArray received = new org.json.JSONArray(getSharedPreferences(
                            "received_items", MODE_PRIVATE).getString("items", "[]"));
                    for (int ri = 0; ri < received.length(); ri++) {
                    org.json.JSONObject saved = received.optJSONObject(ri);
                    if (saved == null || !receivedName.equals(saved.optString("path"))
                            && !receivedName.equals(saved.optString("name"))) continue;
                    Uri thumbUri = receivedUri(saved.optString("uri"), saved.optString("path"));
                    if (thumbUri != null) {
                        ImageView preview = new ImageView(this);
                        preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        preview.setImageResource(receivedIcon(getReceivedMime(saved.optString("name"))));
                        row.addView(preview, params(48, 48, 0, 0, 10, 0));
                        final Uri loadUri = thumbUri;
                        mediaExecutor.execute(() -> {
                            Bitmap bitmap = null;
                            try { bitmap = getContentResolver().loadThumbnail(loadUri,
                                    new android.util.Size(dp(120), dp(120)), null); }
                            catch (Exception ignored) { }
                            final Bitmap loaded = bitmap;
                            main.post(() -> { if (loaded != null && !isFinishing()) preview.setImageBitmap(loaded); });
                        });
                    }
                        break;
                    }
                } catch (org.json.JSONException ignored) { }
            }
            LinearLayout details = new LinearLayout(this);
            details.setOrientation(LinearLayout.VERTICAL);
            details.addView(text(item.optString("details"), 12, TEXT, true));
            details.addView(text(item.optString("type") + " • " +
                    format.format(new java.util.Date(item.optLong("time"))), 10, MUTED, false));
            row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
            list.addView(row, params(-1, -2, 0, 0, 0, 7));
        }
        AlertDialog dialog = new AlertDialog.Builder(this, R.style.ModernDialogTheme)
                .setView(content).setPositiveButton("إغلاق", null).create();
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(round(SURFACE, 20, SURFACE));
            dialog.getWindow().setLayout(-1, -1);
        }
    }

    private void handleScheduledDownloadIntent(Intent intent) {
        if (intent == null || !DownloadScheduler.ACTION_SCHEDULED_DOWNLOAD.equals(intent.getAction())) return;
        String url = intent.getStringExtra(DownloadScheduler.EXTRA_URL);
        intent.setAction(null);
        intent.removeExtra(DownloadScheduler.EXTRA_URL);
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) {
            toast("رابط الموعد غير صالح.");
            return;
        }
        switchHomeMode(true);
        SocialMediaDownloadFlow.start(this, url);
    }

    private void handleIncomingFiles(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_SEND.equals(action) && !Intent.ACTION_SEND_MULTIPLE.equals(action)) return;
        selectedUris.clear();
        selectedNames.clear();
        if (Intent.ACTION_SEND.equals(action)) {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null) {
                addSelectedUri(uri, intent);
            } else {
                String sharedUrl = SocialMediaDownloadFlow.findUrl(intent.getCharSequenceExtra(Intent.EXTRA_TEXT));
                if (sharedUrl == null) sharedUrl = SocialMediaDownloadFlow.findUrl(intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT));
                if (SocialMediaDownloadFlow.isSupportedPage(sharedUrl)) {
                    switchHomeMode(true);
                    if (downloaderUrlInput != null) {
                        downloaderUrlInput.setText(sharedUrl);
                        downloaderUrlInput.setSelection(downloaderUrlInput.getText().length());
                        startDownloadFromInput(downloaderUrlInput);
                    } else {
                        toast("تعذّر تجهيز شاشة التنزيل لاستقبال الرابط.");
                    }
                    return;
                }
                if (sharedUrl != null) {
                    switchHomeMode(true);
                    showDirectDownloadForUrl(sharedUrl);
                    return;
                }
            }
        } else {
            ClipData clip = intent.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) addSelectedUri(clip.getItemAt(i).getUri(), intent);
            } else {
                ArrayList<Uri> streams = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (streams != null) for (Uri uri : streams) addSelectedUri(uri, intent);
            }
        }
        if (!selectedUris.isEmpty()) showInviteEntry();
    }

    private void handlePairIntent(Intent intent) {
        if (intent == null || intent.getData() == null) return;
        Uri data = intent.getData();
        if ("aboadamshare".equalsIgnoreCase(data.getScheme())
                && "open".equalsIgnoreCase(data.getHost())) {
            switchHomeMode(false);
            return;
        }
        String invite = data.toString();
        if ("http".equalsIgnoreCase(data.getScheme()) && "/pair".equals(data.getPath())) {
            String encoded = data.getQueryParameter("invite");
            if (encoded == null || !encoded.startsWith("aboadamshare://pair?")) return;
            invite = encoded;
        } else if (!"aboadamshare".equals(data.getScheme())) return;
        final String pairingInvite = invite;
        new AlertDialog.Builder(this).setTitle("تم استلام رمز اقتران")
                .setMessage("هل تريد اختيار ملفات لإرسالها إلى الجهاز الذي شارك هذا الرمز؟")
                .setNegativeButton("لاحقًا", (d, w) -> { })
                .setPositiveButton("اختيار الملفات", (d, w) -> {
                    activeInvite = pairingInvite;
                    openFilePicker();
                }).show();
    }

    private void updateProgress(long done, long total, String label, boolean complete) {
        if (isFinishing()) return;
        if (receiverTransferDialog == null || !receiverTransferDialog.isShowing()) {
            receiverTransferDialog = TransferProgressDialog.show(this, "استقبال الملفات",
                    "في انتظار وصول البيانات…", "إخفاء", null);
        }
        if (receiverTransferDialog != null) receiverTransferDialog.update(
                complete ? "اكتمل استقبال الملفات" : label, done, total, complete);
    }

    private void setConnection(String message, boolean active) {
        if (connectionText != null) connectionText.setText("  " + message);
    }

    private LinearLayout dialogContent() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(18), dp(22), dp(12));
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return box;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private View space(int height) { return new View(this); }

    private LinearLayout.LayoutParams params(int width, int height, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width < 0 ? width : dp(width),
                height < 0 ? height : dp(height));
        p.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return p;
    }

    private GradientDrawable round(int color, int radius, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (stroke != color) d.setStroke(dp(1), stroke);
        return d;
    }

    private GradientDrawable roundGradient(int[] colors, int radius) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private int dp(float value) { return (int) (value * getResources().getDisplayMetrics().density + 0.5f); }

    private String duration(long seconds) {
        if (seconds < 60) return seconds + " ث";
        if (seconds < 3600) return (seconds / 60) + " د " + (seconds % 60) + " ث";
        return (seconds / 3600) + " س " + ((seconds % 3600) / 60) + " د";
    }

    private String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024));
        return String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    private void toast(String value) { Toast.makeText(this, value, Toast.LENGTH_LONG).show(); }
}