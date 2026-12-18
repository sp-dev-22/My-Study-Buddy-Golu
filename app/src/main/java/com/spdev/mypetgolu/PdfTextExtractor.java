package com.spdev.mypetgolu;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.InflaterInputStream;

/**
 * Minimal PDF text-layer extractor (Batch 4, board item 4), so the
 * PDF Reader can read a page aloud. No third-party library: it
 * inflates FlateDecode streams, reads Tj/TJ text-showing operators
 * and decodes glyph codes through each font's ToUnicode CMap when
 * present (that is how PDFs this app generates store their text -
 * subset-font glyph ids plus a ToUnicode map back to real letters).
 *
 * Honest limits: scanned/image PDFs have no text layer and return
 * an empty list (the caller shows a friendly message); encrypted
 * PDFs and object-stream-only files may also yield nothing. One
 * entry per content stream, in file order, which for normal PDFs
 * (and every PDF Golu generates) is page order.
 */
public final class PdfTextExtractor {

    private static final long MAX_FILE_BYTES = 25L * 1024L * 1024L;
    private static final int MAX_STREAM_BYTES = 4 * 1024 * 1024;

    private static final Pattern OBJECT = Pattern.compile(
            "(\\d+)\\s+\\d+\\s+obj(.*?)endobj", Pattern.DOTALL);
    private static final Pattern TO_UNICODE_REF = Pattern.compile(
            "/ToUnicode\\s+(\\d+)\\s+\\d+\\s+R");
    private static final Pattern NAME_REF = Pattern.compile(
            "/([A-Za-z0-9_\\-\\.\\+]+)\\s+(\\d+)\\s+\\d+\\s+R");

    private PdfTextExtractor() {
    }

    /** Page texts in order; empty when there is no usable text layer. */
    public static List<String> extractPages(File pdf) {
        List<String> pages = new ArrayList<>();
        if (pdf == null || !pdf.isFile() || pdf.length() > MAX_FILE_BYTES) {
            return pages;
        }
        byte[] raw;
        try {
            raw = readAll(pdf);
        } catch (Exception e) {
            return pages;
        }
        String doc = new String(raw, java.nio.charset.Charset.forName("ISO-8859-1"));

        // object number -> decoded stream text (or null)
        Map<Integer, String> streams = new HashMap<>();
        Map<Integer, String> dicts = new HashMap<>();
        Matcher m = OBJECT.matcher(doc);
        while (m.find()) {
            int num;
            try {
                num = Integer.parseInt(m.group(1));
            } catch (Exception e) {
                continue;
            }
            String body = m.group(2);
            int streamAt = body.indexOf("stream");
            String dict = streamAt >= 0 ? body.substring(0, streamAt) : body;
            dicts.put(num, dict);
            if (streamAt < 0) continue;
            int dataStart = streamAt + "stream".length();
            if (dataStart < body.length() && body.charAt(dataStart) == '\r') {
                dataStart++;
            }
            if (dataStart < body.length() && body.charAt(dataStart) == '\n') {
                dataStart++;
            }
            int dataEnd = body.lastIndexOf("endstream");
            if (dataEnd <= dataStart) continue;
            String data = body.substring(dataStart, dataEnd);
            // drop the newline that precedes endstream
            if (data.endsWith("\r\n")) data = data.substring(0, data.length() - 2);
            else if (data.endsWith("\n") || data.endsWith("\r")) {
                data = data.substring(0, data.length() - 1);
            }
            byte[] bytes = data.getBytes(
                    java.nio.charset.Charset.forName("ISO-8859-1"));
            if (dict.contains("FlateDecode")) {
                bytes = inflate(bytes);
                if (bytes == null) continue;
            }
            streams.put(num, new String(bytes,
                    java.nio.charset.Charset.forName("ISO-8859-1")));
        }

        // ToUnicode CMaps by object number
        Map<Integer, Map<Integer, String>> cmaps = new HashMap<>();
        for (Map.Entry<Integer, String> e : streams.entrySet()) {
            if (e.getValue().contains("beginbfchar")
                    || e.getValue().contains("beginbfrange")) {
                cmaps.put(e.getKey(), parseCMap(e.getValue()));
            }
        }
        // font object -> its ToUnicode map
        Map<Integer, Map<Integer, String>> fontMaps = new HashMap<>();
        for (Map.Entry<Integer, String> e : dicts.entrySet()) {
            Matcher tm = TO_UNICODE_REF.matcher(e.getValue());
            if (tm.find()) {
                Map<Integer, String> map = cmaps.get(parseInt(tm.group(1)));
                if (map != null) fontMaps.put(e.getKey(), map);
            }
        }
        // resource name (/F1) -> font map, wherever it is declared
        Map<String, Map<Integer, String>> nameMaps = new HashMap<>();
        Matcher nm = NAME_REF.matcher(doc);
        while (nm.find()) {
            Map<Integer, String> map = fontMaps.get(parseInt(nm.group(2)));
            if (map != null && !nameMaps.containsKey(nm.group(1))) {
                nameMaps.put(nm.group(1), map);
            }
        }

        // Per-page font maps (v0.4.2.0): resource names like /F4 are
        // re-used on every page for DIFFERENT subset fonts, so one
        // global name->font map decodes later pages (and some runs)
        // through the wrong ToUnicode table - garbled letters and
        // control characters instead of spaces. Each page dict
        // declares its own /Font resources and its /Contents stream;
        // bind those together and use them for that page only.
        Map<Integer, Map<String, Map<Integer, String>>> contentMaps =
                new HashMap<>();
        Pattern contentsRef = Pattern.compile(
                "/Contents\\s+(?:\\[([^\\]]*)\\]|(\\d+)\\s+\\d+\\s+R)");
        for (Map.Entry<Integer, String> e : dicts.entrySet()) {
            Matcher cm = contentsRef.matcher(e.getValue());
            if (!cm.find()) continue;
            Map<String, Map<Integer, String>> pageFonts = new HashMap<>();
            Matcher fm = NAME_REF.matcher(e.getValue());
            while (fm.find()) {
                Map<Integer, String> map = fontMaps.get(parseInt(fm.group(2)));
                if (map != null) pageFonts.put(fm.group(1), map);
            }
            if (pageFonts.isEmpty()) continue;
            if (cm.group(2) != null) {
                contentMaps.put(parseInt(cm.group(2)), pageFonts);
            } else if (cm.group(1) != null) {
                Matcher refs = Pattern.compile("(\\d+)\\s+\\d+\\s+R")
                        .matcher(cm.group(1));
                while (refs.find()) {
                    contentMaps.put(parseInt(refs.group(1)), pageFonts);
                }
            }
        }

        // content streams, in object order = page order for normal PDFs
        List<Integer> order = new ArrayList<>(streams.keySet());
        java.util.Collections.sort(order);
        for (Integer num : order) {
            String content = streams.get(num);
            if (!content.contains("BT")
                    || (!content.contains("Tj") && !content.contains("TJ"))) {
                continue;
            }
            Map<String, Map<Integer, String>> maps = contentMaps.get(num);
            String text = extractContentText(content,
                    maps != null ? maps : nameMaps);
            if (letterCount(text) >= 2) pages.add(text.trim());
        }
        return pages;
    }

    // ------------------------------------------------------------ content

    private static String extractContentText(
            String content, Map<String, Map<Integer, String>> nameMaps) {
        // v0.4.2.0 root-cause fix: Android's PdfDocument emits ONE
        // glyph per Tj with a Td move before every glyph, and one
        // BT..ET block per word/run. The old extractor appended a
        // newline on every Td/ET, so every alphabet landed on its
        // own line and TTS spelled the page letter by letter.
        // Now positions are tracked: a Td on the same baseline is
        // just the next glyph; only a real baseline change (new
        // visual line) becomes a newline, and a wide same-line gap
        // between runs becomes a space.
        StringBuilder out = new StringBuilder();
        Map<Integer, String> currentMap = null;
        String lastString = null;
        String lastArray = null;
        java.util.List<String> operands = new java.util.ArrayList<>();
        double posX = 0, posY = 0;          // current text position
        double originX = 0, originY = 0;    // Tm origin of this block
        double fontSize = 11;
        double lastBaseline = Double.NaN;   // baseline of last shown text
        double lastEndX = Double.NaN;       // approx end x of last text
        boolean pendingNewline = false;
        boolean newBlock = false; // Tm seen since last shown text
        int i = 0;
        int n = content.length();
        while (i < n) {
            char ch = content.charAt(i);
            if (ch == '(') {
                StringBuilder sb = new StringBuilder();
                i = readLiteral(content, i, sb);
                lastString = decode(sb.toString(), currentMap);
                lastArray = null;
                operands.clear();
                continue;
            }
            if (ch == '<' && i + 1 < n && content.charAt(i + 1) != '<') {
                int end = content.indexOf('>', i);
                if (end < 0) break;
                String hex = content.substring(i + 1, end)
                        .replaceAll("\\s", "");
                lastString = decodeHex(hex, currentMap);
                lastArray = null;
                operands.clear();
                i = end + 1;
                continue;
            }
            if (ch == '[') {
                StringBuilder sb = new StringBuilder();
                i = readArray(content, i, sb, currentMap);
                lastArray = sb.toString();
                lastString = null;
                operands.clear();
                continue;
            }
            if (Character.isWhitespace(ch)) {
                i++;
                continue;
            }
            int j = i;
            while (j < n && !Character.isWhitespace(content.charAt(j))
                    && "()<>[]{}/%".indexOf(content.charAt(j)) < 0) {
                j++;
            }
            if (j == i) {
                if (ch == '%') {
                    int eol = content.indexOf('\n', i);
                    i = eol < 0 ? n : eol + 1;
                    continue;
                }
                if (ch == '/') {
                    int k = i + 1;
                    while (k < n && !Character.isWhitespace(content.charAt(k))
                            && "()<>[]{}/%".indexOf(content.charAt(k)) < 0) {
                        k++;
                    }
                    operands.add(content.substring(i, k));
                    i = k;
                    continue;
                }
                i++;
                continue;
            }
            String token = content.substring(i, j);
            i = j;
            if (isNumber(token)) {
                operands.add(token);
                continue;
            }
            // an operator: operands holds its arguments
            if ("Tf".equals(token)) {
                if (operands.size() >= 2) {
                    String name = operands.get(operands.size() - 2);
                    if (name.startsWith("/")) {
                        Map<Integer, String> map =
                                nameMaps.get(name.substring(1));
                        if (map != null) currentMap = map;
                    }
                    fontSize = num(operands.get(operands.size() - 1), fontSize);
                }
            } else if ("Tm".equals(token)) {
                if (operands.size() >= 6) {
                    originX = num(operands.get(operands.size() - 2), 0);
                    originY = num(operands.get(operands.size() - 1), 0);
                    posX = originX;
                    posY = originY;
                    newBlock = true;
                }
            } else if ("Td".equals(token) || "TD".equals(token)) {
                if (operands.size() >= 2) {
                    double dx = num(operands.get(operands.size() - 2), 0);
                    double dy = num(operands.get(operands.size() - 1), 0);
                    // First Td after Tm is absolute from the origin
                    // in PdfDocument output (x, -baseline); later Tds
                    // are small glyph advances (dx, 0). Either way,
                    // adding to the position and comparing baselines
                    // at show time separates lines from glyphs.
                    if (Math.abs(dy) > 0.01
                            && Math.abs(posY - originY) < 0.01
                            && Math.abs(posX - originX) < 0.01) {
                        posX = originX + dx;
                        posY = originY + dy;
                    } else {
                        posX += dx;
                        posY += dy;
                    }
                }
            } else if ("T*".equals(token)) {
                pendingNewline = true;
            } else if ("Tj".equals(token) || "'".equals(token)
                    || "\"".equals(token) || "TJ".equals(token)) {
                String shown = "TJ".equals(token) ? lastArray : lastString;
                if (shown != null && !shown.isEmpty()) {
                    double baseline = -posY;
                    if (pendingNewline
                            || "'".equals(token) || "\"".equals(token)) {
                        appendNewline(out);
                    } else if (!Double.isNaN(lastBaseline)
                            && Math.abs(baseline - lastBaseline)
                                    > Math.max(3.0, fontSize * 0.45)) {
                        appendNewline(out);
                    } else if (newBlock && !Double.isNaN(lastEndX)
                            && posX - lastEndX > fontSize * 0.25
                            && out.length() > 0
                            && out.charAt(out.length() - 1) != ' '
                            && out.charAt(out.length() - 1) != '\n'
                            && !shown.startsWith(" ")) {
                        out.append(' ');
                    }
                    out.append(shown);
                    lastBaseline = baseline;
                    lastEndX = posX + shown.length() * fontSize * 0.52;
                    pendingNewline = false;
                    newBlock = false;
                }
                lastString = null;
                lastArray = null;
            }
            operands.clear();
        }
        return cleanup(out.toString());
    }

    private static void appendNewline(StringBuilder out) {
        if (out.length() == 0) return;
        if (out.charAt(out.length() - 1) != '\n') out.append('\n');
    }

    private static boolean isNumber(String token) {
        if (token == null || token.isEmpty()) return false;
        char c = token.charAt(0);
        return Character.isDigit(c) || c == '-' || c == '+' || c == '.';
    }

    private static double num(String token, double fallback) {
        try {
            return Double.parseDouble(token);
        } catch (Exception e) {
            return fallback;
        }
    }

    /** Reads a (...) literal starting at i; returns index past ')'. */
    private static int readLiteral(String s, int i, StringBuilder out) {
        int depth = 1;
        i++;
        while (i < s.length() && depth > 0) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {
                char next = s.charAt(i + 1);
                if (next == 'n') { out.append('\n'); i += 2; }
                else if (next == 'r') { out.append('\r'); i += 2; }
                else if (next == 't') { out.append('\t'); i += 2; }
                else if (next == '(' || next == ')' || next == '\\') {
                    out.append(next); i += 2;
                } else if (next >= '0' && next <= '7') {
                    int value = 0;
                    int count = 0;
                    int k = i + 1;
                    while (k < s.length() && count < 3
                            && s.charAt(k) >= '0' && s.charAt(k) <= '7') {
                        value = value * 8 + (s.charAt(k) - '0');
                        k++;
                        count++;
                    }
                    out.append((char) value);
                    i = k;
                } else if (next == '\n') {
                    i += 2; // line continuation
                } else if (next == '\r') {
                    i += 2;
                    if (i < s.length() && s.charAt(i) == '\n') i++;
                } else {
                    out.append(next);
                    i += 2;
                }
                continue;
            }
            if (ch == '(') depth++;
            if (ch == ')') {
                depth--;
                if (depth == 0) {
                    i++;
                    break;
                }
            }
            out.append(ch);
            i++;
        }
        return i;
    }

    /** Reads a [...] TJ array; big negative kerns become spaces. */
    private static int readArray(String s, int i, StringBuilder out,
                                 Map<Integer, String> map) {
        i++;
        while (i < s.length()) {
            char ch = s.charAt(i);
            if (ch == ']') return i + 1;
            if (ch == '(') {
                StringBuilder sb = new StringBuilder();
                i = readLiteral(s, i, sb);
                out.append(decode(sb.toString(), map));
                continue;
            }
            if (ch == '<' && i + 1 < s.length() && s.charAt(i + 1) != '<') {
                int end = s.indexOf('>', i);
                if (end < 0) return s.length();
                out.append(decodeHex(
                        s.substring(i + 1, end).replaceAll("\\s", ""), map));
                i = end + 1;
                continue;
            }
            if (ch == '-' || Character.isDigit(ch)) {
                int j = i;
                while (j < s.length()
                        && "-0123456789.".indexOf(s.charAt(j)) >= 0) {
                    j++;
                }
                try {
                    double kern = Double.parseDouble(s.substring(i, j));
                    if (kern < -120) out.append(' ');
                } catch (Exception ignored) {
                }
                i = j;
                continue;
            }
            i++;
        }
        return i;
    }

    // ------------------------------------------------------------- decode

    private static String decodeHex(String hex, Map<Integer, String> map) {
        if (hex.length() % 2 == 1) hex += "0";
        StringBuilder raw = new StringBuilder();
        for (int i = 0; i + 1 < hex.length(); i += 2) {
            try {
                raw.append((char) Integer.parseInt(
                        hex.substring(i, i + 2), 16));
            } catch (Exception ignored) {
            }
        }
        return decode(raw.toString(), map);
    }

    /**
     * Decodes one shown string: through the font's ToUnicode map
     * when its glyph codes are in there, else UTF-16BE with BOM,
     * else plain Latin-1-ish text.
     */
    private static String decode(String raw, Map<Integer, String> map) {
        if (raw == null || raw.isEmpty()) return "";
        if (map != null && !map.isEmpty()) {
            // two-byte codes first (subset CID fonts)
            if (raw.length() % 2 == 0) {
                StringBuilder sb = new StringBuilder();
                int hits = 0;
                int codes = raw.length() / 2;
                for (int i = 0; i < raw.length(); i += 2) {
                    int code = (raw.charAt(i) << 8) | raw.charAt(i + 1);
                    String mapped = map.get(code);
                    if (mapped != null) {
                        sb.append(mapped);
                        hits++;
                    }
                }
                if (codes > 0 && hits >= Math.max(1, codes * 3 / 4)) {
                    return sb.toString();
                }
            }
            StringBuilder sb = new StringBuilder();
            int hits = 0;
            for (int i = 0; i < raw.length(); i++) {
                String mapped = map.get((int) raw.charAt(i));
                if (mapped != null) {
                    sb.append(mapped);
                    hits++;
                }
            }
            if (hits >= Math.max(1, raw.length() * 3 / 4)) {
                return sb.toString();
            }
        }
        if (raw.length() >= 2 && raw.charAt(0) == 0xFE
                && raw.charAt(1) == 0xFF) {
            StringBuilder sb = new StringBuilder();
            for (int i = 2; i + 1 < raw.length(); i += 2) {
                sb.append((char) ((raw.charAt(i) << 8) | raw.charAt(i + 1)));
            }
            return sb.toString();
        }
        return raw.replace("\u0000", "");
    }

    /**
     * Parses a ToUnicode CMap SECTION BY SECTION (v0.4.2.0).
     * The old whole-file regexes matched the codespacerange
     * "<00> <FF>" plus the first bfchar code as a bfrange and
     * filled codes 0-255 with shifted control characters,
     * overwriting the real map - garbled letters and spaces
     * decoded as control codes. Only beginbfchar..endbfchar and
     * beginbfrange..endbfrange blocks are read now.
     */
    private static Map<Integer, String> parseCMap(String cmap) {
        Map<Integer, String> map = new HashMap<>();
        for (String section : sections(cmap, "beginbfchar", "endbfchar")) {
            Matcher bfchar = Pattern.compile(
                    "<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").matcher(section);
            while (bfchar.find()) {
                int code = parseHex(bfchar.group(1));
                String uni = hexToUnicode(bfchar.group(2));
                if (code >= 0 && !uni.isEmpty()) map.put(code, uni);
            }
        }
        for (String section : sections(cmap, "beginbfrange", "endbfrange")) {
            Matcher arrayRange = Pattern.compile(
                    "<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*\\[([^\\]]*)\\]")
                    .matcher(section);
            while (arrayRange.find()) {
                int from = parseHex(arrayRange.group(1));
                if (from < 0) continue;
                Matcher items = Pattern.compile("<([0-9A-Fa-f]+)>")
                        .matcher(arrayRange.group(3));
                int code = from;
                while (items.find()) {
                    String uni = hexToUnicode(items.group(1));
                    if (!uni.isEmpty()) map.put(code, uni);
                    code++;
                }
            }
            // simple ranges, with array ranges blanked out first so
            // their brackets cannot form false triples
            String simple = Pattern.compile(
                    "<[0-9A-Fa-f]+>\\s*<[0-9A-Fa-f]+>\\s*\\[[^\\]]*\\]")
                    .matcher(section).replaceAll(" ");
            Matcher range = Pattern.compile(
                    "<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>")
                    .matcher(simple);
            while (range.find()) {
                int from = parseHex(range.group(1));
                int to = parseHex(range.group(2));
                String base = hexToUnicode(range.group(3));
                if (from < 0 || to < from || to - from > 4096
                        || base.length() != 1) {
                    continue;
                }
                for (int code = from; code <= to; code++) {
                    map.put(code, String.valueOf(
                            (char) (base.charAt(0) + (code - from))));
                }
            }
        }
        return map;
    }

    /** Text between each begin/end marker pair (empty when absent). */
    private static List<String> sections(String text, String begin,
                                         String end) {
        List<String> out = new ArrayList<>();
        int i = 0;
        while (true) {
            int b = text.indexOf(begin, i);
            if (b < 0) break;
            int e = text.indexOf(end, b + begin.length());
            if (e < 0) break;
            out.add(text.substring(b + begin.length(), e));
            i = e + end.length();
        }
        return out;
    }

    private static String hexToUnicode(String hex) {
        if (hex == null || hex.isEmpty()) return "";
        if (hex.length() % 4 != 0 && hex.length() != 2) {
            // single-byte-ish target: treat as one code point
            int v = parseHex(hex);
            return v > 0 ? String.valueOf((char) v) : "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i + 3 < hex.length() + 1 && i + 4 <= hex.length();
             i += 4) {
            int v = parseHex(hex.substring(i, i + 4));
            if (v > 0) sb.append((char) v);
        }
        if (sb.length() == 0 && hex.length() == 2) {
            int v = parseHex(hex);
            if (v > 0) sb.append((char) v);
        }
        return sb.toString();
    }

    // -------------------------------------------------------------- misc

    /**
     * Normalises extracted text so TTS reads words, not symbols:
     * ligatures expanded, letter-spaced words collapsed
     * ("H e l l o" -> "Hello"), line-break hyphenation joined,
     * soft hyphens dropped, spacing tidied. Genuine spaced
     * initials/acronyms with punctuation are left alone.
     */
    static String cleanup(String text) {
        if (text == null) return "";
        String t = text
                .replaceAll("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]", " ")
                .replace("\uFB00", "ff").replace("\uFB01", "fi")
                .replace("\uFB02", "fl").replace("\uFB03", "ffi")
                .replace("\uFB04", "ffl")
                .replace("\u00AD", "")
                .replace('\u00A0', ' ')
                .replaceAll("[ \\t]+", " ");
        // de-hyphenate words split across visual lines
        t = t.replaceAll("([A-Za-z])-\n([a-z])", "$1$2");
        StringBuilder sb = new StringBuilder();
        for (String line : t.split("\n")) {
            String trimmed = collapseLetterSpaced(line.trim());
            if (!trimmed.isEmpty()) sb.append(trimmed).append('\n');
        }
        return sb.toString().replaceAll("\n{3,}", "\n\n").trim();
    }

    /**
     * Collapses runs of 3+ single letters separated by single
     * spaces into one word ("P D F R e a d e r" -> "PDFReader"
     * only when the whole run is letter-spaced; a normal sentence
     * with one-letter words like "a" is untouched because its
     * neighbours are longer words).
     */
    static String collapseLetterSpaced(String line) {
        if (line == null || line.length() < 5) return line == null ? "" : line;
        String[] words = line.split(" ");
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < words.length) {
            if (words[i].length() == 1
                    && Character.isLetter(words[i].charAt(0))) {
                int j = i;
                while (j < words.length && words[j].length() == 1
                        && Character.isLetter(words[j].charAt(0))) {
                    j++;
                }
                if (j - i >= 3) {
                    if (out.length() > 0) out.append(' ');
                    for (int k = i; k < j; k++) out.append(words[k]);
                    i = j;
                    continue;
                }
            }
            if (out.length() > 0) out.append(' ');
            out.append(words[i]);
            i++;
        }
        return out.toString();
    }

    private static int letterCount(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetter(text.charAt(i))) count++;
        }
        return count;
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return -1;
        }
    }

    private static int parseHex(String s) {
        try {
            return Integer.parseInt(s, 16);
        } catch (Exception e) {
            return -1;
        }
    }

    private static byte[] readAll(File f) throws Exception {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static byte[] inflate(byte[] data) {
        try {
            InflaterInputStream in = new InflaterInputStream(
                    new ByteArrayInputStream(data));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_STREAM_BYTES) return null;
            }
            in.close();
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }
}
