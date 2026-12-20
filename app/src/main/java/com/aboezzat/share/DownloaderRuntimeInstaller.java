package com.aboezzat.share;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Downloads the optional signed yt-dlp runtime from the project's published GitHub release. */
final class DownloaderRuntimeInstaller {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final String RELEASES =
            "https://api.github.com/repos/mohamedezzat19/AboAdam-share/releases?per_page=30";
    private static final String ASSET = "runtime-python-release.apk";

    private DownloaderRuntimeInstaller() {}

    static void offer(Activity activity) {
        if (activity == null || activity.isFinishing() || YtDlpPackageEngine.isInstalled(activity)) return;
        new AlertDialog.Builder(activity)
                .setTitle("تفعيل محرك yt-dlp الشامل")
                .setMessage("المحرك غير مثبت. يمكنك تنزيل حزمته المنفصلة لتوسيع دعم مواقع الفيديو. حجمها منفصل عن التطبيق الأساسي، وسيطلب أندرويد موافقتك على التثبيت.")
                .setNegativeButton("ليس الآن", null)
                .setPositiveButton("تنزيل الحزمة", (dialog, which) -> download(activity))
                .show();
    }

    private static void download(Activity activity) {
        if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(activity)
                    .setTitle("السماح بتثبيت الحزمة")
                    .setMessage("فعّل السماح بالتثبيت من AboAdam Share ثم ارجع للتطبيق واضغط تنزيل الحزمة مرة أخرى.")
                    .setNegativeButton("إلغاء", null)
                    .setPositiveButton("فتح الإعدادات", (d, w) -> activity.startActivity(
                            new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName()))))
                    .show();
            return;
        }
        ProgressDialog progress = new ProgressDialog(activity);
        progress.setTitle("تنزيل محرك yt-dlp");
        progress.setMessage("جارٍ العثور على الحزمة الرسمية…");
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setMax(100);
        progress.setCancelable(false);
        progress.setButton(ProgressDialog.BUTTON_NEGATIVE, "إلغاء", (d, w) -> d.dismiss());
        progress.show();
        final java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean(false);
        progress.getButton(ProgressDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            cancelled.set(true);
            progress.setMessage("جارٍ إيقاف التنزيل…");
        });
        IO.execute(() -> {
            HttpURLConnection connection = null;
            File apk = new File(activity.getExternalFilesDir(null), "aboadam-ytdlp-runtime.apk");
            try {
                URL api = new URL(RELEASES);
                HttpURLConnection releaseConnection = (HttpURLConnection) api.openConnection();
                releaseConnection.setConnectTimeout(12000);
                releaseConnection.setReadTimeout(20000);
                releaseConnection.setRequestProperty("Accept", "application/vnd.github+json");
                releaseConnection.setRequestProperty("User-Agent", "AboAdam-Share-Runtime-Installer");
                JSONArray releases;
                try (InputStream in = releaseConnection.getInputStream();
                     java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192]; int count;
                    while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                    releases = new JSONArray(out.toString("UTF-8"));
                } finally { releaseConnection.disconnect(); }
                String assetUrl = null;
                long expected = 0;
                for (int i = 0; i < releases.length() && assetUrl == null; i++) {
                    JSONObject release = releases.optJSONObject(i);
                    if (release == null || release.optBoolean("draft", true)
                            || release.optBoolean("prerelease", true)) continue;
                    JSONArray assets = release.optJSONArray("assets");
                    if (assets == null) continue;
                    for (int n = 0; n < assets.length(); n++) {
                        JSONObject asset = assets.optJSONObject(n);
                        if (asset != null && ASSET.equals(asset.optString("name"))) {
                            String candidate = asset.optString("browser_download_url", "");
                            if (candidate.startsWith("https://")) {
                                assetUrl = candidate;
                                expected = asset.optLong("size", 0);
                                break;
                            }
                        }
                    }
                }
                if (assetUrl == null) throw new IllegalStateException(
                        "لم تُنشر حزمة yt-dlp في إصدار GitHub رسمي بعد.");
                connection = (HttpURLConnection) new URL(assetUrl).openConnection();
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(30000);
                connection.setRequestProperty("User-Agent", "AboAdam-Share-Runtime-Installer");
                int code = connection.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) throw new IllegalStateException("HTTP " + code);
                long total = connection.getContentLengthLong();
                if (total <= 0) total = expected;
                long done = 0;
                try (InputStream in = connection.getInputStream();
                     FileOutputStream out = new FileOutputStream(apk, false)) {
                    byte[] buffer = new byte[128 * 1024]; int count;
                    while ((count = in.read(buffer)) != -1) {
                        if (cancelled.get()) throw new InterruptedException("cancelled");
                        out.write(buffer, 0, count);
                        done += count;
                        final long currentBytes = done;
                        final long totalBytes = total;
                        final int percent = totalBytes > 0 ? (int)Math.min(100, currentBytes * 100 / totalBytes) : 0;
                        activity.runOnUiThread(() -> {
                            if (!activity.isFinishing() && progress.isShowing()) {
                                progress.setProgress(percent);
                                progress.setMessage("تم تنزيل " + formatBytes(currentBytes) + (totalBytes > 0
                                        ? " من " + formatBytes(totalBytes) : ""));
                            }
                        });
                    }
                    out.flush();
                    out.getFD().sync();
                }
                if (expected > 0 && done != expected) throw new IllegalStateException("حجم الحزمة غير مكتمل.");
                android.content.pm.PackageInfo archive = activity.getPackageManager()
                        .getPackageArchiveInfo(apk.getAbsolutePath(), 0);
                if (archive == null || !YtDlpPackageEngine.PACKAGE.equals(archive.packageName))
                    throw new IllegalStateException("ملف الحزمة لا يطابق هوية محرك yt-dlp الرسمي.");
                activity.runOnUiThread(() -> {
                    if (progress.isShowing()) progress.dismiss();
                    try {
                        Uri uri = FileProvider.getUriForFile(activity,
                                activity.getPackageName() + ".fileprovider", apk);
                        Intent install = new Intent(Intent.ACTION_VIEW);
                        install.setDataAndType(uri, "application/vnd.android.package-archive");
                        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                        activity.startActivity(install);
                        Toast.makeText(activity, "وافق على تثبيت محرك yt-dlp، ثم أعد مشاركة الرابط لتشغيله.", Toast.LENGTH_LONG).show();
                    } catch (Exception error) {
                        Toast.makeText(activity, "تعذر فتح مثبت الحزمة: " + error.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
            } catch (InterruptedException cancelledError) {
                if (apk.exists()) apk.delete();
                activity.runOnUiThread(() -> { if (progress.isShowing()) progress.dismiss(); });
            } catch (Exception error) {
                if (apk.exists()) apk.delete();
                activity.runOnUiThread(() -> {
                    if (progress.isShowing()) progress.dismiss();
                    if (!activity.isFinishing()) new AlertDialog.Builder(activity)
                            .setTitle("تعذر تنزيل المحرك")
                            .setMessage(error.getMessage() == null ? "تحقق من الإنترنت وحاول مرة أخرى." : error.getMessage())
                            .setPositiveButton("حسنًا", null).show();
                });
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double value = bytes / 1024.0;
        if (value < 1024) return String.format(java.util.Locale.US, "%.1f KB", value);
        return String.format(java.util.Locale.US, "%.1f MB", value / 1024.0);
    }
}
