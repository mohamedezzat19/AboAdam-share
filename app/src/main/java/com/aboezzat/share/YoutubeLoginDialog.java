package com.aboezzat.share;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Lets the user sign in to YouTube inside the app's WebView cookie store. */
final class YoutubeLoginDialog {
    private YoutubeLoginDialog() {}

    static void show(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        root.setBackgroundColor(Color.rgb(12, 20, 36));

        TextView heading = new TextView(activity);
        heading.setText("سجّل دخولك إلى YouTube مرة واحدة");
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(17);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(heading);

        TextView hint = new TextView(activity);
        hint.setText("بعد تسجيل الدخول اضغط «تم». سيستخدم التطبيق جلسة YouTube المحلية عند الاستخراج، من غير ملف Cookies يدوي. لا تشارك جلسة الدخول.");
        hint.setTextColor(Color.rgb(174, 192, 213));
        hint.setTextSize(12);
        hint.setPadding(0, dp(activity, 6), 0, dp(activity, 8));
        root.addView(hint);

        WebView web = new WebView(activity);
        web.setBackgroundColor(Color.WHITE);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setUserAgentString(WebSettings.getDefaultUserAgent(activity));
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient());
        root.addView(web, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        AlertDialog dialog = new AlertDialog.Builder(activity).create();
        Button done = new Button(activity);
        done.setText("تم — حفظ جلسة الدخول");
        done.setTextColor(Color.WHITE);
        GradientDrawable buttonBg = new GradientDrawable();
        buttonBg.setColor(Color.rgb(20, 135, 157));
        buttonBg.setCornerRadius(dp(activity, 14));
        done.setBackground(buttonBg);
        LinearLayout.LayoutParams doneParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48));
        doneParams.topMargin = dp(activity, 8);
        root.addView(done, doneParams);

        dialog.setView(root);
        done.setOnClickListener(v -> {
            try { cookies.flush(); } catch (Exception ignored) {}
            dialog.dismiss();
        });
        dialog.setOnDismissListener(d -> {
            try {
                cookies.flush();
                web.stopLoading();
                web.loadUrl("about:blank");
                if (web.getParent() instanceof ViewGroup)
                    ((ViewGroup) web.getParent()).removeView(web);
                web.destroy();
            } catch (Exception ignored) {}
        });
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(
                    (int) (activity.getResources().getDisplayMetrics().widthPixels * .96f),
                    (int) (activity.getResources().getDisplayMetrics().heightPixels * .88f));
        }
        web.loadUrl("https://www.youtube.com/");
    }

    private static int dp(Activity activity, int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + .5f);
    }
}