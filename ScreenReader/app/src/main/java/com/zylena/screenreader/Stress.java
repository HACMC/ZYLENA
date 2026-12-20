package com.zylena.screenreader;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tagalog doesn't write where the stress falls (káti "itch", katí "tide"), so the phone's voice guesses, and often guesses
 * wrong. About 20,000 words with one way of saying them (from Wiktionary, assets/tl_stress.txt) get the stressed vowel
 * marked before the voice reads them (sawáy, aklát, liwánag), the way the owner fixed "Pro-pé-cia". A form made at the
 * front (sumaway, nagsasaway) or with a linker (gurong) keeps its root's stress; a word with two ways of saying it, or one
 * not in the list, is left to the voice.
 */
final class Stress {
    private Stress() {
    }

    /** Setting: on unless the owner turns it off. */
    static volatile boolean on = true;
    private static volatile Map<String, Integer> words = new HashMap<>();
    private static volatile boolean loaded;

    static void load(InputStream in) {
        Map<String, Integer> m = new HashMap<>(24000);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith("#")) continue;
                int t = l.indexOf('\t');
                if (t > 0) m.put(l.substring(0, t), Integer.parseInt(l.substring(t + 1).trim()));
            }
        } catch (Exception e) {
            return;
        }
        words = m;
        loaded = true;
    }

    /** Loads the list once (from the app's assets). */
    static void ensure(android.content.Context c) {
        if (loaded) return;
        synchronized (Stress.class) {
            if (loaded) return;
            try {
                load(c.getAssets().open("tl_stress.txt"));
            } catch (Exception ignored) {
            }
        }
    }

    static int size() {
        return words.size();
    }

    private static final Pattern WORD = Pattern.compile("(?<![\\p{L}\\-'\u2019])[A-Za-zÑñ]+(?![\\p{L}\\-'\u2019])");
    private static final String VOWELS = "aeiouAEIOU", MARKED = "áéíóúÁÉÍÓÚ";

    /** Where the stress falls in this word, counted from the end; 0 when the list doesn't say. */
    static int syllableFromEnd(String low) {
        Integer n = words.get(low);
        if (n != null) return n;
        if (low.length() < 5) return 0;
        for (WordFamily.Form f : WordFamily.forms(low)) {
            if (f.root.equals(low)) continue;
            Integer r = words.get(f.root);
            if (r != null && f.root.length() >= 4) return r; // added at the front, or a linker: the root's stress stays
        }
        return 0;
    }

    /** Tagalog about to be spoken, with the stressed vowel of each word in the list marked (á é í ó ú). */
    static String mark(String s) {
        if (!on || words.isEmpty()) return s;
        Matcher m = WORD.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String w = m.group();
            if (w.length() < 3 || (w.length() > 1 && w.substring(1).chars().anyMatch(Character::isUpperCase))) continue; // ACRONYMS, CamelCase
            int n = syllableFromEnd(w.toLowerCase(Locale.ROOT));
            if (n <= 0) continue;
            int seen = 0, at = -1;
            for (int i = w.length() - 1; i >= 0; i--) {
                if (VOWELS.indexOf(w.charAt(i)) >= 0 && ++seen == n) {
                    at = i;
                    break;
                }
            }
            if (at < 0) continue;
            char v = MARKED.charAt(VOWELS.indexOf(w.charAt(at)));
            m.appendReplacement(sb, Matcher.quoteReplacement(w.substring(0, at) + v + w.substring(at + 1)));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
