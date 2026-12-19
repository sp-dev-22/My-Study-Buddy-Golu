package com.spdev.mypetgolu;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Study Popups (Batch 5, from SP Launcher flashcards): cards arrive
 * from card-file import, are grouped by deck, and pop up as
 * notifications inside a daily window (Show -> answer -> True/False).
 * They are notifications, not screen overlays - Golu does not ask
 * for the draw-over-apps permission, same as SP Launcher.
 */
public class StudyPopupsActivity extends Activity {

    private static final int REQ_CARD_FILE = 3101;

    private List<JSONObject> cards = new ArrayList<>();
    private JSONObject settings;
    private String search = "";
    private boolean destroyed = false;
    // practice state
    private List<JSONObject> practiceQueue;
    private int practiceIndex = 0;
    private boolean practiceShown = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (practiceQueue == null) refresh();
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
                final List<JSONObject> loaded = StudyTools.cards(
                        StudyPopupsActivity.this);
                final JSONObject loadedSettings = StudyTools.popupSettings(
                        StudyPopupsActivity.this);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        cards = loaded;
                        settings = loadedSettings;
                        buildUi();
                    }
                });
            }
        }).start();
    }

    private void saveCards() {
        StudyTools.save(this, StudyTools.T_CARDS, cards);
    }

    private void buildUi() {
        if (practiceQueue != null) {
            buildPractice();
            return;
        }
        LinearLayout body = ToolUi.scaffold(this, "Study Popups");
        long now = System.currentTimeMillis();
        int mastered = 0, due = 0;
        for (JSONObject card : cards) {
            if (card.optBoolean("locked", false)) mastered++;
            else {
                long d = StudyTools.lng(card, "nextDueMillis");
                if (d == 0 || d <= now) due++;
            }
        }
        body.addView(ToolUi.intro(this,
                cards.size() + " card(s)  •  " + mastered + " mastered  •  "
                        + due + " due\nPopups are notifications inside "
                        + "your chosen hours - tap Show, then True or "
                        + "False. No overlay permission needed."),
                Ui.matchWrap());

        // settings card
        LinearLayout setCard = ToolUi.card(this);
        boolean enabled = settings.optBoolean("enabled", false);
        setCard.addView(ToolUi.text(this,
                "Popups " + (enabled ? "ON" : "OFF") + "  •  "
                        + ToolUi.timeLabel(settings.optInt("start", 540))
                        + " – " + ToolUi.timeLabel(settings.optInt("stop", 1260))
                        + "  •  every " + settings.optInt("interval", 10)
                        + " min", 15f, true, Ui.INK), Ui.matchWrap());
        if (enabled && settings.optInt("stop", 1260)
                <= settings.optInt("start", 540)) {
            setCard.addView(ToolUi.text(this,
                    "Stop time is before start time, so popups will "
                            + "never fire. Fix the window.", 13f, false,
                    Ui.RED), Ui.matchWrap());
        }
        setCard.addView(ToolUi.chipRow(this,
                new String[]{enabled ? "Turn OFF" : "Turn ON", "Start",
                        "Stop", "Interval"},
                new ToolUi.Action[]{
                        new ToolUi.Action() {
                            @Override public void run() {
                                StudyTools.put(settings, "enabled",
                                        !settings.optBoolean("enabled", false));
                                StudyTools.savePopupSettings(
                                        StudyPopupsActivity.this, settings);
                                buildUi();
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                pickWindowTime("start");
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                pickWindowTime("stop");
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                Ui.input(StudyPopupsActivity.this,
                                        "Interval (minutes)", "e.g. 10",
                                        String.valueOf(settings.optInt(
                                                "interval", 10)),
                                        new Ui.InputCallback() {
                                            @Override
                                            public void onInput(String text) {
                                                try {
                                                    int v = Integer.parseInt(text);
                                                    if (v < 1) v = 1;
                                                    StudyTools.put(settings,
                                                            "interval", v);
                                                    StudyTools.savePopupSettings(
                                                            StudyPopupsActivity.this,
                                                            settings);
                                                    buildUi();
                                                } catch (Exception e) {
                                                    Ui.toast(StudyPopupsActivity.this,
                                                            "Enter a number");
                                                }
                                            }
                                        });
                            }
                        }}), Ui.matchWrap());
        body.addView(setCard, Ui.matchWrap());

        body.addView(ToolUi.bigButton(this, "▶ Practice unlocked cards",
                Ui.ACCENT, new ToolUi.Action() {
                    @Override
                    public void run() {
                        practiceQueue = new ArrayList<>();
                        for (JSONObject card : cards) {
                            if (!card.optBoolean("locked", false)) {
                                practiceQueue.add(card);
                            }
                        }
                        practiceIndex = 0;
                        practiceShown = false;
                        if (practiceQueue.isEmpty()) {
                            practiceQueue = null;
                            Ui.toast(StudyPopupsActivity.this,
                                    "No unlocked cards to practice");
                            return;
                        }
                        buildUi();
                    }
                }));
        body.addView(ToolUi.bigButton(this, "Import card file (JSON)",
                Ui.BLUE, new ToolUi.Action() {
                    @Override
                    public void run() {
                        DataPort.launchOpen(StudyPopupsActivity.this,
                                REQ_CARD_FILE);
                    }
                }));
        body.addView(ToolUi.bigButton(this, "+ Add card by hand", Ui.GREEN,
                new ToolUi.Action() {
                    @Override
                    public void run() {
                        editCard(null);
                    }
                }));

        final EditText searchBox = Ui.searchBox(this);
        searchBox.setText(search);
        LinearLayout.LayoutParams slp = Ui.matchWrap();
        slp.topMargin = Ui.dp(this, 12);
        body.addView(searchBox, slp);
        body.addView(ToolUi.chipRow(this,
                new String[]{"Search", "Clear search"},
                new ToolUi.Action[]{
                        new ToolUi.Action() {
                            @Override public void run() {
                                search = searchBox.getText().toString();
                                buildUi();
                            }
                        },
                        new ToolUi.Action() {
                            @Override public void run() {
                                search = "";
                                buildUi();
                            }
                        }}), Ui.matchWrap());

        // decks
        Map<String, List<JSONObject>> decks = new LinkedHashMap<>();
        String q = search.trim().toLowerCase();
        for (JSONObject card : cards) {
            if (!q.isEmpty()
                    && !StudyTools.str(card, "front").toLowerCase().contains(q)
                    && !StudyTools.str(card, "back").toLowerCase().contains(q)
                    && !StudyTools.str(card, "deck").toLowerCase().contains(q)) {
                continue;
            }
            String deck = StudyTools.str(card, "deck");
            if (!decks.containsKey(deck)) decks.put(deck, new ArrayList<JSONObject>());
            decks.get(deck).add(card);
        }
        if (cards.isEmpty()) {
            body.addView(Ui.empty(this,
                    "No cards yet. Import a card file, add one by hand, "
                            + "or import your SP Launcher data from "
                            + "Settings."), Ui.matchWrap());
        }
        for (Map.Entry<String, List<JSONObject>> e : decks.entrySet()) {
            body.addView(deckCard(e.getKey(), e.getValue()), Ui.matchWrap());
        }
        if (!cards.isEmpty()) {
            body.addView(ToolUi.bigButton(this, "Clear all cards", Ui.RED,
                    new ToolUi.Action() {
                        @Override
                        public void run() {
                            Ui.confirm(StudyPopupsActivity.this,
                                    "Clear all cards?",
                                    "Delete all " + cards.size()
                                            + " popup card(s)?",
                                    new Ui.ConfirmCallback() {
                                        @Override
                                        public void onYes() {
                                            cards.clear();
                                            saveCards();
                                            buildUi();
                                        }
                                    });
                        }
                    }));
        }
    }

    private LinearLayout deckCard(final String deck,
                                  List<JSONObject> deckCards) {
        LinearLayout card = ToolUi.card(this);
        boolean on = StudyTools.deckEnabled(settings, deck);
        card.addView(ToolUi.text(this,
                (deck.isEmpty() ? "(no deck)" : deck) + "  •  "
                        + deckCards.size() + " card(s)  •  popups "
                        + (on ? "ON" : "OFF"), 15f, true, Ui.INK),
                Ui.matchWrap());
        card.addView(ToolUi.chipRow(this,
                new String[]{on ? "Deck OFF" : "Deck ON"},
                new ToolUi.Action[]{new ToolUi.Action() {
                    @Override
                    public void run() {
                        JSONArray disabled = settings.optJSONArray(
                                "disabledDecks");
                        List<String> list = new ArrayList<>();
                        if (disabled != null) {
                            for (int i = 0; i < disabled.length(); i++) {
                                list.add(disabled.optString(i, ""));
                            }
                        }
                        if (list.contains(deck)) list.remove(deck);
                        else list.add(deck);
                        JSONArray arr = new JSONArray();
                        for (String d : list) arr.put(d);
                        StudyTools.put(settings, "disabledDecks", arr);
                        StudyTools.savePopupSettings(
                                StudyPopupsActivity.this, settings);
                        buildUi();
                    }
                }}), Ui.matchWrap());
        for (final JSONObject c : deckCards) {
            String state = c.optBoolean("locked", false) ? "mastered"
                    : "stage " + c.optInt("repeatStage", 0)
                    + (StudyTools.lng(c, "nextDueMillis") > 0
                    ? ", due " + StudyTools.fmtTime(
                    StudyTools.lng(c, "nextDueMillis")) : ", due now");
            TextView tv = ToolUi.text(this,
                    "• " + StudyTools.str(c, "front") + "\n  → "
                            + StudyTools.str(c, "back") + "  (" + state + ")",
                    13f, false, Ui.INK);
            tv.setPadding(0, Ui.dp(this, 6), 0, 0);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    ToolUi.options(StudyPopupsActivity.this, "Card",
                            new String[]{"Edit", "Delete"},
                            new ToolUi.Action[]{
                                    new ToolUi.Action() {
                                        @Override public void run() {
                                            editCard(c);
                                        }
                                    },
                                    new ToolUi.Action() {
                                        @Override public void run() {
                                            cards.remove(c);
                                            saveCards();
                                            buildUi();
                                        }
                                    }});
                }
            });
            card.addView(tv, Ui.matchWrap());
        }
        return card;
    }

    private void pickWindowTime(final String key) {
        ToolUi.pickTimeOfDay(this, settings.optInt(key, 540),
                new ToolUi.TimeCallback() {
                    @Override
                    public void onTime(long minutes) {
                        StudyTools.put(settings, key, (int) minutes);
                        StudyTools.savePopupSettings(
                                StudyPopupsActivity.this, settings);
                        buildUi();
                    }
                });
    }

    private void editCard(final JSONObject existing) {
        ToolUi.fields(this, existing == null ? "Add card" : "Edit card",
                new String[]{"Front (question)", "Back (answer)", "Deck"},
                new String[]{existing == null ? "" : StudyTools.str(existing, "front"),
                        existing == null ? "" : StudyTools.str(existing, "back"),
                        existing == null ? "" : StudyTools.str(existing, "deck")},
                null, new ToolUi.FieldsCallback() {
                    @Override
                    public void onFields(String[] v) {
                        if (v[0].isEmpty() || v[1].isEmpty()) {
                            Ui.toast(StudyPopupsActivity.this,
                                    "Front and back are both needed");
                            return;
                        }
                        JSONObject card = existing;
                        if (card == null) {
                            card = StudyTools.obj();
                            StudyTools.put(card, "id", StudyTools.newId());
                            StudyTools.put(card, "locked", false);
                            StudyTools.put(card, "repeatStage", 0);
                            cards.add(card);
                        }
                        StudyTools.put(card, "front", v[0]);
                        StudyTools.put(card, "back", v[1]);
                        StudyTools.put(card, "deck", v[2]);
                        saveCards();
                        buildUi();
                    }
                });
    }

    // ------------------------------------------------------------ practice

    private void buildPractice() {
        LinearLayout body = ToolUi.scaffold(this, "Practice");
        if (practiceIndex >= practiceQueue.size()) {
            body.addView(Ui.empty(this, "Practice finished. Well done!"),
                    Ui.matchWrap());
            body.addView(ToolUi.bigButton(this, "Back to Study Popups",
                    Ui.ACCENT, new ToolUi.Action() {
                        @Override
                        public void run() {
                            practiceQueue = null;
                            refresh();
                        }
                    }));
            return;
        }
        final JSONObject card = practiceQueue.get(practiceIndex);
        body.addView(ToolUi.intro(this,
                "Card " + (practiceIndex + 1) + " of "
                        + practiceQueue.size()
                        + (StudyTools.str(card, "deck").isEmpty() ? ""
                        : "  •  " + StudyTools.str(card, "deck"))),
                Ui.matchWrap());
        LinearLayout cardView = ToolUi.card(this);
        cardView.addView(ToolUi.text(this, StudyTools.str(card, "front"),
                17f, true, Ui.INK), Ui.matchWrap());
        if (practiceShown) {
            TextView back = ToolUi.text(this,
                    "Answer: " + StudyTools.str(card, "back"),
                    15f, false, Ui.GREEN);
            back.setPadding(0, Ui.dp(this, 10), 0, 0);
            cardView.addView(back, Ui.matchWrap());
        }
        body.addView(cardView, Ui.matchWrap());
        if (!practiceShown) {
            body.addView(ToolUi.bigButton(this, "Show answer", Ui.BLUE,
                    new ToolUi.Action() {
                        @Override
                        public void run() {
                            practiceShown = true;
                            buildUi();
                        }
                    }));
        } else {
            body.addView(ToolUi.bigButton(this, "Got it ✓", Ui.GREEN,
                    new ToolUi.Action() {
                        @Override
                        public void run() {
                            gradePractice(card, true);
                        }
                    }));
            body.addView(ToolUi.bigButton(this, "Again ✗", Ui.RED,
                    new ToolUi.Action() {
                        @Override
                        public void run() {
                            gradePractice(card, false);
                        }
                    }));
        }
        body.addView(ToolUi.bigButton(this, "Stop practice", Ui.ACCENT,
                new ToolUi.Action() {
                    @Override
                    public void run() {
                        practiceQueue = null;
                        refresh();
                    }
                }));
    }

    private void gradePractice(JSONObject card, boolean correct) {
        StudyTools.gradeCard(card, correct);
        saveCards();
        practiceIndex++;
        practiceShown = false;
        buildUi();
    }

    // ------------------------------------------------------------ card file

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_CARD_FILE || resultCode != RESULT_OK
                || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    String name = DataPort.displayName(
                            StudyPopupsActivity.this, uri);
                    String deck = name == null ? "Imported cards" : name;
                    int dot = deck.lastIndexOf('.');
                    if (dot > 0) deck = deck.substring(0, dot);
                    InputStream in = getContentResolver().openInputStream(uri);
                    if (in == null) throw new Exception("Could not open file");
                    byte[] bytes;
                    try {
                        bytes = DataPort.readAllCapped(in, 10L * 1024 * 1024);
                    } finally {
                        in.close();
                    }
                    List<JSONObject> parsed = LauncherImport.parseCardFile(
                            new String(bytes, "UTF-8"), deck);
                    if (parsed.isEmpty()) {
                        msg = "No cards found in that file";
                    } else {
                        int added = 0, skipped = 0;
                        for (JSONObject card : parsed) {
                            boolean dup = false;
                            for (JSONObject existing : cards) {
                                if (StudyTools.str(existing, "front").equals(
                                        StudyTools.str(card, "front"))
                                        && StudyTools.str(existing, "back").equals(
                                        StudyTools.str(card, "back"))
                                        && StudyTools.str(existing, "deck").equals(
                                        StudyTools.str(card, "deck"))) {
                                    dup = true;
                                    break;
                                }
                            }
                            if (dup) skipped++;
                            else {
                                cards.add(card);
                                added++;
                            }
                        }
                        saveCards();
                        msg = added + " card(s) imported"
                                + (skipped > 0 ? ", " + skipped
                                + " duplicate(s) skipped" : "");
                    }
                } catch (Exception e) {
                    msg = "Import failed: " + e.getMessage();
                }
                final String toast = msg;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        Ui.toast(StudyPopupsActivity.this, toast);
                        refresh();
                    }
                });
            }
        }).start();
    }
}
