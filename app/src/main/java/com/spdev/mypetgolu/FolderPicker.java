package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;

import java.util.ArrayList;
import java.util.List;

/**
 * "Save to which folder?" picker (Batch 3 feedback): pick any
 * existing folder, create a NEW folder right here, or create a
 * SUB-folder inside any existing folder - or inside the folder you
 * just created - without leaving the picker. Used by Chat upload
 * and by every "Save to Files Folder" action, so they all behave
 * the same.
 */
public final class FolderPicker {

    public interface Callback {
        void onPicked(long folderId, String folderPath);
    }

    /**
     * Shows the picker. title explains what is being saved, e.g.
     * "Upload to which folder?". The message line (may be null)
     * makes clear that attaching afterwards is optional where that
     * applies.
     */
    public static void show(final Activity a, String title, String message,
                            final Callback cb) {
        final UserDb db = new UserDb(a);
        final List<UserDb.Folder> all = db.listFolders();
        final List<String> labels = new ArrayList<>();
        // action per row: 0 = use folder, 1 = new top folder,
        // 2 = new sub-folder inside folderIds.get(row)
        final List<Integer> actions = new ArrayList<>();
        final List<Long> folderIds = new ArrayList<>();

        labels.add("+ New folder");
        actions.add(1);
        folderIds.add(0L);
        for (UserDb.Folder f : all) {
            String path = db.folderPath(f.id);
            labels.add(path);
            actions.add(0);
            folderIds.add(f.id);
            labels.add("    + New sub-folder inside " + path);
            actions.add(2);
            folderIds.add(f.id);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(a)
                .setTitle(title)
                .setItems(labels.toArray(new String[0]),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                int act = actions.get(which);
                                long parentId = folderIds.get(which);
                                if (act == 0) {
                                    cb.onPicked(parentId,
                                            db.folderPath(parentId));
                                } else if (act == 1) {
                                    createFolder(a, db, 0, title, message, cb);
                                } else {
                                    createFolder(a, db, parentId, title,
                                            message, cb);
                                }
                            }
                        })
                .setNegativeButton("Cancel", null);
        if (message != null && !message.isEmpty()) {
            builder.setMessage(message);
        }
        builder.show();
    }

    /**
     * Names and creates one folder (parentId 0 = top level), then
     * offers: use it now, create a sub-folder inside it, or go back
     * to the full list. That middle choice is how a sub-folder goes
     * inside a folder created seconds earlier, in the same picker.
     */
    private static void createFolder(final Activity a, final UserDb db,
                                     final long parentId, final String title,
                                     final String message,
                                     final Callback cb) {
        String dialogTitle = parentId == 0
                ? "New folder"
                : "New sub-folder in " + db.folderPath(parentId);
        Ui.input(a, dialogTitle, "Folder name, e.g. Class 10 Science", "",
                new Ui.InputCallback() {
                    @Override
                    public void onInput(String text) {
                        if (text == null || text.trim().isEmpty()) {
                            show(a, title, message, cb);
                            return;
                        }
                        final long id = db.createFolder(text.trim(), parentId);
                        final String path = db.folderPath(id);
                        new AlertDialog.Builder(a)
                                .setTitle("Folder created")
                                .setMessage("\"" + path + "\" is ready. "
                                        + "Save here, or make a sub-folder "
                                        + "inside it first?")
                                .setPositiveButton("Save here",
                                        new DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(
                                                    DialogInterface d, int w) {
                                                cb.onPicked(id, path);
                                            }
                                        })
                                .setNeutralButton("New sub-folder inside it",
                                        new DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(
                                                    DialogInterface d, int w) {
                                                createFolder(a, db, id, title,
                                                        message, cb);
                                            }
                                        })
                                .setNegativeButton("Back to folders",
                                        new DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(
                                                    DialogInterface d, int w) {
                                                show(a, title, message, cb);
                                            }
                                        })
                                .show();
                    }
                });
    }

    private FolderPicker() {
    }
}
