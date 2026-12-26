package com.zylena.screenreader;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Which part of a Tagalog word is said stronger, without internet: about 25,800 words from Wiktionary (assets/words/tl_stress.dat,
 * CC BY-SA 4.0), each with the stressed syllable counted from the end ("propesiya 2" is pro-pe-SI-ya). Used to suggest ways
 * to say a word; it changes the reading only when "Say words by the dictionary" is switched on (see mark).
 */
final class Stress {
    private Stress() {
    }

    /** What is known about a word. from: the stressed syllable counted from the end (1 = last); two when the word has two meanings. */
    static final class Found {
        final String root; // the word looked up: the same word, or its root when the word itself isn't listed
        final boolean sure; // listed itself, not worked out from its root
        final int[] from;

        Found(String root, boolean sure, int[] from) {
            this.root = root;
            this.sure = sure;
            this.from = from;
        }
    }

    private static volatile Map<String, String> words;
    /** Listed words that are everywhere in the Tagalog Bible: the phone's voice says these right already. */
    private static volatile java.util.Set<String> common = new java.util.HashSet<>();

    static boolean ready() {
        return words != null;
    }

    /** Reads the list ("word 2" a line; "word 21" has two ways, the usual one first). */
    static void load(InputStream in) throws java.io.IOException {
        Map<String, String> m = new HashMap<>(40000);
        java.util.Set<String> often = new java.util.HashSet<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                int sp = line.indexOf(' ');
                if (sp <= 0) continue;
                String d = line.substring(sp + 1).trim();
                if (d.endsWith("c")) {
                    often.add(line.substring(0, sp));
                    d = d.substring(0, d.length() - 1);
                }
                m.put(line.substring(0, sp), d);
            }
        }
        common = often;
        words = m;
    }

    /** Loaded once, when a screen that suggests needs it (well under a second). */
    static synchronized void load(android.content.Context c) {
        if (words != null) return;
        try {
            load(new java.util.zip.GZIPInputStream(c.getAssets().open("words/tl_stress.dat")));
        } catch (Exception e) {
            Logs.d(c, "the Tagalog stress list could not be read: " + e);
        }
    }

    private static boolean vowel(char c) {
        return "aeiouAEIOU".indexOf(c) >= 0;
    }

    static int vowels(String w) {
        int n = 0;
        for (int i = 0; i < w.length(); i++) if (vowel(w.charAt(i))) n++;
        return n;
    }

    // (Endings, -in and -an, are not taken off: they often move the stress. Checked on the 3,400 listed words with these
    // beginnings: the root's stress is the word's 87 times in 100.)
    private static final String[] BEFORE = {"", "makapag", "nakapag", "pinagka", "magpa", "nagpa", "pagpa", "magka", "nagka", "pagka",
            "nagsi", "magsi", "nangag", "mangag", "nanga", "manga", "ipang", "ipina", "isina", "ikina", "maka", "naka", "paka", "ipag",
            "pinag", "mapag", "napag", "mang", "nang", "pang", "mapa", "napa", "sang", "taga", "pina", "kina", "mag", "nag", "pag", "man",
            "nan", "pan", "mam", "nam", "pam", "ipa", "ini", "ika", "ma", "na", "ka", "pa", "in", "i"};

    /** What is known about this word, or null. */
    static Found find(String word) {
        Map<String, String> m = words;
        if (m == null || word == null) return null;
        String w = word.trim().toLowerCase(Locale.ROOT);
        if (w.length() < 3 || vowels(w) < 2 || !w.matches("[a-z\u00F1]+")) return null;
        List<String> forms = new ArrayList<>();
        forms.add(w);
        // The joining "-ng" and "-g" ("ilawang", "bumangong") leave the stress where it was.
        if (w.endsWith("ng") && w.length() > 4) {
            if (vowel(w.charAt(w.length() - 3))) forms.add(w.substring(0, w.length() - 2));
            forms.add(w.substring(0, w.length() - 1));
        }
        if (m.containsKey(w)) return new Found(w, true, digits(m.get(w), vowels(w)));
        // "ating" is atin (our), and ati is a word too: every way is given, the one that ends in "n" first.
        String listed = null, ways = "";
        for (int i = forms.size() - 1; i > 0; i--) {
            String d = m.get(forms.get(i));
            if (d == null) continue;
            if (listed == null) listed = forms.get(i);
            for (char c : d.toCharArray()) if (ways.indexOf(c) < 0 && ways.length() < 2) ways += c;
        }
        if (listed != null) return new Found(listed, true, digits(ways, vowels(w)));
        // From its root. "bumangong" can be bumangon (bangon, to rise) or bumango (bango, fragrance): both are given when their
        // stress differs, the one that ends in "n" first.
        if (forms.size() > 1) java.util.Collections.reverse(forms);
        String root = null;
        int[] from = new int[0];
        for (String f : forms) {
            String r = rootOf(f, m);
            if (r == null) continue;
            int[] d = digits(m.get(r), vowels(w));
            if (d.length == 0 || from.length > 0 && from[0] == d[0]) continue;
            root = root == null ? r : root + "\" or \"" + r;
            from = from.length == 0 ? new int[]{d[0]} : new int[]{from[0], d[0]};
            if (from.length == 2) break;
        }
        return root == null ? null : new Found(root, false, from);
    }

    private static String rootOf(String f, Map<String, String> m) {
        for (String b : BEFORE) {
            if (!f.startsWith(b) || f.length() - b.length() < 3) continue;
            for (String r : roots(f.substring(b.length()))) if (r.length() >= 4 && !r.equals(f) && m.containsKey(r)) return r;
        }
        return null;
    }

    private static int[] digits(String s, int max) {
        int n = 0;
        int[] out = new int[s.length()];
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) - '0' <= max) out[n++] = s.charAt(i) - '0';
        return java.util.Arrays.copyOf(out, n);
    }

    /** "bumangon": bumangon, bangon (without the -um-); "babaling": babaling, baling (the first part said twice). */
    private static List<String> roots(String x) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String y : new String[]{x, x.replaceFirst("^(ng|[^aeiou]|)(?:um|in)(?=[aeiou])", "$1")}) {
            out.add(y);
            java.util.regex.Matcher d = java.util.regex.Pattern.compile("^((?:ng|[^aeiou])?[aeiou])\\1").matcher(y);
            if (d.find()) out.add(y.substring(d.group(1).length()));
        }
        return new ArrayList<>(out);
    }

    /** The word in syllables, every vowel one: "maaga" is ma, a, ga. */
    static List<String> parts(String w) {
        List<String> out = new ArrayList<>();
        int start = 0, last = -1; // last: the vowel of the syllable being built
        for (int i = 0; i < w.length(); i++) {
            if (!vowel(w.charAt(i))) continue;
            if (last >= 0) {
                int between = i - last - 1, cut = i; // vowel after vowel: cut between them
                if (between > 0) {
                    cut = i - 1; // the last consonant starts the new syllable, "ng" and "pr", "tr", "kl" together
                    String two = i >= 2 ? w.substring(i - 2, i).toLowerCase(Locale.ROOT) : "";
                    if (between >= 2 && (two.equals("ng") || two.matches("[bdgkpt]r|[bgkp]l|ts"))) cut = i - 2;
                }
                out.add(w.substring(start, cut));
                start = cut;
            }
            last = i;
        }
        out.add(w.substring(start));
        return out;
    }

    /** To read: "pro-pe-SI-ya", the strong part in capitals. */
    static String guide(String word, int from) {
        List<String> p = parts(word.toLowerCase(Locale.ROOT));
        int k = p.size() - from;
        if (k >= 0 && k < p.size()) p.set(k, p.get(k).toUpperCase(Locale.ROOT));
        return String.join("-", p);
    }

    /** For the voice: "propes\u00EDya", the strong vowel with the accent mark dictionaries write. */
    static String accent(String word, int from) {
        int seen = 0;
        for (int i = word.length() - 1; i >= 0; i--) {
            int v = "aeiouAEIOU".indexOf(word.charAt(i));
            if (v < 0 || ++seen != from) continue;
            return word.substring(0, i) + "\u00E1\u00E9\u00ED\u00F3\u00FA\u00C1\u00C9\u00CD\u00D3\u00DA".charAt(v) + word.substring(i + 1);
        }
        return word;
    }

    private static String ways(String word, Found f) {
        return guide(word, f.from[0]) + (f.from.length > 1 ? " or " + guide(word, f.from[1]) : "");
    }

    /** How the word is said now by a fix: the user's own ("My pronunciations"), else a built-in one; "" when it has none. */
    static String already(String word) {
        for (String[] p : TextPrep.userSay) if (p[0].equalsIgnoreCase(word)) return p[1];
        for (String[] p : TextPrep.VOICE_SAY) if (p[0].equalsIgnoreCase(word)) return p[1];
        return "";
    }

    private static final java.util.regex.Pattern PLAIN = java.util.regex.Pattern.compile("(?<![\\p{L}\\d'\u2019-])[a-z\u00F1]{4,}(?![\\p{L}\\d'\u2019-])");

    /**
     * For the phone's Tagalog voice, when "Say words by the dictionary" is on: the strong vowel of the less usual words marked ("panag\u00EDnip").
     * Left alone: names, words fixed before (built in or the user's), words that are everywhere (already said right), words with two ways
     * (which one is meant can't be told) and words only guessed from their root.
     */
    static String mark(String s) {
        if (words == null) return s;
        java.util.Set<String> fixed = new java.util.HashSet<>();
        for (List<String[]> l : java.util.Arrays.asList(TextPrep.userSay, java.util.Arrays.asList(TextPrep.VOICE_SAY)))
            for (String[] p : l) for (String x : p) for (String w : x.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) fixed.add(w);
        java.util.regex.Matcher m = PLAIN.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String w = m.group();
            if (fixed.contains(w)) continue;
            Found f = find(w);
            if (f == null || !f.sure || f.from.length != 1 || common.contains(f.root)) continue;
            m.appendReplacement(sb, accent(w, f.from[0]));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** One line about how the word is said, for the fix screen; "" when nothing is known. A fix comes before the dictionary. */
    static String line(String word) {
        String mine = already(word);
        if (!mine.isEmpty()) return "Fixed already: " + mine;
        Found f = find(word);
        if (f == null || f.from.length == 0) return "";
        if (!f.sure) return "Probably: " + ways(word, f) + " (from \"" + f.root + "\")";
        return "Dictionary: " + ways(word, f) + (f.from.length > 1 ? " (it depends on the meaning)" : "");
    }

    /** Up to max words of a text to look at first: the less usual ones (not listed themselves), then the longer ones. As {word, guide}. */
    static List<String[]> toCheck(String text, int max) {
        List<String[]> got = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String w : text.split("[^\\p{L}'\u2019-]+")) {
            if (vowels(w) < 3 || Character.isUpperCase(w.isEmpty() ? 'A' : w.charAt(0)) || !seen.add(w)) continue;
            if (!already(w).isEmpty()) continue; // fixed before: the owner's way stays
            Found f = find(w);
            if (f == null || f.from.length == 0) continue;
            got.add(new String[]{w, ways(w, f), f.sure ? "1" : "0"});
        }
        got.sort((a, b) -> !a[2].equals(b[2]) ? a[2].compareTo(b[2]) : b[0].length() - a[0].length());
        return got.size() > max ? new ArrayList<>(got.subList(0, max)) : got;
    }
}
