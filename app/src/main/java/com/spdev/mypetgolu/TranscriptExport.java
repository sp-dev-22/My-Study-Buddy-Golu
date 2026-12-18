package com.spdev.mypetgolu;

import android.app.Activity;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Chat / Talk / Live transcript export (Batch 2): the conversation
 * text as a plain, organised PDF or a text file, then Download /
 * Share / Save to Files Folder / Choose location via FileActions.
 *
 * PDF: title + export date on the first page, then one section per
 * message with a "You" / buddy-name heading (reusing
 * DataPort.buildPdf, which renders the same rich text as chat -
 * Batch 3: styles, colours, sizes, headings, lists, maths).
 * Text file: the same content as readable plain text.
 */
public final class TranscriptExport {

    /**
     * Exports stored messages (Chat, Talk). Speaker labels are "You"
     * and the buddy's name (Golu unless renamed), with the message
     * time. The PDF keeps the rich formatting; the text file is
     * the same content with markers removed.
     */
    public static void exportMessages(Activity a, String title, String baseName,
                                      List<AppDb.Msg> messages) {
        List<String[]> sections = new ArrayList<>();
        String buddy = Prefs.getBuddyName(a);
        SimpleDateFormat fmt =
                new SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US);
        if (messages != null) {
            for (AppDb.Msg m : messages) {
                if (m == null || m.text == null) continue;
                String body = m.text.trim();
                if (WebAppUtil.isWebAppMessageKind(m.kind)) {
                    body = "(Web app - open it in the Library to play it.)";
                }
                if (RichText.toPlain(body).trim().isEmpty()) continue;
                String who = AppDb.ROLE_USER.equals(m.role) ? "You" : buddy;
                sections.add(new String[]{
                        who + "  -  " + fmt.format(new Date(m.created)), body});
            }
        }
        show(a, title, baseName, sections);
    }

    /**
     * Exports the Live transcript, which is kept as committed
     * "Who: text" blocks separated by blank lines (plus any
     * in-progress fragment the caller appends). Blocks whose prefix
     * before the first ": " is short become speaker headings.
     */
    public static void exportTranscriptText(Activity a, String title,
                                            String baseName, String transcript) {
        List<String[]> sections = new ArrayList<>();
        if (transcript != null) {
            for (String block : transcript.split("\n\n")) {
                String b = block.trim();
                if (b.isEmpty()) continue;
                int colon = b.indexOf(": ");
                if (colon > 0 && colon <= 30) {
                    sections.add(new String[]{
                            b.substring(0, colon).trim(),
                            b.substring(colon + 2).trim()});
                } else {
                    sections.add(new String[]{"Live", b});
                }
            }
        }
        show(a, title, baseName, sections);
    }

    /** Format choice (PDF / text), then the FileActions destinations. */
    private static void show(final Activity a, final String title,
                             final String baseName,
                             final List<String[]> sections) {
        if (sections.isEmpty()) {
            Ui.toast(a, "Nothing to export yet");
            return;
        }
        Ui.singleChoice(a, "Export as", new String[]{"PDF file", "Text file"}, 0,
                new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        final String stamp = new SimpleDateFormat(
                                "yyyyMMdd-HHmm", Locale.US).format(new Date());
                        final String exported = "Exported "
                                + new SimpleDateFormat("dd MMM yyyy, HH:mm",
                                        Locale.US).format(new Date());
                        if (index == 0) {
                            String fileName = FileActions.safeBaseName(baseName)
                                    + "-" + stamp + ".pdf";
                            FileActions.showGenerated(a, title + " (PDF)",
                                    fileName, "application/pdf",
                                    new FileActions.Writer() {
                                        @Override
                                        public void write(OutputStream out)
                                                throws Exception {
                                            DataPort.buildPdf(out, title,
                                                    exported, sections);
                                        }
                                    }, null);
                        } else {
                            String fileName = FileActions.safeBaseName(baseName)
                                    + "-" + stamp + ".txt";
                            FileActions.showGenerated(a, title + " (Text)",
                                    fileName, "text/plain",
                                    new FileActions.Writer() {
                                        @Override
                                        public void write(OutputStream out)
                                                throws Exception {
                                            out.write(plainText(title, exported,
                                                    sections).getBytes("UTF-8"));
                                            out.flush();
                                        }
                                    }, null);
                        }
                    }
                });
    }

    /** The text-file twin of the PDF: same title, date and sections,
     *  with rich-text markers removed (maths stays readable). */
    private static String plainText(String title, String exported,
                                    List<String[]> sections) {
        StringBuilder b = new StringBuilder();
        b.append(title).append("\n").append(exported).append("\n");
        for (String[] s : sections) {
            b.append("\n").append(RichText.toPlain(s[0])).append("\n")
                    .append(RichText.toPlain(s[1])).append("\n");
        }
        return b.toString();
    }

    private TranscriptExport() {
    }
}
