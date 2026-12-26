package com.zylena.screenreader;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns raw screen text into speakable pieces: strips what a voice would read badly (links, emoji,
 * symbols), splits into sentences, and tags each one English or Tagalog so Taglish text is spoken
 * by the right voice.
 */
final class TextPrep {
    static final String EN = "en";
    static final String FIL = "fil";

    static final class Seg {
        String text; // (only bibleQuote marks Bible words in it, while the page is being prepared)
        final String lang;
        /** Index of the screen line this came from (first and last line when several are joined). */
        final int line, lastLine;
        /** A short title line (no closing punctuation): the reader pauses a little longer around it. */
        final boolean heading;
        /** Already translated (Translate on): read as it is, never translated back. */
        final boolean translated;
        /** The Bible reference printed right after this text ("Acts 2:17"), when the text is a quoted verse. */
        String ref;
        /** Whose voice reads it: "m" a man's (a Bible verse, a man's point of view), "f" a woman's, "" the usual one. */
        String who = "";
        /** A story's characters: the voice of each quoted part of this text's paragraph, in order ("" the usual voice). */
        String[] cast;
        /** The kind of text the page is ("suspense", "romance", …; "" plain): the voice reads to suit it. */
        String mood = "";
        /** The page is a story with characters: all of it is read at the same loudness, a little under full. */
        boolean story;
        /** The storyteller's feeling in this sentence ("f" afraid, "d" sad, "a" angry, "j" glad, "h" tired), read at half strength; "" none. */
        String narrFeel = "";
        /** A scene change comes before this ("***", "Later that day"): a longer pause, a soft chime in a story. */
        boolean scene;
        /** A sound effect played as this is read ("knock", "thunder"; "" none), for stories. */
        String sfx = "";
        /** How many of those quoted parts came before this text, and whether it begins inside one. */
        int castFrom;
        boolean inQuote;
        /** A translation gave the paragraph more or fewer quoted parts than it had: who says which is no longer known. */
        boolean castLost;

        /** The same reader, verse and characters as that piece (a translation of it). */
        Seg like(Seg o) {
            ref = o.ref;
            who = o.who;
            cast = o.cast;
            mood = o.mood;
            story = o.story;
            castFrom = o.castFrom;
            inQuote = o.inQuote;
            castLost = o.castLost;
            sfx = o.sfx;
            scene = o.scene;
            narrFeel = o.narrFeel;
            return this;
        }

        Seg(String text, String lang, int line, int lastLine) {
            this(text, lang, line, lastLine, false);
        }

        Seg(String text, String lang, int line, int lastLine, boolean heading) {
            this(text, lang, line, lastLine, heading, false);
        }

        Seg(String text, String lang, int line, int lastLine, boolean heading, boolean translated) {
            this.text = text;
            this.lang = lang;
            this.line = line;
            this.lastLine = lastLine;
            this.heading = heading;
            this.translated = translated;
        }
    }

    private static final Pattern URL = Pattern.compile("(https?://|www\\.)\\S+", Pattern.CASE_INSENSITIVE);
    private static final Pattern EMAIL = Pattern.compile("\\S+@\\S+\\.\\S+");
    private static final Pattern PESO = Pattern.compile("(?:[₱]|\\b(?:PHP|Php|php|P)(?=\\s?\\d))\\s?(\\d[\\d,]*(?:\\.\\d+)?)");
    private static final Pattern IKA = Pattern.compile("\\b([Ii])ka-?\\s?(\\d{1,2})\\b");
    private static final String[] BILANG = {"", "isa", "dalawa", "tatlo", "apat", "lima", "anim", "pito", "walo", "siyam", "sampu"};

    /** "ika-5" is "ikalima", "ika-2" is "ikalawa", "ika-12" is "ika-labindalawa" (a voice would say "ika five"). */
    private static String tagalogOrdinals(String s) {
        java.util.regex.Matcher m = IKA.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            int n = Integer.parseInt(m.group(2));
            String word;
            if (n == 1) word = "una";
            else if (n == 2) word = "ikalawa";
            else if (n == 3) word = "ikatlo";
            else if (n == 4) word = "ikaapat";
            else if (n <= 10) word = "ika" + BILANG[n];
            else if (n < 20) word = "ikalabing-" + BILANG[n - 10];
            else word = m.group(0);
            if (Character.isUpperCase(m.group(1).charAt(0))) word = Character.toUpperCase(word.charAt(0)) + word.substring(1);
            // "ika-2 linggo" is said "ikalawang linggo"; before "ng"/"sa" or punctuation it stays "ikalawa".
            String after = s.substring(m.end());
            if (word.matches(".*[aeiou]$") && after.matches("^ (?!ng\\b|sa\\b|na\\b)\\p{L}[\\s\\S]*")) word += "ng";
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(word));
        }
        m.appendTail(sb);
        return sb.toString();
    }
    private static final Pattern DOLLAR = Pattern.compile("\\$\\s?(\\d[\\d,]*(?:\\.\\d+)?)");
    private static final Pattern PERCENT = Pattern.compile("(\\d)\\s?%");
    private static final Pattern JUNK = Pattern.compile("[\\p{So}\\p{Cs}\\p{Cn}\\p{Cf}•·●○◦▪■□▶►◀◄→←↑↓|~^*_#<>{}\\[\\]\\\\]+");
    private static final Pattern EMOTICON = Pattern.compile(
            "(?<![\\p{L}\\d])(?:<3+|</3|[:;=][-']?[)(DPp/\\\\|]+|[xX]D+|\\^[_.]*\\^|-_+-|T[_.]+T|>[_.]*<|[oO][_.]+[oO])(?![\\p{L}\\d])");
    // (Not before a small letter: "…kaagad, nang walang paliban" goes on, it is not a new sentence.)
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?…])\\s+(?!\\p{Ll})|\\n+");
    private static final Pattern SPACED_DOTS = Pattern.compile("\\.(?:\\s?\\.){2,}");
    private static final Pattern REPEAT_PUNCT = Pattern.compile("([.!?,])\\1{2,}");
    private static final Pattern SPACES = Pattern.compile("[\\p{Z}\\t]+"); // also thin and no-break spaces
    /** A name's initial, "Ellen G. White": the full stop isn't a sentence end, so the voice shouldn't pause. */
    private static final Pattern INITIAL = Pattern.compile("(?<![\\p{L}\\p{N}])(\\p{Lu})\\.(?=\\s*\\p{Lu}(?:\\p{Ll}|\\.))");
    private static final Pattern SHOUT = Pattern.compile("\\b\\p{Lu}{5,}\\b");
    private static final Pattern WORD = Pattern.compile("(?<![\\p{L}/])[\\p{L}/.]+(?![\\p{L}])");

    /** Chat shorthand and abbreviations a person would say in full. Keys are lower case. */
    private static final java.util.Map<String, String> SAY = new java.util.HashMap<>();

    static {
        String[] pairs = {
                "pls", "please", "plz", "please", "thx", "thanks", "tnx", "thanks", "ty", "thank you",
                "btw", "by the way", "idk", "I don't know", "omg", "oh my gosh", "asap", "as soon as possible",
                "w/", "with", "w/o", "without", "e.g.", "for example", "i.e.", "that is", "etc.", "et cetera",
                "vs.", "versus", "vs", "versus", "approx.", "about",
                // Taglish texting
                "lng", "lang", "nmn", "naman", "kc", "kasi", "ksi", "kasi", "sna", "sana", "pra", "para",
                "hnd", "hindi", "hndi", "hindi", "nde", "hindi", "ung", "yung", "yng", "yung", "tlga", "talaga",
                "sge", "sige", "slmt", "salamat", "sbi", "sabi", "d2", "dito", "dun", "doon",
                "nlng", "na lang", "khit", "kahit", "pde", "pwede", "pwd", "pwede", "cge", "sige", "aq", "ako",
                "mgnda", "maganda", "mhal", "mahal", "kmusta", "kumusta", "musta", "kumusta",
                "nyo", "ninyo", "nya", "niya", "sya", "siya", "pano", "paano", "bkt", "bakit", "nman", "naman",
                "nmn", "naman", "ngaun", "ngayon", "ngyn", "ngayon", "dba", "di ba", "diba", "di ba", "tlg", "talaga",
                "kht", "kahit", "lht", "lahat", "wla", "wala", "mron", "meron", "slamat", "salamat", "tnx po", "thanks po",
                "gud", "good", "mr.", "Mister", "mrs.", "Missus", "jr.", "Junior", "sr.", "Senior", "st.", "Saint", "mt.", "Mount",
                // Filipino titles and places
                "gng.", "Ginang", "bb.", "Binibini", "sto.", "Santo", "sta.", "Santa", "brgy.", "Barangay",
                "dr.", "Doctor", "atty.", "Attorney", "engr.", "Engineer", "pres.", "Presidente", "kgg.", "Kagalang-galang",
                "pr.", "Pastor", "ptr.", "Pastor", "bro.", "Brother", "sis.", "Sister", "blvd.", "Boulevard",
                "ave.", "Avenue", "hrs", "hours", "mins", "minutes"};
        for (int i = 0; i < pairs.length; i += 2) SAY.put(pairs[i], pairs[i + 1]);
    }

    /**
     * The Bible names Filipinos say the Spanish way: "Jesu-Cristo" is "Hesu Kristo", "Juan" is "Huwan". The phone's Tagalog voice
     * says them the English way, so they are respelled.
     */
    private static final String[][] TAGALOG_SAY = {
            {"Jesu-?Cristo|Hesu-?Kristo|Jesucristo|Hesukristo", "Hesu Kristo"},
            {"Jesus|Jesús", "Hesus"}, {"Cristo", "Kristo"}, {"Juan", "Huwan"}, {"Jose|José", "Ho-seh"},
            {"Judas", "Hudas"}, {"Santiago", "Santiyago"}};
    // (Only the names Filipinos say with an "h". Jericho, Jerusalem, Jordan, Juda, Josue, Jeremias and Jehova keep their "j": "Heriko"
    // was wrong (the owner).)
    // (Jose written apart with an "h" on its last "e": "Hose" and "Ho-se" were said "Hos" (the owner). Other names are left
    // as they are written: the voice says most of them well, and a respelling made Moises sound wrong (the owner: "don't
    // change a name that is already good"). A name it says badly is fixed in My pronunciations.)
    private static final Pattern[] TAGALOG_SAY_P = new Pattern[TAGALOG_SAY.length];

    static {
        for (int i = 0; i < TAGALOG_SAY.length; i++) {
            TAGALOG_SAY_P[i] = Pattern.compile("(?<![\\p{L}-])(?:" + TAGALOG_SAY[i][0] + ")(?![\\p{L}-])", Pattern.CASE_INSENSITIVE);
        }
    }

    /**
     * Settings, "Every Bible name the Tagalog way": a name of Ang Biblia written with letters Tagalog does not say as written, respelled
     * (words/bible_names.txt: "Ezechias" Ezekias, "Bethlehem" Betlehem, "Josaphat" Josafat); "j" and "c" stay, as Filipinos say them. A name the user fixed, or wrote as it is, is left their way. An English name a translation kept
     * ("Jericho", "Hezekiah") is first made the name Ang Biblia has ("Jerico", "Ezechias"). Only in a religious app (a Bible, EGW
     * Writings, Sabbath School): a story's "Jacob" stays Jacob.
     */
    static volatile boolean spanishNamesOn = true;
    static volatile java.util.Map<String, String> nameSay, nameEnglish;
    /** For "Hear Bible names" in Settings, where no religious app is being read. */
    static final ThreadLocal<Boolean> NAMES_ANYWHERE = new ThreadLocal<>();
    private static final Pattern CAP_WORD = Pattern.compile("(?<![\\p{L}'\u2019-])\\p{Lu}\\p{Ll}+(?:-\\p{L}+)*(?![\\p{L}])");

    static void loadNames(java.io.InputStream in) throws java.io.IOException {
        java.util.Map<String, String> m = new java.util.HashMap<>(2500), en = new java.util.HashMap<>(2000);
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                int t = line.indexOf('\t');
                if (t <= 0 || line.startsWith("#")) continue;
                if (line.startsWith("=")) en.put(line.substring(1, t), line.substring(t + 1).trim());
                else m.put(line.substring(0, t), line.substring(t + 1).trim());
            }
        }
        nameEnglish = en;
        nameSay = m;
    }

    static String spanishNames(String s) {
        java.util.Map<String, String> m = nameSay, en = nameEnglish;
        if (m == null || m.isEmpty() || en == null || !faithApp && NAMES_ANYWHERE.get() == null) return s;
        java.util.regex.Matcher x = CAP_WORD.matcher(s);
        if (!x.find()) return s;
        java.util.Set<String> mine = new java.util.HashSet<>();
        for (String[] p : says()) {
            mine.add(p[0].toLowerCase(Locale.ROOT));
            mine.add(p[1].toLowerCase(Locale.ROOT));
        }
        StringBuffer sb = new StringBuffer();
        do {
            String w = x.group();
            if (mine.contains(w.toLowerCase(Locale.ROOT))) continue;
            String tl = en.get(w), r = m.get(tl != null ? tl : w);
            if (r == null) r = tl; // ("Joseph" is "Jose", which the built-in names say "Ho-seh")
            if (r == null || tl != null && mine.contains(tl.toLowerCase(Locale.ROOT))) continue;
            x.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(r));
        } while (x.find());
        x.appendTail(sb);
        return sb.toString();
    }

    /** "-syon" is said "-shon" (liksyon = lik-SHON); the Tagalog voice says "lik-si-yon". */
    private static final Pattern SYON = Pattern.compile("(?<=\\p{L})([sS])([yY])([oO][nN])(?=g?\\b|es\\b)");

    private static final Pattern NAME = Pattern.compile("\\b[Zz][Yy][Ll][Ee][Nn][Aa]\\b");

    /**
     * ZYLENA is said like "Selena" with a Z (zuh-LEE-nuh), not "Zy-lena" or spelled out. Spelled for each
     * voice so it comes out that way: English "Zeleena", Tagalog "Zelina".
     */
    static String sayName(String s, String lang) {
        // A translation can bring back "Ellen G. White": the voice would stop at "G." as at a sentence end.
        s = eraDots(titles(s, FIL.equals(lang))); // "A.D." first, or "A." would be taken for an initial
        s = INITIAL.matcher(s).replaceAll("$1 ").replace("  ", " ");
        return sayDates(NAME.matcher(s).replaceAll(FIL.equals(lang) ? "Zelina" : "Zeleena"), lang);
    }

    /**
     * A title or a shortened first name before a name is said in full: "Mrs. White" would stop at "Mrs." as at
     * a sentence end. A translation brings these back even when the page said "Missus".
     */
    private static final String[][] TITLES = {
            {"Mrs", "Missus", "Misis"}, {"Mr", "Mister", "Mister"}, {"Ms", "Miz", "Miz"}, {"Dr", "Doctor", "Doktor"}, // first four
            {"Rev", "Reverend", "Reberendo"}, {"Eld", "Elder", "Elder"}, {"Pr", "Pastor", "Pastor"}, {"Ptr", "Pastor", "Pastor"},
            {"Gng", "Ginang", "Ginang"}, {"Bb", "Binibini", "Binibini"}, {"Sto", "Santo", "Santo"}, {"Sta", "Santa", "Santa"},
            {"St", "Saint", "Saint"}, {"Mt", "Mount", "Bundok"}, {"Prof", "Professor", "Propesor"}, {"Gen", "General", "Heneral"},
            {"Capt", "Captain", "Kapitan"}, {"Col", "Colonel", "Koronel"}, {"Gov", "Governor", "Gobernador"}, {"Pres", "President", "Pangulong"},
            {"Wm", "William", "William"}, {"Geo", "George", "George"}, {"Chas", "Charles", "Charles"}, {"Thos", "Thomas", "Thomas"},
            {"Jas", "James", "James"}, {"Jno", "John", "John"}, {"Jos", "Joseph", "Joseph"}, {"Benj", "Benjamin", "Benjamin"},
            {"Robt", "Robert", "Robert"}, {"Saml", "Samuel", "Samuel"}, {"Edw", "Edward", "Edward"}, {"Hy", "Henry", "Henry"}};
    private static final Pattern[] TITLE_P = new Pattern[TITLES.length];

    static {
        // Only before a capitalized name: "Gen. 1:1" (Genesis) has a number after it.
        for (int i = 0; i < TITLES.length; i++) TITLE_P[i] = Pattern.compile("\\b" + TITLES[i][0]
                + (i < 4 ? "\\.?" : "\\.") + "(?=\\s+\\p{Lu}\\p{Ll})"); // "Mr", "Mrs", "Ms", "Dr" without a full stop too
    }

    static String titles(String s, boolean fil) {
        for (int i = 0; i < TITLES.length; i++) {
            if (s.indexOf(TITLES[i][0]) < 0) continue;
            s = TITLE_P[i].matcher(s).replaceAll(TITLES[i][fil ? 2 : 1]);
        }
        return s;
    }

    /** Settings: Bible names said the Tagalog way ("Jesus" as "Hesus"), and "-syon" said "-shon". */
    static volatile boolean respellNames = true, respellSyon = true;
    /** Settings: a year is said "eighteen forty-four", and page numbers in a Tagalog text are said in English. */
    static volatile boolean sayYears = true, pagesEnglish = true;

    /** Settings: the old contractions of Ang Biblia and old Tagalog ("siya'y", "sapagka't", "Dios") said the way people say them today. */
    static volatile boolean modernSpelling = true;

    // The apostrophe in "siya'y" and "bawa't" is a stop for the phone's voice ("si-ya-y"): a halting, foreign way of saying it. Said out
    // as the words they are (siya ay, bawat), it flows.
    private static final String[][] FUSED = {
            {"sapagka't", "sapagkat"}, {"datapuwa't", "datapuwat"}, {"bawa't", "bawat"}, {"nguni't", "ngunit"}, {"kaya't", "kayat"}, {"sakali't", "sakalit"},
            {"saka't", "sakat"}, {"samantalang", "samantalang"}};
    private static final Pattern CONTRACT_Y = Pattern.compile("(?<=[aeiouAEIOU])['\u2019][yY](?![\\p{L}])");
    /**
     * Ang Biblia writes "panahon ay" as "panaho'y", "gayon ay" as "gayo'y", "Panginoon ay" as "Panginoo'y": the n is lost with the
     * apostrophe. Said as "panaho ay" it is wrong; the n goes back. (The stems are the words of the Tagalog Bible that come only
     * with an n.)
     */
    private static final Set<String> N_STEMS = new HashSet<>(Arrays.asList((
            "aki ami anoma bakaha baya daa daho diya doo farao ganya gayo halamana ila iya kabuluka kabuoa kagalaka kagibaa "
            + "kahulihuliha kahuluga kaligtasa kaluwalhatia kamataya kapalalua kapayapaa karamiha kasangkapa kasiraa "
            + "kataastaasa katawa katibaya katotohana katuwira kautusa kinabukasa kinagabiha kinaumagaha lama ma magkagayo "
            + "nagkagayo nama ngayo niyao panaho pangala panginoo paraa patunga roo sanglibuta sinoma tawagi unaha yao ").trim().split(" ")));
    private static final Pattern STEM_Y = Pattern.compile("(?<![\\p{L}'\u2019-])(\\p{L}*[aeiouAEIOU])['\u2019][yY](?![\\p{L}])");

    static String restoreN(String s) {
        if (s.indexOf('\'') < 0 && s.indexOf('\u2019') < 0) return s;
        java.util.regex.Matcher m = STEM_Y.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String w = m.group(1);
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(N_STEMS.contains(w.toLowerCase(Locale.ROOT)) ? w + "n ay" : m.group()));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static final Pattern CONTRACT_T = Pattern.compile("(?<=[aeiouAEIOU])['\u2019][tT](?![\\p{L}])");
    private static final Pattern DIOS = Pattern.compile("(?<![\\p{L}-])(D)(ios)(?![\\p{L}-])", Pattern.CASE_INSENSITIVE);

    static String modernTagalog(String s) {
        if (s.indexOf('\'') < 0 && s.indexOf('\u2019') < 0 && !DIOS.matcher(s).find()) return s;
        for (String[] f : FUSED) {
            if (f[0].equals(f[1])) continue;
            java.util.regex.Matcher fm = Pattern.compile("(?<![\\p{L}-])" + f[0].replace("'", "['\u2019]") + "(?![\\p{L}-])", Pattern.CASE_INSENSITIVE).matcher(s);
            StringBuffer fb = new StringBuffer();
            while (fm.find()) fm.appendReplacement(fb, Character.isUpperCase(fm.group().charAt(0)) ? Character.toUpperCase(f[1].charAt(0)) + f[1].substring(1) : f[1]);
            fm.appendTail(fb);
            s = fb.toString();
        }
        s = restoreN(s);
        s = CONTRACT_Y.matcher(s).replaceAll(" ay");
        s = CONTRACT_T.matcher(s).replaceAll(" at");
        java.util.regex.Matcher d = DIOS.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (d.find()) d.appendReplacement(sb, Character.isUpperCase(d.group(1).charAt(0)) ? "Diyos" : "diyos");
        d.appendTail(sb);
        return sb.toString();
    }

    /**
     * Words the phone's Tagalog voice says wrong, respelled the way that comes out right: Tagalog words it
     * stumbles on, and English words in a Taglish story ("us", "earlier") said with the Tagalog voice. Only for
     * that voice, so the English voice still says "us". A line in "My pronunciations" for the same word wins.
     */
    static final String[][] VOICE_SAY = {
            {"Gentil", "hentil"}, {"Sigurado ka okay", "Okay ka lang"}, {"earlier", "earliier"}, {"us", "as"},
            {"realizing", "realiziing"}, {"sumuway", "sumuwai"}, {"pung", "pong"}, {"tutubos", "tu-tu-bus"},
            {"gayon", "ga-yon"}, {"haling", "ha-ling"}, {"magkagayo'y", "magkagayoy"}, {"nangabuksan", "na-nga-buk-san"},
            // The owner's own fixes, heard on the phone's Tagalog voice (Nov 2026).
            {"panaho'y", "pa-na-hoy"}, {"lutuang-bakal", "lu-tu-ang-bakal"}, {"pagibig", "pag-ibig"}, {"tabak", "ta-bak"},
            {"sinubok", "si-nu-book"}, {"bulaan", "bula-an"}, {"diosdiosan", "dios-dyosan"}, {"sinoman", "si-no-man"},
            {"sinagoga", "si-na-go-ga"}, {"luklukang", "luk-lu-kang"}, {"wari", "wa-ri"}, {"Bukalan", "Buka-lan"},
            {"magpalaanakin", "mag-pa-la-ana-kin"}, {"kinapal", "kina-pal"}, {"supilin", "su-pil-lin"}, {"propesiya", "pro-pe-si-ya"},
            {"ganapin", "ga-na-pin"}, {"mangawala", "ma-nga-wala"}, {"katisuran", "ka-ti-suran"},
            // Heard wrong with "Sounds wrong" (Dec 2026): a misprint in The Desire of Ages' Tagalog, and the Spanish "Verbo".
            {"himppawid", "himpapawid"}, {"Verbo", "Berbo"}, {"patotoo", "pa-to-to-o"},
            // The owner's My pronunciations (Dec 2026), built in for everyone.
            {"Jesukristo", "Hesucristo"}, {"sumasaatin", "su-masa-atin"}, {"santinakpan", "san-ti-nak-pan"}, {"nakatarok", "naka-tarok"},
            {"pagtubos", "pag-tu-bos"}, {"aahon", "ah-ah-hoon"}, {"ilawang", "i-la-wang"}, {"kondisyon", "kondis-yon"},
            {"sumasa", "su-ma-sa"}, {"bumangong", "bu-ma-ngon-nang"}, {"kati", "ka-ti"}, {"ibabaling", "i-ba-ba-ling"}};
    private static final Pattern[] VOICE_SAY_P = new Pattern[VOICE_SAY.length];

    static {
        for (int i = 0; i < VOICE_SAY.length; i++) VOICE_SAY_P[i] = Pattern.compile("(?<![\\p{L}\\d'\u2019])"
                + Pattern.quote(VOICE_SAY[i][0]).replace("'", "\\E['\u2019]\\Q") + "(?![\\p{L}\\d'\u2019])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static String voiceSay(String s) {
        for (int i = 0; i < VOICE_SAY.length; i++) {
            boolean mine = false;
            for (String[] p : says()) if (p[0].equalsIgnoreCase(VOICE_SAY[i][0])) mine = true;
            if (!mine) s = VOICE_SAY_P[i].matcher(s).replaceAll(java.util.regex.Matcher.quoteReplacement(VOICE_SAY[i][1]));
        }
        // "karne ng usa" (venison): the deer, not the "U.S.A." the voice made of it. Only written small, so the country stays.
        boolean mineUsa = false;
        for (String[] p : says()) if (p[0].equalsIgnoreCase("usa")) mineUsa = true;
        if (!mineUsa) s = USA_DEER.matcher(s).replaceAll("u-sa");
        return s;
    }

    private static final Pattern USA_DEER = Pattern.compile("(?<![\\p{L}\\d'\u2019-])usa(?![\\p{L}\\d'\u2019-])");

    /**
     * Learning from "Fix a word": when the owner has split two a's apart in their own fixes ("bulaan" = "bula-an"), the voice runs
     * them together, so the same is done to the other uncommon words with "aa" (the common ones it already says right).
     * Only "aa": the other pairs ("ua", "ea", "oo") are common in the English words of a Taglish text.
     */
    static volatile boolean learnFixes = true;
    private static final Set<String> AA_COMMON = new HashSet<>(Arrays.asList((
            "aalalahanin aalisin aariin aariing alaala alapaap balaam bataan bayaan canaan daraan dumaan galaad higaan "
            + "hilagaan ikaanim ikaapat inaakala inaasahan inalaala itataas itinaas kaalaman kaaliwan kaarawan kaawaan kaaway "
            + "kabataan kabulaanan kadakilaan kadustaan kagibaan kaitaasan kakutyaan kalayaan kapamahalaan kapayapaan "
            + "karalitaan karayaan kasaganaan kasakunaan kasamaan kasamaang kasiraan kataasan kataastaasan katandaan maaaring "
            + "maalaman maasias mabalitaan makaraan mangaawit mataas matataas naalaala naalaman nabalitaan nagdaan nagkaanak "
            + "nakakaalam nakaraan nakukutaan paanan paanong pababayaan pabayaan pagaani pagkaalipin pagkaraan paraan paraang "
            + "paraanin pinabayaan pinakaalaala pinakaari pinaraan talaan maaga maari maunawaan unawaan nauunawaan mauunawaan naunawaan pagkaunawaan ").trim().split(" ")));
    private static final Pattern AA_WORD = Pattern.compile("(?<![\\p{L}'\u2019-])\\p{Ll}{4,}(?![\\p{L}'\u2019-])");

    /** The built-in fixes ("bulaan", "magpalaanakin") already show it, so it is on unless turned off. */
    private static boolean learnedAa() {
        return learnFixes;
    }

    /** The old plural verbs "nangabuksan", "mangawala", "nangagsisi": the voice runs "nanga" together, so it is said "na-nga-". */
    private static final Pattern NGA_WORD = Pattern.compile("(?<![\\p{L}'\u2019-])([MmNn])anga(\\p{L}{3,})(?![\\p{L}'\u2019-])");

    private static String learnedSplits(String s) {
        // Learnt from the owner's "nangabuksan" = "na-nga-buk-san" and "mangawala" = "ma-nga-wala": every such word (about 1,700 in the Bible).
        if (learnedAa() && (s.contains("anga") || s.contains("ANGA"))) {
            java.util.Set<String> own = new java.util.HashSet<>();
            for (String[] p : says()) own.add(p[0].toLowerCase(Locale.ROOT));
            java.util.regex.Matcher m = NGA_WORD.matcher(s);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                if (own.contains(m.group().toLowerCase(Locale.ROOT))) continue;
                String rest = m.group(2);
                // "nangagsisi", "mangagsabi": the prefix is "nangag-" ("na-ngag-sisi"), not "na-nga-gsisi".
                boolean ag = rest.length() > 1 && (rest.charAt(0) == 'g' || rest.charAt(0) == 'G') && "aeiouAEIOU".indexOf(rest.charAt(1)) < 0;
                m.appendReplacement(sb, m.group(1) + (ag ? "a-ngag-" + rest.substring(1) : "a-nga-" + rest));
            }
            m.appendTail(sb);
            s = sb.toString();
        }
        if (s.indexOf("aa") < 0 && s.indexOf("Aa") < 0 || !learnedAa()) return s;
        java.util.Set<String> mine = new java.util.HashSet<>();
        for (String[] p : says()) {
            mine.add(p[0].toLowerCase(Locale.ROOT));
            for (String w : p[1].toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) mine.add(w);
        }
        // (A respelling that doubles a vowel on purpose, "earliier", "realiziing", is left as it is.)
        for (String[] p : VOICE_SAY) for (String w : p[1].toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) mine.add(w);
        java.util.regex.Matcher m = AA_WORD.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String w = m.group();
            if (w.length() < 5 || AA_COMMON.contains(w) || mine.contains(w)) continue;
            // (Splitting "uu" and "ii" too was tried: "titi-isin" and "kasu-utang" sounded worse, the owner heard.)
            String split = w.replace("aa", "a-a");
            if (split.equals(w)) continue;
            m.appendReplacement(sb, split);
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * A vowel standing alone ("A.", "titik A", "O Panginoon"): the Tagalog voice said "A" as the English letter "ey" (the owner).
     * Written as the Tagalog sound instead: ah, eh, ih, oh, uh. Also a vowel on its own between hyphens, where a word is split for
     * the voice: "a-ahon" was said "ey-ahon" (the owner), now "ah-ahon". Not inside an abbreviation ("A.D.") or a contraction,
     * and not a roman numeral after a chapter, book or king ("Kabanata I", "Hari I").
     */
    private static final Pattern LONE_VOWEL = Pattern.compile(
            "(?<![\\p{L}\\d'\u2019.])(?<!(?:[Kk]abanata|[Bb]ahagi|[Aa]klat|[Tt]omo|[Hh]ari|[Ss]eksiyon|[Ss]eksyon|[Cc]hapter|[Bb]ook) )"
                    + "([AEIOUaeiou])(?![\\p{L}\\d'\u2019]|\\.\\s?\\p{L}\\.)");

    static String loneVowels(String s) {
        java.util.regex.Matcher m = LONE_VOWEL.matcher(s);
        if (!m.find()) return s;
        StringBuffer sb = new StringBuffer();
        // A word spelled by the user ("ilawang = i-la-wang"), or built in, is said exactly as it is written: the "h" made it "ih-la-wang",
        // which the Bible voice said differently from the storyteller.
        java.util.Set<String> typed = new java.util.HashSet<>();
        for (String[] p : says()) typed.add(p[1].toLowerCase(Locale.ROOT));
        for (String[] p : VOICE_SAY) typed.add(p[1].toLowerCase(Locale.ROOT)); // (the built-in ones too, written as they are to be said)
        do {
            if (!typed.isEmpty()) {
                int a = m.start(), z = m.end();
                while (a > 0 && (Character.isLetter(s.charAt(a - 1)) || s.charAt(a - 1) == '-')) a--;
                while (z < s.length() && (Character.isLetter(s.charAt(z)) || s.charAt(z) == '-')) z++;
                if (typed.contains(s.substring(a, z).toLowerCase(Locale.ROOT))) {
                    m.appendReplacement(sb, m.group(1));
                    continue;
                }
            }
            // The word "o" ("ito o iyon", or) is a Tagalog word the voice knows: left as it is, unless it is a split word's piece.
            boolean orWord = m.group(1).equals("o") && (m.start() == 0 || s.charAt(m.start() - 1) != '-')
                    && (m.end() >= s.length() || s.charAt(m.end()) != '-');
            m.appendReplacement(sb, orWord ? "o" : m.group(1) + "h");
        } while (m.find());
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * Bible names left in English by the translator ("Si Joseph" in one paragraph, "Si Jose" in the next): always the name as Ang
     * Biblia has it, the name the verses read from it say and the one heard in church; the Tagalog voice also says these well.
     * Not when a surname follows ("Joseph Bates", "John Wesley"): another person.
     */
    private static final String[][] BIBLE_NAMES = {
            {"Joseph", "Jose"}, {"Judah", "Juda"}, {"Reuben", "Ruben"}, {"Zebulun", "Zabulon"}, {"Asher", "Aser"}, {"Naphtali", "Nephtali"},
            {"Moses", "Moises"}, {"Joshua", "Josue"}, {"Noah", "Noe"}, {"Eve", "Eva"}, {"Sarah", "Sara"}, {"Rebekah", "Rebeca"},
            {"Rachel", "Raquel"}, {"Leah", "Lea"}, {"Ishmael", "Ismael"}, {"Hagar", "Agar"}, {"Enoch", "Enoc"}, {"Elijah", "Elias"},
            {"Elisha", "Eliseo"}, {"Isaiah", "Isaias"}, {"Jeremiah", "Jeremias"}, {"Solomon", "Salomon"}, {"Hezekiah", "Ezechias"},
            {"Jonah", "Jonas"}, {"Zechariah", "Zacarias"}, {"Zacharias", "Zacarias"}, {"Mary", "Maria"}, {"Martha", "Marta"},
            {"Lazarus", "Lazaro"}, {"Peter", "Pedro"}, {"Paul", "Pablo"}, {"Andrew", "Andres"}, {"Philip", "Felipe"},
            {"Thomas", "Tomas"}, {"Matthew", "Mateo"}, {"Mark", "Marcos"}, {"Luke", "Lucas"}, {"Stephen", "Esteban"},
            {"Timothy", "Timoteo"}, {"Barnabas", "Bernabe"}, {"Cornelius", "Cornelio"}, {"Nicodemus", "Nicodemo"},
            {"Zacchaeus", "Zaqueo"}, {"Herod", "Herodes"}, {"Pilate", "Pilato"}, {"Pharaoh", "Faraon"}, {"Egypt", "Egipto"},
            {"Nebuchadnezzar", "Nabucodonosor"}, {"Gideon", "Gedeon"}, {"Naomi", "Noemi"}, {"Galilee", "Galilea"},
            {"John", "Juan"}, {"Satan", "Satanas"}, {"Seth", "Set"}, {"Methuselah", "Matusalem"},
            {"Rebecca", "Rebeca"}};
    private static final Pattern[] BIBLE_NAMES_P = new Pattern[BIBLE_NAMES.length];

    static {
        for (int i = 0; i < BIBLE_NAMES.length; i++) {
            BIBLE_NAMES_P[i] = Pattern.compile("(?<![\\p{L}'\u2019-])" + BIBLE_NAMES[i][0]
                    + "(?=(?:['\u2019]s)?(?![\\p{L}'\u2019-]))(?!\\s+\\p{Lu}\\p{Ll})");
        }
    }

    static String bibleNames(String s) {
        for (int i = 0; i < BIBLE_NAMES.length; i++) {
            if (s.contains(BIBLE_NAMES[i][0])) s = BIBLE_NAMES_P[i].matcher(s).replaceAll(BIBLE_NAMES[i][1]);
        }
        return s;
    }

    static String sayTagalog(String s) {
        s = voiceSay(s);
        if (modernSpelling) {
            s = modernTagalog(s);
            s = voiceSay(s); // a word the contraction gave back ("gayo'y" is "gayon ay") is said as it is said anywhere else
        }
        if (spanishNamesOn) s = spanishNames(s);
        s = learnedSplits(s);
        if (respellNames) for (int i = 0; i < TAGALOG_SAY.length; i++) {
            // A name in My pronunciations is said the user's way, even "Moises = Moises" (as it is written): no respelling.
            boolean mine = false;
            for (String[] p : says()) mine |= TAGALOG_SAY_P[i].matcher(p[0]).matches() || TAGALOG_SAY_P[i].matcher(p[1]).matches();
            if (!mine) s = TAGALOG_SAY_P[i].matcher(s).replaceAll(TAGALOG_SAY[i][1]);
        }
        s = loneVowels(s); // (after the names: a lone vowel in them gets its "h", not said as the English letter)
        if (!respellSyon) return s;
        // A word the user has said how to say is left exactly so.
        java.util.Set<String> mine = new java.util.HashSet<>();
        for (String[] p : says()) for (String w : p[1].toLowerCase(Locale.ROOT).split("[^\\p{L}]+")) mine.add(w);
        java.util.regex.Matcher m = SYON.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            int a = m.start(), z = m.end();
            while (a > 0 && Character.isLetter(s.charAt(a - 1))) a--;
            while (z < s.length() && Character.isLetter(s.charAt(z))) z++;
            if (mine.contains(s.substring(a, z).toLowerCase(Locale.ROOT))) continue;
            m.appendReplacement(sb, m.group(1) + (Character.isUpperCase(m.group(2).charAt(0)) ? "H" : "h") + m.group(3));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * The words exactly as the voice gets them: names and titles in full, references and years said out, the
     * user's own fixes, and last the respelling for the Tagalog voice. "Fix a word" shows the words before
     * the fixes and the respelling, so what is tapped there is what is printed.
     */
    /**
     * A stutter written out ("L-lalabas", "W-w-what", "I-I'm"): a lone consonant said as a letter ("el") is wrong; the
     * first syllable is said again instead, so it is heard as a stutter: "la-lalabas", "wha-wha-what".
     */
    private static final Pattern STUTTER = Pattern.compile("(?<![\\p{L}'-])([B-DF-HJ-NP-TV-Zb-df-hj-np-tv-z])((?:-\\1)*)-(\\1[\\p{L}']{2,})", Pattern.CASE_INSENSITIVE);
    private static final Pattern FIRST_SYLLABLE = Pattern.compile("^[^aeiouAEIOU]*[aeiouAEIOU]+");

    /** Marks where a stutter stops for a moment; Speaker says each piece apart with a silence between. */
    static final char HALT = '\u0007';
    /** "I-I'm", "I-I-I can't": the pronoun said again. */
    private static final Pattern STUTTER_I = Pattern.compile("(?<![\\p{L}'-])(I)((?:-I)*)-(I(?:['\u2019]\\p{L}+)?)(?![\\p{L}'\u2019])");

    static String stutter(String s) {
        if (s.indexOf('-') < 0) return s;
        java.util.regex.Matcher m = STUTTER.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String word = m.group(3);
            java.util.regex.Matcher f = FIRST_SYLLABLE.matcher(word);
            String syl = f.find() ? f.group() : m.group(1);
            int times = 1 + m.group(2).length() / 2;
            // Real stuttering repeats the beginning of a word, with a stop between each try (about a third of a second).
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < times; i++) out.append(i == 0 ? syl : syl.toLowerCase(Locale.ROOT)).append(HALT);
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(out + word));
        }
        m.appendTail(sb);
        java.util.regex.Matcher mi = STUTTER_I.matcher(sb);
        StringBuffer sb2 = new StringBuffer();
        while (mi.find()) {
            StringBuilder out = new StringBuilder("I").append(HALT);
            for (int i = 0; i < mi.group(2).length() / 2; i++) out.append("I").append(HALT);
            mi.appendReplacement(sb2, java.util.regex.Matcher.quoteReplacement(out + mi.group(3)));
        }
        mi.appendTail(sb2);
        return sb2.toString();
    }

    /** Text for a voice that says it whole (samples, saved audio): the stops of a stutter become commas. */
    static String withoutHalts(String s) {
        return s.indexOf(HALT) < 0 ? s : s.replace(String.valueOf(HALT), ", ");
    }

    static String say(String text, String lang) {
        String s = userFix(sayName(stutter(text), lang));
        if (!FIL.equals(lang)) return s;
        String r = sayTagalog(s);
        return r.equals(s) ? s : userFix(r); // an older fix may be for the respelled word ("impreshon")
    }

    /** "SABBATH" becomes "Sabbath" so a voice says the word instead of spelling it; short acronyms stay. */
    /** "December 01" is said "December one", not "December zero one". */
    private static final Pattern DAY_ZERO = Pattern.compile("(?i)\\b(January|February|March|April|May|June|July|August|September|October|November|December"
            + "|Enero|Pebrero|Marso|Abril|Mayo|Hunyo|Hulyo|Agosto|Setyembre|Oktubre|Nobyembre|Disyembre)\\.?\\s+0(\\d)\\b");

    private static String unshout(String s) {
        java.util.regex.Matcher m = SHOUT.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String w = m.group();
            m.appendReplacement(sb, w.charAt(0) + w.substring(1).toLowerCase(Locale.ROOT));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String sayInFull(String s) {
        java.util.regex.Matcher m = WORD.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String w = m.group();
            String full = SAY.get(w.toLowerCase(Locale.ROOT));
            // "E.G. White" is a name's initials, not "e.g."
            if (full != null && w.matches("(?:\\p{Lu}\\.)+") && (w.equalsIgnoreCase("e.g.") || w.equalsIgnoreCase("i.e."))) full = null;
            if (full == null && w.endsWith(".")) {
                // "Pls." or "lng." at a sentence end: expand the word, keep the full stop.
                String bare = SAY.get(w.substring(0, w.length() - 1).toLowerCase(Locale.ROOT));
                if (bare != null) full = bare + ".";
            }
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(full != null ? full : w));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Words that are Tagalog and not also common English words. */
    private static final Set<String> TAGALOG = new HashSet<>(Arrays.asList(
            "ang", "ng", "mga", "sa", "na", "ay", "ako", "ikaw", "ka", "mo", "ko", "siya", "kami", "tayo",
            "kayo", "sila", "ito", "iyan", "yan", "yun", "iyon", "hindi", "di", "wala", "mayroon", "meron",
            "po", "opo", "ho", "oho", "ba", "naman", "lang", "lamang", "din", "rin", "pa", "nang", "kung",
            "kapag", "pag", "para", "kasi", "pero", "ngunit", "salamat", "paki", "pakiusap", "magandang",
            "umaga", "tanghali", "hapon", "gabi", "kumusta", "kamusta", "ano", "sino", "saan", "kailan",
            "bakit", "paano", "ilan", "magkano", "mahal", "gusto", "ayaw", "oo", "tapos", "sige", "talaga",
            "sobra", "muna", "ulit", "daw", "raw", "pala", "nga", "ni", "kay", "si", "sina", "nina", "dito",
            "doon", "diyan", "ngayon", "bukas", "kahapon", "araw", "linggo", "buwan", "taon", "mag", "nag",
            "pumunta", "gawa", "kain", "inom", "tulog", "bahay", "tao", "kaibigan", "pamilya", "trabaho",
            "pasok", "uwi", "alis", "balik", "sabi", "sabihin", "tingnan", "tignan", "basahin", "buksan",
            "isara", "pindutin", "ipadala", "tanggapin", "tanggihan", "kanselahin", "magpatuloy", "bumalik",
            "mensahe", "mensahe", "bago", "luma", "lahat", "wala", "mayroong", "habang", "dahil", "kaya",
            "upang", "ayos", "mabuti", "maganda", "masaya", "malungkot", "galit", "takot", "mahal", 
            "kita", "natin", "namin", "ninyo", "nila", "akin", "iyo", "amin", "atin", "kanila", "yung", "iyong",
            "kabanata", "talata", "hanggang", "sana", "siguro", "baka", "huwag", "wag", "hwag", "tara", "tayo", "pwede", "puwede", "dapat", "kailangan",
            // More everyday, church and Bible words
            "kanya", "kaniya", "kanyang", "kaniyang", "niya", "niyang", "kanila", "kanilang", "atin", "ating", "aming",
            "inyo", "inyong", "nito", "noon", "ngayong", "rito", "roon", "dito", "ganito", "ganoon", "ganyan", "lamang",
            "upang", "nang", "ngunit", "subalit", "datapuwa't", "sapagkat", "sapagka't", "kundi", "kaysa", "bawat",
            "lahat", "isa", "dalawa", "tatlo", "apat", "lima", "anim", "pito", "walo", "siyam", "sampu", "una",
            "ikalawa", "ikatlo", "bagay", "salita", "panahon", "buhay", "mundo", "langit", "lupa", "tubig", "puso",
            "isip", "diyos", "dios", "panginoon", "espiritu", "kasulatan", "biblia", "aklat", "liksyon", "aralin",
            "pag-aaral", "basahin", "pagbasa", "sauluhin", "pahayag", "hula", "propeta", "propesiya", "alagad",
            "apostol", "iglesia", "iglesya", "simbahan", "pananampalataya", "pag-ibig", "pagibig", "biyaya", "kaligtasan",
            "kasalanan", "katotohanan", "kaharian", "patotoo", "mensahe", "tao", "mga", "bata", "anak", "ama", "ina",
            "kapatid", "kaibigan", "guro", "araw-araw", "linggo", "sabado", "lunes", "martes", "miyerkules",
            "huwebes", "biyernes", "umaga", "hapon", "gabi", "oras", "minuto", "sino", "kanino", "alin", "gaano",
            "mabuti", "masama", "malaki", "maliit", "marami", "kaunti", "mahusay", "maayos", "malinis", "bagong",
            "lumang", "ibang", "iba", "pareho", "totoo", "tunay", "tama", "mali", "talagang", "lalo", "lagi", "palagi",
            "minsan", "kahit", "basta", "naman", "nga", "pa", "na", "eh", "kasi", "kaya", "parang", "tulad", "gaya",
            "tungkol", "ayon", "bilang", "habang", "pagkatapos", "bago", "matapos", "noong", "kapag", "kung",
            "ikaw", "kayo", "ninyo", "namin", "natin", "nila", "niya", "akin", "iyo", "kanya", "sa", "ng", "ang",
            "si", "ni", "kay", "sina", "nina", "kina", "ay", "ito", "iyan", "iyon", "yan", "yun", "yung", "ung",
            "oo", "hindi", "wala", "meron", "mayroon", "may", "salamat", "paalam", "ingat", "sige", "opo", "po"));

    /** Common English words that are not Tagalog: one of these marks a line as English. */
    private static final Set<String> ENGLISH = new HashSet<>(Arrays.asList(
            "the", "and", "of", "to", "is", "are", "was", "were", "you", "your", "for", "with", "this", "that", "it",
            "on", "be", "will", "can", "not", "by", "from", "or", "have", "has", "more", "what", "when", "how", "who",
            "they", "we", "our", "my", "me", "he", "she", "his", "her", "their", "there", "here", "about", "all",
            "an", "do", "does", "did", "if", "but", "so", "just", "like", "see", "get", "new", "now", "one", "out",
            "up", "back", "read", "open", "close", "share", "settings", "search", "home", "menu", "videos", "next",
            "previous", "today", "week", "lesson", "chapter", "verse", "verses", "god", "lord", "jesus", "i", "am"));

    /** Names of icon buttons that apps expose to screen readers; not worth reading aloud. */
    private static final Set<String> UI_NOISE = new HashSet<>(Arrays.asList(
            "arrow back", "arrow drop down", "arrow forward", "arrow drop up", "more", "more options", "navigate up",
            "back", "menu", "close", "dismiss", "expand", "collapse", "drag handle", "overflow menu", "videos", "share",
            "search", "settings", "play", "pause", "next", "previous", "bookmark", "download"));

    private TextPrep() {
    }

    /** True when the text has an English word and no Tagalog word. */
    static boolean clearlyEnglish(String text) {
        boolean en = false;
        for (String w : text.toLowerCase(Locale.ROOT).split("[^\\p{L}']+")) {
            if (w.isEmpty()) continue;
            if (TAGALOG.contains(w)) return false;
            if (ENGLISH.contains(w)) en = true;
        }
        return en;
    }

    /** Language of a piece: Tagalog words decide; clearly English stays English; anything unclear follows the screen. */
    static String langOf(String text, boolean screenFil) {
        if (detect(text).equals(FIL)) return FIL;
        if (clearlyEnglish(text)) return EN;
        return screenFil ? FIL : EN;
    }

    /** Whether most of the screen is Tagalog, so titles like "Pahayag at Inspirasyon" get the Tagalog voice. */
    /** A page that has a good share of Tagalog words, not only a majority: a Taglish story. */
    static boolean hasTagalog(List<String> lines) {
        int fil = 0, en = 0;
        for (String l : lines) {
            for (String w : l.toLowerCase(Locale.ROOT).split("[^\\p{L}']+")) {
                if (TAGALOG.contains(w)) fil++;
                else if (ENGLISH.contains(w)) en++;
            }
        }
        return fil >= 8 && fil * 8 >= (fil + en);
    }

    static boolean mostlyTagalog(List<String> lines) {
        int fil = 0, en = 0;
        for (String l : lines) {
            for (String w : l.toLowerCase(Locale.ROOT).split("[^\\p{L}']+")) {
                if (TAGALOG.contains(w)) fil++;
                else if (ENGLISH.contains(w)) en++;
            }
        }
        return fil > en;
    }

    // ---- Page numbers and book codes are not read ("Page 229", "EW 15.1", "(1SM 123.2)", "Ms 12, 1890") ----
    private static final String CODE = "(?:\\d{1,2}\\s?)?[A-Z][A-Za-z]{0,5}\\s?(?:\\d{1,4}|[ivxlcdm]{1,7}|[IVXLCDM]{1,7})\\.\\d{1,3}(?:\\s?[-–]\\s?\\d{1,3})?";
    private static final String SOURCE = "(?:Ms|MS|Lt|MR|Letter|Manuscript|RH|ST|YI|Sp\\.?\\s?T)\\s?\\d{1,4}[a-z]?,?\\s\\d{4}";
    private static final String PAGE = "(?i:Page|Pg|Pp?|Pahina|Pah)\\.?\\s?\\d{1,4}(?:\\s?[-–]\\s?\\d{1,4})?";
    private static final Pattern CODE_LINE = Pattern.compile("^[\\s(\\[—–-]*(?:" + CODE + "|" + SOURCE + "|" + PAGE + "|\\[\\d{1,4}\\])[\\s)\\].,;:—–-]*$");
    private static final Pattern CODE_END = Pattern.compile("[\\s—–(\\[-]+(?:" + CODE + "|" + SOURCE + "|[A-Z]{2,5}\\s(?:[ivxlc]{2,7}|[IVXLC]{2,7}))\\.?[\\s)\\].]*$");
    /** A code stuck straight to the end of a sentence ("...Spirit of God.EW v.3"), anywhere in the line. */
    private static final Pattern CODE_STUCK = Pattern.compile("(?<=[.!?,;:”\"’)\\]])(?:(?:\\d[A-Z]{1,4}|[A-Z]{2,5}|[A-Z][a-z]{1,4})\\s?(?:\\d{1,4}|[ivxlcdm]{1,7}|[IVXLCDM]{1,7})\\.\\d{1,3}(?:\\s?[-–]\\s?\\d{1,3})?"
            + "|[A-Z]{2,5}\\s?(?:[ivxlc]{1,7}|[IVXLC]{1,7}))(?![\\p{L}\\d])");
    private static final Pattern CODE_PAREN = Pattern.compile("\\s*[(\\[]\\s*(?:" + CODE + "|" + SOURCE + "|" + PAGE + ")\\s*[)\\]]");
    private static final Pattern PAGE_BRACKET = Pattern.compile("\\s*\\[\\s*" + PAGE + "\\s*\\]", Pattern.CASE_INSENSITIVE);

    /** The line without page numbers and book codes; empty when the whole line was one. */
    static volatile String lastCodes = "";
    /** A line with several references that was read all the same (for the log). */
    static volatile String lastRefLine = "";
    private static final Pattern ODD_SPACE = Pattern.compile("[\\p{Z}\\u200B-\\u200D\\u2060\\uFEFF]+");
    /** A short line that is only letters, a number (or roman numeral), a full stop and a number: "EW vi.1". */
    private static final Pattern SHORT_CODE = Pattern.compile("^[\\s(\\[—–-]*\\d?\\p{L}{1,6}\\s?(?:\\d{1,4}|[ivxlcdmIVXLCDM]{1,7})\\s?[.,:·]\\s?\\d{1,3}[\\s)\\].,;:—–-]*$");

    /** A verse or paragraph number alone: "Verse 35.", "verses 3, 4", "paragraph 50.", "Apology, paragraph 50.". */
    private static final Pattern REF_LINK = Pattern.compile("(?:\\p{Lu}[\\p{L}'\u2019 ]{0,30},\\s?)?(?i:verses?|vs?\\.|paragraph|par\\.|para\\.|section|sec\\.)"
            + "\\s?\\d{1,4}(?:\\s?[-\u2013,]\\s?\\d{1,4})*\\.?");
    /** A name and a comma alone on its line ("Apology,"): the start of a reference cut over two lines. */
    private static final Pattern REF_NAME = Pattern.compile("\\p{Lu}[\\p{L}'\u2019 ]{0,30},");

    /** Line li is a reference link and not part of a sentence (see REF_LINK). */
    static boolean refLink(List<String> lines, int li) {
        String t = lines.get(li).trim();
        if (t.length() > 40) return false;
        if (REF_LINK.matcher(t).matches()) {
            // "ST, par. 2.": a source and its paragraph is never part of a sentence, even after a line cut short by a
            // title left out ("…appeared in the journals of the").
            if (li == 0 || t.indexOf(',') > 0) return true;
            String b = lines.get(li - 1).trim();
            return !continuesInto(b) || REF_NAME.matcher(b).matches() && (li < 2 || !continuesInto(lines.get(li - 2)));
        }
        if (REF_NAME.matcher(t).matches() && li + 1 < lines.size() && REF_LINK.matcher(lines.get(li + 1).trim()).matches()) {
            return li == 0 || !continuesInto(lines.get(li - 1));
        }
        return false;
    }

    /** The line runs on into the next ("…as we read in"): the next line belongs to its sentence. */
    private static boolean continuesInto(String before) {
        String b = before.trim();
        return !b.isEmpty() && ".!?\u2026\"\u201D\u2019')]:".indexOf(b.charAt(b.length() - 1)) < 0;
    }

    private static final Pattern BOOK_PAGE = Pattern.compile("^[\\s*(\\[—–-]*(?:\\d[A-Z]{1,4}|[A-Z]{2,5})\\s?\\d{1,4}[\\s)\\].,;:—–-]*$");

    /**
     * A translation that says the same word twice ("sa kaligayahan at kaligayahan" for "in happiness and bliss", "lakas at
     * lakas"): the second one is said with a word of the same meaning, or left out when there is none.
     */
    static String noDoubles(String t) {
        if (t == null) return null;
        java.util.regex.Matcher m = DOUBLE.matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String w = m.group(1), other = SAME_MEANING.get(w.toLowerCase(Locale.ROOT));
            // The second one may carry the linker ("masaya at masayang mga awit"): the other word gets it too.
            String link = m.group(3).substring(w.length());
            String rep;
            if (other == null) rep = link.isEmpty() ? w : m.group(); // (with a linker and no other word: left as it is)
            else {
                if (!link.isEmpty()) other = other + ("aeiou".indexOf(other.charAt(other.length() - 1)) >= 0 ? "ng" : other.endsWith("n") ? "g" : " na");
                rep = w + m.group(2) + (Character.isUpperCase(m.group(3).charAt(0)) ? Character.toUpperCase(other.charAt(0)) + other.substring(1) : other);
            }
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(rep));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static final Pattern DOUBLE = Pattern.compile("(?<![\\p{L}-])(\\p{L}[\\p{L}-]{2,})(\\s(?:at|o|and|or)\\s)(\\1(?:ng|g)?)(?![\\p{L}-])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    // ("Banal, banal, banal": a word said again after a comma is meant, and kept.)
    private static final java.util.Map<String, String> SAME_MEANING = new java.util.HashMap<>();
    static {
        String[] pairs = {"kaligayahan", "kagalakan", "kagalakan", "kaligayahan", "kasiyahan", "kagalakan", "galak", "tuwa", "tuwa", "galak",
                "masaya", "maligaya", "maligaya", "masaya", "magalak", "matuwa", "lakas", "kapangyarihan", "kapangyarihan", "lakas",
                "malakas", "makapangyarihan", "maganda", "marikit", "kagandahan", "karilagan", "kapayapaan", "katahimikan",
                "pag-ibig", "pagmamahal", "pagmamahal", "pag-ibig", "takot", "sindak", "kalungkutan", "kapighatian", "lungkot", "dalamhati",
                "galit", "poot", "karunungan", "kaalaman", "kaalaman", "karunungan", "kaluwalhatian", "kadakilaan", "malaki", "dakila",
                "banal", "dalisay", "kabanalan", "kadalisayan", "malinis", "dalisay", "liwanag", "ningning", "kadiliman", "dilim",
                "kasamaan", "kabuktutan", "kasalanan", "pagkakasala", "biyaya", "pagpapala", "pagpapala", "biyaya", "awa", "habag",
                "habag", "awa", "katotohanan", "katapatan", "pananampalataya", "pagtitiwala", "pag-asa", "pagtitiwala", "sakit", "hapdi",
                "hirap", "pasakit", "pagdurusa", "paghihirap", "kaluwalhatian", "kadakilaan", "tapat", "matapat", "matapat", "tapat",
                "happy", "glad", "joy", "gladness", "great", "mighty"};
        for (int i = 0; i + 1 < pairs.length; i += 2) SAME_MEANING.putIfAbsent(pairs[i], pairs[i + 1]);
    }

    static String dropCodes(String line) {
        // Compare with the spaces already evened out: a line with an odd space (common on Wattpad) used to be
        // logged as if a code had been dropped from it.
        String was = ODD_SPACE.matcher(line).replaceAll(" ").trim();
        String r = dropCodes0(was);
        if (!r.equals(was) && lastCodes.length() < 300) {
            lastCodes += (lastCodes.isEmpty() ? "" : " | ") + tail40(was) + " → " + (r.isEmpty() ? "(nothing)" : tail40(r));
        }
        return r;
    }

    private static String tail40(String s) {
        return s.length() > 40 ? "…" + s.substring(s.length() - 40) : s;
    }

    private static String dropCodes0(String line) {
        String t = line.trim();
        // "Daniel 8:14" looks like a book code ("EW 15.1") but is a Bible reference: the reference rules decide.
        if (t.length() <= 16 && SHORT_CODE.matcher(t).matches() && !Bible.onlyRef(t)) return "";
        // A book code and page with no paragraph after the end of an EGW chapter ("*****1SP 27").
        if (t.length() <= 20 && BOOK_PAGE.matcher(t).matches()) {
            // ("PSALM 23", "JOHN 3": a Bible book and chapter, not a code.)
            java.util.regex.Matcher bm = Pattern.compile("(\\d?)([A-Z]+)").matcher(t);
            String word = bm.find() ? bm.group(2).charAt(0) + bm.group(2).substring(1).toLowerCase(Locale.ROOT) : "";
            if (Bible.bookNumber(bm.group(1).isEmpty() ? null : bm.group(1), word) == 0) return "";
        }
        if (CODE_LINE.matcher(t).matches()) return "";
        t = CODE_STUCK.matcher(t).replaceAll("");
        t = CODE_PAREN.matcher(t).replaceAll("");
        t = PAGE_BRACKET.matcher(t).replaceAll("");
        t = CODE_END.matcher(t).replaceAll("");
        return t.trim();
    }

    // ---- A.D. and B.C. and calendar years ----
    private static final Pattern ERA = Pattern.compile("(?<![\\p{L}.])(A\\.D|B\\.C\\.E|B\\.C)\\.?(?![\\p{L}])");

    /** "A.D." and "B.C." lose their dots, so the dot isn't taken for a sentence end: "A.D. 31" becomes "AD 31". */
    private static String eraDots(String s) {
        java.util.regex.Matcher m = ERA.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String era = m.group(1).replace(".", "");
            String after = s.substring(m.end());
            // A full stop that really ends the sentence stays.
            boolean dot = m.group().endsWith(".") && (after.trim().isEmpty() || after.matches("^\\s+[\\p{Lu}\"“‘'(].*"));
            m.appendReplacement(sb, era + (dot ? "." : ""));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static final String[] ONES = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
            "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"};
    private static final String[] TENS = {"", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};

    private static String below100(int n) {
        if (n < 20) return ONES[n];
        return TENS[n / 10] + (n % 10 == 0 ? "" : "-" + ONES[n % 10]);
    }

    /** How a year is said in English: 457 "four fifty-seven", 1844 "eighteen forty-four", 1905 "nineteen oh five", 2026 "twenty twenty-six". */
    static String yearWords(int y) {
        if (y < 100) return below100(y);
        if (y >= 2000 && y <= 2009) return y == 2000 ? "two thousand" : "two thousand " + ONES[y - 2000];
        if (y == 1000) return "one thousand";
        int hi = y / 100, lo = y % 100;
        if (lo == 0) return below100(hi) + " hundred";
        return below100(hi) + " " + (lo < 10 ? "oh " + ONES[lo] : below100(lo));
    }

    private static final String MONTHS = "(?:January|February|March|April|May|June|July|August|September|October|November|December|Jan|Feb|Mar|Apr|Jun|Jul|Aug|Sept?|Oct|Nov|Dec)\\.?";
    private static final Pattern YEAR_ERA_AFTER = Pattern.compile("\\b(\\d{1,4})\\s?(AD|BCE|BC)\\b");
    private static final Pattern YEAR_ERA_BEFORE = Pattern.compile("\\b(AD|BCE|BC)\\s?(\\d{1,4})\\b");
    private static final Pattern YEAR_CUE = Pattern.compile("\\b(in|since|until|till|by|before|after|from|during|year|circa|noong|nang|taong|taon)\\s(1[0-9]{3}|20[0-9]{2})\\b(?![.,]?\\d)", Pattern.CASE_INSENSITIVE);
    private static final Pattern YEAR_DATE = Pattern.compile("\\b(" + MONTHS + "\\s\\d{1,2},?\\s)(1[0-9]{3}|20[0-9]{2})\\b");
    /** Tagalog: "noong 1844", "dekada ng 1850", "Oktubre 22, 1844" — said as English years, the way people say them. */
    private static final Pattern YEAR_CUE_FIL = Pattern.compile("\\b(noong|nang|taong|taon|ng|mula|hanggang|bago|pagkatapos|simula|"
            + "(?:Enero|Pebrero|Marso|Abril|Mayo|Hunyo|Hulyo|Agosto|Setyembre|Oktubre|Nobyembre|Disyembre)\\s\\d{1,2},?)\\s(1[0-9]{3}|20[0-9]{2})\\b(?![.,]?\\d)",
            Pattern.CASE_INSENSITIVE);
    /** A year on its own in Tagalog: four digits from 1000 to 2099, not part of a bigger number ("1,500", "1844.5") or a reference ("1888:3"). */
    private static final Pattern YEAR_ANY_FIL = Pattern.compile("(?<![\\d,.:/])\\b(1[0-9]{3}|20[0-9]{2})\\b(?![\\d:/]|[.,]\\d)");
    /** Tagalog "mga pahina 232 hanggang 240": page numbers said in English, the way a reader says them. */
    private static final Pattern PAGES_FIL = Pattern.compile("\\b([Pp]ahina(?:ng)?)\\s(\\d{1,4})(?:(\\s?(?:hanggang|at|-|\u2013)\\s?)(\\d{1,4}))?\\b(?![.,]?\\d)");

    /** 232 "two hundred thirty-two", 1200 "one thousand two hundred". */
    static String numberWords(int n) {
        if (n < 100) return below100(n);
        if (n < 1000) return ONES[n / 100] + " hundred" + (n % 100 == 0 ? "" : " " + below100(n % 100));
        return below100(n / 1000) + " thousand" + (n % 1000 == 0 ? "" : " " + numberWords(n % 1000));
    }

    /** "the 1850's", "1840s": "eighteen fifties". */
    private static final Pattern DECADE = Pattern.compile("\\b(1[0-9]|20)([2-9])0(?:['\u2019]?s)\\b");
    private static final Pattern ERA_WORD = Pattern.compile("(?<![\\p{L}])(AD|BCE|BC)(?![\\p{L}])");

    private static String era(String e, boolean fil) {
        return e.equals("AD") ? "A.D." : e.equals("BC") ? "B.C." : "B.C.E.";
    }

    /**
     * What a voice should be given for eras and years, just before it speaks (so a translation sees the
     * original "A.D. 31"): the eras as letters, and in English the years as years, not as "one thousand
     * eight hundred forty-four". In Tagalog too, years are said that way, as people say them, and page
     * numbers in English ("pahina two hundred thirty-two"); other Tagalog numbers are left to the Tagalog voice.
     */
    static String sayDates(String s, String lang) {
        boolean fil = FIL.equals(lang);
        s = Bible.sayRefs(s, fil); // "Juan three verse sixteen"
        // Eras in both languages (a translation brings back "B.C. 457"): "four fifty-seven B.C.", "A.D. thirty-four".
        s = eraDots(s);
        s = replaceAll(YEAR_ERA_AFTER, s, m -> yearWords(Integer.parseInt(m.group(1))) + " " + era(m.group(2), false));
        s = replaceAll(YEAR_ERA_BEFORE, s, m -> m.group(1).equals("AD") ? "A.D. " + yearWords(Integer.parseInt(m.group(2)))
                : yearWords(Integer.parseInt(m.group(2))) + " " + era(m.group(1), false));
        if (sayYears && !fil) {
            s = replaceAll(YEAR_CUE, s, m -> m.group(1) + " " + yearWords(Integer.parseInt(m.group(2))));
            s = replaceAll(YEAR_DATE, s, m -> m.group(1) + yearWords(Integer.parseInt(m.group(2))));
        } else if (sayYears) {
            s = replaceAll(YEAR_CUE_FIL, s, m -> m.group(1) + " " + yearWords(Integer.parseInt(m.group(2))));
        }
        if (fil && pagesEnglish) {
            s = replaceAll(PAGES_FIL, s, m -> m.group(1) + " " + numberWords(Integer.parseInt(m.group(2)))
                    + (m.group(4) == null ? "" : (m.group(3).trim().matches("[-\u2013]") ? " hanggang " : m.group(3)) + numberWords(Integer.parseInt(m.group(4)))));
        }
        // In Tagalog, any year (1000 to 2099 standing alone) is said in English, as people say years: "eighteen sixty-three".
        if (fil && sayYears) s = replaceAll(YEAR_ANY_FIL, s, m -> yearWords(Integer.parseInt(m.group(1))));
        s = replaceAll(DECADE, s, m -> below100(Integer.parseInt(m.group(1))) + " " + TENS[Integer.parseInt(m.group(2))].replaceAll("y$", "ies"));
        return replaceAll(ERA_WORD, s, m -> era(m.group(1), fil)).replaceAll("(A\\.D\\.|B\\.C\\.(?:E\\.)?)\\.", "$1");
    }

    private static String replaceAll(Pattern p, String s, java.util.function.Function<java.util.regex.Matcher, String> f) {
        java.util.regex.Matcher m = p.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(f.apply(m)));
        m.appendTail(sb);
        return sb.toString();
    }

    /** A translated paragraph shared out over n runs again, in order, cut at sentence ends (else commas, else spaces). */
    /**
     * A passage "Read verse text" put after its reference: read in the Bible voice (a man's when a woman tells the story).
     * Unlike Translate.VERSE_ON it may be cut into sentences like any text; each piece is marked again.
     */
    static final char BIBLE_ON = '\u0011', BIBLE_OFF = '\u0012';
    /** The same marks as Translate.VERSE_ON and VERSE_OFF (kept here too, so the text tests need no translation library). */
    static final char VERSE_ON = '\u000E', VERSE_OFF = '\u000F';

    /**
     * The paragraph on this line ends with a quoted verse (its reference is on the next line). A paragraph that is the quote is
     * read in the Bible voice; one that only ends with it ("…he said, “Beautiful for situation…”" in an EGW book) keeps the
     * storyteller, and only the quoted words are marked for the Bible voice.
     */
    static void bibleQuote(List<Seg> out, int line) {
        List<Seg> mine = new ArrayList<>();
        for (Seg g : out) if (g.line == line) mine.add(g);
        if (mine.isEmpty()) return;
        String first = mine.get(0).text.replaceAll("^[\\s\u000E\u0011]+", "");
        if (!first.isEmpty() && "\u201C\"\u00AB'\u2018".indexOf(first.charAt(0)) >= 0) {
            for (Seg g : mine) g.who = "m";
            return;
        }
        // The last opening quotation mark: from there to the end of the paragraph is the verse.
        int at = -1, from = -1;
        for (int k = mine.size() - 1; k >= 0 && at < 0; k--) {
            String t = mine.get(k).text;
            int q = Math.max(t.lastIndexOf('\u201C'), t.lastIndexOf('"'));
            // A straight quote may be the closing one: the opening one is the one before it.
            if (q >= 0 && t.charAt(q) == '"' && t.substring(q + 1).trim().replaceAll("[.,;:!?)\\]\u2014-]", "").isEmpty()) q = t.lastIndexOf('"', q - 1);
            if (q >= 0) {
                at = k;
                from = q;
            }
        }
        if (at < 0) return;
        for (int k = at; k < mine.size(); k++) {
            Seg g = mine.get(k);
            String t = g.text;
            int start = k == at ? from : 0;
            if (t.indexOf(BIBLE_ON) >= 0 || t.indexOf(VERSE_ON) >= 0) continue; // (marked already)
            g.text = t.substring(0, start) + BIBLE_ON + t.substring(start) + BIBLE_OFF;
        }
    }

    /** The text without the marks of Bible text, as it is said or translated. */
    private static final Pattern CHECK_WORD = Pattern.compile("[\\p{L}][\\p{L}'’]*|[#*&/\\\\|<>@^~_=+\\[\\]{}]");
    /** Spellings no Tagalog word has: the Tagalog voice is likely to say a foreign name wrong ("Schabowski"). */
    /** Numbers and references the reader itself says in English ("chapter eight verse sixteen", "nineteen eighty-nine"). */
    /** Words listed already since the app started: not listed again on the next pages. */
    static final Set<String> checked = java.util.Collections.synchronizedSet(new HashSet<>());
    private static final Pattern BIBLE_TEXT = Pattern.compile("[\\u000E\\u0011][^\\u000F\\u0012]*[\\u000F\\u0012]");

    private static final Pattern SAID_NUMBER = Pattern.compile("[a-z]*teen|[a-z]*ty|zero|one|two|three|four|five|six|seven|eight|nine|ten|eleven"
            + "|twelve|hundred|thousand|million|first|second|third|fourth|fifth|eighth|ninth|twelfth|chapters?|verses?|and|to");
    private static final Pattern NOT_TAGALOG = Pattern.compile("(?i)sch|tz|ck|th|ee|q(?!ui)|x|[äöüßéèêëçø]");

    /**
     * For the log, once a page: words the voice may well say wrong, so the owner knows what to listen for (and can fix with
     * "Fix a word"): a word still in capitals (it may be spelled out), letters Tagalog and English don't use ("Günter"), a
     * foreign spelling in a Tagalog paragraph, and a symbol left in the text. Checked on the words as they will be spoken,
     * so the respellings and the owner's own fixes are counted in. "" when there is nothing.
     */
    static String wordsToCheck(List<Seg> segs) {
        java.util.LinkedHashMap<String, String> found = new java.util.LinkedHashMap<>();
        for (Seg sg : segs) {
            boolean fil = FIL.equals(sg.lang);
            // The Bible's own words are left out: its old spellings of names ("Ephraim", "Josaphat") would be listed on every page.
            String t = say(unmark(BIBLE_TEXT.matcher(sg.text).replaceAll(" ")).replace('\u00AB', ' ').replace('\u00BB', ' '), sg.lang);
            java.util.regex.Matcher m = CHECK_WORD.matcher(t);
            while (m.find() && found.size() < 15) {
                String w = m.group();
                String low = w.toLowerCase(Locale.ROOT);
                if (found.containsKey(w) || checked.contains(low)) continue;
                String why = null;
                if (!Character.isLetter(w.charAt(0))) why = "a symbol";
                else if (w.length() >= 2 && w.equals(w.toUpperCase(Locale.ROOT)) && !w.equals(low)) why = "in capitals";
                else if (!low.matches("[a-zñ'’]+")) why = "letters the voice may not know";
                else if (fil && w.length() >= 4 && NOT_TAGALOG.matcher(w).find() && !ENGLISH.contains(low) && !TAGALOG.contains(low)
                        && !Bible.isBookWord(w) && !SAID_NUMBER.matcher(low).matches()) why = "not a Tagalog spelling";
                if (why != null) found.put(w, why);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String w : found.keySet()) checked.add(w.toLowerCase(Locale.ROOT)); // each word is listed once a reading
        for (java.util.Map.Entry<String, String> e : found.entrySet())
            sb.append(sb.length() > 0 ? ", " : "").append(e.getKey()).append(" (").append(e.getValue()).append(")");
        return sb.toString();
    }

    private static final java.util.regex.Pattern REF_RUN = java.util.regex.Pattern.compile(
            "^(?:(?:First|Second|Third|[1-3])\\s)?\\p{Lu}\\p{L}+(?:\\s(?:of\\s)?\\p{Lu}\\p{L}+)*\\s(?:chapters?\\s[\\p{L}\\d ,\u2013-]+|\\d{1,3})\\.?$"
                    + "|^(?:Verses?|Talata)\\s[\\d ,\u2013-]+\\.?$");

    /** A piece that is a Bible reference and nothing else ("Psalms chapter 48, verse 2.", "1 Chronicles 21"). */
    static boolean refRun(Seg s) {
        String t = unmark(s.text).trim();
        return t.length() <= 120 && REF_RUN.matcher(t).matches();
    }

    private static final java.util.regex.Pattern SENTENCE_DONE = java.util.regex.Pattern.compile("[.!?\u2026][\"\u201D\u2019')\\]]*$");

    /** The text before a reference stops in the middle of a sentence, or the text after it goes on with one. */
    static boolean cutSentence(String before, String after) {
        String a = unmark(before).trim(), b = unmark(after).trim();
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.matches("(?s).*[(\\[]\\s*\\.?$")) return true; // "…angel (." : the bracket the reference was in
        if (b.matches("(?s)^[)\\],;:\u2014\u2013].*") || Character.isLowerCase(b.charAt(0))) return true;
        return !SENTENCE_DONE.matcher(a).find();
    }

    /** The halves of a cut sentence joined again for a translator: the bracket the reference left and the stray stops taken off. */
    static String joinCut(String a, String b) {
        a = a.trim().replaceAll("\\s*[(\\[]\\s*\\.?$", "");
        b = b.trim().replaceAll("^[)\\]]+\\s*", "");
        if (b.isEmpty()) return a;
        if (a.isEmpty()) return b;
        return ".,;:\u2014\u2013".indexOf(b.charAt(0)) >= 0 ? a + b : a + " " + b;
    }

    /**
     * The text as a translator gets it: the marks taken out, but Bible text already in Tagalog (a reference's verses put in
     * from Ang Biblia while translating, see Bible.tagalogVerses) marked VERSE_ON … VERSE_OFF, so the translator leaves it
     * as it is and the Bible voice reads it, as when the page itself is in Tagalog.
     */
    static String forTranslator(String t) {
        if (t == null || t.indexOf(BIBLE_ON) < 0) return unmark(t);
        StringBuilder sb = new StringBuilder(t.length());
        int i = 0;
        while (i < t.length()) {
            int on = t.indexOf(BIBLE_ON, i);
            if (on < 0) {
                sb.append(unmark(t.substring(i)));
                break;
            }
            int off = t.indexOf(BIBLE_OFF, on + 1);
            sb.append(unmark(t.substring(i, on)));
            String inner = unmark(off < 0 ? t.substring(on + 1) : t.substring(on + 1, off));
            if (detect(inner).equals(FIL) && inner.trim().length() > 0) sb.append(VERSE_ON).append(inner).append(VERSE_OFF);
            else sb.append(inner);
            if (off < 0) break;
            i = off + 1;
        }
        return sb.toString();
    }

    static String unmark(String t) {
        if (t == null) return null;
        StringBuilder sb = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c != VERSE_ON && c != VERSE_OFF && c != BIBLE_ON && c != BIBLE_OFF) sb.append(c);
        }
        return sb.toString();
    }

    /** A Bible verse kept in English inside Tagalog: read with the English voice (see Translate.VERSE_ON). */
    static final Pattern VERSE_SPAN = Pattern.compile("\u000E[^\u000F]*\u000F");

    static List<String> shareOut(String text, int n) {
        // A verse kept whole (marked \u000E…\u000F) is never cut: its spaces are hidden while cutting.
        java.util.regex.Matcher vm = VERSE_SPAN.matcher(text);
        StringBuffer vb = new StringBuffer();
        while (vm.find()) vm.appendReplacement(vb, java.util.regex.Matcher.quoteReplacement(vm.group().replace(' ', '\u0005')));
        vm.appendTail(vb);
        List<String> cut = shareOut0(vb.toString(), n);
        for (int i = 0; i < cut.size(); i++) cut.set(i, cut.get(i).replace('\u0005', ' '));
        return cut;
    }

    private static List<String> shareOut0(String text, int n) {
        List<String> pieces = new ArrayList<>(Arrays.asList(text.trim().split("(?<=[.!?…])\\s+")));
        while (pieces.size() < n) {
            int at = 0;
            for (int i = 1; i < pieces.size(); i++) if (pieces.get(i).length() > pieces.get(at).length()) at = i;
            String longest = pieces.get(at);
            int cut = longest.indexOf(',', longest.length() / 3);
            if (cut < 0 || cut > longest.length() * 2 / 3) cut = longest.indexOf(' ', longest.length() / 2);
            if (cut <= 0 || cut >= longest.length() - 1) break;
            pieces.set(at, longest.substring(0, cut + 1).trim());
            pieces.add(at + 1, longest.substring(cut + 1).trim());
        }
        List<String> out = new ArrayList<>();
        int total = 0;
        for (String p : pieces) total += p.length() + 1;
        int left = pieces.size(), k = 0;
        for (int r = 0; r < n; r++) {
            StringBuilder sb = new StringBuilder();
            int want = (total / n) * (r + 1);
            int runsLeft = n - r;
            int used = 0;
            for (int q = 0; q < r; q++) used += out.get(q).length() + 1;
            while (k < pieces.size() && (sb.length() == 0 || (pieces.size() - k > runsLeft - 1 && used + sb.length() < want))) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(pieces.get(k++));
            }
            out.add(sb.length() == 0 ? "." : sb.toString());
        }
        return out;
    }

    /** Hyphens and dashes that look like "-" or "–" but are other characters (a page's no-break hyphen, a minus sign). */
    private static final Pattern ODD_HYPHEN = Pattern.compile("[\u2010\u2011\u2012\u2212\uFE58\uFE63\uFF0D]");

    private static final Pattern SPACED = Pattern.compile("(?<![\\p{L}])(?:\\p{Lu} {1,6}){3,}\\p{Lu}(?![\\p{L}'\u2019])");

    /** "R I M I  P O V", letters set apart for looks, is "Rimi POV": a voice would spell it out. */
    static String unspace(String s) {
        java.util.regex.Matcher m = SPACED.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String letters = m.group().replace(" ", "");
            if (letters.length() < 5 && !letters.endsWith("POV")) continue; // "A B C D": a list, not a word
            StringBuilder out = new StringBuilder();
            // The narrowest gap is between letters; a wider one is between words.
            int gap = 9;
            java.util.regex.Matcher sp = Pattern.compile(" +").matcher(m.group());
            while (sp.find()) gap = Math.min(gap, sp.end() - sp.start());
            for (String w : m.group().split(" {" + (gap + 1) + ",}")) {
                String word = w.replace(" ", "");
                if (word.length() > 3 && word.endsWith("POV")) word = word.substring(0, word.length() - 3) + " POV";
                for (String part : word.split(" ")) {
                    if (part.isEmpty()) continue;
                    out.append(out.length() > 0 ? " " : "").append(part.equals("POV") || part.length() < 3 ? part
                            : part.charAt(0) + part.substring(1).toLowerCase(Locale.ROOT));
                }
            }
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(out.toString()));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    static String clean(String s) {
        s = unspace(s);
        s = ODD_HYPHEN.matcher(s).replaceAll("-").replace('\u2015', '\u2014');
        s = Bible.fixNames(s);
        s = eraDots(s);
        s = URL.matcher(s).replaceAll(" link ");
        s = EMAIL.matcher(s).replaceAll(" email address ");
        s = PESO.matcher(s).replaceAll("$1 pesos");
        s = tagalogOrdinals(s);
        s = DOLLAR.matcher(s).replaceAll("$1 dollars");
        s = PERCENT.matcher(s).replaceAll("$1 percent");
        s = EMOTICON.matcher(s).replaceAll(" "); // ";)" and "<3" are not words
        s = JUNK.matcher(s).replaceAll(" ");
        s = REPEAT_PUNCT.matcher(s).replaceAll("$1");
        s = s.replace(" & ", " and ");
        s = DAY_ZERO.matcher(sayInFull(unshout(s))).replaceAll("$1 $2");
        s = INITIAL.matcher(s).replaceAll("$1 ");
        return SPACES.matcher(s).replaceAll(" ").trim();
    }

    /** Tagalog affixes and doubled words: "nagsalita", "pinakamahusay", "ipinaalam", "dahan-dahan". */
    private static final Pattern TAGALOG_SHAPE = Pattern.compile(
            "^(?:nag|mag|pag|ipag|ipina|ipinag|pinag|nakaka|naka|maka|makapag|nakapag|ika|paki|pinaka|napaka"
                    + "|magpa|nagpa|pagka)(?:[bdghklmnprstwy][aeiou]){2,}[a-z]*$");
    private static final Pattern DOUBLED = Pattern.compile("^(\\p{L}{2,})-\\1\\p{L}*$");

    /** One word's vote: 1 Tagalog, 0 unknown, -1 English. Contractions like "ako'y" and "sapagka't" count as their word. */
    private static int vote(String w) {
        if (w.isEmpty()) return 0;
        if (TAGALOG.contains(w)) return 1;
        if (ENGLISH.contains(w)) return -1;
        if (w.endsWith("'y") || w.endsWith("'t")) return TAGALOG.contains(w.substring(0, w.length() - 2)) ? 1 : 0;
        if (DOUBLED.matcher(w).matches()) return 1;
        // Shape alone is a weaker sign, so only longer words count (short English words look alike).
        if (w.length() >= 7 && TAGALOG_SHAPE.matcher(w).find()) return 1;
        return 0;
    }

    /** Why the last long paragraph was taken for Tagalog, for the log; cleared by the reader. */
    static volatile String lastWhy = "";

    /** "fil" when the sentence is clearly Tagalog or Taglish, otherwise "en". */
    static String detect(String sentence) {
        String[] words = sentence.toLowerCase(Locale.ROOT).split("[^\\p{L}'\\-]+");
        int total = 0, tagalog = 0, english = 0;
        StringBuilder why = new StringBuilder();
        for (String raw : words) {
            String w = raw.replaceAll("^[-']+|[-']+$", "");
            if (w.isEmpty()) continue;
            total++;
            int v = vote(w);
            if (v == 0 && w.contains("-")) {
                // "pag-aaral", "Mag-ingat": judge by the parts
                for (String part : w.split("-")) if (vote(part) > 0) v = 1;
            }
            if (v > 0) {
                tagalog++;
                if (why.length() < 120) why.append(why.length() == 0 ? "" : ", ").append(w);
            } else if (v < 0) english++;
        }
        if (total == 0) return EN;
        String lang;
        if (tagalog * 10 >= total * 3) lang = FIL;
        // Two Tagalog words make Taglish ("Ready na akong basahin"), but not in an English paragraph that
        // happens to hold words both languages have ("they may have", "Ina", "Sana"): with several English
        // words it takes the 30% above.
        else lang = tagalog >= 2 && english < 6 && tagalog * 2 > english ? FIL : EN;
        if (lang.equals(FIL) && total >= 15) lastWhy = tagalog + " Tagalog, " + english + " English of " + total + " words (" + why + ")";
        return lang;
    }

    /** Cleaned, sentence-split, language-tagged pieces; neighbours in the same language stay separate. */
    static volatile int lastDropped;
    static volatile boolean lastVerseMode;

    /** The user's own lists: "say this word like this", and words or phrases never to read. */
    static volatile List<String[]> userSay = new ArrayList<>();
    /** A fix being tried before it is saved, only for the thread trying it. */
    private static final ThreadLocal<List<String[]>> TRYING = new ThreadLocal<>();

    private static List<String[]> says() {
        List<String[]> t = TRYING.get();
        return t != null ? t : userSay;
    }

    /** What the voice would be given for this word once the fix is saved, so that what is heard first is what is read later. */
    static String tryFix(String word, String fix, String lang) {
        List<String[]> l = new ArrayList<>();
        for (String[] p : userSay) if (!p[0].equalsIgnoreCase(word)) l.add(p);
        if (!word.trim().isEmpty()) l.add(new String[]{word.trim(), fix.trim()});
        TRYING.set(l);
        try {
            return withoutHalts(say(fix.trim(), lang));
        } finally {
            TRYING.remove();
        }
    }

    static volatile List<String> userSkip = new ArrayList<>();

    /** Parses "word = how to say it" lines (also "word -> say"); blank lines and lines without "=" are ignored. */
    static List<String[]> parseSay(String text) {
        List<String[]> out = new ArrayList<>();
        for (String l : text.split("\n")) {
            String[] p = l.split("\\s*(?:=|->|→)\\s*", 2);
            if (p.length == 2 && !p[0].trim().isEmpty() && !p[1].trim().isEmpty()) out.add(new String[]{p[0].trim(), p[1].trim()});
        }
        return out;
    }

    static List<String> parseSkip(String text) {
        List<String> out = new ArrayList<>();
        for (String l : text.split("\n")) if (!l.trim().isEmpty()) out.add(l.trim());
        return out;
    }

    private static String applyUserLists(String s) {
        for (String w : userSkip) {
            s = Pattern.compile("(?<![\\p{L}\\d])" + Pattern.quote(w) + "(?![\\p{L}\\d])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                    .matcher(s).replaceAll(" ");
        }
        for (String[] p : says()) {
            s = Pattern.compile("(?<![\\p{L}\\d])" + Pattern.quote(p[0]) + "(?![\\p{L}\\d])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                    .matcher(s).replaceAll(java.util.regex.Matcher.quoteReplacement(p[1]));
        }
        return SPACES.matcher(s).replaceAll(" ").trim();
    }

    /**
     * The user's own fixes on the words as they are about to be spoken (a translation, a reference said in
     * English): what "Fix a word" shows is what these are matched against. A fix whose new wording holds the
     * old one ("EGW = EGW Writings") was applied when the text was prepared and is not applied twice.
     */
    static String userFix(String s) {
        if (userSkip.isEmpty() && says().isEmpty()) return s;
        for (String w : userSkip) {
            s = Pattern.compile("(?<![\\p{L}\\d])" + Pattern.quote(w) + "(?![\\p{L}\\d])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                    .matcher(s).replaceAll(" ");
        }
        for (String[] p : says()) {
            Pattern whole = Pattern.compile("(?<![\\p{L}\\d])" + Pattern.quote(p[0]) + "(?![\\p{L}\\d])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            // (Only as a word of its own: "isinasamo = isinasamoo" can be applied again without harm, and was left out before.)
            if (whole.matcher(p[1]).find()) continue;
            s = whole.matcher(s).replaceAll(java.util.regex.Matcher.quoteReplacement(p[1]));
        }
        return SPACES.matcher(s).replaceAll(" ").trim();
    }

    private static final Pattern SENTENCE_CUT = Pattern.compile("(?<=[.!?\u2026][\u201D\u2019\"')\\]]{0,3})\\s+(?=[\\p{Lu}\u201C\u2018\"(\\d])");

    /**
     * The words about to be spoken as {text, tone} pieces, tone "q" for a question, "e" for an exclamation and ""
     * otherwise: each is said in its own voice. Sentences that are not questions stay together in one piece.
     */
    /** The whole text is one quotation, like a lesson's memory verse: “…” with nothing said around it. */
    static boolean wholeQuote(String s) {
        String t = s.trim();
        return t.length() >= 40 && t.matches("(?s)[\u201C\"].*[\u201D\"][.,;:]?")
                && t.substring(1, t.length() - 2).indexOf('\u201C') < 0 && t.substring(1, t.length() - 2).indexOf('\u201D') < 0;
    }

    /**
     * The text as pieces with a tone each: "q" a question, "e" an exclamation, "t" trailing off ("I thought…"), "c" cut off
     * ("Hello, Grazel—"), "b" a short beat ("No." "Not just angry."): the last three are followed by a pause.
     */
    static List<String[]> tonePieces(String s) {
        List<String[]> out = new ArrayList<>();
        boolean marks = s.indexOf('?') >= 0 || s.indexOf('!') >= 0 || s.indexOf('\u2026') >= 0 || s.contains("...") || s.indexOf('\u2014') >= 0;
        String[] sentences = SENTENCE_CUT.split(s);
        if (!marks && sentences.length < 3) {
            out.add(new String[]{s, ""});
            return out;
        }
        StringBuilder plain = new StringBuilder();
        for (String sentence : sentences) {
            String t = sentence.trim();
            if (t.isEmpty()) continue;
            long letters = t.chars().filter(Character::isLetter).count();
            // A question ends in "?" (quotation marks or a bracket may follow) and has a few words to say.
            boolean q = t.matches("(?s).*\\?[\u201D\u2019\"')\\]]{0,3}") && letters >= 4;
            // An exclamation ("Pakinggan ninyo ito!") is said with some life.
            boolean e = !q && t.matches("(?s).*![\u201D\u2019\"')\\]]{0,3}") && letters >= 4;
            boolean trail = !q && !e && t.matches("(?s).*(?:\u2026|\\.\\.\\.)[\u201D\u2019\"')\\]]{0,3}") && letters >= 3;
            boolean cut = !q && !e && !trail && t.matches("(?s).*[\u2014\u2013-][\u201D\u2019\"')\\]]{0,3}") && letters >= 3;
            int words = t.trim().split("\\s+").length;
            boolean beat = !q && !e && !trail && !cut && words <= 3 && letters >= 2 && sentences.length >= 3;
            String tone = q ? "q" : e ? "e" : trail ? "t" : cut ? "c" : beat ? "b" : "";
            if (tone.isEmpty()) {
                plain.append(plain.length() > 0 ? " " : "").append(t);
                continue;
            }
            if (plain.length() > 0) {
                out.add(new String[]{plain.toString(), ""});
                plain.setLength(0);
            }
            out.add(new String[]{t, tone});
        }
        if (plain.length() > 0) out.add(new String[]{plain.toString(), ""});
        if (out.isEmpty()) out.add(new String[]{s, ""});
        return out;
    }

    static List<Seg> prepare(List<String> lines, boolean skipTimes) {
        return prepare(lines, skipTimes, false, false);
    }

    static List<Seg> prepare(List<String> lines, boolean skipTimes, boolean skipRefs) {
        return prepare(lines, skipTimes, skipRefs, false);
    }

    private static final Pattern BARE_RANGE = Pattern.compile("[;,\\s]*\\d{1,4}\\s?[-\u2013]\\s?\\d{1,4}[\\s.;,]*");
    private static final Pattern PAGES_END = Pattern.compile("(?i)\\bpages?\\s?\\d{1,4}(?:\\s?[-\u2013]\\s?\\d{1,4})?[\\s.;,]*$");

    /** The lines before (punctuation alone aside) end in "pages 232-240", or in another such bare range. */
    private static boolean afterPages(List<String> lines, int li) {
        for (int j = li - 1; j >= 0 && j >= li - 6; j--) {
            String l = lines.get(j);
            if (l.chars().noneMatch(Character::isLetterOrDigit)) continue;
            if (BARE_RANGE.matcher(l).matches()) continue;
            return PAGES_END.matcher(l).find();
        }
        return false;
    }

    private static final Pattern PAGE_ONLY = Pattern.compile("(?i)\\s*(?:pages?|pp?\\.?|pahina)\\s?\\d{1,4}(?:\\s?[-\u2013]\\s?\\d{1,4})?\\s*[.,;:]?\\s*");

    /** The line before ends on a word the sentence can't stop at ("of", "in", "on"): this line goes on with it. */
    private static boolean inSentence(List<String> lines, int li) {
        for (int j = li - 1; j >= 0 && j >= li - 3; j--) {
            String l = lines.get(j).trim();
            if (l.isEmpty()) continue;
            java.util.regex.Matcher w = LAST_WORD.matcher(l);
            return w.find() && HANGING.contains(w.group(1).toLowerCase(Locale.ROOT));
        }
        return false;
    }

    // A reference is a book and chapter:verses, or chapter:verses alone after one ("Jeremias 1:4–10; 26:1–15"),
    // joined by ; , and "at" / "and".
    private static final Pattern REFS_LINE = Pattern.compile("\\s*(?:(?:(?:(?:[1-3]|I{1,3})\\.?\\s?)?\\p{Lu}[\\p{L}.\\-]*\\.?\\s"
            + "(?:(?:(?:ng|mga|ni|of|kay)\\s)?\\p{Lu}[\\p{L}.\\-]*\\.?\\s){0,3})?"
            + "\\d{1,3}:\\d{1,3}(?:\\s?[-\u2013\u2014]\\s?\\d{1,3}(?::\\d{1,3})?)?"
            + "(?:,\\s?\\d{1,3}(?:\\s?[-\u2013\u2014]\\s?\\d{1,3})?(?![\\d:]))*(?:[\\s;,.]|\\b(?:at|and)\\b)*)+");

    private static final Pattern QUOTE_REF = Pattern.compile("([\u201C\"])([^\u201C\u201D\"]{12,}?)([\u201D\"])(\\s*\\(([^()]{3,80})\\))");

    // ---- Ways to write a word so the voice says it differently (for "Fix a word") ----

    private static boolean vowel(char c) {
        return "aeiouAEIOU".indexOf(c) >= 0;
    }

    /** "propeta" -> "pro-pe-ta": a cut before each consonant that starts a new syllable ("ng" counts as one). */
    static String syllables(String w) {
        StringBuilder sb = new StringBuilder();
        boolean seenVowel = false;
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (!Character.isLetter(c)) {
                sb.append(c);
                seenVowel = false;
                continue;
            }
            boolean ng = (c == 'n' || c == 'N') && i + 2 < w.length() && (w.charAt(i + 1) == 'g' || w.charAt(i + 1) == 'G') && vowel(w.charAt(i + 2));
            boolean startsNext = !vowel(c) && seenVowel && (ng || i + 1 < w.length() && vowel(w.charAt(i + 1)));
            boolean vowelAfterVowel = vowel(c) && i > 0 && vowel(w.charAt(i - 1)) && Character.toLowerCase(c) != Character.toLowerCase(w.charAt(i - 1));
            if (startsNext || vowelAfterVowel) {
                sb.append('-');
                seenVowel = false;
            }
            sb.append(c);
            if (ng) sb.append(w.charAt(++i));
            if (vowel(c)) seenVowel = true;
        }
        return sb.toString();
    }

    /**
     * Other ways to write a word so the voice says it another way: in syllables, spelled the way it sounds in
     * the voice's language, or letter by letter. The user hears them and picks one; they are only ideas.
     */
    static List<String> sayIdeas(String word, boolean filVoice) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        String w = word.trim();
        if (w.isEmpty() || w.indexOf(' ') >= 0 || w.length() > 30) return new ArrayList<>();
        String low = w.toLowerCase(Locale.ROOT);
        String cap = Character.isUpperCase(w.charAt(0)) ? "U" : "";
        if (w.length() <= 5 && w.equals(w.toUpperCase(Locale.ROOT)) && w.chars().allMatch(Character::isLetter)) {
            out.add(String.join(" ", w.split(""))); // "EGW" letter by letter
        }
        out.add(syllables(w));
        // The strong syllable as the dictionary has it, its vowel doubled. (Not with an accent mark, "propes\u00EDya": the owner heard the
        // phone's voice say marked words worse.)
        Stress.Found known = filVoice ? Stress.find(w) : null;
        if (known != null) for (int k : known.from) {
            String a = Stress.accent(w, k);
            for (int i = 0; i < w.length(); i++) if (a.charAt(i) != w.charAt(i)) out.add(w.substring(0, i + 1) + Character.toLowerCase(w.charAt(i)) + w.substring(i + 1));
        }
        String sound;
        if (filVoice) {
            // An English or foreign spelling, written the way a Filipino would say it.
            sound = low.replace("tion", "syon").replace("ph", "p").replace("th", "t").replace("sh", "sy").replace("ch", "ts")
                    .replace("ck", "k").replace("qu", "kw").replace("x", "ks").replaceAll("c(?=[eiy])", "s").replace("c", "k")
                    .replace("j", "dy").replace("v", "b").replace("z", "s").replace("f", "p").replace("ee", "i").replace("ea", "i")
                    .replace("oo", "u").replace("ou", "aw").replaceAll("y$", "i").replaceAll("e$", "");
        } else {
            // A Tagalog word for an English voice: each vowel the way English would have to write it.
            StringBuilder sb = new StringBuilder();
            for (char c : syllables(low).toCharArray()) {
                sb.append(c == 'a' ? "ah" : c == 'e' ? "eh" : c == 'i' ? "ee" : c == 'o' ? "oh" : c == 'u' ? "oo" : String.valueOf(c));
            }
            sound = sb.toString();
        }
        if (!cap.isEmpty() && !sound.isEmpty()) sound = Character.toUpperCase(sound.charAt(0)) + sound.substring(1);
        out.add(sound);
        if (filVoice) out.add(syllables(sound));
        // The stress on another syllable: the stressed vowel doubled ("propeeta").
        java.util.regex.Matcher m = Pattern.compile("[aeiou]").matcher(low);
        List<Integer> at = new ArrayList<>();
        while (m.find()) at.add(m.start());
        if (at.size() >= 2) {
            int pen = at.get(at.size() - 2), last = at.get(at.size() - 1);
            out.add(w.substring(0, pen + 1) + w.charAt(pen) + w.substring(pen + 1));
            out.add(w.substring(0, last + 1) + w.charAt(last) + w.substring(last + 1));
        }
        out.remove(w);
        out.remove("");
        List<String> list = new ArrayList<>(out);
        return list.size() > 6 ? list.subList(0, 6) : list;
    }

    // ---- Voices: the Bible voice and a story's points of view ----

    /** Bible verses are read in a man's voice, then the usual voice goes on. */
    static volatile boolean bibleVoice = true;
    /** A story's "Liam's POV" / "POV: Mia" lines switch between a man's and a woman's voice. */
    static volatile boolean povOn = true;
    /** In a story, each character's quoted words are read in a voice of their own. */
    static volatile boolean castOn = true;
    /** Settings, Reading: author's notes and "please vote" lines left out; the cards after a story's end left out; scene changes marked. */
    static volatile boolean skipNotes = true, stopCards = true, sceneOn = true;
    private static final Pattern AUTHOR_NOTE = Pattern.compile("(?i)^\\s*(?:[(\\[]?a/n\\b|[(\\[]?a\\.n\\.|author'?s'? note|note from the author|\\[an\\]\\s*:)"
            + "|^.{0,120}\\b(?:please|pls|don'?t forget to|do)\\s+(?:vote|comment|follow|share)\\b.{0,60}\\b(?:vote|comment|follow|share|library|story)\\b.{0,60}$"
            + "|^.{0,60}\\b(?:thanks?|thank you|salamat)\\b.{0,20}\\b(?:for reading|sa pagbabasa|sa pagbabasa nito)\\b.{0,40}$");
    private static final Set<String> END_CARDS = new HashSet<>(Arrays.asList("you'll also like", "you may also like", "recommended for you", "share this story",
            "related stories", "similar stories", "more like this", "join the conversation", "more from this author", "you might also like"));
    private static final Pattern SCENE_BREAK = Pattern.compile("^[\\s*\\-_~=#\\u2022\\u00B7.+<>|\\u2042\\u2014\\u2013]{3,}$");
    private static final Pattern SCENE_PHRASE = Pattern.compile("(?i)^(?:later that (?:day|night|evening|morning|afternoon)|the (?:next|following) (?:day|morning|evening|night)|"
            + "(?:a few |some |many )?(?:hours|days|weeks|months|years) later|that (?:night|evening|morning)|meanwhile|kinabukasan|makalipas ang|samantala)\\b");
    /** For the log: who talks in the Bible text of the page just prepared. */
    static volatile String lastBibleCast = "";
    /** Sound effects in stories (Settings, Voice). */
    static volatile boolean sfxOn = true;
    /** For the log: the characters found on the page just prepared. */
    static volatile String lastCast = "";
    /** How characters say their lines (whispered, shouted, in tears) is heard in the voice. */
    static volatile boolean feelOn = true;
    /** The kind of text: "auto" finds it from the page, "off" never changes the voice, else one of Mood.KINDS always. */
    static volatile String moodMode = "auto";
    /** For the log: the kind of text the page just prepared was taken for. */
    static volatile String lastMood = "";
    /** The user's own "name = male / female" list, for names the reader can't tell. */
    static volatile List<String[]> userPov = new ArrayList<>();
    private static volatile String povScope = "", povCarry = "";
    private static final java.util.LinkedHashMap<String, String> povStart = new java.util.LinkedHashMap<String, String>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, String> e) {
            return size() > 60;
        }
    };

    /** The user's word on what kind each app is: package → "faith" or "story" (Settings, Bible voices, Religious apps). */
    static volatile java.util.Map<String, String> appKinds = new java.util.HashMap<>();
    /**
     * The app being read is a religious one (Sabbath School, a Bible, EGW Writings): only the storyteller, the Bible voice and
     * the Father, the Son, the Holy Spirit, Satan and demons speak; nobody else gets a character's voice. In any other app
     * (Wattpad) every character has a voice.
     */
    static volatile boolean faithApp;

    private static final Pattern FAITH_PKG = Pattern.compile("(?i)sabbath|bible|biblia|bibliya|egw|whiteestate|adventist|\\bsda\\b|hymn|church|devotion|gospel|scripture|sermon|catholic|christian|jw\\b|jworg|prayer");

    /** Whether an app is a religious one: the user's word first, else by its name. */
    static boolean isFaithApp(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        String k = appKinds.get(pkg);
        if (k != null) return k.equals("faith");
        if (pkg.equals("zylena.biblesample")) return false; // (the Bible drama sample shows every voice)
        return FAITH_PKG.matcher(pkg.replace('.', ' ')).find();
    }

    /**
     * The voice of each quotation in a religious book's paragraph: God's, Jesus's or Satan's when the words just before it, in the
     * same sentence, name the one speaking ("the Lord said unto him", "the tempter answered,"); "" for any other (the storyteller
     * reads it). A quotation that is a whole Bible passage with its own "And he said" inside is left to the storyteller: who says
     * which part of it is not known. Null when no quotation has a voice.
     */
    static String[] holyQuotes(String t) {
        List<int[]> sp = Cast.quoteSpans(t, false);
        if (sp.isEmpty()) return null;
        String[] out = new String[sp.size()];
        boolean any = false;
        for (int k = 0; k < sp.size(); k++) {
            out[k] = "";
            int from = sp.get(k)[0], to = sp.get(k)[1];
            String inside = t.substring(from, to);
            if (PASSAGE_SAYS.matcher(inside).find()) continue;
            // The words before it, back to the sentence's start or the quotation before (at most 90 letters).
            int start = Math.max(k > 0 ? sp.get(k - 1)[1] : 0, from - 90);
            String before = t.substring(start, from);
            int stop = Math.max(Math.max(before.lastIndexOf(". "), before.lastIndexOf("? ")), before.lastIndexOf("! "));
            if (stop >= 0) before = before.substring(stop + 2);
            java.util.regex.Matcher m = HOLY_SAYS.matcher(before);
            String who = null;
            while (m.find()) who = m.group(1) != null ? Cast.DIVINE_CODE : m.group(2) != null ? Cast.JESUS_CODE : "cm0^villain";
            if (who == null) continue;
            if (who.contains("^villain")) Cast.named(who, "villain");
            out[k] = who;
            any = true;
        }
        return any ? out : null;
    }

    /**
     * A religious book's paragraph that also quotes a verse of the built-in Bible: the verse keeps what the Bible says of it, and
     * the paragraph's other quotations still get God's, Jesus's or Satan's voice when the sentence names them (the Lord's curse on
     * the serpent, after Adam's own words in Genesis 3:12, was read by the storyteller).
     */
    static String[] withHoly(String[] verseCast, String t) {
        String[] holy = holyQuotes(t);
        if (verseCast == null || holy == null) return verseCast != null ? verseCast : holy;
        String[] out = verseCast.clone();
        List<int[]> sp = Cast.quoteSpans(t, false);
        for (int k = 0; k < out.length && k < holy.length && k < sp.size(); k++) {
            boolean bibleVerse = t.charAt(sp.get(k)[0]) == '\u00AB';
            if ((out[k] == null || out[k].isEmpty()) && !bibleVerse) out[k] = holy[k];
        }
        return out;
    }

    private static final String SAY_VERB = "(?:said|says|saith|spake|spoke|declared|declares|answered|answers|replied|replies|asked|asks|called|calls|cried|"
            + "commanded|commands|told|tells|assured|assures|whispered|added|continued|exclaimed|insinuated|insinuates)";
    /** "God said, If ye eat", "the Lord God called unto Adam, and said unto him,", "Jesus answered,", "The serpent said": who speaks next. */
    private static final Pattern HOLY_SAYS = Pattern.compile("(?:\\b(?:(God|[Tt]he Lord God|[Tt]he Lord|[Tt]he Father|Jehovah|[Tt]he Most High|[Tt]he Almighty)"
            + "|(Jesus|Christ|[Tt]he Saviour|[Tt]he Savior|[Tt]he Son of God)"
            + "|(Satan|[Tt]he serpent|[Tt]he tempter|[Tt]he devil|Lucifer|[Tt]he deceiver|[Tt]he enemy|[Tt]he adversary))\\b)"
            + "(?:\\s+(?:then|again|also|now|thus|boldly|quickly|calmly))?\\s+" + SAY_VERB
            + "\\b[^.!?\u201C\u201D\"]{0,60}$");
    /** A quoted passage that tells who speaks within it ("And he said, I heard thy voice…"): more than one speaker. */
    private static final Pattern PASSAGE_SAYS = Pattern.compile("(?i)\\b(?:and|then)\\s+(?:he|she|they|the lord(?: god)?|god|the serpent|the woman|adam|eve)\\s+(?:said|called|answered)\\b");

    /** In a religious app: only God, Satan and demons keep their voices; every other speaker is read by the storyteller. */
    private static String[] holyOnly(String[] codes) {
        if (!faithApp || codes == null) return codes;
        String[] out = codes.clone();
        for (int k = 0; k < out.length; k++) {
            String c = out[k];
            if (c == null || c.isEmpty()) continue;
            if (!Cast.isDivine(Cast.voice(c)) && !c.contains("^villain") && !c.contains("^demon")) out[k] = "";
        }
        return out;
    }

    /** The app being read: in another app the story's voice does not carry on. */
    static void scope(String pkg) {
        if (pkg != null) faithApp = isFaithApp(pkg);
        if (pkg == null || pkg.equals(povScope)) return;
        povScope = pkg;
        povCarry = "";
    }

    /** What a story has shown so far, per app: {Tagalog words, English words, Taglish (1), when it was last read}. */
    private static final java.util.Map<String, long[]> STORY_LANG = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Whether the story being read is Taglish. Once it has shown itself so (on any page of it), it stays so for the rest of the story:
     * its people and its storyteller keep one voice, instead of changing with how much Tagalog this one page happens to have.
     */
    private static boolean storyTaglish(String scope, List<String> lines, boolean pageSays) {
        int fil = 0, en = 0;
        for (String l : lines) {
            for (String w : l.toLowerCase(Locale.ROOT).split("[^\\p{L}']+")) {
                if (TAGALOG.contains(w)) fil++;
                else if (ENGLISH.contains(w)) en++;
            }
        }
        long now = System.currentTimeMillis();
        long[] t = STORY_LANG.computeIfAbsent(scope, k -> new long[4]);
        synchronized (t) {
            if (now - t[3] > 15 * 60 * 1000L) {
                t[0] = 0;
                t[1] = 0;
                t[2] = 0; // a different story, after a break
            }
            t[3] = now;
            t[0] += fil;
            t[1] += en;
            if (pageSays || (t[0] >= 8 && t[0] * 8 >= t[0] + t[1])) t[2] = 1;
            return t[2] == 1;
        }
    }

    private static final Pattern POV_AFTER = Pattern.compile("(?i)^[^\\p{L}]*(.{2,40}?)(?:['\u2019]s|['\u2019])?\\s+(?:P\\.?O\\.?V\\.?|point of view)[^\\p{L}]*$");
    private static final Pattern POV_BEFORE = Pattern.compile("(?i)^[^\\p{L}]*(?:P\\.?O\\.?V\\.?|point of view)(?:\\s+(?:ni|of|kay))?\\s*[:\\-\u2013\u2014]?\\s*(.{2,40}?)[^\\p{L}]*$");
    static final java.util.Set<String> MEN = new java.util.HashSet<>(Arrays.asList((
            "liam noah ethan lucas mason logan james john jon juan jose joseph joshua josh jacob jake daniel dan david dave michael mike "
            + "miguel mark marco marcus matthew matt luke paul peter pedro andrew andres anthony tony antonio carlos carlo charles christian chris "
            + "gabriel rafael angelo adrian alex alexander xander aaron adam ben benjamin brian bryan caleb cedric dylan eric erik enzo felix "
            + "francis franco gab gino harry henry ian ivan jared jason jay jayden jerome jesse joel jonathan jordan julian justin karl kevin "
            + "kyle lance leo leon louis luis manuel martin max nathan nate neil nick nico nicolas oliver oscar patrick rico robert rob ryan "
            + "sam samuel sean seth simon stephen steven thomas tom timothy tim tristan troy tyler victor vincent vince william will zach zion "
            + "ace kuya tatay papa dad daddy lolo tito sir mister mr king prince boss ramon rodel romeo ruben rey ricardo rolando renz "
            + "jericho joaquin emman emmanuel elias ezekiel dominic dom damian dante dean drake grey hunter kael kai kian knox zane "
            + "rohan arjun raj rahul aryan kabir vikram baba abba appa aiden austin blake brandon bradley brad brent brett bruce bryce cameron carter chad chase cody colin connor cooper "
            + "damon darren derek devin diego dustin edward eddie eli elijah evan finn garrett gavin george grant greg hayden "
            + "isaac jace jack jackson jaxon jeremy jimmy joe joey johnny jonah kaden keith ken kenneth kurt landon larry levi "
            + "lorenzo luca mateo micah miles mitchell nolan owen parker preston quinn raymond reid richard rick riley roman ross "
            + "russell scott shawn spencer stefan theo todd travis trevor wesley wyatt xavier zachary zack "
            + "alden arnold arvin bong carding crisanto danilo dindo edgar efren ernesto fernando gerald gilbert isidro jaime "
            + "jomar jun junjun kiko lito mario nestor noel nonoy orlando paolo ramil raul reynaldo rommel ronald ronnie "
            + "rowell santi totoy vic wilfredo andrei axel calix cairo caspian dash ezra gideon jax kaiden killian nash "
            + "rhys ryder silas soren zander zayn pablo javier santiago alejandro fernan gio lucian ethan").split(" ")));
    static final java.util.Set<String> WOMEN = new java.util.HashSet<>(Arrays.asList((
            "emma olivia ava mia sophia sofia isabella bella amelia charlotte harper evelyn abigail abby emily ella elizabeth liza camila luna "
            + "mary maria marie anne ann anna ana angela angel angelica andrea alyssa amanda amy ashley athena audrey bianca camille carla "
            + "carmen cassandra cassie catherine cathy celine chloe claire clara cristina christine daisy danica diana eliza elena erica erika "
            + "faith francine gabriela gabrielle grace hannah heaven hope irene iris ivy jade jane janine jasmine jen jenny jennifer jessica "
            + "joy joyce julia julie karen kate katherine kathryn kim kimberly kristine lara laura lea leah lily lisa liz lorraine louise lucy "
            + "lyn maddie madison maggie margaret maya megan melissa mica michelle mika nadine naomi natalie nicole nina patricia pauline "
            + "rachel rain rebecca reese rose rhea ruth sam samantha sandra sara sarah scarlett selena serena shane sophie stella summer "
            + "trisha valerie vanessa victoria vivian yna zoe zylena ate nanay mama mom mommy lola tita maam miss mrs queen princess "
            + "althea aria celeste dahlia freya gwen hazel jillian kyla lexi nova raven sienna thea venus yumi "
            + "khloe millie rimi isha priya anjali pooja neha riya meera amma kelly addison alice alison allison amber annie april ariana ariel aubrey autumn avery bailey beth "
            + "bethany brianna brooke caitlin callie carly caroline carrie casey cecilia charlie cheryl cindy courtney crystal "
            + "dana danielle dawn debbie destiny donna eden eleanor ellie eva evie fiona gemma georgia gina ginny haley hailey "
            + "harriet heather heidi helen holly isla jackie jamie jenna jill jo joanna jocelyn josie judy kaitlyn kara katie "
            + "kayla kaylee kelsey kendra kiara kira kylie lacey lauren layla leila lena lexie lindsay lola lucia lydia "
            + "mackenzie mandy mariah marissa martha melanie melody mila miranda molly monica morgan nancy nora olive paige "
            + "pamela penelope penny phoebe piper quinn riley robin rosie roxanne ruby sadie savannah shannon shelby sierra "
            + "skylar sydney tara taylor tessa tiffany tina tracy vera violet wendy willow zoey "
            + "aira aiza alma aurora baby bea carmela charmaine cherry clarisse corazon divina dolores elaine ella estela "
            + "fe gemma gloria imelda jona jovelyn juliana kath katrina kristel lanie leni liza lourdes luz lyka maricel "
            + "marites marivic maricris mylene nena nene norma pilar precious remedios rica rosalinda rowena sheila "
            + "sharon tess teresa trina vilma yolanda ysabel ysa amara astrid calla cleo elise esme juniper lyra maeve "
            + "margaux mavis ophelia seraphina yvonne julia").split(" ")));

    /** A line that says whose point of view follows: "m", "f", or "" (a narrator, or a name the reader can't tell). Null: not such a line. */
    static String povOf(String line) {
        String t = unspace(line).trim();
        if (t.length() < 5 || t.length() > 60 || !t.toLowerCase(Locale.ROOT).matches(".*(?:p\\.?o\\.?v|point of view).*")) return null;
        java.util.regex.Matcher m = POV_AFTER.matcher(t);
        String name = m.matches() ? m.group(1) : null;
        if (name == null) {
            m = POV_BEFORE.matcher(t);
            name = m.matches() ? m.group(1) : null;
        }
        if (name == null) return null;
        name = name.replaceAll("[^\\p{L}\\s'\u2019-]", " ").trim().toLowerCase(Locale.ROOT);
        if (name.isEmpty()) return null;
        for (String[] u : userPov) {
            if (name.equals(u[0].toLowerCase(Locale.ROOT)) || name.startsWith(u[0].toLowerCase(Locale.ROOT) + " ")) {
                String g = u[1].toLowerCase(Locale.ROOT);
                return g.startsWith("m") || g.startsWith("l") || g.startsWith("b") && g.startsWith("boy") ? "m" : "f"; // male, lalaki, boy; else female, babae, girl
            }
        }
        if (name.matches("(?:third|3rd|author|narrator|someone|unknown|omniscient|general|writer|ikatlong).*")) return "";
        for (String w : name.split("[\\s-]+")) {
            if (MEN.contains(w)) return "m";
            if (WOMEN.contains(w)) return "f";
        }
        String first = name.split("[\\s-]+")[0];
        if (first.matches(".*(?:a|ah|ie|elle|ette|ine|lyn|lynn|ella|ina|ita|een|eth)$")) return "f";
        if (first.matches(".*(?:o|us|son|ton|ito|ard|bert|iel|ian)$")) return "m";
        return "";
    }

    private static final Pattern QUOTE_THEN_REF = Pattern.compile("([\u201C\"])([^\u201C\u201D\"]{12,}?)([\u201D\"])(\\s*\\(([^()]{3,80})\\))");

    /** A quotation followed by its Bible reference in brackets: the quoted words are marked as Bible text. */
    static String markVerses(String s) {
        if (s.indexOf('(') < 0 || s.indexOf('\u000E') >= 0) return s;
        java.util.regex.Matcher m = QUOTE_THEN_REF.matcher(s);
        StringBuffer sb = new StringBuffer();
        boolean any = false;
        while (m.find()) {
            if (Bible.firstRef(m.group(5)) == null) {
                m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(m.group()));
                continue;
            }
            any = true;
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(m.group(1) + "\u000E" + m.group(2) + "\u000F" + m.group(3) + m.group(4)));
        }
        m.appendTail(sb);
        return any ? sb.toString() : s;
    }

    /** Quotes followed by their reference whose verse is found: the English verse, marked for the English voice. */
    static String englishVerses(String s) {
        if (s.indexOf('(') < 0) return s;
        java.util.regex.Matcher m = QUOTE_REF.matcher(s);
        StringBuffer sb = new StringBuffer();
        boolean any = false;
        while (m.find()) {
            String ref = Bible.firstRef(m.group(5)), en = ref == null ? null : Bible.englishFor(m.group(2), ref);
            if (en == null || !detect(m.group(2)).equals(FIL)) {
                m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(m.group()));
                continue;
            }
            any = true;
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(m.group(1) + "\u000E" + en + "\u000F" + m.group(3) + m.group(4)));
        }
        m.appendTail(sb);
        return any ? sb.toString() : s;
    }

    /** Applies f to the text outside kept verses only (a Tagalog respelling must not touch the English verse). */
    static String outsideVerses(String s, java.util.function.UnaryOperator<String> f) {
        if (s.indexOf('\u000E') < 0) return f.apply(s);
        java.util.regex.Matcher m = VERSE_SPAN.matcher(s);
        StringBuilder sb = new StringBuilder();
        int at = 0;
        while (m.find()) {
            sb.append(f.apply(s.substring(at, m.start()))).append(m.group());
            at = m.end();
        }
        return sb.append(f.apply(s.substring(at))).toString();
    }

    private static String hideVerseSpaces(String s) {
        java.util.regex.Matcher m = VERSE_SPAN.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(m.group().replace(' ', '\u0005')));
        m.appendTail(sb);
        return sb.toString();
    }

    /** readVerses: read the words of each cited verse (takes the place of skipRefs). */
    static List<Seg> prepare(List<String> lines, boolean skipTimes, boolean skipRefs, boolean readVerses) {
        List<Seg> out = new ArrayList<>();
        int dropped = 0;
        lastCodes = "";
        lastBibleCast = "";
        lastRefLine = "";
        Bible.page(lines);
        String pendingFx = "";
        boolean hissed = false; // the tempter's hiss is heard once, when he first speaks on a page
        boolean verse = Bible.verseMode(lines);
        boolean screenFil = mostlyTagalog(lines);
        lastVerseMode = verse;
        // Whose voice reads: a story's "Liam's POV" lines switch it, and it carries on to the next page.
        String pageKey = null;
        for (String l : lines) if (l.trim().length() >= 3) {
            pageKey = povScope + "|" + (l.trim().length() > 60 ? l.trim().substring(0, 60) : l.trim());
            break;
        }
        String who = "";
        if (povOn && pageKey != null) {
            synchronized (povStart) {
                String had = povStart.get(pageKey);
                who = had != null ? had : povCarry;
                povStart.put(pageKey, who);
            }
        }
        // A story's characters each get a voice of their own for what they say.
        // (Not in a religious app: there only God, Satan and demons have voices of their own.)
        String[][] cast = castOn && !verse && !faithApp ? Cast.speakers(lines, povScope) : null;
        // A few quotations in a lesson or a book: the people get voices, but shouts, laughs, sounds and scene changes are for stories.
        final boolean storyText = cast != null && !Cast.lastLight;
        // The people of the Bible have the same feelings, sounds and sound effects a story's characters have (the words of
        // Scripture themselves are never changed or left out for them).
        final boolean bibleStory = verse && castOn;
        final boolean feat = cast != null || bibleStory; // (a lesson with a few quotations has them too)
        final boolean taglishStory = cast != null && storyTaglish(povScope, lines, hasTagalog(lines));
        lastCast = cast == null ? "" : Cast.lastSummary;
        String mood = moodMode.equals("off") ? "" : moodMode.equals("auto") ? Mood.of(lines, verse) : moodMode;
        lastMood = moodMode.equals("auto") ? Mood.lastWhy : "";
        // The cards after a story ("You'll also like…") are not part of it.
        int endAt = lines.size();
        if (stopCards) {
            for (int li = 1; li < lines.size(); li++) {
                if (END_CARDS.contains(lines.get(li).trim().toLowerCase(Locale.ROOT))) {
                    endAt = li;
                    break;
                }
            }
        }
        boolean pendingScene = false;
        for (int li = 0; li < lines.size(); li++) {
            if (li >= endAt) break;
            if (povOn) {
                String pv = povOf(lines.get(li));
                if (pv != null) who = pv;
            }
            // A reference alone on its line belongs to the quote before it.
            if (lines.get(li).length() <= 40 && !out.isEmpty() && out.get(out.size() - 1).ref == null && Bible.onlyRef(lines.get(li))) {
                Seg quoted = out.get(out.size() - 1);
                quoted.ref = Bible.firstRef(lines.get(li));
                // The verse it belongs to is read in the Bible voice.
                // (A heading above a list of references, "Basahin para sa Aralin…", is no verse.)
                boolean isQuote = false;
                for (Seg g : out) if (g.line == quoted.line) isQuote |= g.text.indexOf('\u201C') >= 0 || g.text.indexOf('"') >= 0;
                if (bibleVoice && isQuote) bibleQuote(out, quoted.line);
            }
            if (UI_NOISE.contains(lines.get(li).trim().toLowerCase(Locale.ROOT))) continue;
            if (skipNotes && !verse && lines.get(li).length() <= 200 && AUTHOR_NOTE.matcher(lines.get(li)).find()) continue;
            if (sceneOn && !verse) {
                String tl = lines.get(li).trim();
                if (SCENE_BREAK.matcher(tl).matches()) {
                    pendingScene = true;
                    continue;
                }
                if (tl.length() <= 70 && SCENE_PHRASE.matcher(tl).find()) pendingScene = true;
            }
            if (lines.get(li).trim().matches("(?i)search \\d+ of \\d+")) continue; // the EGW app's search counter
            // A reference link alone on its line after a quote ("Verse 35.", "Apology, paragraph 50." split over two lines in the
            // EGW app): it points to the source, it is not part of the reading.
            if (refLink(lines, li)) continue;
            String cleaned = Bible.fillBooks(applyUserLists(dropCodes(clean(dropCodes(lines.get(li))))));
            // A link inside a sentence ("In this volume, on | page 13 | , Mrs. White states…") is part of it.
            boolean inSentence = inSentence(lines, li);
            if (cleaned.isEmpty() && inSentence && PAGE_ONLY.matcher(lines.get(li)).matches()) cleaned = applyUserLists(clean(lines.get(li)));
            // "See pages 232-240 ; 254-258": the second range is a link of its own with no word before it.
            if (BARE_RANGE.matcher(lines.get(li)).matches() && afterPages(lines, li)) {
                cleaned = "and pages " + lines.get(li).replaceAll("[^\\d\u2013-]", "");
            }
            if (cleaned.isEmpty() || cleaned.chars().noneMatch(Character::isLetterOrDigit)) continue;
            // A line of nothing but references ("Bilang 13:26–30; Jer. 1:4–10; …"), even with a book name the
            // reader doesn't know: with "skip Bible references" it is not read (only the verses' words are worth it).
            if (skipRefs && !readVerses && !inSentence) {
                String flat = SPACES.matcher(Bible.normalize(lines.get(li))).replaceAll(" ").trim();
                // (References in brackets are skipped anyway and don't make a sentence a list.)
                String open = Bible.stripRefs(ODD_HYPHEN.matcher(flat).replaceAll("-"));
                int[] share = Bible.refShare(open.isEmpty() ? flat : open);
                // Only references, or a list of three or more with hardly a word between them.
                if (REFS_LINE.matcher(ODD_HYPHEN.matcher(flat).replaceAll("-")).matches() || share[0] >= 3 && share[1] <= 12) continue;
                if (share[0] >= 2 && share[1] <= 40 && lastRefLine.isEmpty()) lastRefLine = flat; // for the log: why it was read
            }
            char endCh = cleaned.charAt(cleaned.length() - 1);
            boolean heading = cleaned.length() <= 70 && ".!?…,;:\"”’)".indexOf(endCh) < 0 && cleaned.chars().anyMatch(Character::isLetter);
            // A quotation with its reference after it ("…halimbawa” (1 Corinto 10:11)) is Bible text: marked, so the
            // Bible voice reads it and the usual voice takes over again after it.
            if (bibleVoice && !verse) cleaned = markVerses(cleaned);
            List<String> verseCodes = new ArrayList<>();
            // A line that only lists references ("Exodo 4:10–16, Lucas 8:22–25, Juan 3:1–10, …", the week's reading) names them:
            // each passage is read where the lesson asks for it ("Basahin ang Exodo 4:10–16"), not all of them here at once.
            boolean refList = false;
            if (readVerses && !verse && !inSentence) {
                String flat = SPACES.matcher(Bible.normalize(cleaned)).replaceAll(" ").trim();
                int[] share = Bible.refShare(flat);
                refList = share[0] >= 2 && (REFS_LINE.matcher(ODD_HYPHEN.matcher(flat).replaceAll("-")).matches() || share[1] == 0); // ("Basahin ang …" is a sentence: read)
                if (refList) Bible.note("a list of " + share[0] + " references: only named (" + (flat.length() > 60 ? flat.substring(0, 60) + "…" : flat) + ")");
            }
            if (readVerses && !verse && !refList) {
                Bible.lineBefore = li > 0 ? lines.get(li - 1) : "";
                cleaned = Bible.takeCodes(Bible.withVerses(cleaned, Bible.hasTagalogBook(cleaned) || detect(cleaned).equals(FIL)), verseCodes);
            } else if (skipRefs) {
                // A reference shown as its own link leaves "Apostol (" and "). Matapos" behind; tidy those ends.
                // A reference the sentence goes through ("foretold in | Daniel 8:14 | represented") is read.
                String stripped = Bible.stripRefs(cleaned);
                if (stripped.isEmpty() && inSentence) stripped = cleaned;
                cleaned = stripped.replaceAll("\\s*[(\\[]\\s*$", "")
                        .replaceAll("\\s*(?:[(\\[]\\s*(?:[Cc]f\\.?|[Ss]ee(?: also)?|[Cc]ompare)|[Cc]f\\.)\\s*$", "") // "(Cf." left by a skipped reference
                        .replaceAll("^[\\s)\\].]+", ""); // a comma stays: ", Ellen White deals…" goes on from the line before
                if (cleaned.chars().noneMatch(Character::isLetter)) continue;
            }
            // "(Cf." and the like, left alone on a line when its reference is a separate link.
            if (cleaned.replaceAll("(?i)\\b(?:cf|see also|see|compare)\\b", "").chars().noneMatch(Character::isLetter)) continue;
            // Before sentence splitting, so "Gen. 1:1-5" isn't cut at the abbreviation's full stop.
            boolean fil = Bible.hasTagalogBook(cleaned) || detect(cleaned).equals(FIL);
            cleaned = Bible.expand(cleaned, fil);
            String[] bibleQuotes = null;
            if (verse && castOn && !heading) {
                // Bible text has people in it who talk: the words each says get their own voice, the narrator keeps the Bible voice.
                // A verse of the built-in Bible is worked out with its whole chapter (in the background, the next chapter lined up beforehand);
                // any other text, or a version that differs, is worked out alone.
                BibleCast.Result bc = BibleDirector.lineResult(cleaned);
                boolean planned = bc != null;
                if (bc == null) bc = BibleCast.annotate(cleaned);
                if (bc != null && bc.codes.length == 0) bc = null;
                if (bc != null) {
                    cleaned = bc.text;
                    bibleQuotes = holyOnly(bc.codes);
                    if (lastBibleCast.length() < 300) lastBibleCast += (lastBibleCast.isEmpty() ? "" : " | ") + (planned ? "plan " + BibleDirector.lastPlace : bc.summary);
                }
            }
            if (verse) {
                cleaned = Bible.stripVerseNumbers(cleaned);
                if (cleaned.isEmpty() || cleaned.chars().noneMatch(Character::isLetterOrDigit)) continue;
            }
            if (skipTimes) {
                String before = cleaned;
                cleaned = Timestamps.strip(cleaned);
                if (cleaned.isEmpty() || cleaned.chars().noneMatch(Character::isLetterOrDigit)) {
                    if (!before.isEmpty()) dropped++;
                    continue;
                }
            }
            // A Tagalog or Taglish paragraph keeps one voice throughout, the way one person would read it,
            // instead of flipping to the English voice for each English sentence.
            // The Bible's own people (from the built-in verses): one voice code for each quotation made from them.
            String[] verseCast = null;
            if (cast == null && bibleQuotes == null && !verseCodes.isEmpty()) {
                List<int[]> sp = Cast.quoteSpans(cleaned, false);
                verseCast = new String[sp.size()];
                int ci = 0;
                for (int k = 0; k < sp.size(); k++) {
                    verseCast[k] = cleaned.charAt(sp.get(k)[0]) == '\u00AB' && ci < verseCodes.size() ? verseCodes.get(ci++) : "";
                }
                verseCast = holyOnly(verseCast);
            }
            // (Judged on the line as it was printed: the words in capitals have been lowercased by now.)
            final boolean shoutLine = storyText && feelOn && !verse && lines.get(li).indexOf('"') < 0 && lines.get(li).indexOf('\u201C') < 0 && isShout(lines.get(li));
            boolean hasVerse = cleaned.indexOf('\u000E') >= 0;
            // A religious book's own pages (Ellen White's): God, Jesus and Satan keep their voices when the sentence names them
            // just before their words ("God said, If ye eat “ye shall surely die.”", "The serpent answers, “Ye shall not…”").
            // (They had them only while such a page was mistaken for a Bible chapter, until 2.66.)
            if (cast == null && bibleQuotes == null && faithApp && castOn && !verse && !heading) verseCast = withHoly(verseCast, cleaned);
            final String[] cl = cast != null ? cast[li] : bibleQuotes != null ? bibleQuotes : verseCast;
            // In a story with Tagalog in it (Taglish too) every character, and the storyteller, keep the Tagalog voice:
            // a character whose line has English words in it used to switch to the English voice and back.
            boolean para = fil || taglishStory || langOf(hasVerse ? VERSE_SPAN.matcher(cleaned).replaceAll(" ") : cleaned, screenFil).equals(FIL);
            // A kept verse is never cut into sentences or chunks: its spaces are hidden meanwhile.
            if (hasVerse) cleaned = hideVerseSpaces(cleaned);
            boolean bibleOpen = false; // inside a passage "Read verse text" put in (marked BIBLE_ON … BIBLE_OFF)
            // ". . ." is one pause, not three full stops (it cut "magkakabisa . . . kaagad" in two pieces).
            for (String sentence : SENTENCE_END.split(SPACED_DOTS.matcher(cleaned).replaceAll("\u2026"))) {
                sentence = sentence.trim();
                if (sentence.isEmpty() || sentence.chars().noneMatch(Character::isLetterOrDigit)) continue;
                sentenceCount++;
                String laughWho = null, laughSaid = "";
                if (laughOn && feat && !hasVerse && LAUGH.matcher(sentence).find()) {
                    String[] lw = laugher(sentence, cl);
                    String stripped = verse ? sentence : withoutLaugh(sentence); // (Scripture keeps its words: the laugh is heard after them)
                    if (verse ? !lw[2].startsWith("cd") : !stripped.equals(sentence)) {
                        String key = lw[2].isEmpty() ? "narrator" : Cast.voice(lw[2]);
                        Integer was = LAUGHED_AT.get(key);
                        // Not at every mention: a character laughs aloud at most once in a few sentences.
                        if (was == null || sentenceCount - was >= 6) {
                            LAUGHED_AT.put(key, sentenceCount);
                            laughWho = lw[2];
                            laughSaid = laughText(key, lw[0], lw[1], GIGGLE.matcher(sentence).find());
                        }
                        String lgLang = para ? FIL : langOf(sentence, screenFil);
                        sentence = stripped;
                        if (sentence.isEmpty() || sentence.chars().noneMatch(Character::isLetterOrDigit)) {
                            if (laughWho != null) out.add(laughSeg(laughWho, laughSaid, lgLang, li, cl, mood));
                            continue;
                        }
                    }
                }
                // The sounds people make without words (a sigh, a gasp, a groan): made by the character, as the author wrote it.
                Seg soundAfter = null;
                if (soundsOn && feat && !hasVerse) {
                    String kind = NonVerbal.kindOf(sentence);
                    String[] who2 = kind == null ? null : laugher(sentence, cl);
                    if (kind != null && !(verse && who2[2].startsWith("cd"))) {
                        String key = (who2[2].isEmpty() ? "narrator" : Cast.voice(who2[2])) + ":" + kind;
                        Integer was = SOUNDED_AT.get(key);
                        boolean allowed = was == null || sentenceCount - was >= 6; // not at every mention
                        String stripped = NonVerbal.without(sentence, kind);
                        boolean quotedTag = !verse && !stripped.equals(sentence) && NonVerbal.hasQuote(sentence);
                        boolean only = !verse && NonVerbal.onlySound(sentence, kind);
                        if (allowed) {
                            SOUNDED_AT.put(key, sentenceCount);
                            String[] sd = NonVerbal.say(kind, sentence);
                            String sLang = para ? FIL : langOf(sentence, screenFil);
                            Seg sg = soundSeg(who2[2], sd[0], sd[1], sLang, li, cl, mood);
                            if (only) {
                                out.add(sg); // the author wrote little more than the sound: the sound is all that is heard
                                continue;
                            } else if (quotedTag) {
                                sentence = stripped; // "…," she said with a sigh: the words said, then the sigh
                                soundAfter = sg;
                            } else {
                                out.add(sg); // a longer sentence: the sound first, then the sentence as written
                            }
                        }
                    }
                }
                // Sound effects in a story: a sound written out ("Ring, ring!") is played instead of said; a sentence
                // that tells of one (a knock, a door, thunder) plays it as it is read.
                String fx = "";
                if (sfxOn && feat && !hasVerse && Bible.firstRef(sentence) == null) {
                    String solo = verse ? null : Sfx.solo(sentence);
                    if (solo != null) {
                        pendingFx = personal(solo, sentence, cl);
                        continue;
                    }
                    fx = personal(Sfx.detect(sentence), sentence, cl);
                }
                if (fx.isEmpty()) {
                    fx = pendingFx;
                    pendingFx = "";
                }
                for (String part : sentence.indexOf('\u000E') >= 0 ? java.util.Collections.singletonList(sentence) : chunk(sentence, 220)) {
                    // A passage cut into sentences: each piece of it is marked as Bible text again.
                    if (bibleOpen) part = BIBLE_ON + part;
                    int on = part.lastIndexOf(BIBLE_ON), off = part.lastIndexOf(BIBLE_OFF);
                    bibleOpen = on > off;
                    if (bibleOpen) part = part + BIBLE_OFF;
                    if (part.replace(String.valueOf(BIBLE_ON), "").replace(String.valueOf(BIBLE_OFF), "").trim().isEmpty()) continue;
                    String segLang = para ? FIL : langOf(part, screenFil);
                    // A person from abroad (an American, a Briton, a foreigner) speaks English even in a Tagalog story, in the accent the story gives.
                    if (para && cast != null && cl != null && cl.length > 0 && part.matches("(?s).*[\"“”«»].*") && clearlyEnglish(part)) {
                        boolean abroad = true;
                        for (String c : cl) if (c == null || c.isEmpty() || Cast.accentOf(c).isEmpty()) abroad = false;
                        if (abroad) segLang = EN;
                    }
                    Seg g = new Seg(part.replace('\u0005', ' '), segLang, li, li, heading);
                    g.who = verse && bibleVoice ? "m" : who; // a page of Bible text is read in the Bible voice
                    // A line of the story in CAPITALS ("I ENTERED THE WRONG CAR!") is shouted, quoted or not.
                    if (shoutLine) g.who = g.who + "~s";
                    if (cast != null) g.cast = cast[li];
                    else if (bibleQuotes != null) g.cast = bibleQuotes;
                    else if (verseCast != null) g.cast = verseCast;
                    g.mood = mood;
                    g.story = cast != null && !Cast.lastLight;
                    if (fx.isEmpty() && !hissed && sfxOn && feat && g.cast != null) {
                        for (String cc : g.cast) if (cc != null && cc.contains("^villain")) {
                            fx = "hiss"; // the snake's hiss as the tempter begins to speak
                            hissed = true;
                            break;
                        }
                    }
                    g.sfx = fx;
                    fx = "";
                    if (feat && feelOn) g.narrFeel = Mood.ofNarration(sentence);
                    if (pendingScene) {
                        g.scene = true;
                        if (storyText && g.sfx.isEmpty()) g.sfx = "scene";
                        pendingScene = false;
                    }
                    out.add(g);
                }
                if (soundAfter != null) out.add(soundAfter);
                if (laughWho != null && !out.isEmpty()) out.add(laughSeg(laughWho, laughSaid, out.get(out.size() - 1).lang, li, cl, mood));
            }
        }
        lastDropped = dropped;
        if (povOn) povCarry = who;
        return out;
    }

    // ---- A laugh the story tells of ("she answered with a laugh", "Mia giggled") is laughed aloud by the character

    static volatile boolean laughOn = true, soundsOn = true;
    private static final java.util.Map<String, Integer> SOUNDED_AT = new java.util.HashMap<>();
    private static final Pattern LAUGH = Pattern.compile("(?i)(?<![\\p{L}])(?:laugh(?:ed|s|ing|ter)?|giggl\\w+|chuckl\\w+|cackl\\w+|snicker\\w*|guffaw\\w*|tumawa|humagikgik|humalakhak|natawa|natatawa)(?![\\p{L}])");
    private static final Pattern GIGGLE = Pattern.compile("(?i)(?<![\\p{L}])(?:giggl\\w+|snicker\\w*|humagikgik|hagikgik)(?![\\p{L}])");
    private static final Pattern WITH_LAUGH = Pattern.compile("(?i),?\\s*(?:and\\s+)?(?:with|in)\\s+(?:a|an|some)\\s+(?:\\w+\\s+){0,2}?(?:laugh|giggle|chuckle|snicker|cackle)\\w*");
    private static final Pattern LAUGHING = Pattern.compile("(?i),?\\s*(?:laughing|giggling|chuckling|snickering)(?=[.!?,\"\u201D\u2019]|\\s*$)");
    private static final Pattern LAUGH_VERB = Pattern.compile("(?i)(?<![\\p{L}])(?:laughed|giggled|chuckled|snickered|cackled)(?![\\p{L}])");
    private static final java.util.Map<String, java.util.Random> LAUGHERS = new java.util.HashMap<>();
    private static final java.util.Map<String, Integer> LAUGHED_AT = new java.util.HashMap<>();
    private static int sentenceCount;

    /** Each character has a laugh of their own, with some variety: one random sequence per voice code. */
    private static String laughText(String code, String g, String age, boolean giggle) {
        String[] list;
        if (giggle) list = new String[]{"Hihihi!", "Hehe!", "Tehehe!", "Hihi!"};
        else if (age.equals("child")) list = new String[]{"Hihihi!", "Hahaha!", "Hehehe!"};
        else if (age.equals("elder")) list = new String[]{"Hehehe.", "Heh heh heh.", "Hohoho!"};
        else if (age.equals("teen")) list = new String[]{"Hahaha!", "Hehe!", "Ha ha!"};
        else if (g.equals("m")) list = new String[]{"Hahaha!", "Ha ha ha!", "Heh heh heh.", "Hoho!"};
        else if (g.equals("f")) list = new String[]{"Hahaha!", "Ha ha ha!", "Hehehe!", "Ahaha!"};
        else list = new String[]{"Hahaha!", "Ha ha ha!"};
        synchronized (LAUGHERS) {
            java.util.Random r = LAUGHERS.get(code);
            if (r == null) {
                r = new java.util.Random(code.hashCode() * 31L + 7);
                LAUGHERS.put(code, r);
            }
            // Their own laugh most of the time, another now and then.
            int own = Math.floorMod(code.hashCode(), list.length);
            return r.nextInt(10) < 6 ? list[own] : list[r.nextInt(list.length)];
        }
    }

    /**
     * Who laughs in a sentence ("she answered with a laugh", "Luca laughed"): {gender, age, voice code}. The voice code is ""
     * when it is not known who; then the storyteller laughs.
     */
    private static String[] laugher(String sentence, String[] lineCast) {
        String g = "u", age = "adult", code = "";
        java.util.regex.Matcher m = Pattern.compile("(?<![\\p{L}'])\\p{Lu}\\p{Ll}[\\p{L}']+").matcher(sentence);
        while (m.find() && code.isEmpty()) {
            String c = Cast.voiceOf(povScope, m.group());
            if (!c.isEmpty()) code = c;
        }
        char want = SHE.matcher(sentence).find() ? 'f' : HE.matcher(sentence).find() ? 'm' : 'u';
        if (code.isEmpty() && lineCast != null) {
            for (int k = lineCast.length - 1; k >= 0 && code.isEmpty(); k--) {
                String c = lineCast[k];
                if (c == null || !Cast.isCode(Cast.voice(c))) continue;
                char cg = Cast.genderOf(Cast.voice(c));
                if (want == 'u' || cg == want) code = Cast.voice(c) + (Cast.styleOf(c).isEmpty() ? "" : "^" + Cast.styleOf(c));
            }
        }
        if (!code.isEmpty()) {
            char cg = Cast.genderOf(Cast.voice(code));
            g = String.valueOf(cg == 'm' || cg == 'f' ? cg : 'u');
            age = Persona.ageOf(Cast.styleOf(code));
        } else {
            g = want == 'u' ? "u" : String.valueOf(want);
        }
        return new String[]{g, age, code};
    }

    /**
     * The sentence without the words that only tell of the laugh, so the laugh is heard instead of described:
     * "…," she answered with a laugh. becomes "…," she answered. A sentence that is only the laugh ("Mia giggled.") is left empty.
     */
    private static String withoutLaugh(String sentence) {
        String t = WITH_LAUGH.matcher(sentence).replaceAll("");
        t = LAUGHING.matcher(t).replaceAll("");
        if (LAUGH_VERB.matcher(t).find()) {
            boolean quoted = t.indexOf('"') >= 0 || t.indexOf('\u201C') >= 0 || t.indexOf('\u201D') >= 0;
            if (quoted) {
                t = LAUGH_VERB.matcher(t).replaceFirst("said"); // a tag after what was said
            } else if (t.trim().split("\\s+").length <= 5) {
                return ""; // "Luca laughed." / "Mia giggled.": the laugh itself takes its place
            }
        }
        return t.trim();
    }

    /** The laugh as a piece of its own, said by the one who laughs, with a laughing tone. */
    private static Seg laughSeg(String who, String said, String lang, int li, String[] lineCast, String mood) {
        Seg lg = new Seg(said, lang, li, li, false);
        lg.who = who + "~l";
        lg.cast = lineCast;
        lg.mood = mood;
        lg.story = true;
        return lg;
    }

    private static boolean isShout(String t) {
        int caps = 0, letters = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isLetter(c)) {
                letters++;
                if (Character.isUpperCase(c)) caps++;
            }
        }
        return letters >= 6 && caps * 10 >= letters * 8;
    }

    /** A sound a person makes (a sigh, a gasp), as a piece of its own, said by the one who makes it with the feeling the author wrote. */
    private static Seg soundSeg(String who, String said, String feel, String lang, int li, String[] lineCast, String mood) {
        Seg sg = new Seg(said, lang, li, li, false);
        sg.who = who + (feel.isEmpty() ? "" : "~" + feel);
        sg.cast = lineCast;
        sg.mood = mood;
        sg.story = true;
        return sg;
    }

    private static final Pattern SHE = Pattern.compile("(?i)\\b(?:she|her|hers|herself)\\b"), HE = Pattern.compile("(?i)\\b(?:he|his|him|himself)\\b");

    /**
     * The sound of a person (a laugh, a sigh) made by the one the sentence is about: a named character, else "she" / "he",
     * else whoever speaks in the line; with their gender and age. The effect's name followed by "@gender@age".
     */
    private static String personal(String fx, String sentence, String[] lineCast) {
        if (!Sfx.person(fx)) return fx;
        char g = 'u';
        String age = "adult";
        boolean found = false;
        java.util.regex.Matcher m = Pattern.compile("(?<![\\p{L}'])\\p{Lu}\\p{Ll}[\\p{L}']+").matcher(sentence);
        while (m.find() && !found) {
            String[] info = Cast.infoOf(povScope, m.group());
            if (info != null && !info[0].equals("u")) {
                g = info[0].charAt(0);
                age = info[1];
                found = true;
            }
        }
        if (!found) {
            if (SHE.matcher(sentence).find()) {
                g = 'f';
                found = true;
            } else if (HE.matcher(sentence).find()) {
                g = 'm';
                found = true;
            }
        }
        if (lineCast != null) {
            for (int k = lineCast.length - 1; k >= 0; k--) {
                String c = lineCast[k];
                if (c == null || !Cast.isCode(Cast.voice(c))) continue;
                char cg = Cast.genderOf(Cast.voice(c));
                if (!found && (cg == 'm' || cg == 'f')) g = cg;
                if (Persona.ageOf(Cast.styleOf(c)).equals("child") || Persona.ageOf(Cast.styleOf(c)).equals("elder") || Persona.ageOf(Cast.styleOf(c)).equals("teen")) age = Persona.ageOf(Cast.styleOf(c));
                break;
            }
        }
        return Sfx.variant(fx, g, age);
    }

    /** Breaks very long sentences at commas or spaces so a voice never has to hold one for ages. */
    private static List<String> chunk(String s, int max) {
        List<String> out = new ArrayList<>();
        while (s.length() > max) {
            int cut = s.lastIndexOf(',', max);
            if (cut < max / 3) cut = s.lastIndexOf(' ', max);
            if (cut < max / 3) cut = max;
            out.add(s.substring(0, cut + 1).trim());
            s = s.substring(cut + 1).trim();
        }
        if (!s.isEmpty()) out.add(s);
        return out;
    }

    /** Joins neighbouring pieces of one language so the voice speaks them as one flowing run. */
    static List<Seg> merge(List<Seg> segs, int maxChars) {
        return merge(segs, maxChars, maxChars, false, false);
    }

    /**
     * firstMax: a short first run so speech starts quickly. anyLang: for voices that speak both languages
     * themselves, so one voice reads everything. perLine: start a new run at each screen line, so the reader
     * can pause between paragraphs.
     */
    static List<Seg> merge(List<Seg> segs, int firstMax, int maxChars, boolean anyLang, boolean perLine) {
        List<Seg> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        String lang = null;
        int first = 0, last = 0;
        boolean head = true, done = false;
        String prev = "", ref = null, who = "";
        String[] cast = null;
        String mood = "";
        boolean story = false, sceneRun = false;
        String sfxRun = "", narrRun = "";
        int[] castState = {0, 0}; // quoted parts of this paragraph already given out, and 1 when the last is still open
        for (Seg s : segs) {
            int max = out.isEmpty() ? firstMax : maxChars;
            boolean newLang = !anyLang && lang != null && !lang.equals(s.lang);
            // A link or an italic word inside a sentence comes as its own line ("shall" / "prophesy" / "and your…"):
            // that is still one sentence, read and translated in one go.
            boolean goesOn = perLine && lang != null && s.line != last && continues(prev, s.text);
            // A long sentence cut in pieces stays in one run, so it is never read or translated in halves
            // ("…and the early" / "1850's"), unless it is far too long.
            boolean midSentence = lang != null && s.line == last && !prev.isEmpty()
                    && ".!?…".indexOf(prev.charAt(prev.length() - 1)) < 0 && sb.length() + s.text.length() <= max * 2;
            if ((goesOn || midSentence) && sb.length() > 0 && sb.charAt(sb.length() - 1) == '.' && !prev.endsWith(".")) sb.setLength(sb.length() - 1);
            boolean newLine = perLine && lang != null && s.line != last && !goesOn;
            boolean newKind = lang != null && done != s.translated; // translated text never joins untranslated
            boolean tooLong = sb.length() + s.text.length() > max && !midSentence;
            boolean newWho = lang != null && !who.equals(s.who); // another voice reads from here
            boolean newScene = lang != null && s.scene; // a scene change always starts a run of its own
            boolean newFx = lang != null && !s.sfx.isEmpty(); // so does a sentence with a sound effect: the sound plays where it starts
            boolean newNarr = lang != null && !s.narrFeel.equals(narrRun); // and a change in the storyteller's feeling
            if (lang != null && (newLang || newLine || newKind || tooLong || newWho || newScene || newFx || newNarr)) {
                out.add(new Seg(sb.toString(), lang, first, last, head, done));
                out.get(out.size() - 1).ref = ref;
                out.get(out.size() - 1).who = who;
                out.get(out.size() - 1).mood = mood;
                out.get(out.size() - 1).story = story;
                out.get(out.size() - 1).scene = sceneRun;
                out.get(out.size() - 1).sfx = sfxRun;
                out.get(out.size() - 1).narrFeel = narrRun;
                castState = castOf(out.get(out.size() - 1), cast, castState, s.line);
                cast = null;
                ref = null;
                sb.setLength(0);
                lang = null;
                head = true;
            }
            done = s.translated;
            who = s.who;
            head &= s.heading;
            if (sb.length() == 0) {
                first = s.line;
                // A run that is already the middle of a paragraph (reading goes on from there) knows how many of the
                // paragraph's quotations were said before it.
                if (s.cast != null && (s.castFrom > 0 || s.inQuote)) castState = new int[]{s.castFrom, s.inQuote ? 1 : 0};
                cast = s.cast;
                mood = s.mood;
                story = s.story;
                sceneRun = s.scene;
                sfxRun = s.sfx;
                narrRun = s.narrFeel;
            } else if (s.line != last && (cast != null || s.cast != null)) {
                // Two screen lines read as one sentence: the second one's characters follow the first one's.
                int had = Cast.quoteSpans(sb.toString(), false).size();
                String[] both = new String[had + (s.cast == null ? 0 : s.cast.length)];
                java.util.Arrays.fill(both, "");
                if (cast != null) System.arraycopy(cast, 0, both, 0, Math.min(had, cast.length));
                if (s.cast != null) System.arraycopy(s.cast, 0, both, had, s.cast.length);
                cast = both;
            }
            last = s.lastLine;
            if (lang == null || !anyLang || s.lang.equals(FIL)) lang = s.lang;
            if (sb.length() > 0 && !(goesOn && ",;:".indexOf(s.text.charAt(0)) >= 0)) sb.append(' ');
            sb.append(endWithStop(s.text));
            prev = s.text;
            if (s.ref != null) ref = s.ref;
        }
        if (lang != null && sb.length() > 0) {
            out.add(new Seg(sb.toString(), lang, first, last, head, done));
            out.get(out.size() - 1).ref = ref;
            out.get(out.size() - 1).who = who;
            out.get(out.size() - 1).mood = mood;
            out.get(out.size() - 1).story = story;
            out.get(out.size() - 1).scene = sceneRun;
            out.get(out.size() - 1).sfx = sfxRun;
            out.get(out.size() - 1).narrFeel = narrRun;
            castOf(out.get(out.size() - 1), cast, castState, -1);
        }
        return out;
    }

    /**
     * Gives the run its share of the paragraph's character voices. A long paragraph is read in several runs:
     * each takes up the quoted parts where the one before stopped. Returns the state for the next run.
     */
    private static int[] castOf(Seg run, String[] cast, int[] state, int nextLine) {
        run.cast = cast;
        if (cast == null) return new int[]{0, 0};
        run.castFrom = state[0];
        run.inQuote = state[1] == 1;
        List<int[]> spans = Cast.quoteSpans(run.text, run.inQuote);
        int closed = 0;
        for (int[] q : spans) closed += q[2];
        boolean open = !spans.isEmpty() && spans.get(spans.size() - 1)[2] == 0;
        if (nextLine != run.lastLine) return new int[]{0, 0}; // the next run is another paragraph
        return new int[]{state[0] + closed, open ? 1 : 0};
    }

    /** The sentence in a goes on in b: a has no sentence end, and b starts small or with a comma, colon or semicolon. */
    static boolean continues(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return false;
        int e = a.length() - 1;
        while (e > 0 && "\"”’')]".indexOf(a.charAt(e)) >= 0) e--;
        if (".!?…".indexOf(a.charAt(e)) >= 0) return false;
        int i = 0;
        while (i < b.length() - 1 && "\"“‘'([ ".indexOf(b.charAt(i)) >= 0) i++;
        char c = b.charAt(i);
        if (Character.isLowerCase(c) || ",;:".indexOf(c) >= 0) return true;
        // "…the three angels of" / "Revelation 14": a sentence never ends on "of" or "the", so a link that
        // starts with a capital still belongs to it.
        java.util.regex.Matcher w = LAST_WORD.matcher(a.substring(0, e + 1));
        return w.find() && HANGING.contains(w.group(1).toLowerCase(Locale.ROOT));
    }

    private static final java.util.regex.Pattern LAST_WORD = java.util.regex.Pattern.compile("([A-Za-z]+)$");
    private static final java.util.Set<String> HANGING = new java.util.HashSet<>(java.util.Arrays.asList(
            "of", "the", "a", "an", "and", "or", "to", "in", "on", "at", "by", "for", "with", "from", "into", "upon",
            "unto", "than", "that", "as", "his", "her", "their", "our", "your", "my", "its", "whose", "which",
            "ang", "ng", "sa", "mga", "ni", "kay", "nina", "kina", "si", "sina"));

    /** A closing full stop gives the voice its sentence-final fall and a natural pause. */
    private static String endWithStop(String t) {
        char c = t.charAt(t.length() - 1);
        // "…for a different world." already ends inside its quotation marks.
        if ("\"\u201D\u2019')".indexOf(c) >= 0 && t.length() > 1 && ".!?…,;:-\u2013\u2014".indexOf(t.charAt(t.length() - 2)) >= 0) return t;
        return (".!?…,;:".indexOf(c) >= 0) ? t : t + ".";
    }

    /**
     * The most letters an online voice is given at once. Google says a longer piece with the phone's own voice, not the online one
     * (the owner's log: paragraphs of 267, 287 and 324 letters came back in the phone's voice, the shorter ones online; later
     * pieces of 180 to 189 letters did too, even after three tries). Up to 1.3 times this is left whole, so about 170 at most.
     */
    static final int ONLINE_PIECE = 130;

    /**
     * Text cut at its sentences into pieces of about first letters, then about rest letters each (up to 1.3 times that; a piece
     * with no sentence end, semicolon or comma near there is left whole). Short text is one piece.
     */
    static java.util.List<String> pieces(String text, int first, int rest) {
        java.util.List<String> out = new java.util.ArrayList<>();
        String t = text.trim();
        while (true) {
            int max = out.isEmpty() ? first : rest;
            if (t.length() <= max * 13 / 10) break;
            int cut = cutNear(t, max);
            // No stop near there: one a little further on still beats a piece far too long ("…ni Jesus." at 180 letters).
            if (cut <= 0) cut = cutNear(t, max * 13 / 10);
            if (cut <= 0) break;
            out.add(t.substring(0, cut).trim());
            t = t.substring(cut).trim();
        }
        if (!t.isEmpty()) out.add(t);
        return out;
    }

    /** Where to cut near max letters: after the end of a sentence, else after ; or :, else after a comma; -1 if there is none. */
    private static int cutNear(String t, int max) {
        int lo = max / 3, hi = Math.min(t.length() - 1, max * 13 / 10); // (a sentence end a little early beats a comma)
        for (String marks : new String[]{".!?", ";:", ","}) {
            int best = -1;
            for (int i = lo; i <= hi; i++) {
                if (marks.indexOf(t.charAt(i)) < 0) continue;
                int j = i + 1;
                while (j < t.length() && "\"'\u201D\u2019\u00BB)]".indexOf(t.charAt(j)) >= 0) j++;
                if (j >= t.length() || !Character.isWhitespace(t.charAt(j))) continue; // "5:17", "Mr.Smith": not a stop
                if (best < 0 || Math.abs(j - max) < Math.abs(best - max)) best = j;
            }
            if (best > 0) return best;
        }
        return -1;
    }
}
