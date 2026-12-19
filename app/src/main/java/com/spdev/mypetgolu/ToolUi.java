package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;

import java.util.Calendar;

/** Shared scaffolding for the Batch 5 study-tool screens (Ui helpers only). */
public final class ToolUi {

    public interface Action {
        void run();
    }

    public interface TimeCallback {
        void onTime(long millis);
    }

    public interface FieldsCallback {
        void onFields(String[] values);
    }

    private ToolUi() {
    }

    /** Sets the content view (top bar + scroll) and returns the body. */
    public static LinearLayout scaffold(Activity a, String title) {
        LinearLayout root = Ui.column(a);
        root.addView(Ui.topBar(a, title), Ui.matchWrap());
        ScrollView sv = new ScrollView(a);
        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 16));
        sv.addView(body, Ui.matchWrap());
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        a.setContentView(root);
        return body;
    }

    public static TextView text(Activity a, String s, float size, boolean bold,
                                int colour) {
        TextView tv = new TextView(a);
        tv.setText(s);
        tv.setTextSize(size);
        if (bold) tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(colour);
        return tv;
    }

    public static TextView intro(Activity a, String s) {
        TextView tv = text(a, s, 13f, false, Ui.MUTED);
        tv.setPadding(Ui.dp(a, 4), Ui.dp(a, 2), Ui.dp(a, 4), Ui.dp(a, 6));
        return tv;
    }

    public static LinearLayout card(Activity a) {
        LinearLayout card = Ui.card(a);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(a, 8);
        card.setLayoutParams(lp);
        return card;
    }

    /** Horizontal row of small chips; labels/actions same length. */
    public static LinearLayout chipRow(Activity a, String[] labels,
                                       final Action[] actions) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(a, 6), 0, 0);
        for (int i = 0; i < labels.length; i++) {
            final Action action = actions[i];
            TextView chip = Ui.chip(a, labels[i], false);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (action != null) action.run();
                }
            });
            LinearLayout.LayoutParams lp = Ui.wrapWrap();
            lp.rightMargin = Ui.dp(a, 6);
            lp.bottomMargin = Ui.dp(a, 4);
            row.addView(chip, lp);
        }
        return row;
    }

    public static TextView bigButton(Activity a, String label, int colour,
                                     final Action action) {
        TextView b = Ui.button(a, label, colour);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(a, 10);
        b.setLayoutParams(lp);
        return b;
    }

    /** Options dialog (Rename / Delete / ...). */
    public static void options(Activity a, String title, String[] labels,
                               final Action[] actions) {
        new AlertDialog.Builder(a)
                .setTitle(title)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which < actions.length && actions[which] != null) {
                            actions[which].run();
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Multi-field text dialog. numeric[i] = number keyboard. */
    public static void fields(Activity a, String title, String[] labels,
                              String[] initial, boolean[] numeric,
                              final FieldsCallback cb) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(a, 16), Ui.dp(a, 8), Ui.dp(a, 16), Ui.dp(a, 8));
        final EditText[] edits = new EditText[labels.length];
        for (int i = 0; i < labels.length; i++) {
            TextView label = text(a, labels[i], 12f, true, Ui.MUTED);
            label.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 2));
            box.addView(label, Ui.matchWrap());
            EditText et = new EditText(a);
            et.setText(initial != null && i < initial.length
                    && initial[i] != null ? initial[i] : "");
            et.setTextColor(Ui.INK);
            et.setHint(labels[i]);
            if (numeric != null && i < numeric.length && numeric[i]) {
                et.setInputType(InputType.TYPE_CLASS_NUMBER
                        | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            }
            edits[i] = et;
            box.addView(et, Ui.matchWrap());
        }
        ScrollView sv = new ScrollView(a);
        sv.addView(box, Ui.matchWrap());
        new AlertDialog.Builder(a)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        String[] values = new String[edits.length];
                        for (int i = 0; i < edits.length; i++) {
                            values[i] = edits[i].getText().toString().trim();
                        }
                        cb.onFields(values);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Date then time picker; initial 0 = tomorrow 09:00. */
    public static void pickDateTime(final Activity a, String title,
                                    long initial, final TimeCallback cb) {
        final Calendar cal = Calendar.getInstance();
        if (initial > 0) cal.setTimeInMillis(initial);
        else {
            cal.add(Calendar.DAY_OF_YEAR, 1);
            cal.set(Calendar.HOUR_OF_DAY, 9);
            cal.set(Calendar.MINUTE, 0);
        }
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        new DatePickerDialog(a, new DatePickerDialog.OnDateSetListener() {
            @Override
            public void onDateSet(DatePicker view, int year, int month,
                                  int day) {
                cal.set(Calendar.YEAR, year);
                cal.set(Calendar.MONTH, month);
                cal.set(Calendar.DAY_OF_MONTH, day);
                new TimePickerDialog(a,
                        new TimePickerDialog.OnTimeSetListener() {
                            @Override
                            public void onTimeSet(TimePicker view, int hour,
                                                  int minute) {
                                cal.set(Calendar.HOUR_OF_DAY, hour);
                                cal.set(Calendar.MINUTE, minute);
                                cb.onTime(cal.getTimeInMillis());
                            }
                        }, cal.get(Calendar.HOUR_OF_DAY),
                        cal.get(Calendar.MINUTE), false).show();
            }
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH),
                cal.get(Calendar.DAY_OF_MONTH)).show();
    }

    /** Time-of-day picker, minutes from midnight. */
    public static void pickTimeOfDay(Activity a, int initialMinutes,
                                     final TimeCallback cb) {
        int h = Math.max(0, Math.min(23, initialMinutes / 60));
        int m = Math.max(0, Math.min(59, initialMinutes % 60));
        new TimePickerDialog(a, new TimePickerDialog.OnTimeSetListener() {
            @Override
            public void onTimeSet(TimePicker view, int hour, int minute) {
                cb.onTime(hour * 60L + minute);
            }
        }, h, m, false).show();
    }

    public static String timeLabel(int minutes) {
        int h = minutes / 60, m = minutes % 60;
        String ampm = h >= 12 ? "PM" : "AM";
        int h12 = h % 12;
        if (h12 == 0) h12 = 12;
        return h12 + ":" + (m < 10 ? "0" : "") + m + " " + ampm;
    }

    /** Simple horizontal progress bar (filled + track). */
    public static LinearLayout bar(Activity a, int done, int total,
                                   int colour) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackground(Ui.pill(a, Ui.CHIP_BG, Ui.LINE, 8));
        int pct = total <= 0 ? 0 : Math.min(100, done * 100 / total);
        View fill = new View(a);
        fill.setBackground(Ui.pill(a, colour, 0, 8));
        row.addView(fill, new LinearLayout.LayoutParams(0,
                Ui.dp(a, 12), Math.max(0.01f, pct)));
        View rest = new View(a);
        row.addView(rest, new LinearLayout.LayoutParams(0,
                Ui.dp(a, 12), Math.max(0.01f, 100 - pct)));
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(a, 6);
        row.setLayoutParams(lp);
        return row;
    }
}
