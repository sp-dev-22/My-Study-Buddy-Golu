package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * AI memory: short facts about the student that Golu remembers and uses in
 * every chat (when memory is ON). Facts can be added by hand or suggested
 * from past chats by the background model. Tap a fact (or its Edit
 * button) to edit its value; long-press for Edit / Delete (Batch 4).
 * Edits persist in AppDb and ride along in the normal backup.
 */
public class MemoryActivity extends Activity {

    private static final int REQ_IMPORT = 2102;

    private static final String SUGGEST_SYSTEM =
            "You are a memory assistant. Read the chat and extract up to 5 short facts "
                    + "about the student (name, subjects, exam, goals, likes). Reply ONLY with "
                    + "one fact per line, each starting with '- '. Never repeat a fact that is "
                    + "already remembered (they are listed after the chat), never repeat the "
                    + "same fact twice in different words or languages, and do not rephrase an "
                    + "already-remembered fact as if it were new - only genuinely new facts, or "
                    + "a clearly fuller version of an old one. If nothing new is worth "
                    + "remembering, reply with nothing.";

    private AppDb db;
    private List<AppDb.Fact> facts;
    private ListView listView;
    private FactAdapter adapter;
    private TextView toggleBtn;
    private TextView suggestBtn;
    private boolean destroyed = false;
    private boolean suggesting = false;
    private ProgressDialog suggestProgress;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        db = new AppDb(this);

        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "Memory"), Ui.matchWrap());

        // toggle + add fact row
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 4));

        toggleBtn = Ui.button(this, "", Ui.ACCENT);
        toggleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setMemoryEnabled(MemoryActivity.this,
                        !Prefs.isMemoryEnabled(MemoryActivity.this));
                refreshToggle();
            }
        });
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        toggleLp.rightMargin = Ui.dp(this, 6);
        btnRow.addView(toggleBtn, toggleLp);

        TextView addBtn = Ui.button(this, "+ Add fact", Ui.GREEN);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.longInput(MemoryActivity.this, "Add a fact",
                        "e.g. Preparing for Class 10 board exams, weak in Maths",
                        "", new Ui.InputCallback() {
                            @Override
                            public void onInput(String text) {
                                if (text == null || text.trim().isEmpty()) return;
                                AppDb.MemoryAddResult r = db.addMemoryDeduped(text);
                                Ui.toast(MemoryActivity.this, r.added
                                        ? "Fact saved to memory"
                                        : r.merged
                                        ? "Updated the fact already in memory"
                                        : "Already in memory - not added again");
                                refresh();
                            }
                        });
            }
        });
        btnRow.addView(addBtn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(btnRow, Ui.matchWrap());

        // suggest button
        suggestBtn = Ui.button(this, "Suggest from chats", Ui.BLUE);
        LinearLayout.LayoutParams sgLp = Ui.matchWrap();
        sgLp.leftMargin = Ui.dp(this, 10);
        sgLp.rightMargin = Ui.dp(this, 10);
        sgLp.topMargin = Ui.dp(this, 4);
        sgLp.bottomMargin = Ui.dp(this, 4);
        suggestBtn.setLayoutParams(sgLp);
        suggestBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onSuggest();
            }
        });
        root.addView(suggestBtn);

        // export / import row
        LinearLayout portRow = new LinearLayout(this);
        portRow.setOrientation(LinearLayout.HORIZONTAL);
        portRow.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        TextView exportBtn = Ui.button(this, "Export", Ui.BLUE);
        exportBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onExport();
            }
        });
        LinearLayout.LayoutParams expLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        expLp.rightMargin = Ui.dp(this, 6);
        portRow.addView(exportBtn, expLp);
        TextView importBtn = Ui.button(this, "Import", Ui.GREEN);
        importBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                DataPort.launchOpen(MemoryActivity.this, REQ_IMPORT);
            }
        });
        portRow.addView(importBtn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(portRow, Ui.matchWrap());

        listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 8));
        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView emptyView = Ui.empty(this,
                Prefs.getBuddyName(this) + " remembers nothing yet.\nAdd a fact, or let "
                        + Prefs.getBuddyName(this) + " suggest facts from your chats.");
        root.addView(emptyView, Ui.matchWrap());
        listView.setEmptyView(emptyView);

        setContentView(root);

        adapter = new FactAdapter();
        listView.setAdapter(adapter);
        // Tap a memory to edit its value.
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view,
                                    int position, long id) {
                if (facts == null || position < 0 || position >= facts.size()) {
                    return;
                }
                editFact(facts.get(position));
            }
        });
        listView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                final AppDb.Fact fact = facts.get(position);
                new AlertDialog.Builder(MemoryActivity.this)
                        .setTitle("Memory")
                        .setItems(new String[]{"Edit value", "Delete"},
                                new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int which) {
                                        if (which == 0) {
                                            editFact(fact);
                                        } else {
                                            confirmDeleteFact(fact);
                                        }
                                    }
                                })
                        .setNegativeButton("Cancel", null)
                        .show();
                return true;
            }
        });

        refreshToggle();
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshToggle();
        refresh();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        dismissSuggestProgress();
        super.onDestroy();
    }

    private void dismissSuggestProgress() {
        if (suggestProgress != null) {
            try { suggestProgress.dismiss(); } catch (Exception ignored) { }
            suggestProgress = null;
        }
    }

    /** Ends a Suggest run: progress off, button back, guard cleared. */
    private void finishSuggest() {
        suggesting = false;
        dismissSuggestProgress();
        if (suggestBtn != null) {
            suggestBtn.setEnabled(true);
            suggestBtn.setText("Suggest from chats");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (FileActions.handleActivityResult(this, requestCode, resultCode, data)) {
            return;
        }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (requestCode == REQ_IMPORT) {
            DataPort.runImport(this, DataPort.TYPE_MEMORY, uri,
                    new DataPort.ImportDone() {
                        @Override
                        public void onImported(DataPort.Result res) {
                            if (res.ok) {
                                Ui.showText(MemoryActivity.this, "Import finished", res.message);
                                refresh();
                            } else {
                                Ui.showErrorDialog(MemoryActivity.this, "Import failed", res.error);
                            }
                        }
                    });
        }
    }

    /** Edit one memory value and save it (deduped, persisted). */
    private void editFact(final AppDb.Fact fact) {
        Ui.longInput(this, "Edit memory value",
                "What should Golu remember instead?",
                fact.fact, new Ui.InputCallback() {
                    @Override
                    public void onInput(String text) {
                        if (text == null || text.trim().isEmpty()) {
                            Ui.toast(MemoryActivity.this,
                                    "Memory value cannot be empty - "
                                            + "use Delete to forget it");
                            return;
                        }
                        AppDb.MemoryAddResult r =
                                db.updateMemory(fact.id, text);
                        Ui.toast(MemoryActivity.this, r.added
                                ? "Memory updated"
                                : r.merged
                                ? "Merged with the same memory already saved"
                                : "No change");
                        refresh();
                    }
                });
    }

    private void confirmDeleteFact(final AppDb.Fact fact) {
        Ui.confirm(this, "Forget this?",
                "Delete this memory? " + Prefs.getBuddyName(this)
                        + " will no longer use it in chats.",
                new Ui.ConfirmCallback() {
                    @Override
                    public void onYes() {
                        db.deleteMemory(fact.id);
                        refresh();
                    }
                });
    }

    private void onExport() {
        if (facts == null || facts.isEmpty()) {
            Ui.toast(this, "No memories to export yet");
            return;
        }
        Ui.singleChoice(this, "Export memory as", new String[]{"JSON", "PDF", "ZIP"}, 0,
                new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        // Batch 2: destination choice via FileActions
                        FileActions.showExport(MemoryActivity.this,
                                DataPort.TYPE_MEMORY, "memory", "memory", "memories",
                                index, null);
                    }
                });
    }

    private void refreshToggle() {
        toggleBtn.setText("Memory: " + (Prefs.isMemoryEnabled(this) ? "ON" : "OFF"));
    }

    private void refresh() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                // Merge duplicates older builds already stored
                // (normalized/variant comparison); 0 once clean.
                final int dupesRemoved = db.dedupeExistingMemory();
                final List<AppDb.Fact> loaded = db.listMemory();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        facts = loaded;
                        adapter.notifyDataSetChanged();
                        if (dupesRemoved > 0) {
                            Ui.toast(MemoryActivity.this,
                                    dupesRemoved + " duplicate memor"
                                            + (dupesRemoved == 1 ? "y" : "ies")
                                            + " merged");
                        }
                    }
                });
            }
        }).start();
    }

    private void onSuggest() {
        if (suggesting) return; // double-tap cannot start a second run
        String taskKey = Prefs.getTaskApiKey(this, Prefs.TASK_MEMORY);
        if (taskKey == null || taskKey.trim().isEmpty()) {
            Ui.toast(this, "Add your Gemini API key in Settings");
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        suggesting = true;
        suggestBtn.setEnabled(false);
        suggestBtn.setText("Suggesting...");
        // Immediate, visible feedback (v0.4.2.0): before this the tap
        // showed nothing until the reply popup arrived, and a failure
        // in the gathering thread died silently with the button stuck.
        suggestProgress = new ProgressDialog(this);
        suggestProgress.setTitle("Suggest from chats");
        suggestProgress.setMessage("Reading your recent chats and asking "
                + Prefs.getTaskModel(this, Prefs.TASK_MEMORY) + "...");
        suggestProgress.setCancelable(false);
        try { suggestProgress.show(); } catch (Exception ignored) { }
        // gather the chat history off the UI thread; every callback below
        // checks "destroyed" so leaving this screen early cannot crash
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    gatherAndSuggest();
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (destroyed) return;
                            finishSuggest();
                            Ui.showErrorDialog(MemoryActivity.this,
                                    "Suggest from chats failed",
                                    "Could not read your chats. "
                                            + (e.getMessage() == null
                                            ? e.toString() : e.getMessage()));
                        }
                    });
                }
            }
        }).start();
    }

    /** Runs on a background thread; posts the AI call back to the UI. */
    private void gatherAndSuggest() {
        // last 20 messages across agent chats + the conversation chat
        List<AppDb.Msg> all = new ArrayList<>();
        List<AppDb.Chat> chats = db.listChats(AppDb.CHAT_AGENT);
        AppDb.Chat convo = db.getChatByKind(AppDb.CHAT_CONVERSATION);
        if (convo != null) chats.add(convo);
        for (AppDb.Chat c : chats) {
            all.addAll(db.lastMessages(c.id, 20));
        }
        Collections.sort(all, new Comparator<AppDb.Msg>() {
            @Override
            public int compare(AppDb.Msg a, AppDb.Msg b) {
                if (a.created < b.created) return -1;
                if (a.created > b.created) return 1;
                return 0;
            }
        });
        if (all.size() > 20) {
            all = new ArrayList<>(all.subList(all.size() - 20, all.size()));
        }
        StringBuilder b = new StringBuilder();
        for (AppDb.Msg m : all) {
            b.append(AppDb.ROLE_USER.equals(m.role) ? "user: "
                    : Prefs.getBuddyName(MemoryActivity.this) + ": ");
            b.append(m.text).append('\n');
        }
        String chatText = b.toString();
        if (chatText.length() > 6000) {
            chatText = chatText.substring(chatText.length() - 6000);
        }
        List<AppDb.Fact> known = db.listMemory();
        if (!known.isEmpty()) {
            StringBuilder kb = new StringBuilder(chatText);
            kb.append("\n[Already remembered - do not repeat these]\n");
            for (AppDb.Fact f : known) {
                kb.append("- ").append(f.fact).append('\n');
            }
            chatText = kb.toString();
        }
        final String text = chatText;
        final boolean empty = all.isEmpty();
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (destroyed) return;
                if (empty) {
                    finishSuggest();
                    Ui.toast(MemoryActivity.this,
                            "No chats yet to learn from - chat with "
                                    + Prefs.getBuddyName(MemoryActivity.this)
                                    + " first!");
                    return;
                }
                if (suggestProgress != null) {
                    suggestProgress.setMessage("Asking "
                            + Prefs.getTaskModel(MemoryActivity.this,
                                    Prefs.TASK_MEMORY)
                            + " for facts worth remembering...");
                }
                GeminiClient.generateSimple(
                        Prefs.getTaskApiKey(MemoryActivity.this,
                                Prefs.TASK_MEMORY),
                        Prefs.getTaskModel(MemoryActivity.this,
                                Prefs.TASK_MEMORY),
                        SUGGEST_SYSTEM, text, false, new GeminiClient.Callback() {
                            @Override
                            public void onOk(String reply) {
                                if (destroyed) return;
                                finishSuggest();
                                try {
                                    showSuggestedFacts(reply);
                                } catch (Exception e) {
                                    Ui.showErrorDialog(MemoryActivity.this,
                                            "Suggest from chats failed",
                                            e.getMessage() == null
                                                    ? e.toString()
                                                    : e.getMessage());
                                }
                            }

                            @Override
                            public void onError(String message) {
                                if (destroyed) return;
                                finishSuggest();
                                Ui.showErrorDialog(MemoryActivity.this,
                                        "Gemini error", message);
                            }
                        });
            }
        });
    }

    private void showSuggestedFacts(String reply) {
        final List<String> lines = new ArrayList<>();
        if (reply != null) {
            for (String raw : reply.split("\n")) {
                String line = raw.trim();
                if (line.startsWith("- ")) {
                    String fact = line.substring(2).trim();
                    if (!fact.isEmpty()) lines.add(fact);
                }
            }
        }
        if (lines.isEmpty()) {
            Ui.toast(this, "Nothing new worth remembering found");
            return;
        }
        // Split suggestions into genuinely new vs already known
        // (normalized/variant comparison, duplicates within this
        // batch included) so the dialog and its counts are honest
        // before anything is saved.
        final List<String> fresh = new ArrayList<>();
        int alreadyKnown = 0;
        for (String fact : lines) {
            boolean dupe = db.hasMemory(fact);
            if (!dupe) {
                for (String kept : fresh) {
                    if (AppDb.isSameMemoryFact(fact, kept)) {
                        dupe = true;
                        break;
                    }
                }
            }
            if (dupe) alreadyKnown++;
            else fresh.add(fact);
        }
        if (fresh.isEmpty()) {
            Ui.toast(this, "All " + lines.size()
                    + " suggested fact(s) are already in memory - "
                    + "nothing added");
            return;
        }
        StringBuilder b = new StringBuilder();
        for (String fact : fresh) b.append("- ").append(fact).append('\n');
        if (alreadyKnown > 0) {
            b.append('\n').append(alreadyKnown)
                    .append(" suggestion(s) already in memory will be skipped.");
        }
        TextView tv = new TextView(this);
        tv.setText(b.toString());
        tv.setTextSize(14f);
        tv.setTextColor(Ui.INK);
        tv.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        final int skippedKnown = alreadyKnown;
        new AlertDialog.Builder(this)
                .setTitle("Suggested facts")
                .setView(sv)
                .setPositiveButton("Add all", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                // Dedupe again at write time (stored
                                // facts + within the batch) and report
                                // the real added/merged/skipped counts.
                                final AppDb.MemoryBatchResult r =
                                        db.addMemoriesDeduped(fresh);
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (destroyed) return;
                                        refresh();
                                        Ui.toast(MemoryActivity.this,
                                                r.added + " added"
                                                        + (r.merged > 0
                                                        ? ", " + r.merged + " merged/updated"
                                                        : "")
                                                        + ", " + (r.skipped + skippedKnown)
                                                        + " already known (skipped)");
                                    }
                                });
                            }
                        }).start();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static String fmt(long t) {
        return new SimpleDateFormat("dd MMM yyyy", Locale.US).format(new Date(t));
    }

    private class FactAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return facts == null ? 0 : facts.size();
        }

        @Override
        public Object getItem(int position) {
            return facts.get(position);
        }

        @Override
        public long getItemId(int position) {
            return facts.get(position).id;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            AppDb.Fact fact = facts.get(position);
            LinearLayout outer = new LinearLayout(MemoryActivity.this);
            outer.setOrientation(LinearLayout.VERTICAL);
            outer.setPadding(0, 0, 0, Ui.dp(MemoryActivity.this, 8));

            LinearLayout card = Ui.card(MemoryActivity.this);
            TextView text = new TextView(MemoryActivity.this);
            text.setText(fact.fact);
            text.setTextSize(15f);
            text.setTextColor(Ui.INK);
            card.addView(text, Ui.matchWrap());

            TextView sub = new TextView(MemoryActivity.this);
            sub.setText(fmt(fact.created) + "  •  tap to edit");
            sub.setTextSize(12f);
            sub.setTextColor(Ui.MUTED);
            card.addView(sub, Ui.matchWrap());

            LinearLayout actions = new LinearLayout(MemoryActivity.this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(0, Ui.dp(MemoryActivity.this, 8), 0, 0);
            final AppDb.Fact rowFact = fact;
            TextView editBtn = Ui.button(MemoryActivity.this, "Edit", Ui.ACCENT);
            editBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    editFact(rowFact);
                }
            });
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            elp.rightMargin = Ui.dp(MemoryActivity.this, 6);
            actions.addView(editBtn, elp);
            TextView deleteBtn = Ui.button(MemoryActivity.this, "Delete", Ui.RED);
            deleteBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmDeleteFact(rowFact);
                }
            });
            actions.addView(deleteBtn, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(actions, Ui.matchWrap());

            outer.addView(card, Ui.matchWrap());
            return outer;
        }
    }
}
