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
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import java.nio.charset.StandardCharsets;

import com.aboezzat.share.HomeActivity;
import com.aboezzat.share.R;

/** Keeps the encrypted LAN receiver alive while the user leaves the activity. */
public final class TransferForegroundService extends Service {
    public static final String ACTION_START = "com.aboezzat.share.transfer.START";
    public static final String ACTION_STOP = "com.aboezzat.share.transfer.STOP";
    public static final String ACTION_EVENT = "com.aboezzat.share.transfer.EVENT";
    public static final String EXTRA_TYPE = "type";
    private static final String CHANNEL_ID = "aboadam_transfer";
    private static final int NOTIFICATION_ID = 4812;
    private static final String PREFS = "transfer_service_state";
    private TransferLanServer server;
    private final java.util.Set<String> activeReceiveFiles =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private NsdManager nsdManager;
    private NsdManager.RegistrationListener registrationListener;

    public static void start(Context context) {
        Intent intent = new Intent(context, TransferForegroundService.class).setAction(ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
        else context.startService(intent);
    }

    public static void stop(Context context) {
        context.startService(new Intent(context, TransferForegroundService.class).setAction(ACTION_STOP));
    }

    public static boolean isTransferActive(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean("transfer_active", false);
    }

    @Override public void onCreate() { super.onCreate(); createChannel(); }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            if (isTransferActive(this)) {
                updateNotification("جارٍ نقل الملفات • لا يمكن إيقاف بوابة الاستقبال الآن");
                return START_STICKY;
            }
            stopReceiver();
            stopForeground(true);
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        if (server != null && server.isRunning()) return START_NOT_STICKY;
        activeReceiveFiles.clear();
        // Invalidate any invite left by a process death before opening a fresh socket.
        // NFC HCE must never advertise an old host, port, or pairing secret.
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putBoolean("running", false)
                .putBoolean("transfer_active", false)
                .putString("host", "")
                .putInt("port", 0)
                .putString("invite", "")
                .remove("invite_created_at")
                .apply();
        startForeground(NOTIFICATION_ID, buildNotification("جارٍ تجهيز الاستقبال الآمن"));
        server = new TransferLanServer(getApplicationContext(), new TransferLanServer.Listener() {
            @Override public void onStarted(String host, int port, String invitePayload) {
                SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
                prefs.edit().putBoolean("running", true).putString("host", host)
                        .putInt("port", port).putString("invite", invitePayload)
                        .putLong("invite_created_at", System.currentTimeMillis()).apply();
                sendEvent("started", host, port, invitePayload, null, 0, 0, false);
                advertiseReceiver(host, port, invitePayload);
                updateNotification("الاستقبال جاهز • QR أو NFC • " + host + ":" + port);
            }
            @Override public void onProgress(String path, long received, long total, boolean complete) {
                if (total > 0) {
                    synchronized (activeReceiveFiles) {
                        if (complete) activeReceiveFiles.remove(path);
                        else activeReceiveFiles.add(path);
                        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                                .putBoolean("transfer_active", !activeReceiveFiles.isEmpty()).apply();
                    }
                }
                if (complete && total > 0) {
                    String publicUri = publishReceivedFile(path, total);
                    saveReceivedItem(path, total, publicUri);
                    saveHistory("استقبال", path + " • " + human(total));
                }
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
        return START_STICKY;
    }

    private String publishReceivedFile(String relativePath, long size) {
        java.io.File source = new java.io.File(getFilesDir(),
                "received-transfers/" + relativePath.replace("/", java.io.File.separator));
        if (!source.isFile()) return "";
        String name = source.getName();
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(
                android.webkit.MimeTypeMap.getFileExtensionFromUrl(name));
        if (mime == null) mime = "application/octet-stream";
        android.net.Uri collection;
        String relative;
        if (mime.startsWith("image/")) {
            collection = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            relative = android.os.Environment.DIRECTORY_PICTURES + "/AboAdam Share/";
        } else if (mime.startsWith("video/")) {
            collection = android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
            relative = android.os.Environment.DIRECTORY_MOVIES + "/AboAdam Share/";
        } else if (mime.startsWith("audio/")) {
            collection = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
            relative = android.os.Environment.DIRECTORY_MUSIC + "/AboAdam Share/";
        } else if (android.os.Build.VERSION.SDK_INT >= 29) {
            collection = android.provider.MediaStore.Downloads.getContentUri(
                    android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY);
            relative = android.os.Environment.DIRECTORY_DOWNLOADS + "/AboAdam Share/";
        } else {
            return "";
        }
        android.content.ContentValues values = new android.content.ContentValues();
        values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, relative);
            values.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1);
        }
        android.net.Uri target = null;
        try {
            target = getContentResolver().insert(collection, values);
            if (target == null) return "";
            try (java.io.InputStream in = new java.io.FileInputStream(source);
                 java.io.OutputStream out = getContentResolver().openOutputStream(target, "w")) {
                if (out == null) throw new java.io.IOException("Cannot open public media destination");
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                out.flush();
            }
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues ready = new android.content.ContentValues();
                ready.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0);
                getContentResolver().update(target, ready, null, null);
            }
            return target.toString();
        } catch (Exception failure) {
            if (target != null) try { getContentResolver().delete(target, null, null); }
            catch (Exception ignored) { }
            return "";
        }
    }

    private void saveReceivedItem(String path, long size, String publicUri) {
        try {
            org.json.JSONArray items = new org.json.JSONArray(
                    getSharedPreferences("received_items", MODE_PRIVATE).getString("items", "[]"));
            org.json.JSONObject item = new org.json.JSONObject();
            item.put("name", new java.io.File(path).getName());
            item.put("path", path);
            item.put("size", size);
            item.put("time", System.currentTimeMillis());
            item.put("uri", publicUri == null ? "" : publicUri);
            org.json.JSONArray updated = new org.json.JSONArray();
            updated.put(item);
            for (int i = 0; i < items.length() && i < 199; i++) updated.put(items.getJSONObject(i));
            getSharedPreferences("received_items", MODE_PRIVATE).edit().putString("items", updated.toString()).apply();
        } catch (Exception ignored) { }
    }

    private void saveHistory(String type, String details) {
        android.content.SharedPreferences prefs = getSharedPreferences("transfer_history", MODE_PRIVATE);
        org.json.JSONArray items;
        try { items = new org.json.JSONArray(prefs.getString("items", "[]")); }
        catch (Exception ignored) { items = new org.json.JSONArray(); }
        try {
            org.json.JSONObject entry = new org.json.JSONObject();
            entry.put("type", type);
            entry.put("details", details);
            entry.put("time", System.currentTimeMillis());
            org.json.JSONArray updated = new org.json.JSONArray();
            updated.put(entry);
            for (int i = 0; i < items.length() && i < 29; i++) updated.put(items.getJSONObject(i));
            prefs.edit().putString("items", updated.toString()).apply();
        } catch (Exception ignored) { }
    }

    private String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024));
        return String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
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
        Intent open = new Intent(this, HomeActivity.class);
        PendingIntent pending = PendingIntent.getActivity(this, 4812, open,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        return builder.setSmallIcon(R.mipmap.ic_launcher).setContentTitle("AboAdam Share")
                .setContentText(text).setContentIntent(pending).setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE).build();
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

    private void advertiseReceiver(String host, int port, String invite) {
        try {
            nsdManager = (NsdManager) getSystemService(NSD_SERVICE);
            if (nsdManager == null) return;
            NsdServiceInfo info = new NsdServiceInfo();
            info.setServiceName("AboAdam-" + android.os.Build.MODEL.replaceAll("[^A-Za-z0-9_-]", ""));
            info.setServiceType("_aboadamshare._tcp.");
            info.setPort(port);
            info.setAttribute("invite", invite);
            info.setAttribute("device", android.os.Build.MODEL);
            registrationListener = new NsdManager.RegistrationListener() {
                @Override public void onServiceRegistered(NsdServiceInfo serviceInfo) { }
                @Override public void onRegistrationFailed(NsdServiceInfo serviceInfo, int errorCode) { }
                @Override public void onServiceUnregistered(NsdServiceInfo serviceInfo) { }
                @Override public void onUnregistrationFailed(NsdServiceInfo serviceInfo, int errorCode) { }
            };
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registrationListener);
        } catch (Exception ignored) { }
    }

    private void stopAdvertising() {
        try {
            if (nsdManager != null && registrationListener != null)
                nsdManager.unregisterService(registrationListener);
        } catch (Exception ignored) { }
        registrationListener = null;
        nsdManager = null;
    }

    private void stopReceiver() {
        stopAdvertising();
        if (server != null) { server.close(); server = null; }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().clear().putBoolean("running", false)
                .putString("invite", "").apply();
        sendEvent("stopped", null, 0, null, null, 0, 0, false);
    }

    @Override public void onDestroy() { stopReceiver(); super.onDestroy(); }
    @Override public IBinder onBind(Intent intent) { return null; }
}
