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
        TextView subtitle = text(activity, "تحكم في المحركات والمتصفح وترتيب المحاولات لكل منصة", 12, MUTED, false);
        LinearLayout.LayoutParams sub = params();
        sub.topMargin = dp(activity, 5);
        root.addView(subtitle, sub);

        addSwitchCard(activity, root, "إظهار المتصفح أثناء الاستخراج — عام لكل المنصات",
                "يعرض صفحة أي منصة لتتفاعل مع «متابعة على الويب» أو تسجّل الدخول بنفسك.",
                prefs.getBoolean("browser_visible", false), value -> prefs.edit().putBoolean("browser_visible", value).apply());

        addSwitchCard(activity, root, "تذكّر المحرك الناجح لكل منصة",
                "يسجّل النجاح بعد التحقق من رابط الوسائط، ويمكن استخدامه لترتيب محاولات المنصة لاحقًا.",
                prefs.getBoolean("learn_success", true), value -> prefs.edit().putBoolean("learn_success", value).apply());

        addActionCard(activity, root, "ترتيب المحركات", "ست خانات مستقلة لكل منصة، بدون تكرار المحرك.",
                "تخصيص الترتيب", () -> showPlatformPicker(activity, prefs));

        addActionCard(activity, root, "ملفات Cookies لتسجيل الدخول",
                "استورد ملف cookies.txt بصيغة Netscape للمواقع التي تتطلب تسجيل الدخول، مثل حسابك في يوتيوب.",
                prefs.getBoolean("yt_dlp_cookies_enabled", false) ? "ملف مستورد" : "استيراد ملف",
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
        panel.setPadding(dp(a, 16), dp(a, 12), dp(a, 16), dp(a, 10));

        TextView note = text(a, "اسحب أي محرك مباشرة إلى مكانه الجديد. الترتيب العام يعمل على كل المنصات، ويمكن تخصيص ترتيب مستقل لأي منصة.", 12, MUTED, false);
        panel.addView(note);

        final String[] currentKey = {"global"};
        final ArrayList<String>[] currentOrder = new ArrayList[]{readOrder(prefs.getString("order_global", ""))};
        final TextView[] slots = new TextView[IDS.length];
        final Switch[] engineSwitches = new Switch[IDS.length];
        final TextView[] tabs = new TextView[KEYS.length];
        final int[] dragging = {-1};

        android.widget.HorizontalScrollView platformScroll = new android.widget.HorizontalScrollView(a);
        platformScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout platformRow = new LinearLayout(a);
        platformRow.setOrientation(LinearLayout.HORIZONTAL);
        platformScroll.addView(platformRow);
        LinearLayout.LayoutParams scrollParams = params();
        scrollParams.topMargin = dp(a, 12);
        panel.addView(platformScroll, scrollParams);

        LinearLayout orderPanel = new LinearLayout(a);
        orderPanel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams orderParams = params();
        orderParams.topMargin = dp(a, 8);
        panel.addView(orderPanel, orderParams);

        Runnable refresh = () -> {
            for (int i = 0; i < tabs.length; i++) {
                boolean selected = KEYS[i].equals(currentKey[0]);
                tabs[i].setBackground(shape(selected ? Color.rgb(25, 105, 125) : CARD, 18,
                        selected ? CYAN : Color.rgb(51, 77, 106)));
                tabs[i].setTextColor(TEXT);
            }
            for (int i = 0; i < IDS.length; i++) {
                String id = currentOrder[0].get(i);
                slots[i].setText((i + 1) + "    ⋮⋮    " + NAMES[indexOf(id)]);
                Switch toggle = engineSwitches[i];
                toggle.setOnCheckedChangeListener(null);
                boolean enabled = isEngineEnabled(prefs, currentKey[0], id);
                toggle.setChecked(enabled);
                toggle.setText(enabled ? "مفعّل" : "متوقف");
                toggle.setTextColor(enabled ? GREEN : MUTED);
                toggle.setOnCheckedChangeListener((button, value) -> {
                    prefs.edit().putBoolean(enabledKey(currentKey[0], id), value).apply();
                    button.setText(value ? "مفعّل" : "متوقف");
                    button.setTextColor(value ? GREEN : MUTED);
                });
            }
        };

        for (int i = 0; i < KEYS.length; i++) {
            final int tabIndex = i;
            TextView tab = text(a, PLATFORMS[i], 12, TEXT, true);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(a, 13), dp(a, 10), dp(a, 13), dp(a, 10));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
            tp.rightMargin = dp(a, 7);
            platformRow.addView(tab, tp);
            tabs[i] = tab;
            tab.setOnClickListener(v -> {
                currentKey[0] = KEYS[tabIndex];
                String raw = prefs.getString("order_" + currentKey[0], "");
                if (raw == null || raw.trim().isEmpty()) raw = prefs.getString("order_global", "");
                currentOrder[0] = readOrder(raw);
                refresh.run();
            });
        }

        for (int i = 0; i < IDS.length; i++) {
            final int targetIndex = i;
            TextView slot = text(a, "", 14, TEXT, true);
            slot.setPadding(dp(a, 15), dp(a, 17), dp(a, 15), dp(a, 17));
            slot.setBackground(shape(CARD, 14, Color.rgb(51, 77, 106)));
            slot.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams sp = params();
            sp.topMargin = dp(a, 9);
            LinearLayout engineRow = new LinearLayout(a);
            engineRow.setOrientation(LinearLayout.HORIZONTAL);
            engineRow.setGravity(Gravity.CENTER_VERTICAL);
            engineRow.setPadding(dp(a, 10), dp(a, 3), dp(a, 10), dp(a, 3));
            engineRow.setBackground(shape(CARD, 14, Color.rgb(51, 77, 106)));
            orderPanel.addView(engineRow, sp);
            engineRow.addView(slot, new LinearLayout.LayoutParams(0, -2, 1f));
            slots[i] = slot;
            Switch enabledSwitch = new Switch(a);
            enabledSwitch.setShowText(false);
            enabledSwitch.setThumbTintList(new ColorStateList(
                    new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                    new int[]{GREEN, Color.rgb(135, 150, 170)}));
            enabledSwitch.setTrackTintList(new ColorStateList(
                    new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                    new int[]{Color.rgb(34, 125, 112), Color.rgb(65, 78, 98)}));
            engineRow.addView(enabledSwitch);
            engineSwitches[i] = enabledSwitch;
            slot.setOnLongClickListener(v -> {
                dragging[0] = targetIndex;
                android.content.ClipData data = android.content.ClipData.newPlainText("extractor-index", String.valueOf(targetIndex));
                v.startDragAndDrop(data, new View.DragShadowBuilder(v), null, 0);
                return true;
            });
            engineRow.setOnDragListener((v, event) -> {
                if (event.getAction() == android.view.DragEvent.ACTION_DROP) {
                    int from = dragging[0];
                    if (from >= 0 && from < currentOrder[0].size() && from != targetIndex) {
                        String moved = currentOrder[0].remove(from);
                        currentOrder[0].add(targetIndex, moved);
                        prefs.edit().putString("order_" + currentKey[0], join(currentOrder[0])).apply();
                        refresh.run();
                    }
                    dragging[0] = -1;
                    return true;
                }
                if (event.getAction() == android.view.DragEvent.ACTION_DRAG_ENDED) {
                    dragging[0] = -1;
                    return true;
                }
                return event.getAction() == android.view.DragEvent.ACTION_DRAG_STARTED
                        || event.getAction() == android.view.DragEvent.ACTION_DRAG_ENTERED
                        || event.getAction() == android.view.DragEvent.ACTION_DRAG_EXITED
                        || event.getAction() == android.view.DragEvent.ACTION_DRAG_LOCATION;
            });
        }
        refresh.run();

        new AlertDialog.Builder(a).setTitle("ترتيب محركات الاستخراج")
                .setView(panel)
                .setNegativeButton("إغلاق", null)
                .setNeutralButton("استعادة الافتراضي", (d, w) -> {
                    prefs.edit().remove("order_" + currentKey[0]).apply();
                    String raw = prefs.getString("order_global", "");
                    currentOrder[0] = readOrder(raw);
                    refresh.run();
                }).show();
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
        // Browser capture is opt-in. This prevents a hidden WebView from opening
        // just because the user disabled the other WebView profile/engine.
        boolean defaultEnabled = !"web_android".equals(engine) && !"web_windows".equals(engine);
        String key = enabledKey(platform, engine);
        if (prefs.contains(key)) return prefs.getBoolean(key, defaultEnabled);
        if (!"global".equals(platform))
            return prefs.getBoolean(enabledKey("global", engine), defaultEnabled);
        return defaultEnabled;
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
