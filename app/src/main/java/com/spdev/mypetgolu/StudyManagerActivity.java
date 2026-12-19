package com.spdev.mypetgolu;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Study Manager (Batch 5, from SP Launcher): Course > Subject >
 * Topic > Class tree. Tap a class to complete it; topics and classes
 * can carry a deadline + reminder; studiedMinutes from Focus is
 * persisted here (the launcher never saved it).
 */
public class StudyManagerActivity extends Activity {

    private List<JSONObject> courses = new ArrayList<>();
    private final Set<String> expanded = new HashSet<>();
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
                final List<JSONObject> loaded = StudyTools.courses(
                        StudyManagerActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        courses = loaded;
                        buildUi();
                    }
                });
            }
        }).start();
    }

    private void saveAndRefresh() {
        StudyTools.save(this, StudyTools.T_COURSES, courses);
        StudyTools.scheduleStudyAlarms(this);
        buildUi();
    }

    private void buildUi() {
        LinearLayout body = ToolUi.scaffold(this, "Study Manager");
        long now = System.currentTimeMillis();
        int completed = 0, pending = 0, missed = 0;
        List<JSONObject[]> due = new ArrayList<>();
        for (JSONObject[] ref : StudyTools.allClasses(courses)) {
            JSONObject clazz = ref[3];
            long deadline = StudyTools.lng(clazz, "deadlineMillis");
            if (clazz.optBoolean("isCompleted", false)) completed++;
            else if (deadline > 0 && deadline < now) missed++;
            else pending++;
            if (!clazz.optBoolean("isCompleted", false) && deadline > 0
                    && deadline <= now + 7 * StudyTools.DAY_MS) {
                due.add(ref);
            }
        }
        body.addView(ToolUi.intro(this,
                "Completed " + completed + "  •  Pending " + pending
                        + "  •  Missed " + missed
                        + "\nTap a class to mark it complete. Long-press "
                        + "any item for rename, deadline, reminder, move "
                        + "or delete."), Ui.matchWrap());

        if (!due.isEmpty()) {
            LinearLayout card = ToolUi.card(this);
            card.addView(ToolUi.text(this, "Due soon (7 days)", 15f, true,
                    Ui.ACCENT_DARK), Ui.matchWrap());
            for (JSONObject[] ref : due) {
                long deadline = StudyTools.lng(ref[3], "deadlineMillis");
                String label = (deadline < now ? "⚠ Overdue: " : "• ")
                        + StudyTools.str(ref[1], "name") + " > "
                        + StudyTools.str(ref[2], "name") + " > "
                        + StudyTools.str(ref[3], "name") + " — "
                        + StudyTools.fmtTime(deadline);
                TextView tv = ToolUi.text(this, label, 13f, false,
                        deadline < now ? Ui.RED : Ui.INK);
                tv.setPadding(0, Ui.dp(this, 4), 0, 0);
                card.addView(tv, Ui.matchWrap());
            }
            body.addView(card, Ui.matchWrap());
        }

        body.addView(ToolUi.bigButton(this, "+ Add course", Ui.GREEN,
                new ToolUi.Action() {
                    @Override
                    public void run() {
                        addChild(courses, "course", null);
                    }
                }));

        if (courses.isEmpty()) {
            body.addView(Ui.empty(this,
                    "No courses yet. Add a course, then subjects, "
                            + "topics and classes inside it.\n\nOr import "
                            + "your SP Launcher data from Settings > "
                            + "Import from SP Launcher."), Ui.matchWrap());
            return;
        }
        for (JSONObject course : courses) {
            body.addView(courseCard(course), Ui.matchWrap());
        }
    }

    private LinearLayout courseCard(final JSONObject course) {
        LinearLayout card = ToolUi.card(this);
        int[] counts = StudyTools.classCounts(course, "subjects");
        card.addView(headerRow("📚 " + StudyTools.str(course, "name"),
                counts, course, courses, null, "subjects", "subject"), Ui.matchWrap());
        if (isExpanded(course)) {
            for (JSONObject subject : StudyTools.toList(
                    StudyTools.arr(course, "subjects"))) {
                card.addView(subjectBlock(course, subject), Ui.matchWrap());
            }
            card.addView(ToolUi.chipRow(this,
                    new String[]{"+ Subject"},
                    new ToolUi.Action[]{new ToolUi.Action() {
                        @Override
                        public void run() {
                            addChild(StudyTools.toList(
                                            StudyTools.arr(course, "subjects")),
                                    "subject", course);
                        }
                    }}), Ui.matchWrap());
        }
        return card;
    }

    private LinearLayout subjectBlock(final JSONObject course,
                                      final JSONObject subject) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), 0, 0);
        int[] counts = StudyTools.classCounts(subject, "topics");
        List<JSONObject> siblings = StudyTools.toList(
                StudyTools.arr(course, "subjects"));
        box.addView(headerRow("▸ " + StudyTools.str(subject, "name"),
                counts, subject, siblings, course, "topics", "topic"), Ui.matchWrap());
        if (isExpanded(subject)) {
            for (JSONObject topic : StudyTools.toList(
                    StudyTools.arr(subject, "topics"))) {
                box.addView(topicBlock(subject, topic), Ui.matchWrap());
            }
            box.addView(ToolUi.chipRow(this,
                    new String[]{"+ Topic"},
                    new ToolUi.Action[]{new ToolUi.Action() {
                        @Override
                        public void run() {
                            addChild(StudyTools.toList(
                                            StudyTools.arr(subject, "topics")),
                                    "topic", subject);
                        }
                    }}), Ui.matchWrap());
        }
        return box;
    }

    private LinearLayout topicBlock(final JSONObject subject,
                                    final JSONObject topic) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), 0, 0);
        int[] counts = StudyTools.classCounts(topic, "classes");
        List<JSONObject> siblings = StudyTools.toList(
                StudyTools.arr(subject, "topics"));
        String extra = scheduleLabel(topic);
        int mins = topic.optInt("studiedMinutes", 0);
        if (mins > 0) extra += (extra.isEmpty() ? "" : "  •  ")
                + mins + " min studied";
        box.addView(headerRow("• " + StudyTools.str(topic, "name"),
                counts, topic, siblings, subject, "classes", "class"), Ui.matchWrap());
        if (!extra.isEmpty()) {
            TextView tv = ToolUi.text(this, extra, 12f, false, Ui.MUTED);
            tv.setPadding(Ui.dp(this, 14), 0, 0, 0);
            box.addView(tv, Ui.matchWrap());
        }
        if (isExpanded(topic)) {
            for (JSONObject clazz : StudyTools.toList(
                    StudyTools.arr(topic, "classes"))) {
                box.addView(classRow(subject, topic, clazz), Ui.matchWrap());
            }
            box.addView(ToolUi.chipRow(this,
                    new String[]{"+ Class"},
                    new ToolUi.Action[]{new ToolUi.Action() {
                        @Override
                        public void run() {
                            addChild(StudyTools.toList(
                                            StudyTools.arr(topic, "classes")),
                                    "class", topic);
                        }
                    }}), Ui.matchWrap());
        }
        return box;
    }

    private LinearLayout classRow(final JSONObject subject,
                                  final JSONObject topic,
                                  final JSONObject clazz) {
        boolean done = clazz.optBoolean("isCompleted", false);
        long deadline = StudyTools.lng(clazz, "deadlineMillis");
        boolean overdue = !done && deadline > 0
                && deadline < System.currentTimeMillis();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(Ui.dp(this, 14), Ui.dp(this, 6), 0, Ui.dp(this, 2));
        String label = (done ? "☑ " : overdue ? "⚠ " : "☐ ")
                + StudyTools.str(clazz, "name");
        TextView tv = ToolUi.text(this, label, 14f, false,
                done ? Ui.GREEN : overdue ? Ui.RED : Ui.INK);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                StudyTools.toggleClass(clazz);
                saveAndRefresh();
            }
        });
        tv.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                classOptions(subject, topic, clazz);
                return true;
            }
        });
        row.addView(tv, Ui.matchWrap());
        String extra = scheduleLabel(clazz);
        int mins = clazz.optInt("studiedMinutes", 0);
        if (mins > 0) extra += (extra.isEmpty() ? "" : "  •  ")
                + mins + " min studied";
        if (!extra.isEmpty()) {
            TextView sub = ToolUi.text(this, extra, 12f, false, Ui.MUTED);
            sub.setPadding(Ui.dp(this, 18), 0, 0, 0);
            row.addView(sub, Ui.matchWrap());
        }
        if (!done) {
            row.addView(ToolUi.chipRow(this,
                    new String[]{"▶ Focus"},
                    new ToolUi.Action[]{new ToolUi.Action() {
                        @Override
                        public void run() {
                            Intent i = new Intent(StudyManagerActivity.this,
                                    FocusActivity.class);
                            i.putExtra("studyTaskId",
                                    StudyTools.str(clazz, "id"));
                            i.putExtra("subject",
                                    StudyTools.str(subject, "name"));
                            i.putExtra("topic",
                                    StudyTools.str(topic, "name"));
                            startActivity(i);
                        }
                    }}), Ui.matchWrap());
        }
        return row;
    }

    private String scheduleLabel(JSONObject node) {
        StringBuilder b = new StringBuilder();
        long deadline = StudyTools.lng(node, "deadlineMillis");
        long alert = StudyTools.lng(node, "alertMillis");
        if (deadline > 0) b.append("Deadline ").append(StudyTools.fmtTime(deadline));
        if (alert > 0) {
            if (b.length() > 0) b.append("  •  ");
            b.append("Reminder ").append(StudyTools.fmtTime(alert));
        }
        return b.toString();
    }

    private boolean isExpanded(JSONObject node) {
        // Default expanded; tapping the header collapses.
        return !expanded.contains("collapsed:" + StudyTools.str(node, "id"));
    }

    private LinearLayout headerRow(String title, int[] counts,
                                   final JSONObject node,
                                   final List<JSONObject> siblings,
                                   final JSONObject parent,
                                   final String childKey,
                                   final String childLabel) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView tv = ToolUi.text(this,
                title + "  (" + counts[0] + "/" + counts[1] + ")",
                15f, true, Ui.INK);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String key = "collapsed:" + StudyTools.str(node, "id");
                if (expanded.contains(key)) expanded.remove(key);
                else expanded.add(key);
                buildUi();
            }
        });
        tv.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                nodeOptions(node, siblings, parent, childKey, childLabel);
                return true;
            }
        });
        row.addView(tv, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView dots = ToolUi.text(this, "⋮", 18f, true, Ui.MUTED);
        dots.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 4), 0);
        dots.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                nodeOptions(node, siblings, parent, childKey, childLabel);
            }
        });
        row.addView(dots, Ui.wrapWrap());
        return row;
    }

    private void nodeOptions(final JSONObject node,
                             final List<JSONObject> siblings,
                             final JSONObject parent,
                             final String childKey,
                             final String childLabel) {
        boolean schedulable = "classes".equals(childKey);
        List<String> labels = new ArrayList<>();
        List<ToolUi.Action> actions = new ArrayList<>();
        labels.add("Add " + childLabel);
        actions.add(new ToolUi.Action() {
            @Override
            public void run() {
                addChild(StudyTools.toList(StudyTools.arr(node, childKey)),
                        childLabel, node);
            }
        });
        labels.add("Rename");
        actions.add(new ToolUi.Action() {
            @Override
            public void run() {
                rename(node);
            }
        });
        if (schedulable) {
            labels.add("Deadline & reminder");
            actions.add(new ToolUi.Action() {
                @Override
                public void run() {
                    scheduleDialog(node);
                }
            });
        }
        labels.add("Move up");
        actions.add(new ToolUi.Action() {
            @Override
            public void run() {
                move(siblings, node, -1, parent);
            }
        });
        labels.add("Move down");
        actions.add(new ToolUi.Action() {
            @Override
            public void run() {
                move(siblings, node, 1, parent);
            }
        });
        labels.add("Delete (with everything inside)");
        actions.add(new ToolUi.Action() {
            @Override
            public void run() {
                Ui.confirm(StudyManagerActivity.this, "Delete?",
                        "Delete \"" + StudyTools.str(node, "name")
                                + "\" and everything inside it?",
                        new Ui.ConfirmCallback() {
                            @Override
                            public void onYes() {
                                siblings.remove(node);
                                writeSiblings(siblings, parent);
                                saveAndRefresh();
                            }
                        });
            }
        });
        ToolUi.options(this, StudyTools.str(node, "name"),
                labels.toArray(new String[0]),
                actions.toArray(new ToolUi.Action[0]));
    }

    private void classOptions(final JSONObject subject,
                              final JSONObject topic,
                              final JSONObject clazz) {
        final List<JSONObject> siblings = StudyTools.toList(
                StudyTools.arr(topic, "classes"));
        ToolUi.options(this, StudyTools.str(clazz, "name"),
                new String[]{"Mark complete / pending", "Rename",
                        "Deadline & reminder", "Move up", "Move down",
                        "Delete"},
                new ToolUi.Action[]{
                        new ToolUi.Action() {
                            @Override public void run() {
                                StudyTools.toggleClass(clazz);
                                saveAndRefresh();
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() { rename(clazz); }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                scheduleDialog(clazz);
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                move(siblings, clazz, -1, topic);
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                move(siblings, clazz, 1, topic);
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                Ui.confirm(StudyManagerActivity.this,
                                        "Delete class?",
                                        "Delete \""
                                                + StudyTools.str(clazz, "name")
                                                + "\"?",
                                        new Ui.ConfirmCallback() {
                                            @Override
                                            public void onYes() {
                                                siblings.remove(clazz);
                                                StudyTools.put(topic,
                                                        "classes",
                                                        StudyTools.toArray(
                                                                siblings));
                                                saveAndRefresh();
                                            }
                                        });
                            }
                        }});
    }

    /** Writes a copied sibling list back to its parent (null = courses). */
    private void writeSiblings(List<JSONObject> siblings, JSONObject parent) {
        if (parent == null) return; // courses list is saved directly
        String key = parent.has("subjects") ? "subjects"
                : parent.has("topics") ? "topics" : "classes";
        StudyTools.put(parent, key, StudyTools.toArray(siblings));
    }

    private void move(List<JSONObject> siblings, JSONObject node, int dir,
                      JSONObject parent) {
        int i = siblings.indexOf(node);
        int j = i + dir;
        if (i < 0 || j < 0 || j >= siblings.size()) return;
        siblings.remove(i);
        siblings.add(j, node);
        writeSiblings(siblings, parent);
        saveAndRefresh();
    }

    private void rename(final JSONObject node) {
        Ui.input(this, "Rename", "Name", StudyTools.str(node, "name"),
                new Ui.InputCallback() {
                    @Override
                    public void onInput(String text) {
                        if (text == null || text.isEmpty()) return;
                        StudyTools.put(node, "name", text);
                        saveAndRefresh();
                    }
                });
    }

    private void addChild(final List<JSONObject> siblings,
                          final String label, final JSONObject parent) {
        Ui.input(this, "Add " + label, label + " name", "",
                new Ui.InputCallback() {
                    @Override
                    public void onInput(String text) {
                        if (text == null || text.isEmpty()) return;
                        JSONObject node = StudyTools.node(text);
                        if ("course".equals(label)) {
                            StudyTools.put(node, "subjects", new JSONArray());
                        } else if ("subject".equals(label)) {
                            StudyTools.put(node, "topics", new JSONArray());
                        } else if ("topic".equals(label)) {
                            StudyTools.put(node, "classes", new JSONArray());
                            StudyTools.put(node, "studiedMinutes", 0);
                        } else if ("class".equals(label)) {
                            StudyTools.put(node, "isCompleted", false);
                            StudyTools.put(node, "studiedMinutes", 0);
                        }
                        siblings.add(node);
                        if (parent != null) {
                            String key = "subject".equals(label) ? "subjects"
                                    : "topic".equals(label) ? "topics"
                                    : "classes";
                            StudyTools.put(parent, key,
                                    StudyTools.toArray(siblings));
                        }
                        saveAndRefresh();
                    }
                });
    }

    private void scheduleDialog(final JSONObject node) {
        long deadline = StudyTools.lng(node, "deadlineMillis");
        long alert = StudyTools.lng(node, "alertMillis");
        ToolUi.options(this, "Deadline & reminder",
                new String[]{
                        "Set deadline"
                                + (deadline > 0 ? " (" + StudyTools.fmtTime(deadline) + ")" : ""),
                        "Clear deadline",
                        "Set reminder"
                                + (alert > 0 ? " (" + StudyTools.fmtTime(alert) + ")" : ""),
                        "Clear reminder"},
                new ToolUi.Action[]{
                        new ToolUi.Action() {
                            @Override public void run() {
                                ToolUi.pickDateTime(StudyManagerActivity.this,
                                        "Deadline", deadline,
                                        new ToolUi.TimeCallback() {
                                            @Override
                                            public void onTime(long millis) {
                                                StudyTools.put(node,
                                                        "deadlineMillis",
                                                        millis);
                                                saveAndRefresh();
                                            }
                                        });
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                StudyTools.put(node, "deadlineMillis", null);
                                saveAndRefresh();
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                ToolUi.pickDateTime(StudyManagerActivity.this,
                                        "Reminder", alert,
                                        new ToolUi.TimeCallback() {
                                            @Override
                                            public void onTime(long millis) {
                                                StudyTools.put(node,
                                                        "alertMillis", millis);
                                                saveAndRefresh();
                                            }
                                        });
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                StudyTools.put(node, "alertMillis", null);
                                saveAndRefresh();
                            }
                        }});
    }
}
