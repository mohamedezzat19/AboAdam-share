package com.aboezzat.share;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.content.Intent;
import android.content.SharedPreferences;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.TextUtils;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class DownloadManagerDialog {
    private static DownloadManagerDialog activeDialog;
    private static final String PREFS = "AboEzzatSharePrefs";
    private static final String KEY = "in_app_download_items";
    private static final int BG = Color.rgb(10, 16, 29);
    private static final int CARD = Color.rgb(23, 33, 51);
    private static final int MUTED = Color.rgb(163, 178, 199);
    private static final int BLUE = Color.rgb(20, 125, 205);
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());

    private final Activity activity;
    private final String referer;
    private AlertDialog dialog;
    private final LinearLayout rows;
    private final TextView summary;
    private final TextView stats;
    private final EditText search;
    private final ScrollView scroll;
    private final LinearLayout filters;
    private final LinearLayout statusFilters;
    private LinearLayout dateFilters;
    private String statusFilter = "all";
    private String dateFilter = "all";
    private boolean newestFirst = true;
    private final String[] categories = {"all", "video", "audio", "image", "file"};
    private final String[] categoryLabels = {"الكل", "فيديو", "صوت", "صور", "ملفات"};
    private String category;
    private String query = "";
    private final Map<Long, long[]> samples = new HashMap<>();
    private final Map<String, Bitmap> thumbnails = new java.util.LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
            return size() > 24;
        }
    };
    private final java.util.Set<String> loadingThumbnails = new java.util.HashSet<>();
    private final Runnable refreshTask = new Runnable() {
        @Override public void run() {
            if (!dialog.isShowing()) return;
            render();
            HANDLER.postDelayed(this, 1000L);
        }
    };

    static void show(Activity activity, String initialCategory, String referer) {
        if (activity == null || activity.isFinishing()) return;
        if (activeDialog != null && activeDialog.dialog != null && activeDialog.dialog.isShowing()) {
            activeDialog.render();
            return;
        }
        new DownloadManagerDialog(activity, initialCategory, referer).open();
    }

    static void showQueued(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        if (activeDialog != null && activeDialog.dialog != null && activeDialog.dialog.isShowing()) {
            activeDialog.dialog.dismiss();
        }
        DownloadManagerDialog queued = new DownloadManagerDialog(activity, "all", "");
        queued.statusFilter = "queued";
        queued.buildStatusFilters();
        queued.open();
    }

    static boolean isShowing() {
        return activeDialog != null && activeDialog.dialog != null && activeDialog.dialog.isShowing();
    }

    private DownloadManagerDialog(Activity activity, String initialCategory, String referer) {
        this.activity = activity;
        this.category = initialCategory == null ? "all" : initialCategory;
        this.referer = referer == null ? "" : referer;

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(7), dp(12), dp(5));
        root.setBackgroundColor(BG);

        TextView heading = text("تنزيلاتي", 19, Color.WHITE, true);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(heading, params(-1, dp(27)));

        stats = text("", 12, Color.WHITE, false);
        stats.setPadding(dp(10), dp(5), dp(10), dp(5));
        stats.setMaxLines(2);
        stats.setTextSize(10);
        GradientDrawable statsBg = rounded(Color.rgb(29, 46, 68), dp(12), 0);
        stats.setBackground(statsBg);
        LinearLayout.LayoutParams statsParams = params(-1, -2);
        statsParams.topMargin = dp(4);
        root.addView(stats, statsParams);

        search = new EditText(activity);
        search.setSingleLine(true);
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(MUTED);
        search.setHint("ابحث باسم الملف أو نوعه...");
        search.setTextSize(14);
        search.setPadding(dp(13), 0, dp(13), 0);
        search.setBackground(rounded(CARD, dp(10), Color.rgb(48, 65, 88)));
        LinearLayout.LayoutParams searchParams = params(-1, dp(39));
        searchParams.topMargin = dp(5);
        root.addView(search, searchParams);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int st, int before, int count) {
                query = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                render();
            }
            @Override public void afterTextChanged(Editable e) {}
        });

        android.widget.HorizontalScrollView filterScroll = new android.widget.HorizontalScrollView(activity);
        filterScroll.setHorizontalScrollBarEnabled(false);
        filters = new LinearLayout(activity);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        filterScroll.addView(filters);
        LinearLayout.LayoutParams filterParams = params(-1, dp(36));
        filterParams.topMargin = dp(2);
        root.addView(filterScroll, filterParams);        buildFilters();

        android.widget.HorizontalScrollView statusScroll = new android.widget.HorizontalScrollView(activity);
        statusScroll.setHorizontalScrollBarEnabled(false);
        statusFilters = new LinearLayout(activity);
        statusFilters.setOrientation(LinearLayout.HORIZONTAL);
        statusScroll.addView(statusFilters);
        LinearLayout.LayoutParams statusParams = params(-1, dp(34));
        statusParams.topMargin = 0;
        root.addView(statusScroll, statusParams);
        buildStatusFilters();

        android.widget.HorizontalScrollView dateScroll = new android.widget.HorizontalScrollView(activity);
        dateScroll.setHorizontalScrollBarEnabled(false);
        dateFilters = new LinearLayout(activity);
        dateFilters.setOrientation(LinearLayout.HORIZONTAL);
        dateScroll.addView(dateFilters);
        LinearLayout.LayoutParams dateParams = params(-1, dp(32));
        dateParams.topMargin = 0;
        root.addView(dateScroll, dateParams);
        buildDateFilters();

        summary = text("", 12, MUTED, false);
        LinearLayout.LayoutParams summaryParams = params(-1, -2);
        summaryParams.topMargin = dp(2);
        summaryParams.bottomMargin = dp(1);
        root.addView(summary, summaryParams);

        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, dp(5), 0, dp(12));
        scroll.addView(rows);
        scroll.setVisibility(View.VISIBLE);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        Button clearCompleted = new Button(activity);
        clearCompleted.setText("مسح المكتملة");
        clearCompleted.setAllCaps(false);
        clearCompleted.setTextColor(Color.WHITE);
        clearCompleted.setTextSize(11);
        clearCompleted.setMinHeight(0);
        clearCompleted.setMinimumHeight(0);
        clearCompleted.setPadding(dp(10), 0, dp(10), 0);
        clearCompleted.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(65, 77, 96)));
        LinearLayout.LayoutParams clearParams = params(-1, dp(34));
        clearParams.topMargin = dp(3);
        root.addView(clearCompleted, clearParams);
        clearCompleted.setOnClickListener(v -> clearCompleted());

        dialog = new AlertDialog.Builder(activity, R.style.ModernDialogTheme).setView(root)
                .setNegativeButton("إغلاق", null).create();
        dialog.setOnDismissListener(d -> {
            HANDLER.removeCallbacks(refreshTask);
            if (activeDialog == this) activeDialog = null;
        });
    }

    private void open() {
        activeDialog = this;
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            int screenWidth = activity.getResources().getDisplayMetrics().widthPixels;
            int screenHeight = activity.getResources().getDisplayMetrics().heightPixels;
            int dialogWidth = Math.min(dp(520), screenWidth - dp(28));
            int dialogHeight = Math.min((int) (screenHeight * 0.92f), dp(760));
            window.setLayout(dialogWidth, dialogHeight);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.dimAmount = 0.68f;
            window.setAttributes(lp);
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(Color.WHITE);
        render();
        HANDLER.postDelayed(refreshTask, 1000L);
    }

    private void buildFilters() {
        filters.removeAllViews();
        for (int i = 0; i < categories.length; i++) {
            final String value = categories[i];
            Button b = new Button(activity);
            b.setText(categoryLabels[i]);
            b.setAllCaps(false);
            b.setTextSize(12);
            b.setMinHeight(0);
            b.setMinimumHeight(0);
            b.setPadding(dp(13), 0, dp(13), 0);
            b.setTextColor(Color.WHITE);
            b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    value.equals(category) ? BLUE : Color.rgb(39, 51, 70)));
            LinearLayout.LayoutParams p = params(-2, dp(30));
            p.setMargins(dp(2), dp(2), dp(4), dp(2));
            filters.addView(b, p);
            b.setOnClickListener(v -> {
                category = value;
                buildFilters();
                render();
            });
        }
    }

    private void buildStatusFilters() {
        statusFilters.removeAllViews();
        String[] values = {"all", "queued", "downloading", "cancelled", "failed", "complete"};
        String[] labels = {"الكل", "في الطابور", "جاري", "الملغاة", "الفاشلة", "المكتملة"};
        for (int i = 0; i < values.length; i++) {
            final String value = values[i];
            Button b = new Button(activity);
            b.setText(labels[i]);
            b.setAllCaps(false);
            b.setTextSize(11);
            b.setMinHeight(0);
            b.setMinimumHeight(0);
            b.setPadding(dp(11), 0, dp(11), 0);
            b.setTextColor(Color.WHITE);
            b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    value.equals(statusFilter) ? Color.rgb(27, 125, 145) : Color.rgb(39, 51, 70)));
            LinearLayout.LayoutParams p = params(-2, dp(29));
            p.setMargins(dp(2), dp(1), dp(4), dp(1));
            statusFilters.addView(b, p);
            b.setOnClickListener(v -> {
                statusFilter = value;
                buildStatusFilters();
                render();
            });
        }
        Button sort = new Button(activity);
        sort.setText(newestFirst ? "الأحدث أولاً ↕" : "الأقدم أولاً ↕");
        sort.setAllCaps(false);
        sort.setTextSize(11);
        sort.setMinHeight(0);
        sort.setMinimumHeight(0);
        sort.setTextColor(Color.WHITE);
        sort.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(48, 69, 94)));
        LinearLayout.LayoutParams sortParams = params(-2, dp(29));
        sortParams.setMargins(dp(2), dp(1), dp(4), dp(1));
        statusFilters.addView(sort, sortParams);
        sort.setOnClickListener(v -> {
            newestFirst = !newestFirst;
            buildStatusFilters();
            render();
        });
    }

    private void buildDateFilters() {
        dateFilters.removeAllViews();
        String[] values = {"all", "today", "week", "month"};
        String[] labels = {"كل التواريخ", "اليوم", "آخر 7 أيام", "آخر 30 يوم"};
        for (int i = 0; i < values.length; i++) {
            final String value = values[i];
            Button b = new Button(activity);
            b.setText(labels[i]);
            b.setAllCaps(false);            b.setTextSize(11);
            b.setMinHeight(0);
            b.setMinimumHeight(0);
            b.setPadding(dp(12), 0, dp(12), 0);
            b.setTextColor(Color.WHITE);
            b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                    value.equals(dateFilter) ? Color.rgb(92, 105, 166) : Color.rgb(39, 51, 70)));
            LinearLayout.LayoutParams p = params(-2, dp(27));
            p.setMargins(dp(2), dp(1), dp(4), dp(1));
            dateFilters.addView(b, p);
            b.setOnClickListener(v -> {
                dateFilter = value;
                buildDateFilters();
                render();
            });
        }
    }

    private void render() {
        if (activity.isFinishing()) return;
        int oldY = scroll.getScrollY();
        JSONArray data = readItems();
        List<JSONObject> all = new ArrayList<>();
        int queued = 0, downloading = 0, complete = 0, cancelled = 0, failed = 0;
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);
            if (item == null) continue;
            all.add(item);
            String status = item.optString("status", "failed");
            if ("queued".equals(status)) queued++;
            else if ("downloading".equals(status)) downloading++;
            else if ("complete".equals(status)) complete++;
            else if ("cancelled".equals(status)) cancelled++;
            else failed++;
        }
        Collections.sort(all, (a, b) -> {
            long left = a.optLong("created", a.optLong("id", 0));
            long right = b.optLong("created", b.optLong("id", 0));
            return newestFirst ? Long.compare(right, left) : Long.compare(left, right);
        });
        stats.setText("في الطابور  " + queued + "     •     قيد التنزيل  " + downloading + "     •     مكتمل  " + complete
                + "     •     ملغى  " + cancelled + "     •     فشل  " + failed + "     •     الإجمالي  " + all.size());

        rows.removeAllViews();
        int shown = 0;
        for (JSONObject item : all) {
            String type = category(item);
            if (!"all".equals(category) && !category.equals(type)) continue;
            String itemStatus = item.optString("status", "failed");
            if (!"all".equals(statusFilter) && !statusFilter.equals(itemStatus)) continue;
            long created = item.optLong("created", item.optLong("id", 0));
            long now = System.currentTimeMillis();
            if ("today".equals(dateFilter)) {
                java.util.Calendar midnight = java.util.Calendar.getInstance();
                midnight.set(java.util.Calendar.HOUR_OF_DAY, 0);
                midnight.set(java.util.Calendar.MINUTE, 0);
                midnight.set(java.util.Calendar.SECOND, 0);
                midnight.set(java.util.Calendar.MILLISECOND, 0);
                if (created < midnight.getTimeInMillis()) continue;
            } else if ("week".equals(dateFilter) && created < now - 7L * 24L * 60L * 60L * 1000L) continue;
            else if ("month".equals(dateFilter) && created < now - 30L * 24L * 60L * 60L * 1000L) continue;
            String title = item.optString("title", item.optString("file", "ملف بدون اسم"));
            String file = item.optString("file", "");
            String searchable = title + " " + file + " " + type + " "
                    + item.optString("error", "") + " " + item.optString("stage", "");
            if (!query.isEmpty() && !searchable.toLowerCase(Locale.ROOT).contains(query)) continue;
            shown++;
            addCard(item, type);
        }
        summary.setText(shown + ("queued".equals(statusFilter)
                ? " عنصر في قائمة الانتظار من " : " تنزيل ظاهر من ") + all.size() + " إجمالي");
        if (shown == 0) {
            String emptyMessage;
            if ("queued".equals(statusFilter)) {
                emptyMessage = "قائمة الانتظار فارغة حاليًا. التنزيلات الجديدة ستظهر هنا قبل بدء التنفيذ.";
            } else if (all.isEmpty()) {
                emptyMessage = "لا توجد تنزيلات حتى الآن\nابدأ تنزيل ملف وسيظهر هنا.";
            } else {
                emptyMessage = "لا توجد نتائج مطابقة للبحث أو القسم المحدد.";
            }
            TextView empty = text(emptyMessage, 14, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(42), dp(16), dp(42));
            rows.addView(empty, params(-1, -2));
        }
        scroll.post(() -> scroll.scrollTo(0, Math.min(oldY, Math.max(0, rows.getHeight() - scroll.getHeight()))));
    }

    private void addCard(JSONObject item, String type) {
        long id = item.optLong("id", 0L);
        String status = item.optString("status", "failed");
        long received = item.optLong("bytes", 0L);
        long total = item.optLong("total", -1L);
        int progressValue = item.optInt("progress", -1);
        String stage = item.optString("stage", "");
        long[] sample = samples.get(id);
        long now = System.currentTimeMillis();
        double speed = 0;
        if (sample != null && now > sample[1] && received >= sample[0]) {
            speed = (received - sample[0]) * 1000.0 / (now - sample[1]);
        }
        samples.put(id, new long[]{received, now});

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(12), dp(11), dp(12), dp(11));
        card.setBackground(rounded(CARD, dp(14), Color.rgb(45, 61, 83)));
        LinearLayout.LayoutParams cardP = params(-1, -2);
        cardP.bottomMargin = dp(9);
        rows.addView(card, cardP);

        LinearLayout top = new LinearLayout(activity);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setOrientation(LinearLayout.HORIZONTAL);
        card.addView(top);

        ImageView thumb = new ImageView(activity);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(rounded(Color.rgb(40, 54, 73), dp(10), 0));
        LinearLayout.LayoutParams thumbP = params(dp(58), dp(58));
        top.addView(thumb, thumbP);
        String poster = item.optString("poster", item.optString("thumbnail", ""));
        if (!poster.isEmpty()) loadThumbnail(poster, thumb);
        else {
            thumb.setImageResource(android.R.drawable.ic_menu_save);
            thumb.setScaleType(ImageView.ScaleType.CENTER);
            thumb.setPadding(dp(20), dp(20), dp(20), dp(20));
            thumb.setColorFilter(MUTED);
        }

        LinearLayout details = new LinearLayout(activity);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setPadding(dp(11), 0, dp(5), 0);
        top.addView(details, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView name = text(item.optString("title", item.optString("file", "ملف بدون اسم")),
                14, Color.WHITE, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        details.addView(name);
        TextView fileName = text(item.optString("file", "اسم الملف غير متاح"), 10, MUTED, false);
        fileName.setSingleLine(true);
        fileName.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        details.addView(fileName);
        TextView kind = text(typeLabel(type) + "  •  " + item.optString("mime", "نوع الملف غير معروف"),
                10, MUTED, false);
        kind.setMaxLines(1);
        kind.setEllipsize(TextUtils.TruncateAt.END);
        details.addView(kind);

        TextView menu = text("⋮", 26, Color.WHITE, false);
        menu.setGravity(Gravity.CENTER);
        top.addView(menu, params(dp(32), dp(50)));
        menu.setOnClickListener(v -> showActions(item));

        String state;
        int stateColor;
        if ("complete".equals(status)) {
            state = "اكتمل التنزيل";
            stateColor = Color.rgb(104, 220, 150);        } else if ("queued".equals(status)) {
            state = "في انتظار بدء التنزيل";
            stateColor = Color.rgb(125, 190, 245);
        } else if ("cancelled".equals(status)) {
            state = "تم إلغاء التنزيل";
            stateColor = Color.rgb(255, 190, 125);
        } else if ("failed".equals(status)) {
            String failure = item.optString("error", "سبب غير محدد");
            state = "فشل التنزيل • " + failure;
            stateColor = Color.rgb(255, 135, 125);
        } else {
            state = stage.isEmpty() ? "جارٍ التنزيل" : stage;
            stateColor = Color.rgb(255, 205, 105);
        }
        TextView stateView = text(state, 12, stateColor, true);
        stateView.setMaxLines(2);
        stateView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams stateP = params(-1, -2);
        stateP.topMargin = dp(9);
        card.addView(stateView, stateP);

        if ("downloading".equals(status)) {
            ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            if (progressValue >= 0) bar.setProgress(Math.min(99, progressValue));
            else bar.setIndeterminate(true);
            LinearLayout.LayoutParams bp = params(-1, dp(5));
            bp.topMargin = dp(7);
            card.addView(bar, bp);
        }

        String progressLine;
        if (total > 0) {
            progressLine = formatSize(received) + " من " + formatSize(total)
                    + "  •  باقي " + formatSize(Math.max(0L, total - received))
                    + (progressValue >= 0 ? "  •  " + progressValue + "%" : "");
        } else {
            progressLine = "تم استلام " + formatSize(received)
                    + ("queued".equals(status) ? "  •  في انتظار دوره" :
                    received == 0 && "downloading".equals(status) ? "  •  في انتظار البيانات" : "");
        }
        TextView bytes = text(progressLine, 11, MUTED, false);
        LinearLayout.LayoutParams bytesP = params(-1, -2);
        bytesP.topMargin = dp(6);
        card.addView(bytes, bytesP);

        if ("downloading".equals(status) && speed > 1) {
            String speedLine = "السرعة: " + formatSize((long) speed) + "/ث";
            if (total > received && total > 0) {
                long seconds = (long) ((total - received) / speed);
                speedLine += "  •  المتبقي: " + formatDuration(seconds);
            }
            TextView speedView = text(speedLine, 11, Color.rgb(117, 190, 245), false);
            card.addView(speedView);
        } else if ("complete".equals(status)) {
            TextView done = text("الحجم النهائي: " + formatSize(received), 11, MUTED, false);
            card.addView(done);
        }

        if ("downloading".equals(status) || "queued".equals(status)) {
            Button cancel = new Button(activity);
            cancel.setText("queued".equals(status) ? "إلغاء من الطابور" : "إلغاء التنزيل");
            cancel.setAllCaps(false);
            cancel.setTextSize(12);
            cancel.setTextColor(Color.rgb(255, 190, 175));
            cancel.setMinHeight(0);
            cancel.setMinimumHeight(0);
            cancel.setPadding(dp(12), 0, dp(12), 0);
            cancel.setBackground(rounded(Color.rgb(75, 35, 47), dp(10), Color.rgb(150, 68, 78)));
            LinearLayout.LayoutParams cancelParams = params(-1, dp(40));
            cancelParams.topMargin = dp(9);
            card.addView(cancel, cancelParams);
            cancel.setOnClickListener(v -> {
                BrowserFileDownloader.cancel(activity, item.optLong("id", -1));
                Toast.makeText(activity, "جارٍ إلغاء التنزيل…", Toast.LENGTH_SHORT).show();
                render();
            });
        } else if ("failed".equals(status)) {
            Button removeFailed = new Button(activity);
            removeFailed.setText("إزالة التنزيل الفاشل من السجل");
            removeFailed.setAllCaps(false);
            removeFailed.setTextSize(12);
            removeFailed.setTextColor(Color.WHITE);
            removeFailed.setMinHeight(0);
            removeFailed.setMinimumHeight(0);
            removeFailed.setPadding(dp(12), 0, dp(12), 0);
            removeFailed.setBackground(rounded(Color.rgb(139, 48, 58), dp(10), Color.rgb(194, 82, 92)));
            LinearLayout.LayoutParams removeParams = params(-1, dp(42));
            removeParams.topMargin = dp(9);
            card.addView(removeFailed, removeParams);
            removeFailed.setOnClickListener(v -> {
                remove(item, false);
                Toast.makeText(activity, "تمت إزالة التنزيل الفاشل من السجل", Toast.LENGTH_SHORT).show();
            });
        }

        TextView date = text(formatDate(item.optLong("created", item.optLong("id", 0))),
                10, MUTED, false);
        LinearLayout.LayoutParams dateP = params(-1, -2);
        dateP.topMargin = dp(4);
        card.addView(date, dateP);

        card.setOnClickListener(v -> showActions(item));
    }

    private void showActions(JSONObject item) {
        String status = item.optString("status", "");
        String uri = item.optString("uri", "");
        boolean complete = "complete".equals(status) && item.optLong("bytes", 0) > 0 && !uri.isEmpty();
        boolean active = "downloading".equals(status) || "queued".equals(status);
        List<String> options = new ArrayList<>();
        if (complete) {
            options.add("فتح الملف");
            options.add("مشاركة الملف");
            options.add("حذف الملف من الجهاز والقائمة");
            options.add("عرض التفاصيل");
        } else if (active) {
            options.add("عرض التفاصيل");
        } else {
            options.add("إعادة المحاولة");
            options.add("عرض التفاصيل");
            options.add("إزالة من القائمة");
        }
        LinearLayout menuBox = new LinearLayout(activity);
        menuBox.setOrientation(LinearLayout.VERTICAL);
        menuBox.setPadding(dp(18), dp(16), dp(18), dp(10));
        menuBox.setBackground(rounded(BG, dp(18), Color.rgb(55, 75, 103)));
        TextView menuTitle = text(item.optString("title", "التنزيل"), 17, Color.WHITE, true);
        menuTitle.setPadding(dp(4), dp(4), dp(4), dp(12));
        menuBox.addView(menuTitle, params(-1, -2));
        AlertDialog actionsDialog = new AlertDialog.Builder(activity, R.style.ModernDialogTheme)
                .setView(menuBox).setNegativeButton("إغلاق", null).create();
        for (String choice : options) {
            TextView action = text(choice, 14, Color.WHITE, true);
            action.setGravity(Gravity.CENTER_VERTICAL);
            action.setPadding(dp(14), dp(13), dp(14), dp(13));
            action.setBackground(rounded(CARD, dp(11), Color.rgb(65, 85, 112)));
            LinearLayout.LayoutParams actionParams = params(-1, -2);
            actionParams.bottomMargin = dp(8);
            menuBox.addView(action, actionParams);
            action.setOnClickListener(v -> {
                actionsDialog.dismiss();
                if ("فتح الملف".equals(choice)) openFile(item);
                else if ("مشاركة الملف".equals(choice)) shareFile(item);
                else if ("حذف الملف من الجهاز والقائمة".equals(choice)) remove(item, true);
                else if ("إزالة من القائمة".equals(choice)) remove(item, false);
                else if ("إعادة المحاولة".equals(choice)) retry(item);
                else showDetails(item);
            });
        }        actionsDialog.show();
        actionsDialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(Color.WHITE);
        Window actionWindow = actionsDialog.getWindow();
        if (actionWindow != null) {
            actionWindow.setBackgroundDrawableResource(android.R.color.transparent);
            actionWindow.setLayout(Math.min(dp(390), activity.getResources().getDisplayMetrics().widthPixels - dp(36)),
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private void openFile(JSONObject item) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(Uri.parse(item.optString("uri")), item.optString("mime", "*/*"));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, "لا يوجد تطبيق مناسب لفتح هذا الملف", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareFile(JSONObject item) {
        try {
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType(item.optString("mime", "*/*"));
            intent.putExtra(Intent.EXTRA_STREAM, Uri.parse(item.optString("uri")));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(intent, "مشاركة الملف"));
        } catch (Exception e) {
            Toast.makeText(activity, "تعذرت مشاركة الملف", Toast.LENGTH_SHORT).show();
        }
    }

    private void retry(JSONObject item) {
        String url = item.optString("url", "").trim();
        String operation = item.optString("operation", "direct");
        String sourceReferer = item.optString("referer", item.optString("source_url", referer));
        String title = item.optString("title", "");
        String poster = item.optString("poster", item.optString("thumbnail", ""));
        if (url.isEmpty()) {
            Toast.makeText(activity, "لا يوجد رابط مصدر محفوظ لإعادة المحاولة", Toast.LENGTH_LONG).show();
            return;
        }
        // Retry the same pipeline that created the record. Sending an HLS manifest
        // through the direct-file path or retrying MP3/mux as a plain video corrupts
        // the result or saves a manifest instead of playable media.
        String audioUrl = item.optString("audio_url", "").trim();
        if ("mux".equals(operation) && audioUrl.isEmpty()) {
            Toast.makeText(activity, "تعذر إعادة المحاولة: رابط مسار الصوت غير محفوظ", Toast.LENGTH_LONG).show();
            return;
        }
        if ("direct".equals(operation) || operation.isEmpty()) {
            BrowserFileDownloader.retryDirect(activity, item);
            render();
            return;
        }
        removeRecord(item.optLong("id", -1));
        if ("adaptive-video".equals(operation)) {
            BrowserFileDownloader.startAdaptiveVideo(activity, url, sourceReferer, title);
        } else if ("adaptive-video-chapter".equals(operation)) {
            double chapterStart = item.optDouble("chapter_start", -1d);
            double chapterEnd = item.optDouble("chapter_end", -1d);
            String chapterTitle = item.optString("chapter_title", title);
            String baseTitle = item.optString("base_title", title);
            BrowserFileDownloader.startAdaptiveVideo(activity, url, sourceReferer, baseTitle,
                    null, chapterStart, chapterEnd, chapterTitle);
        } else if ("mp3".equals(operation)) {
            BrowserFileDownloader.startMp3(activity, url, sourceReferer, title);
        } else if ("mux".equals(operation)) {
            BrowserFileDownloader.startMux(activity, url, audioUrl, sourceReferer, title, poster);
        } else {
            BrowserFileDownloader.start(activity, url, item.optString("type", "video"),
                    item.optString("mime", "video/mp4"), sourceReferer, title, poster);
        }
        render();
    }

    private void remove(JSONObject item, boolean deletePhysicalFile) {
        String status = item.optString("status", "");
        if ("queued".equals(status) || "downloading".equals(status)) {
            BrowserFileDownloader.cancel(activity, item.optLong("id", -1L));
        }
        if (deletePhysicalFile) BrowserFileDownloader.deleteFile(activity, item);
        else BrowserFileDownloader.discardPartial(activity, item);
        removeRecord(item.optLong("id", -1));
        render();
    }

    private void removeRecord(long id) {
        JSONArray old = readItems();
        JSONArray updated = new JSONArray();
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.optJSONObject(i);
            if (item != null && item.optLong("id", -1) != id) updated.put(item);
        }
        activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).edit().putString(KEY, updated.toString()).apply();
    }

    private void clearCompleted() {
        JSONArray old = readItems();
        JSONArray updated = new JSONArray();
        int removed = 0;
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.optJSONObject(i);
            if (item == null) continue;
            if ("complete".equals(item.optString("status", ""))) {
                BrowserFileDownloader.deleteFile(activity, item);
                removed++;
            } else updated.put(item);
        }
        activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).edit().putString(KEY, updated.toString()).apply();
        Toast.makeText(activity, "تم حذف " + removed + " تنزيل مكتمل", Toast.LENGTH_SHORT).show();
        render();
    }

    private void showDetails(JSONObject item) {
        String details = "الاسم: " + item.optString("title", "غير متاح")
                + "\nاسم الملف: " + item.optString("file", "غير متاح")
                + "\nالنوع: " + item.optString("mime", "غير معروف")
                + "\nالحالة: " + item.optString("status", "غير معروفة")
                + "\nالحجم المستلم: " + formatSize(item.optLong("bytes", 0))
                + "\nالحجم الكلي: " + (item.optLong("total", -1) > 0 ? formatSize(item.optLong("total")) : "غير معروف")
                + "\nنسبة التقدم: " + item.optInt("progress", -1) + "%"
                + "\nالمرحلة: " + item.optString("stage", "—")
                + ("adaptive-video-chapter".equals(item.optString("operation", ""))
                    ? "\nالفصل: " + item.optString("chapter_title", "فصل محدد")
                        + "\nمن: " + item.optDouble("chapter_start", 0d)
                        + " ثانية إلى: " + item.optDouble("chapter_end", 0d) + " ثانية" : "")
                + "\nتاريخ الإضافة: " + formatDate(item.optLong("created", item.optLong("id", 0)))
                + (item.optString("error", "").isEmpty() ? "" : "\nسبب الفشل: " + item.optString("error"));
        TextView detailText = text(details, 13, Color.WHITE, false);
        detailText.setPadding(dp(18), dp(16), dp(18), dp(16));
        detailText.setBackground(rounded(BG, dp(14), Color.rgb(55, 75, 103)));
        AlertDialog detailDialog = new AlertDialog.Builder(activity, R.style.ModernDialogTheme)
                .setTitle("تفاصيل التنزيل").setView(detailText)
                .setPositiveButton("حسنًا", null).create();
        detailDialog.show();
        detailDialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(Color.WHITE);
    }

    private void loadThumbnail(String url, ImageView target) {
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) return;
        Bitmap cached = thumbnails.get(url);
        if (cached != null) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageResource(android.R.drawable.ic_menu_gallery);
        target.setTag(url);
        if (!loadingThumbnails.add(url)) return;
        android.os.AsyncTask.execute(() -> {
            Bitmap bitmap = null;
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setConnectTimeout(7000);
                connection.setReadTimeout(7000);
                connection.setInstanceFollowRedirects(true);
                connection.connect();
                try (InputStream in = connection.getInputStream()) {
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inSampleSize = 2;
                    bitmap = BitmapFactory.decodeStream(in, null, options);
                }
            } catch (Exception ignored) {
            } finally {
                if (connection != null) connection.disconnect();
            }
            final Bitmap result = bitmap;
            activity.runOnUiThread(() -> {
                loadingThumbnails.remove(url);
                if (result != null) {                    thumbnails.put(url, result);
                    if (url.equals(target.getTag())) target.setImageBitmap(result);
                }
            });
        });
    }

    private JSONArray readItems() {
        try {
            SharedPreferences prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
            return new JSONArray(prefs.getString(KEY, "[]"));
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    private String category(JSONObject item) {
        String type = item.optString("type", "").toLowerCase(Locale.ROOT);
        String mime = item.optString("mime", "").toLowerCase(Locale.ROOT);
        String file = item.optString("file", "").toLowerCase(Locale.ROOT);
        if ("audio".equals(type) || mime.startsWith("audio/") || file.matches(".*\\.(mp3|m4a|aac|wav|ogg|flac|opus)$")) return "audio";
        if ("image".equals(type) || mime.startsWith("image/") || file.matches(".*\\.(jpg|jpeg|png|webp|gif|bmp|svg)$")) return "image";
        if ("video".equals(type) || mime.startsWith("video/") || file.matches(".*\\.(mp4|mkv|webm|mov|avi|3gp|m4v)$")) return "video";
        return "file";
    }

    private String typeLabel(String type) {
        if ("video".equals(type)) return "فيديو";
        if ("audio".equals(type)) return "صوت";
        if ("image".equals(type)) return "صورة";
        return "ملف";
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(activity);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private GradientDrawable rounded(int color, int radius, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private LinearLayout.LayoutParams params(int width, int height) {
        return new LinearLayout.LayoutParams(width, height);
    }

    private int dp(int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024L * 1024L) return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
        return String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    private String formatDuration(long seconds) {
        if (seconds < 60) return seconds + " ثانية";
        if (seconds < 3600) return (seconds / 60) + " دقيقة";
        return (seconds / 3600) + " س " + ((seconds % 3600) / 60) + " د";
    }

    private String formatDate(long millis) {
        if (millis <= 0) return "وقت غير معروف";
        return new java.text.SimpleDateFormat("yyyy/MM/dd  HH:mm", Locale.getDefault())
                .format(new java.util.Date(millis));
    }
}