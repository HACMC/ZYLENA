package com.zylena.screenreader;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The text found in a picture of a printed page (a magazine, a book, a lesson), put in the order a person reads it: column
 * by column, a title across the columns first; words split at the end of a line joined again; the little footnote numbers
 * left out; and, on a page of print, what is not the article (the small print of a staff box or a list of references, web
 * addresses, the page's footer and number) left out. No Android here, so it is checked on the build machine (TextTests).
 */
final class PageLayout {
    private PageLayout() {
    }

    /** A line of text as the text recognition found it, with where it is in the picture. */
    static final class Line {
        final String text;
        final int l, t, r, b;

        Line(String text, int l, int t, int r, int b) {
            this.text = text;
            this.l = l;
            this.t = t;
            this.r = r;
            this.b = b;
        }

        int h() {
            return Math.max(1, b - t);
        }
    }

    /** A block of lines (about a paragraph) as found. */
    static final class Block {
        final List<Line> lines = new ArrayList<>();
        int l = Integer.MAX_VALUE, t = Integer.MAX_VALUE, r = Integer.MIN_VALUE, b = Integer.MIN_VALUE;

        Block add(Line x) {
            lines.add(x);
            l = Math.min(l, x.l);
            t = Math.min(t, x.t);
            r = Math.max(r, x.r);
            b = Math.max(b, x.b);
            return this;
        }

        int w() {
            return Math.max(1, r - l);
        }

        /** How big its letters are: the middle of its lines' heights. */
        int lineH() {
            List<Integer> hs = new ArrayList<>();
            for (Line x : lines) hs.add(x.h());
            hs.sort(Integer::compare);
            return hs.isEmpty() ? 1 : hs.get(hs.size() / 2);
        }

        /**
         * Its lines as one text, a word split at a line's end joined again. A line that starts an item of a list
         * ("March-April: Breaking Ground", "• …", "2. …") starts a line of its own (a new line in the text), so the items
         * are not read as one sentence.
         */
        String text() {
            StringBuilder sb = new StringBuilder();
            for (Line x : lines) {
                String t = x.text.trim();
                if (sb.length() > 0 && ITEM.matcher(t).find() && sb.charAt(sb.length() - 1) != '-') sb.append('\n');
                join(sb, t);
            }
            return sb.toString();
        }
    }

    private static final Pattern ITEM = Pattern.compile("^(?:[\u2022\u25AA\u25CF\u2013\u2014*\\-]\\s|\\d{1,2}[.)]\\s|\\p{Lu}[\\p{L}\\-\u2013 ]{0,30}:(?:\\s|$))");

    /** A paragraph to read, and where it is in the picture. */
    static final class Para {
        String text;
        int l, t, r, b;
    }

    /** Adds a piece of text after what is there: "artifi-" and "cial" become "artificial"; otherwise with a space. */
    static void join(StringBuilder sb, String next) {
        if (next.isEmpty()) return;
        int n = sb.length();
        if (n == 0) {
            sb.append(next);
            return;
        }
        // A hyphen at the end of a line, after a letter, with the word going on in small letters: one word split in two.
        // ("Seventh-" then "day" stays "Seventh-day": a hyphen after a capitalised part is kept, see keepsHyphen.)
        if (n >= 2 && sb.charAt(n - 1) == '-' && Character.isLetter(sb.charAt(n - 2)) && Character.isLowerCase(next.charAt(0))) {
            if (keepsHyphen(sb, next)) sb.append(next);
            else {
                sb.setLength(n - 1);
                sb.append(next);
            }
            return;
        }
        if (Character.isWhitespace(sb.charAt(n - 1))) sb.append(next);
        else sb.append(' ').append(next);
    }

    /** Words that are written with a hyphen anyway (pag-aaral, Seventh-day, self-, well-): the hyphen stays. */
    private static boolean keepsHyphen(StringBuilder sb, String next) {
        int s = sb.length() - 2;
        while (s >= 0 && Character.isLetter(sb.charAt(s))) s--;
        String before = sb.substring(s + 1, sb.length() - 1).toLowerCase(java.util.Locale.ROOT);
        String after = next.split("[^\\p{L}]", 2)[0].toLowerCase(java.util.Locale.ROOT);
        if (before.isEmpty()) return true;
        if (Character.isUpperCase(sb.charAt(s + 1))) return true; // Seventh-day, Editor-in-Chief
        // Tagalog: "pag-", "mag-", "nag-", "ika-", "maka-", "pa-" before a vowel are written with the hyphen.
        if (before.matches("pag|mag|nag|pinag|ipag|ika|maka|naka|paka|tag|mang|nang|pang") && !after.isEmpty()
                && "aeiou".indexOf(after.charAt(0)) >= 0) return true;
        // English: "self-", "well-", "non-", "co-", "ex-", "re-" before a vowel.
        return before.matches("self|well|non|ex|co|half|all|long|short|high|low|full|part|cross|post|pre|re|anti|multi|semi")
                && after.length() > 2;
    }

    // A footnote's number stuck to the end of a sentence or word: "brainrot.1", "harmful.4", "views.²". Not a verse
    // ("John 8:32" has a colon and a space before it), nor a year or a number of its own.
    private static final Pattern NOTE = Pattern.compile("(?<=[\\p{L}\\)])([.,;!?”\"]?)(?:[0-9]{1,2}|[¹²³⁰-⁹]+)(?=[\\s)”\"]|$)");

    /** The little footnote numbers left out. */
    static String dropNotes(String t) {
        return NOTE.matcher(t).replaceAll("$1");
    }

    private static final Pattern WEB = Pattern.compile("(?i)https?://|www\\.|\\.(com|org|net|ph|gov|edu)(/|\\b)");
    private static final Pattern PAGE_NO = Pattern.compile("^\\s*\\d{1,4}\\s*$");
    private static final Pattern FOOTER = Pattern.compile("(?i)^.{0,60}\\|\\s*.{0,40}\\b(19|20)\\d\\d\\b.{0,8}$|^.{0,40}\\b(january|february|march|april|may|june|july|august|september|october|november|december|enero|pebrero|marso|abril|mayo|hunyo|hulyo|agosto|setyembre|oktubre|nobyembre|disyembre)\\b.{0,25}\\b(19|20)\\d\\d\\s*\\d{0,4}$");
    private static final Pattern REFS = Pattern.compile("(?i)^(references|sources|notes|endnotes|bibliography|mga sanggunian|sanggunian|talababa)\\b.{0,20}$");

    /**
     * The page's text in reading order. print: a page of print (many lines of the same size of letter): what is not the
     * article is left out; otherwise (a picture with a few words) everything found is kept, only ordered.
     */
    static List<Para> order(List<Block> found) {
        List<Block> blocks = new ArrayList<>();
        for (Block b : found) if (!b.lines.isEmpty() && !b.text().trim().isEmpty()) blocks.add(b);
        if (blocks.isEmpty()) return new ArrayList<>();
        int body = bodyLineH(blocks);
        int bodyLines = 0;
        for (Block b : blocks) if (Math.abs(b.lineH() - body) <= body / 5) bodyLines += b.lines.size();
        boolean print = bodyLines >= 12;

        // A big first letter (a drop cap: "A" beside "2025 study reveals…"): put in front of the text beside it.
        List<Block> caps = new ArrayList<>();
        for (Block b : blocks) {
            String t = b.text().trim();
            if (t.length() == 1 && Character.isLetter(t.charAt(0)) && Character.isUpperCase(t.charAt(0)) && b.lineH() > body * 3 / 2) {
                Block next = null;
                for (Block o : blocks) {
                    int ol = o.lines.get(0).l; // (its first line starts beside the letter; the lines under it start further left)
                    if (o == b || ol < b.r - b.w() / 2 || ol > b.r + body * 3) continue;
                    if (o.t > b.b || o.b < b.t) continue;
                    if (next == null || o.t < next.t) next = o;
                }
                if (next != null && !next.lines.isEmpty()) {
                    Line f = next.lines.get(0);
                    next.lines.set(0, new Line(t + " " + f.text, Math.min(b.l, f.l), f.t, f.r, f.b));
                    next.l = Math.min(next.l, b.l);
                    caps.add(b);
                }
            }
        }
        blocks.removeAll(caps);

        if (print) {
            List<Block> keep = new ArrayList<>();
            for (Block b : blocks) {
                String t = b.text().trim();
                if (PAGE_NO.matcher(t).matches()) continue;          // the page's number
                if (FOOTER.matcher(t).find() && b.lines.size() <= 2) continue; // "Health & Home | January–February 2026"
                if (WEB.matcher(t).find() && t.length() < 400) continue; // a reference, an address, a web page
                if (b.lineH() < body * 3 / 4) continue;              // the small print: a staff box, the publisher's notice
                keep.add(b);
            }
            blocks = keep;
        }
        if (blocks.isEmpty()) return new ArrayList<>();

        // The columns: where the narrow blocks sit across the page. A block wider than a column (a title over two
        // columns) divides the page into bands, read one after another; in each band, column by column.
        int left = Integer.MAX_VALUE, right = Integer.MIN_VALUE;
        for (Block b : blocks) {
            left = Math.min(left, b.l);
            right = Math.max(right, b.r);
        }
        int width = Math.max(1, right - left);
        List<int[]> cols = new ArrayList<>(); // {left, right}
        List<Block> narrow = new ArrayList<>(blocks);
        narrow.sort(Comparator.comparingInt(x -> x.l));
        for (Block b : narrow) {
            // Only the article's own text shows where the columns are: a title in big letters can stand over two of them.
            if (b.w() > width * 6 / 10 || b.lines.size() < 2 || Math.abs(b.lineH() - body) > body / 4) continue;
            int[] hit = null;
            for (int[] c : cols) if (overlap(b.l, b.r, c[0], c[1]) > Math.min(b.w(), c[1] - c[0]) / 2) hit = c;
            if (hit == null) cols.add(new int[]{b.l, b.r});
            else {
                hit[0] = Math.min(hit[0], b.l);
                hit[1] = Math.max(hit[1], b.r);
            }
        }
        // (Columns that grew into one another are one.)
        cols.sort(Comparator.comparingInt(c -> c[0]));
        for (int i = 0; i + 1 < cols.size(); ) {
            int[] a = cols.get(i), c = cols.get(i + 1);
            if (overlap(a[0], a[1], c[0], c[1]) > Math.min(a[1] - a[0], c[1] - c[0]) / 3) {
                a[1] = Math.max(a[1], c[1]);
                cols.remove(i + 1);
            } else i++;
        }

        // A column is a real one only with a good part of the page's text in it: a short line set to the right (a name
        // under a quotation, a page number) is not a column of its own.
        int top = Integer.MAX_VALUE, bottom = Integer.MIN_VALUE;
        for (Block b : blocks) {
            top = Math.min(top, b.t);
            bottom = Math.max(bottom, b.b);
        }
        int height = Math.max(1, bottom - top);
        if (cols.size() >= 2) {
            List<int[]> real = new ArrayList<>();
            for (int[] c : cols) {
                int tall = 0;
                for (Block b : blocks) if (b.w() <= width * 6 / 10 && column(b, cols) == c) tall += b.b - b.t;
                if (tall >= height / 4) real.add(c);
            }
            cols = real;
        }

        List<Block> orderd = new ArrayList<>();
        if (cols.size() < 2) {
            orderd.addAll(blocks);
            orderd.sort((x, y) -> Math.abs(x.t - y.t) > body / 2 ? Integer.compare(x.t, y.t) : Integer.compare(x.l, y.l));
        } else {
            List<Block> spans = new ArrayList<>();
            for (Block b : blocks) {
                int over = 0;
                for (int[] c : cols) if (overlap(b.l, b.r, c[0], c[1]) > Math.min(b.w(), c[1] - c[0]) / 4) over++;
                if (over >= 2) spans.add(b);
            }
            spans.sort(Comparator.comparingInt(x -> x.t));
            int from = Integer.MIN_VALUE;
            for (int s = 0; s <= spans.size(); s++) {
                int to = s < spans.size() ? spans.get(s).t : Integer.MAX_VALUE;
                for (int[] c : cols) {
                    List<Block> in = new ArrayList<>();
                    for (Block b : blocks) {
                        if (spans.contains(b)) continue;
                        // On a page of print, a block beside all the columns (a magazine's name in its staff box) is not
                        // part of the article.
                        if (print && outside(b, cols)) continue;
                        int mid = (b.t + b.b) / 2;
                        if (mid < from || mid >= to) continue;
                        if (column(b, cols) != c) continue;
                        in.add(b);
                    }
                    in.sort(Comparator.comparingInt(x -> x.t));
                    orderd.addAll(in);
                }
                if (s < spans.size()) {
                    orderd.add(spans.get(s));
                    from = spans.get(s).b;
                }
            }
        }

        // A list of references: from its heading on, the rest of that column is left out.
        List<Para> out = new ArrayList<>();
        int[] refsCol = null;
        int refsFrom = Integer.MAX_VALUE;
        for (Block b : orderd) {
            String t = b.text().trim();
            if (print && REFS.matcher(t).matches()) {
                refsCol = cols.size() < 2 ? null : column(b, cols);
                refsFrom = b.t;
                continue;
            }
            if (refsFrom != Integer.MAX_VALUE && b.t >= refsFrom && (refsCol == null || column(b, cols) == refsCol)) continue;
            t = dropNotes(t);
            Para last = out.isEmpty() ? null : out.get(out.size() - 1);
            // A paragraph that goes on in the next column (no full stop at the end, a small letter next): one paragraph.
            if (last != null && !endsSentence(last.text) && !t.isEmpty() && Character.isLowerCase(t.charAt(0))) {
                StringBuilder sb = new StringBuilder(last.text);
                join(sb, t);
                last.text = sb.toString();
                last.l = Math.min(last.l, b.l);
                last.r = Math.max(last.r, b.r);
                last.b = Math.max(last.b, b.b);
                continue;
            }
            Para p = new Para();
            p.text = t;
            p.l = b.l;
            p.t = b.t;
            p.r = b.r;
            p.b = b.b;
            out.add(p);
        }
        return out;
    }

    private static boolean endsSentence(String t) {
        String s = t.trim();
        if (s.isEmpty()) return true;
        char c = s.charAt(s.length() - 1);
        return ".!?:”\"')]’".indexOf(c) >= 0;
    }

    private static boolean outside(Block b, List<int[]> cols) {
        for (int[] c : cols) if (overlap(b.l, b.r, c[0], c[1]) > 0) return false;
        return true;
    }

    /** The column a block is in: the one it overlaps most, else the nearest. */
    private static int[] column(Block b, List<int[]> cols) {
        int[] best = null;
        int most = 0;
        for (int[] c : cols) {
            int o = overlap(b.l, b.r, c[0], c[1]);
            if (o > most) {
                most = o;
                best = c;
            }
        }
        if (best != null) return best;
        int near = Integer.MAX_VALUE;
        for (int[] c : cols) {
            int d = Math.min(Math.abs(b.l - c[1]), Math.abs(c[0] - b.r));
            if (d < near) {
                near = d;
                best = c;
            }
        }
        return best;
    }

    private static int overlap(int a0, int a1, int b0, int b1) {
        return Math.max(0, Math.min(a1, b1) - Math.max(a0, b0));
    }

    /** The size of the article's letters: the line height most of the letters on the page are written in. */
    private static int bodyLineH(List<Block> blocks) {
        java.util.Map<Integer, Integer> letters = new java.util.HashMap<>();
        for (Block b : blocks)
            for (Line x : b.lines) {
                int h = Math.max(1, Math.round(x.h() / 4f)); // (in steps of 4 px, so small differences count as one size)
                letters.merge(h, x.text.length(), Integer::sum);
            }
        int best = 1, most = -1;
        for (java.util.Map.Entry<Integer, Integer> e : letters.entrySet()) {
            if (e.getValue() > most) {
                most = e.getValue();
                best = e.getKey();
            }
        }
        return best * 4;
    }
}
