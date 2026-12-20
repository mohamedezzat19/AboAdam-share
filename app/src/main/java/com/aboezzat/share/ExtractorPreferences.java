package com.aboezzat.share;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Shared, global browser preferences used by every platform capture WebView. */
final class ExtractorPreferences {
    private ExtractorPreferences() {}
    static final String PREFS = "extractor_preferences";
    static boolean isBrowserVisible(Activity a) {
        return a.getSharedPreferences(PREFS, Activity.MODE_PRIVATE).getBoolean("browser_visible", false);
    }
    static String userAgent(Activity a) {
        android.content.SharedPreferences p = a.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
        String id = p.getString("agent_id", "android_default");
        if ("custom".equals(id)) {
            String v = p.getString("custom_agent", "").trim();
            if (v.length() >= 20 && v.length() <= 1024 && v.indexOf('\r') < 0 && v.indexOf('\n') < 0) return v;
        }
        if ("chrome_android".equals(id)) return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
        if ("chrome_windows".equals(id)) return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
        if ("chrome_macos".equals(id)) return "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Chrome/131.0.0.0 Safari/605.1.15";
        if ("safari_iphone".equals(id)) return "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1";
        return WebSettings.getDefaultUserAgent(a);
    }
    static String windowsUserAgent() {
        return "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    }
    static void configure(Activity a, WebView w) {
        configure(a, w, null);
    }
    static void configure(Activity a, WebView w, String overrideAgent) {
        boolean visible = isBrowserVisible(a);
        w.getSettings().setUserAgentString(overrideAgent == null || overrideAgent.trim().isEmpty()
                ? userAgent(a) : overrideAgent);
        w.setAlpha(visible ? 1f : 0f);
        w.setClickable(visible);
        w.setFocusable(visible);
        w.setImportantForAccessibility(visible ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }
    static void attachClose(Activity a, ViewGroup parent, WebView web) {
        if (!isBrowserVisible(a)) return;
        TextView close = new TextView(a);
        close.setText("إغلاق المتصفح  ×");
        close.setTextColor(Color.WHITE); close.setTextSize(14); close.setGravity(Gravity.CENTER);
        close.setPadding(24, 14, 24, 14);
        GradientDrawable bg = new GradientDrawable(); bg.setColor(Color.rgb(18,139,170)); bg.setCornerRadius(48);
        close.setBackground(bg);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END);
        int topInset = 0;
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            android.view.WindowInsets insets = parent.getRootWindowInsets();
            if (insets != null) topInset = insets.getSystemWindowInsetTop();
        }
        lp.topMargin = topInset + (int) (64 * a.getResources().getDisplayMetrics().density + 0.5f);
        lp.rightMargin = (int) (16 * a.getResources().getDisplayMetrics().density + 0.5f);
        parent.addView(close,lp);
        web.setTag(close);
        close.setOnClickListener(v -> {
            try { web.stopLoading(); web.loadUrl("about:blank"); if(web.getParent()==parent) parent.removeView(web); web.destroy(); } catch(Exception ignored) {}
            if(close.getParent()==parent) parent.removeView(close);
            web.setTag(null);
        });
    }
}
