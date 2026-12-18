package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Locale;

/**
 * In-app text viewer (Batch 3 feedback): text and JSON files open
 * directly here on tap - from Files, from a chat attachment, from a
 * generated export - exactly like PDFs open in the PDF Reader, with
 * no extra menu in between. JSON is pretty-printed in monospace;
 * plain text / markdown is shown with RichText formatting.
 * The Actions button offers Download / Share / Save a copy.
 */
public class TextReaderActivity extends Activity {

    public static final String EXTRA_PATH = "text_path";
    public static final String EXTRA_TITLE = "text_title";

    private static final int MAX_BYTES = 512 * 1024;

    private File file;
    private String title;
    private boolean destroyed = false;

    // Batch 4 voice: read this file aloud (play / pause / stop)
    private TtsReader ttsReader;
    private TextView voicePlayBtn;
    private String loadedText = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);

        String path = getIntent().getStringExtra(EXTRA_PATH);
        title = getIntent().getStringExtra(EXTRA_TITLE);
        if (title == null || title.isEmpty()) title = "Text file";
        file = path == null ? null : new File(path);

        LinearLayout root = Ui.column(this);
        LinearLayout bar = Ui.topBar(this, title);
        TextView actionsBtn = new TextView(this);
        actionsBtn.setText("Actions");
        actionsBtn.setTextSize(13f);
        actionsBtn.setTypeface(Typeface.DEFAULT_BOLD);
        actionsBtn.setTextColor(Ui.ON_ACCENT);
        actionsBtn.setPadding(Ui.dp(this, 12), Ui.dp(this, 7),
                Ui.dp(this, 12), Ui.dp(this, 7));
        actionsBtn.setBackground(Ui.pill(this, Ui.ACCENT, 0, 12));
        actionsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showActions();
            }
        });
        bar.addView(actionsBtn, Ui.wrapWrap());
        root.addView(bar, Ui.matchWrap());

        ScrollView sv = new ScrollView(this);
        final TextView body = new TextView(this);
        body.setText("Loading...");
        body.setTextSize(15f);
        body.setTextColor(Ui.INK);
        body.setTextIsSelectable(true);
        body.setPadding(Ui.dp(this, 14), Ui.dp(this, 10),
                Ui.dp(this, 14), Ui.dp(this, 18));
        sv.addView(body, Ui.matchWrap());
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Voice row (TTS warms up on load inside TtsReader).
        ttsReader = new TtsReader(this, new TtsReader.Listener() {
            @Override
            public void onState(boolean playing, boolean paused) {
                if (voicePlayBtn != null) {
                    voicePlayBtn.setText(playing && !paused
                            ? "🔊 Reading..."
                            : paused ? "▶ Resume" : "▶ Play");
                }
            }
        });
        LinearLayout voiceRow = new LinearLayout(this);
        voiceRow.setOrientation(LinearLayout.HORIZONTAL);
        voiceRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        voiceRow.setBackgroundColor(Ui.PANEL);
        voiceRow.setPadding(Ui.dp(this, 10), Ui.dp(this, 8),
                Ui.dp(this, 10), Ui.dp(this, 10));
        TextView voiceLabel = new TextView(this);
        voiceLabel.setText("Listen:");
        voiceLabel.setTextSize(13f);
        voiceLabel.setTypeface(Typeface.DEFAULT_BOLD);
        voiceLabel.setTextColor(Ui.MUTED);
        voiceRow.addView(voiceLabel, Ui.wrapWrap());
        voicePlayBtn = Ui.button(this, "▶ Play", Ui.ACCENT);
        voicePlayBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onVoicePlay();
            }
        });
        LinearLayout.LayoutParams vpLp = Ui.wrapWrap();
        vpLp.leftMargin = Ui.dp(this, 8);
        voiceRow.addView(voicePlayBtn, vpLp);
        TextView pauseBtn = Ui.button(this, "⏸ Pause", Ui.BLUE);
        pauseBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ttsReader != null) ttsReader.pause();
            }
        });
        LinearLayout.LayoutParams paLp = Ui.wrapWrap();
        paLp.leftMargin = Ui.dp(this, 8);
        voiceRow.addView(pauseBtn, paLp);
        TextView stopBtn = Ui.button(this, "■ Stop", Ui.RED);
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ttsReader != null) ttsReader.stop();
            }
        });
        LinearLayout.LayoutParams stLp = Ui.wrapWrap();
        stLp.leftMargin = Ui.dp(this, 8);
        voiceRow.addView(stopBtn, stLp);
        root.addView(voiceRow, Ui.matchWrap());

        setContentView(root);

        if (file == null || !file.isFile()) {
            body.setText("This file is missing from the device.");
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                String text;
                boolean truncated = false;
                try {
                    Object[] read = readCapped(file);
                    text = (String) read[0];
                    truncated = (Boolean) read[1];
                } catch (Exception e) {
                    String m = e.getMessage();
                    text = "Could not read this file: "
                            + (m == null || m.isEmpty() ? "unknown error" : m);
                }
                if (text.trim().isEmpty()) text = "(empty file)";
                if (truncated) {
                    text += "\n\n... (file is large - showing the first "
                            + "part only. Download or share it to see "
                            + "the rest.)";
                }
                final String shown = text;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        showText(body, shown);
                    }
                });
            }
        }).start();
    }

    @Override
    protected void onPause() {
        if (ttsReader != null) ttsReader.stop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        if (ttsReader != null) ttsReader.shutdown();
        super.onDestroy();
    }

    private void onVoicePlay() {
        if (ttsReader == null) return;
        if (ttsReader.isPlaying() && ttsReader.isPaused()) {
            ttsReader.play();
            return;
        }
        if (ttsReader.isPlaying()) return;
        if (loadedText == null || loadedText.trim().isEmpty()) {
            Ui.toast(this, "Nothing to read yet");
            return;
        }
        ttsReader.setText(loadedText);
        ttsReader.play();
        if (ttsReader.isTtsFailed()) {
            Ui.toast(this, "No voice engine found on this phone");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        FileActions.handleActivityResult(this, requestCode, resultCode, data);
    }

    /** JSON pretty-printed monospace; other text rich-formatted. */
    private void showText(TextView body, String text) {
        loadedText = text == null ? "" : text;
        String name = title.toLowerCase(Locale.US);
        String trimmed = text.trim();
        if (name.endsWith(".json")
                || trimmed.startsWith("{") || trimmed.startsWith("[")) {
            String pretty = prettyJson(trimmed);
            if (pretty != null) {
                body.setTypeface(Typeface.MONOSPACE);
                body.setTextSize(13f);
                body.setText(pretty);
                return;
            }
            if (name.endsWith(".json")) {
                body.setTypeface(Typeface.MONOSPACE);
                body.setTextSize(13f);
                body.setText(text);
                return;
            }
        }
        body.setText(RichText.format(text, Ui.INK, Ui.isPaletteNight()));
    }

    private static String prettyJson(String text) {
        try {
            if (text.startsWith("{")) {
                return new JSONObject(text).toString(2);
            }
            if (text.startsWith("[")) {
                return new JSONArray(text).toString(2);
            }
        } catch (Exception ignored) {
            // not valid JSON: caller shows it as plain text
        }
        return null;
    }

    private void showActions() {
        if (file == null || !file.isFile()) {
            Ui.toast(this, "No file is open");
            return;
        }
        final String mime = FileActions.mimeForName(file.getName());
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(new String[]{"Download to Downloads", "Share",
                                "Save a copy to Files Folder"},
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                if (which == 0) {
                                    FileActions.download(
                                            TextReaderActivity.this,
                                            file.getName(), mime,
                                            FileActions.fileWriter(file), null);
                                } else if (which == 1) {
                                    FileActions.shareFile(
                                            TextReaderActivity.this, file,
                                            file.getName(), mime);
                                } else {
                                    FileActions.saveGeneratedToFiles(
                                            TextReaderActivity.this,
                                            file.getName(), mime,
                                            FileActions.fileWriter(file),
                                            null, null);
                                }
                            }
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Returns {text, truncated}. */
    private static Object[] readCapped(File f) throws Exception {
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            boolean truncated = false;
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n > MAX_BYTES) {
                    out.write(buf, 0, MAX_BYTES - out.size());
                    truncated = true;
                    break;
                }
                out.write(buf, 0, n);
            }
            return new Object[]{new String(out.toByteArray(), "UTF-8"),
                    truncated};
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
    }
}
