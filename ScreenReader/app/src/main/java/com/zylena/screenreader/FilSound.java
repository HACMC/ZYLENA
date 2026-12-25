package com.zylena.screenreader;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tagalog words as sounds, for the Tagalog AI voice (FilVoice): "ang propesiya" is \u02C8a\u014B prop\u025Bs\u02C8ija, the stress from the dictionary
 * (Stress). No Android in here: the text tests use it.
 */
final class FilSound {
    private FilSound() {
    }

    /** Full stop, comma, question and exclamation marks under other signs: the engine cuts the text at the real ones and says a stray sound after it. */
    static final char STOP = '\u00B6', COMMA = '\u00A4', ASK = '\u00A7', CRY = '\u00A6';
    /** Every sign the voice is given, and its number in the voice's own table. */
    private static final Object[][] SIGNS = {{' ', 3}, {'a', 14}, {'b', 15}, {'d', 17}, {'e', 18}, {'f', 19}, {'h', 20}, {'i', 21}, {'j', 22}, {'k', 23},
            {'l', 24}, {'m', 25}, {'n', 26}, {'o', 27}, {'p', 28}, {'r', 30}, {'s', 31}, {'t', 32}, {'u', 33}, {'w', 35}, {'\u014B', 44}, {'\u025B', 61},
            {'\u0261', 66}, {'\u0283', 96}, {'\u02C8', 120}, {STOP, 10}, {COMMA, 8}, {ASK, 13}, {CRY, 4}};

    /** The table as the engine reads it (tokens.txt); 0, 1 and 2 are the filler, the start and the end. */
    static String tokens() {
        StringBuilder sb = new StringBuilder("_ 0\n^ 1\n$ 2\n");
        for (Object[] s : SIGNS) sb.append(s[0]).append(' ').append(s[1]).append('\n');
        return sb.toString();
    }

    /** What the engine wants to know about the voice, added at the end of the file (the file itself says nothing). */
    private static final String[][] ABOUT = {{"model_type", "vits"}, {"comment", "piper"}, {"language", "Filipino"}, {"voice", "id"},
            {"frontend", "characters"}, {"n_speakers", "1"}, {"sample_rate", "22050"}, {"add_blank", "1"}, {"has_espeak", "0"},
            {"blank_id", "0"}, {"bos_id", "1"}, {"eos_id", "2"}, {"use_eos_bos", "1"}, {"pad_id", "0"}};

    /** One entry of the file's own notes, the way ONNX (protobuf) writes them: field 14, holding a key (1) and a value (2). */
    static byte[] about() {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (String[] kv : ABOUT) { // (all of them shorter than 128 letters: every length is one byte)
            byte[] k = kv[0].getBytes(java.nio.charset.StandardCharsets.UTF_8), v = kv[1].getBytes(java.nio.charset.StandardCharsets.UTF_8);
            out.write(0x72);
            out.write(4 + k.length + v.length);
            out.write(0x0A);
            out.write(k.length);
            out.write(k, 0, k.length);
            out.write(0x12);
            out.write(v.length);
            out.write(v, 0, v.length);
        }
        return out.toByteArray();
    }

    private static final Set<String> ENGLISH = new HashSet<>(Arrays.asList(("the and of is you that with this was for are have from they his her "
            + "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen "
            + "twenty thirty forty fifty sixty seventy eighty ninety hundred thousand chapter verse verses page").split(" ")));
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}'\u2019-]+|[.\u2026?!,;:\u2014\u2013]");

    /** This voice can read it: no figures and no English (the phone's voice reads those). */
    static boolean readable(String text) {
        boolean any = false;
        for (int i = 0; i < text.length(); i++) if (Character.isDigit(text.charAt(i))) return false;
        for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) {
            if (w.isEmpty()) continue;
            if (ENGLISH.contains(w)) return false;
            any = true;
        }
        return any;
    }

    static String of(String text) {
        StringBuilder out = new StringBuilder();
        Matcher m = WORD.matcher(asWritten(text));
        while (m.find()) {
            String t = m.group();
            char c = t.charAt(0);
            if (Character.isLetter(c) || t.length() > 1) {
                String s = word(t);
                if (s.isEmpty()) continue;
                if (out.length() > 0) out.append(' ');
                out.append(s);
                continue;
            }
            char mark = c == '.' || c == '\u2026' ? STOP : c == '?' ? ASK : c == '!' ? CRY : c == '-' || c == '\'' || c == '\u2019' ? 0 : COMMA;
            if (mark == 0 || out.length() == 0) continue;
            char last = out.charAt(out.length() - 1);
            if (last == STOP || last == ASK || last == CRY) continue;
            if (last == COMMA) out.setLength(out.length() - 1);
            out.append(mark);
        }
        if (out.length() == 0) return "";
        char last = out.charAt(out.length() - 1);
        if (last == COMMA) out.setCharAt(out.length() - 1, STOP);
        else if (last != STOP && last != ASK && last != CRY) out.append(STOP);
        return out.toString();
    }

    private static final int LONGEST = 62;

    /**
     * The sounds cut into short phrases, each said by itself: given two sentences at once, or one long one, this voice hurries through it at
     * twice the speed and can't be followed. Cut at the marks; a long stretch without one is cut before "ay", "at", "ng", "sa", "na"...
     */
    static java.util.List<String> phrases(String text) {
        java.util.List<String> out = new java.util.ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String w : of(text).split(" ")) {
            if (w.isEmpty()) continue;
            boolean little = LITTLE.contains(w);
            if (cur.length() > 0 && (cur.length() + 1 + w.length() > LONGEST || little && cur.length() > LONGEST * 6 / 10)) {
                // (Never left ending in a little word: "sa | bundok" goes on together.)
                String keep = "";
                int sp = cur.lastIndexOf(" ");
                if (sp > 0 && LITTLE.contains(cur.substring(sp + 1))) {
                    keep = cur.substring(sp + 1);
                    cur.setLength(sp);
                }
                out.add(cur.toString());
                cur.setLength(0);
                cur.append(keep);
            }
            if (cur.length() > 0) cur.append(' ');
            cur.append(w);
            char last = w.charAt(w.length() - 1);
            if (last == STOP || last == ASK || last == CRY || last == COMMA && cur.length() > 18) {
                out.add(cur.toString());
                cur.setLength(0);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    private static final Set<String> LITTLE = new HashSet<>(Arrays.asList("\u02C8a\u014B", "\u02C8aj", "\u02C8at", "n\u02C8a\u014B", "s\u02C8a", "n\u02C8a", "s\u02C8i", "n\u02C8i",
            "ma\u014B\u02C8a", "k\u02C8aj", "k\u02C8u\u014B"));

    /** How long to stop after a phrase, in seconds: a breath at a full stop, less at a comma, hardly at all where a long phrase was cut. */
    static float restAfter(String phrase) {
        char c = phrase.isEmpty() ? STOP : phrase.charAt(phrase.length() - 1);
        return c == STOP || c == ASK || c == CRY ? 0.35f : c == COMMA ? 0.15f : 0.02f;
    }

    /**
     * The respellings made for the phone's voice ("bu-ma-ngon-nang", "ah-ah-hoon") taken back to the word ("bumangong", "aahon"): this
     * voice is given the sounds themselves.
     */
    private static String asWritten(String s) {
        for (String[] p : TextPrep.VOICE_SAY) s = back(s, p);
        List<String[]> mine = TextPrep.userSay;
        for (String[] p : mine) s = back(s, p);
        return s;
    }

    private static String back(String s, String[] p) {
        if (p[1].indexOf('-') < 0 || p[0].indexOf(' ') >= 0 || !s.toLowerCase(Locale.ROOT).contains(p[1].toLowerCase(Locale.ROOT))) return s;
        return Pattern.compile("(?<![\\p{L}-])" + Pattern.quote(p[1]) + "(?![\\p{L}-])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                .matcher(s).replaceAll(Matcher.quoteReplacement(p[0]));
    }

    /** Words the rules below don't give rightly. */
    private static final String[][] KNOWN = {{"ng", "n\u02C8a\u014B"}, {"mga", "ma\u014B\u02C8a"}, {"hoseh", "hos\u02C8\u025B"}, {"jose", "hos\u02C8\u025B"},
            {"ah", "\u02C8a"}, {"eh", "\u02C8\u025B"}, {"ih", "\u02C8i"}, {"oh", "\u02C8o"}, {"uh", "\u02C8u"}, {"moises", "mois\u02C8\u025Bs"},
            {"diyos", "dij\u02C8os"}, {"bumangong", "bum\u02C8a\u014Bo\u014B"}, {"bumangon", "bum\u02C8a\u014Bon"},
            // (to build, not "tayo", we)
            {"nagtayo", "na\u0261taj\u02C8o"}, {"magtayo", "ma\u0261taj\u02C8o"}, {"itayo", "itaj\u02C8o"}, {"itinayo", "itinaj\u02C8o"}};

    static String word(String written) {
        String w = written.toLowerCase(Locale.ROOT).replaceAll("['\u2019-]", "");
        for (String[] k : KNOWN) if (k[0].equals(w)) return k[1];
        // An accent the user typed says where the stress is.
        int typed = -1;
        StringBuilder plain = new StringBuilder();
        for (char c : w.toCharArray()) {
            int a = "\u00E1\u00E9\u00ED\u00F3\u00FA\u00E2\u00EA\u00EE\u00F4\u00FB\u00E0\u00E8\u00EC\u00F2\u00F9".indexOf(c);
            if (a >= 0) {
                if (a < 10) typed = Stress.vowels(plain.toString());
                c = "aeiou".charAt(a % 5);
            }
            plain.append(c);
        }
        w = plain.toString();
        w = w.replaceFirst("shon(g?)$", "syon$1"); // ("lekshon", respelled for the phone's voice)
        int n = Stress.vowels(w), from = 2;
        if (typed >= 0) {
            from = n - typed;
        } else {
            Stress.Found f = Stress.find(w);
            if (f != null && f.from.length > 0) from = f.from[0];
            else if (w.matches(".*[iy]ong?")) from = 1; // "leksyon", "relihiyon"
        }
        String s = w.replace("\u00F1", "ny").replace("ng", "\u014B").replace("ch", "ts").replace("sh", "\u0283").replaceAll("sy(?=[aeou])", "\u0283").replace("ph", "p").replace("th", "t")
                .replace("qu", "k").replaceAll("c(?=[ei])", "s").replace('c', 'k').replace('q', 'k').replace("j", "h").replace('v', 'b').replace('z', 's').replace("x", "ks")
                .replace("ts", "t\u0283").replaceAll("([bdfklmnprst])\\1", "$1").replace('g', '\u0261').replace('y', 'j').replace('e', '\u025B')
                .replaceAll("[^abdfhijklmnoprstuw\u014B\u025B\u0261\u0283]", "");
        int seen = 0;
        for (int i = s.length() - 1; i >= 0; i--) {
            if ("a\u025Biou".indexOf(s.charAt(i)) < 0) continue;
            seen++;
            if (seen == Math.max(1, Math.min(from, n))) return s.substring(0, i) + '\u02C8' + s.substring(i);
        }
        // ("quiet", "que": a vowel went with the q.) No vowel at all: a letter alone, left out.
        int first = -1;
        for (int i = 0; i < s.length() && first < 0; i++) if ("a\u025Biou".indexOf(s.charAt(i)) >= 0) first = i;
        return first < 0 ? "" : s.substring(0, first) + '\u02C8' + s.substring(first);
    }
}
