package com.spdev.mypetgolu;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/**
 * Small notification helper (v0.1.0.0 reorganisation): the plain
 * "Golu replied" notification that used to live inside the removed
 * ScheduleReceiver. Scheduled messages and their direct-reply
 * notifications are gone; this only tells the student a chat reply
 * arrived while the chat screen was not in front of them. Callers
 * decide that (they know whether they are resumed).
 */
public final class Notify {

    private static final String CHANNEL_MESSAGES = "golu_messages";
    private static final int NOTIFICATION_ID = 7250;

    private Notify() {
    }

    /** Posts (or replaces) the reply notification; tap opens Chats. */
    public static void showMessageNotification(Context c, String title, String text) {
        try {
            if (c == null || text == null || text.trim().isEmpty()) return;
            Context app = c.getApplicationContext();
            if (Build.VERSION.SDK_INT >= 33
                    && app.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                            != PackageManager.PERMISSION_GRANTED) {
                return;
            }
            NotificationManager nm = (NotificationManager)
                    app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_MESSAGES, "Golu messages",
                        NotificationManager.IMPORTANCE_DEFAULT);
                channel.setDescription("Replies from Golu");
                nm.createNotificationChannel(channel);
            }
            Intent open = new Intent(app, ChatListActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent contentIntent = PendingIntent.getActivity(
                    app, NOTIFICATION_ID, open, flags);

            Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= 26) {
                builder = new Notification.Builder(app, CHANNEL_MESSAGES);
            } else {
                builder = new Notification.Builder(app);
            }
            builder.setContentTitle(title == null || title.trim().isEmpty()
                            ? Prefs.getBuddyName(app) : title.trim())
                    .setContentText(text.trim())
                    .setStyle(new Notification.BigTextStyle().bigText(text.trim()))
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true);
            nm.notify(NOTIFICATION_ID, builder.build());
        } catch (Exception ignored) {
        }
    }
}
