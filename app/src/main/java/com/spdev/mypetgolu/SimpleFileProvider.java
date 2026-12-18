package com.spdev.mypetgolu;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Read-only file provider for sharing / opening files with other apps.
 * This app has no AndroidX, so it cannot use
 * androidx.core.content.FileProvider; this is the small platform-only
 * equivalent.
 *
 * Only two roots are ever served, and only for reading:
 * - "files":  getFilesDir()/user_files   (the in-app Files Folder)
 * - "shared": getCacheDir()/shared       (generated PDFs / exports
 *                                         materialised for sharing)
 * URIs look like content://com.spdev.mypetgolu.fileprovider/files/3/notes.pdf
 * The canonical-path check below means a crafted URI can never escape
 * those two roots (no ".." traversal into databases or preferences).
 * Declared in the manifest with exported=false and
 * grantUriPermissions=true, so other apps can read a file only when an
 * intent explicitly grants it (FLAG_GRANT_READ_URI_PERMISSION).
 */
public class SimpleFileProvider extends ContentProvider {

    public static final String AUTHORITY = "com.spdev.mypetgolu.fileprovider";

    private static final String ROOT_FILES = "files";
    private static final String ROOT_SHARED = "shared";

    /** Directory generated files are written to before sharing/opening. */
    public static File sharedDir(Context c) {
        return new File(c.getCacheDir(), "shared");
    }

    /**
     * Content URI for a file under one of the two served roots, or null
     * when the file lives anywhere else (the caller then copies it into
     * the shared cache first - see FileActions).
     */
    public static Uri uriForFile(Context c, File file) {
        try {
            String path = file.getCanonicalPath();
            File[] roots = new File[]{
                    new File(c.getFilesDir(), "user_files"), sharedDir(c)};
            String[] tags = new String[]{ROOT_FILES, ROOT_SHARED};
            for (int i = 0; i < roots.length; i++) {
                String rootPath = roots[i].getCanonicalPath();
                if (path.startsWith(rootPath + File.separator)) {
                    String rel = path.substring(rootPath.length() + 1);
                    Uri.Builder b = new Uri.Builder()
                            .scheme("content")
                            .authority(AUTHORITY)
                            .appendPath(tags[i]);
                    for (String part : rel.split(File.separator.equals("\\")
                            ? "\\\\" : File.separator)) {
                        if (!part.isEmpty()) b.appendPath(part);
                    }
                    return b.build();
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Resolves a URI back to a file inside its root, or null if invalid. */
    private File fileForUri(Uri uri) {
        Context c = getContext();
        if (c == null || uri == null) return null;
        java.util.List<String> seg = uri.getPathSegments();
        if (seg.size() < 2) return null;
        File root;
        if (ROOT_FILES.equals(seg.get(0))) {
            root = new File(c.getFilesDir(), "user_files");
        } else if (ROOT_SHARED.equals(seg.get(0))) {
            root = sharedDir(c);
        } else {
            return null;
        }
        StringBuilder rel = new StringBuilder();
        for (int i = 1; i < seg.size(); i++) {
            if (rel.length() > 0) rel.append(File.separator);
            rel.append(seg.get(i));
        }
        try {
            File f = new File(root, rel.toString());
            String rootPath = root.getCanonicalPath();
            String path = f.getCanonicalPath();
            if (!path.startsWith(rootPath + File.separator)) return null;
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        File f = fileForUri(uri);
        if (f == null || !f.isFile()) {
            throw new FileNotFoundException("File not found: " + uri);
        }
        // read-only, whatever mode was asked for
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File f = fileForUri(uri);
        String[] cols = projection == null || projection.length == 0
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE}
                : projection;
        MatrixCursor cur = new MatrixCursor(cols);
        if (f != null && f.isFile()) {
            Object[] row = new Object[cols.length];
            for (int i = 0; i < cols.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                    row[i] = f.getName();
                } else if (OpenableColumns.SIZE.equals(cols[i])) {
                    row[i] = f.length();
                }
            }
            cur.addRow(row);
        }
        return cur;
    }

    @Override
    public String getType(Uri uri) {
        File f = fileForUri(uri);
        return FileActions.mimeForName(f == null ? "" : f.getName());
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection,
                      String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read-only provider");
    }
}
