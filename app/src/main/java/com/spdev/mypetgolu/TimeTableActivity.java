package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Time Table (Batch 4): create, edit, AI-improve and delete study
 * time tables; mark entries/tasks complete; see productivity
 * (completion %, today, last 7 days, completion streak). A table can
 * be attached in any Chat from the + button there. Everything is
 * stored in AppDb and rides along in the normal backup.
 */
public class TimeTableActivity extends Activity {

    private static final String[] DAYS =
            {"Daily", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};

    private AppDb db;
    private LinearLayout body;
    private boolean destroyed = false;
    private boolean improving = false;
    private ProgressDialog improveProgress;
    /** Selected table id, -1 = show the list of tables. */
    private long selectedId = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        db = new AppDb(this);
        selectedId = getIntent().getLongExtra("timetable_id", -1);

        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "Time Table"), Ui.matchWrap());
        ScrollView sv = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 12), Ui.dp(this, 8),
                Ui.dp(this, 12), Ui.dp(this, 16));
        sv.addView(body, Ui.matchWrap());
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (body != null) refresh();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        dismissImproveProgress();
        super.onDestroy();
    }

    private void dismissImproveProgress() {
        if (improveProgress != null) {
            try { improveProgress.dismiss(); } catch (Exception ignored) { }
            improveProgress = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (selectedId > 0 && getIntent().getLongExtra("timetable_id", -1) <= 0) {
            selectedId = -1;
            refresh();
            return;
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ UI

    private void refresh() {
        if (body == null || destroyed) return;
        body.removeAllViews();
        body.addView(productivityCard(), Ui.matchWrap());
        if (selectedId > 0 && db.getTimeTable(selectedId) != null) {
            buildDetail(db.getTimeTable(selectedId));
        } else {
            selectedId = -1;
            buildList();
        }
    }

    /** Completion %, today, last 7 days and streak across all tables. */
    private LinearLayout productivityCard() {
        List<AppDb.TimeTableEntry> all = db.listAllTimeTableEntries();
        int total = all.size();
        int done = 0;
        int todayTotal = 0;
        int todayDone = 0;
        int weekDone = 0;
        String today = todayDay();
        long now = System.currentTimeMillis();
        Set<Long> doneDays = new HashSet<>();
        for (AppDb.TimeTableEntry e : all) {
            if (e.done) done++;
            String day = AppDb.normalizeDay(e.day);
            if ("Daily".equals(day) || today.equals(day)) {
                todayTotal++;
                if (e.done) todayDone++;
            }
            if (e.doneAt > 0) {
                if (now - e.doneAt <= 7L * 24L * 60L * 60L * 1000L) weekDone++;
                doneDays.add(dayStart(e.doneAt));
            }
        }
        int pct = total == 0 ? 0 : Math.round(done * 100f / total);
        int streak = 0;
        long cursor = dayStart(now);
        if (!doneDays.contains(cursor)) cursor -= 24L * 60L * 60L * 1000L;
        while (doneDays.contains(cursor)) {
            streak++;
            cursor -= 24L * 60L * 60L * 1000L;
        }

        LinearLayout card = Ui.card(this);
        TextView title = new TextView(this);
        title.setText("My productivity");
        title.setTextSize(16f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.INK);
        card.addView(title, Ui.matchWrap());
        TextView stats = new TextView(this);
        stats.setText(total == 0
                ? "No entries yet. Make a time table and tick entries "
                        + "complete as you study."
                : "Completed: " + done + " / " + total + "  (" + pct + "%)\n"
                        + "Today (" + today + "): " + todayDone + " / "
                        + todayTotal + " done\n"
                        + "Last 7 days: " + weekDone + " completed\n"
                        + "Completion streak: " + streak
                        + (streak == 1 ? " day" : " days"));
        stats.setTextSize(14f);
        stats.setTextColor(Ui.MUTED);
        stats.setPadding(0, Ui.dp(this, 4), 0, 0);
        card.addView(stats, Ui.matchWrap());
        return card;
    }

    private static String todayDay() {
        int d = Calendar.getInstance().get(Calendar.DAY_OF_WEEK);
        String[] names = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};
        return names[Math.max(0, Math.min(6, d - 1))];
    }

    private static long dayStart(long millis) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(millis);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private void buildList() {
        body.addView(Ui.section(this, "My time tables"), Ui.matchWrap());
        List<AppDb.TimeTable> tables = db.listTimeTables();
        if (tables.isEmpty()) {
            body.addView(Ui.empty(this, "No time table yet.\n"
                    + "Tap \"New time table\" and plan your study day."),
                    Ui.matchWrap());
        }
        for (final AppDb.TimeTable t : tables) {
            List<AppDb.TimeTableEntry> entries = db.listTimeTableEntries(t.id);
            int done = 0;
            for (AppDb.TimeTableEntry e : entries) if (e.done) done++;
            LinearLayout card = Ui.card(this);
            TextView tv = new TextView(this);
            tv.setText(t.title);
            tv.setTextSize(16f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setTextColor(Ui.INK);
            card.addView(tv, Ui.matchWrap());
            TextView sub = new TextView(this);
            int pct = entries.isEmpty() ? 0
                    : Math.round(done * 100f / entries.size());
            sub.setText(entries.size() + " entries  •  " + done
                    + " done (" + pct + "%)"
                    + (t.note == null || t.note.isEmpty() ? "" : "\n" + t.note));
            sub.setTextSize(13f);
            sub.setTextColor(Ui.MUTED);
            sub.setPadding(0, Ui.dp(this, 3), 0, 0);
            card.addView(sub, Ui.matchWrap());
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedId = t.id;
                    refresh();
                }
            });
            LinearLayout.LayoutParams lp = Ui.matchWrap();
            lp.topMargin = Ui.dp(this, 8);
            body.addView(card, lp);
        }
        TextView newBtn = Ui.button(this, "+ New time table", Ui.ACCENT);
        newBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editTimeTable(null);
            }
        });
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(this, 14);
        body.addView(newBtn, lp);
        TextView hint = new TextView(this);
        hint.setText("Tip: attach a time table in any Chat with the + "
                + "button, then ask Golu about your plan.");
        hint.setTextSize(12f);
        hint.setTextColor(Ui.MUTED);
        hint.setPadding(Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4), 0);
        body.addView(hint, Ui.matchWrap());
    }

    private void buildDetail(final AppDb.TimeTable t) {
        TextView back = Ui.chip(this, "< All time tables", false);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectedId = -1;
                refresh();
            }
        });
        LinearLayout.LayoutParams blp = Ui.wrapWrap();
        blp.topMargin = Ui.dp(this, 10);
        body.addView(back, blp);

        body.addView(Ui.section(this, t.title), Ui.matchWrap());
        if (t.note != null && !t.note.isEmpty()) {
            TextView note = new TextView(this);
            note.setText(t.note);
            note.setTextSize(13f);
            note.setTextColor(Ui.MUTED);
            note.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), Ui.dp(this, 4));
            body.addView(note, Ui.matchWrap());
        }

        List<AppDb.TimeTableEntry> entries = db.listTimeTableEntries(t.id);
        if (entries.isEmpty()) {
            body.addView(Ui.empty(this, "No entries yet.\n"
                    + "Add your first study block below."), Ui.matchWrap());
        }
        for (String day : DAYS) {
            boolean header = false;
            for (final AppDb.TimeTableEntry e : entries) {
                if (!day.equals(AppDb.normalizeDay(e.day))) continue;
                if (!header) {
                    body.addView(Ui.section(this, dayLabel(day)), Ui.matchWrap());
                    header = true;
                }
                body.addView(entryCard(t, e), Ui.matchWrap());
            }
        }

        TextView addBtn = Ui.button(this, "+ Add entry / task", Ui.GREEN);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editEntry(t, null);
            }
        });
        body.addView(addBtn, topLp(14));

        LinearLayout row1 = buttonRow(
                "Improve with AI", Ui.ACCENT, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        improveWithAi(t);
                    }
                },
                "Edit table", Ui.BLUE, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        editTimeTable(t);
                    }
                });
        body.addView(row1, topLp(8));

        LinearLayout row2 = buttonRow(
                "Reset done marks", Ui.BLUE, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Ui.confirm(TimeTableActivity.this,
                                "Start a fresh week?",
                                "All done marks in \"" + t.title
                                        + "\" will be cleared.",
                                new Ui.ConfirmCallback() {
                                    @Override
                                    public void onYes() {
                                        db.resetTimeTableDone(t.id);
                                        refresh();
                                    }
                                });
                    }
                },
                "Delete table", Ui.RED, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Ui.confirm(TimeTableActivity.this,
                                "Delete time table?",
                                "Delete \"" + t.title
                                        + "\" and all its entries?",
                                new Ui.ConfirmCallback() {
                                    @Override
                                    public void onYes() {
                                        db.deleteTimeTable(t.id);
                                        selectedId = -1;
                                        refresh();
                                    }
                                });
                    }
                });
        body.addView(row2, topLp(8));
    }

    private LinearLayout entryCard(final AppDb.TimeTable t,
                                   final AppDb.TimeTableEntry e) {
        LinearLayout card = Ui.card(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        final TextView check = new TextView(this);
        check.setText(e.done ? "☑" : "☐");
        check.setTextSize(24f);
        check.setTextColor(e.done ? Ui.GREEN : Ui.MUTED);
        check.setPadding(Ui.dp(this, 2), 0, Ui.dp(this, 10), 0);
        check.setContentDescription(e.done ? "Mark not complete"
                : "Mark complete");
        check.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                db.setTimeTableEntryDone(e.id, !e.done);
                if (!e.done) Stats.recordStudyDay(TimeTableActivity.this);
                refresh();
            }
        });
        row.addView(check, Ui.wrapWrap());

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView main = new TextView(this);
        StringBuilder b = new StringBuilder();
        if (e.startTime != null && !e.startTime.isEmpty()) {
            b.append(e.startTime);
            if (e.endTime != null && !e.endTime.isEmpty()) {
                b.append(" - ").append(e.endTime);
            }
            b.append("  ");
        }
        b.append(e.subject == null ? "Study" : e.subject);
        main.setText(b.toString());
        main.setTextSize(15f);
        main.setTypeface(Typeface.DEFAULT_BOLD);
        main.setTextColor(e.done ? Ui.MUTED : Ui.INK);
        texts.addView(main, Ui.matchWrap());
        if (e.task != null && !e.task.isEmpty()) {
            TextView task = new TextView(this);
            task.setText(e.task);
            task.setTextSize(13f);
            task.setTextColor(Ui.MUTED);
            texts.addView(task, Ui.matchWrap());
        }
        row.addView(texts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView edit = Ui.chip(this, "Edit", false);
        edit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editEntry(t, e);
            }
        });
        row.addView(edit, Ui.wrapWrap());
        card.addView(row, Ui.matchWrap());
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(this, 6);
        card.setLayoutParams(lp);
        return card;
    }

    private static String dayLabel(String day) {
        if ("Daily".equals(day)) return "Every day";
        if ("Mon".equals(day)) return "Monday";
        if ("Tue".equals(day)) return "Tuesday";
        if ("Wed".equals(day)) return "Wednesday";
        if ("Thu".equals(day)) return "Thursday";
        if ("Fri".equals(day)) return "Friday";
        if ("Sat".equals(day)) return "Saturday";
        return "Sunday";
    }

    private LinearLayout.LayoutParams topLp(int topDp) {
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(this, topDp);
        return lp;
    }

    private LinearLayout buttonRow(String l1, int c1, View.OnClickListener a1,
                                   String l2, int c2, View.OnClickListener a2) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView b1 = Ui.button(this, l1, c1);
        b1.setOnClickListener(a1);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.rightMargin = Ui.dp(this, 6);
        row.addView(b1, lp1);
        TextView b2 = Ui.button(this, l2, c2);
        b2.setOnClickListener(a2);
        row.addView(b2, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    // -------------------------------------------------------------- editing

    /** Create (t == null) or edit a table's title + note. */
    private void editTimeTable(final AppDb.TimeTable t) {
        final EditText titleEt = field("Title, e.g. Exam Week Plan",
                t == null ? "" : t.title);
        final EditText noteEt = field("Note (optional), e.g. SSC CHSL - 23 Dec",
                t == null ? "" : t.note);
        LinearLayout box = dialogBox(titleEt, noteEt);
        new AlertDialog.Builder(this)
                .setTitle(t == null ? "New time table" : "Edit time table")
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String title = titleEt.getText().toString().trim();
                        if (title.isEmpty()) title = "My Time Table";
                        String note = noteEt.getText().toString().trim();
                        if (t == null) {
                            selectedId = db.createTimeTable(title, note);
                        } else {
                            db.updateTimeTable(t.id, title, note);
                        }
                        refresh();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Add (e == null) or edit one entry; edit also offers Delete. */
    private void editEntry(final AppDb.TimeTable t,
                           final AppDb.TimeTableEntry e) {
        final EditText dayEt = field("Day: Daily, Mon, Tue, Wed, Thu, Fri, Sat, Sun",
                e == null ? "Daily" : e.day);
        final EditText startEt = field("Start time, e.g. 6:00 AM",
                e == null ? "" : e.startTime);
        final EditText endEt = field("End time, e.g. 7:30 AM",
                e == null ? "" : e.endTime);
        final EditText subjectEt = field("Subject, e.g. Maths",
                e == null ? "" : e.subject);
        final EditText taskEt = field("Task (optional), e.g. Chapter 5 practice",
                e == null ? "" : e.task);
        LinearLayout box = dialogBox(dayEt, startEt, endEt, subjectEt, taskEt);
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(e == null ? "Add entry" : "Edit entry")
                .setView(box)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String subject = subjectEt.getText().toString().trim();
                        if (subject.isEmpty()) {
                            Ui.toast(TimeTableActivity.this,
                                    "Subject likho, e.g. Maths");
                            return;
                        }
                        if (e == null) {
                            db.addTimeTableEntry(t.id,
                                    dayEt.getText().toString(),
                                    startEt.getText().toString(),
                                    endEt.getText().toString(), subject,
                                    taskEt.getText().toString());
                        } else {
                            db.updateTimeTableEntry(e.id,
                                    dayEt.getText().toString(),
                                    startEt.getText().toString(),
                                    endEt.getText().toString(), subject,
                                    taskEt.getText().toString());
                        }
                        refresh();
                    }
                })
                .setNegativeButton("Cancel", null);
        if (e != null) {
            b.setNeutralButton("Delete", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface d, int w) {
                    db.deleteTimeTableEntry(e.id);
                    refresh();
                }
            });
        }
        b.show();
    }

    private EditText field(String hint, String initial) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(initial == null ? "" : initial);
        et.setTextSize(15f);
        et.setTextColor(Ui.INK);
        et.setSingleLine(true);
        return et;
    }

    private LinearLayout dialogBox(EditText... fields) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 8),
                Ui.dp(this, 16), Ui.dp(this, 4));
        for (EditText et : fields) box.addView(et, Ui.matchWrap());
        ScrollView sv = new ScrollView(this);
        sv.addView(box, Ui.matchWrap());
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(sv, Ui.matchWrap());
        return wrap;
    }

    // ------------------------------------------------------------ AI improve

    /**
     * Asks the Time Table Maker model/key (its own selector in
     * Settings, default gemini-3.5-flash-lite) to improve this table
     * and, only after the student confirms the preview, replaces its
     * entries. Every failure is a dialog, never a silent crash.
     */
    private void improveWithAi(final AppDb.TimeTable t) {
        if (improving) return;
        String key = Prefs.getTaskApiKey(this, Prefs.TASK_TIMETABLE);
        if (key == null || key.trim().isEmpty()) {
            Ui.toast(this, "Add your Gemini API key in Settings first");
            return;
        }
        final List<AppDb.TimeTableEntry> current = db.listTimeTableEntries(t.id);
        Ui.longInput(this, "Improve with AI",
                "Anything Golu should know? e.g. Maths weak hai, school 8-2, "
                        + "exam 23 Dec. (optional)",
                "", new Ui.InputCallback() {
                    @Override
                    public void onInput(String wishes) {
                        requestImprove(t, current, wishes);
                    }
                });
    }

    private void requestImprove(final AppDb.TimeTable t,
                                List<AppDb.TimeTableEntry> current,
                                String wishes) {
        improving = true;
        final String model = Prefs.getTaskModel(this, Prefs.TASK_TIMETABLE);
        final String apiKey = Prefs.getTaskApiKey(this, Prefs.TASK_TIMETABLE);
        if (model == null || model.trim().isEmpty()
                || apiKey == null || apiKey.trim().isEmpty()) {
            improving = false;
            Ui.showErrorDialog(this, "Time Table AI not set up",
                    "No model/API key for Time Table Maker. "
                            + "Pick one in Settings > AI models (per task).");
            return;
        }
        improveProgress = new ProgressDialog(this);
        improveProgress.setTitle("Improve with AI");
        improveProgress.setMessage(Prefs.getBuddyName(this)
                + " is improving your table with " + model + "...");
        improveProgress.setCancelable(false);
        try { improveProgress.show(); } catch (Exception ignored) { }
        StringBuilder prompt = new StringBuilder();
        prompt.append("Improve this student's study time table. Keep it ")
                .append("realistic for a school/college student: sleep, ")
                .append("breaks and revision included, weak subjects get ")
                .append("more time, no impossible hours.\n\n");
        prompt.append(db.timeTableText(t.id));
        if (wishes != null && !wishes.trim().isEmpty()) {
            prompt.append("\nStudent's wishes: ").append(wishes.trim()).append('\n');
        }
        if (current.isEmpty()) {
            prompt.append("\nThe table is empty: create a sensible starter ")
                    .append("daily study table.\n");
        }
        prompt.append("\nReply with ONLY a JSON array, no markdown, like ")
                .append("[{\"day\":\"Daily\",\"start\":\"6:00 AM\",")
                .append("\"end\":\"7:00 AM\",\"subject\":\"Maths\",")
                .append("\"task\":\"Practice\"}]. ")
                .append("day is one of Daily, Mon, Tue, Wed, Thu, Fri, Sat, Sun. ")
                .append("At most 40 entries.");
        GeminiClient.generateSimple(apiKey, model,
                "You are a study planner. Reply with JSON only, no extra text.",
                prompt.toString(), true, new GeminiClient.Callback() {
                    @Override
                    public void onOk(String reply) {
                        improving = false;
                        dismissImproveProgress();
                        if (destroyed) return;
                        try {
                            showImprovePreview(t, reply);
                        } catch (Exception e) {
                            Ui.showErrorDialog(TimeTableActivity.this,
                                    "Time Table AI failed",
                                    "Model: " + model + "\n"
                                            + (e.getMessage() == null
                                            ? e.toString() : e.getMessage()));
                        }
                    }

                    private void showImprovePreview(
                            final AppDb.TimeTable t, String reply) {
                        final List<AppDb.TimeTableEntry> proposed =
                                parseImproveReply(reply);
                        if (proposed.isEmpty()) {
                            Ui.showText(TimeTableActivity.this,
                                    "AI suggestion",
                                    reply == null ? "(empty reply)" : reply);
                            return;
                        }
                        StringBuilder preview = new StringBuilder();
                        for (AppDb.TimeTableEntry e : proposed) {
                            preview.append(e.day).append("  ");
                            if (!e.startTime.isEmpty()) {
                                preview.append(e.startTime);
                                if (!e.endTime.isEmpty()) {
                                    preview.append(" - ").append(e.endTime);
                                }
                                preview.append("  ");
                            }
                            preview.append(e.subject);
                            if (!e.task.isEmpty()) {
                                preview.append(" - ").append(e.task);
                            }
                            preview.append('\n');
                        }
                        Ui.confirm(TimeTableActivity.this,
                                "Use this improved table?",
                                preview.toString()
                                        + "\nThis replaces the entries of \""
                                        + t.title + "\" (done marks reset).",
                                new Ui.ConfirmCallback() {
                                    @Override
                                    public void onYes() {
                                        db.replaceTimeTableEntries(t.id, proposed);
                                        Ui.toast(TimeTableActivity.this,
                                                "Time table improved");
                                        refresh();
                                    }
                                });
                    }

                    @Override
                    public void onError(String message) {
                        improving = false;
                        dismissImproveProgress();
                        if (destroyed) return;
                        Ui.showErrorDialog(TimeTableActivity.this,
                                "Gemini error", message);
                    }
                });
    }

    private static List<AppDb.TimeTableEntry> parseImproveReply(String reply) {
        List<AppDb.TimeTableEntry> out = new ArrayList<>();
        if (reply == null) return out;
        int start = reply.indexOf('[');
        int end = reply.lastIndexOf(']');
        if (start < 0 || end <= start) return out;
        try {
            JSONArray arr = new JSONArray(reply.substring(start, end + 1));
            for (int i = 0; i < arr.length() && out.size() < 40; i++) {
                JSONObject o = arr.getJSONObject(i);
                String subject = o.optString("subject", "").trim();
                if (subject.isEmpty()) continue;
                AppDb.TimeTableEntry e = new AppDb.TimeTableEntry();
                e.day = AppDb.normalizeDay(o.optString("day", "Daily"));
                e.startTime = o.optString("start",
                        o.optString("startTime", "")).trim();
                e.endTime = o.optString("end",
                        o.optString("endTime", "")).trim();
                e.subject = subject;
                e.task = o.optString("task", "").trim();
                out.add(e);
            }
        } catch (Exception ignored) {
            return new ArrayList<>();
        }
        return out;
    }
}
