package com.aboezzat.share;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AppUpdater {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String RELEASES_API = "https://api.github.com/repos/mohamedezzat19/AboAdam-share/releases?per_page=100";
    private final Activity activity;
    private AlertDialog progressDialog;
    private ProgressBar downloadProgress;
    private TextView progressTitle, progressDetail, progressSpeed;
    private volatile boolean cancelRequested = false;
    public AppUpdater(Activity activity) { this.activity = activity; }

    public void checkForUpdate(boolean showResult) {
        IO.execute(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(RELEASES_API).openConnection();
                c.setConnectTimeout(10000); c.setReadTimeout(15000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "AboAdam-Share-Updater");
                JSONArray releases;
                try (InputStream in = c.getInputStream(); java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                    byte[] b = new byte[4096]; int n;
                    while ((n = in.read(b)) != -1) out.write(b, 0, n);
                    releases = new JSONArray(out.toString("UTF-8"));
                } finally { c.disconnect(); }

                // GitHub's /releases/latest can point to an older build when
                // concurrent Actions jobs publish releases out of order.
                // Select the highest numeric versionCode among published releases.
                JSONObject release = null;
                long latest = 0;
                for (int i = 0; i < releases.length(); i++) {
                    JSONObject candidate = releases.optJSONObject(i);
                    if (candidate == null || candidate.optBoolean("draft", true)
                            || candidate.optBoolean("prerelease", true)) continue;
                    long candidateVersion = releaseVersion(candidate);
                    if (candidateVersion <= latest) continue;
                    JSONArray candidateAssets = candidate.optJSONArray("assets");
                    boolean hasApk = false;
                    if (candidateAssets != null) {
                        for (int j = 0; j < candidateAssets.length(); j++) {
                            JSONObject asset = candidateAssets.optJSONObject(j);
                            if (asset != null && "app-release.apk".equals(asset.optString("name"))
                                    && asset.optString("browser_download_url", "").startsWith("https://")) {
                                hasApk = true;
                                break;
                            }
                        }
                    }
                    if (hasApk) {
                        latest = candidateVersion;
                        release = candidate;
                    }
                }
                if (release == null || latest <= 0) {
                    if (showResult) MAIN.post(() -> Toast.makeText(activity,
                            "لم يتم العثور على إصدار رسمي صالح للتحديث على GitHub.", Toast.LENGTH_LONG).show());
                    return;
                }
                long installed = installedVersionCode();
                String apkUrl = null;
                long assetSize = 0;
                JSONArray assets = release.optJSONArray("assets");
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.optJSONObject(i);
                    if (a != null && "app-release.apk".equals(a.optString("name"))) { apkUrl = a.optString("browser_download_url", null); assetSize = a.optLong("size", 0); break; }
                }
                final String downloadUrl = apkUrl;
                final long downloadSize = assetSize;
                if (downloadUrl == null || downloadUrl.isEmpty()) {
                    if (showResult) MAIN.post(() -> Toast.makeText(activity, "لم يتم العثور على ملف تحديث رسمي موقّع على GitHub.", Toast.LENGTH_LONG).show());
                    return;
                }
                if (latest <= installed) {
                    if (showResult) {
                        String message = latest < installed
                                ? "أنت تستخدم نسخة أحدث من آخر إصدار رسمي منشور (نسخة مثبتة: " + installed + "، آخر إصدار رسمي: " + latest + "). سيتم إتاحة التحديث التلقائي عند نشر إصدار رسمي برقم أعلى."
                                : "التطبيق محدث بالفعل. رقم الإصدار الحالي: " + installed;
                        MAIN.post(() -> Toast.makeText(activity, message, Toast.LENGTH_LONG).show());
                    }
                    return;
                }
                final long updateVersion = latest;
                MAIN.post(() -> new AlertDialog.Builder(activity).setTitle("تحديث جديد متاح")
                    .setMessage("يوجد إصدار أحدث رقم " + updateVersion + ". هل تريد تنزيله وتثبيته؟" + partialDownloadMessage(updateVersion))
                    .setNegativeButton("لاحقًا", null)
                    .setPositiveButton("تنزيل / استكمال", (d, w) -> download(downloadUrl, updateVersion, downloadSize)).show());
            } catch (Exception e) {
                if (showResult) MAIN.post(() -> Toast.makeText(activity, "تعذر التحقق من التحديث. تحقق من الإنترنت وحاول مرة أخرى.", Toast.LENGTH_LONG).show());
            }
        });
    }

    private long releaseVersion(JSONObject release) {
        String body = release.optString("body", "");
        java.util.regex.Matcher bodyMatch = java.util.regex.Pattern
                .compile("versionCode\\s*:\\s*(\\d+)").matcher(body);
        if (bodyMatch.find()) {
            try { return Long.parseLong(bodyMatch.group(1)); }
            catch (NumberFormatException ignored) { }
        }
        java.util.regex.Matcher tagMatch = java.util.regex.Pattern
                .compile("(?:build-|v)(\\d+)$")
                .matcher(release.optString("tag_name", ""));
        if (tagMatch.find()) {
            try { return Long.parseLong(tagMatch.group(1)); }
            catch (NumberFormatException ignored) { }
        }
        return 0;
    }

    private String partialDownloadMessage(long version) {
        File part = updatePartFile(version);
        return part.exists() && part.length() > 0 ? "\n\nيوجد تنزيل سابق محفوظ (" + formatBytes(part.length()) + ") وسيتم استكماله بدل البدء من الصفر." : "";
    }

    private File updatePartFile(long version) {
        return new File(activity.getExternalFilesDir(null), "aboadam-update-" + version + ".apk.part");
    }

    private long installedVersionCode() {
        try { PackageInfo p = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0); return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode; }
        catch (Exception e) { return 1; }
    }

    private int dp(float value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable rounded(int color, int strokeColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (strokeColor != Color.TRANSPARENT) d.setStroke(dp(1), strokeColor);
        return d;
    }

    private void showDownloadProgress(long total) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(24), dp(24), dp(24), dp(18));
        box.setBackground(rounded(Color.rgb(15, 25, 43), Color.rgb(42, 62, 91), 26));

        LinearLayout iconFrame = new LinearLayout(activity);
        iconFrame.setGravity(Gravity.CENTER);
        iconFrame.setBackground(rounded(Color.rgb(20, 49, 65), Color.rgb(35, 112, 126), 19));
        DownloadGlyphView icon = new DownloadGlyphView(activity);
        iconFrame.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(72), dp(72));
        iconLp.bottomMargin = dp(17);
        box.addView(iconFrame, iconLp);

        progressTitle = new TextView(activity);
        progressTitle.setText("جارٍ تنزيل التحديث");
        progressTitle.setTextColor(Color.WHITE);
        progressTitle.setTextSize(19);
        progressTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        progressTitle.setGravity(Gravity.CENTER);
        box.addView(progressTitle, new LinearLayout.LayoutParams(-1, -2));

        progressDetail = new TextView(activity);
        progressDetail.setText("تهيئة التنزيل…");
        progressDetail.setTextColor(Color.rgb(190, 202, 220));
        progressDetail.setTextSize(14);
        progressDetail.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(-1, -2);
        detailLp.topMargin = dp(9);
        box.addView(progressDetail, detailLp);

        downloadProgress = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        downloadProgress.setMax(1000);
        if (Build.VERSION.SDK_INT >= 21) {
            downloadProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.rgb(55, 164, 255)));
            downloadProgress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(52, 68, 91)));
        }
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, dp(7));
        barLp.topMargin = dp(23);
        box.addView(downloadProgress, barLp);

        progressSpeed = new TextView(activity);
        progressSpeed.setText("0%  •  0 KB/s");
        progressSpeed.setTextColor(Color.rgb(82, 190, 255));
        progressSpeed.setTextSize(15);
        progressSpeed.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        progressSpeed.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams speedLp = new LinearLayout.LayoutParams(-1, -2);
        speedLp.topMargin = dp(13);
        box.addView(progressSpeed, speedLp);

        progressDialog = new AlertDialog.Builder(activity).setView(box)
            .setNegativeButton("إلغاء التنزيل", (d, w) -> {
                cancelRequested = true;
                if (progressTitle != null) progressTitle.setText("جارٍ إيقاف التنزيل…");
            }).setCancelable(false).create();
        progressDialog.show();
        if (progressDialog.getWindow() != null) {
            progressDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            int width = Math.min(activity.getResources().getDisplayMetrics().widthPixels - dp(32), dp(440));
            progressDialog.getWindow().setLayout(width, -2);
        }
        progressDialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(Color.rgb(255, 190, 75));
        progressDialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextSize(14);
    }

    private final class DownloadGlyphView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        DownloadGlyphView(Activity context) { super(context); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float scale = Math.min(w, h) / 42f;
            paint.setColor(Color.rgb(62, 207, 194));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.7f * scale);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            Path arrow = new Path();
            arrow.moveTo(cx, cy - 13 * scale);
            arrow.lineTo(cx, cy + 5 * scale);
            arrow.moveTo(cx - 7 * scale, cy - 1 * scale);
            arrow.lineTo(cx, cy + 6 * scale);
            arrow.lineTo(cx + 7 * scale, cy - 1 * scale);
            canvas.drawPath(arrow, paint);
            Path tray = new Path();
            tray.moveTo(cx - 14 * scale, cy + 7 * scale);
            tray.lineTo(cx - 14 * scale, cy + 14 * scale);
            tray.lineTo(cx + 14 * scale, cy + 14 * scale);
            tray.lineTo(cx + 14 * scale, cy + 7 * scale);
            canvas.drawPath(tray, paint);
        }
    }

    private static String formatBytes(long value) {
        if (value < 1024) return value + " B";
        double n = value;
        String[] units = {"KB", "MB", "GB"};
        int i = -1;
        do { n /= 1024.0; i++; } while (n >= 1024 && i < units.length - 1);
        return String.format(java.util.Locale.US, "%.1f %s", n, units[i]);
    }

    private void updateDownloadProgress(long done, long total, long started) {
        if (progressDialog == null || !progressDialog.isShowing()) return;
        long elapsed = Math.max(1, SystemClock.elapsedRealtime() - started);
        long speed = done * 1000L / elapsed;
        int percent = total > 0 ? (int)Math.min(1000, done * 1000L / total) : 0;
        downloadProgress.setProgress(percent);
        progressTitle.setText(total > 0 && done >= total ? "اكتمل التنزيل" : "جارٍ تنزيل التحديث");
        long remainingSeconds = speed > 0 && total > done ? (total - done) / speed : -1;
        progressDetail.setText(formatBytes(done) + (total > 0 ? " من " + formatBytes(total)
                + " • متبقّي " + (remainingSeconds >= 0 ? formatDuration(remainingSeconds) : "يُحسب…") : " تم تنزيلها"));
        progressSpeed.setText((total > 0 ? (percent / 10) + "%" : formatBytes(done)) + "  •  " + formatBytes(speed) + "/ث");
        int notificationPercent = total > 0
                ? (int) Math.min(100L, (done * 100L) / total) : 0;
        long notificationEta = speed > 0 && total > done ? (total - done) / speed : -1;
        String notificationDetail = "جاري تنزيل التحديث (" + notificationPercent + "%) • "
                + formatBytes(done) + (total > 0 ? " / " + formatBytes(total) : "")
                + " • " + formatBytes(speed) + "/ث"
                + (notificationEta >= 0 ? " • متبقي " + formatDuration(notificationEta) : "");
        BackgroundWorkService.updateProgress(activity, "update:active",
                notificationDetail, notificationPercent, total <= 0);
    }

    private String formatDuration(long seconds) {
        if (seconds < 60) return seconds + " ث";
        if (seconds < 3600) return (seconds / 60) + " د " + (seconds % 60) + " ث";
        return (seconds / 3600) + " س " + ((seconds % 3600) / 60) + " د";
    }

    private void closeProgress() {
        MAIN.post(() -> {
            if (progressDialog != null && progressDialog.isShowing()) progressDialog.dismiss();
            progressDialog = null;
        });
    }

    private void download(String url, long version, long expectedSize) {
        cancelRequested = false;
        if (Build.VERSION.SDK_INT >= 33
                && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            // Ask once when the user explicitly starts an update. The download itself
            // continues even if permission is denied; Android may then hide the notice.
            activity.requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, 4814);
        }
        BackgroundWorkService.start(activity, "update:active", "جارٍ تنزيل تحديث AboAdam Share");
        MAIN.post(() -> showDownloadProgress(expectedSize));
        IO.execute(() -> {
            File part = updatePartFile(version);
            File apk = new File(activity.getExternalFilesDir(null), "aboadam-update-" + version + ".apk");
            long started = SystemClock.elapsedRealtime();
            HttpURLConnection c = null;
            try {
                long offset = part.exists() ? part.length() : 0;
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "AboAdam-Android-Updater");
                if (offset > 0) c.setRequestProperty("Range", "bytes=" + offset + "-");
                int response = c.getResponseCode();
                boolean append = offset > 0 && response == HttpURLConnection.HTTP_PARTIAL;
                if (response != HttpURLConnection.HTTP_OK && !append)
                    throw new IllegalStateException("HTTP " + response);
                if (!append) offset = 0;
                long responseLength = c.getContentLengthLong();
                long total = append && responseLength > 0 ? offset + responseLength
                        : responseLength > 0 ? responseLength : expectedSize;
                long done = offset;
                try (InputStream in = c.getInputStream(); RandomAccessFile out = new RandomAccessFile(part, "rw")) {
                    if (!append) out.setLength(0);
                    out.seek(offset);
                    byte[] b = new byte[128 * 1024];
                    int n;
                    while ((n = in.read(b)) != -1) {
                        if (cancelRequested || Thread.currentThread().isInterrupted()) {
                            out.getFD().sync();
                            BackgroundWorkService.finish(activity, "update:active");
                            MAIN.post(() -> {
                                if (progressTitle != null) progressTitle.setText("تم إيقاف التنزيل مؤقتًا");
                                if (progressDetail != null) progressDetail.setText("تم حفظ " + formatBytes(part.length()) + " ويمكن الاستكمال لاحقًا.");
                            });
                            return;
                        }
                        out.write(b, 0, n);
                        done += n;
                        final long current = done, size = total;
                        MAIN.post(() -> updateDownloadProgress(current, size, started));
                    }
                    out.getFD().sync();
                }
                if (expectedSize > 0 && done != expectedSize)
                    throw new IllegalStateException("Downloaded size mismatch: " + done + "/" + expectedSize);
                if (total > 0 && done != total)
                    throw new IllegalStateException("Incomplete update download");
                if (!part.renameTo(apk)) {
                    try (java.io.FileInputStream in = new java.io.FileInputStream(part);
                         FileOutputStream out = new FileOutputStream(apk)) {
                        byte[] buffer = new byte[128 * 1024]; int n;
                        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                        out.getFD().sync();
                    }
                    part.delete();
                }
                PackageInfo archive = activity.getPackageManager().getPackageArchiveInfo(
                        apk.getAbsolutePath(), android.content.pm.PackageManager.GET_META_DATA);
                if (archive == null || !activity.getPackageName().equals(archive.packageName))
                    throw new IllegalStateException("Downloaded APK is not the Share package");
                long downloadedCode = Build.VERSION.SDK_INT >= 28
                        ? archive.getLongVersionCode() : archive.versionCode;
                if (downloadedCode <= installedVersionCode() || downloadedCode < version)
                    throw new IllegalStateException("Downloaded APK is not a newer expected build");
                final long completedBytes = done;
                final long completedTotal = total;
                BackgroundWorkService.finish(activity, "update:active");
                MAIN.post(() -> {
                    updateDownloadProgress(completedBytes, completedTotal, started);
                    if (progressTitle != null) progressTitle.setText("تم تنزيل التحديث والتحقق منه");
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        closeProgress();
                        install(apk);
                    }, 700);
                });
            } catch (Exception e) {
                android.util.Log.e("AboAdamUpdater", "Update download/validation failed; partial data retained", e);
                BackgroundWorkService.finish(activity, "update:active");
                closeProgress();
                MAIN.post(() -> Toast.makeText(activity, "توقف التنزيل. تم الاحتفاظ بالجزء الذي نزل؛ اضغط استكمال عند العودة.", Toast.LENGTH_LONG).show());
            } finally {
                if (c != null) c.disconnect();
            }
        });
    }


    private void install(File apk) {
        try {
            if (apk == null || !apk.isFile() || apk.length() <= 0) {
                throw new IllegalStateException("Update APK is missing or empty");
            }
            if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
                new AlertDialog.Builder(activity).setTitle("السماح بالتثبيت")
                    .setMessage("فعّل السماح بتثبيت التطبيقات من هذا المصدر، ثم ارجع واضغط «التحقق من التحديث» مرة أخرى.")
                    .setNegativeButton("إلغاء", null).setPositiveButton("فتح الإعدادات", (d,w) ->
                        activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.getPackageName())))).show();
                return;
            }

            Uri uri = FileProvider.getUriForFile(
                    activity, activity.getPackageName() + ".fileprovider", apk);
            int grantFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK;

            // ACTION_INSTALL_PACKAGE is the package-installer contract. Some OEM
            // installers only resolve ACTION_VIEW, so keep a compatible fallback.
            Intent installIntent = new Intent(Intent.ACTION_INSTALL_PACKAGE);
            installIntent.setData(uri);
            installIntent.setClipData(android.content.ClipData.newRawUri("AboAdam update APK", uri));
            installIntent.addFlags(grantFlags);
            installIntent.putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true);
            try {
                activity.startActivity(installIntent);
                android.util.Log.i("AboAdamUpdater", "Installer launched with ACTION_INSTALL_PACKAGE");
                return;
            } catch (Exception installActionError) {
                android.util.Log.w("AboAdamUpdater",
                        "ACTION_INSTALL_PACKAGE unavailable; trying ACTION_VIEW", installActionError);
            }

            Intent viewIntent = new Intent(Intent.ACTION_VIEW);
            viewIntent.setDataAndType(uri, "application/vnd.android.package-archive");
            viewIntent.setClipData(android.content.ClipData.newRawUri("AboAdam update APK", uri));
            viewIntent.addFlags(grantFlags);
            activity.startActivity(viewIntent);
            android.util.Log.i("AboAdamUpdater", "Installer launched with ACTION_VIEW fallback");
        } catch (Exception e) {
            android.util.Log.e("AboAdamUpdater",
                    "Could not launch package installer; apk=" + (apk == null ? "null" : apk.getAbsolutePath())
                            + ", exists=" + (apk != null && apk.exists())
                            + ", size=" + (apk != null && apk.exists() ? apk.length() : -1), e);
            Toast.makeText(activity,
                    "تعذر فتح مثبت التحديث: " + (e.getMessage() == null
                            ? e.getClass().getSimpleName() : e.getMessage()),
                    Toast.LENGTH_LONG).show();
        }
    }
}
