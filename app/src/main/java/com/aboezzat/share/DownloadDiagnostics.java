package com.aboezzat.share;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.UUID;
import java.util.Locale;

final class DownloadDiagnostics {
    private static final String PREFS = "AboEzzatSharePrefs";
    private static final String LATEST = "latest_download_diagnostic";
    private static final String HISTORY = "download_diagnostic_history";
    private static final String EXTRACTION_SOURCE = "active_extraction_source";
    private static final String EXTRACTION_RESOLVED_SOURCE = "active_extraction_resolved_source";
    private static final String EXTRACTION_ATTEMPTS = "active_extraction_attempts";
    private static final int MAX_REPORT_HISTORY = 3;
    private static final long REPORT_MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L;
    private DownloadDiagnostics() {}

    private static boolean isRecentReport(String report, long now) {
        if (report == null || report.isEmpty()) return false;
        try {
            for (String line : report.split("\\n")) {
                if (!line.startsWith("time: ")) continue;
                Date date = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US)
                        .parse(line.substring(6).trim());
                return date != null && date.getTime() <= now + 60L * 60L * 1000L
                        && now - date.getTime() <= REPORT_MAX_AGE_MS;
            }
        } catch (Exception ignored) { }
        return false;
    }

    private static void pruneStoredReports(Context context) {
        if (context == null) return;
        try {
            android.content.SharedPreferences prefs =
                    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            long now = System.currentTimeMillis();
            JSONArray old = new JSONArray(prefs.getString(HISTORY, "[]"));
            JSONArray kept = new JSONArray();
            for (int i = 0; i < old.length() && kept.length() < MAX_REPORT_HISTORY; i++) {
                String report = old.optString(i, "");
                if (isRecentReport(report, now)) kept.put(report);
            }
            String latest = prefs.getString(LATEST, "");
            if (!isRecentReport(latest, now)) prefs.edit().remove(LATEST).apply();
            prefs.edit().putString(HISTORY, kept.toString()).apply();
        } catch (Exception ignored) { }
    }

    static void beginExtraction(Context context, String pageUrl) {
        if (context == null) return;
        try {
            pruneStoredReports(context);
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(EXTRACTION_SOURCE, pageUrl == null ? "" : pageUrl)
                    .putString(EXTRACTION_RESOLVED_SOURCE, pageUrl == null ? "" : pageUrl)
                    .putString(EXTRACTION_ATTEMPTS, "[]").commit();
            recordExtraction(context, pageUrl, "بدأت جلسة استخراج جديدة.");
        } catch (Exception error) {
            android.util.Log.w("AboAdamDiagnostics", "Could not start extraction log", error);
        }
    }

    static void setResolvedExtractionUrl(Context context, String originalUrl, String resolvedUrl) {
        if (context == null || resolvedUrl == null || resolvedUrl.trim().isEmpty()) return;
        try {
            android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String active = prefs.getString(EXTRACTION_SOURCE, "");
            if (active.equals(originalUrl)) {
                prefs.edit().putString(EXTRACTION_RESOLVED_SOURCE, resolvedUrl).commit();
            }
        } catch (Exception ignored) { }
    }

    static void record(Context context, JSONObject item, String phase, String reason) {
        if (context == null) return;
        try {
            JSONObject report = new JSONObject();
            report.put("time", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date()));
            report.put("report_id", UUID.randomUUID().toString());
            report.put("app", "AboAdam Share");
            report.put("package", context.getPackageName());
            report.put("version", version(context));
            try {
                PackageInfo installed = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
                report.put("installed_version_name", installed.versionName);
                report.put("installed_version_code", Build.VERSION.SDK_INT >= 28
                        ? installed.getLongVersionCode() : installed.versionCode);
                report.put("first_install_time", installed.firstInstallTime);
                report.put("last_update_time", installed.lastUpdateTime);
            } catch (Exception versionError) {
                report.put("version_lookup_error", versionError.toString());
            }
            report.put("device", Build.MANUFACTURER + " " + Build.MODEL);
            report.put("android", Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
            report.put("phase", phase == null ? "تنزيل الوسائط" : phase);
            report.put("reason", reason == null ? "سبب غير محدد" : reason);
            report.put("title", item == null ? "" : item.optString("title", ""));
            report.put("type", item == null ? "" : item.optString("type", ""));
            report.put("operation", item == null ? "" : item.optString("operation", "direct-download"));
            report.put("source_url", item == null ? "" : item.optString("source_url", item.optString("url", "")));
            report.put("media_url", item == null ? "" : item.optString("url", ""));
            report.put("referer", item == null ? "" : item.optString("referer", ""));
            report.put("file", item == null ? "" : item.optString("file", ""));
            report.put("received_bytes", item == null ? 0 : item.optLong("bytes", 0));
            report.put("total_bytes", item == null ? -1 : item.optLong("total", -1));
            report.put("network", network(context));
            // Record only whether a YouTube cookie file is available; never expose cookie values.
            try {
                java.io.File cookieFile = new java.io.File(context.getFilesDir(), "yt-dlp/cookies.txt");
                report.put("youtube_cookies_configured", cookieFile.isFile() && cookieFile.length() > 0);
                report.put("youtube_cookies_enabled", context.getSharedPreferences(
                        "extractor_preferences", Context.MODE_PRIVATE)
                        .getBoolean("yt_dlp_cookies_enabled", false));
            } catch (Exception ignored) { }
            report.put("diagnosis", diagnose(reason));
            report.put("suggested_solution", suggestSolution(reason));
            if ("page-extraction".equals(report.optString("operation", ""))) {
                android.content.SharedPreferences extractionPrefs =
                        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                String source = report.optString("source_url", "");
                String activeSource = extractionPrefs.getString(EXTRACTION_SOURCE, "");
                String resolvedSource = extractionPrefs.getString(EXTRACTION_RESOLVED_SOURCE, activeSource);
                if (!source.isEmpty() && (source.equals(activeSource) || source.equals(resolvedSource))) {
                    try {
                        JSONArray attempts = new JSONArray(extractionPrefs.getString(EXTRACTION_ATTEMPTS, "[]"));
                        report.put("attempts_count", attempts.length());
                        report.put("attempts_detail", attempts);
                    } catch (Exception ignored) { }
                }
            }
            report.put("thread", Thread.currentThread().getName());
            report.put("app_data_dir", context.getApplicationInfo().dataDir);
            report.put("locale", Locale.getDefault().toLanguageTag());
            report.put("timezone", java.util.TimeZone.getDefault().getID());
            String text = format(report);
            android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            // Commit the latest report before any caller reads it; apply() could leave
            // the previous build's report visible for a short time.
            boolean saved = prefs.edit().putString(LATEST, text).commit();
            if (!saved) android.util.Log.e("AboAdamDiagnostics", "Failed to commit latest diagnostic report");
            JSONArray old;
            try { old = new JSONArray(prefs.getString(HISTORY, "[]")); } catch (Exception e) { old = new JSONArray(); }
            JSONArray next = new JSONArray();
            long now = System.currentTimeMillis();
            next.put(text);
            for (int i = 0; i < old.length() && next.length() < MAX_REPORT_HISTORY; i++) {
                String previous = old.optString(i, "");
                if (isRecentReport(previous, now)) next.put(previous);
            }
            prefs.edit().putString(HISTORY, next.toString()).apply();
        } catch (Exception error) {
            android.util.Log.e("AboAdamDiagnostics", "Could not create diagnostic report", error);
        }
    }

    static void recordDownloadFailure(Context context, JSONObject item, String reason) {
        record(context, item, "تنزيل ملف الوسائط", reason == null ? "فشل التنزيل لسبب غير محدد" : reason);
    }

    static void recordExtraction(Context context, String pageUrl, String reason) {
        if (context == null) return;
        try {
            android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String source = pageUrl == null ? "" : pageUrl;
            String activeSource = prefs.getString(EXTRACTION_SOURCE, "");
            String resolvedSource = prefs.getString(EXTRACTION_RESOLVED_SOURCE, activeSource);
            if (!source.isEmpty() && (source.equals(activeSource) || source.equals(resolvedSource))) {
                JSONArray attempts;
                try { attempts = new JSONArray(prefs.getString(EXTRACTION_ATTEMPTS, "[]")); }
                catch (Exception ignored) { attempts = new JSONArray(); }
                JSONObject event = new JSONObject();
                event.put("time", new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date()));
                event.put("detail", reason == null ? "سبب غير محدد" : reason);
                attempts.put(event);
                JSONArray bounded = new JSONArray();
                int start = Math.max(0, attempts.length() - 30);
                for (int i = start; i < attempts.length(); i++) bounded.put(attempts.get(i));
                prefs.edit().putString(EXTRACTION_ATTEMPTS, bounded.toString()).commit();
            }
            JSONObject item = new JSONObject();
            item.put("source_url", source);
            item.put("url", "");
            item.put("type", "video");
            item.put("operation", "page-extraction");
            record(context, item, "استخراج رابط الفيديو من الصفحة", reason);
        } catch (Exception error) {
            android.util.Log.w("AboAdamDiagnostics", "Could not append extraction attempt", error);
        }
    }

    static void showLatest(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        pruneStoredReports(activity);
        android.content.SharedPreferences prefs =
                activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String report = prefs.getString(LATEST, "");
        if (report.isEmpty()) return;

        String installedVersion = version(activity);
        String recordedVersion = "";
        String sourceUrl = "";
        String oldReason = "";
        for (String line : report.split("\\n")) {
            if (line.startsWith("version: ")) recordedVersion = line.substring(9).trim();
            else if (line.startsWith("source_url: ")) sourceUrl = line.substring(12).trim();
            else if (line.startsWith("reason: ")) oldReason = line.substring(8).trim();
        }
        if (!installedVersion.equals(recordedVersion)) {
            // Rebuild the report against the currently installed package instead
            // of allowing a previous build's cached report to be copied.
            recordExtraction(activity, sourceUrl,
                    "تم اكتشاف تقرير محفوظ من نسخة مختلفة (" + recordedVersion
                            + "). تفاصيل المحاولة السابقة: " + oldReason
                            + ". يلزم إعادة المحاولة بعد تحديث التطبيق.");
            report = prefs.getString(LATEST, "");
        }
        final String currentReport = report;
        new AlertDialog.Builder(activity)
                .setTitle("تقرير فشل التنزيل")
                .setMessage("تم تجهيز تقرير من النسخة المثبتة حاليًا، ويشمل بيانات التطبيق والجهاز والشبكة ومرحلة الفشل.")
                .setPositiveButton("نسخ التقرير", (d, w) -> copy(activity, currentReport))
                .setNeutralButton("مشاركة التقرير", (d, w) -> share(activity, currentReport))
                .setNegativeButton("إغلاق", null).show();
    }

    static void showExtractionFailure(Activity activity, String url, String reason) {
        recordExtraction(activity, url, reason);
        String report = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LATEST, "");
        new AlertDialog.Builder(activity).setTitle("تعذر استخراج الفيديو")
                .setMessage((reason == null ? "فشل استخراج رابط الوسائط." : reason)
                        + "\nتم حفظ تقرير تشخيص كامل.")
                .setPositiveButton("نسخ التقرير", (d, w) -> copy(activity, report))
                .setNeutralButton("مشاركة التقرير", (d, w) -> share(activity, report))
                .setNegativeButton("إغلاق", null).show();
    }

    private static void copy(Context context, String report) {
        ClipboardManager manager = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager != null) manager.setPrimaryClip(ClipData.newPlainText("AboAdam Share diagnostic", report));
        Toast.makeText(context, "تم نسخ تقرير التشخيص", Toast.LENGTH_SHORT).show();
    }

    private static void share(Context context, String report) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, "AboAdam Share • Download diagnostic");
        intent.putExtra(Intent.EXTRA_TEXT, report);
        context.startActivity(Intent.createChooser(intent, "مشاركة تقرير التشخيص"));
    }

    private static String version(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionName + " (" + (Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode) + ")";
        } catch (Exception e) { return "unknown"; }
    }

    private static String network(Context context) {
        try {
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network active = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities caps = active == null || cm == null ? null : cm.getNetworkCapabilities(active);
            if (caps == null) return "غير متصل أو غير معروف";
            StringBuilder value = new StringBuilder();
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) value.append("Wi-Fi ");
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) value.append("Mobile ");
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) value.append("Ethernet ");
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) value.append("VPN ");
            value.append("internet=").append(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET));
            return value.toString();
        } catch (Exception e) { return "غير متاح: " + e.getClass().getSimpleName(); }
    }

    private static boolean isYouTubeLoginRequired(String value) {
        return value.contains("login_required")
                || value.contains("sign in to confirm")
                || value.contains("sign-in confirm not bot")
                || value.contains("not a bot")
                || value.contains("temporarily blocked anonymous watch access");
    }

    private static String diagnose(String reason) {
        String value = reason == null ? "" : reason.toLowerCase(Locale.ROOT);
        if (isYouTubeLoginRequired(value)) return "YouTube رفض الاستخراج المجهول من عنوان الشبكة الحالي وطلب إثبات تسجيل الدخول (LOGIN_REQUIRED / SignInConfirmNotBotException). هذا حظر وصول من YouTube وليس رابط فيديو تالفًا.";
        if (value.contains("http 401") || value.contains("http 403")) return "رفض المصدر الطلب؛ قد يكون الرابط منتهي الصلاحية أو يحتاج جلسة/صلاحية مشاهدة.";
        if (value.contains("http 404")) return "المصدر لم يجد الملف؛ أعد استخراج رابط جديد من صفحة الفيديو.";
        if (value.contains("http 429")) return "المصدر فرض حدًا مؤقتًا للطلبات؛ انتظر ثم أعد المحاولة.";
        if (value.contains("timeout")) return "انتهت مهلة الاتصال؛ افحص الشبكة أو جرّب رابطًا جديدًا.";
        if (value.contains("https or dtls protocol not found") || value.contains("protocol not found") || value.contains("tls") && value.contains("ffmpeg")) return "نسخة FFmpeg لا تحتوي دعم HTTPS/TLS؛ هذا نقص في بناء المكتبة وليس خطأ شهادة الهاتف أو شبكة المستخدم. يلزم بناء FFmpeg مع GnuTLS أو OpenSSL ثم إعادة المحاولة.";
        if (value.contains("ssl") || value.contains("certificate")) return "فشل اتصال TLS/الشهادة؛ تحقق من وقت الجهاز والشبكة.";
        if (value.contains("ffmpeg") || value.contains("mux") || value.contains("دمج")) return "فشل فك/دمج مسارات الوسائط؛ راجع تفاصيل FFmpeg والرابط المتكيف.";
        if (value.contains("فارغ") || value.contains("صفر بايت")) return "استجابة المصدر فارغة أو ليست ملف وسائط مباشرًا.";
        return "السبب يحتاج مراجعة تفاصيل الخطأ ومرحلة التنفيذ؛ التقرير يحتوي بيانات المحاولة لتحديد الإصلاح.";
    }

    private static String suggestSolution(String reason) {
        String value = reason == null ? "" : reason.toLowerCase(Locale.ROOT);
        if (isYouTubeLoginRequired(value))
            return "افتح إعدادات الاستخراج ← ملفات Cookies لتسجيل الدخول، واستورد ملف cookies.txt بصيغة Netscape من جلسة حسابك التي تستطيع مشاهدة الفيديو بها، ثم أعد المحاولة. لا تشارك ملف Cookies مع أي شخص؛ فهو يحتوي بيانات جلسة حساسة. إذا لم يتوفر ملف موثوق، جرّب لاحقًا أو شبكة أخرى بدل تكرار الطلبات.";
        if (value.contains("http 401") || value.contains("http 403"))
            return "تأكد أن الفيديو متاح للمشاهدة من نفس الحساب أو كرابط عام، ثم أعد مشاركة رابط الصفحة الأصلي لتحديث الجلسة والرابط المؤقت.";
        if (value.contains("http 404"))
            return "انسخ رابط المنشور من جديد؛ غالبًا الرابط المباشر انتهت صلاحيته أو تغيّر معرّف الوسائط.";
        if (value.contains("http 429"))
            return "أوقف المحاولات المتكررة مؤقتًا وانتظر قليلًا، ثم أعد المحاولة بمحرك آخر.";
        if (value.contains("timeout") || value.contains("انتهت مهلة"))
            return "تحقق من استقرار الإنترنت، ثم أعد المحاولة. إذا تكرر الفشل جرّب محركًا آخر أو رابطًا أقصر للمنشور.";
        if (value.contains("https or dtls protocol not found") || value.contains("protocol not found") || value.contains("tls") && value.contains("ffmpeg"))
            return "يلزم استبدال مكتبة FFmpeg ببناء يدعم HTTPS/TLS عبر GnuTLS أو OpenSSL؛ لا يمكن إصلاح هذا من إعدادات الهاتف.";
        if (value.contains("newpipe"))
            return "جرّب WebView Android ثم WebView Windows أو FastMediaExtractor؛ وإذا استمر الفشل يلزم تحديث دعم المنصة داخل NewPipe.";
        if (value.contains("webview"))
            return "افتح صفحة المنشور في المتصفح وتأكد أنها تعرض الفيديو؛ ثم جرّب User-Agent الآخر وتأكد من صلاحية جلسة الدخول إن كان المحتوى خاصًا.";
        if (value.contains("fastmedia") || value.contains("fast media"))
            return "قد تكون المنصة غيّرت بنية الصفحة أو واجهة استخراجها؛ أعد المحاولة بمحرك WebView، ثم حدّث محلل المنصة عند تكرار الخطأ.";
        if (value.contains("ليس ملف") || value.contains("غير صالح") || value.contains("playable"))
            return "تم رفض الرابط لأنه لم يجتز فحص الوسائط؛ أعد التقاط الرابط من صفحة الفيديو وتحقق من نوع الاستجابة ورؤوس Referer/Cookie.";
        if (value.contains("فشل") || value.contains("error") || value.contains("exception"))
            return "استخدم المحرك التالي في الترتيب، واحتفظ بهذا التقرير؛ تفاصيل الخطأ واسم المحرك والرابط تساعد في إصلاح المحلل المسؤول.";
        return "أعد المحاولة بمحرك آخر. إذا تكرر الفشل، أرسل التقرير كاملًا لتحديد سبب المحرك وإصلاحه.";
    }

    private static String format(JSONObject r) {
        String[] keys = {"time","report_id","app","package","version",
                "installed_version_name","installed_version_code",
                "first_install_time","last_update_time","device","android","phase","reason","diagnosis",
                "title","type","operation","source_url","media_url","referer","file","received_bytes",
                "total_bytes","network","youtube_cookies_configured","youtube_cookies_enabled","diagnosis","suggested_solution","attempts_count","attempts_detail","thread","app_data_dir","locale","timezone","version_lookup_error"};
        StringBuilder out = new StringBuilder("AboAdam Share • Download Diagnostic\n");
        for (String key : keys) out.append(key).append(": ").append(r.optString(key, "")).append('\n');
        return out.toString();
    }
}
