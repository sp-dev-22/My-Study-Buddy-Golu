package com.spdev.mypetgolu;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * Read-aloud player for the PDF Reader and Text Viewer (Batch 4,
 * board item 4): play / pause / stop over sentence-sized chunks,
 * spoken through VoiceEngine (which runs RichText.toSpeech, so
 * markup is never read and maths is spoken in words).
 *
 * Pause is honest chunk-level pause: Android TTS has no true
 * pause, so pausing stops the current chunk and Play resumes by
 * re-reading that chunk from its start. Leaving the screen stops
 * playback (callers call stop()/shutdown() in onPause/onDestroy).
 */
public class TtsReader {

    public interface Listener {
        /** playing/paused changed, or playback finished. */
        void onState(boolean playing, boolean paused);
    }

    private static final int CHUNK_CHARS = 280;

    private final VoiceEngine engine;
    private final Listener listener;
    private List<String> chunks = new ArrayList<>();
    private int index = 0;
    private boolean playing = false;
    private boolean paused = false;
    /** Guards stale onDone callbacks after pause/stop. */
    private int token = 0;

    public TtsReader(Context context, Listener listener) {
        this.listener = listener;
        this.engine = new VoiceEngine(context, new VoiceEngine.Listener() {
            @Override public void onState(int state) { }
            @Override public void onPartial(String text) { }
            @Override public void onResult(String text) { }
            @Override public void onError(String message) { }
            @Override public void onLevel(float level) { }
            @Override public void onSpeakingDone() { }
        });
        // Voice on load: warm the engine so Play starts at once.
        engine.warmUp();
    }

    public boolean isPlaying() {
        return playing;
    }

    public boolean isPaused() {
        return paused;
    }

    public boolean isTtsFailed() {
        return engine.isTtsFailed();
    }

    /** Loads text (already plain) ready to play from the start. */
    public void setText(String text) {
        stopInternal();
        chunks = chunk(RichText.toSpeech(text == null ? "" : text));
        index = 0;
    }

    public boolean hasText() {
        return !chunks.isEmpty();
    }

    /** Play from the start, or resume the paused chunk. */
    public void play() {
        if (chunks.isEmpty()) return;
        if (playing && !paused) return;
        if (index >= chunks.size()) index = 0;
        playing = true;
        paused = false;
        speakCurrent();
        fire();
    }

    /** Pause: stop now; Play re-reads the current chunk. */
    public void pause() {
        if (!playing || paused) return;
        paused = true;
        token++;
        engine.stopSpeaking();
        fire();
    }

    /** Stop and rewind to the start. */
    public void stop() {
        stopInternal();
        fire();
    }

    private void stopInternal() {
        token++;
        playing = false;
        paused = false;
        index = 0;
        engine.stopSpeaking();
    }

    public void shutdown() {
        token++;
        playing = false;
        paused = false;
        engine.shutdown();
    }

    private void speakCurrent() {
        if (index >= chunks.size()) {
            playing = false;
            paused = false;
            index = 0;
            fire();
            return;
        }
        final int myToken = ++token;
        engine.speakClean(chunks.get(index), new Runnable() {
            @Override
            public void run() {
                if (myToken != token || !playing || paused) return;
                index++;
                speakCurrent();
            }
        });
    }

    private void fire() {
        if (listener != null) listener.onState(playing, paused);
    }

    /** Sentence-sized chunks, so pause/resume loses at most a line. */
    static List<String> chunk(String text) {
        List<String> out = new ArrayList<>();
        String rest = text == null ? "" : text.trim();
        while (rest.length() > CHUNK_CHARS) {
            int cut = -1;
            String window = rest.substring(0, CHUNK_CHARS);
            String[] marks = {". ", "! ", "? ", "। ", "\n", ", ", " "};
            for (String mark : marks) {
                int idx = window.lastIndexOf(mark);
                if (idx > CHUNK_CHARS / 3) {
                    cut = idx + mark.length();
                    break;
                }
            }
            if (cut <= 0) cut = CHUNK_CHARS;
            String piece = rest.substring(0, cut).trim();
            if (!piece.isEmpty()) out.add(piece);
            rest = rest.substring(cut).trim();
        }
        if (!rest.isEmpty()) out.add(rest);
        return out;
    }
}
