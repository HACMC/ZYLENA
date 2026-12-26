package com.zylena.screenreader;

import android.content.Context;
import android.content.SharedPreferences;

/** All settings in one place. */
final class Prefs {
    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("zylena_reader", Context.MODE_PRIVATE);
    }

    /** 0.5 to 2.0, 1.0 = normal. */
    static float rate(Context c) {
        return sp(c).getFloat("rate", 1.0f);
    }

    static void setRate(Context c, float v) {
        sp(c).edit().putFloat("rate", v).apply();
    }

    /** Tagalog speed relative to the main speed (1.0 = the same). */
    static float rateFil(Context c) {
        return sp(c).getFloat("rate_fil", 1.0f);
    }

    static void setRateFil(Context c, float v) {
        sp(c).edit().putFloat("rate_fil", v).apply();
    }

    /** System voices only. 1.0 is the voice's own pitch, which sounds the most natural. */
    /** Questions are read in an asking voice (a little higher and slower) with a moment after each. */
    static boolean questionTone(Context c) {
        return sp(c).getBoolean("question_tone", true);
    }

    static void setQuestionTone(Context c, boolean v) {
        sp(c).edit().putBoolean("question_tone", v).apply();
    }

    static float pitch(Context c) {
        return sp(c).getFloat("pitch", 1.0f);
    }

    static void setPitch(Context c, float v) {
        sp(c).edit().putFloat("pitch", v).apply();
    }

    /** Name of the chosen system voice for "en" or "fil"; empty = pick a female one automatically. */
    static String voice(Context c, String lang) {
        return sp(c).getString("voice_" + lang, "");
    }

    /** The second voice (Bible verses, a story's other point of view); empty = the default for the language. */
    static String voice2(Context c, String lang) {
        return sp(c).getString("voice2_" + lang, "");
    }

    static void setVoice2(Context c, String lang, String name) {
        sp(c).edit().putString("voice2_" + lang, name).apply();
    }

    static void setVoice(Context c, String lang, String name) {
        sp(c).edit().putString("voice_" + lang, name).apply();
    }

    /** Package of the phone's text-to-speech app to use; empty = the phone's default. */
    static String ttsPackage(Context c) {
        return sp(c).getString("tts_pkg", "");
    }

    static void setTtsPackage(Context c, String v) {
        sp(c).edit().putString("tts_pkg", v).apply();
    }

    /** What Translate turns the reading into: "" off, "fil" Tagalog, "en" English. */
    static String translateTo(Context c) {
        SharedPreferences p = sp(c);
        // Taglish was taken out of the choices: whoever had it on gets Tagalog.
        if (p.contains("translateTo")) {
            String v = p.getString("translateTo", "");
            return v.equals("taglish") ? "fil" : v;
        }
        return p.getBoolean("translate", false) ? "fil" : "";
    }

    static void setTranslateTo(Context c, String v) {
        sp(c).edit().putString("translateTo", v).putBoolean("translate", !v.isEmpty()).putBoolean("taglish", v.equals("taglish")).apply();
    }

    static boolean translate(Context c) {
        return !translateTo(c).isEmpty();
    }

    /** Taglish: English names and everyday English words stay in the Tagalog. */
    static boolean taglish(Context c) {
        return translateTo(c).equals("taglish");
    }

    /** The user's own Google Cloud Translation key (optional): accurate, and not turned away like the free web one. */
    static String translateKey(Context c) {
        return sp(c).getString("translate_key", "").trim();
    }

    static void setTranslateKey(Context c, String v) {
        sp(c).edit().putString("translate_key", v.trim()).apply();
    }

    static boolean floatingButton(Context c) {
        return sp(c).getBoolean("floating", true);
    }

    static void setFloatingButton(Context c, boolean v) {
        sp(c).edit().putBoolean("floating", v).apply();
    }

    static boolean autoRead(Context c) {
        return sp(c).getBoolean("auto_read", false);
    }

    static void setAutoRead(Context c, boolean v) {
        sp(c).edit().putBoolean("auto_read", v).apply();
    }

    static int buttonX(Context c) {
        return sp(c).getInt("btn_x", -1);
    }

    static int buttonY(Context c) {
        return sp(c).getInt("btn_y", -1);
    }

    static void setButtonPos(Context c, int x, int y) {
        sp(c).edit().putInt("btn_x", x).putInt("btn_y", y).apply();
    }

    /** The floating button's four shortcuts (ids from Shortcuts.ALL), comma separated. */
    static String shortcuts(Context c) {
        String v = sp(c).getString("shortcuts", "scan,translate,fix,picture");
        // The first version's four (never changed by the user) get Picture text in place of Settings.
        return v.equals("scan,translate,locate,settings") ? "scan,translate,fix,picture" : v;
    }

    static void setShortcuts(Context c, String v) {
        sp(c).edit().putString("shortcuts", v).apply();
    }

    /** After 3 seconds untouched the floating button tucks half into the screen's edge. */
    static boolean tuck(Context c) {
        return sp(c).getBoolean("tuck", true);
    }

    static void setTuck(Context c, boolean v) {
        sp(c).edit().putBoolean("tuck", v).apply();
    }

    /** A quiet "ZYLENA is ready" notification, so phones that close background apps leave ZYLENA running. */
    static boolean keepAlive(Context c) {
        return sp(c).getBoolean("keep_alive", true);
    }

    static void setKeepAlive(Context c, boolean v) {
        sp(c).edit().putBoolean("keep_alive", v).apply();
    }

    /** ZYLENA's service was running; if it is off when the app opens, the phone stopped it. */
    static boolean serviceWasOn(Context c) {
        return sp(c).getBoolean("service_was_on", false);
    }

    static void setServiceWasOn(Context c, boolean v) {
        sp(c).edit().putBoolean("service_was_on", v).apply();
    }

    /** Use the better online voice and translation when the internet works. */
    static boolean useInternet(Context c) {
        return sp(c).getBoolean("use_internet", true);
    }

    static void setUseInternet(Context c, boolean v) {
        sp(c).edit().putBoolean("use_internet", v).apply();
    }

    /** The user's own Gemini key (Google AI Studio, free): Translate then tells it like a storyteller. */
    static String aiKey(Context c) {
        return sp(c).getString("ai_key", "").trim();
    }

    static void setAiKey(Context c, String v) {
        sp(c).edit().putString("ai_key", v.trim()).putString("ai_good", "").apply(); // a new key may have other models
    }

    static String aiModel(Context c) {
        return sp(c).getString("ai_model", "gemini-flash-latest");
    }

    static void setAiModel(Context c, String v) {
        sp(c).edit().putString("ai_model", v).apply();
    }

    /** The AI model that answered last, so the next start asks it first instead of waiting on a busy one. */
    static String aiGood(Context c) {
        return sp(c).getString("ai_good", "");
    }

    static void setAiGood(Context c, String v) {
        sp(c).edit().putString("ai_good", v).apply();
    }

    /** "word = translation" lines the user taught Translate. */
    static String glossary(Context c) {
        return sp(c).getString("tr_list", "");
    }

    static void setGlossary(Context c, String v) {
        sp(c).edit().putString("tr_list", v).apply();
    }

    /** How the Tagalog translation talks: "everyday" (for anyone), "casual", "modern" or "formal". */
    static String tagStyle(Context c) {
        return sp(c).getString("tag_style", "everyday");
    }

    static void setTagStyle(Context c, String v) {
        sp(c).edit().putString("tag_style", v).apply();
    }

    /** The online twin of the voice when there is internet; off, the voice on the phone always reads. */
    static boolean onlineVoice(Context c) {
        return sp(c).getBoolean("online_voice", true);
    }

    static void setOnlineVoice(Context c, boolean v) {
        sp(c).edit().putBoolean("online_voice", v).apply();
    }

    /** Gemini reads aloud with your AI key (natural voice); the phone's voice reads when it can't. */
    static boolean geminiVoice(Context c) {
        // Taken out of Settings: the free key allows only about a dozen requests a day, a few paragraphs.
        return false;
    }

    static void setGeminiVoice(Context c, boolean v) {
        sp(c).edit().putBoolean("gemini_voice", v).apply();
    }

    /** Which of Gemini's voices reads. */
    static String geminiVoiceName(Context c) {
        return sp(c).getString("gemini_voice_name", "Aoede");
    }

    static void setGeminiVoiceName(Context c, String v) {
        sp(c).edit().putString("gemini_voice_name", v).apply();
    }

    /** Data used this month under key ("data_tr", "data_voice"); starts again each month. */
    static long data(Context c, String key) {
        String month = new java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).format(new java.util.Date());
        return month.equals(sp(c).getString("data_month", "")) ? sp(c).getLong(key, 0) : 0;
    }

    static synchronized void addData(Context c, String key, long bytes) {
        String month = new java.text.SimpleDateFormat("yyyy-MM", java.util.Locale.US).format(new java.util.Date());
        SharedPreferences.Editor e = sp(c).edit();
        if (!month.equals(sp(c).getString("data_month", ""))) {
            e.putString("data_month", month).putLong("data_tr", 0).putLong("data_voice", 0);
            e.putLong(key, bytes);
        } else {
            e.putLong(key, sp(c).getLong(key, 0) + bytes);
        }
        e.apply();
    }

    /** Every setting back to how it came, except this month's data count. */
    static void restoreDefaults(Context c) {
        SharedPreferences p = sp(c);
        String month = p.getString("data_month", "");
        long tr = p.getLong("data_tr", 0), voice = p.getLong("data_voice", 0);
        p.edit().clear().putString("data_month", month).putLong("data_tr", tr).putLong("data_voice", voice).commit();
    }

    /** The shortcut menu that opens from the floating button: its size (a share of the normal, 0.6 to 1.4) and how solid it is (30 to 100 per cent). */
    static float fanScale(Context c) {
        return sp(c).getFloat("fan_scale", 0.85f);
    }

    static void setFanScale(Context c, float v) {
        sp(c).edit().putFloat("fan_scale", v).apply();
    }

    static float fanOpacity(Context c) {
        return sp(c).getFloat("fan_opacity", 90f);
    }

    static void setFanOpacity(Context c, float v) {
        sp(c).edit().putFloat("fan_opacity", v).apply();
    }

    /** The floating button's size: 0 small, 1 medium, 2 large, 3 extra large. */
    static int buttonSize(Context c) {
        return sp(c).getInt("btn_size", 0);
    }

    static void setButtonSize(Context c, int v) {
        sp(c).edit().putInt("btn_size", v).apply();
    }

    /** Leave out "2h ago", "10:42 PM", "Yesterday" and similar. */
    static boolean skipTimestamps(Context c) {
        return sp(c).getBoolean("skip_times", true);
    }

    static void setSkipTimestamps(Context c, boolean v) {
        sp(c).edit().putBoolean("skip_times", v).apply();
    }

    /**
     * What to do with Bible references: "skip" leaves them out ("...Apostol (Lucas 8:51). Matapos..." is read
     * "...Apostol. Matapos..."), "say" reads them ("Lucas kabanata 8, talata 51"), "verses" reads the verse
     * itself from the built-in Bible. One setting, so the choices can't cancel each other out.
     */
    static String refMode(Context c) {
        return sp(c).getString("ref_mode", "verses");
    }

    static void setRefMode(Context c, String v) {
        sp(c).edit().putString("ref_mode", v).apply();
    }

    static boolean skipRefs(Context c) {
        return refMode(c).equals("skip");
    }

    static boolean readVerses(Context c) {
        return refMode(c).equals("verses");
    }

    /** At the very bottom, turn to the next page (next day's lesson) and keep reading. */
    static boolean nextPage(Context c) {
        return sp(c).getBoolean("next_page", true);
    }

    static void setNextPage(Context c, boolean v) {
        sp(c).edit().putBoolean("next_page", v).apply();
    }

    /** The app that "Open & read" opens (Sabbath School unless the user picked another, e.g. Wattpad). */
    static String readApp(Context c) {
        return sp(c).getString("read_app", "com.cryart.sabbathschool");
    }

    static void setReadApp(Context c, String pkg) {
        sp(c).edit().putString("read_app", pkg).apply();
    }

    /** Leave out button names, icons and short tappable labels. */
    static boolean skipButtons(Context c) {
        return sp(c).getBoolean("skip_buttons", true);
    }

    static void setSkipButtons(Context c, boolean v) {
        sp(c).edit().putBoolean("skip_buttons", v).apply();
    }

    /** At the end of the screen, scroll down by itself and keep reading until the page ends. */
    static boolean wholePage(Context c) {
        return sp(c).getBoolean("whole_page", true);
    }

    static void setWholePage(Context c, boolean v) {
        sp(c).edit().putBoolean("whole_page", v).apply();
    }

    /** Gold outline on screen around the paragraph being read. */
    static boolean highlight(Context c) {
        return sp(c).getBoolean("highlight", true);
    }

    static void setHighlight(Context c, boolean v) {
        sp(c).edit().putBoolean("highlight", v).apply();
    }

    /** Back / Pause / Skip / Stop in the notification while reading. */
    static boolean notificationControls(Context c) {
        return sp(c).getBoolean("notif_controls", true);
    }

    static void setNotificationControls(Context c, boolean v) {
        sp(c).edit().putBoolean("notif_controls", v).apply();
    }

    /** Shake the phone twice to stop reading. */
    static boolean shakeStop(Context c) {
        return sp(c).getBoolean("shake_stop", false);
    }

    static void setShakeStop(Context c, boolean v) {
        sp(c).edit().putBoolean("shake_stop", v).apply();
    }

    /** The user's pronunciations, one "word = how to say it" per line. */
    static String sayList(Context c) {
        return sp(c).getString("say_list", "");
    }

    /** Words or phrases never to read, one per line. */
    static String skipList(Context c) {
        return sp(c).getString("skip_list", "");
    }

    static void setLists(Context c, String say, String skip) {
        sp(c).edit().putString("say_list", say).putString("skip_list", skip).apply();
        applyLists(c);
    }

    /**
     * Once: lines of "My pronunciations" that are now built in (TextPrep.VOICE_SAY) come out of the list, so they
     * are said only by the Tagalog voice: "us = as" in the list changed "us" for the English voice too.
     * "inyo = inyo" changes nothing and goes too.
     */
    private static void builtInSay(Context c) {
        if (sp(c).getBoolean("say_builtin_2", false)) return; // (2: the owner's ganapin, mangawala and katisuran built in)
        StringBuilder keep = new StringBuilder();
        for (String l : sayList(c).split("\n")) {
            String[] p = l.split("\\s*(?:=|->|\u2192)\\s*", 2);
            boolean drop = p.length == 2 && p[0].trim().equalsIgnoreCase(p[1].trim()) && !p[0].trim().isEmpty();
            if (p.length == 2) for (String[] d : TextPrep.VOICE_SAY)
                if (d[0].equalsIgnoreCase(p[0].trim().replace('\u2019', '\'')) && d[1].equalsIgnoreCase(p[1].trim())) drop = true;
            if (!drop && !l.trim().isEmpty()) keep.append(keep.length() > 0 ? "\n" : "").append(l);
        }
        sp(c).edit().putString("say_list", keep.toString()).putBoolean("say_builtin_2", true).apply();
    }

    /** Hands the saved lists to the text preparation. */
    static void applyLists(Context c) {
        builtInSay(c);
        TextPrep.userSay = TextPrep.parseSay(sayList(c));
        TextPrep.userSkip = TextPrep.parseSkip(skipList(c));
        Bible.englishNames = englishBooks(c);
        TextPrep.bibleVoice = bibleVoice(c);
        TextPrep.appKinds = appKinds(c);
        boolean mainOnly = flag(c, "bible_main_only", true);
        if (mainOnly != BibleCast.mainOnly) BibleDirector.forgetPlans();
        BibleCast.mainOnly = mainOnly;
        TextPrep.povOn = povVoices(c);
        TextPrep.userPov = TextPrep.parseSay(povNames(c));
        TextPrep.castOn = flag(c, "cast_voices", true);
        Cast.setOverrides(sp(c).getString("cast_overrides", ""));
        TextPrep.laughOn = flag(c, "say_laughs", true);
        TextPrep.soundsOn = flag(c, "say_sounds", true);
        TextPrep.skipNotes = flag(c, "skip_notes", true);
        TextPrep.stopCards = flag(c, "stop_cards", true);
        TextPrep.sceneOn = flag(c, "scene_breaks", true);
        TextPrep.sfxOn = flag(c, "sfx", true);
        Sfx.on = TextPrep.sfxOn;
        Sfx.volume = num(c, "sfx_volume", 0.7f);
        TextPrep.feelOn = flag(c, "feel_voices", true);
        TextPrep.moodMode = sp(c).getString("mood", "auto");
        TextPrep.respellNames = flag(c, "respell_names", true);
        TextPrep.spanishNamesOn = flag(c, "bible_names_es", false);
        if (TextPrep.spanishNamesOn && TextPrep.nameSay == null) {
            try (java.io.InputStream in = c.getAssets().open("words/bible_names.txt")) {
                TextPrep.loadNames(in);
                Logs.d(c, "Bible names the Spanish way: " + TextPrep.nameSay.size() + " names");
            } catch (Exception e) {
                Logs.d(c, "the Bible names could not be read: " + e);
            }
        }
        TextPrep.respellSyon = flag(c, "respell_syon", true);
        TextPrep.learnFixes = flag(c, "learn_fixes", true);
        java.util.Set<String> gone = new java.util.HashSet<>();
        for (String k : sp(c).getString("voices_removed", "").split(",")) if (!k.trim().isEmpty()) gone.add(k.trim());
        VoiceFx.removedKinds = gone;
        TextPrep.modernSpelling = flag(c, "modern_spelling", true);
        TextPrep.sayYears = flag(c, "say_years", true);
        TextPrep.pagesEnglish = flag(c, "pages_english", true);
    }

    /** Removes a kind of voice (on true) or brings it back: a removed one is read in the plain voice. */
    static void setVoiceRemoved(Context c, String kind, boolean removed) {
        java.util.Set<String> now = new java.util.TreeSet<>(VoiceFx.removedKinds);
        String k = kind.replaceAll("_fil$", "");
        if (removed) now.add(k);
        else now.remove(k);
        sp(c).edit().putString("voices_removed", String.join(",", now)).apply();
        applyLists(c);
    }

    static void bringBackVoices(Context c) {
        sp(c).edit().remove("voices_removed").apply();
        applyLists(c);
    }

    /** A plain on/off setting by its key (the newer settings are kept this way). */
    static boolean flag(Context c, String key, boolean def) {
        return sp(c).getBoolean(key, def);
    }

    static void setFlag(Context c, String key, boolean v) {
        sp(c).edit().putBoolean(key, v).apply();
        applyLists(c);
    }

    /** The kind of text the voice reads to suit: "auto", "off" or one of Mood.KINDS. */
    static String mood(Context c) {
        return sp(c).getString("mood", "auto");
    }

    static void setMood(Context c, String v) {
        sp(c).edit().putString("mood", v).apply();
        applyLists(c);
    }

    /**
     * How the next page is reached in this app: "auto" (a sideways pager, else the app's Next button), "pager",
     * "button", "swipe" (a finger from right to left), "tap" (the right edge) or "off". The choice for the app
     * itself first, else the one for every app.
     */
    static String nextMode(Context c, String pkg) {
        String own = pkg == null ? "" : sp(c).getString("next_mode_" + pkg, "");
        return own.isEmpty() ? sp(c).getString("next_mode", "auto") : own;
    }

    /** pkg null: for every app. mode "": this app goes by the choice for every app again. */
    static void setNextMode(Context c, String pkg, String mode) {
        sp(c).edit().putString(pkg == null ? "next_mode" : "next_mode_" + pkg, mode).apply();
    }

    static String nextModeOwn(Context c, String pkg) {
        return sp(c).getString("next_mode_" + pkg, "");
    }

    static final String NEXT_WORDS = "continue to next part, continue to the next part, next chapter, next part, next page, next lesson, "
            + "next episode, continue reading, read next, next, susunod na kabanata, susunod na bahagi, susunod";

    /** The labels a "next page" button may have, separated by commas. */
    static String nextWords(Context c) {
        return sp(c).getString("next_words", NEXT_WORDS);
    }

    static void setNextWords(Context c, String v) {
        sp(c).edit().putString("next_words", v.trim().isEmpty() ? NEXT_WORDS : v).apply();
    }

    /** The app last read, for settings that are kept per app. */
    static String lastApp(Context c) {
        return sp(c).getString("last_app", "");
    }

    static void setLastApp(Context c, String pkg) {
        if (!pkg.equals(lastApp(c))) sp(c).edit().putString("last_app", pkg).apply();
    }

    static float num(Context c, String key, float def) {
        return sp(c).getFloat(key, def);
    }

    /** The user's word on a voice, by its name without "-local" / "-network": "m" a man's, "f" a woman's, "x" not for characters. */
    static java.util.Map<String, String> voiceGenders(Context c) {
        String raw = sp(c).getString("voice_genders", "");
        if (raw.equals(gendersRaw)) return genders;
        java.util.Map<String, String> m = new java.util.HashMap<>();
        for (String line : raw.split(";")) {
            int eq = line.indexOf('=');
            if (eq > 0) m.put(line.substring(0, eq), line.substring(eq + 1));
        }
        genders = m;
        gendersRaw = raw;
        return m;
    }

    private static volatile java.util.Map<String, String> genders = new java.util.HashMap<>();
    private static volatile String gendersRaw = "";

    static void setVoiceGender(Context c, String base, String g) {
        java.util.Map<String, String> m = new java.util.HashMap<>(voiceGenders(c));
        if (g == null || g.isEmpty()) m.remove(base);
        else m.put(base, g);
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : m.entrySet()) sb.append(sb.length() > 0 ? ";" : "").append(e.getKey()).append('=').append(e.getValue());
        sp(c).edit().putString("voice_genders", sb.toString()).apply();
    }

    /**
     * Whose voice Jesus speaks in, in the Bible: "own" (his own: natural, unhurried, clear), "father" (the same as God the
     * Father's) or "plain" (the phone voice with nothing changed).
     */
    static String jesusVoice(Context c) {
        String v = sp(c).getString("jesus_voice", "own");
        return v.equals("father") || v.equals("plain") ? v : "own";
    }

    static void setJesusVoice(Context c, String v) {
        sp(c).edit().putString("jesus_voice", v).apply();
    }

    /** What kind each app is, by the user's word: package → "faith" (only God, Satan and demons have voices) or "story" (every character). */
    static java.util.Map<String, String> appKinds(Context c) {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        for (String l : sp(c).getString("app_kinds", "").split("\n")) {
            int eq = l.indexOf('=');
            if (eq > 0) out.put(l.substring(0, eq).trim(), l.substring(eq + 1).trim());
        }
        return out;
    }

    static void setAppKinds(Context c, java.util.Map<String, String> kinds) {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : kinds.entrySet()) sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
        sp(c).edit().putString("app_kinds", sb.toString()).apply();
        TextPrep.appKinds = kinds;
    }

    /** Bible verses are read in a man's voice, then the usual voice goes on. */
    static boolean bibleVoice(Context c) {
        return sp(c).getBoolean("bible_voice", true);
    }

    /** A story's "Liam's POV" lines switch between a man's and a woman's voice. */
    static boolean povVoices(Context c) {
        return sp(c).getBoolean("pov_voices", true);
    }

    /** The user's own "name = male / female" lines for story characters. */
    static String povNames(Context c) {
        return sp(c).getString("pov_names", "");
    }

    static void setVoices(Context c, boolean bible, boolean pov) {
        sp(c).edit().putBoolean("bible_voice", bible).putBoolean("pov_voices", pov).apply();
        applyLists(c);
    }

    static void setPovNames(Context c, String v) {
        sp(c).edit().putString("pov_names", v).apply();
        applyLists(c);
    }

    /** Seconds of silence between paragraphs, around a heading and after a question; how strong the tones are (1 = as designed). */
    static float pauseParagraph(Context c) {
        return sp(c).getFloat("pause_paragraph", 0.2f);
    }

    static float pauseHeading(Context c) {
        return sp(c).getFloat("pause_heading", 0.45f);
    }

    static float pauseQuestion(Context c) {
        return sp(c).getFloat("pause_question", 0.35f);
    }

    static float toneStrength(Context c) {
        return sp(c).getFloat("tone_strength", 1f);
    }

    static String castOverrides(Context c) {
        return sp(c).getString("cast_overrides", "");
    }

    static void setCastOverrides(Context c, String v) {
        sp(c).edit().putString("cast_overrides", v).apply();
        Cast.setOverrides(v);
    }

    static void setFloat(Context c, String key, float v) {
        sp(c).edit().putFloat(key, v).apply();
        if (key.equals("sfx_volume")) Sfx.volume = v;
    }

    /** Book names in references said in English ("Numbers fourteen"); off: as printed ("Bilang fourteen"). */
    static boolean englishBooks(Context c) {
        return sp(c).getBoolean("english_books", true);
    }

    static void setEnglishBooks(Context c, boolean v) {
        sp(c).edit().putBoolean("english_books", v).apply();
        Bible.englishNames = v;
    }

    /**
     * Only for the emulator test on GitHub (set by the test, no switch in the app): speech is timed
     * instead of spoken, and the log also goes to logcat.
     */
    static boolean testMode(Context c) {
        return sp(c).getBoolean("test_mode", false);
    }

    /** Reading a screen again continues from where it was stopped or left, when that text is still there. */
    static boolean resume(Context c) {
        return sp(c).getBoolean("resume", true);
    }

    static void setResume(Context c, boolean v) {
        sp(c).edit().putBoolean("resume", v).apply();
    }
}
