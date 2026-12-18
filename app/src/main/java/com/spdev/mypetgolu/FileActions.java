package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shared "what do you want to do with this file?" actions (Batch 2):
 * Open (PDFs in the in-app PDF Reader, text/JSON in a viewer dialog,
 * anything else in another app), Download to the device Downloads
 * folder, Share via the share sheet, and Save into the in-app Files
 * Folder. Used for generated files (note PDFs, Library/Files/Skills/
 * Memory exports, Chat/Talk/Live transcript exports) and for files
 * already stored in the Files Folder, so every screen behaves the same.
 *
 * Downloads: MediaStore Downloads on API 29+ (no permission needed);
 * on older Android the file goes to the app's own external Downloads
 * folder (also no permission) and the toast shows the full path.
 * Sharing/opening goes through SimpleFileProvider (no AndroidX here).
 * "Choose location..." keeps the old Storage Access Framework export:
 * the calling activity forwards its onActivityResult here.
 */
public final class FileActions {

    /** Request code for the SAF "Choose location..." export. */
    public static final int REQ_CHOOSE_LOCATION = 9901;

    /** Writes a generated file's bytes to a stream (caller closes it). */
    public interface Writer {
        void write(OutputStream out) throws Exception;
    }

    // Pending SAF export (set when "Choose location..." is picked).
    // Process death while the picker is open loses it - the result is
    // then ignored with a toast instead of crashing.
    private static Writer pendingWriter;
    private static String pendingNote;

    // ------------------------------------------------------------ mime types

    public static String mimeForName(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".json")) return "application/json";
        if (n.endsWith(".zip")) return "application/zip";
        if (n.endsWith(".txt") || n.endsWith(".md") || n.endsWith(".log")) {
            return "text/plain";
        }
        if (n.endsWith(".csv")) return "text/csv";
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".m4a")) return "audio/mp4";
        if (n.endsWith(".wav")) return "audio/wav";
        if (n.endsWith(".mp4")) return "video/mp4";
        return "application/octet-stream";
    }

    public static boolean isPdf(String name, String mime) {
        return "application/pdf".equals(mime)
                || (name != null && name.toLowerCase(Locale.US).endsWith(".pdf"));
    }

    public static boolean isTextLike(String name, String mime) {
        if (mime != null && (mime.startsWith("text/")
                || "application/json".equals(mime))) {
            return true;
        }
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        return n.endsWith(".txt") || n.endsWith(".md") || n.endsWith(".json")
                || n.endsWith(".csv") || n.endsWith(".log");
    }

    /** ASCII-safe file base name from a title ("My Notes!" -> "My-Notes"). */
    public static String safeBaseName(String title) {
        String s = title == null ? "" : title.trim();
        s = s.replaceAll("[^A-Za-z0-9]+", "-");
        s = s.replaceAll("^-+|-+$", "");
        if (s.isEmpty()) s = "golu-file";
        if (s.length() > 50) s = s.substring(0, 50).replaceAll("-+$", "");
        return s;
    }

    // ------------------------------------------------------------- dialogs

    /**
     * Options for a file that is generated on demand (export, note PDF,
     * transcript): Open in PDF Reader (PDFs only), Download, Share,
     * Save to Files Folder, Choose location (SAF).
     * successNote (may be null) is appended to download/save toasts.
     */
    public static void showGenerated(final Activity a, String title,
                                     final String fileName, final String mime,
                                     final Writer writer, final String successNote) {
        final List<String> labels = new ArrayList<>();
        final List<Integer> actions = new ArrayList<>();
        if (isPdf(fileName, mime)) {
            labels.add("Open in PDF Reader");
            actions.add(0);
        }
        labels.add("Download to Downloads");
        actions.add(1);
        labels.add("Share");
        actions.add(2);
        labels.add("Save to Files Folder");
        actions.add(3);
        labels.add("Choose location...");
        actions.add(4);
        new AlertDialog.Builder(a)
                .setTitle(title)
                .setItems(labels.toArray(new String[0]),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                int act = actions.get(which);
                                if (act == 0) {
                                    openGeneratedPdf(a, fileName, writer);
                                } else if (act == 1) {
                                    download(a, fileName, mime, writer, successNote);
                                } else if (act == 2) {
                                    shareGenerated(a, fileName, mime, writer);
                                } else if (act == 3) {
                                    saveGeneratedToFiles(a, fileName, mime, writer,
                                            successNote, null);
                                } else {
                                    pendingWriter = writer;
                                    pendingNote = successNote;
                                    DataPort.launchCreate(a, REQ_CHOOSE_LOCATION,
                                            fileName, mime);
                                }
                            }
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * Options for a file that already exists on disk (a Files Folder
     * file, or the PDF open in the PDF Reader): Open, Download, Share,
     * Save a copy to Files Folder. afterSaveCopy (may be null) runs on
     * the UI thread after a copy is saved, e.g. to refresh a list.
     */
    public static void showExisting(final Activity a, String title,
                                    final File file, final String fileName,
                                    final String mime,
                                    final Runnable afterSaveCopy) {
        String openLabel = isPdf(fileName, mime) ? "Open in PDF Reader" : "Open";
        new AlertDialog.Builder(a)
                .setTitle(title)
                .setItems(new String[]{openLabel, "Download to Downloads", "Share",
                                "Save a copy to Files Folder"},
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                if (which == 0) {
                                    openFile(a, file, fileName, mime);
                                } else if (which == 1) {
                                    download(a, fileName, mime,
                                            fileWriter(file), null);
                                } else if (which == 2) {
                                    shareFile(a, file, fileName, mime);
                                } else {
                                    saveGeneratedToFiles(a, fileName, mime,
                                            fileWriter(file), null, afterSaveCopy);
                                }
                            }
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * Options for one Files Folder item (tap or long-press in Files):
     * Open, Download, Share, Save a copy, Delete. onChanged refreshes
     * the list after a copy is saved or the file is deleted.
     */
    public static void showStoredFile(final Activity a,
                                      final UserDb.UserFile stored,
                                      final Runnable onChanged) {
        final File file = new File(stored.path);
        final String mime = stored.mime == null || stored.mime.isEmpty()
                ? mimeForName(stored.name) : stored.mime;
        String openLabel = isPdf(stored.name, mime) ? "Open in PDF Reader" : "Open";
        new AlertDialog.Builder(a)
                .setTitle(stored.name)
                .setItems(new String[]{openLabel, "Download to Downloads", "Share",
                                "Save a copy to Files Folder", "Delete"},
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                if (which == 0) {
                                    openFile(a, file, stored.name, mime);
                                } else if (which == 1) {
                                    download(a, stored.name, mime,
                                            fileWriter(file), null);
                                } else if (which == 2) {
                                    shareFile(a, file, stored.name, mime);
                                } else if (which == 3) {
                                    saveGeneratedToFiles(a, stored.name, mime,
                                            fileWriter(file), null, onChanged);
                                } else {
                                    Ui.confirm(a, "Delete file?",
                                            "Delete \"" + stored.name
                                                    + "\"? The file will be removed "
                                                    + "from this device.",
                                            new Ui.ConfirmCallback() {
                                                @Override
                                                public void onYes() {
                                                    FileStore.deletePath(stored.path);
                                                    new UserDb(a).deleteFile(stored.id);
                                                    if (onChanged != null) {
                                                        onChanged.run();
                                                    }
                                                }
                                            });
                                }
                            }
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /**
     * Destination choice for a whole-screen export (Skills / Memory /
     * Library / Files as JSON, PDF or ZIP). The bytes come from
     * DataPort's existing writers; only the destination is new.
     */
    public static void showExport(final Activity a, final String type,
                                  String kind, String singular, String plural,
                                  final int format, String successNote) {
        String ext = DataPort.formatExt(format);
        String fileName = DataPort.exportFileName(kind, ext);
        String title = "Export " + plural + " (" + ext.toUpperCase(Locale.US) + ")";
        showGenerated(a, title, fileName, DataPort.formatMime(format),
                new Writer() {
                    @Override
                    public void write(OutputStream out) throws Exception {
                        DataPort.writeExport(a, type, format, out);
                    }
                }, successNote);
    }

    /**
     * Handles the SAF result of "Choose location...". Every activity
     * that can show these dialogs forwards onActivityResult here first.
     * Returns true when the result was ours.
     */
    public static boolean handleActivityResult(final Activity a, int requestCode,
                                               int resultCode, Intent data) {
        if (requestCode != REQ_CHOOSE_LOCATION) return false;
        final Writer writer = pendingWriter;
        final String note = pendingNote;
        pendingWriter = null;
        pendingNote = null;
        if (resultCode != Activity.RESULT_OK || data == null
                || data.getData() == null) {
            return true; // user cancelled the picker
        }
        if (writer == null) {
            Ui.toast(a, "Export was interrupted - please try again");
            return true;
        }
        final Uri uri = data.getData();
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                OutputStream out = null;
                try {
                    out = a.getContentResolver().openOutputStream(uri);
                    if (out == null) {
                        throw new Exception("Could not write to the selected location.");
                    }
                    writer.write(out);
                    msg = "Saved" + (note == null ? "" : note);
                } catch (Exception e) {
                    msg = "Export failed: " + plain(e);
                } finally {
                    closeQuietly(out);
                }
                toastOnUi(a, msg);
            }
        }).start();
        return true;
    }

    // ------------------------------------------------------------------ open

    /** Opens an existing file: PDF Reader / text viewer / another app. */
    public static void openFile(final Activity a, final File file,
                                final String fileName, final String mime) {
        if (file == null || !file.isFile()) {
            Ui.toast(a, "This file is missing from the device");
            return;
        }
        if (isPdf(fileName, mime)) {
            Intent i = new Intent(a, PdfReaderActivity.class);
            i.putExtra(PdfReaderActivity.EXTRA_PATH, file.getAbsolutePath());
            i.putExtra(PdfReaderActivity.EXTRA_TITLE, fileName);
            a.startActivity(i);
            return;
        }
        if (isTextLike(fileName, mime)) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    String text;
                    try {
                        text = readTextCapped(file, 256 * 1024);
                    } catch (Exception e) {
                        text = "Could not read this file: " + plain(e);
                    }
                    final String shown = text;
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (a.isFinishing() || a.isDestroyed()) return;
                            Ui.showText(a, fileName, shown);
                        }
                    });
                }
            }).start();
            return;
        }
        // images and everything else: hand over to another app
        Uri uri = SimpleFileProvider.uriForFile(a, file);
        if (uri == null) {
            Ui.toast(a, "This file cannot be opened from here - "
                    + "download or share it instead");
            return;
        }
        Intent view = new Intent(Intent.ACTION_VIEW);
        view.setDataAndType(uri, mime);
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        view.setClipData(ClipData.newUri(a.getContentResolver(), fileName, uri));
        try {
            a.startActivity(view);
        } catch (ActivityNotFoundException e) {
            Ui.toast(a, "No app on this phone can open this file");
        }
    }

    /** Generates a PDF into the shared cache, then opens the PDF Reader. */
    private static void openGeneratedPdf(final Activity a, final String fileName,
                                         final Writer writer) {
        materialize(a, fileName, writer, new Materialized() {
            @Override
            public void onReady(File file) {
                openFile(a, file, fileName, "application/pdf");
            }

            @Override
            public void onError(String message) {
                Ui.toast(a, "Could not create the PDF: " + message);
            }
        });
    }

    // -------------------------------------------------------------- download

    /**
     * Downloads to the device Downloads folder (MediaStore on API 29+,
     * app external Downloads folder below that). Runs off the UI thread.
     */
    public static void download(final Activity a, final String fileName,
                                final String mime, final Writer writer,
                                final String successNote) {
        Ui.toast(a, "Downloading...");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    if (Build.VERSION.SDK_INT >= 29
                            && downloadViaMediaStore(a, fileName, mime, writer)) {
                        msg = "Downloaded to Downloads: " + fileName;
                    } else {
                        File saved = downloadToAppFolder(a, fileName, writer);
                        msg = "Saved to: " + saved.getAbsolutePath();
                    }
                    if (successNote != null) msg += successNote;
                } catch (Exception e) {
                    msg = "Download failed: " + plain(e);
                }
                toastLongOnUi(a, msg);
            }
        }).start();
    }

    /** API 29+: insert into MediaStore Downloads (no permission needed). */
    private static boolean downloadViaMediaStore(Activity a, String fileName,
                                                 String mime, Writer writer)
            throws Exception {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = a.getContentResolver().insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) return false;
        boolean ok = false;
        OutputStream out = null;
        try {
            out = a.getContentResolver().openOutputStream(uri, "w");
            if (out == null) throw new Exception("Could not open Downloads.");
            writer.write(out);
            out.flush();
            ok = true;
        } finally {
            closeQuietly(out);
            if (ok) {
                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                a.getContentResolver().update(uri, done, null, null);
            } else {
                // do not leave a half-written file in Downloads
                try {
                    a.getContentResolver().delete(uri, null, null);
                } catch (Exception ignored) {
                }
            }
        }
        return true;
    }

    /** Pre-API 29 fallback: app-specific external Downloads folder. */
    private static File downloadToAppFolder(Activity a, String fileName,
                                            Writer writer) throws Exception {
        File dir = a.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = new File(a.getFilesDir(), "Downloads");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new Exception("Could not create the Downloads folder.");
        }
        File out = uniqueFile(dir, fileName);
        OutputStream os = null;
        try {
            os = new FileOutputStream(out);
            writer.write(os);
            os.flush();
        } finally {
            closeQuietly(os);
        }
        return out;
    }

    // ----------------------------------------------------------------- share

    /** Shares a generated file (materialised into the shared cache). */
    public static void shareGenerated(final Activity a, final String fileName,
                                      final String mime, Writer writer) {
        materialize(a, fileName, writer, new Materialized() {
            @Override
            public void onReady(File file) {
                shareFile(a, file, fileName, mime);
            }

            @Override
            public void onError(String message) {
                Ui.toast(a, "Could not create the file: " + message);
            }
        });
    }

    /** Shares an existing file through the share sheet. */
    public static void shareFile(final Activity a, final File file,
                                 final String fileName, final String mime) {
        if (file == null || !file.isFile()) {
            Ui.toast(a, "This file is missing from the device");
            return;
        }
        Uri uri = SimpleFileProvider.uriForFile(a, file);
        if (uri == null) {
            // outside the served roots: copy into the shared cache first
            shareGenerated(a, fileName, mime, fileWriter(file));
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(mime);
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.putExtra(Intent.EXTRA_SUBJECT, fileName);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newUri(a.getContentResolver(), fileName, uri));
        try {
            a.startActivity(Intent.createChooser(send, "Share file"));
        } catch (ActivityNotFoundException e) {
            Ui.toast(a, "No app on this phone can share this file");
        }
    }

    // ------------------------------------------------- save to Files Folder

    /**
     * Saves a generated (or copied) file into the in-app Files Folder:
     * the user picks the folder, bytes go through FileStore and the row
     * is registered in UserDb, so the file shows in Files, can be
     * attached to chats, and is included in backups (Backup zips every
     * UserDb file's bytes). onSaved (may be null) runs on the UI thread.
     */
    public static void saveGeneratedToFiles(final Activity a,
                                            final String fileName,
                                            final String mime,
                                            final Writer writer,
                                            final String successNote,
                                            final Runnable onSaved) {
        final UserDb db = new UserDb(a);
        List<UserDb.Folder> folders = db.listFolders();
        if (folders.isEmpty()) {
            long id = db.createFolder("My PDFs");
            doSaveToFiles(a, id, "My PDFs", fileName, mime, writer,
                    successNote, onSaved);
            return;
        }
        final List<UserDb.Folder> all = folders;
        final String[] labels = new String[all.size()];
        for (int i = 0; i < all.size(); i++) {
            labels[i] = db.folderPath(all.get(i).id);
        }
        Ui.singleChoice(a, "Save to which folder?", labels, 0,
                new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        doSaveToFiles(a, all.get(index).id, labels[index],
                                fileName, mime, writer, successNote, onSaved);
                    }
                });
    }

    private static void doSaveToFiles(final Activity a, final long folderId,
                                      final String folderLabel,
                                      final String fileName, final String mime,
                                      final Writer writer,
                                      final String successNote,
                                      final Runnable onSaved) {
        // FileStore copies from an InputStream while a Writer produces to
        // an OutputStream, so go through a temp file in the shared cache.
        materialize(a, fileName, writer, new Materialized() {
            @Override
            public void onReady(final File temp) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        String msg;
                        boolean ok = false;
                        InputStream in = null;
                        try {
                            in = new FileInputStream(temp);
                            FileStore.Stored stored = FileStore.copyFromStream(
                                    a, in, fileName, mime, folderId);
                            new UserDb(a).addFile(folderId, stored.name,
                                    stored.mime, stored.size, stored.path);
                            ok = true;
                            msg = "Saved to Files (" + folderLabel + "): "
                                    + stored.name
                                    + (successNote == null ? "" : successNote);
                        } catch (Exception e) {
                            msg = "Save failed: " + plain(e);
                        } finally {
                            closeQuietly(in);
                        }
                        final boolean saved = ok;
                        toastOnUi(a, msg);
                        if (saved && onSaved != null) {
                            a.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (!a.isFinishing() && !a.isDestroyed()) {
                                        onSaved.run();
                                    }
                                }
                            });
                        }
                    }
                }).start();
            }

            @Override
            public void onError(String message) {
                Ui.toast(a, "Save failed: " + message);
            }
        });
    }

    // -------------------------------------------------------------- internal

    private interface Materialized {
        void onReady(File file);

        void onError(String message);
    }

    /**
     * Writes a generated file into cache/shared/<fileName> off the UI
     * thread (overwriting a previous generated file of the same name),
     * then calls back on the UI thread. Old shared files are pruned.
     */
    private static void materialize(final Activity a, final String fileName,
                                    final Writer writer,
                                    final Materialized cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                File out = null;
                String error = null;
                OutputStream os = null;
                try {
                    File dir = SimpleFileProvider.sharedDir(a);
                    if (!dir.exists() && !dir.mkdirs()) {
                        throw new Exception("Could not create storage folder.");
                    }
                    pruneShared(dir);
                    out = new File(dir, fileName);
                    // Write to a temp name first, then rename: the
                    // source may BE cache/shared/<fileName> (a generated
                    // PDF open in the PDF Reader being saved/shared),
                    // and truncating it while reading would corrupt it.
                    File tmp = new File(dir, fileName + ".tmp-"
                            + System.currentTimeMillis());
                    os = new FileOutputStream(tmp);
                    writer.write(os);
                    os.flush();
                    closeQuietly(os);
                    os = null;
                    if (out.exists()) out.delete();
                    if (!tmp.renameTo(out)) {
                        throw new Exception("Could not finish creating the file.");
                    }
                } catch (Exception e) {
                    error = plain(e);
                } finally {
                    closeQuietly(os);
                }
                final File ready = error == null ? out : null;
                final String err = error;
                a.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (a.isFinishing() || a.isDestroyed()) return;
                        if (ready != null) cb.onReady(ready);
                        else cb.onError(err == null ? "unknown error" : err);
                    }
                });
            }
        }).start();
    }

    /** Deletes shared-cache files older than a day (best effort). */
    private static void pruneShared(File dir) {
        try {
            File[] kids = dir.listFiles();
            if (kids == null) return;
            long cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L;
            for (File k : kids) {
                if (k.isFile() && k.lastModified() < cutoff) k.delete();
            }
        } catch (Exception ignored) {
        }
    }

    /** A Writer that copies an existing file's bytes. */
    public static Writer fileWriter(final File file) {
        return new Writer() {
            @Override
            public void write(OutputStream out) throws Exception {
                InputStream in = null;
                try {
                    in = new FileInputStream(file);
                    DataPort.copyStream(in, out);
                } finally {
                    closeQuietly(in);
                }
            }
        };
    }

    private static String readTextCapped(File file, int maxBytes) throws Exception {
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            boolean truncated = false;
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n > maxBytes) {
                    out.write(buf, 0, maxBytes - out.size());
                    truncated = true;
                    break;
                }
                out.write(buf, 0, n);
            }
            String text = new String(out.toByteArray(), "UTF-8");
            if (text.trim().isEmpty()) text = "(empty file)";
            if (truncated) {
                text += "\n\n... (file is large - showing the first part only. "
                        + "Download or share it to see the rest.)";
            }
            return text;
        } finally {
            closeQuietly(in);
        }
    }

    private static File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        int i = 2;
        while (true) {
            File g = new File(dir, base + " (" + i + ")" + ext);
            if (!g.exists()) return g;
            i++;
        }
    }

    private static String plain(Exception e) {
        String m = e.getMessage();
        return m == null || m.trim().isEmpty() ? "unknown error" : m;
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void toastOnUi(final Activity a, final String msg) {
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!a.isFinishing() && !a.isDestroyed()) Ui.toast(a, msg);
            }
        });
    }

    private static void toastLongOnUi(final Activity a, final String msg) {
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!a.isFinishing() && !a.isDestroyed()) {
                    Toast.makeText(a, msg, Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private FileActions() {
    }
}
