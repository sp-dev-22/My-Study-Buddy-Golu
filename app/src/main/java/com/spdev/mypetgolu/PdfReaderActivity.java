package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;

/**
 * In-app PDF Reader (Batch 2), built on android.graphics.pdf.PdfRenderer
 * (API 21+, this app's minSdk). Opens a PDF from the Files Folder, from
 * a generated note/library PDF, or from the header actions of any
 * screen that shows one.
 *
 * Low-RAM friendly for the Infinix Smart 7 HD: only ONE page is
 * rendered at a time, into an ARGB_8888 bitmap capped at
 * MAX_BITMAP_W x MAX_BITMAP_H, on a background thread; the previous
 * page bitmap is recycled as soon as the next one is shown.
 *
 * v0.3.0.0 fix: the bitmap MUST be ARGB_8888 - PdfRenderer.Page
 * .render() throws IllegalArgumentException("Unsupported pixel
 * format") for any other config (the v0.2.0.0 RGB_565 bitmap made
 * every page fail: blank screen + a small toast). The caps below
 * keep the ARGB_8888 bitmap at about 9.8 MB worst case. The
 * renderer and file descriptor are closed in onDestroy. A corrupt
 * or password-protected PDF shows the real error reason in large,
 * readable text instead of crashing or hiding it in a toast.
 *
 * Controls: Prev / "Page x of y" / Next, zoom - / % / + buttons, and
 * pinch-to-zoom (two fingers) with scroll panning when zoomed in.
 * The header "Actions" button offers Download / Share / Save a copy
 * to Files Folder for the PDF being read.
 */
public class PdfReaderActivity extends Activity {

    public static final String EXTRA_PATH = "pdf_path";
    public static final String EXTRA_TITLE = "pdf_title";

    /** Bitmap caps: 1280x1920 ARGB_8888 is about 9.8 MB worst case. */
    private static final int MAX_BITMAP_W = 1280;
    private static final int MAX_BITMAP_H = 1920;
    private static final float MIN_ZOOM = 0.6f;
    private static final float MAX_ZOOM = 3.0f;

    private File pdfFile;
    private String pdfTitle;
    private ParcelFileDescriptor fd;
    private PdfRenderer renderer;
    /** Guards renderer/page use: render thread vs onDestroy close. */
    private final Object renderLock = new Object();
    private int pageCount = 0;
    private int pageIndex = 0;
    private float zoom = 1.0f;
    private int screenWidthPx = 720;
    private Bitmap currentBitmap;
    /** Incremented per render request; stale results are discarded. */
    private int renderGeneration = 0;
    private boolean destroyed = false;

    private ImageView pageView;
    private TextView errorView;
    private TextView pageLabel;
    private TextView zoomLabel;
    private TextView prevBtn;
    private TextView nextBtn;

    // Batch 4 voice: read this page aloud (play / pause / stop)
    private TtsReader ttsReader;
    private TextView voicePlayBtn;
    private java.util.List<String> pageTexts;
    private boolean pageTextsLoaded = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);

        String path = getIntent().getStringExtra(EXTRA_PATH);
        pdfTitle = getIntent().getStringExtra(EXTRA_TITLE);
        if (pdfTitle == null || pdfTitle.isEmpty()) pdfTitle = "PDF";
        pdfFile = path == null ? null : new File(path);
        screenWidthPx = getResources().getDisplayMetrics().widthPixels;
        if (screenWidthPx <= 0) screenWidthPx = 720;

        buildUi();

        if (pdfFile == null || !pdfFile.isFile()) {
            showOpenError("This PDF is missing from the device."
                    + (path == null ? "" : "\n\n" + path));
            return;
        }
        try {
            fd = ParcelFileDescriptor.open(pdfFile,
                    ParcelFileDescriptor.MODE_READ_ONLY);
            renderer = new PdfRenderer(fd);
            pageCount = renderer.getPageCount();
        } catch (Exception e) {
            // corrupt file, or password-protected (PdfRenderer throws
            // SecurityException for encrypted PDFs)
            closeRenderer();
            showOpenError("This PDF could not be opened. It may be "
                    + "damaged or password-protected."
                    + "\n\nReason: " + describe(e));
            return;
        }
        if (pageCount <= 0) {
            closeRenderer();
            showOpenError("This PDF has no pages to show.");
            return;
        }
        renderPage();
    }

    @Override
    protected void onPause() {
        // Stop reading aloud when leaving this screen.
        if (ttsReader != null) ttsReader.stop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        if (ttsReader != null) ttsReader.shutdown();
        synchronized (renderLock) {
            closeRendererLocked();
        }
        if (currentBitmap != null) {
            pageView.setImageBitmap(null);
            currentBitmap.recycle();
            currentBitmap = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        FileActions.handleActivityResult(this, requestCode, resultCode, data);
    }

    // -------------------------------------------------------------------- UI

    private void buildUi() {
        LinearLayout root = Ui.column(this);

        LinearLayout bar = Ui.topBar(this, pdfTitle);
        TextView actionsBtn = new TextView(this);
        actionsBtn.setText("Actions");
        actionsBtn.setTextSize(13f);
        actionsBtn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        actionsBtn.setTextColor(Ui.ON_ACCENT);
        actionsBtn.setPadding(Ui.dp(this, 12), Ui.dp(this, 7),
                Ui.dp(this, 12), Ui.dp(this, 7));
        actionsBtn.setBackground(Ui.pill(this, Ui.ACCENT, 0, 12));
        actionsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pdfFile != null && pdfFile.isFile()) {
                    FileActions.showExisting(PdfReaderActivity.this, pdfTitle,
                            pdfFile, pdfFile.getName(), "application/pdf", null);
                } else {
                    Ui.toast(PdfReaderActivity.this, "No PDF is open");
                }
            }
        });
        bar.addView(actionsBtn, Ui.wrapWrap());
        root.addView(bar, Ui.matchWrap());

        // page image inside vertical + horizontal scrollers (pan when zoomed)
        pageView = new ImageView(this);
        pageView.setAdjustViewBounds(true);
        pageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pageView.setBackgroundColor(Color.WHITE);
        pageView.setContentDescription("PDF page");

        // pinch: accumulate the scale factor during the gesture and
        // re-render once at the end (re-rendering every move event
        // would thrash the low-RAM phone)
        final float[] pinchFactor = new float[]{1.0f};
        final ScaleGestureDetector pinch = new ScaleGestureDetector(this,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        pinchFactor[0] *= detector.getScaleFactor();
                        return true;
                    }

                    @Override
                    public void onScaleEnd(ScaleGestureDetector detector) {
                        setZoom(zoom * pinchFactor[0]);
                        pinchFactor[0] = 1.0f;
                    }
                });
        pageView.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (event.getPointerCount() >= 2) {
                    pinch.onTouchEvent(event);
                    return true;
                }
                return false; // one finger: let the scrollers pan
            }
        });

        HorizontalScrollView hScroll = new HorizontalScrollView(this);
        hScroll.setFillViewport(true);
        hScroll.addView(pageView, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        ScrollView vScroll = new ScrollView(this);
        vScroll.setFillViewport(true);
        vScroll.addView(hScroll, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(vScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // readable error area (hidden unless opening/rendering fails):
        // the real reason, in large text - never only a small toast
        errorView = new TextView(this);
        errorView.setTextSize(16f);
        errorView.setTextColor(Ui.RED);
        errorView.setGravity(Gravity.CENTER);
        errorView.setPadding(Ui.dp(this, 20), Ui.dp(this, 16),
                Ui.dp(this, 20), Ui.dp(this, 16));
        errorView.setTextIsSelectable(true);
        errorView.setVisibility(View.GONE);
        root.addView(errorView, Ui.matchWrap());

        // bottom controls: Prev | Page x of y | Next | - | % | +
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setBackgroundColor(Ui.PANEL);
        controls.setPadding(Ui.dp(this, 8), Ui.dp(this, 8),
                Ui.dp(this, 8), Ui.dp(this, 10));

        prevBtn = controlButton("< Prev");
        prevBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pageIndex > 0) {
                    pageIndex--;
                    renderPage();
                }
            }
        });
        controls.addView(prevBtn, Ui.wrapWrap());

        pageLabel = new TextView(this);
        pageLabel.setText("Page - of -");
        pageLabel.setTextSize(13f);
        pageLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        pageLabel.setTextColor(Ui.INK);
        pageLabel.setGravity(Gravity.CENTER);
        controls.addView(pageLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        nextBtn = controlButton("Next >");
        nextBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pageIndex < pageCount - 1) {
                    pageIndex++;
                    renderPage();
                }
            }
        });
        controls.addView(nextBtn, Ui.wrapWrap());

        TextView zoomOut = controlButton("-");
        zoomOut.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setZoom(zoom / 1.25f);
            }
        });
        LinearLayout.LayoutParams zoLp = Ui.wrapWrap();
        zoLp.leftMargin = Ui.dp(this, 8);
        controls.addView(zoomOut, zoLp);

        zoomLabel = new TextView(this);
        zoomLabel.setText("100%");
        zoomLabel.setTextSize(12f);
        zoomLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        zoomLabel.setTextColor(Ui.MUTED);
        zoomLabel.setGravity(Gravity.CENTER);
        zoomLabel.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        controls.addView(zoomLabel, Ui.wrapWrap());

        TextView zoomIn = controlButton("+");
        zoomIn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setZoom(zoom * 1.25f);
            }
        });
        controls.addView(zoomIn, Ui.wrapWrap());

        root.addView(controls, Ui.matchWrap());

        // Voice row: read the current page aloud. TTS warms up on
        // load (TtsReader constructor) so Play starts at once.
        ttsReader = new TtsReader(this, new TtsReader.Listener() {
            @Override
            public void onState(boolean playing, boolean paused) {
                refreshVoiceButton(playing, paused);
            }
        });
        LinearLayout voiceRow = new LinearLayout(this);
        voiceRow.setOrientation(LinearLayout.HORIZONTAL);
        voiceRow.setGravity(Gravity.CENTER_VERTICAL);
        voiceRow.setBackgroundColor(Ui.PANEL);
        voiceRow.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), Ui.dp(this, 10));
        TextView voiceLabel = new TextView(this);
        voiceLabel.setText("Listen:");
        voiceLabel.setTextSize(13f);
        voiceLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        voiceLabel.setTextColor(Ui.MUTED);
        voiceRow.addView(voiceLabel, Ui.wrapWrap());
        voicePlayBtn = controlButton("▶ Play page");
        voicePlayBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onVoicePlay();
            }
        });
        LinearLayout.LayoutParams vpLp = Ui.wrapWrap();
        vpLp.leftMargin = Ui.dp(this, 8);
        voiceRow.addView(voicePlayBtn, vpLp);
        TextView voicePauseBtn = controlButton("⏸ Pause");
        voicePauseBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ttsReader != null) ttsReader.pause();
            }
        });
        LinearLayout.LayoutParams vpaLp = Ui.wrapWrap();
        vpaLp.leftMargin = Ui.dp(this, 8);
        voiceRow.addView(voicePauseBtn, vpaLp);
        TextView voiceStopBtn = controlButton("■ Stop");
        voiceStopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ttsReader != null) ttsReader.stop();
            }
        });
        LinearLayout.LayoutParams vsLp = Ui.wrapWrap();
        vsLp.leftMargin = Ui.dp(this, 8);
        voiceRow.addView(voiceStopBtn, vsLp);
        root.addView(voiceRow, Ui.matchWrap());

        setContentView(root);
    }

    private void refreshVoiceButton(boolean playing, boolean paused) {
        if (voicePlayBtn == null) return;
        voicePlayBtn.setText(playing && !paused ? "🔊 Reading..."
                : paused ? "▶ Resume" : "▶ Play page");
    }

    /**
     * Play / resume reading the current page. The text layer is
     * extracted once, off the UI thread; a PDF without one (scanned
     * image) gets a friendly message instead of silence.
     */
    private void onVoicePlay() {
        if (ttsReader == null) return;
        if (ttsReader.isPlaying() && ttsReader.isPaused()) {
            ttsReader.play();
            return;
        }
        if (ttsReader.isPlaying()) return;
        if (pdfFile == null || !pdfFile.isFile()) {
            Ui.toast(this, "No PDF is open");
            return;
        }
        if (pageTextsLoaded) {
            speakCurrentPage();
            return;
        }
        Ui.toast(this, "Preparing voice...");
        final File file = pdfFile;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final java.util.List<String> pages =
                        PdfTextExtractor.extractPages(file);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        pageTexts = pages;
                        pageTextsLoaded = true;
                        speakCurrentPage();
                    }
                });
            }
        }).start();
    }

    private void speakCurrentPage() {
        if (pageTexts == null || pageTexts.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("No text to read")
                    .setMessage("This PDF has no text layer (it may be "
                            + "a scanned image), so Golu cannot read it "
                            + "aloud. PDFs made by Golu, and most typed "
                            + "PDFs, can be read page by page.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        int idx = Math.max(0, Math.min(pageIndex, pageTexts.size() - 1));
        String text = pageTexts.get(idx);
        if (text == null || text.trim().isEmpty()) {
            Ui.toast(this, "No readable text on this page");
            return;
        }
        ttsReader.setText("Page " + (pageIndex + 1) + ". " + text);
        ttsReader.play();
        if (ttsReader.isTtsFailed()) {
            Ui.toast(this, "No voice engine found on this phone");
        }
    }

    private TextView controlButton(String label) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(14f);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setTextColor(Ui.ACCENT_DARK);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(this, 10), Ui.dp(this, 7),
                Ui.dp(this, 10), Ui.dp(this, 7));
        b.setBackground(Ui.pill(this, Ui.CHIP_BG, Ui.LINE, 12));
        return b;
    }

    private void setZoom(float z) {
        float clamped = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, z));
        if (Math.abs(clamped - zoom) < 0.01f) return;
        zoom = clamped;
        renderPage();
    }

    // --------------------------------------------------------------- rendering

    /** Renders the current page at the current zoom, off the UI thread. */
    private void renderPage() {
        if (renderer == null || pageCount <= 0) return;
        // Page-wise reading: changing page stops the old page's voice.
        if (ttsReader != null && ttsReader.isPlaying()) ttsReader.stop();
        pageLabel.setText("Page " + (pageIndex + 1) + " of " + pageCount);
        zoomLabel.setText(Math.round(zoom * 100) + "%");
        prevBtn.setEnabled(pageIndex > 0);
        prevBtn.setTextColor(pageIndex > 0 ? Ui.ACCENT_DARK : Ui.MUTED);
        nextBtn.setEnabled(pageIndex < pageCount - 1);
        nextBtn.setTextColor(pageIndex < pageCount - 1 ? Ui.ACCENT_DARK : Ui.MUTED);

        final int index = pageIndex;
        final float z = zoom;
        final int generation = ++renderGeneration;
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                String error = null;
                synchronized (renderLock) {
                    if (!destroyed && renderer != null) {
                        PdfRenderer.Page page = null;
                        try {
                            page = renderer.openPage(index);
                            bmp = renderPageBitmap(page, z);
                        } catch (Exception e) {
                            error = "This page could not be shown."
                                    + "\n\nReason: " + describe(e);
                        } catch (OutOfMemoryError e) {
                            error = "This page is too large for this "
                                    + "phone's memory. Try zooming out, "
                                    + "or open it in another PDF app."
                                    + "\n\nReason: " + describe(e);
                        } finally {
                            if (page != null) {
                                try {
                                    page.close();
                                } catch (Exception ignored) {
                                }
                            }
                        }
                    }
                }
                final Bitmap ready = bmp;
                final String err = error;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed || generation != renderGeneration) {
                            if (ready != null) ready.recycle();
                            return;
                        }
                        if (ready == null) {
                            if (err != null) showPageError(err);
                            return;
                        }
                        errorView.setVisibility(View.GONE);
                        Bitmap old = currentBitmap;
                        currentBitmap = ready;
                        // size the view to the zoomed page so the
                        // scrollers can pan over it
                        int viewW = Math.round(screenWidthPx * z);
                        ViewGroup.LayoutParams lp = pageView.getLayoutParams();
                        lp.width = viewW;
                        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                        pageView.setLayoutParams(lp);
                        pageView.setImageBitmap(ready);
                        if (old != null && old != ready) old.recycle();
                    }
                });
            }
        }).start();
    }

    /**
     * Renders one open page into a capped ARGB_8888 bitmap (the only
     * config PdfRenderer accepts). The target
     * width is the screen width times zoom (never over MAX_BITMAP_W);
     * very tall pages are scaled down to MAX_BITMAP_H.
     */
    private Bitmap renderPageBitmap(PdfRenderer.Page page, float z) {
        int pageW = Math.max(1, page.getWidth());
        int pageH = Math.max(1, page.getHeight());
        int targetW = Math.round(screenWidthPx * z);
        targetW = Math.max(240, Math.min(MAX_BITMAP_W, targetW));
        int targetH = Math.round(targetW * (pageH / (float) pageW));
        if (targetH > MAX_BITMAP_H) {
            targetH = MAX_BITMAP_H;
            targetW = Math.max(120, Math.round(targetH * (pageW / (float) pageH)));
        }
        targetH = Math.max(120, targetH);
        Bitmap bmp = Bitmap.createBitmap(targetW, targetH,
                Bitmap.Config.ARGB_8888);
        // PDF pages are transparent where blank: paint white first
        Canvas canvas = new Canvas(bmp);
        canvas.drawColor(Color.WHITE);
        Matrix matrix = new Matrix();
        matrix.setScale(targetW / (float) pageW, targetH / (float) pageH);
        page.render(bmp, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
        return bmp;
    }

    // ------------------------------------------------------------------ misc

    /** "IllegalArgumentException: Unsupported pixel format" style reason. */
    private static String describe(Throwable e) {
        if (e == null) return "unknown error";
        String msg = e.getMessage();
        return e.getClass().getSimpleName()
                + (msg == null || msg.trim().isEmpty() ? "" : ": " + msg);
    }

    /** Page render failed: show the reason big, keep Prev/Next usable. */
    private void showPageError(String message) {
        errorView.setText(message);
        errorView.setVisibility(View.VISIBLE);
    }

    private void showOpenError(String message) {
        pageLabel.setText("Page - of -");
        errorView.setText(message);
        errorView.setVisibility(View.VISIBLE);
        new AlertDialog.Builder(this)
                .setTitle("Can't open this PDF")
                .setMessage(message)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        finish();
                    }
                })
                .setCancelable(false)
                .show();
    }

    private void closeRenderer() {
        synchronized (renderLock) {
            closeRendererLocked();
        }
    }

    /** Caller must hold renderLock. */
    private void closeRendererLocked() {
        if (renderer != null) {
            try {
                renderer.close();
            } catch (Exception ignored) {
            }
            renderer = null;
        }
        if (fd != null) {
            try {
                fd.close();
            } catch (Exception ignored) {
            }
            fd = null;
        }
    }
}
