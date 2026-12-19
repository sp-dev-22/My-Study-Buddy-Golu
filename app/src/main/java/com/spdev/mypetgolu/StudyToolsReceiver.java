package com.spdev.mypetgolu;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import org.json.JSONObject;

import java.util.List;

/**
 * Batch 5 alarm receiver: Study Manager alert/deadline, Study Popups
 * (chained tick -> notification with Show -> answer + True/False),
 * Checklist reminder (Done / Snooze 10m / Snooze 1h, repeat re-arms),
 * and Focus end. Popups are notifications, not overlays - Golu does
 * not ask for SYSTEM_ALERT_WINDOW (same as SP Launcher).
 */
public class StudyToolsReceiver extends BroadcastReceiver {

    public static final String ACTION_STUDY =
            "com.spdev.mypetgolu.ACTION_STUDY_ALARM";
    public static final String ACTION_POPUP_TICK =
            "com.spdev.mypetgolu.ACTION_POPUP_TICK";
    public static final String ACTION_POPUP_SHOW =
            "com.spdev.mypetgolu.ACTION_POPUP_SHOW";
    public static final String ACTION_POPUP_GRADE =
            "com.spdev.mypetgolu.ACTION_POPUP_GRADE";
    public static final String ACTION_CHECKLIST =
            "com.spdev.mypetgolu.ACTION_CHECKLIST_REMINDER";
    public static final String ACTION_CHECKLIST_DONE =
            "com.spdev.mypetgolu.ACTION_CHECKLIST_DONE";
    public static final String ACTION_CHECKLIST_SNOOZE =
            "com.spdev.mypetgolu.ACTION_CHECKLIST_SNOOZE";
    public static final String ACTION_FOCUS_END =
            "com.spdev.mypetgolu.ACTION_FOCUS_END";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        try {
            if (ACTION_STUDY.equals(action)) onStudy(context, intent);
            else if (ACTION_POPUP_TICK.equals(action)) onPopupTick(context);
            else if (ACTION_POPUP_SHOW.equals(action)) onPopupShow(context, intent);
            else if (ACTION_POPUP_GRADE.equals(action)) onPopupGrade(context, intent);
            else if (ACTION_CHECKLIST.equals(action)) onChecklist(context, intent);
            else if (ACTION_CHECKLIST_DONE.equals(action)) onChecklistDone(context, intent);
            else if (ACTION_CHECKLIST_SNOOZE.equals(action)) onChecklistSnooze(context, intent);
            else if (ACTION_FOCUS_END.equals(action)) onFocusEnd(context);
        } catch (Exception ignored) {
        }
    }

    private static String lastSegment(Intent intent) {
        Uri data = intent.getData();
        if (data == null) return "";
        String seg = data.getLastPathSegment();
        return seg == null ? "" : seg;
    }

    private static String segment(Intent intent, int index) {
        Uri data = intent.getData();
        if (data == null || data.getPathSegments().size() <= index) return "";
        return data.getPathSegments().get(index);
    }

    // ------------------------------------------------------------ study manager

    private void onStudy(Context c, Intent intent) {
        String kind = segment(intent, 0);
        String id = lastSegment(intent);
        String name = null;
        boolean completed = false;
        for (JSONObject course : StudyTools.courses(c)) {
            for (JSONObject subject : StudyTools.toList(
                    StudyTools.arr(course, "subjects"))) {
                for (JSONObject topic : StudyTools.toList(
                        StudyTools.arr(subject, "topics"))) {
                    if (id.equals(StudyTools.str(topic, "id"))) {
                        name = StudyTools.str(topic, "name");
                        completed = StudyTools.topicAllCompleted(topic);
                    }
                    for (JSONObject clazz : StudyTools.toList(
                            StudyTools.arr(topic, "classes"))) {
                        if (id.equals(StudyTools.str(clazz, "id"))) {
                            name = StudyTools.str(clazz, "name");
                            completed = clazz.optBoolean("isCompleted", false);
                        }
                    }
                }
            }
        }
        if (name == null) return;
        boolean deadline = "deadline".equals(kind);
        if (deadline && completed) return; // deadline suppressed when done
        Notification.Builder b = StudyTools.builder(c, StudyTools.CH_STUDY,
                "Study Manager", NotificationManager.IMPORTANCE_HIGH);
        b.setContentTitle(deadline ? "Deadline missed: " + name
                        : "Study reminder: " + name)
                .setContentText(deadline
                        ? "This study task passed its deadline."
                        : "Time to study this.")
                .setContentIntent(StudyTools.openPi(c,
                        StudyTools.notifId(StudyTools.RC_STUDY, id),
                        StudyManagerActivity.class))
                .setAutoCancel(true);
        StudyTools.notify(c, StudyTools.notifId(StudyTools.RC_STUDY, id),
                b.build());
    }

    // ------------------------------------------------------------ study popups

    private void onPopupTick(Context c) {
        // Chain the next tick first, then deliver one card.
        StudyTools.schedulePopups(c);
        JSONObject card = StudyTools.firstDueCard(c);
        if (card == null) return;
        String deck = StudyTools.str(card, "deck");
        Notification.Builder b = StudyTools.builder(c, StudyTools.CH_POPUPS,
                "Study Popups", NotificationManager.IMPORTANCE_HIGH);
        b.setContentTitle(deck.isEmpty() ? "Study Popup" : deck)
                .setContentText(StudyTools.str(card, "front"))
                .setStyle(new Notification.BigTextStyle()
                        .bigText(StudyTools.str(card, "front")))
                .setContentIntent(StudyTools.openPi(c, StudyTools.NOTIF_POPUP,
                        StudyPopupsActivity.class))
                .setAutoCancel(false);
        Intent show = new Intent(c, StudyToolsReceiver.class);
        show.setAction(ACTION_POPUP_SHOW);
        show.setData(Uri.parse("golu://popup/show/"
                + StudyTools.str(card, "id")));
        PendingIntent showPi = PendingIntent.getBroadcast(c, 7502, show,
                StudyTools.piFlags());
        b.addAction(android.R.drawable.ic_menu_view, "Show", showPi);
        StudyTools.notify(c, StudyTools.NOTIF_POPUP, b.build());
    }

    private void onPopupShow(Context c, Intent intent) {
        String id = lastSegment(intent);
        JSONObject card = StudyTools.findById(StudyTools.cards(c), id);
        if (card == null) {
            StudyTools.cancelNotification(c, StudyTools.NOTIF_POPUP);
            return;
        }
        String deck = StudyTools.str(card, "deck");
        Notification.Builder b = StudyTools.builder(c, StudyTools.CH_POPUPS,
                "Study Popups", NotificationManager.IMPORTANCE_HIGH);
        String body = StudyTools.str(card, "front") + "\n\nAnswer: "
                + StudyTools.str(card, "back");
        b.setContentTitle(deck.isEmpty() ? "Study Popup" : deck)
                .setContentText(StudyTools.str(card, "back"))
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(StudyTools.openPi(c, StudyTools.NOTIF_POPUP,
                        StudyPopupsActivity.class))
                .setAutoCancel(false);
        b.addAction(android.R.drawable.checkbox_on_background, "True",
                gradePi(c, id, true, 7503));
        b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "False",
                gradePi(c, id, false, 7504));
        StudyTools.notify(c, StudyTools.NOTIF_POPUP, b.build());
    }

    private PendingIntent gradePi(Context c, String id, boolean correct,
                                  int requestCode) {
        Intent i = new Intent(c, StudyToolsReceiver.class);
        i.setAction(ACTION_POPUP_GRADE);
        i.setData(Uri.parse("golu://popup/grade/" + (correct ? "1" : "0")
                + "/" + id));
        return PendingIntent.getBroadcast(c, requestCode, i,
                StudyTools.piFlags());
    }

    private void onPopupGrade(Context c, Intent intent) {
        boolean correct = "1".equals(segment(intent, 1));
        String id = lastSegment(intent);
        List<JSONObject> cards = StudyTools.cards(c);
        JSONObject card = StudyTools.findById(cards, id);
        if (card != null) {
            StudyTools.gradeCard(card, correct);
            StudyTools.save(c, StudyTools.T_CARDS, cards);
        }
        StudyTools.cancelNotification(c, StudyTools.NOTIF_POPUP);
    }

    // ------------------------------------------------------------ checklist

    private void onChecklist(Context c, Intent intent) {
        String id = lastSegment(intent);
        List<JSONObject> tasks = StudyTools.tasks(c);
        JSONObject task = StudyTools.findById(tasks, id);
        if (task == null || task.optBoolean("isCompleted", false)) return;
        // Repeat re-arms from the fire time (+1d / +7d).
        String repeat = StudyTools.str(task, "repeat");
        if ("DAILY".equals(repeat) || "WEEKLY".equals(repeat)) {
            long step = "DAILY".equals(repeat)
                    ? StudyTools.DAY_MS : 7 * StudyTools.DAY_MS;
            long next = StudyTools.lng(task, "reminderMillis") + step;
            long now = System.currentTimeMillis();
            while (next <= now) next += step;
            StudyTools.put(task, "reminderMillis", next);
            StudyTools.save(c, StudyTools.T_TASKS, tasks);
        }
        StudyTools.scheduleChecklistAlarms(c);
        int notifId = StudyTools.notifId(StudyTools.RC_CHECKLIST, id);
        Notification.Builder b = StudyTools.builder(c,
                StudyTools.CH_CHECKLIST, "Checklist",
                NotificationManager.IMPORTANCE_HIGH);
        b.setContentTitle("Checklist reminder")
                .setContentText(StudyTools.str(task, "text"))
                .setStyle(new Notification.BigTextStyle()
                        .bigText(StudyTools.str(task, "text")))
                .setContentIntent(StudyTools.openPi(c, notifId,
                        ChecklistActivity.class))
                .setAutoCancel(false);
        b.addAction(android.R.drawable.checkbox_on_background, "Done",
                checklistActionPi(c, ACTION_CHECKLIST_DONE, id, 0, 7801));
        b.addAction(android.R.drawable.ic_menu_recent_history, "Snooze 10m",
                checklistActionPi(c, ACTION_CHECKLIST_SNOOZE, id, 10, 7802));
        b.addAction(android.R.drawable.ic_menu_recent_history, "Snooze 1h",
                checklistActionPi(c, ACTION_CHECKLIST_SNOOZE, id, 60, 7803));
        StudyTools.notify(c, notifId, b.build());
    }

    private PendingIntent checklistActionPi(Context c, String action,
                                            String id, int minutes,
                                            int requestCode) {
        Intent i = new Intent(c, StudyToolsReceiver.class);
        i.setAction(action);
        i.setData(Uri.parse("golu://checklist-action/" + minutes + "/" + id));
        return PendingIntent.getBroadcast(c, requestCode, i,
                StudyTools.piFlags());
    }

    private void onChecklistDone(Context c, Intent intent) {
        String id = lastSegment(intent);
        List<JSONObject> tasks = StudyTools.tasks(c);
        JSONObject task = StudyTools.findById(tasks, id);
        if (task != null) {
            StudyTools.put(task, "isCompleted", true);
            StudyTools.put(task, "completedAtMillis",
                    System.currentTimeMillis());
            StudyTools.save(c, StudyTools.T_TASKS, tasks);
            StudyTools.scheduleChecklistAlarms(c);
        }
        StudyTools.cancelNotification(c,
                StudyTools.notifId(StudyTools.RC_CHECKLIST, id));
    }

    private void onChecklistSnooze(Context c, Intent intent) {
        String id = lastSegment(intent);
        int minutes = 10;
        try {
            minutes = Integer.parseInt(segment(intent, 0));
        } catch (Exception ignored) {
        }
        List<JSONObject> tasks = StudyTools.tasks(c);
        JSONObject task = StudyTools.findById(tasks, id);
        if (task != null && !task.optBoolean("isCompleted", false)) {
            StudyTools.put(task, "reminderMillis",
                    System.currentTimeMillis() + minutes * 60000L);
            StudyTools.save(c, StudyTools.T_TASKS, tasks);
            StudyTools.scheduleChecklistAlarms(c);
        }
        StudyTools.cancelNotification(c,
                StudyTools.notifId(StudyTools.RC_CHECKLIST, id));
    }

    // ------------------------------------------------------------ focus

    private void onFocusEnd(Context c) {
        JSONObject active = StudyTools.activeFocus(c);
        if (active == null || StudyTools.focusPaused(active)) return;
        JSONObject session = StudyTools.finishFocus(c, true);
        String label = StudyTools.str(active, "topic");
        if (label.isEmpty()) label = StudyTools.str(active, "subject");
        Notification.Builder b = StudyTools.builder(c, StudyTools.CH_FOCUS,
                "Focus", NotificationManager.IMPORTANCE_HIGH);
        b.setContentTitle("Focus complete"
                        + (label.isEmpty() ? "" : ": " + label))
                .setContentText((session == null ? 0
                        : session.optInt("durationMinutes", 0))
                        + " minutes recorded. Well done!")
                .setContentIntent(StudyTools.openPi(c, StudyTools.NOTIF_FOCUS,
                        FocusActivity.class))
                .setAutoCancel(true);
        StudyTools.notify(c, StudyTools.NOTIF_FOCUS, b.build());
    }
}
