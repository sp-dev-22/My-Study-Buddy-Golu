package com.spdev.mypetgolu;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Focus (Batch 5, from SP Launcher, improved): presets, start from
 * a preset / a pending Study Manager class / a new study task. The
 * active session is persisted (survives app kill - launcher lost
 * it), with an end alarm + notification, pause/resume, and minutes
 * recorded onto the linked class + topic.
 */
public class FocusActivity extends Activity {

    private List<JSONObject> presets = new ArrayList<>();
    private List<JSONObject> sessions = new ArrayList<>();
    private JSONObject active;
    private TextView countdown;
    private boolean destroyed = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            if (active != null && countdown != null) {
                long remaining = StudyTools.focusRemainingMillis(active);
                countdown.setText(timeText(remaining)
                        + (StudyTools.focusPaused(active) ? "  (paused)" : ""));
                if (remaining <= 0 && !StudyTools.focusPaused(active)) {
                    // End alarm normally finishes it; refresh to catch up.
                    refresh();
                    return;
                }
            }
            handler.postDelayed(this, 1000);
        }
    };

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
        handler.removeCallbacks(ticker);
        handler.postDelayed(ticker, 1000);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        handler.removeCallbacks(ticker);
        super.onDestroy();
    }

    private void refresh() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                // Session that ended while the app was killed: finish it.
                JSONObject a = StudyTools.activeFocus(FocusActivity.this);
                if (a != null && !StudyTools.focusPaused(a)
                        && StudyTools.lng(a, "endsAtMillis")
                        <= System.currentTimeMillis()) {
                    StudyTools.finishFocus(FocusActivity.this, true);
                }
                final List<JSONObject> loadedPresets = StudyTools.presets(
                        FocusActivity.this);
                final List<JSONObject> loadedSessions = StudyTools.sessions(
                        FocusActivity.this);
                final JSONObject loadedActive = StudyTools.activeFocus(
                        FocusActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        presets = loadedPresets;
                        sessions = loadedSessions;
                        active = loadedActive;
                        buildUi();
                    }
                });
            }
        }).start();
    }

    private String timeText(long millis) {
        long sec = (millis + 999) / 1000;
        return (sec / 60) + ":" + (sec % 60 < 10 ? "0" : "") + (sec % 60)
                + " left";
    }

    private void buildUi() {
        LinearLayout body = ToolUi.scaffold(this, "Focus");
        countdown = null;
        String linkedId = getIntent() == null ? null
                : getIntent().getStringExtra("studyTaskId");
        String linkedSubject = getIntent() == null ? null
                : getIntent().getStringExtra("subject");
        String linkedTopic = getIntent() == null ? null
                : getIntent().getStringExtra("topic");

        if (active != null) {
            LinearLayout card = ToolUi.card(this);
            String label = StudyTools.str(active, "topic");
            if (label.isEmpty()) label = StudyTools.str(active, "subject");
            card.addView(ToolUi.text(this,
                    "Focusing" + (label.isEmpty() ? "" : ": " + label)
                            + "  •  " + active.optInt("totalMinutes", 0)
                            + " min", 16f, true, Ui.INK), Ui.matchWrap());
            countdown = ToolUi.text(this,
                    timeText(StudyTools.focusRemainingMillis(active))
                            + (StudyTools.focusPaused(active)
                            ? "  (paused)" : ""),
                    28f, true, Ui.ACCENT_DARK);
            countdown.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
            card.addView(countdown, Ui.matchWrap());
            card.addView(ToolUi.text(this,
                    "This session is saved - even if the app is closed, "
                            + "the end alarm will record it.", 12f, false,
                    Ui.MUTED), Ui.matchWrap());
            body.addView(card, Ui.matchWrap());
            if (StudyTools.focusPaused(active)) {
                body.addView(ToolUi.bigButton(this, "▶ Resume", Ui.GREEN,
                        new ToolUi.Action() {
                            @Override public void run() {
                                StudyTools.resumeFocus(FocusActivity.this);
                                refresh();
                            }
                        }));
            } else {
                body.addView(ToolUi.bigButton(this, "⏸ Pause", Ui.BLUE,
                        new ToolUi.Action() {
                            @Override public void run() {
                                StudyTools.pauseFocus(FocusActivity.this);
                                refresh();
                            }
                        }));
            }
            body.addView(ToolUi.bigButton(this,
                    "Stop early (record minutes so far)", Ui.ACCENT,
                    new ToolUi.Action() {
                        @Override public void run() {
                            JSONObject s = StudyTools.finishFocus(
                                    FocusActivity.this, false);
                            Ui.toast(FocusActivity.this,
                                    s == null ? "Stopped"
                                            : s.optInt("durationMinutes", 0)
                                            + " minute(s) recorded");
                            refresh();
                        }
                    }));
            body.addView(ToolUi.bigButton(this, "Finish now (full time)",
                    Ui.GREEN, new ToolUi.Action() {
                        @Override public void run() {
                            StudyTools.finishFocus(FocusActivity.this, true);
                            refresh();
                        }
                    }));
        } else {
            body.addView(ToolUi.intro(this,
                    "Pick a preset, a pending Study Manager class, or "
                            + "start a new study task. Minutes are added "
                            + "to the linked class and topic."),
                    Ui.matchWrap());
            if (linkedId != null && !linkedId.isEmpty()) {
                final String subject = linkedSubject == null ? "" : linkedSubject;
                final String topic = linkedTopic == null ? "" : linkedTopic;
                LinearLayout card = ToolUi.card(this);
                card.addView(ToolUi.text(this,
                        "Start focus: " + subject + " > " + topic,
                        15f, true, Ui.INK), Ui.matchWrap());
                final int[] mins = {15, 25, 45, 60};
                String[] labels = new String[mins.length];
                ToolUi.Action[] actions = new ToolUi.Action[mins.length];
                for (int i = 0; i < mins.length; i++) {
                    final int m = mins[i];
                    labels[i] = m + " min";
                    actions[i] = new ToolUi.Action() {
                        @Override public void run() {
                            StudyTools.startFocus(FocusActivity.this, null,
                                    linkedId, subject, topic, m);
                            refresh();
                        }
                    };
                }
                card.addView(ToolUi.chipRow(this, labels, actions),
                        Ui.matchWrap());
                body.addView(card, Ui.matchWrap());
            }
            body.addView(Ui.section(this, "Presets"));
            for (final JSONObject preset : presets) {
                LinearLayout card = ToolUi.card(this);
                card.addView(ToolUi.text(this,
                        StudyTools.str(preset, "name") + "  •  "
                                + preset.optInt("durationMinutes", 25)
                                + " min"
                                + (StudyTools.str(preset, "subject").isEmpty()
                                ? "" : "  •  "
                                + StudyTools.str(preset, "subject")
                                + (StudyTools.str(preset, "topic").isEmpty()
                                ? "" : " > "
                                + StudyTools.str(preset, "topic"))),
                        15f, true, Ui.INK), Ui.matchWrap());
                card.addView(ToolUi.chipRow(this,
                        new String[]{"▶ Start", "Edit", "Delete"},
                        new ToolUi.Action[]{
                                new ToolUi.Action() {
                                    @Override public void run() {
                                        startFromPreset(preset);
                                    }
                                },
                                new ToolUi.Action() {
                                    @Override public void run() {
                                        editPreset(preset);
                                    }
                                },
                                new ToolUi.Action() {
                                    @Override public void run() {
                                        presets.remove(preset);
                                        StudyTools.save(FocusActivity.this,
                                                StudyTools.T_PRESETS, presets);
                                        buildUi();
                                    }
                                }}), Ui.matchWrap());
                body.addView(card, Ui.matchWrap());
            }
            body.addView(ToolUi.bigButton(this, "+ Add preset", Ui.GREEN,
                    new ToolUi.Action() {
                        @Override public void run() { editPreset(null); }
                    }));
            body.addView(ToolUi.bigButton(this,
                    "Start from a pending class", Ui.BLUE,
                    new ToolUi.Action() {
                        @Override public void run() { pickPendingClass(); }
                    }));
            body.addView(ToolUi.bigButton(this, "New study task", Ui.ACCENT,
                    new ToolUi.Action() {
                        @Override public void run() { newStudyTask(); }
                    }));
        }

        body.addView(Ui.section(this, "Recent sessions"));
        if (sessions.isEmpty()) {
            body.addView(Ui.empty(this, "No focus sessions yet."),
                    Ui.matchWrap());
            return;
        }
        int shown = 0;
        for (int i = sessions.size() - 1; i >= 0 && shown < 30; i--, shown++) {
            final JSONObject s = sessions.get(i);
            LinearLayout card = ToolUi.card(this);
            String label = StudyTools.str(s, "topic");
            if (label.isEmpty()) label = StudyTools.str(s, "subject");
            if (label.isEmpty()) label = "Focus";
            card.addView(ToolUi.text(this,
                    label + "  •  " + s.optInt("durationMinutes", 0)
                            + " min  •  "
                            + (s.optBoolean("completed", false)
                            ? "completed" : "stopped early")
                            + "\n" + StudyTools.fmtTime(
                            StudyTools.lng(s, "startedAtMillis")),
                    13f, false, Ui.INK), Ui.matchWrap());
            card.addView(ToolUi.chipRow(this,
                    new String[]{"Delete"},
                    new ToolUi.Action[]{new ToolUi.Action() {
                        @Override public void run() {
                            sessions.remove(s);
                            StudyTools.save(FocusActivity.this,
                                    StudyTools.T_SESSIONS, sessions);
                            buildUi();
                        }
                    }}), Ui.matchWrap());
            body.addView(card, Ui.matchWrap());
        }
    }

    private void startFromPreset(JSONObject preset) {
        String subject = StudyTools.str(preset, "subject");
        String topic = StudyTools.str(preset, "topic");
        String classId = null;
        if (!subject.isEmpty() || !topic.isEmpty()) {
            classId = StudyTools.ensureFocusClass(this, subject, topic);
        }
        StudyTools.startFocus(this, StudyTools.str(preset, "id"), classId,
                subject, topic, preset.optInt("durationMinutes", 25));
        refresh();
    }

    private void editPreset(final JSONObject existing) {
        ToolUi.fields(this, existing == null ? "Add preset" : "Edit preset",
                new String[]{"Name", "Minutes (1-480)", "Subject", "Topic"},
                new String[]{existing == null ? "" : StudyTools.str(existing, "name"),
                        String.valueOf(existing == null ? 25
                                : existing.optInt("durationMinutes", 25)),
                        existing == null ? "" : StudyTools.str(existing, "subject"),
                        existing == null ? "" : StudyTools.str(existing, "topic")},
                new boolean[]{false, true, false, false},
                new ToolUi.FieldsCallback() {
                    @Override
                    public void onFields(String[] v) {
                        if (v[0].isEmpty()) {
                            Ui.toast(FocusActivity.this, "Name is needed");
                            return;
                        }
                        int minutes;
                        try {
                            minutes = Integer.parseInt(v[1]);
                        } catch (Exception e) {
                            minutes = 25;
                        }
                        minutes = Math.max(1, Math.min(480, minutes));
                        JSONObject preset = existing;
                        if (preset == null) {
                            preset = StudyTools.obj();
                            StudyTools.put(preset, "id", StudyTools.newId());
                            StudyTools.put(preset, "createdAtMillis",
                                    System.currentTimeMillis());
                            presets.add(preset);
                        }
                        StudyTools.put(preset, "name", v[0]);
                        StudyTools.put(preset, "durationMinutes", minutes);
                        StudyTools.put(preset, "subject", v[2]);
                        StudyTools.put(preset, "topic", v[3]);
                        StudyTools.save(FocusActivity.this,
                                StudyTools.T_PRESETS, presets);
                        buildUi();
                    }
                });
    }

    private void pickPendingClass() {
        final List<JSONObject[]> pending = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (JSONObject[] ref : StudyTools.allClasses(StudyTools.courses(this))) {
            if (!ref[3].optBoolean("isCompleted", false)) {
                pending.add(ref);
                labels.add(StudyTools.str(ref[1], "name") + " > "
                        + StudyTools.str(ref[2], "name") + " > "
                        + StudyTools.str(ref[3], "name"));
            }
        }
        if (pending.isEmpty()) {
            Ui.toast(this, "No pending classes in Study Manager");
            return;
        }
        Ui.singleChoice(this, "Pending class",
                labels.toArray(new String[0]), -1, new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        JSONObject[] ref = pending.get(index);
                        final String classId = StudyTools.str(ref[3], "id");
                        final String subject = StudyTools.str(ref[1], "name");
                        final String topic = StudyTools.str(ref[2], "name");
                        Ui.input(FocusActivity.this, "Focus minutes",
                                "e.g. 25", "25", new Ui.InputCallback() {
                                    @Override
                                    public void onInput(String text) {
                                        int minutes;
                                        try {
                                            minutes = Integer.parseInt(text);
                                        } catch (Exception e) {
                                            minutes = 25;
                                        }
                                        minutes = Math.max(1,
                                                Math.min(480, minutes));
                                        StudyTools.startFocus(
                                                FocusActivity.this, null,
                                                classId, subject, topic,
                                                minutes);
                                        refresh();
                                    }
                                });
                    }
                });
    }

    private void newStudyTask() {
        ToolUi.fields(this, "New study task",
                new String[]{"Subject", "Topic", "Minutes (1-480)"},
                new String[]{"", "", "25"},
                new boolean[]{false, false, true},
                new ToolUi.FieldsCallback() {
                    @Override
                    public void onFields(String[] v) {
                        int minutes;
                        try {
                            minutes = Integer.parseInt(v[2]);
                        } catch (Exception e) {
                            minutes = 25;
                        }
                        minutes = Math.max(1, Math.min(480, minutes));
                        String classId = StudyTools.ensureFocusClass(
                                FocusActivity.this, v[0], v[1]);
                        StudyTools.startFocus(FocusActivity.this, null,
                                classId, v[0], v[1], minutes);
                        refresh();
                    }
                });
    }
}
