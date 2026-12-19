package com.spdev.mypetgolu;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Batch 5 study tools data + alarms: Study Manager, Study Popups,
 * Goals, Checklist, Focus (Progress is derived). Items are JSON rows
 * in AppDb v7 tables (study_courses keeps the nested
 * Course>Subject>Topic>Class tree), using the same field names as
 * SP Launcher so its backup imports cleanly. studiedMinutes IS
 * persisted here (the launcher never wrote it - fixed in Golu).
 *
 * Alarms copy ReminderReceiver's exact-or-fallback pattern, on fresh
 * request-code blocks (7501+ popups, 7601+ focus, 7700+ study,
 * 7800+ checklist), differentiated by data URI. Study Popups are
 * notifications (no SYSTEM_ALERT_WINDOW overlay), like the launcher.
 */
public final class StudyTools {

    public static final String T_COURSES = "study_courses";
    public static final String T_CARDS = "popup_cards";
    public static final String T_GOALS = "goals";
    public static final String T_TASKS = "checklist_tasks";
    public static final String T_PRESETS = "focus_presets";
    public static final String T_SESSIONS = "focus_sessions";

    public static final String K_POPUP_SETTINGS = "study_popup_settings";
    public static final String K_TODAY_PICKS = "today_picks";
    public static final String K_TODAY_PICK_DAY = "today_pick_day";
    public static final String K_FOCUS_ACTIVE = "focus_active_session";
    private static final String K_PRESETS_SEEDED = "focus_presets_seeded";

    public static final String CH_STUDY = "golu_study";
    public static final String CH_POPUPS = "golu_popups";
    public static final String CH_CHECKLIST = "golu_checklist";
    public static final String CH_FOCUS = "golu_focus";

    static final int RC_POPUP = 7501;
    static final int RC_FOCUS = 7601;
    static final int RC_STUDY = 7700;
    static final int RC_CHECKLIST = 7800;
    static final int NOTIF_POPUP = 7501;
    static final int NOTIF_FOCUS = 7601;

    public static final long DAY_MS = 24L * 60L * 60L * 1000L;

    private StudyTools() {
    }

    // ------------------------------------------------------------ JSON helpers

    public static String newId() {
        return UUID.randomUUID().toString();
    }

    public static JSONObject obj() {
        return new JSONObject();
    }

    public static void put(JSONObject o, String k, Object v) {
        try {
            if (v == null) o.remove(k);
            else o.put(k, v);
        } catch (Exception ignored) {
        }
    }

    /** Long value or 0 when absent/null. */
    public static long lng(JSONObject o, String k) {
        if (o == null || !o.has(k) || o.isNull(k)) return 0;
        return o.optLong(k, 0);
    }

    public static boolean hasTime(JSONObject o, String k) {
        return lng(o, k) > 0;
    }

    public static String str(JSONObject o, String k) {
        return o == null ? "" : o.optString(k, "");
    }

    public static JSONArray arr(JSONObject o, String k) {
        JSONArray a = o == null ? null : o.optJSONArray(k);
        if (a == null) {
            a = new JSONArray();
            put(o, k, a);
        }
        return a;
    }

    public static List<JSONObject> toList(JSONArray a) {
        List<JSONObject> out = new ArrayList<>();
        if (a != null) {
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o != null) out.add(o);
            }
        }
        return out;
    }

    public static JSONArray toArray(List<JSONObject> list) {
        JSONArray a = new JSONArray();
        for (JSONObject o : list) a.put(o);
        return a;
    }

    public static JSONObject findById(List<JSONObject> list, String id) {
        if (id == null) return null;
        for (JSONObject o : list) if (id.equals(str(o, "id"))) return o;
        return null;
    }

    public static String fmtTime(long millis) {
        if (millis <= 0) return "";
        return new SimpleDateFormat("dd MMM, HH:mm", Locale.US)
                .format(new Date(millis));
    }

    public static String fmtDay(long millis) {
        return new SimpleDateFormat("EEE dd MMM", Locale.US)
                .format(new Date(millis));
    }

    public static long dayStart(long millis) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    public static boolean sameDay(long a, long b) {
        return a > 0 && b > 0 && dayStart(a) == dayStart(b);
    }

    /** Local epoch day (for goal daily reset). */
    public static long epochDay(long millis) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        return (dayStart(millis)
                - c.getTimeZone().getOffset(millis)) / DAY_MS;
    }

    public static String num(double v) {
        if (v == Math.floor(v) && !Double.isInfinite(v)) {
            return String.valueOf((long) v);
        }
        String s = String.format(Locale.US, "%.2f", v);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    // ------------------------------------------------------------ storage

    public static List<JSONObject> load(Context c, String table) {
        return new AppDb(c).listToolRows(table);
    }

    public static void save(Context c, String table, List<JSONObject> rows) {
        new AppDb(c).saveToolRows(table, rows);
    }

    public static List<JSONObject> courses(Context c) {
        return load(c, T_COURSES);
    }

    public static List<JSONObject> cards(Context c) {
        return load(c, T_CARDS);
    }

    public static List<JSONObject> goals(Context c) {
        return load(c, T_GOALS);
    }

    public static List<JSONObject> tasks(Context c) {
        return load(c, T_TASKS);
    }

    public static List<JSONObject> sessions(Context c) {
        return load(c, T_SESSIONS);
    }

    /** Focus presets, seeded with the launcher defaults once. */
    public static List<JSONObject> presets(Context c) {
        List<JSONObject> list = load(c, T_PRESETS);
        AppDb db = new AppDb(c);
        if (list.isEmpty() && !"1".equals(db.getSetting(K_PRESETS_SEEDED, ""))) {
            String[][] defs = {{"Quick Focus", "15"}, {"Pomodoro", "25"},
                    {"Deep Focus", "45"}, {"Long Study", "60"}};
            for (String[] d : defs) {
                JSONObject o = obj();
                put(o, "id", newId());
                put(o, "name", d[0]);
                put(o, "durationMinutes", Integer.parseInt(d[1]));
                put(o, "subject", "");
                put(o, "topic", "");
                put(o, "createdAtMillis", System.currentTimeMillis());
                list.add(o);
            }
            save(c, T_PRESETS, list);
            db.setSetting(K_PRESETS_SEEDED, "1");
        }
        return list;
    }

    public static JSONObject popupSettings(Context c) {
        String raw = new AppDb(c).getSetting(K_POPUP_SETTINGS, "");
        JSONObject o = null;
        try {
            if (raw != null && !raw.isEmpty()) o = new JSONObject(raw);
        } catch (Exception ignored) {
        }
        if (o == null) o = obj();
        if (!o.has("enabled")) put(o, "enabled", false);
        if (!o.has("start")) put(o, "start", 540);
        if (!o.has("stop")) put(o, "stop", 1260);
        if (!o.has("interval")) put(o, "interval", 10);
        if (!o.has("disabledDecks")) put(o, "disabledDecks", new JSONArray());
        return o;
    }

    public static void savePopupSettings(Context c, JSONObject o) {
        new AppDb(c).setSetting(K_POPUP_SETTINGS, o.toString());
        schedulePopups(c);
    }

    public static boolean deckEnabled(JSONObject settings, String deck) {
        JSONArray d = settings.optJSONArray("disabledDecks");
        if (d != null) {
            for (int i = 0; i < d.length(); i++) {
                if ((deck == null ? "" : deck).equals(d.optString(i, "\0"))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Today's picks (max 3 task ids); stale day = empty. */
    public static List<String> todayPicks(Context c) {
        AppDb db = new AppDb(c);
        List<String> out = new ArrayList<>();
        String today = String.valueOf(epochDay(System.currentTimeMillis()));
        if (!today.equals(db.getSetting(K_TODAY_PICK_DAY, ""))) return out;
        try {
            JSONArray a = new JSONArray(db.getSetting(K_TODAY_PICKS, "[]"));
            for (int i = 0; i < a.length() && out.size() < 3; i++) {
                String id = a.optString(i, "");
                if (!id.isEmpty() && !out.contains(id)) out.add(id);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void saveTodayPicks(Context c, List<String> ids) {
        AppDb db = new AppDb(c);
        JSONArray a = new JSONArray();
        for (String id : ids) {
            if (a.length() >= 3) break;
            a.put(id);
        }
        db.setSetting(K_TODAY_PICKS, a.toString());
        db.setSetting(K_TODAY_PICK_DAY,
                String.valueOf(epochDay(System.currentTimeMillis())));
    }

    // ------------------------------------------------------------ study tree

    /** Every class with its path: {course, subject, topic, class} objects. */
    public static List<JSONObject[]> allClasses(List<JSONObject> courses) {
        List<JSONObject[]> out = new ArrayList<>();
        for (JSONObject course : courses) {
            for (JSONObject subject : toList(arr(course, "subjects"))) {
                for (JSONObject topic : toList(arr(subject, "topics"))) {
                    for (JSONObject clazz : toList(arr(topic, "classes"))) {
                        out.add(new JSONObject[]{course, subject, topic, clazz});
                    }
                }
            }
        }
        return out;
    }

    public static int[] classCounts(JSONObject node, String childKey) {
        // returns {completed, total} under a course/subject/topic
        int done = 0, total = 0;
        if ("classes".equals(childKey)) {
            for (JSONObject cl : toList(arr(node, "classes"))) {
                total++;
                if (cl.optBoolean("isCompleted", false)) done++;
            }
            return new int[]{done, total};
        }
        String next = "subjects".equals(childKey) ? "topics" : "classes";
        for (JSONObject child : toList(arr(node, childKey))) {
            int[] r = classCounts(child, next);
            done += r[0];
            total += r[1];
        }
        return new int[]{done, total};
    }

    public static boolean topicAllCompleted(JSONObject topic) {
        List<JSONObject> classes = toList(arr(topic, "classes"));
        if (classes.isEmpty()) return false;
        for (JSONObject cl : classes) {
            if (!cl.optBoolean("isCompleted", false)) return false;
        }
        return true;
    }

    /** Tap toggle: complete sets completedAt + clears deadline/alert. */
    public static void toggleClass(JSONObject clazz) {
        boolean completing = !clazz.optBoolean("isCompleted", false);
        put(clazz, "isCompleted", completing);
        if (completing) {
            put(clazz, "completedAtMillis", System.currentTimeMillis());
            put(clazz, "deadlineMillis", null);
            put(clazz, "alertMillis", null);
        } else {
            put(clazz, "completedAtMillis", null);
        }
    }

    // ------------------------------------------------------------ popup grading

    /**
     * Grades one popup/practice card. Correct: locked + masteredAt.
     * Wrong: stage+1, due +1/3/5/7 days (stages 1-4); stage 5 locks
     * AND sets masteredAt (launcher forgot it - fixed in Golu).
     */
    public static void gradeCard(JSONObject card, boolean correct) {
        long now = System.currentTimeMillis();
        if (correct) {
            put(card, "locked", true);
            put(card, "masteredAtMillis", now);
            put(card, "nextDueMillis", null);
            return;
        }
        int stage = Math.min(5, card.optInt("repeatStage", 0) + 1);
        put(card, "repeatStage", stage);
        if (stage >= 5) {
            put(card, "locked", true);
            put(card, "masteredAtMillis", now);
            put(card, "nextDueMillis", null);
        } else {
            int[] days = {0, 1, 3, 5, 7};
            put(card, "locked", false);
            put(card, "nextDueMillis", now + days[stage] * DAY_MS);
        }
    }

    /** First due, unlocked, enabled-deck card (launcher delivery rule). */
    public static JSONObject firstDueCard(Context c) {
        JSONObject settings = popupSettings(c);
        long now = System.currentTimeMillis();
        for (JSONObject card : cards(c)) {
            if (card.optBoolean("locked", false)) continue;
            if (!deckEnabled(settings, str(card, "deck"))) continue;
            long due = lng(card, "nextDueMillis");
            if (due == 0 || due <= now) return card;
        }
        return null;
    }

    // ------------------------------------------------------------ goals

    /** One tick: lazy daily reset, capped current, total += full step. */
    public static void tickGoal(JSONObject goal) {
        long today = epochDay(System.currentTimeMillis());
        if (goal.optBoolean("resetDaily", false)
                && lng(goal, "lastResetEpochDay") != today
                && lng(goal, "lastResetEpochDay") != 0) {
            put(goal, "currentValue", 0.0);
        }
        if (goal.optBoolean("resetDaily", false)) {
            put(goal, "lastResetEpochDay", today);
        }
        double step = goal.optDouble("stepValue", 1.0);
        double current = goal.optDouble("currentValue", 0) + step;
        if ("LIMITED".equals(str(goal, "type"))) {
            double target = goal.optDouble("targetValue", 100.0);
            if (target > 0 && current > target) current = target;
        }
        put(goal, "currentValue", current);
        put(goal, "totalValue", goal.optDouble("totalValue", 0) + step);
    }

    // ------------------------------------------------------------ focus

    public static JSONObject activeFocus(Context c) {
        String raw = new AppDb(c).getSetting(K_FOCUS_ACTIVE, "");
        if (raw == null || raw.isEmpty()) return null;
        try {
            return new JSONObject(raw);
        } catch (Exception e) {
            return null;
        }
    }

    public static void saveActiveFocus(Context c, JSONObject active) {
        new AppDb(c).setSetting(K_FOCUS_ACTIVE,
                active == null ? "" : active.toString());
    }

    /**
     * Starts a persisted focus session (survives app kill, unlike the
     * launcher). Returns the active object.
     */
    public static JSONObject startFocus(Context c, String presetId,
                                        String studyTaskId, String subject,
                                        String topic, int minutes) {
        long now = System.currentTimeMillis();
        JSONObject a = obj();
        put(a, "presetId", presetId);
        put(a, "studyTaskId", studyTaskId);
        put(a, "subject", subject == null ? "" : subject);
        put(a, "topic", topic == null ? "" : topic);
        put(a, "totalMinutes", Math.max(1, minutes));
        put(a, "startedAtMillis", now);
        put(a, "endsAtMillis", now + Math.max(1, minutes) * 60000L);
        put(a, "elapsedBeforePauseMillis", 0L);
        saveActiveFocus(c, a);
        scheduleFocusAlarm(c);
        return a;
    }

    public static boolean focusPaused(JSONObject a) {
        return a != null && a.has("pausedRemainingMillis")
                && !a.isNull("pausedRemainingMillis");
    }

    public static long focusRemainingMillis(JSONObject a) {
        if (a == null) return 0;
        if (focusPaused(a)) return Math.max(0, lng(a, "pausedRemainingMillis"));
        return Math.max(0, lng(a, "endsAtMillis") - System.currentTimeMillis());
    }

    public static void pauseFocus(Context c) {
        JSONObject a = activeFocus(c);
        if (a == null || focusPaused(a)) return;
        long now = System.currentTimeMillis();
        put(a, "pausedRemainingMillis", focusRemainingMillis(a));
        put(a, "elapsedBeforePauseMillis",
                lng(a, "elapsedBeforePauseMillis")
                        + Math.max(0, now - lng(a, "startedAtMillis")
                        - lng(a, "pausedTotalMillis")));
        put(a, "pausedAtMillis", now);
        saveActiveFocus(c, a);
        cancelFocusAlarm(c);
    }

    public static void resumeFocus(Context c) {
        JSONObject a = activeFocus(c);
        if (a == null || !focusPaused(a)) return;
        long now = System.currentTimeMillis();
        put(a, "pausedTotalMillis", lng(a, "pausedTotalMillis")
                + Math.max(0, now - lng(a, "pausedAtMillis")));
        put(a, "endsAtMillis", now + lng(a, "pausedRemainingMillis"));
        put(a, "pausedRemainingMillis", null);
        put(a, "pausedAtMillis", null);
        saveActiveFocus(c, a);
        scheduleFocusAlarm(c);
    }

    /**
     * Finishes the active session: completed = full planned minutes,
     * stopped early = elapsed minutes (>=1). Minutes are added to the
     * linked class + topic studiedMinutes (persisted). Cap 500.
     */
    public static JSONObject finishFocus(Context c, boolean completed) {
        JSONObject a = activeFocus(c);
        if (a == null) return null;
        long now = System.currentTimeMillis();
        int planned = Math.max(1, a.optInt("totalMinutes", 1));
        int minutes;
        if (completed) {
            minutes = planned;
        } else {
            long elapsed = lng(a, "elapsedBeforePauseMillis");
            if (!focusPaused(a)) {
                elapsed = Math.max(0, now - lng(a, "startedAtMillis")
                        - lng(a, "pausedTotalMillis"));
            }
            minutes = Math.max(1, (int) Math.round(elapsed / 60000.0));
            if (minutes > planned) minutes = planned;
        }
        JSONObject s = obj();
        put(s, "id", newId());
        if (!str(a, "presetId").isEmpty()) put(s, "presetId", str(a, "presetId"));
        if (!str(a, "studyTaskId").isEmpty()) {
            put(s, "studyTaskId", str(a, "studyTaskId"));
        }
        put(s, "subject", str(a, "subject"));
        put(s, "topic", str(a, "topic"));
        put(s, "startedAtMillis", lng(a, "startedAtMillis"));
        put(s, "endedAtMillis", now);
        put(s, "durationMinutes", minutes);
        put(s, "completed", completed);
        put(s, "createdAtMillis", now);
        List<JSONObject> list = sessions(c);
        list.add(s);
        while (list.size() > 500) list.remove(0);
        save(c, T_SESSIONS, list);
        addFocusMinutes(c, str(a, "studyTaskId"), minutes);
        saveActiveFocus(c, null);
        cancelFocusAlarm(c);
        return s;
    }

    /** Adds minutes to the linked class and its topic, persisted. */
    public static void addFocusMinutes(Context c, String classId, int minutes) {
        if (classId == null || classId.isEmpty() || minutes <= 0) return;
        List<JSONObject> courses = courses(c);
        boolean changed = false;
        for (JSONObject[] ref : allClasses(courses)) {
            if (classId.equals(str(ref[3], "id"))) {
                put(ref[3], "studiedMinutes",
                        ref[3].optInt("studiedMinutes", 0) + minutes);
                put(ref[2], "studiedMinutes",
                        ref[2].optInt("studiedMinutes", 0) + minutes);
                changed = true;
            }
        }
        if (changed) save(c, T_COURSES, courses);
    }

    /**
     * Finds or creates Focus > subject > topic > "Focus: topic" class.
     * Returns the class id.
     */
    public static String ensureFocusClass(Context c, String subject,
                                          String topic) {
        String subj = subject == null || subject.trim().isEmpty()
                ? "General" : subject.trim();
        String top = topic == null || topic.trim().isEmpty()
                ? "General" : topic.trim();
        List<JSONObject> courses = courses(c);
        JSONObject course = findChild(courses, "Focus");
        if (course == null) {
            course = node("Focus");
            put(course, "subjects", new JSONArray());
            courses.add(course);
        }
        List<JSONObject> subjects = toList(arr(course, "subjects"));
        JSONObject subjectObj = findChild(subjects, subj);
        if (subjectObj == null) {
            subjectObj = node(subj);
            put(subjectObj, "topics", new JSONArray());
            subjects.add(subjectObj);
            put(course, "subjects", toArray(subjects));
        }
        List<JSONObject> topics = toList(arr(subjectObj, "topics"));
        JSONObject topicObj = findChild(topics, top);
        if (topicObj == null) {
            topicObj = node(top);
            put(topicObj, "classes", new JSONArray());
            put(topicObj, "studiedMinutes", 0);
            topics.add(topicObj);
            put(subjectObj, "topics", toArray(topics));
        }
        List<JSONObject> classes = toList(arr(topicObj, "classes"));
        String className = "Focus: " + top;
        JSONObject clazz = findChild(classes, className);
        if (clazz == null) {
            clazz = node(className);
            put(clazz, "isCompleted", false);
            put(clazz, "studiedMinutes", 0);
            classes.add(clazz);
            put(topicObj, "classes", toArray(classes));
        }
        save(c, T_COURSES, courses);
        scheduleStudyAlarms(c);
        return str(clazz, "id");
    }

    public static JSONObject node(String name) {
        JSONObject o = obj();
        put(o, "id", newId());
        put(o, "name", name);
        return o;
    }

    public static JSONObject findChild(List<JSONObject> list, String name) {
        for (JSONObject o : list) {
            if (name.equalsIgnoreCase(str(o, "name").trim())) return o;
        }
        return null;
    }

    // ------------------------------------------------------------ alarms

    static int piFlags() {
        int f = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) f |= PendingIntent.FLAG_IMMUTABLE;
        return f;
    }

    static void setAlarm(Context c, long when, PendingIntent pi) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        if (Build.VERSION.SDK_INT >= 23) {
            if (ReminderReceiver.canScheduleExact(c)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            }
        } else {
            am.setExact(AlarmManager.RTC_WAKEUP, when, pi);
        }
    }

    static void cancelAlarm(Context c, PendingIntent pi) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(pi);
        pi.cancel();
    }

    static PendingIntent receiverPi(Context c, int requestCode, String action,
                                    String dataUri) {
        Intent i = new Intent(c, StudyToolsReceiver.class);
        i.setAction(action);
        if (dataUri != null) i.setData(Uri.parse(dataUri));
        return PendingIntent.getBroadcast(c, requestCode, i, piFlags());
    }

    /** Re-arms every Batch 5 alarm (boot, app open, restore, import). */
    public static void rescheduleAll(Context c) {
        try { scheduleStudyAlarms(c); } catch (Exception ignored) { }
        try { scheduleChecklistAlarms(c); } catch (Exception ignored) { }
        try { schedulePopups(c); } catch (Exception ignored) { }
        try { scheduleFocusAlarm(c); } catch (Exception ignored) { }
    }

    /** Cancels every Batch 5 alarm (restore wipe, clear-all). */
    public static void cancelAll(Context c) {
        try {
            for (JSONObject[] ref : allClasses(courses(c))) {
                cancelStudyAlarm(c, str(ref[3], "id"), "alert");
                cancelStudyAlarm(c, str(ref[3], "id"), "deadline");
            }
            for (JSONObject course : courses(c)) {
                for (JSONObject subject : toList(arr(course, "subjects"))) {
                    for (JSONObject topic : toList(arr(subject, "topics"))) {
                        cancelStudyAlarm(c, str(topic, "id"), "alert");
                        cancelStudyAlarm(c, str(topic, "id"), "deadline");
                    }
                }
            }
        } catch (Exception ignored) {
        }
        try {
            for (JSONObject t : tasks(c)) cancelChecklistAlarm(c, str(t, "id"));
        } catch (Exception ignored) {
        }
        try {
            cancelAlarm(c, receiverPi(c, RC_POPUP,
                    StudyToolsReceiver.ACTION_POPUP_TICK, "golu://popup/tick"));
        } catch (Exception ignored) {
        }
        try { cancelFocusAlarm(c); } catch (Exception ignored) { }
    }

    // ---- study manager alarms (7700+ block, per-item data URIs)

    private static PendingIntent studyPi(Context c, String id, String kind) {
        return receiverPi(c, RC_STUDY,
                StudyToolsReceiver.ACTION_STUDY,
                "golu://study/" + kind + "/" + id);
    }

    private static void cancelStudyAlarm(Context c, String id, String kind) {
        if (id == null || id.isEmpty()) return;
        cancelAlarm(c, studyPi(c, id, kind));
    }

    public static void scheduleStudyAlarms(Context c) {
        long now = System.currentTimeMillis();
        for (JSONObject course : courses(c)) {
            for (JSONObject subject : toList(arr(course, "subjects"))) {
                for (JSONObject topic : toList(arr(subject, "topics"))) {
                    scheduleStudyNode(c, topic, now,
                            topicAllCompleted(topic));
                    for (JSONObject clazz : toList(arr(topic, "classes"))) {
                        scheduleStudyNode(c, clazz, now,
                                clazz.optBoolean("isCompleted", false));
                    }
                }
            }
        }
    }

    private static void scheduleStudyNode(Context c, JSONObject node,
                                          long now, boolean completed) {
        String id = str(node, "id");
        long alert = lng(node, "alertMillis");
        long deadline = lng(node, "deadlineMillis");
        // Alert is not suppressed by completion; deadline is.
        if (alert > now) setAlarm(c, alert, studyPi(c, id, "alert"));
        else cancelStudyAlarm(c, id, "alert");
        if (deadline > now && !completed) {
            setAlarm(c, deadline, studyPi(c, id, "deadline"));
        } else {
            cancelStudyAlarm(c, id, "deadline");
        }
    }

    // ---- checklist alarms (7800+ block)

    private static PendingIntent checklistPi(Context c, String id) {
        return receiverPi(c, RC_CHECKLIST,
                StudyToolsReceiver.ACTION_CHECKLIST, "golu://checklist/" + id);
    }

    private static void cancelChecklistAlarm(Context c, String id) {
        if (id == null || id.isEmpty()) return;
        cancelAlarm(c, checklistPi(c, id));
    }

    public static void scheduleChecklistAlarms(Context c) {
        long now = System.currentTimeMillis();
        for (JSONObject t : tasks(c)) {
            long reminder = lng(t, "reminderMillis");
            if (!t.optBoolean("isCompleted", false) && reminder > now) {
                setAlarm(c, reminder, checklistPi(c, str(t, "id")));
            } else {
                cancelChecklistAlarm(c, str(t, "id"));
            }
        }
    }

    // ---- study popups chained alarm (7501)

    /**
     * Next popup time: interval boundaries inside today's window, else
     * tomorrow's window start boundary. Overnight window (stop<=start)
     * never fires. Returns 0 when disabled / no window.
     */
    public static long nextPopupTime(JSONObject settings, long now) {
        if (!settings.optBoolean("enabled", false)) return 0;
        int start = settings.optInt("start", 540);
        int stop = settings.optInt("stop", 1260);
        int interval = Math.max(1, settings.optInt("interval", 10));
        if (stop <= start) return 0;
        for (int dayOffset = 0; dayOffset <= 1; dayOffset++) {
            long day = dayStart(now) + dayOffset * DAY_MS;
            for (int m = start; m < stop; m += interval) {
                long t = day + m * 60000L;
                if (t > now) return t;
            }
        }
        return 0;
    }

    public static void schedulePopups(Context c) {
        PendingIntent pi = receiverPi(c, RC_POPUP,
                StudyToolsReceiver.ACTION_POPUP_TICK, "golu://popup/tick");
        long next = nextPopupTime(popupSettings(c), System.currentTimeMillis());
        if (next > 0) setAlarm(c, next, pi);
        else cancelAlarm(c, pi);
    }

    // ---- focus end alarm (7601)

    public static void scheduleFocusAlarm(Context c) {
        JSONObject a = activeFocus(c);
        PendingIntent pi = receiverPi(c, RC_FOCUS,
                StudyToolsReceiver.ACTION_FOCUS_END, "golu://focus/end");
        if (a != null && !focusPaused(a)
                && lng(a, "endsAtMillis") > System.currentTimeMillis()) {
            setAlarm(c, lng(a, "endsAtMillis"), pi);
        } else if (a != null && !focusPaused(a)) {
            // Already past the end (app was killed): finish on next open
            // via FocusActivity / rescheduleAll caller checks.
            setAlarm(c, System.currentTimeMillis() + 1000, pi);
        } else {
            cancelAlarm(c, pi);
        }
    }

    public static void cancelFocusAlarm(Context c) {
        cancelAlarm(c, receiverPi(c, RC_FOCUS,
                StudyToolsReceiver.ACTION_FOCUS_END, "golu://focus/end"));
    }

    // ------------------------------------------------------------ notifications

    public static boolean canNotify(Context c) {
        return Build.VERSION.SDK_INT < 33
                || c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == PackageManager.PERMISSION_GRANTED;
    }

    public static Notification.Builder builder(Context c, String channel,
                                               String name, int importance) {
        NotificationManager nm = (NotificationManager)
                c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(channel, name,
                    importance);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(c, channel);
        else b = new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.ic_dialog_info);
        if (importance >= NotificationManager.IMPORTANCE_HIGH) {
            b.setPriority(Notification.PRIORITY_HIGH);
        }
        return b;
    }

    public static void notify(Context c, int id, Notification n) {
        if (!canNotify(c)) return;
        NotificationManager nm = (NotificationManager)
                c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(id, n);
    }

    public static void cancelNotification(Context c, int id) {
        NotificationManager nm = (NotificationManager)
                c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.cancel(id);
    }

    public static PendingIntent openPi(Context c, int requestCode,
                                       Class<?> target) {
        Intent i = new Intent(c, target);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c, requestCode, i, piFlags());
    }

    /** Stable notification id from an item id, inside a block. */
    public static int notifId(int base, String id) {
        return base + Math.abs((id == null ? "" : id).hashCode() % 90) + 1;
    }
}
