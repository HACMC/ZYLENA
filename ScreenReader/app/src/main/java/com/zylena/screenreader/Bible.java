package com.zylena.screenreader;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes scripture references and number ranges speakable. "Genesis 1:1-5" becomes
 * "Genesis chapter 1, verses 1 to 5" (or "kabanata ... talata ... hanggang ..." for Tagalog books),
 * so the dash is never read as "minus". Also handles "1 John 3:16,18", "Psalm 23:1-24:3", "Gen 1-3".
 */
final class Bible {
    private static final String[] ENGLISH = {
            "Genesis", "Exodus", "Leviticus", "Numbers", "Deuteronomy", "Joshua", "Judges", "Ruth", "Samuel",
            "Kings", "Chronicles", "Ezra", "Nehemiah", "Esther", "Job", "Psalms", "Psalm", "Proverbs",
            "Ecclesiastes", "Song of Solomon", "Song of Songs", "Isaiah", "Jeremiah", "Lamentations", "Ezekiel",
            "Daniel", "Hosea", "Joel", "Amos", "Obadiah", "Jonah", "Micah", "Nahum", "Habakkuk", "Zephaniah",
            "Haggai", "Zechariah", "Malachi", "Matthew", "Mark", "Luke", "John", "Acts", "Romans", "Corinthians",
            "Galatians", "Ephesians", "Philippians", "Colossians", "Thessalonians", "Timothy", "Titus",
            "Philemon", "Hebrews", "James", "Peter", "Jude", "Revelation"};

    /** Tagalog (Ang Dating Biblia / MBB style) names. The ones here are not also English names. */
    private static final String[] TAGALOG = {
            "Exodo", "Levitico", "Bilang", "Deuteronomio", "Josue", "Mga Hukom", "Mga Hari", "Mga Cronica",
            "Nehemias", "Mga Awit", "Awit ng mga Awit", "Awit", "Kawikaan", "Eclesiastes", "Isaias", "Jeremias",
            "Panaghoy", "Oseas", "Obadias", "Jonas", "Mikas", "Habacuc", "Zefanias", "Zacarias", "Malakias",
            "Mateo", "Marcos", "Lucas", "Juan", "Gawa", "Roma", "Corinto", "Galacia", "Efeso", "Filipos",
            "Colosas", "Tesalonica", "Timoteo", "Tito", "Filemon", "Hebreo", "Santiago", "Pedro", "Judas",
            "Pahayag", "Apocalipsis", "Ezequiel", "Isaias", "Hebreos", "Romanos", "Mga Hebreo", "Mga Gawa", "Mga Taga-Roma", "Mga Taga-Corinto", "Mga Taga-Galacia",
            "Mga Taga-Efeso", "Mga Taga-Filipos", "Mga Taga-Colosas", "Mga Taga-Tesalonica", "Kay Timoteo", "Kay Tito",
            "Kay Filemon",
            // As the Sabbath School lesson prints them.
            "Cronica", "Hari", "Hukom", "Ester", "Mangangaral", "Ang Mangangaral", "Habakuk", "Hagai", "Hageo", "Sofonias",
            "Abdias", "Mga Bilang", "Mga Kawikaan", "Mga Panaghoy"};

    private static final String[][] ABBR = {
            {"Gen", "Genesis"}, {"Ge", "Genesis"}, {"Gn", "Genesis"}, {"Ex", "Exodus"}, {"Exod", "Exodus"},
            {"Lev", "Leviticus"}, {"Lv", "Leviticus"}, {"Num", "Numbers"}, {"Nu", "Numbers"},
            {"Deut", "Deuteronomy"}, {"Dt", "Deuteronomy"}, {"Josh", "Joshua"}, {"Judg", "Judges"},
            {"Jdg", "Judges"}, {"Sam", "Samuel"}, {"Sm", "Samuel"}, {"Kgs", "Kings"}, {"Kg", "Kings"},
            {"Chr", "Chronicles"}, {"Chron", "Chronicles"}, {"Neh", "Nehemiah"}, {"Esth", "Esther"},
            {"Ps", "Psalm"}, {"Pss", "Psalms"}, {"Psa", "Psalm"}, {"Prov", "Proverbs"}, {"Pr", "Proverbs"},
            {"Eccl", "Ecclesiastes"}, {"Eccles", "Ecclesiastes"}, {"Isa", "Isaiah"}, {"Jer", "Jeremiah"},
            {"Lam", "Lamentations"}, {"Ezek", "Ezekiel"}, {"Eze", "Ezekiel"}, {"Dan", "Daniel"},
            {"Hos", "Hosea"}, {"Obad", "Obadiah"}, {"Mic", "Micah"}, {"Nah", "Nahum"}, {"Hab", "Habakkuk"},
            {"Zeph", "Zephaniah"}, {"Hag", "Haggai"}, {"Zech", "Zechariah"}, {"Mal", "Malachi"},
            {"Matt", "Matthew"}, {"Mt", "Matthew"}, {"Mk", "Mark"}, {"Mar", "Mark"}, {"Lk", "Luke"},
            {"Jn", "John"}, {"Joh", "John"}, {"Rom", "Romans"}, {"Cor", "Corinthians"}, {"Co", "Corinthians"},
            {"Gal", "Galatians"}, {"Eph", "Ephesians"}, {"Phil", "Philippians"}, {"Php", "Philippians"},
            {"Col", "Colossians"}, {"Thess", "Thessalonians"}, {"Thes", "Thessalonians"},
            {"Tim", "Timothy"}, {"Tit", "Titus"}, {"Philem", "Philemon"}, {"Heb", "Hebrews"},
            {"Jas", "James"}, {"Jm", "James"}, {"Pet", "Peter"}, {"Pt", "Peter"}, {"Rev", "Revelation"},
            {"Rv", "Revelation"},
            // More short forms, as listed by Pinoy Bible and other Bible apps.
            {"Exo", "Exodus"}, {"Le", "Leviticus"}, {"Nm", "Numbers"}, {"Bil", "Bilang"}, {"Deu", "Deuteronomy"},
            {"De", "Deuteronomy"}, {"Jo", "Joshua"}, {"Jos", "Joshua"}, {"Js", "Joshua"}, {"Jdgs", "Judges"},
            {"Jgs", "Judges"}, {"Jg", "Judges"}, {"Rth", "Ruth"}, {"Ru", "Ruth"}, {"Ki", "Kings"}, {"Ch", "Chronicles"},
            {"Chro", "Chronicles"}, {"Ezr", "Ezra"}, {"Ne", "Nehemiah"}, {"Est", "Esther"}, {"Es", "Esther"},
            {"Jb", "Job"}, {"Psm", "Psalm"}, {"Pslm", "Psalm"}, {"Prv", "Proverbs"}, {"Ec", "Ecclesiastes"},
            {"Ecc", "Ecclesiastes"}, {"Qoh", "Ecclesiastes"}, {"Song", "Song of Solomon"}, {"SS", "Song of Solomon"},
            {"Jr", "Jeremiah"}, {"La", "Lamentations"}, {"Ezk", "Ezekiel"}, {"Dn", "Daniel"}, {"Da", "Daniel"},
            {"Ho", "Hosea"}, {"Jl", "Joel"}, {"Joe", "Joel"}, {"Ob", "Obadiah"}, {"Jnh", "Jonah"}, {"Jon", "Jonah"},
            {"Mi", "Micah"}, {"Na", "Nahum"}, {"Hb", "Habakkuk"}, {"Zep", "Zephaniah"}, {"Zp", "Zephaniah"},
            {"Hg", "Haggai"}, {"Zec", "Zechariah"}, {"Zc", "Zechariah"}, {"Ml", "Malachi"}, {"Mat", "Matthew"},
            {"Mrk", "Mark"}, {"Mr", "Mark"}, {"Luk", "Luke"}, {"Lu", "Luke"}, {"Jhn", "John"}, {"Act", "Acts"},
            {"Rm", "Romans"}, {"Ga", "Galatians"}, {"Ep", "Ephesians"}, {"Pp", "Philippians"}, {"Tm", "Timothy"},
            {"Phm", "Philemon"}, {"Pm", "Philemon"}, {"Ja", "James"}, {"Jud", "Jude"}, {"Jd", "Jude"},
            {"Apoc", "Apocalipsis"}, {"Gaw", "Gawa"}, {"Kaw", "Kawikaan"}};

    /** The 66 books in order, so a reference can be looked up in the built-in Bible text. */
    private static final String[] ORDER = {
            "Genesis", "Exodus", "Leviticus", "Numbers", "Deuteronomy", "Joshua", "Judges", "Ruth", "1Samuel",
            "2Samuel", "1Kings", "2Kings", "1Chronicles", "2Chronicles", "Ezra", "Nehemiah", "Esther", "Job", "Psalms",
            "Proverbs", "Ecclesiastes", "Song of Solomon", "Isaiah", "Jeremiah", "Lamentations", "Ezekiel", "Daniel",
            "Hosea", "Joel", "Amos", "Obadiah", "Jonah", "Micah", "Nahum", "Habakkuk", "Zephaniah", "Haggai",
            "Zechariah", "Malachi", "Matthew", "Mark", "Luke", "John", "Acts", "Romans", "1Corinthians",
            "2Corinthians", "Galatians", "Ephesians", "Philippians", "Colossians", "1Thessalonians", "2Thessalonians",
            "1Timothy", "2Timothy", "Titus", "Philemon", "Hebrews", "James", "1Peter", "2Peter", "1John", "2John",
            "3John", "Jude", "Revelation"};

    /** Tagalog and alternative names to the English name used in ORDER. */
    private static final String[][] SAME = {
            {"Exodo", "Exodus"}, {"Levitico", "Leviticus"}, {"Bilang", "Numbers"}, {"Deuteronomio", "Deuteronomy"},
            {"Josue", "Joshua"}, {"Mga Hukom", "Judges"}, {"Mga Hari", "Kings"}, {"Mga Cronica", "Chronicles"},
            {"Nehemias", "Nehemiah"}, {"Mga Awit", "Psalms"}, {"Awit", "Psalms"}, {"Psalm", "Psalms"},
            {"Awit ng mga Awit", "Song of Solomon"}, {"Song of Songs", "Song of Solomon"}, {"Kawikaan", "Proverbs"},
            {"Eclesiastes", "Ecclesiastes"}, {"Isaias", "Isaiah"}, {"Jeremias", "Jeremiah"}, {"Panaghoy", "Lamentations"},
            {"Ezequiel", "Ezekiel"}, {"Oseas", "Hosea"}, {"Obadias", "Obadiah"}, {"Jonas", "Jonah"}, {"Mikas", "Micah"},
            {"Habacuc", "Habakkuk"}, {"Zefanias", "Zephaniah"}, {"Zacarias", "Zechariah"}, {"Malakias", "Malachi"},
            {"Mateo", "Matthew"}, {"Marcos", "Mark"}, {"Lucas", "Luke"}, {"Juan", "John"}, {"Gawa", "Acts"},
            {"Mga Gawa", "Acts"}, {"Roma", "Romans"}, {"Romanos", "Romans"}, {"Mga Taga-Roma", "Romans"},
            {"Corinto", "Corinthians"}, {"Mga Taga-Corinto", "Corinthians"}, {"Galacia", "Galatians"},
            {"Mga Taga-Galacia", "Galatians"}, {"Efeso", "Ephesians"}, {"Mga Taga-Efeso", "Ephesians"},
            {"Filipos", "Philippians"}, {"Mga Taga-Filipos", "Philippians"}, {"Colosas", "Colossians"},
            {"Mga Taga-Colosas", "Colossians"}, {"Tesalonica", "Thessalonians"}, {"Mga Taga-Tesalonica", "Thessalonians"},
            {"Timoteo", "Timothy"}, {"Kay Timoteo", "Timothy"}, {"Tito", "Titus"}, {"Kay Tito", "Titus"},
            {"Filemon", "Philemon"}, {"Kay Filemon", "Philemon"}, {"Hebreo", "Hebrews"}, {"Hebreos", "Hebrews"},
            {"Mga Hebreo", "Hebrews"}, {"Santiago", "James"}, {"Pedro", "Peter"}, {"Judas", "Jude"},
            {"Pahayag", "Revelation"}, {"Apocalipsis", "Revelation"},
            {"Cronica", "Chronicles"}, {"Hari", "Kings"}, {"Hukom", "Judges"}, {"Ester", "Esther"},
            {"Mangangaral", "Ecclesiastes"}, {"Ang Mangangaral", "Ecclesiastes"}, {"Habakuk", "Habakkuk"},
            {"Hagai", "Haggai"}, {"Hageo", "Haggai"}, {"Sofonias", "Zephaniah"}, {"Abdias", "Obadiah"},
            {"Mga Bilang", "Numbers"}, {"Mga Kawikaan", "Proverbs"}, {"Mga Panaghoy", "Lamentations"}};
    private static final Map<String, String> SAME_MAP = new HashMap<>();

    private static final Map<String, String> EXPAND = new HashMap<>();
    private static final Set<String> TAGALOG_NAMES = new HashSet<>(Arrays.asList(TAGALOG));
    private static final Pattern REF;
    private static final Pattern RANGE_PART = Pattern.compile("(\\d+)\\s?[-–—]\\s?(\\d+)(?::(\\d+))?");
    private static final Pattern TIME_RANGE = Pattern.compile(
            "(\\d{1,2}:\\d{2}\\s?(?:[AaPp]\\.?[Mm]\\.?)?)\\s?[-–—]\\s?(\\d{1,2}:\\d{2})");
    private static final Pattern NUM_RANGE = Pattern.compile(
            "(?<![\\d:.,\\-–—])(?<!\\d)([1-9]\\d{0,3})\\s?[-–—]\\s?([1-9]\\d{0,3})(?![\\d:\\-–—])");
    private static final Pattern LEAD = Pattern.compile("^(\\d{1,3})\\s*[.)]?\\s*(?=[\\p{L}“\"‘'(\\[])");
    /** A list's number: "1. Ang…", "2) Nagsasalita…" (a verse number has no point after it). */
    private static final Pattern LIST_MARK = Pattern.compile("^\\d{1,3}[.)]\\s+\\p{L}");
    private static final Pattern STANDALONE = Pattern.compile("^\\d{1,3}(?:\\s?[-–—,]\\s?\\d{1,3})*[.)]?$");
    private static final Pattern INLINE = Pattern.compile("(?<=[.!?;:,”’\"')])\\s+(\\d{1,3})\\s+(?=[\\p{Lu}“\"‘'(])");
    private static final Pattern SUPER = Pattern.compile("[\\u00B9\\u00B2\\u00B3\\u2070-\\u2079]+");
    private static final Pattern CHAPTER_HEAD;
    private static final Pattern BOOK_CHAPTER;
    private static final Pattern BOOK_SAID;
    /** "1 Chronicles 21", "2 Hari": the number is part of a book's name, not a verse number. */
    private static final Pattern NUM_BOOK;
    private static final Pattern SPACED_DASH = Pattern.compile("\\s[-–—]+\\s");

    static {
        for (String[] a : ABBR) EXPAND.put(a[0], a[1]);
        for (String[] a : SAME) SAME_MAP.put(a[0], a[1]);
        List<String> names = new ArrayList<>(Arrays.asList(ENGLISH));
        names.addAll(Arrays.asList(TAGALOG));
        for (String[] a : ABBR) names.add(a[0]);
        names.sort((x, y) -> y.length() - x.length());
        StringBuilder alt = new StringBuilder();
        for (String n : names) {
            if (alt.length() > 0) alt.append('|');
            alt.append(Pattern.quote(n));
        }
        List<String> full = new ArrayList<>(Arrays.asList(ENGLISH));
        full.addAll(Arrays.asList(TAGALOG));
        full.sort((x, y) -> y.length() - x.length());
        StringBuilder fullAlt = new StringBuilder();
        for (String f : full) fullAlt.append(fullAlt.length() > 0 ? "|" : "").append(Pattern.quote(f));
        BOOK_SAID = Pattern.compile("(?<![\\p{L}\\d])(?:(?<o>Unang|Ikalawang|Ikatlong)\\s)?(?<b>" + fullAlt + ")(?=\\s(?:kabanata|chapters?)\\s\\d)");
        BOOK_CHAPTER = Pattern.compile("(?<![\\p{L}\\d])(?:(?<n>[1-3])\\s)?(?<b>" + fullAlt + ")\\s(?<c>\\d{1,3}(?:\\s(?:at|and|hanggang|to)\\s\\d{1,3})*)"
                + "(?![\\d:]|\\s?[-–—]\\s?\\d|\\s?(?:%|percent|porsiyento))");
        String dash = "[-–—]";
        // After a comma, a number is more verses of the same chapter ("Juan 3:16, 18"), unless a book's name follows it:
        // "Gawa 16:25–34, 1 Corinto 5:1–5" is Acts and then 1 Corinthians, not Acts 16:1.
        String spec = "\\d{1,3}(?:\\s?" + dash + "\\s?\\d{1,3}(?::\\d{1,3})?)?"
                + "(?:\\s?,\\s?\\d{1,3}(?:\\s?" + dash + "\\s?\\d{1,3})?(?![\\d:])(?!\\.?\\s?(?:" + alt + ")(?![\\p{L}])))*";
        NUM_BOOK = Pattern.compile("^(?:[1-3]|I{1,3})\\.?\\s?(?:" + alt + ")(?![\\p{L}])");
        CHAPTER_HEAD = Pattern.compile("^(?:[1-3]\\s)?(?:" + alt + ")\\.?\\s\\d{1,3}$");
        REF = Pattern.compile("(?<![\\p{L}\\d])(?:(?<n>[1-3]|III|II|I)\\.?\\s?)?(?<b>" + alt + ")\\.?\\s?(?<c>\\d{1,3})"
                + "(?:\\s?" + dash + "\\s?(?<c2>\\d{1,3})(?![\\d:])|\\s?:\\s?(?<v>" + spec + "))(?![\\d:])");
    }

    private Bible() {
    }

    private static final Set<String> BOOK_WORDS = new HashSet<>();

    /** A word of a Bible book's name, English or Tagalog ("Hebrews", "Corinto"). */
    static synchronized boolean isBookWord(String w) {
        if (BOOK_WORDS.isEmpty()) {
            for (String b : ENGLISH) for (String x : b.split("\\s+")) BOOK_WORDS.add(x.toLowerCase(Locale.ROOT));
            for (String b : TAGALOG) for (String x : b.split("[\\s-]+")) BOOK_WORDS.add(x.toLowerCase(Locale.ROOT));
        }
        return BOOK_WORDS.contains(w.toLowerCase(Locale.ROOT));
    }

    /** True if the text cites a Tagalog-named book (Juan 3:16), which means the reference is read in Tagalog. */
    static boolean hasTagalogBook(String text) {
        Matcher m = REF.matcher(text);
        while (m.find()) if (TAGALOG_NAMES.contains(m.group("b"))) return true;
        return false;
    }

    private static final Pattern MARK = Pattern.compile("\u0001(\\d+)\u0002");
    /** Words that only point to a reference inside brackets: "(tingnan ang Mateo 23:14, 15)", "(see also John 3:16)". */
    private static final String PAREN_WORDS = "at|and|cf|tingnan|ihambing|basahin|ang|sa|mga|rin|din|see|also|compare|read|in|sa";
    private static final Pattern REF_PAREN = Pattern.compile(
            "\\s*\\(\\s*(?:\u0001\\d+\u0002|[\\s;:,.\\d\\-–—]|\\b(?:" + PAREN_WORDS + ")\\b)*\u0001\\d+\u0002"
                    + "(?:\u0001\\d+\u0002|[\\s;:,.\\d\\-–—]|\\b(?:" + PAREN_WORDS + ")\\b)*\\)");
    /** "(talata 5)", "(mga talata 3-5)", "(verses 3, 4)", "(v. 5)": a pointer to verses, with no book. */
    private static final Pattern VERSE_PAREN = Pattern.compile(
            "\\s*\\(\\s*(?:(?:tingnan|basahin|see|read)\\s(?:ang\\s)?)?(?:mga\\s)?(?:talata|tal\\.|verses?|vv?\\.|vss?\\.|kabanata|kab\\.|chapters?|chap\\.|ch\\.)\\s?"
                    + "\\d{1,3}(?:[\\s,;:\\-–—]|\\d|\\b(?:at|and|hanggang|to)\\b)*\\)", Pattern.CASE_INSENSITIVE);
    // ":" too: "Jeremias 1:4–10; 26:1–15" goes on with a chapter and verses of the same book.
    private static final Pattern ONLY_REFS = Pattern.compile(
            "[\\s(]*(?:\u0001\\d+\u0002|[\\s;:,.\\d\\-–—()]|\\b(?:at|and|ihambing|tingnan|cf|see)\\b)*\u0001\\d+\u0002(?:\u0001\\d+\u0002|[\\s;:,.\\d\\-–—()]|\\b(?:at|and|ihambing|tingnan|cf|see)\\b)*");
    private static final Pattern SPACE_BEFORE_PUNCT = Pattern.compile("\\s+([.,;:!?])");

    /**
     * Leaves out Bible references for "Skip Bible references": lines that are only references
     * ("Hebreo 1:1–2; 2 Timoteo 3:15–17.") and references in brackets ("... ng panahon (Apocalipsis 1:1–3).").
     * A reference that is part of a sentence ("Read John 3:16 today") stays, so the sentence still makes sense.
     */
    static String stripRefs(String text) {
        Matcher m = REF.matcher(text);
        List<String> found = new ArrayList<>();
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, "\u0001" + found.size() + "\u0002");
            found.add(m.group());
        }
        if (found.isEmpty()) return VERSE_PAREN.matcher(text).replaceAll("");
        m.appendTail(sb);
        String t = sb.toString();
        if (ONLY_REFS.matcher(t).matches()) return "";
        t = VERSE_PAREN.matcher(REF_PAREN.matcher(t).replaceAll("")).replaceAll("");
        Matcher back = MARK.matcher(t);
        StringBuffer out = new StringBuffer();
        while (back.find()) back.appendReplacement(out, Matcher.quoteReplacement(found.get(Integer.parseInt(back.group(1)))));
        back.appendTail(out);
        return SPACE_BEFORE_PUNCT.matcher(out.toString()).replaceAll("$1").trim();
    }

    // ------------------------------------------------------- verse text

    /** Gives the words of one verse (book 1-66), from the Tagalog or the English Bible; null if missing. */
    interface Verses {
        String get(boolean tagalog, int book, int chapter, int verse);

        /** A whole verse (or verses in a row) quoted from the King James Version: {the same from Ang Biblia, where}, else null. */
        default String[] tagalogFor(String quote) {
            return null;
        }

        /** Real words spelled close to this one, nearest and most used first (from the built-in Bibles' words). */
        default List<String> near(String word) {
            return new ArrayList<>();
        }

        /** The quote is from the King James Version (it may leave words out): where it is, else null. */
        default String verseOf(String quote) {
            return null;
        }
    }

    static volatile Verses source;
    private static final int MAX_VERSES = 12;

    /** 1-66 for a matched reference's book, or 0 if unknown. */
    static int bookNumber(String n, String b) {
        String name = EXPAND.containsKey(b) ? EXPAND.get(b) : b;
        if (SAME_MAP.containsKey(name)) name = SAME_MAP.get(name);
        int k = n == null ? 0 : n.equals("1") || n.equals("I") ? 1 : n.equals("2") || n.equals("II") ? 2 : 3;
        if (k > 0) name = k + name;
        for (int i = 0; i < ORDER.length; i++) if (ORDER[i].equals(name)) return i + 1;
        return 0;
    }

    /**
     * For "Read verse text": after each reference, the verse itself is read, from the built-in
     * Ang Biblia (1905) for Tagalog text or the King James Version for English. Long passages stop
     * after a dozen verses so one reference doesn't take over the lesson.
     */
    /**
     * Whether the text just before a reference already quotes that passage: most of the passage's words are there (a version
     * that differs a little, "buhay, mabisa" or "buhay, at mabisa", still counts).
     */
    static boolean quotedBefore(String before, String passage) {
        String b = before.length() > 1500 ? before.substring(before.length() - 1500) : before;
        java.util.Set<String> have = new java.util.HashSet<>();
        for (String w : b.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) if (w.length() >= 3) have.add(w);
        if (have.size() < 4) return false;
        int all = 0, found = 0;
        for (String w : passage.toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) {
            if (w.length() < 3) continue;
            all++;
            if (have.contains(w)) found++;
        }
        return all >= 4 && found * 10 >= all * 6;
    }

    /**
     * Reading translated into Tagalog: a reference's verses are put in from Ang Biblia (as when the page is in Tagalog), not
     * in English to be translated by Google, which gave its own wording, read by the storyteller instead of the Bible voice.
     */
    static volatile boolean tagalogVerses;

    /**
     * The line before the one whose references are being read: a reference at the start of its own line ("Luke 2:14", as
     * EGW Writings shows it) after a paragraph that ends with that verse quoted was read a second time.
     */
    static volatile String lineBefore = "";

    static String withVerses(String text, boolean fil) {
        Verses src = source;
        if (src == null) return text;
        Matcher m = REF.matcher(text);
        StringBuffer sb = new StringBuffer();
        boolean any = false;
        while (m.find()) {
            String v = m.group("v");
            int book = bookNumber(m.group("n"), m.group("b"));
            // Of a passage some of whose verses were read already, only the others are read.
            if (v != null && book != 0) v = unreadSpec(book, Integer.parseInt(m.group("c")), v);
            boolean tl = fil || tagalogVerses || TAGALOG_NAMES.contains(m.group("b"));
            String words = v == null || book == 0 ? null : passage(src, tl, book, Integer.parseInt(m.group("c")), v);
            if (words == null && tl && !fil && tagalogVerses && v != null && book != 0) { // (not in Ang Biblia here: in English)
                tl = TAGALOG_NAMES.contains(m.group("b"));
                words = passage(src, tl, book, Integer.parseInt(m.group("c")), v);
            }
            if (words != null && TextPrep.castOn && !alreadyReadPeek(verseKeys(book, Integer.parseInt(m.group("c")), v))) {
                // People who talk in the passage get voices of their own; the rest is told by the usual voice.
                // The verses before it in the chapter are read as well (not said) to learn who speaks.
                List<String> before = verseContext(src, tl, book, Integer.parseInt(m.group("c")), v);
                List<String> both = new ArrayList<>(before);
                both.addAll(passageVerses(src, tl, book, Integer.parseInt(m.group("c")), v));
                BibleCast.bookHint = book;
                BibleCast.Result bc = BibleCast.annotateVerses(both, '\u00AB', '\u00BB', true, before.size());
                if (bc != null) words = bc.text;
            }
            String said = book == 0 ? "book not known" : v == null ? "a whole chapter, not read" : words == null ? "verses not found" : null;
            if (words != null && alreadyRead(verseKeys(book, Integer.parseInt(m.group("c")), v))) {
                words = null;
                said = "read already, only named";
            }
            // The page quotes the verse itself just before its reference (a memory verse): it is not read a second time.
            String english = words != null && tl && !fil ? passage(src, false, book, Integer.parseInt(m.group("c")), v) : null;
            String lb = lineBefore == null ? "" : lineBefore;
            String before = (m.start() < 40 && !lb.isEmpty() ? lb.substring(Math.max(0, lb.length() - 400)) + " " : "") + text.substring(0, m.start());
            if (words != null && (quotedBefore(before, words) || english != null && quotedBefore(before, english))) {
                words = null;
                said = "printed on the page just before, only named";
            }
            if (said == null) said = passageVerses(src, tl, book, Integer.parseInt(m.group("c")), v).size() + " verses read";
            note("\"" + m.group().trim() + "\" = " + (book == 0 ? "?" : ORDER[book - 1].replaceAll("^(\\d)", "$1 ") + " " + m.group("c")
                    + (v == null ? "" : ":" + v.replaceAll("\\s+", ""))) + ": " + said);
            String out = m.group();
            if (words != null) {
                words = words.replaceAll("[\\s,;:]+$", "");
                if (!words.matches(".*[.!?]$")) words += ".";
                // Marked as Bible text, so the Bible voice reads it (a man's when a woman tells the story).
                out += " \u2014 " + (TextPrep.bibleVoice ? TextPrep.BIBLE_ON + words + TextPrep.BIBLE_OFF : words) + "\u0003";
                any = true;
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(out));
        }
        m.appendTail(sb);
        // The separator after a quoted verse (";" or ")") would only be read as an odd pause.
        return any ? sb.toString().replaceAll("\u0003[\\s;,.)]*", " ").trim() : text;
    }

    /** Verses whose words were read since the reading began: the page they were read on (its lines' hashes). */
    private static final java.util.Map<String, java.util.Set<Integer>> readVerses = new java.util.HashMap<>();
    private static java.util.Set<Integer> pageNow = new java.util.HashSet<>();
    private static final java.util.Set<String> readNow = new java.util.HashSet<>();

    /**
     * The verses a citation names, one key each ("Gen 1:1-3" is 1:1, 1:2 and 1:3), so that "Genesis 1:1" read once is not read
     * again inside "Genesis 1:1-3" on the next page.
     */
    private static List<String> verseKeys(int book, int chapter, String spec) {
        List<String> keys = new ArrayList<>();
        for (String part : spec.split("\\s?,\\s?")) {
            part = part.trim();
            Matcher r = RANGE_PART.matcher(part);
            if (r.matches() && r.group(3) == null) {
                int from = Integer.parseInt(r.group(1)), to = Integer.parseInt(r.group(2));
                for (int v = from; v <= to && v < from + 200; v++) keys.add(book + ":" + chapter + ":" + v);
            } else if (part.matches("\\d+")) {
                keys.add(book + ":" + chapter + ":" + Integer.parseInt(part));
            } else {
                keys.add(book + ":" + chapter + ":" + part.replaceAll("\\s+", ""));
            }
        }
        return keys;
    }

    /** True when the page now being prepared is the page a verse was read on (a re-preparing or a rescan), not a scrolled-on one that shares a few lines. */
    private static boolean samePage(java.util.Set<Integer> at) {
        int common = 0;
        for (Integer h : pageNow) if (at.contains(h)) common++;
        int big = Math.max(at.size(), pageNow.size());
        return big > 0 && common * 10 >= big * 8;
    }

    /** The citation without the verses read already, when only some were ("1-3" with 1 read is "2-3"); else as it is. */
    private static synchronized String unreadSpec(int book, int chapter, String spec) {
        List<String> keys = verseKeys(book, chapter, spec);
        String pre = book + ":" + chapter + ":";
        List<Integer> open = new ArrayList<>();
        int shut = 0;
        for (String id : keys) {
            java.util.Set<Integer> at = readVerses.get(id);
            boolean readable = at == null || (samePage(at) && !readNow.contains(id));
            if (!id.startsWith(pre) || !id.substring(pre.length()).matches("\\d+")) return spec;
            if (readable) open.add(Integer.parseInt(id.substring(pre.length())));
            else shut++;
        }
        if (shut == 0 || open.isEmpty()) return spec;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < open.size(); ) {
            int j = i;
            while (j + 1 < open.size() && open.get(j + 1) == open.get(j) + 1) j++;
            if (sb.length() > 0) sb.append(", ");
            sb.append(open.get(i)).append(j > i ? "-" + open.get(j) : "");
            i = j + 1;
        }
        return sb.toString();
    }

    /** True when every verse of the citation was read already (and not on this very page). */
    private static synchronized boolean alreadyReadPeek(List<String> keys) {
        for (String id : keys) {
            java.util.Set<Integer> at = readVerses.get(id);
            if (at == null || (samePage(at) && !readNow.contains(id))) return false;
        }
        return true;
    }

    private static final Pattern CODE_TAG = Pattern.compile("\u00AB\u0004((?:c[mfud]\\d+(?:\\^[a-z@]+)?)?(?:~[a-z])?)\u0004"); // (empty: the storyteller says it)

    /** Takes the voice codes out of the quotations withVerses made, in order, and leaves plain quotation marks. */
    static String takeCodes(String text, List<String> codes) {
        Matcher m = CODE_TAG.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            codes.add(m.group(1));
            m.appendReplacement(sb, "\u00AB");
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** For the log: each reference on the page just prepared, the passage it was taken as, and whether its verses were read. */
    static final List<String> refNotes = java.util.Collections.synchronizedList(new ArrayList<>());

    static void note(String n) {
        if (refNotes.size() < 40) refNotes.add(n);
    }

    /** A new reading begins (the button): every verse may be read once again. */
    static synchronized void newReading() {
        readVerses.clear();
    }

    /** The page about to be prepared. The same page prepared again (a rescan) keeps its verses. */
    static synchronized void page(java.util.List<String> lines) {
        refNotes.clear();
        pageNow = new java.util.HashSet<>();
        for (String l : lines) if (!l.trim().isEmpty()) pageNow.add(l.trim().hashCode());
        readNow.clear();
    }

    /**
     * A verse is read once until the reading ends: a second time, on the page or on a later page, only the
     * reference is said. True when this verse was read already somewhere else.
     */
    private static synchronized boolean alreadyRead(List<String> keys) {
        boolean fresh = false;
        for (String id : keys) {
            java.util.Set<Integer> at = readVerses.get(id);
            if (at == null || (samePage(at) && !readNow.contains(id))) fresh = true;
        }
        if (!fresh) return true;
        for (String id : keys) {
            java.util.Set<Integer> at = readVerses.get(id);
            if (at == null || samePage(at)) {
                readVerses.put(id, pageNow);
                readNow.add(id);
            }
        }
        return false;
    }

    /**
     * A Tagalog quote of the verse the reference names (about as long as Ang Biblia's verse, so not just a few
     * words of it): the King James words of that verse, else null.
     */
    static String englishFor(String tagalogQuote, String ref) {
        Verses src = source;
        if (src == null || ref == null) return null;
        Matcher m = REF.matcher(ref);
        if (!m.find() || m.group("v") == null) return null;
        int book = bookNumber(m.group("n"), m.group("b"));
        if (book == 0) return null;
        int chapter = Integer.parseInt(m.group("c"));
        String en = passage(src, false, book, chapter, m.group("v")), tl = passage(src, true, book, chapter, m.group("v"));
        if (en == null || tl == null) return null;
        double size = tagalogQuote.length() / (double) tl.length();
        return size >= 0.6 && size <= 1.6 ? en.trim() : null;
    }

    /** The first reference with a verse in the text ("Acts 2:17"), or null. */
    static String firstRef(String text) {
        Matcher m = REF.matcher(text);
        while (m.find()) if (m.group("v") != null) return m.group();
        return null;
    }

    /** The line is a reference and nothing else. */
    static boolean onlyRef(String text) {
        return firstRef(text) != null && REF.matcher(text).replaceAll("").chars().noneMatch(Character::isLetter);
    }

    /**
     * The quote is the verse the reference names (most of its words are in the English Bible's verse, and it is
     * about as long): then the same verse from the Tagalog Bible, word for word as printed. Otherwise null.
     */
    static String quotedVerse(String quote, String ref) {
        Verses src = source;
        if (src == null || ref == null) return null;
        Matcher m = REF.matcher(ref);
        if (!m.find() || m.group("v") == null) return null;
        int book = bookNumber(m.group("n"), m.group("b"));
        if (book == 0) return null;
        int chapter = Integer.parseInt(m.group("c"));
        String en = passage(src, false, book, chapter, m.group("v")), tl = passage(src, true, book, chapter, m.group("v"));
        if (en == null || tl == null) return null;
        Set<String> verse = new HashSet<>();
        int verseCount = 0;
        for (String w : en.toLowerCase(Locale.ROOT).split("[^a-z]+")) if (w.length() >= 3) {
            verse.add(w);
            verseCount++;
        }
        int words = 0, found = 0;
        for (String w : quote.toLowerCase(Locale.ROOT).split("[^a-z]+")) if (w.length() >= 3) {
            words++;
            if (verse.contains(w)) found++;
        }
        if (words < 5 || verseCount == 0) return null;
        double share = found / (double) words, size = words / (double) verseCount;
        return share >= 0.75 && size >= 0.6 && size <= 1.4 ? tl : null;
    }

    private static String passage(Verses src, boolean tl, int book, int chapter, String spec) {
        List<String> vs = passageVerses(src, tl, book, chapter, spec);
        return vs.isEmpty() ? null : String.join(" ", vs);
    }

    /**
     * The verses that come before a passage in its chapter (up to forty), and the last few of the chapter before when the
     * chapter's own start is among them: where the Bible says who is speaking and to whom.
     */
    private static List<String> verseContext(Verses src, boolean tl, int book, int chapter, String spec) {
        List<String> out = new ArrayList<>();
        try {
            Matcher r = RANGE_PART.matcher(spec.split("\\s?,\\s?")[0].trim());
            int from;
            if (r.matches()) from = Integer.parseInt(r.group(1));
            else from = Integer.parseInt(spec.split("\\s?,\\s?")[0].trim());
            int first = Math.max(1, from - 40);
            if (first == 1 && chapter > 1) {
                List<String> tail = new ArrayList<>();
                for (int v = 40; v >= 1 && tail.size() < 3; v--) {
                    String t = src.get(tl, book, chapter - 1, v);
                    if (t != null) tail.add(0, t);
                }
                out.addAll(tail);
            }
            for (int v = first; v < from; v++) {
                String t = src.get(tl, book, chapter, v);
                if (t != null) out.add(t);
            }
        } catch (RuntimeException e) {
            return new ArrayList<>();
        }
        return out;
    }

    private static List<String> passageVerses(Verses src, boolean tl, int book, int chapter, String spec) {
        List<String> sb = new ArrayList<>();
        int count = 0;
        for (String part : spec.split("\\s?,\\s?")) {
            Matcher r = RANGE_PART.matcher(part.trim());
            int c = chapter, from, to, endChapter = chapter;
            if (r.matches()) {
                from = Integer.parseInt(r.group(1));
                if (r.group(3) != null) {
                    endChapter = Integer.parseInt(r.group(2));
                    to = Integer.parseInt(r.group(3));
                } else {
                    to = Integer.parseInt(r.group(2));
                }
            } else {
                try {
                    from = to = Integer.parseInt(part.trim());
                } catch (NumberFormatException e) {
                    continue;
                }
            }
            int v = from;
            while (count < MAX_VERSES && (c < endChapter || (c == endChapter && v <= to))) {
                String t = src.get(tl, book, c, v);
                if (t == null) {
                    if (c < endChapter) {
                        c++;
                        v = 1;
                        continue;
                    }
                    break;
                }
                sb.add(uncap(t));
                count++;
                v++;
            }
        }
        return sb;
    }

    private static final Pattern CAPS_WORD = Pattern.compile("(?<![\\p{L}])(\\p{Lu})(\\p{Lu}+)(?![\\p{L}])");

    /**
     * "AKO YAONG AKO NGA", "the LORD": a word in capitals is said as a word (a voice may spell "NGA" out letter by letter).
     * The verse's words stay the same.
     */
    static String uncap(String verse) {
        Matcher m = CAPS_WORD.matcher(verse);
        StringBuffer sb = new StringBuffer();
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + m.group(2).toLowerCase(Locale.ROOT)));
        m.appendTail(sb);
        return sb.toString();
    }

    static String expand(String text, boolean fil) {
        Matcher m = REF.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            boolean tagBook = TAGALOG_NAMES.contains(m.group("b"));
            boolean f = fil || tagBook;
            String out = book(m.group("n"), m.group("b"), f);
            if (m.group("v") != null) {
                out += (f ? " kabanata " : " chapter ") + m.group("c") + ", " + verses(m.group("v"), f);
            } else {
                out += (f ? " kabanata " : " chapters ") + m.group("c") + (f ? " hanggang " : " to ") + m.group("c2");
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(out));
        }
        m.appendTail(sb);
        return ranges(sb.toString(), fil);
    }

    private static final Pattern SAID = Pattern.compile("\\b(?:kabanata|chapters?)\\s(\\d{1,3})(?:,\\s(?:mga\\s)?(?:talata|verses?)\\s"
            + "(\\d{1,3}(?:(?:\\s(?:hanggang|to)\\s(?:(?:kabanata|chapter)\\s\\d{1,3}\\s(?:talata|verse)\\s)?|,\\s|\\s(?:at|and)\\s)\\d{1,3})*)"
            + "|\\s(?:hanggang|to)\\s(\\d{1,3}))");
    private static final Pattern NUM = Pattern.compile("\\d{1,3}");
    /** Book names in references are said in English ("Numbers", "Hebrews"), whatever language the page is in. */
    static volatile boolean englishNames = true;
    /**
     * A verse or chapter pointed to without its book ("sa talata 13", "mga talata 4-11", "kabanata 8", "v. 5",
     * "verses 3 and 4"): the word stays, the numbers are said in English like the rest of a reference.
     */
    private static final Pattern BARE = Pattern.compile("(?<![\\p{L}])((?:mga\\s)?(?:talata(?:ng)?|bersikulo|kabanata(?:ng)?)|verses?|chapters?|vv?\\.|vss?\\.|kab\\.|tal\\.)"
            // (Not a book's own chapter title, "Kabanata 1—Ang Pagkawasak ng Jerusalem": that stays in the book's language.)
            + "\\s?(\\d{1,3}(?:(?:\\s?[-–—]\\s?|\\s(?:hanggang|to|at|and)\\s|,\\s?)\\d{1,3}(?![\\d:]))*)(?![\\d:])(?!\\s*[–—]\\s*\\p{L})", Pattern.CASE_INSENSITIVE);

    private static String words(String s) {
        Matcher m = NUM.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) m.appendReplacement(sb, TextPrep.numberWords(Integer.parseInt(m.group())));
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * A reference the way people say it aloud, numbers in English in both languages: "Juan three verse sixteen",
     * "Bilang thirteen verses twenty-six to thirty", "Apocalipsis fourteen". Done just before speaking, so a
     * translation still sees the usual "kabanata 3, talata 16".
     */
    static String sayRefs(String text, boolean fil) {
        if (text.chars().noneMatch(Character::isDigit)) return text;
        // A book and its chapter alone first ("Apocalipsis 14", "Daniel 8 and 9", "1 Hari 18"), so the "1" of
        // "…3:16 at 1 Hari 18" isn't taken for one more verse.
        Matcher m = BOOK_CHAPTER.matcher(expand(text, fil));
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String c = words(m.group("c").replace(" hanggang ", " to ").replace(" at ", " and "));
            // Said the way people say it: "Daniel chapter eight", "chapters eight and nine".
            m.appendReplacement(sb, Matcher.quoteReplacement(book(m.group("n"), m.group("b"), fil || TAGALOG_NAMES.contains(m.group("b")))
                    + (c.matches(".*\\s(?:to|and)\\s.*") ? " chapters " : " chapter ") + c));
        }
        m.appendTail(sb);
        if (englishNames) {
            // A reference already spelled out ("Mateo kabanata 23", as a translation writes it) gets the English name too.
            m = BOOK_SAID.matcher(sb.toString());
            sb = new StringBuffer();
            while (m.find()) {
                String b = m.group("b"), o = m.group("o");
                String name = SAME_MAP.containsKey(b) ? SAME_MAP.get(b) : b;
                String ord = o == null ? "" : (o.equals("Unang") ? "First " : o.equals("Ikalawang") ? "Second " : "Third ");
                m.appendReplacement(sb, Matcher.quoteReplacement(ord + name));
            }
            m.appendTail(sb);
        }
        m = SAID.matcher(sb.toString());
        sb = new StringBuffer();
        while (m.find()) {
            String out;
            if (m.group(2) != null) {
                String tail = m.group(2);
                boolean plural = tail.matches(".*\\D.*");
                out = "chapter " + words(m.group(1)) + (plural ? " verses " : " verse ") + words(tail.replace(" hanggang ", " to ")
                        .replace(" at ", " and ").replace("kabanata", "chapter").replace("talata", "verse"));
            } else {
                out = "chapters " + words(m.group(1)) + " to " + words(m.group(3));
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(out));
        }
        m.appendTail(sb);
        m = BARE.matcher(sb.toString());
        sb = new StringBuffer();
        while (m.find()) {
            String w = m.group(1), l = w.toLowerCase(Locale.ROOT);
            boolean many = m.group(2).matches(".*\\D.*");
            // In English like the numbers, in both languages: "chapter one verse one", never "kabanata isa, bersikulo uno".
            boolean mga = l.startsWith("mga ");
            String base = mga ? l.substring(4) : l;
            boolean chap = base.startsWith("kab") || base.startsWith("chap");
            boolean plural = mga || many || base.endsWith("s") || base.endsWith("s.");
            w = (chap ? "chapter" : "verse") + (plural ? "s" : "");
            if (Character.isUpperCase(m.group(1).charAt(0))) w = Character.toUpperCase(w.charAt(0)) + w.substring(1);
            String nums = words(m.group(2).replaceAll("\\s?[-–—]\\s?", " to ").replace(" hanggang ", " to ").replace(" at ", " and "));
            m.appendReplacement(sb, Matcher.quoteReplacement(w + " " + nums));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static final Pattern MAYBE_BOOK = Pattern.compile("(?<![\\p{L}])(\\p{Lu}\\p{L}{5,})(?=\\.?\\s?\\d{1,3}\\s?:\\s?\\d)");
    private static final Set<String> KNOWN = new HashSet<>();
    private static final List<String> ONE_WORD = new ArrayList<>();

    static {
        KNOWN.addAll(Arrays.asList(ENGLISH));
        KNOWN.addAll(Arrays.asList(TAGALOG));
        for (String[] a : ABBR) KNOWN.add(a[0]);
        for (String n : ENGLISH) if (n.indexOf(' ') < 0) ONE_WORD.add(n);
        for (String n : TAGALOG) if (n.indexOf(' ') < 0) ONE_WORD.add(n);
    }

    /**
     * A book name with a slip of the pen right before chapter:verse ("Deuteonomio 34:10", "Jeremais 1:4",
     * "Apocalipsiss 14:6") becomes the book it must be: the only known name one letter away (two for long names).
     */
    static String fixNames(String text) {
        Matcher m = MAYBE_BOOK.matcher(text);
        StringBuffer sb = null;
        while (m.find()) {
            String w = m.group(1);
            if (KNOWN.contains(w)) continue;
            int allow = w.length() >= 9 ? 2 : 1, best = allow + 1;
            String pick = null;
            boolean tie = false;
            for (String k : ONE_WORD) {
                if (Math.abs(k.length() - w.length()) > allow) continue;
                int d = distance(w.toLowerCase(Locale.ROOT), k.toLowerCase(Locale.ROOT), allow);
                if (d < best) {
                    best = d;
                    pick = k;
                    tie = false;
                } else if (d == best && pick != null && !sameBook(k, pick)) {
                    tie = true; // two different books are as near: left as written
                }
            }
            if (pick == null || tie) continue;
            if (sb == null) sb = new StringBuffer();
            m.appendReplacement(sb, Matcher.quoteReplacement(pick));
        }
        if (sb == null) return text;
        m.appendTail(sb);
        return sb.toString();
    }

    private static boolean sameBook(String a, String b) {
        String x = SAME_MAP.containsKey(a) ? SAME_MAP.get(a) : a, y = SAME_MAP.containsKey(b) ? SAME_MAP.get(b) : b;
        return x.equals(y);
    }

    /** Letters to change, add, drop or swap to get from a to b; more than max is reported as max + 1. */
    static int distance(String a, String b, int max) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) d[i][0] = i;
        for (int j = 0; j <= b.length(); j++) d[0][j] = j;
        for (int i = 1; i <= a.length(); i++) {
            for (int j = 1; j <= b.length(); j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + c);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
                }
            }
        }
        return Math.min(d[a.length()][b.length()], max + 1);
    }

    /** After a reference, one more chapter and verse of the same book with no book named: "at 22:8–9", "; 4:1". */
    private static final Pattern SAME_BOOK_MORE = Pattern.compile("^(\\s?(?:,|;|\\bat\\b|\\band\\b|&)\\s?)(\\d{1,3}\\s?:\\s?\\d{1,3})(?![\\d])(?!\\s?(?:[AaPp]\\.?\\s?[Mm]\\b|ng (?:umaga|hapon|gabi|tanghali)))");

    /**
     * "Apocalipsis 19:10 at 22:8–9" names the book once for both: the second gets it too ("Apocalipsis 19:10 at
     * Apocalipsis 22:8–9"), so its verses are read and it is said as a reference, not "twenty-two, eight minus nine".
     */
    static String fillBooks(String text) {
        if (text.indexOf(':') < 0) return text;
        StringBuilder out = new StringBuilder(text);
        int from = 0;
        for (int guard = 0; guard < 40; guard++) {
            Matcher m = REF.matcher(out);
            if (!m.find(from)) break;
            from = m.end();
            Matcher more = SAME_BOOK_MORE.matcher(out.subSequence(m.end(), out.length()));
            if (!more.find()) continue;
            String book = (m.group("n") != null ? m.group("n") + " " : "") + m.group("b") + " ";
            out.insert(m.end() + more.start(2), book);
        }
        return out.toString();
    }

    /** How many references are in the text, and how many letters are outside them. */
    static int[] refShare(String text) {
        Matcher m = REF.matcher(text);
        int n = 0;
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            n++;
            m.appendReplacement(sb, " ");
        }
        m.appendTail(sb);
        return new int[]{n, (int) sb.toString().replaceAll("\\b(?:at|and)\\b", "").chars().filter(Character::isLetter).count()};
    }

    /**
     * True when the screen looks like Bible text: verse numbers 1, 2, 3... at the starts of lines (or on
     * lines of their own, or inside a paragraph), or a chapter heading like "Genesis 1" above numbered lines.
     */
    static boolean verseMode(List<String> lines) {
        List<Integer> nums = new ArrayList<>();
        int heading = 0, leading = 0, dotted = 0, longPlain = 0;
        boolean afterAlone = false;
        for (String line : lines) {
            String t = normalize(line);
            if (CHAPTER_HEAD.matcher(t).matches() || REF.matcher(t).matches()) heading++;
            if (STANDALONE.matcher(t).matches()) {
                Matcher n = Pattern.compile("\\d+").matcher(t);
                if (n.find()) nums.add(Integer.parseInt(n.group()));
                leading++;
                afterAlone = true;
                continue;
            }
            // Numbers inside references ("; 2 Timoteo 3:15") are not verse numbers.
            String bare = REF.matcher(t).replaceAll(" \u00A4 ");
            Matcher m = LEAD.matcher(bare);
            int had = nums.size();
            // (A chapter cited alone, "1 Chronicles 21" as a link of its own in a book, is not verse 1.)
            if (!NUM_BOOK.matcher(bare).find() && m.find()) {
                nums.add(Integer.parseInt(m.group(1)));
                leading++;
                if (LIST_MARK.matcher(bare).find()) dotted++;
            }
            Matcher in = INLINE.matcher(bare);
            while (in.find()) nums.add(Integer.parseInt(in.group(1)));
            // A long paragraph with no verse number in it (and not the words of a number on the line before it).
            if (nums.size() == had && !afterAlone && t.length() >= 150) longPlain++;
            afterAlone = false;
        }
        // A lesson's numbered list ("1. Ang mga propeta ay tinawag…", "2. Nagsasalita ang Diyos…") among paragraphs of
        // its own is not a Bible chapter: every number has a point after it, as a list's has, and there are long paragraphs
        // with no number at all, which a chapter does not have. (The owner's log: a Sabbath School day, numbered points
        // and all, was read wholly in the Bible voice.)
        if (dotted >= 2 && dotted == leading && longPlain >= 2) return false;
        int run = 0;
        for (int i = 0; i + 1 < nums.size(); i++) if (nums.get(i + 1) == nums.get(i) + 1) run++;
        // A long page of prose with a number here and there (a footnote number or a page number alone on its line, a
        // reference as a link of its own: an EGW book's foreword) is no Bible page: a chapter has a verse number every few
        // lines. (The owner's log: a whole Spirit of Prophecy foreword, translated, was read in the Bible voice.)
        int words = 0;
        for (String line : lines) words += line.trim().isEmpty() ? 0 : line.trim().split("\\s+").length;
        if (words > 400 && nums.size() * 60 < words) return false;
        // A study page that only cites verses ("Apocalipsis 1:1, 2" as a link of its own) is not a Bible page:
        // that needs verses numbered at the start of lines under the heading, or a run of 1, 2, 3...
        return run >= 2 || (heading > 0 && leading > 0);
    }

    private static final Pattern ODD_SPACE = Pattern.compile("[\\p{Z}\\t]+");
    private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cf}]+");
    private static final String SUPER_DIGITS = "\u2070\u00B9\u00B2\u00B3\u2074\u2075\u2076\u2077\u2078\u2079";

    /**
     * Bible apps write verse numbers as small superscripts ("¹ Ang") followed by thin or no-break spaces.
     * Turn those into plain digits and plain spaces so verse numbers are recognised.
     */
    static String normalize(String s) {
        s = INVISIBLE.matcher(s).replaceAll("");
        StringBuilder b = new StringBuilder(s.length() + 4);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            int d = SUPER_DIGITS.indexOf(ch);
            if (d >= 0) {
                // "patotoo ni Jesus.¹⁰ Ako'y" -> "patotoo ni Jesus. 10 Ako'y"
                if (b.length() > 0 && SUPER_DIGITS.indexOf(s.charAt(i - 1)) < 0 && b.charAt(b.length() - 1) != ' ') b.append(' ');
                b.append((char) ('0' + d));
                if (i + 1 < s.length() && SUPER_DIGITS.indexOf(s.charAt(i + 1)) < 0) b.append(' ');
            } else {
                b.append(ch);
            }
        }
        return ODD_SPACE.matcher(b).replaceAll(" ").trim();
    }

    /** Drops verse numbers so reading starts at the words: "1 Ang Dios..." is read "Ang Dios...". */
    static String stripVerseNumbers(String s) {
        s = normalize(s);
        String t = s.trim();
        if (STANDALONE.matcher(t).matches()) return "";
        Matcher m = LEAD.matcher(t);
        if (!NUM_BOOK.matcher(t).find() && m.find()) t = t.substring(m.end());
        return INLINE.matcher(t).replaceAll(" ").trim();
    }

    /** Dashes outside scripture: "10-15" is "10 to 15", "9:00-11:00" likewise, a spaced " - " is a pause. */
    private static String ranges(String s, boolean fil) {
        String to = fil ? " hanggang " : " to ";
        s = TIME_RANGE.matcher(s).replaceAll("$1" + to + "$2");
        s = NUM_RANGE.matcher(s).replaceAll("$1" + to + "$2");
        return SPACED_DASH.matcher(s).replaceAll(", ");
    }

    private static String book(String n, String b, boolean fil) {
        String name = EXPAND.containsKey(b) ? EXPAND.get(b) : b;
        if (englishNames) {
            // "Bilang" is said "Numbers", "2 Cronica" "Second Chronicles": the English name of the book.
            name = SAME_MAP.containsKey(name) ? SAME_MAP.get(name) : name;
            fil = false;
        }
        if (n == null) return name;
        if (fil) name = name.replaceFirst("^Kay ", ""); // "II Kay Timoteo" is said "Ikalawang Timoteo"
        int k = n.equals("1") || n.equals("I") ? 1 : n.equals("2") || n.equals("II") ? 2 : 3;
        String[] en = {"First", "Second", "Third"};
        String[] tl = {"Unang", "Ikalawang", "Ikatlong"};
        return (fil ? tl[k - 1] : en[k - 1]) + " " + name;
    }

    private static String verses(String spec, boolean fil) {
        String[] parts = spec.split("\\s?,\\s?");
        boolean plural = parts.length > 1;
        List<String> out = new ArrayList<>();
        for (String p : parts) {
            Matcher r = RANGE_PART.matcher(p.trim());
            if (r.matches()) {
                plural = true;
                if (r.group(3) != null) {
                    out.add(r.group(1) + (fil ? " hanggang kabanata " : " to chapter ") + r.group(2)
                            + (fil ? " talata " : " verse ") + r.group(3));
                } else {
                    out.add(r.group(1) + (fil ? " hanggang " : " to ") + r.group(2));
                }
            } else {
                out.add(p.trim());
            }
        }
        StringBuilder sb = new StringBuilder(fil ? (plural ? "mga talata " : "talata ") : (plural ? "verses " : "verse "));
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) sb.append(i == out.size() - 1 ? (fil ? " at " : " and ") : ", ");
            sb.append(out.get(i));
        }
        return sb.toString();
    }
}
