package com.spdev.mypetgolu;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Goals (Batch 5, from SP Launcher): LIMITED goals fill from
 * startText to endText toward a target; UNLIMITED goals just count.
 * The tick button lives on each card here (launcher: home widget
 * only). Goals exist in both apps with separate data - importing
 * from SP Launcher brings a copy, there is no live sync.
 */
public class GoalsActivity extends Activity {

    private List<JSONObject> goals = new ArrayList<>();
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
                final List<JSONObject> loaded = StudyTools.goals(
                        GoalsActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        goals = loaded;
                        buildUi();
                    }
                });
            }
        }).start();
    }

    private void saveAndRefresh() {
        StudyTools.save(this, StudyTools.T_GOALS, goals);
        buildUi();
    }

    private void buildUi() {
        LinearLayout body = ToolUi.scaffold(this, "Goals");
        body.addView(ToolUi.intro(this,
                "Tap the + button on a goal each time you do it. "
                        + "Goals here and in SP Launcher are separate - "
                        + "importing brings a copy, there is no live sync."),
                Ui.matchWrap());
        body.addView(ToolUi.bigButton(this, "+ Add goal", Ui.GREEN,
                new ToolUi.Action() {
                    @Override
                    public void run() {
                        editGoal(null);
                    }
                }));
        if (goals.isEmpty()) {
            body.addView(Ui.empty(this,
                    "No goals yet. Add one - like \"Drink water\" or "
                            + "\"Revise 20 questions\"."), Ui.matchWrap());
            return;
        }
        for (JSONObject goal : goals) {
            body.addView(goalCard(goal), Ui.matchWrap());
        }
    }

    private LinearLayout goalCard(final JSONObject goal) {
        LinearLayout card = ToolUi.card(this);
        boolean limited = "LIMITED".equals(StudyTools.str(goal, "type"));
        double current = goal.optDouble("currentValue", 0);
        double target = goal.optDouble("targetValue", 100);
        double total = goal.optDouble("totalValue", 0);
        String start = StudyTools.str(goal, "startText");
        String end = StudyTools.str(goal, "endText");
        if (start.isEmpty()) start = "Beginner";
        if (end.isEmpty()) end = "Pro";
        String level = start;
        if (limited && target > 0) {
            level = current >= target ? end
                    : start + " → " + end + " ("
                    + Math.min(100, Math.round(current * 100 / target))
                    + "%)";
        }
        card.addView(ToolUi.text(this, StudyTools.str(goal, "title"),
                16f, true, Ui.INK), Ui.matchWrap());
        card.addView(ToolUi.text(this,
                level + "  •  " + StudyTools.num(current)
                        + (limited ? " / " + StudyTools.num(target) : "")
                        + "  •  total " + StudyTools.num(total)
                        + (goal.optBoolean("resetDaily", false)
                        ? "  •  resets daily" : ""),
                13f, false, Ui.MUTED), Ui.matchWrap());
        if (limited && target > 0) {
            card.addView(ToolUi.bar(this, (int) Math.round(current),
                    (int) Math.round(target), Ui.GREEN), Ui.matchWrap());
        }
        String stepLabel = StudyTools.str(goal, "stepLabel");
        if (stepLabel.isEmpty()) {
            stepLabel = "+" + StudyTools.num(goal.optDouble("stepValue", 1));
        }
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 8), 0, 0);
        TextView tick = Ui.button(this, stepLabel, Ui.ACCENT);
        tick.setOnClickListener(new android.view.View.OnClickListener() {
            @Override
            public void onClick(android.view.View v) {
                StudyTools.tickGoal(goal);
                saveAndRefresh();
            }
        });
        row.addView(tick, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row, Ui.matchWrap());
        card.addView(ToolUi.chipRow(this,
                new String[]{"Edit", "Reset", "Delete"},
                new ToolUi.Action[]{
                        new ToolUi.Action() {
                            @Override public void run() { editGoal(goal); }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                StudyTools.put(goal, "currentValue", 0.0);
                                saveAndRefresh();
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                Ui.confirm(GoalsActivity.this, "Delete goal?",
                                        "Delete \"" + StudyTools.str(goal, "title") + "\"?",
                                        new Ui.ConfirmCallback() {
                                            @Override
                                            public void onYes() {
                                                goals.remove(goal);
                                                saveAndRefresh();
                                            }
                                        });
                            }
                        }}), Ui.matchWrap());
        return card;
    }

    private void editGoal(final JSONObject existing) {
        final JSONObject goal = existing == null ? StudyTools.obj() : existing;
        String[] labels = {"Title", "Type (LIMITED or UNLIMITED)",
                "Start label", "End label", "Step value", "Step button text",
                "Target (LIMITED only)", "Reset daily? (yes/no)"};
        String[] initial = {
                StudyTools.str(goal, "title"),
                existing == null ? "LIMITED" : StudyTools.str(goal, "type"),
                existing == null ? "Beginner" : StudyTools.str(goal, "startText"),
                existing == null ? "Pro" : StudyTools.str(goal, "endText"),
                StudyTools.num(goal.optDouble("stepValue", 1)),
                StudyTools.str(goal, "stepLabel"),
                StudyTools.num(goal.optDouble("targetValue", 100)),
                goal.optBoolean("resetDaily", false) ? "yes" : "no"};
        ToolUi.fields(this, existing == null ? "Add goal" : "Edit goal",
                labels, initial,
                new boolean[]{false, false, false, false, true, false, true, false},
                new ToolUi.FieldsCallback() {
                    @Override
                    public void onFields(String[] v) {
                        if (v[0].isEmpty()) {
                            Ui.toast(GoalsActivity.this, "Title is needed");
                            return;
                        }
                        if (existing == null) {
                            StudyTools.put(goal, "id", StudyTools.newId());
                            StudyTools.put(goal, "currentValue", 0.0);
                            StudyTools.put(goal, "totalValue", 0.0);
                            StudyTools.put(goal, "lastResetEpochDay", 0L);
                            StudyTools.put(goal, "colorIndex", goals.size() % 6);
                            StudyTools.put(goal, "createdAtMillis",
                                    System.currentTimeMillis());
                            goals.add(goal);
                        }
                        StudyTools.put(goal, "title", v[0]);
                        StudyTools.put(goal, "type",
                                "UNLIMITED".equalsIgnoreCase(v[1])
                                        ? "UNLIMITED" : "LIMITED");
                        StudyTools.put(goal, "startText",
                                v[2].isEmpty() ? "Beginner" : v[2]);
                        StudyTools.put(goal, "endText",
                                v[3].isEmpty() ? "Pro" : v[3]);
                        StudyTools.put(goal, "stepValue",
                                parsePositive(v[4], 1));
                        StudyTools.put(goal, "stepLabel", v[5]);
                        StudyTools.put(goal, "targetValue",
                                parsePositive(v[6], 100));
                        StudyTools.put(goal, "resetDaily",
                                "yes".equalsIgnoreCase(v[7])
                                        || "true".equalsIgnoreCase(v[7]));
                        saveAndRefresh();
                    }
                });
    }

    private double parsePositive(String s, double def) {
        try {
            double v = Double.parseDouble(s);
            return v > 0 ? v : def;
        } catch (Exception e) {
            return def;
        }
    }
}
