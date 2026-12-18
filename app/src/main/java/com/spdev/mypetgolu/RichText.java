package com.spdev.mypetgolu;

import android.graphics.Typeface;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.AlignmentSpan;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.SubscriptSpan;
import android.text.style.SuperscriptSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Rich text for AI replies (Batch 3): one small, safe formatting
 * syntax that the AI is taught (see Skills.RICH_FORMAT), rendered
 * three ways from ONE parser so they can never drift apart:
 *
 *  - format()      chat bubbles / reader notes (Android spans)
 *  - parseLines()  PDF export (DataPort draws the same runs)
 *  - toSpeech()    TTS: every marker stripped, maths read in words
 *                  ("x squared", "1 by 2", "square root of 9", "pi")
 *  - toPlain()     copy / notifications / text-file export
 *
 * Syntax (all optional, plain text stays plain):
 *   # / ## / ### heading      - or * bullet      1. numbered
 *   > quote                   ``` code block ``` `code`
 *   **bold**  *italic*  ~~strikethrough~~  ==highlight==  [u]underline[/u]
 *   [color=red]...[/color] or [red]...[/red]
 *   [big]...[/big] [small]...[/small] [size=20]...[/size]
 *   $...$ and $$...$$ maths: \frac{a}{b}, \sqrt{x}, x^2, H_2O,
 *   \pi \theta \times \div \leq \geq \neq \pm \infty and friends.
 *
 * No libraries, no HTML. Parsing is line-based with a depth cap and
 * a length cap per line, and formatted results are cached (small
 * LRU), so long chats scroll without re-parsing every bubble.
 */
public final class RichText {

    public static final int LINE_NORMAL = 0;
    public static final int LINE_H1 = 1;
    public static final int LINE_H2 = 2;
    public static final int LINE_H3 = 3;
    public static final int LINE_BULLET = 4;
    public static final int LINE_NUMBERED = 5;
    public static final int LINE_QUOTE = 6;
    public static final int LINE_CODE = 7;
    public static final int LINE_MATH = 8;
    public static final int LINE_DIVIDER = 9;
    public static final int LINE_BLANK = 10;

    /** One styled piece of a line. color 0 = the surface's default. */
    public static final class Run {
        public String text = "";
        public boolean bold;
        public boolean italic;
        public boolean strike;
        public boolean underline;
        public boolean mono;
        public boolean sup;
        public boolean sub;
        public boolean highlight;
        public int color;
        public float scale = 1f;

        Run copy() {
            Run r = new Run();
            r.text = text;
            r.bold = bold;
            r.italic = italic;
            r.strike = strike;
            r.underline = underline;
            r.mono = mono;
            r.sup = sup;
            r.sub = sub;
            r.highlight = highlight;
            r.color = color;
            r.scale = scale;
            return r;
        }

        boolean sameStyle(Run o) {
            return bold == o.bold && italic == o.italic && strike == o.strike
                    && underline == o.underline && mono == o.mono
                    && sup == o.sup && sub == o.sub
                    && highlight == o.highlight && color == o.color
                    && Math.abs(scale - o.scale) < 0.001f;
        }
    }

    /** One logical line: its kind, an optional prefix ("1."), its runs. */
    public static final class Line {
        public int type = LINE_NORMAL;
        public String prefix = "";
        public final List<Run> runs = new ArrayList<>();

        public String plain() {
            StringBuilder b = new StringBuilder();
            if (type == LINE_BULLET) b.append("- ");
            else if (type == LINE_NUMBERED) b.append(prefix).append(' ');
            for (Run r : runs) b.append(r.text);
            return b.toString();
        }
    }

    // ------------------------------------------------------------- colours

    private static final Object[][] COLOR_WORDS = {
            {"red", 0xFFD32F2F}, {"pink", 0xFFD81B60},
            {"orange", 0xFFEF6C00}, {"gold", 0xFFF9A825},
            {"yellow", 0xFFF9A825}, {"green", 0xFF2E7D32},
            {"teal", 0xFF00838F}, {"cyan", 0xFF00838F},
            {"blue", 0xFF1565C0}, {"purple", 0xFF6A1B9A},
            {"violet", 0xFF6A1B9A}, {"brown", 0xFF5D4037},
            {"gray", 0xFF616161}, {"grey", 0xFF616161},
            {"black", 0xFF212121}, {"white", 0xFFFFFFFF},
    };

    /** Named colour or #RRGGBB -> ARGB, or 0 when unknown. */
    public static int colorFor(String name) {
        if (name == null) return 0;
        String n = name.trim().toLowerCase(Locale.US);
        for (Object[] e : COLOR_WORDS) {
            if (e[0].equals(n)) return (Integer) e[1];
        }
        if (n.startsWith("#") && n.length() == 7) {
            try {
                return 0xFF000000 | Integer.parseInt(n.substring(1), 16);
            } catch (Exception ignored) {
                return 0;
            }
        }
        return 0;
    }

    /** Keeps named colours readable on a dark surface (and vice versa). */
    public static int adjustColor(int argb, boolean darkBg) {
        if (argb == 0) return 0;
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        double lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
        if (darkBg && lum < 0.45) {
            float f = 0.55f;
            r += (int) ((255 - r) * f);
            g += (int) ((255 - g) * f);
            b += (int) ((255 - b) * f);
        } else if (!darkBg && lum > 0.85) {
            r = (int) (r * 0.45f);
            g = (int) (g * 0.45f);
            b = (int) (b * 0.45f);
        }
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    // --------------------------------------------------------------- parsing

    private static final int MAX_INLINE_LINE = 4000;
    private static final int MAX_DEPTH = 5;

    /** Parses rich text into lines of styled runs (PDF + spans share this). */
    public static List<Line> parseLines(String raw) {
        List<Line> out = new ArrayList<>();
        if (raw == null) return out;
        String text = raw.replace("\r\n", "\n").replace('\r', '\n');
        boolean inCode = false;
        boolean inMathBlock = false;
        for (String rawLine : text.split("\n", -1)) {
            String line = rawLine;
            String trimmed = line.trim();
            if (trimmed.startsWith("```")) {
                inCode = !inCode;
                continue;
            }
            if (inCode) {
                Line l = new Line();
                l.type = LINE_CODE;
                Run r = new Run();
                r.text = line;
                r.mono = true;
                r.scale = 0.92f;
                l.runs.add(r);
                out.add(l);
                continue;
            }
            if (trimmed.equals("$$")) {
                inMathBlock = !inMathBlock;
                continue;
            }
            if (inMathBlock) {
                Line l = new Line();
                l.type = LINE_MATH;
                parseMath(trimmed, new Run(), l.runs, 0);
                out.add(l);
                continue;
            }
            if (trimmed.isEmpty()) {
                Line l = new Line();
                l.type = LINE_BLANK;
                out.add(l);
                continue;
            }
            if (isDivider(trimmed)) {
                Line l = new Line();
                l.type = LINE_DIVIDER;
                out.add(l);
                continue;
            }
            // $$...$$ on one line = display maths
            if (trimmed.startsWith("$$") && trimmed.endsWith("$$")
                    && trimmed.length() > 4) {
                Line l = new Line();
                l.type = LINE_MATH;
                parseMath(trimmed.substring(2, trimmed.length() - 2),
                        new Run(), l.runs, 0);
                out.add(l);
                continue;
            }
            Line l = new Line();
            String content = trimmed;
            if (content.startsWith("### ")) {
                l.type = LINE_H3;
                content = content.substring(4);
            } else if (content.startsWith("## ")) {
                l.type = LINE_H2;
                content = content.substring(3);
            } else if (content.startsWith("# ")) {
                l.type = LINE_H1;
                content = content.substring(2);
            } else if (content.startsWith("> ")) {
                l.type = LINE_QUOTE;
                content = content.substring(2);
            } else if (content.equals(">")) {
                l.type = LINE_QUOTE;
                content = "";
            } else if (isBullet(content)) {
                l.type = LINE_BULLET;
                content = content.substring(2).trim();
            } else {
                String num = numberedPrefix(content);
                if (num != null) {
                    l.type = LINE_NUMBERED;
                    l.prefix = num;
                    content = content.substring(num.length()).trim();
                }
            }
            if (content.length() > MAX_INLINE_LINE) {
                Run r = new Run();
                r.text = content;
                l.runs.add(r);
            } else {
                parseInline(content, new Run(), l.runs, 0);
            }
            out.add(l);
        }
        // trim leading/trailing blank lines
        while (!out.isEmpty() && out.get(0).type == LINE_BLANK) out.remove(0);
        while (!out.isEmpty()
                && out.get(out.size() - 1).type == LINE_BLANK) {
            out.remove(out.size() - 1);
        }
        return out;
    }

    private static boolean isDivider(String s) {
        if (s.length() < 3) return false;
        char c = s.charAt(0);
        if (c != '-' && c != '=' && c != '*' && c != '_') return false;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) != c && s.charAt(i) != ' ') return false;
        }
        return true;
    }

    private static boolean isBullet(String s) {
        return s.length() > 2
                && (s.charAt(0) == '-' || s.charAt(0) == '*'
                        || s.charAt(0) == '•')
                && s.charAt(1) == ' ';
    }

    /** "1. " / "12) " prefix (with the dot), or null. */
    private static String numberedPrefix(String s) {
        int i = 0;
        while (i < s.length() && i < 3 && Character.isDigit(s.charAt(i))) i++;
        if (i == 0 || i >= s.length()) return null;
        char c = s.charAt(i);
        if ((c == '.' || c == ')') && i + 1 < s.length()
                && s.charAt(i + 1) == ' ') {
            return s.substring(0, i + 1);
        }
        return null;
    }

    private static void addRun(List<Run> out, Run style, String text) {
        if (text == null || text.isEmpty()) return;
        if (!out.isEmpty()) {
            Run last = out.get(out.size() - 1);
            if (last.sameStyle(style)) {
                last.text += text;
                return;
            }
        }
        Run r = style.copy();
        r.text = text;
        out.add(r);
    }

    /**
     * Inline parser: bold/italic/strike/highlight/code, colour and
     * size tags, links, $maths$, super/subscripts. Unknown or
     * unclosed markers stay as literal text, so nothing is ever lost.
     */
    private static void parseInline(String s, Run style, List<Run> out,
                                    int depth) {
        if (s == null || s.isEmpty()) return;
        if (depth > MAX_DEPTH) {
            addRun(out, style, s);
            return;
        }
        int i = 0;
        int n = s.length();
        StringBuilder plain = new StringBuilder();
        while (i < n) {
            char c = s.charAt(i);
            String rest = null; // computed lazily for multi-char checks

            // escaped marker: \* \_ \` \$ \# \[ \\ ...
            if (c == '\\' && i + 1 < n
                    && "*_`$#[]()~\\".indexOf(s.charAt(i + 1)) >= 0) {
                plain.append(s.charAt(i + 1));
                i += 2;
                continue;
            }
            // maths: $$...$$, $...$, \(...\), \[...\]
            if (c == '$' || (c == '\\' && i + 1 < n
                    && (s.charAt(i + 1) == '(' || s.charAt(i + 1) == '['))) {
                int openLen = (c == '$' && i + 1 < n
                        && s.charAt(i + 1) == '$') ? 2 : (c == '$' ? 1 : 2);
                String close = c == '$' ? (openLen == 2 ? "$$" : "$")
                        : (s.charAt(i + 1) == '(' ? "\\)" : "\\]");
                int end = s.indexOf(close, i + openLen);
                // "$5 and $10" is money, not maths: a closing $
                // straight before a digit, or a space after the
                // opening $, means literal dollars.
                boolean money = c == '$' && openLen == 1
                        && (s.charAt(i + 1) == ' '
                                || (end >= 0 && end + 1 < n
                                        && Character.isDigit(
                                                s.charAt(end + 1))));
                if (!money && end > i + openLen) {
                    flushPlain(out, style, plain);
                    parseMath(s.substring(i + openLen, end), style, out,
                            depth + 1);
                    i = end + close.length();
                    continue;
                }
            }
            // \frac{a}{b} and friends written without dollars
            if (c == '\\' && i + 1 < n
                    && Character.isLetter(s.charAt(i + 1))) {
                int end = mathCommandEnd(s, i);
                if (end > i) {
                    flushPlain(out, style, plain);
                    parseMath(s.substring(i, end), style, out, depth + 1);
                    i = end;
                    continue;
                }
            }
            // `code`
            if (c == '`') {
                int end = s.indexOf('`', i + 1);
                if (end > i + 1) {
                    flushPlain(out, style, plain);
                    Run code = style.copy();
                    code.mono = true;
                    code.scale *= 0.92f;
                    addRun(out, code, s.substring(i + 1, end));
                    i = end + 1;
                    continue;
                }
            }
            // **bold** / __bold__
            if ((c == '*' || c == '_') && i + 1 < n
                    && s.charAt(i + 1) == c) {
                String marker = "" + c + c;
                int end = s.indexOf(marker, i + 2);
                if (end > i + 2) {
                    flushPlain(out, style, plain);
                    Run b = style.copy();
                    b.bold = true;
                    parseInline(s.substring(i + 2, end), b, out, depth + 1);
                    i = end + 2;
                    continue;
                }
            }
            // ~~strikethrough~~
            if (c == '~' && i + 1 < n && s.charAt(i + 1) == '~') {
                int end = s.indexOf("~~", i + 2);
                if (end > i + 2) {
                    flushPlain(out, style, plain);
                    Run st = style.copy();
                    st.strike = true;
                    parseInline(s.substring(i + 2, end), st, out, depth + 1);
                    i = end + 2;
                    continue;
                }
            }
            // ==highlight==
            if (c == '=' && i + 1 < n && s.charAt(i + 1) == '=') {
                int end = s.indexOf("==", i + 2);
                if (end > i + 2) {
                    flushPlain(out, style, plain);
                    Run h = style.copy();
                    h.highlight = true;
                    parseInline(s.substring(i + 2, end), h, out, depth + 1);
                    i = end + 2;
                    continue;
                }
            }
            // superscript / subscript: x^{10}, x^2, H_{2}O, H_2O.
            // Checked before *italic* / _italic_ so x_2 + y_3 can
            // never turn into an italic run between the underscores.
            if ((c == '^' || c == '_') && i + 1 < n
                    && (s.charAt(i + 1) == '{'
                            || Character.isDigit(s.charAt(i + 1))
                            || (c == '^' && Character.isLetter(s.charAt(i + 1)))
                            || (c == '_' && i > 0
                                    && Character.isLetter(s.charAt(i + 1))
                                    && (Character.isDigit(s.charAt(i - 1))
                                            || s.charAt(i - 1) == ')'
                                            || s.charAt(i - 1) == ']'
                                            || (Character.isLetter(
                                                    s.charAt(i - 1))
                                                    && (i < 2
                                                            || !Character
                                                                    .isLetter(
                                                                            s.charAt(i - 2)))))))) {
                String inner;
                int next;
                if (s.charAt(i + 1) == '{') {
                    int end = matchingBrace(s, i + 1);
                    if (end < 0) {
                        plain.append(c);
                        i++;
                        continue;
                    }
                    inner = s.substring(i + 2, end);
                    next = end + 1;
                } else if (Character.isDigit(s.charAt(i + 1))) {
                    int j = i + 1;
                    while (j < n && Character.isDigit(s.charAt(j))) j++;
                    inner = s.substring(i + 1, j);
                    next = j;
                } else {
                    inner = s.substring(i + 1, i + 2);
                    next = i + 2;
                }
                flushPlain(out, style, plain);
                Run script = style.copy();
                if (c == '^') script.sup = true;
                else script.sub = true;
                script.scale *= 0.78f;
                parseInline(inner, script, out, depth + 1);
                i = next;
                continue;
            }
            // *italic* / _italic_ (underscore only at word edges,
            // so snake_case_names stay plain)
            if (c == '*' || (c == '_'
                    && (i == 0 || !Character.isLetterOrDigit(s.charAt(i - 1))))) {
                int end = findItalicClose(s, i, c);
                if (end > i + 1) {
                    flushPlain(out, style, plain);
                    Run it = style.copy();
                    it.italic = true;
                    parseInline(s.substring(i + 1, end), it, out, depth + 1);
                    i = end + 1;
                    continue;
                }
            }
            // [color=red]...[/color], [red]...[/red], [big]...[/big],
            // [size=20]...[/size], [b]/[i]/[u]/[s]..., [text](url)
            if (c == '[') {
                int handled = tryBracket(s, i, style, out, plain, depth);
                if (handled > i) {
                    i = handled;
                    continue;
                }
            }
            plain.append(c);
            i++;
        }
        flushPlain(out, style, plain);
    }

    private static void flushPlain(List<Run> out, Run style,
                                   StringBuilder plain) {
        if (plain.length() > 0) {
            addRun(out, style, plain.toString());
            plain.setLength(0);
        }
    }

    private static int findItalicClose(String s, int open, char marker) {
        for (int i = open + 1; i < s.length(); i++) {
            if (s.charAt(i) == marker
                    && s.charAt(i - 1) != ' '
                    && (marker == '*'
                            || i + 1 >= s.length()
                            || !Character.isLetterOrDigit(s.charAt(i + 1)))) {
                return i;
            }
        }
        return -1;
    }

    /** Handles [tag]...[/tag] and [text](url). Returns next index or -1. */
    private static int tryBracket(String s, int i, Run style, List<Run> out,
                                  StringBuilder plain, int depth) {
        int closeBracket = s.indexOf(']', i + 1);
        if (closeBracket < 0 || closeBracket - i > 24) return -1;
        String tag = s.substring(i + 1, closeBracket).trim()
                .toLowerCase(Locale.US);
        if (tag.isEmpty() || tag.startsWith("/")) return -1;

        // [text](url) link: show the text, underlined
        if (closeBracket + 1 < s.length()
                && s.charAt(closeBracket + 1) == '(') {
            int closeParen = s.indexOf(')', closeBracket + 2);
            if (closeParen > closeBracket) {
                flushPlain(out, style, plain);
                Run link = style.copy();
                link.underline = true;
                if (link.color == 0) link.color = 0xFF1565C0;
                parseInline(s.substring(i + 1, closeBracket), link, out,
                        depth + 1);
                return closeParen + 1;
            }
            return -1;
        }

        String name = tag;
        String value = null;
        int eq = tag.indexOf('=');
        if (eq > 0) {
            name = tag.substring(0, eq).trim();
            value = tag.substring(eq + 1).trim();
        }
        Run styled = style.copy();
        boolean known = true;
        if ("color".equals(name) || "colour".equals(name)) {
            int col = colorFor(value);
            if (col == 0) return -1;
            styled.color = col;
        } else if (colorFor(name) != 0 && value == null) {
            styled.color = colorFor(name);
            name = tag; // [/red] closes [red]
        } else if ("size".equals(name)) {
            styled.scale *= sizeScale(value);
        } else if ("big".equals(name)) {
            styled.scale *= 1.22f;
        } else if ("huge".equals(name)) {
            styled.scale *= 1.45f;
        } else if ("small".equals(name)) {
            styled.scale *= 0.88f;
        } else if ("tiny".equals(name)) {
            styled.scale *= 0.78f;
        } else if ("b".equals(name) || "bold".equals(name)) {
            styled.bold = true;
        } else if ("i".equals(name) || "italic".equals(name)) {
            styled.italic = true;
        } else if ("u".equals(name) || "underline".equals(name)) {
            styled.underline = true;
        } else if ("s".equals(name) || "strike".equals(name)
                || "strikethrough".equals(name)) {
            styled.strike = true;
        } else {
            known = false;
        }
        if (!known) return -1;
        String closeTag = "[/" + name + "]";
        int end = indexOfIgnoreCase(s, closeTag, closeBracket + 1);
        if (end < 0) return -1;
        flushPlain(out, style, plain);
        parseInline(s.substring(closeBracket + 1, end), styled, out,
                depth + 1);
        return end + closeTag.length();
    }

    private static float sizeScale(String value) {
        if (value == null) return 1f;
        String v = value.trim().toLowerCase(Locale.US);
        if (v.equals("tiny")) return 0.78f;
        if (v.equals("small")) return 0.88f;
        if (v.equals("big")) return 1.22f;
        if (v.equals("huge")) return 1.45f;
        try {
            float num = Float.parseFloat(v.replace("%", ""));
            if (v.endsWith("%")) return clampScale(num / 100f);
            return clampScale(num / 15f); // 15 = normal chat size
        } catch (Exception ignored) {
            return 1f;
        }
    }

    private static float clampScale(float f) {
        return Math.max(0.65f, Math.min(1.9f, f));
    }

    private static int indexOfIgnoreCase(String s, String needle, int from) {
        int max = s.length() - needle.length();
        for (int i = Math.max(0, from); i <= max; i++) {
            if (s.regionMatches(true, i, needle, 0, needle.length())) {
                return i;
            }
        }
        return -1;
    }

    /** Index of the '}' matching the '{' at open, or -1. */
    static int matchingBrace(String s, int open) {
        int depth = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    /** End index of a \command{..}{..} token starting at i, or -1. */
    private static int mathCommandEnd(String s, int i) {
        int j = i + 1;
        while (j < s.length() && Character.isLetter(s.charAt(j))) j++;
        String cmd = s.substring(i + 1, j).toLowerCase(Locale.US);
        if (!isMathCommand(cmd)) return -1;
        int groups = 0;
        while (j < s.length() && groups < 2) {
            if (s.charAt(j) == '[') {
                int end = s.indexOf(']', j);
                if (end < 0) break;
                j = end + 1;
            } else if (s.charAt(j) == '{') {
                int end = matchingBrace(s, j);
                if (end < 0) break;
                j = end + 1;
                groups++;
            } else {
                break;
            }
        }
        return j;
    }

    // ----------------------------------------------------------------- maths

    private static final Object[][] MATH_SYMBOLS = {
            {"alpha", "α"}, {"beta", "β"}, {"gamma", "γ"},
            {"delta", "δ"}, {"epsilon", "ε"}, {"theta", "θ"},
            {"lambda", "λ"}, {"mu", "μ"}, {"pi", "π"},
            {"rho", "ρ"}, {"sigma", "σ"}, {"tau", "τ"},
            {"phi", "φ"}, {"omega", "ω"}, {"gamma2", "Γ"},
            {"delta2", "Δ"}, {"theta2", "Θ"}, {"lambda2", "Λ"},
            {"pi2", "Π"}, {"sigma2", "Σ"}, {"phi2", "Φ"},
            {"omega2", "Ω"}, {"times", "×"}, {"div", "÷"},
            {"pm", "±"}, {"mp", "∓"}, {"leq", "≤"}, {"le", "≤"},
            {"geq", "≥"}, {"ge", "≥"}, {"neq", "≠"}, {"ne", "≠"},
            {"approx", "≈"}, {"infty", "∞"}, {"cdot", "·"},
            {"degree", "°"}, {"circ", "°"}, {"angle", "∠"},
            {"triangle", "△"}, {"perp", "⊥"}, {"parallel", "∥"},
            {"in", "∈"}, {"notin", "∉"}, {"cup", "∪"},
            {"cap", "∩"}, {"subset", "⊂"}, {"supset", "⊃"},
            {"emptyset", "∅"}, {"forall", "∀"}, {"exists", "∃"},
            {"therefore", "∴"}, {"because", "∵"}, {"propto", "∝"},
            {"sim", "~"}, {"ldots", "…"}, {"dots", "…"},
            {"rightarrow", "→"}, {"leftarrow", "←"},
            {"leftrightarrow", "↔"}, {"Rightarrow", "⇒"},
            {"sum", "Σ"}, {"prod", "Π"}, {"int", "∫"},
            {"partial", "∂"}, {"nabla", "∇"}, {"aleph", "ℵ"},
            {"prime", "′"}, {"checkmark", "✓"}, {"star", "★"},
    };

    private static String mathSymbol(String cmd) {
        // capitalised Greek: \Delta, \Omega, \Pi ...
        String key = cmd;
        if (cmd.length() > 1 && Character.isUpperCase(cmd.charAt(0))) {
            key = cmd.toLowerCase(Locale.US) + "2";
        }
        String lower = cmd.toLowerCase(Locale.US);
        for (Object[] e : MATH_SYMBOLS) {
            if (e[0].equals(key) || e[0].equals(lower)) return (String) e[1];
        }
        return null;
    }

    private static boolean isMathCommand(String cmd) {
        String c = cmd.toLowerCase(Locale.US);
        if (c.equals("frac") || c.equals("dfrac") || c.equals("tfrac")
                || c.equals("sqrt") || c.equals("text")
                || c.equals("mathbf") || c.equals("mathit")
                || c.equals("mathrm") || c.equals("overline")
                || c.equals("underline") || c.equals("hat")
                || c.equals("vec") || c.equals("bar")) {
            return true;
        }
        return mathSymbol(cmd) != null;
    }

    /**
     * LaTeX-ish maths -> readable runs: \frac{1}{2} shows as a small
     * raised 1, a fraction slash, a small lowered 2; \sqrt{x} as
     * √(x); Greek and symbols as their unicode characters; ^ and _
     * as super/subscripts. Unknown commands keep their inner text.
     */
    private static void parseMath(String s, Run style, List<Run> out,
                                  int depth) {
        if (s == null || s.isEmpty()) return;
        if (depth > MAX_DEPTH + 2) {
            addRun(out, style, s);
            return;
        }
        int i = 0;
        int n = s.length();
        StringBuilder plain = new StringBuilder();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < n
                    && Character.isLetter(s.charAt(i + 1))) {
                int j = i + 1;
                while (j < n && Character.isLetter(s.charAt(j))) j++;
                String cmd = s.substring(i + 1, j);
                String lower = cmd.toLowerCase(Locale.US);
                flushPlain(out, style, plain);
                if (lower.equals("frac") || lower.equals("dfrac")
                        || lower.equals("tfrac")) {
                    String[] groups = braceGroups(s, j, 2);
                    if (groups != null) {
                        Run num = style.copy();
                        num.sup = true;
                        num.scale *= 0.8f;
                        parseMath(groups[0], num, out, depth + 1);
                        addRun(out, style, "⁄");
                        Run den = style.copy();
                        den.sub = true;
                        den.scale *= 0.8f;
                        parseMath(groups[1], den, out, depth + 1);
                        i = Integer.parseInt(groups[2]);
                        continue;
                    }
                } else if (lower.equals("sqrt")) {
                    int k = j;
                    String index = null;
                    if (k < n && s.charAt(k) == '[') {
                        int end = s.indexOf(']', k);
                        if (end > k) {
                            index = s.substring(k + 1, end);
                            k = end + 1;
                        }
                    }
                    String[] groups = braceGroups(s, k, 1);
                    if (index != null && !index.trim().isEmpty()) {
                        Run idx = style.copy();
                        idx.sup = true;
                        idx.scale *= 0.75f;
                        parseMath(index, idx, out, depth + 1);
                    }
                    addRun(out, style, "√");
                    if (groups != null) {
                        String inner = groups[0].trim();
                        boolean simple = inner.length() <= 2
                                && inner.indexOf(' ') < 0;
                        if (!simple) addRun(out, style, "(");
                        parseMath(inner, style, out, depth + 1);
                        if (!simple) addRun(out, style, ")");
                        i = Integer.parseInt(groups[1]);
                        continue;
                    }
                    i = j;
                    continue;
                } else if (lower.equals("text") || lower.equals("mathrm")
                        || lower.equals("overline") || lower.equals("hat")
                        || lower.equals("vec") || lower.equals("bar")
                        || lower.equals("underline")
                        || lower.equals("mathbf") || lower.equals("mathit")) {
                    String[] groups = braceGroups(s, j, 1);
                    if (groups != null) {
                        Run inner = style.copy();
                        if (lower.equals("mathbf")) inner.bold = true;
                        if (lower.equals("mathit")) inner.italic = true;
                        if (lower.equals("underline")) inner.underline = true;
                        parseInline(groups[0], inner, out, depth + 1);
                        i = Integer.parseInt(groups[1]);
                        continue;
                    }
                    i = j;
                    continue;
                } else if (lower.equals("left") || lower.equals("right")
                        || lower.equals("big") || lower.equals("bigg")) {
                    i = j; // sizing only: the bracket itself follows
                    continue;
                } else if (lower.equals("quad") || lower.equals("qquad")
                        || lower.equals("space")) {
                    addRun(out, style, "  ");
                    i = j;
                    continue;
                }
                String sym = mathSymbol(cmd);
                if (sym != null) {
                    addRun(out, style, sym);
                    i = j;
                    continue;
                }
                // unknown command: keep any {group} text, drop the name
                String[] groups = braceGroups(s, j, 1);
                if (groups != null) {
                    parseMath(groups[0], style, out, depth + 1);
                    i = Integer.parseInt(groups[1]);
                } else {
                    i = j;
                }
                continue;
            }
            if (c == '\\' && i + 1 < n) {
                char e = s.charAt(i + 1);
                if (e == ',' || e == ';' || e == ':' || e == ' ') {
                    plain.append(' ');
                    i += 2;
                    continue;
                }
                if (e == '%' || e == '{' || e == '}' || e == '$') {
                    plain.append(e);
                    i += 2;
                    continue;
                }
                i++; // stray backslash: skip it
                continue;
            }
            if ((c == '^' || c == '_') && i + 1 < n) {
                flushPlain(out, style, plain);
                Run script = style.copy();
                if (c == '^') script.sup = true;
                else script.sub = true;
                script.scale *= 0.78f;
                if (s.charAt(i + 1) == '{') {
                    int end = matchingBrace(s, i + 1);
                    if (end > i + 1) {
                        parseMath(s.substring(i + 2, end), script, out,
                                depth + 1);
                        i = end + 1;
                        continue;
                    }
                }
                // single token: digit run, or one letter/sign
                int j = i + 1;
                if (Character.isDigit(s.charAt(j))) {
                    while (j < n && Character.isDigit(s.charAt(j))) j++;
                } else {
                    j++;
                }
                parseMath(s.substring(i + 1, j), script, out, depth + 1);
                i = j;
                continue;
            }
            if (c == '{' || c == '}') {
                i++; // grouping only
                continue;
            }
            plain.append(c);
            i++;
        }
        flushPlain(out, style, plain);
    }

    /**
     * Reads up to count {..} groups starting at pos (spaces allowed
     * between). Returns the groups plus the end index as the last
     * element, or null when fewer than count groups are present.
     */
    private static String[] braceGroups(String s, int pos, int count) {
        String[] out = new String[count + 1];
        int i = pos;
        for (int g = 0; g < count; g++) {
            while (i < s.length() && s.charAt(i) == ' ') i++;
            if (i >= s.length() || s.charAt(i) != '{') return null;
            int end = matchingBrace(s, i);
            if (end < 0) return null;
            out[g] = s.substring(i + 1, end);
            i = end + 1;
        }
        out[count] = String.valueOf(i);
        return out;
    }

    // ------------------------------------------------------------ span output

    private static final int CACHE_MAX = 64;
    private static final Map<String, CharSequence> CACHE =
            new LinkedHashMap<String, CharSequence>(CACHE_MAX, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        Map.Entry<String, CharSequence> eldest) {
                    return size() > CACHE_MAX;
                }
            };

    /**
     * Rich text as Android spans for a TextView. baseColor is the
     * bubble's normal text colour; darkBg keeps named colours
     * readable. Results are cached, so list scrolling stays cheap.
     */
    public static CharSequence format(String text, int baseColor,
                                      boolean darkBg) {
        if (text == null) return "";
        String key = null;
        if (text.length() <= 12000) {
            key = (darkBg ? "d" : "l") + baseColor + "\n" + text;
            synchronized (CACHE) {
                CharSequence hit = CACHE.get(key);
                if (hit != null) return hit;
            }
        }
        SpannableStringBuilder sb = new SpannableStringBuilder();
        List<Line> lines = parseLines(text);
        for (int li = 0; li < lines.size(); li++) {
            Line line = lines.get(li);
            if (li > 0) sb.append('\n');
            int lineStart = sb.length();
            if (line.type == LINE_DIVIDER) {
                sb.append("────────");
                sb.setSpan(new ForegroundColorSpan(
                                adjustColor(0xFF9E9E9E, darkBg)),
                        lineStart, sb.length(),
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new AlignmentSpan.Standard(
                                Layout.Alignment.ALIGN_CENTER),
                        lineStart, sb.length(),
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            float lineScale = 1f;
            boolean lineBold = false;
            if (line.type == LINE_H1) {
                lineScale = 1.45f;
                lineBold = true;
            } else if (line.type == LINE_H2) {
                lineScale = 1.28f;
                lineBold = true;
            } else if (line.type == LINE_H3) {
                lineScale = 1.14f;
                lineBold = true;
            } else if (line.type == LINE_MATH) {
                lineScale = 1.12f;
            }
            if (line.type == LINE_BULLET) sb.append("•  ");
            else if (line.type == LINE_NUMBERED) {
                sb.append(line.prefix).append("  ");
            }
            for (Run run : line.runs) {
                int start = sb.length();
                sb.append(run.text);
                int end = sb.length();
                if (end <= start) continue;
                boolean bold = run.bold || lineBold;
                boolean italic = run.italic || line.type == LINE_QUOTE;
                if (bold && italic) {
                    sb.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else if (bold) {
                    sb.setSpan(new StyleSpan(Typeface.BOLD), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else if (italic) {
                    sb.setSpan(new StyleSpan(Typeface.ITALIC), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (run.strike) {
                    sb.setSpan(new StrikethroughSpan(), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (run.underline) {
                    sb.setSpan(new UnderlineSpan(), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (run.mono || line.type == LINE_CODE) {
                    sb.setSpan(new TypefaceSpan("monospace"), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                float scale = run.scale * lineScale;
                if (Math.abs(scale - 1f) > 0.01f) {
                    sb.setSpan(new RelativeSizeSpan(scale), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                int color = run.color != 0
                        ? adjustColor(run.color, darkBg) : baseColor;
                if (color != 0) {
                    sb.setSpan(new ForegroundColorSpan(color), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (run.highlight) {
                    sb.setSpan(new BackgroundColorSpan(
                                    darkBg ? 0xFF6D5A00 : 0xFFFFF59D),
                            start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else if (line.type == LINE_CODE) {
                    sb.setSpan(new BackgroundColorSpan(
                                    darkBg ? 0xFF333333 : 0xFFEEEEEE),
                            start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (run.sup) {
                    sb.setSpan(new SuperscriptSpan(), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (run.sub) {
                    sb.setSpan(new SubscriptSpan(), start, end,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            int lineEnd = sb.length();
            if (lineEnd > lineStart) {
                if (line.type == LINE_BULLET
                        || line.type == LINE_NUMBERED
                        || line.type == LINE_QUOTE
                        || line.type == LINE_CODE) {
                    sb.setSpan(new LeadingMarginSpan.Standard(28, 28),
                            lineStart, lineEnd,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                if (line.type == LINE_MATH) {
                    sb.setSpan(new AlignmentSpan.Standard(
                                    Layout.Alignment.ALIGN_CENTER),
                            lineStart, lineEnd,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
        }
        if (key != null) {
            synchronized (CACHE) {
                CACHE.put(key, sb);
            }
        }
        return sb;
    }

    /** Readable plain text: markers gone, maths as unicode (x² style
     *  via super/subscript characters where the run was a script). */
    public static String toPlain(String text) {
        if (text == null) return "";
        StringBuilder b = new StringBuilder();
        List<Line> lines = parseLines(text);
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (i > 0) b.append('\n');
            if (line.type == LINE_DIVIDER) {
                b.append("---");
                continue;
            }
            if (line.type == LINE_BULLET) b.append("- ");
            else if (line.type == LINE_NUMBERED) {
                b.append(line.prefix).append(' ');
            }
            for (Run r : line.runs) {
                if (r.sup) b.append(scriptChars(r.text, true));
                else if (r.sub) b.append(scriptChars(r.text, false));
                else b.append(r.text);
            }
        }
        return b.toString().trim();
    }

    private static String scriptChars(String s, boolean sup) {
        String from = sup ? "0123456789+-=()nx" : "0123456789+-=()aeox";
        String to = sup ? "⁰¹²³⁴⁵⁶⁷⁸⁹⁺⁻⁼⁽⁾ⁿˣ" : "₀₁₂₃₄₅₆₇₈₉₊₋₌₍₎ₐₑₒₓ";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            int at = from.indexOf(s.charAt(i));
            if (at >= 0) b.append(to.charAt(at));
            else if (sup) b.append('^').append(s.charAt(i));
            else b.append('_').append(s.charAt(i));
        }
        return b.toString();
    }

    // ---------------------------------------------------------------- speech

    /**
     * Text for the TTS engine: ALL formatting markers removed and
     * maths spoken in words. VoiceEngine runs every utterance
     * through this, so markdown is never read aloud.
     */
    public static String toSpeech(String text) {
        if (text == null) return "";
        String s = text;
        // maths segments first, while the $ markers still delimit them
        s = replaceMathSegments(s, "$$", "$$");
        s = replaceMathSegments(s, "\\[", "\\]");
        s = replaceMathSegments(s, "\\(", "\\)");
        s = replaceMathSegments(s, "$", "$");
        // bare \frac{..}{..} / \sqrt{..} without dollars
        s = replaceBareMathCommands(s);
        // Lines: drop heading/bullet/quote/code markers, keep words.
        // v0.4.2.0: visual wrap lines (PDF pages, wrapped notes) are
        // joined with a SPACE, not ". " - a full stop mid-sentence
        // made TTS pause/skip. A sentence break is added only before
        // headings/list items or after terminal punctuation.
        StringBuilder b = new StringBuilder();
        boolean prevWasHeading = false;
        for (String rawLine : s.split("\n", -1)) {
            String line = rawLine.trim();
            if (line.startsWith("```")) continue;
            boolean heading = line.startsWith("#");
            while (line.startsWith("#")) line = line.substring(1).trim();
            if (line.startsWith(">")) line = line.substring(1).trim();
            boolean listItem = isBullet(line);
            if (listItem) line = line.substring(2).trim();
            String num = numberedPrefix(line);
            if (num != null) {
                listItem = true;
                line = line.substring(num.length()).trim();
            }
            if (isDivider(line)) continue;
            if (!line.isEmpty()) {
                if (b.length() > 0) {
                    char last = b.charAt(b.length() - 1);
                    boolean terminal = last == '.' || last == '!'
                            || last == '?' || last == '\u0964'
                            || last == ':' || last == ';';
                    if (heading || listItem || prevWasHeading || terminal) {
                        if (!terminal) b.append('.');
                        b.append(' ');
                    } else {
                        b.append(' ');
                    }
                }
                b.append(line);
                prevWasHeading = heading;
            }
        }
        s = b.toString();
        // tags and emphasis markers: keep the words inside
        s = s.replaceAll("\\[/?[a-zA-Z][a-zA-Z0-9]*(=[^\\]]*)?\\]", " ");
        s = s.replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1");
        s = s.replace("**", "").replace("__", "").replace("~~", "")
                .replace("==", "").replace("`", "");
        s = s.replaceAll("(?<![A-Za-z0-9])\\*([^*]+)\\*", "$1");
        s = s.replaceAll("(?<![A-Za-z0-9])_([^_]+)_(?![A-Za-z0-9])", "$1");
        // any markdown that survived (PDF text layers often carry
        // literal markers): never read symbols aloud
        s = s.replaceAll("\\|\\s*:?-{2,}:?\\s*(?=\\|)", " ");
        s = s.replace("|", ", ").replace("*", " ").replace("#", " ")
                .replace("~", " ").replace("\\", " ");
        s = s.replaceAll("(?<=[A-Za-z0-9])_(?=[A-Za-z0-9])", " ");
        // remaining super/subscripts and symbols, in words
        s = speakScripts(s);
        s = speakSymbols(s);
        // emojis and pictographs: TTS would read their names aloud
        s = stripEmoji(s);
        s = s.replaceAll("\\s+", " ").trim();
        s = s.replaceAll("(\\.\\s*){2,}", ". ");
        return s;
    }

    private static String replaceMathSegments(String s, String open,
                                              String close) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (true) {
            int start = s.indexOf(open, i);
            if (start < 0) break;
            int end = s.indexOf(close, start + open.length());
            if (end <= start + open.length()) break;
            if ("$".equals(open) && end + 1 < s.length()
                    && Character.isDigit(s.charAt(end + 1))) {
                // money, not maths ("$5 and $10"): keep literal
                out.append(s, i, start + open.length());
                i = start + open.length();
                continue;
            }
            out.append(s, i, start);
            out.append(' ')
                    .append(speakMath(s.substring(
                            start + open.length(), end)))
                    .append(' ');
            i = end + close.length();
        }
        out.append(s.substring(i));
        return out.toString();
    }

    private static String replaceBareMathCommands(String s) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            if (s.charAt(i) == '\\' && i + 1 < s.length()
                    && Character.isLetter(s.charAt(i + 1))) {
                int end = mathCommandEnd(s, i);
                if (end > i) {
                    out.append(' ')
                            .append(speakMath(s.substring(i, end)))
                            .append(' ');
                    i = end;
                    continue;
                }
            }
            out.append(s.charAt(i));
            i++;
        }
        return out.toString();
    }

    /** One maths fragment in spoken words. */
    static String speakMath(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder();
        int i = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < n
                    && Character.isLetter(s.charAt(i + 1))) {
                int j = i + 1;
                while (j < n && Character.isLetter(s.charAt(j))) j++;
                String cmd = s.substring(i + 1, j);
                String lower = cmd.toLowerCase(Locale.US);
                if (lower.equals("frac") || lower.equals("dfrac")
                        || lower.equals("tfrac")) {
                    String[] g = braceGroups(s, j, 2);
                    if (g != null) {
                        out.append(' ').append(speakMath(g[0]))
                                .append(" by ").append(speakMath(g[1]))
                                .append(' ');
                        i = Integer.parseInt(g[2]);
                        continue;
                    }
                } else if (lower.equals("sqrt")) {
                    int k = j;
                    String index = null;
                    if (k < n && s.charAt(k) == '[') {
                        int end = s.indexOf(']', k);
                        if (end > k) {
                            index = s.substring(k + 1, end);
                            k = end + 1;
                        }
                    }
                    String[] g = braceGroups(s, k, 1);
                    if (index != null && index.trim().equals("3")) {
                        out.append(" cube root of ");
                    } else if (index != null
                            && !index.trim().isEmpty()) {
                        out.append(' ').append(speakMath(index))
                                .append(" root of ");
                    } else {
                        out.append(" square root of ");
                    }
                    if (g != null) {
                        out.append(speakMath(g[0])).append(' ');
                        i = Integer.parseInt(g[1]);
                    } else {
                        i = j;
                    }
                    continue;
                } else if (lower.equals("text") || lower.equals("mathrm")
                        || lower.equals("mathbf") || lower.equals("mathit")
                        || lower.equals("overline") || lower.equals("hat")
                        || lower.equals("vec") || lower.equals("bar")) {
                    String[] g = braceGroups(s, j, 1);
                    if (g != null) {
                        out.append(' ').append(g[0]).append(' ');
                        i = Integer.parseInt(g[1]);
                        continue;
                    }
                    i = j;
                    continue;
                }
                String word = mathWord(cmd);
                if (word != null) out.append(' ').append(word).append(' ');
                i = j;
                continue;
            }
            if (c == '^' || c == '_') {
                String inner;
                int next;
                if (i + 1 < n && s.charAt(i + 1) == '{') {
                    int end = matchingBrace(s, i + 1);
                    if (end < 0) {
                        i++;
                        continue;
                    }
                    inner = s.substring(i + 2, end);
                    next = end + 1;
                } else if (i + 1 < n) {
                    int j = i + 1;
                    if (Character.isDigit(s.charAt(j))) {
                        while (j < n && Character.isDigit(s.charAt(j))) j++;
                    } else {
                        j++;
                    }
                    inner = s.substring(i + 1, j);
                    next = j;
                } else {
                    break;
                }
                if (c == '^') {
                    String t = inner.trim();
                    if (t.equals("2")) out.append(" squared ");
                    else if (t.equals("3")) out.append(" cubed ");
                    else {
                        out.append(" to the power ")
                                .append(speakMath(inner)).append(' ');
                    }
                } else {
                    out.append(" sub ").append(speakMath(inner)).append(' ');
                }
                i = next;
                continue;
            }
            if (c == '{' || c == '}') {
                i++;
                continue;
            }
            out.append(c);
            i++;
        }
        return speakSymbols(out.toString().replace("/", " by "))
                .replaceAll("\\s+", " ").trim();
    }

    private static String mathWord(String cmd) {
        String lower = cmd.toLowerCase(Locale.US);
        if (lower.equals("times")) return "times";
        if (lower.equals("div")) return "divided by";
        if (lower.equals("pm")) return "plus or minus";
        if (lower.equals("leq") || lower.equals("le")) {
            return "less than or equal to";
        }
        if (lower.equals("geq") || lower.equals("ge")) {
            return "greater than or equal to";
        }
        if (lower.equals("neq") || lower.equals("ne")) {
            return "not equal to";
        }
        if (lower.equals("approx")) return "approximately equal to";
        if (lower.equals("infty")) return "infinity";
        if (lower.equals("cdot")) return "times";
        if (lower.equals("degree") || lower.equals("circ")) return "degrees";
        if (lower.equals("angle")) return "angle";
        if (lower.equals("triangle")) return "triangle";
        if (lower.equals("perp")) return "perpendicular to";
        if (lower.equals("parallel")) return "parallel to";
        if (lower.equals("in")) return "belongs to";
        if (lower.equals("notin")) return "does not belong to";
        if (lower.equals("cup")) return "union";
        if (lower.equals("cap")) return "intersection";
        if (lower.equals("subset")) return "is a subset of";
        if (lower.equals("emptyset")) return "empty set";
        if (lower.equals("forall")) return "for all";
        if (lower.equals("exists")) return "there exists";
        if (lower.equals("therefore")) return "therefore";
        if (lower.equals("because")) return "because";
        if (lower.equals("propto")) return "proportional to";
        if (lower.equals("rightarrow")) return "leads to";
        if (lower.equals("leftarrow")) return "comes from";
        if (lower.equals("sum")) return "sum of";
        if (lower.equals("prod")) return "product of";
        if (lower.equals("int")) return "integral of";
        if (lower.equals("partial")) return "partial";
        if (lower.equals("left") || lower.equals("right")
                || lower.equals("quad") || lower.equals("qquad")) {
            return "";
        }
        // Greek letters are spoken by name
        String[] greek = {"alpha", "beta", "gamma", "delta", "epsilon",
                "theta", "lambda", "mu", "pi", "rho", "sigma", "tau",
                "phi", "omega"};
        for (String g : greek) {
            if (g.equals(lower)) return g;
        }
        return null;
    }

    private static String speakScripts(String s) {
        s = s.replace("²", " squared ").replace("³", " cubed ")
                .replace("¹", " ").replace("⁰", " to the power 0 ")
                .replace("⁴", " to the power 4 ")
                .replace("⁵", " to the power 5 ")
                .replace("⁶", " to the power 6 ")
                .replace("⁷", " to the power 7 ")
                .replace("⁸", " to the power 8 ")
                .replace("⁹", " to the power 9 ")
                .replace("ⁿ", " to the power n ")
                .replace("ˣ", " to the power x ");
        s = s.replaceAll("\\^\\{([^}]*)\\}", " to the power $1 ")
                .replaceAll("\\^2(?![0-9])", " squared ")
                .replaceAll("\\^3(?![0-9])", " cubed ")
                .replaceAll("\\^([0-9]+)", " to the power $1 ")
                .replaceAll("\\^([A-Za-z])", " to the power $1 ")
                .replaceAll("_\\{([^}]*)\\}", " sub $1 ")
                .replaceAll("(?<=[A-Za-z0-9])_([0-9]+)", " sub $1 ");
        // unicode subscripts: H₂O -> H sub 2 O
        String subs = "₀₁₂₃₄₅₆₇₈₉";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            int at = subs.indexOf(s.charAt(i));
            if (at >= 0) b.append(" sub ").append(at).append(' ');
            else b.append(s.charAt(i));
        }
        return b.toString();
    }

    private static String speakSymbols(String s) {
        return s.replace("√", " square root of ")
                .replace("π", " pi ").replace("θ", " theta ")
                .replace("α", " alpha ").replace("β", " beta ")
                .replace("γ", " gamma ").replace("δ", " delta ")
                .replace("Δ", " delta ").replace("λ", " lambda ")
                .replace("μ", " mu ").replace("σ", " sigma ")
                .replace("Σ", " sum of ").replace("φ", " phi ")
                .replace("ω", " omega ").replace("Ω", " omega ")
                .replace("×", " times ").replace("÷", " divided by ")
                .replace("⁄", " by ").replace("±", " plus or minus ")
                .replace("≤", " less than or equal to ")
                .replace("≥", " greater than or equal to ")
                .replace("≠", " not equal to ")
                .replace("≈", " approximately equal to ")
                .replace("∞", " infinity ").replace("°", " degrees ")
                .replace("∠", " angle ").replace("△", " triangle ")
                .replace("⊥", " perpendicular to ")
                .replace("∥", " parallel to ")
                .replace("∈", " belongs to ")
                .replace("∉", " does not belong to ")
                .replace("∪", " union ").replace("∩", " intersection ")
                .replace("⊂", " is a subset of ")
                .replace("∅", " empty set ")
                .replace("∀", " for all ").replace("∃", " there exists ")
                .replace("∴", " therefore ").replace("∵", " because ")
                .replace("∝", " proportional to ")
                .replace("→", " leads to ").replace("←", " comes from ")
                .replace("∫", " integral of ").replace("∂", " partial ")
                .replace("·", " times ").replace("′", " prime ")
                .replace("=", " equals ")
                .replace("+", " plus ")
                .replaceAll("(?<=[0-9)\\]])\\s*-\\s*(?=[0-9({\\[])", " minus ")
                .replaceAll("(?<=[0-9])\\s*/\\s*(?=[0-9])", " by ");
    }

    private static String stripEmoji(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c) && i + 1 < s.length()
                    && Character.isLowSurrogate(s.charAt(i + 1))) {
                i++; // skip the pair (emoji / pictograph)
                b.append(' ');
                continue;
            }
            if ((c >= 0x2600 && c <= 0x27BF) || c == 0xFE0F) {
                b.append(' ');
                continue;
            }
            b.append(c);
        }
        return b.toString();
    }

    private RichText() {
    }
}
