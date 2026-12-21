package com.aboezzat.share;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Calendar;
import java.util.Locale;

/** Persistent, user-visible scheduled download reminders backed by AlarmManager. */
final class DownloadScheduler {
    static final String ACTION_SCHEDULED_DOWNLOAD = "com.aboezzat.share.action.SCHEDULED_DOWNLOAD";
    static final String EXTRA_URL = "scheduled_download_url";
    private static final String PREFS = "aboadam_download_schedule";
    private static final String KEY = "items";
    private static final String CHANNEL = "aboadam_scheduled_downloads";

    private DownloadScheduler() {}

    static boolean isValidScheduledUrl(String value) {
        if (value == null || value.length() > 8192) return false;
        try {
            android.net.Uri uri = android.net.Uri.parse(value.trim());
            String scheme = uri.getScheme();
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    static void show(Activity activity) {
        if (activity == null || activity.isFinishing()) return;
        if (Build.VERSION.SDK_INT >= 33
                && activity.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(
                    new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7403);
            Toast.makeText(activity,
                    "اسمح بإشعارات AboAdam Share حتى تظهر تنبيهات مواعيد التنزيل.",
                    Toast.LENGTH_LONG).show();
        }
        JSONArray items = read(activity);
        String[] labels = new String[items.length() + 1];
        labels[0] = "＋  إضافة موعد تنزيل";
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) { labels[i + 1] = "موعد غير معروف"; continue; }
            labels[i + 1] = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                    .format(item.optLong("at", 0L)) + "  •  " + item.optString("title", "رابط محفوظ");
        }
        new AlertDialog.Builder(activity).setTitle("جدولة التنزيلات")
                .setItems(labels, (dialog, which) -> {
                    if (which == 0) add(activity);
                    else if (which > 0) showItem(activity, items.optJSONObject(which - 1));
                })
                .setNegativeButton("إغلاق", null).show();
    }

    private static void showItem(Activity activity, JSONObject item) {
        if (item == null) return;
        String url = item.optString("url", "");
        long id = item.optLong("id", -1L);
        new AlertDialog.Builder(activity).setTitle("موعد التنزيل")
                .setMessage(DateFormat.getDateTimeInstance(DateFormat.FULL, DateFormat.SHORT)
                        .format(item.optLong("at", 0L)) + "\n\n" + item.optString("title", url)
                        + "\n\nعند حلول الموعد سيظهر إشعار؛ اضغط عليه لبدء استخراج الرابط.")
                .setPositiveButton("حذف الموعد", (d, w) -> cancel(activity, id))
                .setNegativeButton("إغلاق", null).show();
    }

    private static void add(Activity activity) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(28, 12, 28, 4);
        EditText url = new EditText(activity);
        url.setSingleLine(true);
        url.setTextColor(Color.WHITE);
        url.setHintTextColor(Color.LTGRAY);
        url.setHint("رابط الفيديو أو صفحة المنصة");
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        root.addView(url, new LinearLayout.LayoutParams(-1, 54));
        TextView note = new TextView(activity);
        note.setText("اختر الموعد، وسيبقى محفوظًا حتى بعد إغلاق التطبيق أو إعادة تشغيل الهاتف.");
        note.setTextColor(Color.LTGRAY);
        note.setTextSize(12);
        note.setPadding(0, 10, 0, 0);
        root.addView(note);
        final AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("موعد تنزيل جديد")
                .setView(root).setNegativeButton("إلغاء", null)
                .setPositiveButton("اختيار الموعد", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = url.getText().toString().trim();
            if (!isValidScheduledUrl(value)) {
                url.setError("أدخل رابطًا صحيحًا يبدأ بـ http أو https ويحتوي على مضيف صالح");
                return;
            }
            Calendar initial = Calendar.getInstance();
            initial.add(Calendar.MINUTE, 5);
            DatePickerDialog date = new DatePickerDialog(activity, (picker, year, month, day) -> {
                Calendar chosen = Calendar.getInstance();
                chosen.set(Calendar.YEAR, year);
                chosen.set(Calendar.MONTH, month);
                chosen.set(Calendar.DAY_OF_MONTH, day);
                TimePickerDialog time = new TimePickerDialog(activity, (tp, hour, minute) -> {
                    chosen.set(Calendar.HOUR_OF_DAY, hour);
                    chosen.set(Calendar.MINUTE, minute);
                    chosen.set(Calendar.SECOND, 0);
                    chosen.set(Calendar.MILLISECOND, 0);
                    if (chosen.getTimeInMillis() <= System.currentTimeMillis() + 30_000L) {
                        Toast.makeText(activity, "اختار موعدًا بعد الوقت الحالي", Toast.LENGTH_LONG).show();
                        return;
                    }
                    save(activity, value, chosen.getTimeInMillis());
                    dialog.dismiss();
                    Toast.makeText(activity, "تم حفظ موعد التنزيل", Toast.LENGTH_SHORT).show();
                }, initial.get(Calendar.HOUR_OF_DAY), initial.get(Calendar.MINUTE), true);
                time.show();
            }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH), initial.get(Calendar.DAY_OF_MONTH));
            date.getDatePicker().setMinDate(System.currentTimeMillis());
            date.show();
        }));
        dialog.show();
    }

    private static void save(Context context, String url, long at) {
        if (!isValidScheduledUrl(url) || at <= System.currentTimeMillis()) return;
        url = url.trim();
        long id = System.currentTimeMillis();
        JSONObject item = new JSONObject();
        try {
            item.put("id", id);
            item.put("url", url);
            item.put("title", android.net.Uri.parse(url).getHost() == null ? "رابط محفوظ" : android.net.Uri.parse(url).getHost());
            item.put("at", at);
        } catch (Exception ignored) { return; }
        JSONArray items = read(context);
        items.put(item);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, items.toString()).apply();
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms != null) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent(context, id, url));
    }

    private static void cancel(Context context, long id) {
        JSONArray old = read(context), next = new JSONArray();
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.optJSONObject(i);
            if (item == null) continue;
            if (item.optLong("id", -1L) == id) {
                AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
                if (alarms != null) alarms.cancel(alarmIntent(context, id, item.optString("url", "")));
            } else next.put(item);
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, next.toString()).apply();
        Toast.makeText(context, "تم حذف الموعد", Toast.LENGTH_SHORT).show();
    }

    private static PendingIntent alarmIntent(Context context, long id, String url) {
        Intent intent = new Intent(context, DownloadScheduleReceiver.class)
                .setAction(ACTION_SCHEDULED_DOWNLOAD).putExtra(EXTRA_URL, url).putExtra("schedule_id", id);
        return PendingIntent.getBroadcast(context, (int) (id ^ (id >>> 32)), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
    }

    static void rescheduleAll(Context context) {
        JSONArray items = read(context);
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarms == null) return;
        long now = System.currentTimeMillis();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            long at = item.optLong("at", -1L);
            long id = item.optLong("id", -1L);
            String url = item.optString("url", "");
            if (at > now && id > 0 && isValidScheduledUrl(url)) {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent(context, id, url));
            }
        }
    }

    static void fired(Context context, long id) {
        JSONArray old = read(context), next = new JSONArray();
        for (int i = 0; i < old.length(); i++) {
            JSONObject item = old.optJSONObject(i);
            if (item != null && item.optLong("id", -1L) != id) next.put(item);
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, next.toString()).apply();
    }

    private static JSONArray read(Context context) {
        try { return new JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]")); }
        catch (Exception ignored) { return new JSONArray(); }
    }

    static void showDueNotification(Context context, long id, String url) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, "مواعيد التنزيلات",
                    NotificationManager.IMPORTANCE_DEFAULT));
        }
        Intent open = new Intent(context, HomeActivity.class).setAction(ACTION_SCHEDULED_DOWNLOAD)
                .putExtra(EXTRA_URL, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(context, (int) (id ^ (id >>> 32)), open,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(context, CHANNEL) : new Notification.Builder(context);
        builder.setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("حان موعد التنزيل")
                .setContentText("اضغط لفتح AboAdam Share وبدء استخراج الرابط")
                .setAutoCancel(true).setContentIntent(content)
                .setStyle(new Notification.BigTextStyle().bigText(url));
        manager.notify((int) (id ^ (id >>> 32)), builder.build());
    }
}
