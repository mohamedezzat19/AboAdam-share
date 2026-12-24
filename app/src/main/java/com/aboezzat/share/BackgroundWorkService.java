package com.aboezzat.share;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;

import java.util.HashSet;
import java.util.Set;

/** Keeps downloads and update transfers alive when the UI is backgrounded. */
public final class BackgroundWorkService extends Service {
    private static final String CHANNEL = "aboadam_background_work";
    private static final int NOTIFICATION_ID = 4813;
    private static final String PREFS = "aboadam_background_work";
    private static final String KEY_IDS = "active_ids";
    private static final String ACTION_START = "com.aboezzat.share.work.START";
    private static final String ACTION_UPDATE = "com.aboezzat.share.work.UPDATE";
    private static final String ACTION_FINISH = "com.aboezzat.share.work.FINISH";
    private static final String EXTRA_ID = "work_id";
    private static final String EXTRA_TITLE = "work_title";
    private static final String EXTRA_DETAIL = "work_detail";
    private static final String EXTRA_PROGRESS = "work_progress";
    private static final String EXTRA_INDETERMINATE = "work_indeterminate";

    public static void start(Context context, String id, String title) {
        Intent intent = new Intent(context, BackgroundWorkService.class).setAction(ACTION_START)
                .putExtra(EXTRA_ID, id).putExtra(EXTRA_TITLE, title);
        launch(context, intent);
    }

    public static void update(Context context, String id, String detail) {
        Set<String> active = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_IDS, new HashSet<>());
        if (active == null || !active.contains(id)) return;
        Intent intent = new Intent(context, BackgroundWorkService.class).setAction(ACTION_UPDATE)
                .putExtra(EXTRA_ID, id).putExtra(EXTRA_DETAIL, detail);
        launch(context, intent);
    }

    public static void updateProgress(Context context, String id, String detail,
                                       int progress, boolean indeterminate) {
        Set<String> active = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getStringSet(KEY_IDS, new HashSet<>());
        if (active == null || !active.contains(id)) return;
        Intent intent = new Intent(context, BackgroundWorkService.class).setAction(ACTION_UPDATE)
                .putExtra(EXTRA_ID, id).putExtra(EXTRA_DETAIL, detail)
                .putExtra(EXTRA_PROGRESS, Math.max(0, Math.min(100, progress)))
                .putExtra(EXTRA_INDETERMINATE, indeterminate);
        launch(context, intent);
    }

    public static void finish(Context context, String id) {
        Intent intent = new Intent(context, BackgroundWorkService.class).setAction(ACTION_FINISH)
                .putExtra(EXTRA_ID, id);
        launch(context, intent);
    }

    private static void launch(Context context, Intent intent) {
        Context app = context.getApplicationContext();
        try {
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(intent);
            else app.startService(intent);
        } catch (RuntimeException error) {
            android.util.Log.e("AboAdamWork", "Unable to start background work service", error);
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL,
                    "التنزيلات والعمليات بالخلفية", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("حالة تنزيل الملفات وتحديث التطبيق ونقل البيانات");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        String id = intent == null ? "" : intent.getStringExtra(EXTRA_ID);
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        Set<String> ids = new HashSet<>(prefs.getStringSet(KEY_IDS, new HashSet<>()));
        if (ACTION_START.equals(action)) {
            if (id != null && !id.isEmpty()) ids.add(id);
            prefs.edit().putStringSet(KEY_IDS, ids).apply();
            String title = intent.getStringExtra(EXTRA_TITLE) == null
                    ? "AboAdam Share يعمل بالخلفية" : intent.getStringExtra(EXTRA_TITLE);
            boolean update = id != null && id.startsWith("update:");
            startForeground(NOTIFICATION_ID, notification(
                    update ? "أبو آدم Share" : title,
                    update ? "جارٍ تجهيز التحديث..." : "العملية مستمرة حتى عند تصغير التطبيق",
                    update ? 0 : -1, update));
        } else if (ACTION_FINISH.equals(action)) {
            if (id != null) ids.remove(id);
            prefs.edit().putStringSet(KEY_IDS, ids).apply();
            if (ids.isEmpty()) {
                // Also satisfy startForegroundService when a completion arrives
                // after Android has reclaimed the service process.
                startForeground(NOTIFICATION_ID, notification("AboAdam Share", "اكتملت العملية"));
                stopForeground(true);
                stopSelf(startId);
            } else {
                startForeground(NOTIFICATION_ID, notification("AboAdam Share",
                        ids.size() + " عملية ما زالت تعمل بالخلفية"));
            }
        } else if (ACTION_UPDATE.equals(action)) {
            String detail = intent.getStringExtra(EXTRA_DETAIL);
            boolean update = id != null && id.startsWith("update:");
            boolean hasProgress = intent.hasExtra(EXTRA_PROGRESS);
            int progress = hasProgress ? intent.getIntExtra(EXTRA_PROGRESS, 0) : -1;
            boolean indeterminate = intent.getBooleanExtra(EXTRA_INDETERMINATE, false);
            if (!ids.isEmpty()) startForeground(NOTIFICATION_ID,
                    notification(update ? "أبو آدم Share" : "AboAdam Share يعمل بالخلفية",
                            detail == null ? ids.size() + " عملية نشطة" : detail,
                            progress, indeterminate));
        }
        return START_STICKY;
    }

    private Notification notification(String title, String detail) {
        return notification(title, detail, -1, false);
    }

    private Notification notification(String title, String detail,
                                      int progress, boolean indeterminate) {
        Intent open = new Intent(this, HomeActivity.class);
        PendingIntent pending = PendingIntent.getActivity(this, 4813, open,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23
                        ? PendingIntent.FLAG_IMMUTABLE : 0));
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        builder.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title).setContentText(detail)
                .setStyle(new Notification.BigTextStyle().bigText(detail))
                .setContentIntent(pending).setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_PROGRESS);
        if (progress >= 0) builder.setProgress(100, progress, indeterminate);
        return builder.build();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
