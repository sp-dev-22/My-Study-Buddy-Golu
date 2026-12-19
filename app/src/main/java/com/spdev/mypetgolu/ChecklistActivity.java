package com.spdev.mypetgolu;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Checklist (Batch 5, from SP Launcher Tasks): add, tick, edit
 * (priority / due / reminder / repeat), delete, reorder, and pick
 * up to 3 "Today" tasks. Reminder notifications have Done /
 * Snooze 10m / Snooze 1h. Due date alone never alarms. Checklist
 * here and in SP Launcher are separate - importing brings a copy,
 * there is no live sync.
 */
public class ChecklistActivity extends Activity {

    private List<JSONObject> tasks = new ArrayList<>();
    private List<String> picks = new ArrayList<>();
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
                final List<JSONObject> loaded = StudyTools.tasks(
                        ChecklistActivity.this);
                final List<String> loadedPicks = StudyTools.todayPicks(
                        ChecklistActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        tasks = loaded;
                        picks = loadedPicks;
                        buildUi();
                    }
                });
            }
        }).start();
    }

    private void saveAndRefresh() {
        StudyTools.save(this, StudyTools.T_TASKS, tasks);
        StudyTools.saveTodayPicks(this, picks);
        StudyTools.scheduleChecklistAlarms(this);
        buildUi();
    }

    private void buildUi() {
        LinearLayout body = ToolUi.scaffold(this, "Checklist");
        int open = 0;
        for (JSONObject t : tasks) {
            if (!t.optBoolean("isCompleted", false)) open++;
        }
        body.addView(ToolUi.intro(this,
                open + " open task(s). Tap a task to tick it. "
                        + "Pick up to 3 as Today's tasks (★). Checklist "
                        + "here and in SP Launcher are separate - "
                        + "importing brings a copy, no live sync."),
                Ui.matchWrap());
        body.addView(ToolUi.bigButton(this, "+ Add task", Ui.GREEN,
                new ToolUi.Action() {
                    @Override
                    public void run() {
                        Ui.input(ChecklistActivity.this, "Add task",
                                "Task", "", new Ui.InputCallback() {
                                    @Override
                                    public void onInput(String text) {
                                        if (text == null || text.isEmpty()) return;
                                        JSONObject t = StudyTools.obj();
                                        StudyTools.put(t, "id",
                                                StudyTools.newId());
                                        StudyTools.put(t, "text", text);
                                        StudyTools.put(t, "isCompleted", false);
                                        StudyTools.put(t, "repeat", "NONE");
                                        StudyTools.put(t, "priority", "NONE");
                                        tasks.add(t);
                                        saveAndRefresh();
                                    }
                                });
                    }
                }));
        if (tasks.isEmpty()) {
            body.addView(Ui.empty(this, "No tasks yet."), Ui.matchWrap());
            return;
        }
        // Today's picks first
        List<JSONObject> ordered = new ArrayList<>();
        for (String id : picks) {
            JSONObject t = StudyTools.findById(tasks, id);
            if (t != null) ordered.add(t);
        }
        for (JSONObject t : tasks) if (!ordered.contains(t)) ordered.add(t);
        for (JSONObject task : ordered) {
            body.addView(taskCard(task), Ui.matchWrap());
        }
    }

    private LinearLayout taskCard(final JSONObject task) {
        LinearLayout card = ToolUi.card(this);
        boolean done = task.optBoolean("isCompleted", false);
        boolean picked = picks.contains(StudyTools.str(task, "id"));
        String priority = StudyTools.str(task, "priority");
        String label = (done ? "☑ " : "☐ ")
                + (picked ? "★ " : "")
                + StudyTools.str(task, "text")
                + ("NONE".equals(priority) || priority.isEmpty()
                ? "" : "  [" + priority + "]");
        TextView tv = ToolUi.text(this, label, 15f, false,
                done ? Ui.GREEN : Ui.INK);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean completing = !task.optBoolean("isCompleted", false);
                StudyTools.put(task, "isCompleted", completing);
                StudyTools.put(task, "completedAtMillis",
                        completing ? System.currentTimeMillis() : null);
                saveAndRefresh();
            }
        });
        card.addView(tv, Ui.matchWrap());
        StringBuilder sub = new StringBuilder();
        long due = StudyTools.lng(task, "dueMillis");
        long reminder = StudyTools.lng(task, "reminderMillis");
        if (due > 0) sub.append("Due ").append(StudyTools.fmtTime(due));
        if (reminder > 0) {
            if (sub.length() > 0) sub.append("  •  ");
            sub.append("Reminder ").append(StudyTools.fmtTime(reminder));
        }
        String repeat = StudyTools.str(task, "repeat");
        if (!"NONE".equals(repeat) && !repeat.isEmpty()) {
            if (sub.length() > 0) sub.append("  •  ");
            sub.append("Repeats ").append(repeat.toLowerCase());
        }
        if (sub.length() > 0) {
            card.addView(ToolUi.text(this, sub.toString(), 12f, false,
                    Ui.MUTED), Ui.matchWrap());
        }
        card.addView(ToolUi.chipRow(this,
                new String[]{picked ? "★ Today ✓" : "☆ Today", "Edit",
                        "↑", "↓", "Delete"},
                new ToolUi.Action[]{
                        new ToolUi.Action() {
                            @Override public void run() {
                                String id = StudyTools.str(task, "id");
                                if (picks.contains(id)) picks.remove(id);
                                else if (picks.size() < 3) picks.add(id);
                                else {
                                    Ui.toast(ChecklistActivity.this,
                                            "Today already has 3 tasks");
                                    return;
                                }
                                saveAndRefresh();
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() { editTask(task); }
                        },
                        new ToolUi.Action() {
                            @Override public void run() { move(task, -1); }
                        },
                        new ToolUi.Action() {
                            @Override public void run() { move(task, 1); }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                Ui.confirm(ChecklistActivity.this,
                                        "Delete task?",
                                        "Delete \"" + StudyTools.str(task, "text") + "\"?",
                                        new Ui.ConfirmCallback() {
                                            @Override
                                            public void onYes() {
                                                tasks.remove(task);
                                                picks.remove(StudyTools.str(
                                                        task, "id"));
                                                saveAndRefresh();
                                            }
                                        });
                            }
                        }}), Ui.matchWrap());
        return card;
    }

    private void move(JSONObject task, int dir) {
        int i = tasks.indexOf(task);
        int j = i + dir;
        if (i < 0 || j < 0 || j >= tasks.size()) return;
        tasks.remove(i);
        tasks.add(j, task);
        saveAndRefresh();
    }

    private void editTask(final JSONObject task) {
        ToolUi.options(this, StudyTools.str(task, "text"),
                new String[]{"Rename", "Priority", "Set due date",
                        "Clear due date", "Set reminder", "Clear reminder",
                        "Repeat"},
                new ToolUi.Action[]{
                        new ToolUi.Action() {
                            @Override public void run() {
                                Ui.input(ChecklistActivity.this, "Rename task",
                                        "Task", StudyTools.str(task, "text"),
                                        new Ui.InputCallback() {
                                            @Override
                                            public void onInput(String text) {
                                                if (text == null || text.isEmpty()) return;
                                                StudyTools.put(task, "text", text);
                                                saveAndRefresh();
                                            }
                                        });
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                final String[] items = {"NONE", "LOW",
                                        "MEDIUM", "HIGH"};
                                int checked = 0;
                                for (int i = 0; i < items.length; i++) {
                                    if (items[i].equals(StudyTools.str(task,
                                            "priority"))) checked = i;
                                }
                                Ui.singleChoice(ChecklistActivity.this,
                                        "Priority", items, checked,
                                        new Ui.ChoiceCallback() {
                                            @Override
                                            public void onChoice(int index) {
                                                StudyTools.put(task, "priority",
                                                        items[index]);
                                                saveAndRefresh();
                                            }
                                        });
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                ToolUi.pickDateTime(ChecklistActivity.this,
                                        "Due date",
                                        StudyTools.lng(task, "dueMillis"),
                                        new ToolUi.TimeCallback() {
                                            @Override
                                            public void onTime(long millis) {
                                                StudyTools.put(task, "dueMillis",
                                                        millis);
                                                saveAndRefresh();
                                            }
                                        });
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                StudyTools.put(task, "dueMillis", null);
                                saveAndRefresh();
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                ToolUi.pickDateTime(ChecklistActivity.this,
                                        "Reminder",
                                        StudyTools.lng(task, "reminderMillis"),
                                        new ToolUi.TimeCallback() {
                                            @Override
                                            public void onTime(long millis) {
                                                StudyTools.put(task,
                                                        "reminderMillis",
                                                        millis);
                                                saveAndRefresh();
                                            }
                                        });
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                StudyTools.put(task, "reminderMillis", null);
                                saveAndRefresh();
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                final String[] items = {"NONE", "DAILY",
                                        "WEEKLY"};
                                int checked = 0;
                                for (int i = 0; i < items.length; i++) {
                                    if (items[i].equals(StudyTools.str(task,
                                            "repeat"))) checked = i;
                                }
                                Ui.singleChoice(ChecklistActivity.this,
                                        "Repeat reminder", items, checked,
                                        new Ui.ChoiceCallback() {
                                            @Override
                                            public void onChoice(int index) {
                                                StudyTools.put(task, "repeat",
                                                        items[index]);
                                                saveAndRefresh();
                                            }
                                        });
                            }
                        }});
    }
}
