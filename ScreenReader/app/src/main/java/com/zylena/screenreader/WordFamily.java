package com.zylena.screenreader;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tagalog words come in families: saway, sumaway, sinaway, sasaway, nagsaway, magsasaway. The phone's voice says a whole
 * family wrong the same way, so a word fixed once (by the owner, or built in) is fixed in all its forms: the fix is taken
 * back to the root (sumaway "su-ma-wai" gives saway "sa-wai") and built forward into each form met (sinaway "sina-wai",
 * nagsaway "nag-sa-wai"). Only forms made at the front (a prefix, the first syllable said twice, -um- or -in- inside) and
 * the linker -ng / -g after: an ending (-in, -an) moves the stress, so those forms are left to the voice.
 */
final class WordFamily {
    private WordFamily() {
    }

    /** Words the phone's Tagalog voice said wrong, as the owner fixed them: built in for everyone. {word, said} */
    static final String[][] BUILT_IN = {
            {"ilawang", "i-la-wang"}, {"kondisyon", "kon-dis-yon"}, {"sumasa", "su-ma-sa"}, {"propesiya", "pro-pé-cia"},
            {"aagos", "ah-agos"}, {"sumawata", "su-ma-wa-ta"}, {"sumaway", "su-ma-wai"}, {"kati", "ka-ti"},
            {"gurong", "gu-rong"}, {"ibabaling", "i-ba-baling"}, {"pantayin", "panta-yin"}, {"criston", "cris-ton"}};

    /** Longest first, so "nagpa" is tried before "nag" and "na". (Not nang-, mang-, pang-: they change the root's first letter.) */
    private static final String[] PREFIX = {"nakikipag", "makikipag", "pakikipag", "nagpapa", "magpapa", "ipinag", "nakapag",
            "makapag", "nagpa", "magpa", "pinag", "ipag", "naka", "maka", "paki", "pina", "nag", "mag", "pag", "ika", "na", "ma",
            "pa", "ka", "i", ""};

    /** One way a word is built: prefix + (first syllable said twice) + root, with -um-/-in- inside, and a linker after. */
    static final class Form {
        final String prefix, redup, infix, root, linker;

        Form(String prefix, String redup, String infix, String root, String linker) {
            this.prefix = prefix;
            this.redup = redup;
            this.infix = infix;
            this.root = root;
            this.linker = linker;
        }
    }

    private static boolean vowel(char c) {
        return "aeiou".indexOf(c) >= 0;
    }

    /** The first syllable as it is said twice: "sa" of saway, "a" of agos; null when it doesn't start like one. */
    private static String syllable(String w) {
        if (w.isEmpty()) return null;
        if (vowel(w.charAt(0))) return w.substring(0, 1);
        if (w.length() > 1 && vowel(w.charAt(1))) return w.substring(0, 2);
        return null;
    }

    private static boolean rootLike(String r) {
        if (r.length() < 4) return false;
        for (int i = 0; i < r.length(); i++) if (vowel(r.charAt(i))) return true;
        return false;
    }

    /** Every way the word (lowercase) could be built from a root of four letters or more; the word as its own root first. */
    static List<Form> forms(String w) {
        List<Form> out = new ArrayList<>();
        if (rootLike(w)) out.add(new Form("", "", "", w, ""));
        String[][] linkers = {{"", w}, {"ng", w.endsWith("ng") && w.length() > 3 && vowel(w.charAt(w.length() - 3)) ? w.substring(0, w.length() - 2) : null},
                {"g", w.endsWith("ng") && w.length() > 3 ? w.substring(0, w.length() - 1) : null}};
        for (String[] l : linkers) {
            String a = l[1];
            if (a == null) continue;
            for (String p : PREFIX) {
                if (!a.startsWith(p)) continue;
                String b = a.substring(p.length());
                if (!(p.isEmpty() && l[0].isEmpty()) && rootLike(b)) out.add(new Form(p, "", "", b, l[0]));
                String s = syllable(b);
                if (s != null && b.length() > s.length() && b.startsWith(s, s.length()) && rootLike(b.substring(s.length()))) {
                    out.add(new Form(p, s, "", b.substring(s.length()), l[0]));
                }
                for (String inf : new String[]{"um", "in"}) {
                    String r0 = null;
                    if (b.length() > 3 && !vowel(b.charAt(0)) && b.startsWith(inf, 1)) r0 = b.charAt(0) + b.substring(3);
                    else if (b.startsWith(inf) && b.length() > 2 && vowel(b.charAt(2))) r0 = b.substring(2);
                    if (r0 == null) continue;
                    if (rootLike(r0)) out.add(new Form(p, "", inf, r0, l[0]));
                    String s2 = syllable(r0);
                    if (s2 != null && r0.length() > s2.length() && r0.startsWith(s2, s2.length()) && rootLike(r0.substring(s2.length()))) {
                        out.add(new Form(p, s2, inf, r0.substring(s2.length()), l[0]));
                    }
                }
            }
        }
        return out;
    }

    /** -um-/-in- put into a piece: after its first letter when that is a consonant, else in front. */
    private static String withInfix(String piece, String infix) {
        if (infix.isEmpty() || piece.isEmpty()) return piece;
        char c = plain(piece.substring(0, 1)).charAt(0);
        return vowel(c) ? infix + piece : piece.charAt(0) + infix + piece.substring(1);
    }

    /** The form said: its front pieces, then the root as it is said, then the linker. */
    static String build(Form f, String rootSaid) {
        List<String> parts = new ArrayList<>();
        if (!f.prefix.isEmpty()) parts.add(f.prefix);
        if (!f.redup.isEmpty()) {
            parts.add(withInfix(f.redup, f.infix));
            parts.add(rootSaid);
        } else {
            parts.add(withInfix(rootSaid, f.infix));
        }
        return String.join("-", parts) + f.linker;
    }

    /** Lowercase, accents taken off (é is e), for comparing letters. */
    static String plain(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }

    /** Which letters of the word are the root's (the rest are the front pieces and the linker). */
    private static boolean[] rootLetters(String w, Form f) {
        boolean[] keep = new boolean[w.length()];
        int at = f.prefix.length();
        if (!f.redup.isEmpty()) {
            at += f.redup.length() + f.infix.length();
            for (int i = at; i < at + f.root.length(); i++) keep[i] = true;
        } else if (f.infix.isEmpty()) {
            for (int i = at; i < at + f.root.length(); i++) keep[i] = true;
        } else if (vowel(f.root.charAt(0))) {
            for (int i = at + 2; i < at + 2 + f.root.length(); i++) keep[i] = true;
        } else {
            keep[at] = true;
            for (int i = at + 3; i < at + 2 + f.root.length(); i++) keep[i] = true;
        }
        return keep;
    }

    /**
     * The root as it is said, taken out of a fix of one of its forms: the fixed spelling lined up letter by letter with the
     * word, and only what lines up with the root's letters kept. Null when the fix is not a respelling of the word (a
     * different word altogether) or leaves the root as it is.
     */
    static String rootSaid(String w, String said, Form f) {
        String sp = plain(said);
        if (sp.matches(".*[^\\p{L}\\-'\u2019].*")) return null; // more than one word
        StringBuilder letters = new StringBuilder();
        List<Integer> at = new ArrayList<>();
        for (int i = 0; i < sp.length(); i++) {
            if (Character.isLetter(sp.charAt(i))) {
                letters.append(sp.charAt(i));
                at.add(i);
            }
        }
        String a = letters.toString();
        int n = a.length(), m = w.length();
        int[][] d = new int[n + 1][m + 1];
        for (int i = 0; i <= n; i++) d[i][0] = i;
        for (int j = 0; j <= m; j++) d[0][j] = j;
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + (a.charAt(i - 1) == w.charAt(j - 1) ? 0 : 1));
            }
        }
        if (d[n][m] > Math.max(2, m / 3)) return null;
        // Each letter of the fix goes with a letter of the word; an added letter ("ah" for a) goes with the one before it.
        int[] owner = new int[n];
        int i = n, j = m;
        while (i > 0) {
            if (j > 0 && d[i][j] == d[i - 1][j - 1] + (a.charAt(i - 1) == w.charAt(j - 1) ? 0 : 1)) {
                owner[--i] = --j;
            } else if (j > 0 && d[i][j] == d[i][j - 1] + 1) {
                j--;
            } else {
                owner[--i] = -1;
            }
        }
        for (int k = 0; k < n; k++) if (owner[k] < 0) owner[k] = k > 0 ? owner[k - 1] : -2;
        for (int k = n - 1; k >= 0; k--) if (owner[k] == -2) owner[k] = k + 1 < n ? owner[k + 1] : 0;
        boolean[] keep = rootLetters(w, f);
        boolean[] kept = new boolean[sp.length()];
        for (int k = 0; k < n; k++) kept[at.get(k)] = owner[k] >= 0 && owner[k] < m && keep[owner[k]];
        StringBuilder out = new StringBuilder();
        for (int k = 0; k < said.length() && k < sp.length(); k++) {
            boolean letter = Character.isLetter(sp.charAt(k));
            if (letter) {
                if (kept[k]) out.append(said.charAt(k));
                continue;
            }
            // A hyphen stays only between two kept letters.
            int p = k - 1, q = k + 1;
            while (p >= 0 && !Character.isLetter(sp.charAt(p))) p--;
            while (q < sp.length() && !Character.isLetter(sp.charAt(q))) q++;
            if (p >= 0 && q < sp.length() && kept[p] && kept[q]) out.append(said.charAt(k));
        }
        String r = out.toString().replaceAll("^[-'\u2019]+|[-'\u2019]+$", "").replaceAll("-{2,}", "-").toLowerCase(Locale.ROOT);
        if (r.isEmpty() || r.equals(f.root)) return null;
        return r;
    }

    /** Short prefixes that are also the start of many plain words ("ikalawang" is not i + lawang). */
    private static final java.util.Set<String> LOOSE = new java.util.HashSet<>(java.util.Arrays.asList("i", "ka", "pa", "na", "ma", "ika"));

    /**
     * Whether a fixed word is surely this form of this root, so the fix may be taken back to it: the word itself; a linker
     * after it (gurong: guro); else a root of five letters or more, not after a short prefix alone.
     */
    private static boolean clear(Form f) {
        boolean bare = f.prefix.isEmpty() && f.redup.isEmpty() && f.infix.isEmpty();
        if (bare) return true;
        if (f.root.length() < 5) return false;
        return !(LOOSE.contains(f.prefix) && f.redup.isEmpty() && f.infix.isEmpty());
    }

    private static List<String[]> lastUser;
    private static Map<String, String> exact = new HashMap<>(), roots = new HashMap<>();

    /** The fixes by word and by root, built again when the owner's list changes. */
    private static synchronized void index(List<String[]> user) {
        if (user == lastUser) return;
        Map<String, String> ex = new HashMap<>(), rt = new HashMap<>();
        List<String[]> all = new ArrayList<>();
        for (String[] b : BUILT_IN) all.add(b);
        if (user != null) all.addAll(user); // the owner's own after: theirs win
        for (String[] p : all) {
            String w = p[0].toLowerCase(Locale.ROOT);
            if (!w.matches("\\p{L}+")) continue;
            ex.put(w, p[1]);
            for (Form f : forms(w)) {
                if (!clear(f)) continue;
                String r = rootSaid(w, p[1], f);
                if (r != null) rt.put(f.root, r);
            }
        }
        exact = ex; // a word fixed itself is said exactly so, not as a form of some other root
        roots = rt;
        lastUser = user;
    }

    private static final Pattern WORD = Pattern.compile("(?<![\\p{L}\\-'\u2019])\\p{L}+(?![\\p{L}\\-'\u2019])");

    /** Tagalog about to be spoken: the built-in fixes, and every form of a fixed word, said as the fix says. */
    static String say(String s, List<String[]> user) {
        index(user);
        Matcher m = WORD.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String tok = m.group();
            String low = tok.toLowerCase(Locale.ROOT);
            String said = exact.get(low);
            if (said == null && low.length() >= 4) {
                for (Form f : forms(low)) {
                    String r = roots.get(f.root);
                    if (r != null) {
                        said = build(f, r);
                        break;
                    }
                }
            }
            if (said == null || said.equalsIgnoreCase(tok)) continue;
            if (Character.isUpperCase(tok.charAt(0))) said = Character.toUpperCase(said.charAt(0)) + said.substring(1);
            m.appendReplacement(sb, Matcher.quoteReplacement(said));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
