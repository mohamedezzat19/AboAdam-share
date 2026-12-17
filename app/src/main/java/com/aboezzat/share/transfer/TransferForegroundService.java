package com.aboezzat.share.transfer;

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

import com.aboezzat.share.MainActivity;
import com.aboezzat.share.R;

/**
 * Keeps the encrypted LAN receiver alive while the user leaves the activity.
 * The foreground notification is persistent until the user explicitly stops receiving.
 */
public final class TransferForegroundService extends Service {
    public static final String ACTION_START = "com.aboezzat.share.transfer.START";
    public static final String ACTION_STOP = "com.aboezzat.share.transfer.STOP";
    public static final String ACTION_EVENT = "com.aboezzat.share.transfer.EVENT";
    public static final String EXTRA_TYPE = "type";
    private static final String CHANNEL_ID = "aboadam_transfer";
    private static final int NOTIFICATION_ID = 4812;
    private static final String PREFS = "transfer_service_state";

    private TransferLanServer server;

    public static void start(Context context) {
        Intent intent = new Intent(context, TransferForegroundService.class).setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
        else context.startService(intent);
    }

    public static void stop(Context context) {
        context.startService(new Intent(context, TransferForegroundService.class).setAction(ACTION_STOP));
    }

    @Override public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopReceiver();
            stopForeground(true);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (server != null && server.isRunning()) return START_NOT_STICKY;

        startForeground(NOTIFICATION_ID, buildNotification("جارٍ تجهيز الاستقبال الآمن"));
        server = new TransferLanServer(getApplicationContext(), new TransferLanServer.Listener() {
            @Override public void onStarted(String host, int port, String invitePayload) {
                SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
                prefs.edit().putBoolean("running", true).putString("host", host)
                        .putInt("port", port).putString("invite", invitePayload).apply();
                sendEvent("started", host, port, invitePayload, null, 0, 0, false);
                updateNotification("الاستقبال يعمل على " + host + ":" + port);
            }

            @Override public void onProgress(String path, long received, long total, boolean complete) {
                sendEvent("progress", null, 0, null, path, received, total, complete);
                updateNotification(complete ? "اكتمل استقبال " + path : "جارٍ استقبال " + path);
            }

            @Override public void onError(String message) {
                sendEvent("error", null, 0, null, message, 0, 0, false);
            }
        });
        try {
            server.start();
        } catch (Exception error) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().clear().apply();
            sendEvent("error", null, 0, null,
                    "تعذّر بدء الاستقبال: " + (error.getMessage() == null ? "تحقق من اتصال Wi-Fi" : error.getMessage()),
                    0, 0, false);
            stopReceiver();
            stopForeground(true);
            stopSelf(startId);
        }
        return START_NOT_STICKY;
    }

    private void sendEvent(String type, String host, int port, String invite,
                           String detail, long received, long total, boolean complete) {
        Intent event = new Intent(ACTION_EVENT).setPackage(getPackageName());
        event.putExtra(EXTRA_TYPE, type);
        if (host != null) event.putExtra("host", host);
        if (port > 0) event.putExtra("port", port);
        if (invite != null) event.putExtra("invite", invite);
        if (detail != null) event.putExtra("detail", detail);
        event.putExtra("received", received);
        event.putExtra("total", total);
        event.putExtra("complete", complete);
        sendBroadcast(event);
    }

    private Notification buildNotification(String text) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(this, 4812, open,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        return builder.setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("AboAdam Share")
                .setContentText(text)
                .setContentIntent(pending)
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }

    private void updateNotification(String text) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(text));
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "نقل الملفات", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("إشعار دائم أثناء استقبال الملفات عبر الشبكة المحلية");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private void stopReceiver() {
        if (server != null) {
            server.close();
            server = null;
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().clear().apply();
        sendEvent("stopped", null, 0, null, null, 0, 0, false);
    }

    @Override public void onDestroy() {
        stopReceiver();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
