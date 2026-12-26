package com.aboezzat.share;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Read-only breakdown of app-owned storage. It never deletes user data. */
final class StorageUsageDialog {
    private StorageUsageDialog() {}

    static void show(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity, 18), dp(activity, 14), dp(activity, 18), dp(activity, 8));
        TextView status = new TextView(activity);
        status.setText("جارٍ حساب مساحة التطبيق...");
        status.setTextColor(Color.WHITE);
        status.setTextSize(14);
        status.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(status, new LinearLayout.LayoutParams(-1, -2));
        ProgressBar progress = new ProgressBar(activity);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, dp(activity, 4));
        pp.topMargin = dp(activity, 12);
        root.addView(progress, pp);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("مساحة AboAdam Share")
                .setView(root)
                .setPositiveButton("تحديث القياس", null)
                .setNegativeButton("إغلاق", null)
                .create();
        dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b -> {
            status.setText("جارٍ إعادة حساب المساحة...");
            progress.setVisibility(android.view.View.VISIBLE);
            measure(activity, dialog, status, progress);
        }));
        dialog.show();
        measure(activity, dialog, status, progress);
    }

    private static void measure(Activity activity, AlertDialog dialog, TextView status, ProgressBar progress) {
        final Handler main = new Handler(Looper.getMainLooper());
        Thread worker = new Thread(() -> {
            ArrayList<Row> rows = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            long total = 0L;
            File files = activity.getFilesDir();
            File cache = activity.getCacheDir();
            File noBackup = activity.getNoBackupFilesDir();
            File codeCache = activity.getCodeCacheDir();
            File data = activity.getDataDir();
            File[] dirs = {
                    new File(data, "databases"),
                    new File(data, "shared_prefs"),
                    files, cache, noBackup, codeCache
            };
            String[] labels = {"قواعد البيانات", "الإعدادات المحلية", "الملفات والتنزيلات الداخلية",
                    "الكاش", "ملفات بدون نسخ احتياطي", "كاش الكود"};
            for (int i = 0; i < dirs.length; i++) {
                long size = sizeOf(dirs[i], seen);
                rows.add(new Row(labels[i], size));
                total += size;
            }
            File[] externalFiles = activity.getExternalFilesDirs(null);
            if (externalFiles != null) {
                long extTotal = 0L;
                for (File dir : externalFiles) extTotal += sizeOf(dir, seen);
                rows.add(new Row("ملفات التطبيق على التخزين الخارجي", extTotal));
                total += extTotal;
            }
            File[] externalCaches = activity.getExternalCacheDirs();
            if (externalCaches != null) {
                long extCache = 0L;
                for (File dir : externalCaches) extCache += sizeOf(dir, seen);
                rows.add(new Row("كاش التطبيق الخارجي", extCache));
                total += extCache;
            }
            final long measured = total;
            final String report = formatReport(rows, measured);
            main.post(() -> {
                if (!dialog.isShowing()) return;
                progress.setVisibility(android.view.View.GONE);
                status.setText(report);
            });
        }, "AboAdam-Storage-Scan");
        worker.setDaemon(true);
        worker.start();
    }

    private static long sizeOf(File file, Set<String> seen) {
        if (file == null || !file.exists()) return 0L;
        String key;
        try { key = file.getCanonicalPath(); } catch (Exception e) { key = file.getAbsolutePath(); }
        if (!seen.add(key)) return 0L;
        if (file.isFile()) return Math.max(0L, file.length());
        File[] children = file.listFiles();
        if (children == null) return 0L;
        long sum = 0L;
        for (File child : children) sum += sizeOf(child, seen);
        return sum;
    }

    private static String formatReport(ArrayList<Row> rows, long total) {
        StringBuilder out = new StringBuilder();
        out.append("إجمالي البيانات المحسوبة: ").append(human(total)).append("\n\n");
        for (Row row : rows) {
            out.append("• ").append(row.label).append(": ").append(human(row.bytes)).append('\n');
        }
        out.append("\nالقياس للملفات التي يملكها التطبيق فقط. قد لا يشمل ملفات الوسائط المحفوظة في المعرض أو التنزيلات العامة.");
        out.append("\nهذا التقرير للقراءة فقط؛ لا يحذف أي ملف ولا يمس أجزاء التنزيلات القابلة للاستكمال.");
        return out.toString();
    }

    private static String human(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        double value = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int unit = -1;
        do { value /= 1024.0; unit++; } while (value >= 1024.0 && unit < units.length - 1);
        return String.format(Locale.US, "%.2f %s", value, units[unit]);
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static final class Row {
        final String label;
        final long bytes;
        Row(String label, long bytes) { this.label = label; this.bytes = bytes; }
    }
}
