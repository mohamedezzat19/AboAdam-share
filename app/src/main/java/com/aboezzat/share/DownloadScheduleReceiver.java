package com.aboezzat.share;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class DownloadScheduleReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            DownloadScheduler.rescheduleAll(context);
            return;
        }
        if (!DownloadScheduler.ACTION_SCHEDULED_DOWNLOAD.equals(intent.getAction())) return;
        String url = intent.getStringExtra(DownloadScheduler.EXTRA_URL);
        long id = intent.getLongExtra("schedule_id", -1L);
        if (url == null || !(url.startsWith("https://") || url.startsWith("http://"))) return;
        DownloadScheduler.fired(context, id);
        DownloadScheduler.showDueNotification(context, id, url);
    }
}
