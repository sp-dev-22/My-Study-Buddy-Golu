package com.spdev.mypetgolu;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Progress (Batch 5, from SP Launcher): a 7-day window (-3..+3
 * days) with done/total bars for Study Tasks, Reminders, Checklist,
 * Study Popups and Focus (+minutes), a Focus subject breakdown,
 * and the existing Golu Stats summary on the same screen. Tap a
 * row to open that feature. Derived only - no own store.
 */
public class ProgressActivity extends Activity {

    private boolean destroyed = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    private void refresh() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<JSONObject> courses = StudyTools.courses(
                        ProgressActivity.this);
                final List<JSONObject> cards = StudyTools.cards(
                        ProgressActivity.this);
                final List<JSONObject> tasks = StudyTools.tasks(
                        ProgressActivity.this);
                final List<JSONObject> sessions = StudyTools.sessions(
                        ProgressActivity.this);
                final Stats.Data stats = Stats.load(ProgressActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        buildUi(courses, cards, tasks, sessions, stats);
                    }
                });
            }
        }).start();
    }

    private void buildUi(List<JSONObject> courses, List<JSONObject> cards,
                         List<JSONObject> tasks, List<JSONObject> sessions,
                         Stats.Data stats) {
        LinearLayout body = ToolUi.scaffold(this, "Progress");
        long today = StudyTools.dayStart(System.currentTimeMillis());

        LinearLayout statsCard = ToolUi.card(this);
        statsCard.addView(ToolUi.text(this, "Golu Stats", 15f, true, Ui.INK),
                Ui.matchWrap());
        statsCard.addView(ToolUi.text(this,
                "Streak " + stats.streak + " day(s)  •  Quizzes "
                        + stats.quizzes + "  •  Correct " + stats.correct
                        + "  •  Wrong " + stats.wrong + "  •  Accuracy "
                        + stats.accuracy() + "%", 13f, false, Ui.MUTED),
                Ui.matchWrap());
        statsCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(ProgressActivity.this,
                        StatsActivity.class));
            }
        });
        body.addView(statsCard, Ui.matchWrap());

        body.addView(ToolUi.intro(this,
                "Last 3 days, today, next 3 days. Tap a row to open it."),
                Ui.matchWrap());

        for (int offset = -3; offset <= 3; offset++) {
            long day = today + offset * StudyTools.DAY_MS;
            boolean isToday = offset == 0;
            LinearLayout card = ToolUi.card(this);
            card.addView(ToolUi.text(this,
                    (isToday ? "Today — " : "") + StudyTools.fmtDay(day),
                    15f, true, isToday ? Ui.ACCENT_DARK : Ui.INK),
                    Ui.matchWrap());

            int[] study = studyCounts(courses, day);
            card.addView(row("Study Tasks", study[0], study[1], "",
                    StudyManagerActivity.class), Ui.matchWrap());
            int[] reminders = reminderCounts(day);
            card.addView(row("Reminders", reminders[0], reminders[1], "",
                    RemindersActivity.class), Ui.matchWrap());
            int[] checklist = checklistCounts(tasks, day, isToday);
            card.addView(row("Checklist", checklist[0], checklist[1], "",
                    ChecklistActivity.class), Ui.matchWrap());
            int[] popups = popupCounts(cards, day, isToday);
            card.addView(row("Study Popups", popups[0], popups[1], "",
                    StudyPopupsActivity.class), Ui.matchWrap());
            int[] focus = focusCounts(sessions, day);
            card.addView(row("Focus", focus[0], focus[1],
                    focus[2] + " min", FocusActivity.class), Ui.matchWrap());
            body.addView(card, Ui.matchWrap());
        }

        // Focus subject breakdown (completed minutes, all time)
        Map<String, Integer> bySubject = new LinkedHashMap<>();
        for (JSONObject s : sessions) {
            if (!s.optBoolean("completed", false)) continue;
            String subject = StudyTools.str(s, "subject");
            if (subject.isEmpty()) subject = "(no subject)";
            Integer cur = bySubject.get(subject);
            bySubject.put(subject, (cur == null ? 0 : cur)
                    + s.optInt("durationMinutes", 0));
        }
        body.addView(Ui.section(this, "Focus by subject"));
        if (bySubject.isEmpty()) {
            body.addView(Ui.empty(this, "No completed focus sessions yet."),
                    Ui.matchWrap());
        } else {
            int max = 1;
            for (int v : bySubject.values()) max = Math.max(max, v);
            LinearLayout card = ToolUi.card(this);
            for (Map.Entry<String, Integer> e : bySubject.entrySet()) {
                card.addView(ToolUi.text(this,
                        e.getKey() + " — " + e.getValue() + " min",
                        13f, false, Ui.INK), Ui.matchWrap());
                card.addView(ToolUi.bar(this, e.getValue(), max, Ui.BLUE),
                        Ui.matchWrap());
            }
            body.addView(card, Ui.matchWrap());
        }
    }

    private LinearLayout row(String label, int done, int total, String extra,
                             final Class<?> target) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, Ui.dp(this, 8), 0, 0);
        box.addView(ToolUi.text(this,
                label + "  " + done + "/" + total
                        + (extra.isEmpty() ? "" : "  •  " + extra),
                13f, false, Ui.INK), Ui.matchWrap());
        box.addView(ToolUi.bar(this, done, total, Ui.ACCENT), Ui.matchWrap());
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(ProgressActivity.this, target));
            }
        });
        return box;
    }

    private int[] studyCounts(List<JSONObject> courses, long day) {
        int done = 0, total = 0;
        for (JSONObject[] ref : StudyTools.allClasses(courses)) {
            long deadline = StudyTools.lng(ref[3], "deadlineMillis");
            long completedAt = StudyTools.lng(ref[3], "completedAtMillis");
            boolean completedThatDay = StudyTools.sameDay(completedAt, day);
            if (StudyTools.sameDay(deadline, day) || completedThatDay) total++;
            if (completedThatDay) done++;
        }
        return new int[]{done, total};
    }

    private int[] reminderCounts(long day) {
        int done = 0, total = 0;
        long now = System.currentTimeMillis();
        for (Skills.Reminder r : Prefs.getCustomReminders(this)) {
            if (StudyTools.sameDay(r.triggerMillis, day)) {
                total++;
                if (r.triggerMillis <= now) done++;
            }
        }
        return new int[]{done, total};
    }

    private int[] checklistCounts(List<JSONObject> tasks, long day,
                                  boolean isToday) {
        int done = 0, total = 0;
        for (JSONObject t : tasks) {
            long due = StudyTools.lng(t, "dueMillis");
            long completedAt = StudyTools.lng(t, "completedAtMillis");
            boolean completedThatDay = StudyTools.sameDay(completedAt, day);
            boolean counts = StudyTools.sameDay(due, day) || completedThatDay
                    || (isToday && due == 0
                    && !t.optBoolean("isCompleted", false));
            if (counts) total++;
            if (completedThatDay) done++;
        }
        return new int[]{done, total};
    }

    private int[] popupCounts(List<JSONObject> cards, long day,
                              boolean isToday) {
        int done = 0, total = 0;
        for (JSONObject card : cards) {
            long due = StudyTools.lng(card, "nextDueMillis");
            long masteredAt = StudyTools.lng(card, "masteredAtMillis");
            boolean masteredThatDay = StudyTools.sameDay(masteredAt, day);
            boolean counts = StudyTools.sameDay(due, day) || masteredThatDay
                    || (isToday && due == 0
                    && !card.optBoolean("locked", false));
            if (counts) total++;
            if (masteredThatDay) done++;
        }
        return new int[]{done, total};
    }

    /** {done, total, completedMinutes} for the day. */
    private int[] focusCounts(List<JSONObject> sessions, long day) {
        int done = 0, total = 0, minutes = 0;
        for (JSONObject s : sessions) {
            if (StudyTools.sameDay(StudyTools.lng(s, "startedAtMillis"), day)) {
                total++;
            }
            if (s.optBoolean("completed", false)
                    && StudyTools.sameDay(StudyTools.lng(s, "endedAtMillis"),
                    day)) {
                done++;
                minutes += s.optInt("durationMinutes", 0);
            }
        }
        return new int[]{done, total, minutes};
    }
}
