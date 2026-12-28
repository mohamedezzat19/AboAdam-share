package com.aboezzat.share;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Modern, persistent extractor preferences UI. */
final class ExtractorSettingsDialog {
    private static final String PREFS = "extractor_preferences";
    private static final String[] IDS = {"yt_dlp", "youtube_native", "newpipe", "web_android", "web_windows", "fast"};
    private static final String[] NAMES = {"yt-dlp", "YouTube QuickJS", "NewPipe", "WebView Android", "WebView Windows", "FastMediaExtractor"};
    private static final String[] AGENTS = {
            "Android WebView الافتراضي", "Chrome Android", "Chrome Windows",
            "Chrome macOS", "Safari iPhone", "User-Agent مخصص"
    };
    private static final String[] PLATFORMS = {"عام لكل المواقع", "Instagram", "TikTok", "Facebook", "YouTube", "X / Twitter", "Threads", "مواقع أخرى"};
    private static final String[] KEYS = {"global", "instagram", "tiktok", "facebook", "youtube", "x", "threads", "other"};
    private static final int BG = Color.rgb(12, 20, 36);
    private static final int CARD = Color.rgb(23, 35, 57);
    private static final int TEXT = Color.WHITE;
    private static final int MUTED = Color.rgb(166, 185, 207);
    private static final int CYAN = Color.rgb(57, 211, 235);
    private static final int GREEN = Color.rgb(53, 220, 155);

    private ExtractorSettingsDialog() {}

    static void show(Activity activity) {
        SharedPreferences prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 18), dp(activity, 18), dp(activity, 18), dp(activity, 14));
        root.setBackgroundColor(BG);

        TextView title = text(activity, "إعدادات الاستخراج", 21, TEXT, true);
        root.addView(title);
        TextView subtitle = text(activity, "تحكم في تشغيل المحركات والمتصفح لكل منصة؛ المحركات المفعّلة تعمل بالتوازي", 12, MUTED, false);
        LinearLayout.LayoutParams sub = params();
        sub.topMargin = dp(activity, 5);
        root.addView(subtitle, sub);

        addSwitchCard(activity, root, "إظهار المتصفح أثناء الاستخراج — عام لكل المنصات",
                "يعرض صفحة أي منصة لتتفاعل مع «متابعة على الويب» أو تسجّل الدخول بنفسك.",
                prefs.getBoolean("browser_visible", false), value -> prefs.edit().putBoolean("browser_visible", value).apply());

        addActionCard(activity, root, "تشغيل المحركات", "فعّل أو أوقف كل محرك فقط؛ جميع المحركات المفعّلة تعمل في نفس الوقت بالتوازي.",
                "إعداد المحركات", () -> showPlatformPicker(activity, prefs));

        addActionCard(activity, root, "تسجيل الدخول إلى YouTube تلقائيًا",
                "افتح YouTube هنا وسجّل دخولك مرة واحدة. سيستخدم التطبيق جلسة هذا المتصفح تلقائيًا عند الاستخراج، دون تصدير ملف يدوي.",
                "فتح YouTube وتسجيل الدخول", () -> YoutubeLoginDialog.show(activity));

        addActionCard(activity, root, "ملف Cookies يدوي (اختياري)",
                "استورد ملف cookies.txt كحل احتياطي فقط؛ الأفضل تسجيل الدخول من نافذة YouTube داخل التطبيق.",
                prefs.getBoolean("yt_dlp_cookies_enabled", false) ? "ملف احتياطي مستورد" : "استيراد ملف",
                () -> {
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    pick.addCategory(Intent.CATEGORY_OPENABLE);
                    pick.setType("*/*");
                    pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { activity.startActivityForResult(pick, HomeActivity.PICK_YTDLP_COOKIES); }
                    catch (Exception error) {
                        new AlertDialog.Builder(activity).setTitle("تعذر فتح الملفات")
                                .setMessage("لم نتمكن من فتح مدير الملفات لاختيار cookies.txt.")
                                .setPositiveButton("حسنًا", null).show();
                    }
                });
        if (prefs.getBoolean("yt_dlp_cookies_enabled", false)) {
            addActionCard(activity, root, "حذف ملف Cookies المحفوظ",
                    "احذف بيانات تسجيل الدخول المستوردة من مساحة التطبيق الخاصة.",
                    "حذف الملف", () -> new AlertDialog.Builder(activity)
                            .setTitle("حذف ملف Cookies")
                            .setMessage("سيتم حذف ملف تسجيل الدخول المحفوظ من هذا الجهاز.")
                            .setNegativeButton("إلغاء", null)
                            .setPositiveButton("حذف", (dialog, which) -> {
                                java.io.File file = new java.io.File(activity.getFilesDir(), "yt-dlp/cookies.txt");
                                if (file.exists()) file.delete();
                                prefs.edit().putBoolean("yt_dlp_cookies_enabled", false).apply();
                                new AlertDialog.Builder(activity).setMessage("تم حذف ملف Cookies.")
                                        .setPositiveButton("حسنًا", null).show();
                            }).show());
        }


        addActionCard(activity, root, "نوع المتصفح (User-Agent) — عام لكل المنصات", "يُطبّق الاختيار نفسه على جلسات WebView في جميع المنصات.",
                prefs.getString("agent_name", AGENTS[0]), () -> showAgentPicker(activity, prefs));

        addActionCard(activity, root, "User-Agent مخصص", "اختياري — استخدمه إذا اخترت «User-Agent مخصص».",
                prefs.getString("custom_agent", "").isEmpty() ? "غير محدد" : "تم حفظ قيمة مخصصة", () -> {
                    android.widget.EditText input = new android.widget.EditText(activity);
                    input.setSingleLine(false);
                    input.setTextColor(TEXT);
                    input.setHintTextColor(MUTED);
                    input.setHint("Mozilla/5.0 ...");
                    input.setText(prefs.getString("custom_agent", ""));
                    new AlertDialog.Builder(activity).setTitle("User-Agent مخصص")
                            .setView(input).setNegativeButton("إلغاء", null)
                            .setPositiveButton("حفظ", (d, w) -> prefs.edit().putString("custom_agent", input.getText().toString().trim()).apply()).show();
                });

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.addView(root);
        AlertDialog dialog = new AlertDialog.Builder(activity).create();
        dialog.setView(scroll);
        dialog.setButton(AlertDialog.BUTTON_NEGATIVE, "إغلاق", (d, w) -> d.dismiss());
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout((int)(activity.getResources().getDisplayMetrics().widthPixels * .94f), -2);
        }
    }

    private interface Toggle { void changed(boolean value); }

    private static void addSwitchCard(Activity a, LinearLayout parent, String heading, String detail,
                                      boolean checked, Toggle callback) {
        LinearLayout card = card(a);
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout labels = new LinearLayout(a);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView h = text(a, heading, 14, TEXT, true);
        TextView d = text(a, detail, 11, MUTED, false);
        d.setLineSpacing(dp(a, 2), 1f);
        labels.addView(h);
        LinearLayout.LayoutParams dp = params(); dp.topMargin = dp(a, 4);
        labels.addView(d, dp);
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));

        Switch toggle = new Switch(a);
        toggle.setChecked(checked);
        toggle.setTextOn("ON"); toggle.setTextOff("OFF");
        toggle.setShowText(false);
        toggle.setThumbTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{GREEN, Color.rgb(135, 150, 170)}));
        toggle.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{Color.rgb(34, 125, 112), Color.rgb(65, 78, 98)}));
        toggle.setOnCheckedChangeListener((button, value) -> callback.changed(value));
        row.addView(toggle);
        card.addView(row);
        parent.addView(card, cardParams(a));
    }

    private static void addActionCard(Activity a, LinearLayout parent, String heading, String detail,
                                      String value, Runnable action) {
        LinearLayout card = card(a);
        card.setClickable(true);
        card.setFocusable(true);
        TextView h = text(a, heading, 14, TEXT, true);
        TextView d = text(a, detail, 11, MUTED, false);
        TextView v = text(a, value + "   ›", 12, CYAN, true);
        card.addView(h);
        LinearLayout.LayoutParams p = params(); p.topMargin = dp(a, 4);
        card.addView(d, p);
        p = params(); p.topMargin = dp(a, 9);
        card.addView(v, p);
        card.setOnClickListener(view -> action.run());
        parent.addView(card, cardParams(a));
    }

    private static void showPlatformPicker(Activity a, SharedPreferences prefs) {
        LinearLayout panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(a, 14), dp(a, 12), dp(a, 14), dp(a, 12));
        panel.setBackgroundColor(BG);

        TextView note = text(a,
                "شغّل أو أوقف المحركات فقط. كل المحركات المفعّلة تبدأ معًا بالتوازي، ولا يوجد ترتيب للمحاولات.",
                12, MUTED, false);
        note.setLineSpacing(dp(a, 2), 1f);
        panel.addView(note);

        final String[] currentKey = {"global"};
        android.widget.HorizontalScrollView platformScroll = new android.widget.HorizontalScrollView(a);
        platformScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout platformRow = new LinearLayout(a);
        platformRow.setOrientation(LinearLayout.HORIZONTAL);
        platformScroll.addView(platformRow);
        LinearLayout.LayoutParams platformParams = params();
        platformParams.topMargin = dp(a, 10);
        panel.addView(platformScroll, platformParams);

        LinearLayout enginePanel = new LinearLayout(a);
        enginePanel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams enginePanelParams = params();
        enginePanelParams.topMargin = dp(a, 8);
        panel.addView(enginePanel, enginePanelParams);

        final TextView[] tabs = new TextView[KEYS.length];
        final Switch[] toggles = new Switch[IDS.length];
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            for (int i = 0; i < tabs.length; i++) {
                boolean selected = KEYS[i].equals(currentKey[0]);
                tabs[i].setBackground(shape(selected ? Color.rgb(25, 105, 125) : CARD, 18,
                        selected ? CYAN : Color.rgb(51, 77, 106)));
                tabs[i].setTextColor(TEXT);
            }
            for (int i = 0; i < IDS.length; i++) {
                String id = IDS[i];
                Switch toggle = toggles[i];
                toggle.setOnCheckedChangeListener(null);
                boolean enabled = isEngineEnabled(prefs, currentKey[0], id);
                toggle.setChecked(enabled);
                toggle.setText(enabled ? "يعمل" : "متوقف");
                toggle.setTextColor(enabled ? GREEN : MUTED);
                toggle.setOnCheckedChangeListener((button, value) -> {
                    String key = enabledKey(currentKey[0], id);
                    if ("global".equals(currentKey[0])) {
                        prefs.edit().putBoolean(key, value).apply();
                    } else {
                        boolean defaultEnabled = !"web_android".equals(id) && !"web_windows".equals(id);
                        if (value && !prefs.getBoolean(enabledKey("global", id), defaultEnabled)) {
                            prefs.edit().putBoolean(enabledKey("global", id), true)
                                    .putBoolean(key, true).apply();
                        } else {
                            prefs.edit().putBoolean(key, value).apply();
                        }
                    }
                    refresh[0].run();
                });
            }
        };

        for (int i = 0; i < KEYS.length; i++) {
            final int tabIndex = i;
            TextView tab = text(a, PLATFORMS[i], 12, TEXT, true);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(a, 12), dp(a, 9), dp(a, 12), dp(a, 9));
            LinearLayout.LayoutParams tabParams = new LinearLayout.LayoutParams(-2, -2);
            tabParams.rightMargin = dp(a, 6);
            platformRow.addView(tab, tabParams);
            tabs[i] = tab;
            tab.setOnClickListener(v -> {
                currentKey[0] = KEYS[tabIndex];
                refresh[0].run();
            });
        }

        for (int i = 0; i < IDS.length; i++) {
            LinearLayout row = new LinearLayout(a);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(a, 12), dp(a, 7), dp(a, 12), dp(a, 7));
            row.setBackground(shape(CARD, 13, Color.rgb(51, 77, 106)));
            LinearLayout.LayoutParams rowParams = params();
            rowParams.topMargin = dp(a, 6);
            enginePanel.addView(row, rowParams);

            LinearLayout labels = new LinearLayout(a);
            labels.setOrientation(LinearLayout.VERTICAL);
            TextView name = text(a, NAMES[i], 14, TEXT, true);
            TextView detail = text(a, "يعمل بالتوازي مع المحركات المفعّلة الأخرى", 10, MUTED, false);
            labels.addView(name);
            LinearLayout.LayoutParams detailParams = params();
            detailParams.topMargin = dp(a, 2);
            labels.addView(detail, detailParams);
            row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1f));

            Switch toggle = new Switch(a);
            toggle.setShowText(false);
            toggle.setThumbTintList(new ColorStateList(
                    new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                    new int[]{GREEN, Color.rgb(135, 150, 170)}));
            toggle.setTrackTintList(new ColorStateList(
                    new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                    new int[]{Color.rgb(34, 125, 112), Color.rgb(65, 78, 98)}));
            row.addView(toggle);
            toggles[i] = toggle;
        }
        refresh[0].run();

        new AlertDialog.Builder(a).setTitle("محركات الاستخراج")
                .setView(panel)
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private static void showAgentPicker(Activity a, SharedPreferences prefs) {
        new AlertDialog.Builder(a).setTitle("اختر User-Agent")
                .setSingleChoiceItems(AGENTS, Math.max(0, Arrays.asList(AGENTS).indexOf(prefs.getString("agent_name", AGENTS[0]))),
                        (dialog, which) -> {
                            prefs.edit().putString("agent_name", AGENTS[which]).putString("agent_id", new String[]{"android_default","chrome_android","chrome_windows","chrome_macos","safari_iphone","custom"}[which]).apply();
                            dialog.dismiss();
                        }).setNegativeButton("إغلاق", null).show();
    }

    static List<String> orderForUrl(Activity activity, String pageUrl) {
        String key = "other";
        try {
            String host = android.net.Uri.parse(pageUrl).getHost();
            if (host != null) {
                host = host.toLowerCase(java.util.Locale.ROOT);
                if (host.equals("instagram.com") || host.endsWith(".instagram.com")) key = "instagram";
                else if (host.equals("tiktok.com") || host.endsWith(".tiktok.com")) key = "tiktok";
                else if (host.equals("facebook.com") || host.endsWith(".facebook.com") || host.equals("fb.watch")) key = "facebook";
                else if (host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtu.be")) key = "youtube";
                else if (host.equals("x.com") || host.endsWith(".x.com") || host.equals("twitter.com") || host.endsWith(".twitter.com")) key = "x";
                else if (host.equals("threads.net") || host.endsWith(".threads.net") || host.equals("threads.com") || host.endsWith(".threads.com")) key = "threads";
            }
        } catch (Exception ignored) { }
        SharedPreferences prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        String raw = prefs.getString("order_" + key, "");
        if (raw == null || raw.trim().isEmpty()) raw = prefs.getString("order_global", "");
        return readOrder(raw);
    }

    static List<String> enabledOrderForUrl(Activity activity, String pageUrl) {
        List<String> ordered = orderForUrl(activity, pageUrl);
        SharedPreferences prefs = activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        String key = platformKeyForUrl(pageUrl);
        ArrayList<String> enabled = new ArrayList<>();
        for (String id : ordered) if (isEngineEnabled(prefs, key, id)) enabled.add(id);
        return enabled;
    }

    private static String platformKeyForUrl(String pageUrl) {
        try {
            String host = android.net.Uri.parse(pageUrl).getHost();
            if (host != null) {
                host = host.toLowerCase(java.util.Locale.ROOT);
                if (host.equals("instagram.com") || host.endsWith(".instagram.com")) return "instagram";
                if (host.equals("tiktok.com") || host.endsWith(".tiktok.com")) return "tiktok";
                if (host.equals("facebook.com") || host.endsWith(".facebook.com") || host.equals("fb.watch")) return "facebook";
                if (host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtu.be")) return "youtube";
                if (host.equals("x.com") || host.endsWith(".x.com") || host.equals("twitter.com") || host.endsWith(".twitter.com")) return "x";
                if (host.equals("threads.net") || host.endsWith(".threads.net") || host.equals("threads.com") || host.endsWith(".threads.com")) return "threads";
            }
        } catch (Exception ignored) { }
        return "other";
    }

    private static String enabledKey(String platform, String engine) {
        return "enabled_" + platform + "_" + engine;
    }

    private static boolean isEngineEnabled(SharedPreferences prefs, String platform, String engine) {
        // A global OFF is a hard stop for every platform, even if an older
        // platform-specific preference still says ON.
        boolean defaultEnabled = !"web_android".equals(engine) && !"web_windows".equals(engine);
        boolean globalEnabled = prefs.getBoolean(enabledKey("global", engine), defaultEnabled);
        if (!globalEnabled) return false;
        if ("global".equals(platform)) return globalEnabled;
        return prefs.getBoolean(enabledKey(platform, engine), globalEnabled);
    }

    private static ArrayList<String> readOrder(String raw) {
        ArrayList<String> out = new ArrayList<>();
        if (raw != null && !raw.trim().isEmpty()) for (String id : raw.split(",")) if (Arrays.asList(IDS).contains(id) && !out.contains(id)) out.add(id);
        for (String id : IDS) if (!out.contains(id)) out.add(id);
        return out;
    }

    private static String join(List<String> values) { return android.text.TextUtils.join(",", values); }
    private static int indexOf(String id) { int i = Arrays.asList(IDS).indexOf(id); return i < 0 ? 0 : i; }
    private static LinearLayout card(Activity a) {
        LinearLayout v = new LinearLayout(a); v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(dp(a, 14), dp(a, 13), dp(a, 14), dp(a, 13));
        v.setBackground(shape(CARD, 17, Color.rgb(38, 58, 84)));
        return v;
    }
    private static GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(radius * 2f); g.setStroke(1, stroke); return g;
    }
    private static TextView text(Activity a, String value, int size, int color, boolean bold) {
        TextView v = new TextView(a); v.setText(value); v.setTextSize(size); v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD); return v;
    }
    private static LinearLayout.LayoutParams params() { return new LinearLayout.LayoutParams(-1, -2); }
    private static LinearLayout.LayoutParams cardParams(Activity a) { LinearLayout.LayoutParams p=params(); p.topMargin=dp(a,10); return p; }
    private static int dp(Activity a, int n) { return (int)(n*a.getResources().getDisplayMetrics().density+.5f); }
}
