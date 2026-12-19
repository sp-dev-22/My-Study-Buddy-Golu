package com.spdev.mypetgolu;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Import from SP Launcher (Batch 5): reads a launcher backup - ZIP
 * with backup.json (wallpapers/ ignored) or the legacy plain JSON -
 * and MERGES only the study features into Golu (never wipes):
 * study_manager_data, flashcard_bank, study_popup_settings,
 * goals_data, tasks_data, focus_presets_v125, focus_sessions_v125,
 * today_picks. PINs, secrets, wallpapers, apps, API keys and every
 * other preference are never read. Dedupe: study tree by name-path
 * (completed if either side), cards by front+back+deck, goals by
 * title, tasks by text+due, presets by name+minutes, sessions by
 * startedAt+duration. Goals/Checklist then exist in both apps with
 * separate data - this brings a copy, there is no live sync.
 */
public final class LauncherImport {

    private static final long MAX_BYTES = 50L * 1024L * 1024L;

    public static class Parsed {
        public String error = "";
        public List<JSONObject> courses = new ArrayList<>();
        public List<JSONObject> cards = new ArrayList<>();
        public List<JSONObject> goals = new ArrayList<>();
        public List<JSONObject> tasks = new ArrayList<>();
        public List<JSONObject> presets = new ArrayList<>();
        public List<JSONObject> sessions = new ArrayList<>();
        public JSONObject popupSettings;
        public List<String> todayPicks = new ArrayList<>();
        public int malformed = 0;

        public int studyClasses() {
            return StudyTools.allClasses(courses).size();
        }

        public String describeFound() {
            return "Study Manager: " + courses.size() + " course(s), "
                    + studyClasses() + " class(es)\n"
                    + "Study Popups: " + cards.size() + " card(s)"
                    + (popupSettings != null ? " + popup settings" : "")
                    + "\nGoals: " + goals.size()
                    + "\nChecklist: " + tasks.size() + " task(s)"
                    + (todayPicks.isEmpty() ? ""
                    : " (" + todayPicks.size() + " picked for today)")
                    + "\nFocus: " + presets.size() + " preset(s), "
                    + sessions.size() + " session(s)"
                    + (malformed > 0 ? "\n" + malformed
                    + " damaged item(s) will be skipped" : "");
        }
    }

    public static class Result {
        public int studyImported, studySkipped;
        public int cardsImported, cardsSkipped;
        public int goalsImported, goalsSkipped;
        public int tasksImported, tasksSkipped;
        public int presetsImported, presetsSkipped;
        public int sessionsImported, sessionsSkipped;
        public boolean popupSettingsApplied;

        public String describe() {
            return "Study Manager classes: " + studyImported
                    + " imported, " + studySkipped + " skipped\n"
                    + "Study Popups cards: " + cardsImported
                    + " imported, " + cardsSkipped + " skipped"
                    + (popupSettingsApplied ? " (popup settings applied)" : "")
                    + "\nGoals: " + goalsImported + " imported, "
                    + goalsSkipped + " skipped\n"
                    + "Checklist tasks: " + tasksImported + " imported, "
                    + tasksSkipped + " skipped\n"
                    + "Focus presets: " + presetsImported + " imported, "
                    + presetsSkipped + " skipped\n"
                    + "Focus sessions: " + sessionsImported + " imported, "
                    + sessionsSkipped + " skipped\n\n"
                    + "Goals and Checklist now exist in both apps with "
                    + "separate data - this was a copy, there is no "
                    + "live sync.";
        }
    }

    private LauncherImport() {
    }

    // ------------------------------------------------------------ parsing

    public static Parsed parse(Context c, Uri uri) {
        Parsed p = new Parsed();
        try {
            InputStream in = c.getContentResolver().openInputStream(uri);
            if (in == null) {
                p.error = "Could not open that file.";
                return p;
            }
            byte[] bytes;
            try {
                bytes = DataPort.readAllCapped(in, MAX_BYTES);
            } finally {
                in.close();
            }
            return parseBytes(bytes);
        } catch (Exception e) {
            p.error = "Could not read that file: " + e.getMessage();
            return p;
        }
    }

    public static Parsed parseBytes(byte[] bytes) {
        Parsed p = new Parsed();
        try {
            String json;
            if (bytes.length >= 2 && bytes[0] == 'P' && bytes[1] == 'K') {
                json = readBackupJsonFromZip(bytes);
                if (json == null) {
                    p.error = "This ZIP has no backup.json - it does not "
                            + "look like an SP Launcher backup.";
                    return p;
                }
            } else {
                json = new String(bytes, "UTF-8");
            }
            JSONObject root = new JSONObject(json.trim());
            JSONObject prefs = root.optJSONObject("prefs");
            if (prefs == null) {
                p.error = "No \"prefs\" section found - this does not look "
                        + "like an SP Launcher backup.";
                return p;
            }
            // Whitelist only - nothing else in prefs is ever read.
            p.courses = normalizeCourses(arrayValue(prefs, "study_manager_data"), p);
            p.cards = normalizeCards(arrayValue(prefs, "flashcard_bank"), p);
            p.popupSettings = normalizePopupSettings(
                    objectValue(prefs, "study_popup_settings"));
            p.goals = normalizeGoals(arrayValue(prefs, "goals_data"), p);
            p.tasks = normalizeTasks(arrayValue(prefs, "tasks_data"), p);
            p.presets = normalizePresets(
                    arrayValue(prefs, "focus_presets_v125"), p);
            p.sessions = normalizeSessions(
                    arrayValue(prefs, "focus_sessions_v125"), p);
            JSONArray picks = arrayValue(prefs, "today_picks");
            if (picks != null) {
                for (int i = 0; i < picks.length() && p.todayPicks.size() < 3; i++) {
                    String id = picks.optString(i, "");
                    if (!id.isEmpty()) p.todayPicks.add(id);
                }
            }
        } catch (Exception e) {
            p.error = "This file could not be read as an SP Launcher "
                    + "backup (" + e.getMessage() + ").";
        }
        return p;
    }

    private static String readBackupJsonFromZip(byte[] bytes) throws Exception {
        ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes));
        ZipEntry e;
        while ((e = zip.getNextEntry()) != null) {
            String name = e.getName();
            if ("backup.json".equals(name) || name.endsWith("/backup.json")) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                long total = 0;
                while ((n = zip.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_BYTES) {
                        throw new Exception("backup.json is too large");
                    }
                    out.write(buf, 0, n);
                }
                return new String(out.toByteArray(), "UTF-8");
            }
            // wallpapers/ and everything else: ignored, never read.
        }
        return null;
    }

    /** Prefs values are double-encoded JSON strings; tolerate raw too. */
    private static JSONArray arrayValue(JSONObject prefs, String key) {
        if (!prefs.has(key) || prefs.isNull(key)) return null;
        JSONArray direct = prefs.optJSONArray(key);
        if (direct != null) return direct;
        String raw = prefs.optString(key, "");
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            return new JSONArray(raw.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static JSONObject objectValue(JSONObject prefs, String key) {
        if (!prefs.has(key) || prefs.isNull(key)) return null;
        JSONObject direct = prefs.optJSONObject(key);
        if (direct != null) return direct;
        String raw = prefs.optString(key, "");
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            return new JSONObject(raw.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static String idOrNew(JSONObject o) {
        String id = o.optString("id", "");
        return id.isEmpty() ? StudyTools.newId() : id;
    }

    private static List<JSONObject> normalizeCourses(JSONArray arr, Parsed p) {
        List<JSONObject> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            try {
                JSONObject src = arr.optJSONObject(i);
                if (src == null || src.optString("name", "").trim().isEmpty()) {
                    p.malformed++;
                    continue;
                }
                JSONObject course = StudyTools.obj();
                StudyTools.put(course, "id", idOrNew(src));
                StudyTools.put(course, "name", src.optString("name").trim());
                JSONArray subjects = new JSONArray();
                JSONArray srcSubjects = src.optJSONArray("subjects");
                if (srcSubjects != null) {
                    for (int j = 0; j < srcSubjects.length(); j++) {
                        JSONObject s = normalizeSubject(
                                srcSubjects.optJSONObject(j), p);
                        if (s != null) subjects.put(s);
                    }
                }
                StudyTools.put(course, "subjects", subjects);
                out.add(course);
            } catch (Exception e) {
                p.malformed++;
            }
        }
        return out;
    }

    private static JSONObject normalizeSubject(JSONObject src, Parsed p) {
        if (src == null || src.optString("name", "").trim().isEmpty()) {
            p.malformed++;
            return null;
        }
        JSONObject subject = StudyTools.obj();
        StudyTools.put(subject, "id", idOrNew(src));
        StudyTools.put(subject, "name", src.optString("name").trim());
        JSONArray topics = new JSONArray();
        JSONArray srcTopics = src.optJSONArray("topics");
        if (srcTopics != null) {
            for (int i = 0; i < srcTopics.length(); i++) {
                JSONObject t = normalizeTopic(srcTopics.optJSONObject(i), p);
                if (t != null) topics.put(t);
            }
        }
        StudyTools.put(subject, "topics", topics);
        return subject;
    }

    private static JSONObject normalizeTopic(JSONObject src, Parsed p) {
        if (src == null || src.optString("name", "").trim().isEmpty()) {
            p.malformed++;
            return null;
        }
        JSONObject topic = StudyTools.obj();
        StudyTools.put(topic, "id", idOrNew(src));
        StudyTools.put(topic, "name", src.optString("name").trim());
        if (src.has("deadlineMillis") && !src.isNull("deadlineMillis")) {
            StudyTools.put(topic, "deadlineMillis",
                    src.optLong("deadlineMillis"));
        }
        if (src.has("alertMillis") && !src.isNull("alertMillis")) {
            StudyTools.put(topic, "alertMillis", src.optLong("alertMillis"));
        }
        StudyTools.put(topic, "studiedMinutes",
                Math.max(0, src.optInt("studiedMinutes", 0)));
        JSONArray classes = new JSONArray();
        JSONArray srcClasses = src.optJSONArray("classes");
        if (srcClasses != null) {
            for (int i = 0; i < srcClasses.length(); i++) {
                JSONObject cl = normalizeClass(srcClasses.optJSONObject(i), p);
                if (cl != null) classes.put(cl);
            }
        }
        StudyTools.put(topic, "classes", classes);
        return topic;
    }

    private static JSONObject normalizeClass(JSONObject src, Parsed p) {
        if (src == null || src.optString("name", "").trim().isEmpty()) {
            p.malformed++;
            return null;
        }
        JSONObject clazz = StudyTools.obj();
        StudyTools.put(clazz, "id", idOrNew(src));
        StudyTools.put(clazz, "name", src.optString("name").trim());
        StudyTools.put(clazz, "isCompleted",
                src.optBoolean("isCompleted", false));
        if (src.has("deadlineMillis") && !src.isNull("deadlineMillis")) {
            StudyTools.put(clazz, "deadlineMillis",
                    src.optLong("deadlineMillis"));
        }
        if (src.has("alertMillis") && !src.isNull("alertMillis")) {
            StudyTools.put(clazz, "alertMillis", src.optLong("alertMillis"));
        }
        if (src.has("completedAtMillis") && !src.isNull("completedAtMillis")) {
            StudyTools.put(clazz, "completedAtMillis",
                    src.optLong("completedAtMillis"));
        }
        StudyTools.put(clazz, "studiedMinutes",
                Math.max(0, src.optInt("studiedMinutes", 0)));
        return clazz;
    }

    private static List<JSONObject> normalizeCards(JSONArray arr, Parsed p) {
        List<JSONObject> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject src = arr.optJSONObject(i);
            if (src == null
                    || src.optString("front", "").trim().isEmpty()
                    || src.optString("back", "").trim().isEmpty()) {
                p.malformed++;
                continue;
            }
            JSONObject card = StudyTools.obj();
            StudyTools.put(card, "id", idOrNew(src));
            StudyTools.put(card, "front", src.optString("front"));
            StudyTools.put(card, "back", src.optString("back"));
            StudyTools.put(card, "locked", src.optBoolean("locked", false));
            StudyTools.put(card, "repeatStage",
                    Math.max(0, Math.min(5, src.optInt("repeatStage", 0))));
            if (src.has("nextDueMillis") && !src.isNull("nextDueMillis")) {
                StudyTools.put(card, "nextDueMillis",
                        src.optLong("nextDueMillis"));
            }
            StudyTools.put(card, "deck", src.optString("deck", ""));
            if (src.has("masteredAtMillis") && !src.isNull("masteredAtMillis")) {
                StudyTools.put(card, "masteredAtMillis",
                        src.optLong("masteredAtMillis"));
            }
            out.add(card);
        }
        return out;
    }

    private static JSONObject normalizePopupSettings(JSONObject src) {
        if (src == null) return null;
        JSONObject o = StudyTools.obj();
        StudyTools.put(o, "enabled", src.optBoolean("enabled", false));
        StudyTools.put(o, "start", src.optInt("start",
                src.optInt("startMinutes", 540)));
        StudyTools.put(o, "stop", src.optInt("stop",
                src.optInt("stopMinutes", 1260)));
        StudyTools.put(o, "interval", Math.max(1, src.optInt("interval",
                src.optInt("intervalMinutes", 10))));
        JSONArray decks = src.optJSONArray("disabledDecks");
        StudyTools.put(o, "disabledDecks",
                decks == null ? new JSONArray() : decks);
        return o;
    }

    private static List<JSONObject> normalizeGoals(JSONArray arr, Parsed p) {
        List<JSONObject> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject src = arr.optJSONObject(i);
            if (src == null || src.optString("title", "").trim().isEmpty()) {
                p.malformed++;
                continue;
            }
            JSONObject g = StudyTools.obj();
            StudyTools.put(g, "id", idOrNew(src));
            StudyTools.put(g, "title", src.optString("title").trim());
            StudyTools.put(g, "type",
                    "UNLIMITED".equals(src.optString("type", "LIMITED"))
                            ? "UNLIMITED" : "LIMITED");
            StudyTools.put(g, "startText",
                    src.optString("startText", "Beginner"));
            StudyTools.put(g, "endText", src.optString("endText", "Pro"));
            StudyTools.put(g, "stepValue", src.optDouble("stepValue", 1.0));
            StudyTools.put(g, "stepLabel", src.optString("stepLabel", ""));
            StudyTools.put(g, "targetValue",
                    src.optDouble("targetValue", 100.0));
            StudyTools.put(g, "currentValue",
                    src.optDouble("currentValue", 0));
            StudyTools.put(g, "totalValue", src.optDouble("totalValue", 0));
            StudyTools.put(g, "resetDaily",
                    src.optBoolean("resetDaily", false));
            StudyTools.put(g, "lastResetEpochDay",
                    src.optLong("lastResetEpochDay", 0));
            StudyTools.put(g, "colorIndex", src.optInt("colorIndex", 0));
            StudyTools.put(g, "createdAtMillis",
                    src.optLong("createdAtMillis", 0));
            out.add(g);
        }
        return out;
    }

    private static List<JSONObject> normalizeTasks(JSONArray arr, Parsed p) {
        List<JSONObject> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject src = arr.optJSONObject(i);
            if (src == null || src.optString("text", "").trim().isEmpty()) {
                p.malformed++;
                continue;
            }
            JSONObject t = StudyTools.obj();
            StudyTools.put(t, "id", idOrNew(src));
            StudyTools.put(t, "text", src.optString("text").trim());
            StudyTools.put(t, "isCompleted",
                    src.optBoolean("isCompleted", false));
            if (src.has("dueMillis") && !src.isNull("dueMillis")) {
                StudyTools.put(t, "dueMillis", src.optLong("dueMillis"));
            }
            if (src.has("reminderMillis") && !src.isNull("reminderMillis")) {
                StudyTools.put(t, "reminderMillis",
                        src.optLong("reminderMillis"));
            }
            String repeat = src.optString("repeat", "NONE");
            StudyTools.put(t, "repeat",
                    "DAILY".equals(repeat) || "WEEKLY".equals(repeat)
                            ? repeat : "NONE");
            String priority = src.optString("priority", "NONE");
            StudyTools.put(t, "priority",
                    "LOW".equals(priority) || "MEDIUM".equals(priority)
                            || "HIGH".equals(priority) ? priority : "NONE");
            if (src.has("completedAtMillis")
                    && !src.isNull("completedAtMillis")) {
                StudyTools.put(t, "completedAtMillis",
                        src.optLong("completedAtMillis"));
            }
            out.add(t);
        }
        return out;
    }

    private static List<JSONObject> normalizePresets(JSONArray arr, Parsed p) {
        List<JSONObject> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject src = arr.optJSONObject(i);
            if (src == null || src.optString("name", "").trim().isEmpty()) {
                p.malformed++;
                continue;
            }
            JSONObject preset = StudyTools.obj();
            StudyTools.put(preset, "id", idOrNew(src));
            StudyTools.put(preset, "name", src.optString("name").trim());
            int minutes = src.optInt("durationMinutes",
                    src.optInt("minutes", 25));
            StudyTools.put(preset, "durationMinutes",
                    Math.max(1, Math.min(480, minutes)));
            StudyTools.put(preset, "subject", src.optString("subject", ""));
            StudyTools.put(preset, "topic", src.optString("topic", ""));
            StudyTools.put(preset, "createdAtMillis",
                    src.optLong("createdAtMillis", 0));
            out.add(preset);
        }
        return out;
    }

    private static List<JSONObject> normalizeSessions(JSONArray arr, Parsed p) {
        List<JSONObject> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject src = arr.optJSONObject(i);
            long started = src == null ? 0 : src.optLong("startedAtMillis",
                    src.optLong("startedAt", 0));
            if (src == null || started <= 0) {
                p.malformed++;
                continue;
            }
            JSONObject s = StudyTools.obj();
            StudyTools.put(s, "id", idOrNew(src));
            String presetId = src.optString("presetId", "");
            if (!presetId.isEmpty()) StudyTools.put(s, "presetId", presetId);
            String taskId = src.optString("studyTaskId", "");
            if (!taskId.isEmpty()) StudyTools.put(s, "studyTaskId", taskId);
            StudyTools.put(s, "subject", src.optString("subject", ""));
            StudyTools.put(s, "topic", src.optString("topic", ""));
            StudyTools.put(s, "startedAtMillis", started);
            long ended = src.optLong("endedAtMillis",
                    src.optLong("endedAt", 0));
            if (ended > 0) StudyTools.put(s, "endedAtMillis", ended);
            StudyTools.put(s, "durationMinutes",
                    Math.max(0, src.optInt("durationMinutes", 0)));
            StudyTools.put(s, "completed",
                    src.optBoolean("completed", false));
            StudyTools.put(s, "createdAtMillis",
                    src.optLong("createdAtMillis", started));
            out.add(s);
        }
        return out;
    }

    // ------------------------------------------------------------ card files

    /**
     * Parses a Study Popups card file (launcher CardFileParser rules):
     * bare array or {cards|items|questions}; front|q|question,
     * back|a|answer text; MCQ options|choices + correct/answer
     * (1-based) flattened into front/back. Deck = file display name.
     */
    public static List<JSONObject> parseCardFile(String json, String deck) {
        List<JSONObject> out = new ArrayList<>();
        if (json == null) return out;
        String trimmed = json.trim();
        JSONArray items = null;
        try {
            if (trimmed.startsWith("[")) {
                items = new JSONArray(trimmed);
            } else {
                JSONObject root = new JSONObject(trimmed);
                items = root.optJSONArray("cards");
                if (items == null) items = root.optJSONArray("items");
                if (items == null) items = root.optJSONArray("questions");
                String rootDeck = root.optString("deck", "");
                if (!rootDeck.trim().isEmpty()) deck = rootDeck.trim();
            }
        } catch (Exception e) {
            return out;
        }
        if (items == null) return out;
        for (int i = 0; i < items.length(); i++) {
            JSONObject src = items.optJSONObject(i);
            if (src == null) continue;
            String question = firstString(src, "front", "q", "question");
            if (question == null || question.trim().isEmpty()) continue;
            JSONArray options = src.optJSONArray("options");
            if (options == null) options = src.optJSONArray("choices");
            List<String> optionTexts = new ArrayList<>();
            if (options != null) {
                for (int j = 0; j < options.length(); j++) {
                    optionTexts.add(options.optString(j, "").trim());
                }
            }
            int correctIndex = -1;
            if (src.has("correct") && src.opt("correct") instanceof Number) {
                correctIndex = src.optInt("correct") - 1;
            } else if (src.has("answer")
                    && src.opt("answer") instanceof Number) {
                correctIndex = src.optInt("answer") - 1;
            }
            String backRaw = firstString(src, "back", "a");
            if (backRaw == null && src.has("answer")
                    && !(src.opt("answer") instanceof Number)) {
                backRaw = src.optString("answer", "");
            }
            StringBuilder front = new StringBuilder(question.trim());
            if (!optionTexts.isEmpty()) {
                front.append("\n");
                for (int j = 0; j < optionTexts.size(); j++) {
                    front.append("\n").append(j + 1).append(") ")
                            .append(optionTexts.get(j));
                }
            }
            String back;
            if (!optionTexts.isEmpty() && correctIndex >= 0
                    && correctIndex < optionTexts.size()) {
                back = "Answer: " + (correctIndex + 1) + ") "
                        + optionTexts.get(correctIndex);
            } else if (backRaw != null && !backRaw.trim().isEmpty()) {
                back = backRaw.trim();
            } else {
                continue;
            }
            JSONObject card = StudyTools.obj();
            StudyTools.put(card, "id", StudyTools.newId());
            StudyTools.put(card, "front", front.toString().trim());
            StudyTools.put(card, "back", back);
            StudyTools.put(card, "locked", false);
            StudyTools.put(card, "repeatStage", 0);
            StudyTools.put(card, "deck", deck == null ? "" : deck);
            out.add(card);
        }
        return out;
    }

    private static String firstString(JSONObject o, String... keys) {
        for (String k : keys) {
            if (o.has(k) && o.opt(k) instanceof String) {
                String v = o.optString(k, "");
                if (!v.trim().isEmpty()) return v;
            }
        }
        return null;
    }

    // ------------------------------------------------------------ merge

    /** Merges parsed launcher data into Golu. Never wipes anything. */
    public static Result merge(Context c, Parsed p) {
        Result r = new Result();
        Map<String, String> classIdMap = new HashMap<>();
        mergeCourses(c, p, r, classIdMap);
        mergeCards(c, p, r);
        if (p.popupSettings != null) {
            StudyTools.savePopupSettings(c, p.popupSettings);
            r.popupSettingsApplied = true;
        }
        mergeGoals(c, p, r);
        Map<String, String> taskIdMap = mergeTasks(c, p, r);
        Map<String, String> presetIdMap = mergePresets(c, p, r);
        mergeSessions(c, p, r, classIdMap, presetIdMap);
        if (!p.todayPicks.isEmpty()) {
            List<String> picks = StudyTools.todayPicks(c);
            for (String oldId : p.todayPicks) {
                String mapped = taskIdMap.get(oldId);
                if (mapped != null && !picks.contains(mapped)
                        && picks.size() < 3) {
                    picks.add(mapped);
                }
            }
            StudyTools.saveTodayPicks(c, picks);
        }
        StudyTools.rescheduleAll(c);
        return r;
    }

    private static void mergeCourses(Context c, Parsed p, Result r,
                                     Map<String, String> classIdMap) {
        List<JSONObject> courses = StudyTools.courses(c);
        for (JSONObject srcCourse : p.courses) {
            JSONObject course = StudyTools.findChild(courses,
                    StudyTools.str(srcCourse, "name"));
            if (course == null) {
                course = StudyTools.node(StudyTools.str(srcCourse, "name"));
                StudyTools.put(course, "subjects", new JSONArray());
                courses.add(course);
            }
            List<JSONObject> subjects = StudyTools.toList(
                    StudyTools.arr(course, "subjects"));
            for (JSONObject srcSubject : StudyTools.toList(
                    StudyTools.arr(srcCourse, "subjects"))) {
                JSONObject subject = StudyTools.findChild(subjects,
                        StudyTools.str(srcSubject, "name"));
                if (subject == null) {
                    subject = StudyTools.node(
                            StudyTools.str(srcSubject, "name"));
                    StudyTools.put(subject, "topics", new JSONArray());
                    subjects.add(subject);
                }
                List<JSONObject> topics = StudyTools.toList(
                        StudyTools.arr(subject, "topics"));
                for (JSONObject srcTopic : StudyTools.toList(
                        StudyTools.arr(srcSubject, "topics"))) {
                    JSONObject topic = StudyTools.findChild(topics,
                            StudyTools.str(srcTopic, "name"));
                    boolean newTopic = topic == null;
                    if (newTopic) {
                        topic = StudyTools.node(
                                StudyTools.str(srcTopic, "name"));
                        StudyTools.put(topic, "classes", new JSONArray());
                        StudyTools.put(topic, "studiedMinutes", 0);
                        copySchedule(srcTopic, topic);
                        topics.add(topic);
                    } else if (!StudyTools.hasTime(topic, "deadlineMillis")
                            && !StudyTools.hasTime(topic, "alertMillis")) {
                        copySchedule(srcTopic, topic);
                    }
                    int srcMins = srcTopic.optInt("studiedMinutes", 0);
                    if (srcMins > topic.optInt("studiedMinutes", 0)) {
                        StudyTools.put(topic, "studiedMinutes", srcMins);
                    }
                    List<JSONObject> classes = StudyTools.toList(
                            StudyTools.arr(topic, "classes"));
                    for (JSONObject srcClass : StudyTools.toList(
                            StudyTools.arr(srcTopic, "classes"))) {
                        JSONObject clazz = StudyTools.findChild(classes,
                                StudyTools.str(srcClass, "name"));
                        if (clazz == null) {
                            clazz = StudyTools.obj();
                            StudyTools.put(clazz, "id", StudyTools.newId());
                            StudyTools.put(clazz, "name",
                                    StudyTools.str(srcClass, "name"));
                            StudyTools.put(clazz, "isCompleted",
                                    srcClass.optBoolean("isCompleted", false));
                            copySchedule(srcClass, clazz);
                            if (StudyTools.hasTime(srcClass,
                                    "completedAtMillis")) {
                                StudyTools.put(clazz, "completedAtMillis",
                                        StudyTools.lng(srcClass,
                                                "completedAtMillis"));
                            }
                            StudyTools.put(clazz, "studiedMinutes",
                                    srcClass.optInt("studiedMinutes", 0));
                            classes.add(clazz);
                            r.studyImported++;
                        } else {
                            boolean changed = false;
                            if (srcClass.optBoolean("isCompleted", false)
                                    && !clazz.optBoolean("isCompleted", false)) {
                                StudyTools.put(clazz, "isCompleted", true);
                                if (StudyTools.hasTime(srcClass,
                                        "completedAtMillis")) {
                                    StudyTools.put(clazz, "completedAtMillis",
                                            StudyTools.lng(srcClass,
                                                    "completedAtMillis"));
                                }
                                changed = true;
                            }
                            int mins = srcClass.optInt("studiedMinutes", 0);
                            if (mins > clazz.optInt("studiedMinutes", 0)) {
                                StudyTools.put(clazz, "studiedMinutes", mins);
                                changed = true;
                            }
                            if (changed) r.studyImported++;
                            else r.studySkipped++;
                        }
                        classIdMap.put(StudyTools.str(srcClass, "id"),
                                StudyTools.str(clazz, "id"));
                    }
                    StudyTools.put(topic, "classes",
                            StudyTools.toArray(classes));
                }
                StudyTools.put(subject, "topics", StudyTools.toArray(topics));
            }
            StudyTools.put(course, "subjects", StudyTools.toArray(subjects));
        }
        StudyTools.save(c, StudyTools.T_COURSES, courses);
    }

    private static void copySchedule(JSONObject src, JSONObject dst) {
        if (StudyTools.hasTime(src, "deadlineMillis")) {
            StudyTools.put(dst, "deadlineMillis",
                    StudyTools.lng(src, "deadlineMillis"));
        }
        if (StudyTools.hasTime(src, "alertMillis")) {
            StudyTools.put(dst, "alertMillis",
                    StudyTools.lng(src, "alertMillis"));
        }
    }

    private static void mergeCards(Context c, Parsed p, Result r) {
        List<JSONObject> cards = StudyTools.cards(c);
        Set<String> seen = new HashSet<>();
        for (JSONObject card : cards) seen.add(cardKey(card));
        for (JSONObject src : p.cards) {
            if (seen.contains(cardKey(src))) {
                r.cardsSkipped++;
            } else {
                JSONObject card = StudyTools.obj();
                StudyTools.put(card, "id", StudyTools.newId());
                StudyTools.put(card, "front", StudyTools.str(src, "front"));
                StudyTools.put(card, "back", StudyTools.str(src, "back"));
                StudyTools.put(card, "locked",
                        src.optBoolean("locked", false));
                StudyTools.put(card, "repeatStage",
                        src.optInt("repeatStage", 0));
                if (StudyTools.hasTime(src, "nextDueMillis")) {
                    StudyTools.put(card, "nextDueMillis",
                            StudyTools.lng(src, "nextDueMillis"));
                }
                StudyTools.put(card, "deck", StudyTools.str(src, "deck"));
                if (StudyTools.hasTime(src, "masteredAtMillis")) {
                    StudyTools.put(card, "masteredAtMillis",
                            StudyTools.lng(src, "masteredAtMillis"));
                }
                cards.add(card);
                seen.add(cardKey(card));
                r.cardsImported++;
            }
        }
        StudyTools.save(c, StudyTools.T_CARDS, cards);
    }

    private static String cardKey(JSONObject card) {
        return StudyTools.str(card, "front") + "\0"
                + StudyTools.str(card, "back") + "\0"
                + StudyTools.str(card, "deck");
    }

    private static void mergeGoals(Context c, Parsed p, Result r) {
        List<JSONObject> goals = StudyTools.goals(c);
        Set<String> titles = new HashSet<>();
        for (JSONObject g : goals) {
            titles.add(StudyTools.str(g, "title").trim().toLowerCase());
        }
        for (JSONObject src : p.goals) {
            String key = StudyTools.str(src, "title").trim().toLowerCase();
            if (titles.contains(key)) {
                r.goalsSkipped++;
            } else {
                JSONObject g = StudyTools.obj();
                copyAll(src, g);
                StudyTools.put(g, "id", StudyTools.newId());
                goals.add(g);
                titles.add(key);
                r.goalsImported++;
            }
        }
        StudyTools.save(c, StudyTools.T_GOALS, goals);
    }

    private static Map<String, String> mergeTasks(Context c, Parsed p,
                                                  Result r) {
        Map<String, String> idMap = new HashMap<>();
        List<JSONObject> tasks = StudyTools.tasks(c);
        Map<String, JSONObject> byKey = new HashMap<>();
        for (JSONObject t : tasks) byKey.put(taskKey(t), t);
        for (JSONObject src : p.tasks) {
            JSONObject existing = byKey.get(taskKey(src));
            if (existing != null) {
                idMap.put(StudyTools.str(src, "id"),
                        StudyTools.str(existing, "id"));
                r.tasksSkipped++;
            } else {
                JSONObject t = StudyTools.obj();
                copyAll(src, t);
                StudyTools.put(t, "id", StudyTools.newId());
                tasks.add(t);
                byKey.put(taskKey(t), t);
                idMap.put(StudyTools.str(src, "id"),
                        StudyTools.str(t, "id"));
                r.tasksImported++;
            }
        }
        StudyTools.save(c, StudyTools.T_TASKS, tasks);
        return idMap;
    }

    private static String taskKey(JSONObject t) {
        return StudyTools.str(t, "text").trim().toLowerCase() + "\0"
                + StudyTools.lng(t, "dueMillis");
    }

    private static Map<String, String> mergePresets(Context c, Parsed p,
                                                    Result r) {
        Map<String, String> idMap = new HashMap<>();
        List<JSONObject> presets = StudyTools.presets(c);
        Map<String, JSONObject> byKey = new HashMap<>();
        for (JSONObject preset : presets) byKey.put(presetKey(preset), preset);
        for (JSONObject src : p.presets) {
            JSONObject existing = byKey.get(presetKey(src));
            if (existing != null) {
                idMap.put(StudyTools.str(src, "id"),
                        StudyTools.str(existing, "id"));
                r.presetsSkipped++;
            } else {
                JSONObject preset = StudyTools.obj();
                copyAll(src, preset);
                StudyTools.put(preset, "id", StudyTools.newId());
                presets.add(preset);
                byKey.put(presetKey(preset), preset);
                idMap.put(StudyTools.str(src, "id"),
                        StudyTools.str(preset, "id"));
                r.presetsImported++;
            }
        }
        StudyTools.save(c, StudyTools.T_PRESETS, presets);
        // Mark seeded so defaults never reappear after an import.
        new AppDb(c).setSetting("focus_presets_seeded", "1");
        return idMap;
    }

    private static String presetKey(JSONObject preset) {
        return StudyTools.str(preset, "name").trim().toLowerCase() + "\0"
                + preset.optInt("durationMinutes", 0);
    }

    private static void mergeSessions(Context c, Parsed p, Result r,
                                      Map<String, String> classIdMap,
                                      Map<String, String> presetIdMap) {
        List<JSONObject> sessions = StudyTools.sessions(c);
        Set<String> seen = new HashSet<>();
        for (JSONObject s : sessions) seen.add(sessionKey(s));
        for (JSONObject src : p.sessions) {
            if (seen.contains(sessionKey(src))) {
                r.sessionsSkipped++;
                continue;
            }
            JSONObject s = StudyTools.obj();
            copyAll(src, s);
            StudyTools.put(s, "id", StudyTools.newId());
            String presetId = StudyTools.str(src, "presetId");
            if (!presetId.isEmpty()) {
                String mapped = presetIdMap.get(presetId);
                if (mapped != null) StudyTools.put(s, "presetId", mapped);
                else StudyTools.put(s, "presetId", null);
            }
            String taskId = StudyTools.str(src, "studyTaskId");
            if (!taskId.isEmpty()) {
                String mapped = classIdMap.get(taskId);
                if (mapped != null) StudyTools.put(s, "studyTaskId", mapped);
                else StudyTools.put(s, "studyTaskId", null);
            }
            sessions.add(s);
            seen.add(sessionKey(s));
            r.sessionsImported++;
        }
        // Keep the newest 500 by start time.
        java.util.Collections.sort(sessions,
                new java.util.Comparator<JSONObject>() {
                    @Override
                    public int compare(JSONObject a, JSONObject b) {
                        long x = StudyTools.lng(a, "startedAtMillis");
                        long y = StudyTools.lng(b, "startedAtMillis");
                        return x < y ? -1 : (x == y ? 0 : 1);
                    }
                });
        while (sessions.size() > 500) sessions.remove(0);
        StudyTools.save(c, StudyTools.T_SESSIONS, sessions);
    }

    private static String sessionKey(JSONObject s) {
        return StudyTools.lng(s, "startedAtMillis") + "\0"
                + s.optInt("durationMinutes", 0);
    }

    private static void copyAll(JSONObject src, JSONObject dst) {
        java.util.Iterator<String> keys = src.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            StudyTools.put(dst, k, src.opt(k));
        }
    }
}
