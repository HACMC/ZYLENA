package com.zylena.screenreader;

import java.util.ArrayList;
import java.util.List;

/** A run cut into the parts each voice says: the storyteller, the Bible voice and each character. (No Android in here: the text tests use it.) */
final class VoiceParts {
    private VoiceParts() {
    }

    /**
     * "Announce who is speaking": before each part where somebody else starts to speak, a part in the storyteller's voice
     * saying their name ("Ang Diyos.", "Jesus."). last[0] is the character named last (kept from run to run); the names said
     * are added to named. Returns where the first name went in, -1 for none.
     */
    static int nameSpeakers(List<String[]> parts, String[] last, String teller, List<String> named) {
        String voice = teller == null ? "" : teller.replace("~s", "");
        int first = -1;
        for (int k = 0; k < parts.size(); k++) {
            String code = Cast.voice(parts.get(k)[3]);
            if (!Cast.isCode(code) || code.equals(last[0])) continue;
            last[0] = code;
            String name = Cast.nameOf(code, parts.get(k)[1].equals(TextPrep.FIL));
            if (name == null) continue;
            parts.add(k, new String[]{TextPrep.say(name + ".", parts.get(k)[1]), parts.get(k)[1], "", voice});
            named.add(name);
            if (first < 0) first = k;
            k++;
        }
        return first;
    }

    static List<String[]> of(TextPrep.Seg s) {
        String t = s.text;
        String[] w = new String[t.length()];
        java.util.Arrays.fill(w, s.who);
        if (s.cast != null) {
            List<int[]> q = Cast.quoteSpans(t, s.inQuote);
            // A translation may bring back more or fewer quotation marks (castLost): then only a paragraph where one
            // character speaks keeps its voice.
            String only = null;
            boolean one = true;
            for (String c : s.cast) {
                if (c == null || c.isEmpty()) continue;
                if (only == null) only = c;
                else if (!only.equals(c)) one = false;
            }
            boolean off = s.castLost;
            for (int k = 0; k < q.size(); k++) {
                int idx = s.castFrom + k;
                String c = off ? (one && only != null && q.get(k)[1] - q.get(k)[0] > 12 ? only : "")
                        : idx < s.cast.length ? s.cast[idx] : "";
                if (c == null || c.isEmpty()) continue;
                if (c.startsWith("~")) c = s.who + c; // the storyteller's own words, whispered or shouted
                for (int x = q.get(k)[0]; x < q.get(k)[1]; x++) w[x] = c;
            }
        }
        boolean in = false;
        List<String[]> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        String curWho = null;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            boolean mark = ch == TextPrep.VERSE_ON || ch == TextPrep.VERSE_OFF || ch == TextPrep.BIBLE_ON || ch == TextPrep.BIBLE_OFF;
            if (mark) in = ch == TextPrep.VERSE_ON || ch == TextPrep.BIBLE_ON;
            // Bible text is read in the Bible voice; God, Jesus, Satan (anyone given a voice) speaking in it keep theirs.
            String who = mark ? null : in && TextPrep.bibleVoice && !Cast.isCode(Cast.voice(w[i])) ? "m" : w[i];
            if (mark || !who.equals(curWho)) {
                addPart(out, cur.toString(), s, curWho);
                cur.setLength(0);
                curWho = who;
            }
            if (!mark) cur.append(ch);
        }
        addPart(out, cur.toString(), s, curWho);
        if (out.isEmpty()) out.add(new String[]{t, s.lang, s.who});
        return out;
    }

    /**
     * The quotation mark or bracket a voice change left at a piece's ends ("” ( Hebrews chapter four verse twelve )." after a
     * memory verse) is taken off, with a bracket left without its pair: said by itself it is only an odd pause.
     */
    static String tidy(String piece) {
        String t = piece.trim().replaceAll("^(?:[\u201D\u00BB\")\\],;:.\\s]|['\u2019](?!\\p{L}))+", "");
        int open = 0, close = 0;
        for (char c : t.toCharArray()) {
            if (c == '(') open++;
            else if (c == ')') close++;
        }
        if (open != close || t.startsWith("(")) t = t.replaceAll("\\s*[()]\\s*", " ").replaceAll("\\s+([.,;:!?])", "$1").trim();
        return t.isEmpty() ? piece.trim() : t;
    }

    private static void addPart(List<String[]> out, String piece, TextPrep.Seg s, String who) {
        // Quotation marks and punctuation left alone around a verse aren't worth a piece of their own.
        if (who == null || !piece.chars().anyMatch(Character::isLetterOrDigit)) return;
        piece = tidy(piece);
        // Two pieces for the same voice with only a mark between them are one.
        if (!out.isEmpty() && out.get(out.size() - 1)[2].equals(who)) {
            out.get(out.size() - 1)[0] += " " + piece.trim();
            return;
        }
        out.add(new String[]{piece.trim(), s.lang, who});
    }

}
