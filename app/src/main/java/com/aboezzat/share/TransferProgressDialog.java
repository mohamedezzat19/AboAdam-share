package com.aboezzat.share;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Shared modern progress window used by sending and receiving. */
final class TransferProgressDialog {
    private final Activity activity;
    private final AlertDialog dialog;
    private final TextView heading, detail, metrics;
    private final ProgressBar progress;
    private final long startedAt = android.os.SystemClock.elapsedRealtime();
    private final Runnable action;
    private boolean finished;

    static TransferProgressDialog show(Activity activity, String title, String initial,
                                       String action, Runnable onAction) {
        if (activity == null || activity.isFinishing()) return null;
        return new TransferProgressDialog(activity, title, initial, action, onAction);
    }

    private int dp(float value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable rounded(int color, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        shape.setStroke(dp(1), stroke);
        return shape;
    }

    private TextView label(String value, int size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private TransferProgressDialog(Activity activity, String title, String initial,
                                   String action, Runnable onAction) {
        this.activity = activity;
        this.action = onAction;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        box.setPadding(dp(24), dp(24), dp(24), dp(18));
        box.setBackground(rounded(Color.rgb(15, 25, 43), Color.rgb(42, 62, 91), 26));

        LinearLayout iconFrame = new LinearLayout(activity);
        iconFrame.setGravity(Gravity.CENTER);
        iconFrame.setBackground(rounded(Color.rgb(20, 49, 65), Color.rgb(35, 112, 126), 19));
        TextView glyph = label("⇄", 34, Color.rgb(62, 207, 194), true);
        iconFrame.addView(glyph, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(72), dp(72));
        iconLp.bottomMargin = dp(17);
        box.addView(iconFrame, iconLp);

        heading = label(title, 19, Color.WHITE, true);
        box.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        detail = label(initial, 14, Color.rgb(190, 202, 220), false);
        LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(-1, -2);
        detailLp.topMargin = dp(9);
        box.addView(detail, detailLp);

        progress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.rgb(55, 164, 255)));
            progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(52, 68, 91)));
        }
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, dp(7));
        barLp.topMargin = dp(23);
        box.addView(progress, barLp);

        metrics = label("جارٍ الاتصال…", 14, Color.rgb(82, 190, 255), true);
        LinearLayout.LayoutParams metricsLp = new LinearLayout.LayoutParams(-1, -2);
        metricsLp.topMargin = dp(13);
        box.addView(metrics, metricsLp);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity, R.style.ModernDialogTheme)
                .setView(box).setCancelable(false);
        builder.setNegativeButton(action, null);
        dialog = builder.create();
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            int width = Math.min(activity.getResources().getDisplayMetrics().widthPixels - dp(32), dp(440));
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.dimAmount = 0.68f;
            window.setAttributes(attrs);
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(
                onAction == null ? Color.rgb(82, 190, 255) : Color.rgb(255, 190, 75));
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextSize(14);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            if (finished || this.action == null) dialog.dismiss();
            else this.action.run();
        });
    }

    boolean isShowing() { return dialog != null && dialog.isShowing(); }

    void update(String state, long done, long total, boolean complete) {
        if (!isShowing() || activity.isFinishing()) return;
        long elapsed = Math.max(1L, android.os.SystemClock.elapsedRealtime() - startedAt);
        long speed = done > 0 ? done * 1000L / elapsed : 0L;
        int percent = total > 0 ? (int) Math.min(100, done * 100L / total) : (complete ? 100 : 0);
        progress.setIndeterminate(total <= 0 && !complete);
        if (total > 0 || complete) progress.setProgress(complete ? 1000 : (int) (1000L * done / total));
        heading.setText(state);
        detail.setText(total > 0
                ? human(done) + " من " + human(total) + " • متبقّي " + human(Math.max(0L, total - done))
                : human(done) + " تم نقله");
        String speedText = speed > 0 ? human(speed) + "/ث" : "جارٍ حساب السرعة…";
        String eta = speed > 0 && total > done ? " • متبقّي " + duration((total - done) / speed) : "";
        metrics.setText(percent + "%  •  " + speedText + eta);
        if (complete) {
            finished = true;
            progress.setIndeterminate(false);
            boolean failed = state != null && (state.contains("تعذّر") || state.contains("فشل"));
            if (!failed) progress.setProgress(1000);
            metrics.setText(failed ? "لم يكتمل النقل • راجع تقرير التشخيص"
                    : "100%  •  اكتمل النقل بنجاح");
            metrics.setTextColor(failed ? Color.rgb(255, 135, 125) : Color.rgb(82, 190, 255));
            dialog.setTitle(failed ? "تعذّر النقل" : "اكتمل النقل");
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText("إغلاق");
        }
    }

    private String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double value = bytes;
        String[] units = {"KB", "MB", "GB"};
        int i = -1;
        do { value /= 1024.0; i++; } while (value >= 1024 && i < units.length - 1);
        return String.format(java.util.Locale.US, "%.1f %s", value, units[i]);
    }

    private String duration(long seconds) {
        if (seconds < 60) return seconds + " ث";
        if (seconds < 3600) return (seconds / 60) + " د";
        return (seconds / 3600) + " س " + ((seconds % 3600) / 60) + " د";
    }
}
