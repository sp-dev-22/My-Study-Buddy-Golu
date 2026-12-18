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

        // content streams, in object order = page order for normal PDFs
        List<Integer> order = new ArrayList<>(streams.keySet());
        java.util.Collections.sort(order);
        for (Integer num : order) {
            String content = streams.get(num);
            if (!content.contains("BT")
                    || (!content.contains("Tj") && !content.contains("TJ"))) {
                continue;
            }
            String text = extractContentText(content, nameMaps);
            if (letterCount(text) >= 2) pages.add(text.trim());
        }
        return pages;
    }

    // ------------------------------------------------------------ content

    private static String extractContentText(
            String content, Map<String, Map<Integer, String>> nameMaps) {
        StringBuilder out = new StringBuilder();
        Map<Integer, String> currentMap = null;
        String lastString = null;
        String lastArray = null;
        String prevToken = "";
        String prevPrevToken = "";
        int i = 0;
        int n = content.length();
        while (i < n) {
            char ch = content.charAt(i);
            if (ch == '(') {
                StringBuilder sb = new StringBuilder();
                i = readLiteral(content, i, sb);
                lastString = decode(sb.toString(), currentMap);
                lastArray = null;
                continue;
            }
            if (ch == '<' && i + 1 < n && content.charAt(i + 1) != '<') {
                int end = content.indexOf('>', i);
                if (end < 0) break;
                String hex = content.substring(i + 1, end)
                        .replaceAll("\\s", "");
                lastString = decodeHex(hex, currentMap);
                lastArray = null;
                i = end + 1;
                continue;
            }
            if (ch == '[') {
                StringBuilder sb = new StringBuilder();
                i = readArray(content, i, sb, currentMap);
                lastArray = sb.toString();
                lastString = null;
                continue;
            }
            if (Character.isWhitespace(ch)) {
                i++;
                continue;
            }
            // a name, number or operator token
            int j = i;
            while (j < n && !Character.isWhitespace(content.charAt(j))
                    && "()<>[]{}/%".indexOf(content.charAt(j)) < 0) {
                j++;
            }
            if (j == i) {
                // a lone delimiter such as / or % comment start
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
                    prevPrevToken = prevToken;
                    prevToken = content.substring(i, k);
                    i = k;
                    continue;
                }
                i++;
                continue;
            }
            String token = content.substring(i, j);
            i = j;
            if ("Tf".equals(token)) {
                // /Name size Tf - prevPrevToken is the font name
                if (prevPrevToken.startsWith("/")) {
                    Map<Integer, String> map =
                            nameMaps.get(prevPrevToken.substring(1));
                    if (map != null) currentMap = map;
                }
            } else if ("Tj".equals(token) || "'".equals(token)
                    || "\"".equals(token)) {
                if ("'".equals(token) || "\"".equals(token)) out.append('\n');
                if (lastString != null) out.append(lastString);
                lastString = null;
            } else if ("TJ".equals(token)) {
                if (lastArray != null) out.append(lastArray);
                lastArray = null;
            } else if ("Td".equals(token) || "TD".equals(token)
                    || "T*".equals(token) || "ET".equals(token)) {
                out.append('\n');
            }
            prevPrevToken = prevToken;
            prevToken = token;
        }
        return cleanup(out.toString());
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

    private static Map<Integer, String> parseCMap(String cmap) {
        Map<Integer, String> map = new HashMap<>();
        Matcher bfchar = Pattern.compile(
                "<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>").matcher(cmap);
        // bfchar pairs and simple bfrange triples both start this way;
        // ranges are handled below and overwrite nothing harmful.
        while (bfchar.find()) {
            int code = parseHex(bfchar.group(1));
            String uni = hexToUnicode(bfchar.group(2));
            if (code >= 0 && !uni.isEmpty() && !map.containsKey(code)) {
                map.put(code, uni);
            }
        }
        Matcher range = Pattern.compile(
                "<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>")
                .matcher(cmap);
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
        Matcher arrayRange = Pattern.compile(
                "<([0-9A-Fa-f]+)>\\s*<([0-9A-Fa-f]+)>\\s*\\[([^\\]]*)\\]")
                .matcher(cmap);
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
        return map;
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

    private static String cleanup(String text) {
        String t = text.replaceAll("[ \\t]+", " ");
        t = t.replaceAll("\\n{3,}", "\n\n");
        StringBuilder sb = new StringBuilder();
        for (String line : t.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) sb.append(trimmed).append('\n');
        }
        return sb.toString().trim();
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
