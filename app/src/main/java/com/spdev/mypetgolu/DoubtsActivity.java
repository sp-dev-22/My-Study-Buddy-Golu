package com.spdev.mypetgolu;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/**
 * Doubts Section (Batch 4): doubts are NOT asked directly anymore.
 * They are saved here - from quiz, flashcards, one-liners, questions,
 * notes, chat (long-press a message) or added by hand - and can be
 * asked anytime, from this screen, which is reachable from Home, any
 * Chat menu and the Reader. Each doubt shows topic, source and date,
 * and can be marked resolved or deleted. Stored in review_items
 * (kind='doubt') with source + resolved columns; backup included.
 */
public class DoubtsActivity extends Activity {

    private AppDb db;
    private LinearLayout body;
    private boolean destroyed = false;
    /** 0 = all, 1 = open, 2 = resolved. */
    private int filter = 1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        db = new AppDb(this);
        LinearLayout loading = Ui.column(this);
        loading.addView(Ui.empty(this, "Loading..."), Ui.matchWrap());
        setContentView(loading);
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
        super.onDestroy();
    }

    private void refresh() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppDb.ReviewItem> loaded = db.listDoubts();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        buildUi(loaded);
                    }
                });
            }
        }).start();
    }

    private void buildUi(List<AppDb.ReviewItem> doubts) {
        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "My Doubts"), Ui.matchWrap());
        ScrollView sv = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 12), Ui.dp(this, 8),
                Ui.dp(this, 12), Ui.dp(this, 16));
        sv.addView(body, Ui.matchWrap());
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        int open = 0;
        for (AppDb.ReviewItem d : doubts) if (!d.resolved) open++;
        TextView intro = new TextView(this);
        intro.setText(open == 0
                ? "No open doubts. Save a doubt from a quiz, flashcard, "
                        + "one-liner or chat, and ask it here anytime."
                : open + (open == 1 ? " open doubt" : " open doubts")
                        + " - ask anytime, resolve when clear.");
        intro.setTextSize(13f);
        intro.setTextColor(Ui.MUTED);
        intro.setPadding(Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 6));
        body.addView(intro, Ui.matchWrap());

        // filter chips: Open / All / Resolved
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = {"Open", "All", "Resolved"};
        final int[] values = {1, 0, 2};
        for (int i = 0; i < labels.length; i++) {
            final int value = values[i];
            TextView chip = Ui.chip(this, labels[i], filter == value);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    filter = value;
                    refresh();
                }
            });
            LinearLayout.LayoutParams lp = Ui.wrapWrap();
            lp.rightMargin = Ui.dp(this, 6);
            chips.addView(chip, lp);
        }
        body.addView(chips, Ui.matchWrap());

        TextView addBtn = Ui.button(this, "+ Add a doubt", Ui.GREEN);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addManualDoubt();
            }
        });
        LinearLayout.LayoutParams alp = Ui.matchWrap();
        alp.topMargin = Ui.dp(this, 10);
        body.addView(addBtn, alp);

        List<AppDb.ReviewItem> shown = new ArrayList<>();
        for (AppDb.ReviewItem d : doubts) {
            if (filter == 1 && d.resolved) continue;
            if (filter == 2 && !d.resolved) continue;
            shown.add(d);
        }
        if (shown.isEmpty()) {
            body.addView(Ui.empty(this, filter == 2
                    ? "No resolved doubts yet."
                    : "Nothing here yet.\nTap \"Save doubt\" on any quiz "
                            + "question, flashcard or one-liner and it "
                            + "will wait for you here."), Ui.matchWrap());
            return;
        }

        TreeMap<String, List<AppDb.ReviewItem>> byTopic = new TreeMap<>();
        for (AppDb.ReviewItem d : shown) {
            String topic = d.topic == null || d.topic.isEmpty()
                    ? "General" : d.topic;
            List<AppDb.ReviewItem> list = byTopic.get(topic);
            if (list == null) {
                list = new ArrayList<>();
                byTopic.put(topic, list);
            }
            list.add(d);
        }
        SimpleDateFormat fmt = new SimpleDateFormat("dd MMM yyyy", Locale.US);
        for (String topic : byTopic.keySet()) {
            body.addView(Ui.section(this,
                    topic + "  (" + byTopic.get(topic).size() + ")"),
                    Ui.matchWrap());
            for (final AppDb.ReviewItem d : byTopic.get(topic)) {
                body.addView(doubtCard(d, fmt), Ui.matchWrap());
                body.addView(spacer(), Ui.matchWrap());
            }
        }
    }

    private LinearLayout doubtCard(final AppDb.ReviewItem d,
                                   SimpleDateFormat fmt) {
        LinearLayout card = Ui.card(this);
        TextView qv = new TextView(this);
        qv.setText(d.question);
        qv.setTextSize(15f);
        qv.setTypeface(Typeface.DEFAULT_BOLD);
        qv.setTextColor(d.resolved ? Ui.MUTED : Ui.INK);
        card.addView(qv, Ui.matchWrap());

        String source = d.source == null || d.source.isEmpty()
                ? "Quiz" : d.source;
        TextView meta = new TextView(this);
        meta.setText(source + "  •  " + fmt.format(new Date(d.created))
                + (d.resolved ? "  •  Resolved ✓" : "  •  Open"));
        meta.setTextSize(12f);
        meta.setTypeface(Typeface.DEFAULT_BOLD);
        meta.setTextColor(d.resolved ? Ui.GREEN : Ui.ACCENT_DARK);
        meta.setPadding(0, Ui.dp(this, 4), 0, 0);
        card.addView(meta, Ui.matchWrap());

        if (d.userAnswer != null && !d.userAnswer.isEmpty()) {
            TextView uv = new TextView(this);
            uv.setText("My answer: " + d.userAnswer);
            uv.setTextSize(14f);
            uv.setTextColor(Ui.MUTED);
            uv.setPadding(0, Ui.dp(this, 4), 0, 0);
            card.addView(uv, Ui.matchWrap());
        }
        if (d.answer != null && !d.answer.isEmpty()) {
            TextView av = new TextView(this);
            av.setText("Correct answer: " + d.answer);
            av.setTextSize(14f);
            av.setTextColor(Ui.MUTED);
            av.setPadding(0, Ui.dp(this, 4), 0, 0);
            card.addView(av, Ui.matchWrap());
        }

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(this, 10), 0, 0);
        TextView askBtn = Ui.button(this, "Ask " + Prefs.getBuddyName(this),
                Ui.ACCENT);
        askBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askDoubt(d);
            }
        });
        row.addView(askBtn, weighted(6));
        TextView resolveBtn = Ui.button(this,
                d.resolved ? "Reopen" : "Resolved", Ui.GREEN);
        resolveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                db.setDoubtResolved(d.id, !d.resolved);
                Ui.toast(DoubtsActivity.this, d.resolved
                        ? "Doubt reopened" : "Doubt marked resolved");
                refresh();
            }
        });
        row.addView(resolveBtn, weighted(6));
        TextView delBtn = Ui.button(this, "Delete", Ui.RED);
        delBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.confirm(DoubtsActivity.this, "Delete doubt?",
                        "Delete this doubt from the list?",
                        new Ui.ConfirmCallback() {
                            @Override
                            public void onYes() {
                                db.deleteReviewItem(d.id);
                                refresh();
                            }
                        });
            }
        });
        row.addView(delBtn, weighted(0));
        card.addView(row, Ui.matchWrap());
        return card;
    }

    private LinearLayout.LayoutParams weighted(int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (rightDp > 0) lp.rightMargin = Ui.dp(this, rightDp);
        return lp;
    }

    private void addManualDoubt() {
        Ui.longInput(this, "Add a doubt",
                "Write your doubt, e.g. Why is the sky blue?",
                "", new Ui.InputCallback() {
                    @Override
                    public void onInput(final String question) {
                        if (question == null || question.isEmpty()) return;
                        Ui.input(DoubtsActivity.this, "Topic",
                                "Topic (optional), e.g. Physics", "",
                                new Ui.InputCallback() {
                                    @Override
                                    public void onInput(String topic) {
                                        db.addDoubt(topic == null
                                                        || topic.isEmpty()
                                                        ? "General" : topic,
                                                question, "", "", "Manual");
                                        filter = 1;
                                        Ui.toast(DoubtsActivity.this,
                                                "Doubt saved - ask anytime");
                                        refresh();
                                    }
                                });
                    }
                });
    }

    /**
     * Asks this doubt in the Tutor chat, with its saved context.
     * Asking does not auto-resolve it - the student marks Resolved
     * when it is actually clear.
     */
    private void askDoubt(AppDb.ReviewItem d) {
        StringBuilder b = new StringBuilder();
        b.append("I have a doubt regarding this:\n\n");
        b.append("Topic: ").append(d.topic == null || d.topic.isEmpty()
                ? "General" : d.topic).append("\n");
        if (d.source != null && !d.source.isEmpty()) {
            b.append("Saved from: ").append(d.source).append("\n");
        }
        b.append("Question: ").append(d.question).append("\n");
        if (d.userAnswer != null && !d.userAnswer.isEmpty()) {
            b.append("\nMy answer: ").append(d.userAnswer).append("\n");
        }
        if (d.answer != null && !d.answer.isEmpty()) {
            b.append("Correct answer: ").append(d.answer).append("\n");
        }
        b.append("\nPlease explain this logically in detail, step by step.");
        AppDb.Chat tutor = findOrCreateTutorChat();
        if (tutor == null) {
            Ui.toast(this, "Couldn't open a chat with "
                    + Prefs.getBuddyName(this));
            return;
        }
        Intent i = new Intent(this, ChatActivity.class);
        i.putExtra("chat_id", tutor.id);
        i.putExtra(ChatActivity.EXTRA_AUTO_SEND, b.toString());
        startActivity(i);
    }

    private AppDb.Chat findOrCreateTutorChat() {
        AppDb.Skill tutor = db.getSkillByName(Skills.NAME_DEFAULT);
        if (tutor != null) {
            List<AppDb.Chat> agents = db.listChats(AppDb.CHAT_AGENT);
            for (AppDb.Chat c : agents) {
                if (c.skillIdList().contains(tutor.id)) return c;
            }
        }
        long skillId = tutor == null ? 0 : tutor.id;
        long id = db.createChat(Prefs.getBuddyName(this) + " Tutor",
                AppDb.CHAT_AGENT, null, skillId); // null = follow Chats model selector
        return db.getChat(id);
    }

    private View spacer() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 4)));
        return v;
    }
}
