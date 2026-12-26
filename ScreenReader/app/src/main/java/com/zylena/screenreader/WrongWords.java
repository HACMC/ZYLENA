package com.zylena.screenreader;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * What was marked with "Sounds wrong", kept until it is fixed ("Words to fix"): the sentence as it is before any respelling, so a
 * fix made from it matches the word on the page. Apart from the fault list, which goes with the log and is cleared with it.
 */
final class WrongWords {
    private static final int MAX = 200;

    private WrongWords() {
    }

    static final class Item {
        long at;
        String app = "", text = "", lang = "";
        /** "m": the Bible voice read it; "" the usual voice. */
        String who = "";
    }

    private static File file(Context c) {
        return new File(c.getApplicationContext().getFilesDir(), "wrong_words.json");
    }

    /** Newest first. */
    static synchronized List<Item> all(Context c) {
        List<Item> out = new ArrayList<>();
        File f = file(c);
        if (!f.exists()) return out;
        try {
            JSONArray a = new JSONArray(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Item it = new Item();
                it.at = o.getLong("at");
                it.app = o.optString("app");
                it.text = o.optString("text");
                it.lang = o.optString("lang");
                it.who = o.optString("who");
                out.add(it);
            }
        } catch (Exception e) {
            Logs.d(c, "the words to fix could not be read: " + e);
        }
        return out;
    }

    static synchronized void add(Context c, String app, String text, String lang, String who) {
        if (text == null || text.trim().isEmpty()) return;
        List<Item> l = all(c);
        for (Item x : l) if (x.text.equals(text.trim())) return; // marked twice
        Item it = new Item();
        it.at = System.currentTimeMillis();
        while (at(l, it.at) != null) it.at++; // (its time is also its name)
        it.app = app == null ? "" : app;
        it.text = text.trim();
        it.lang = lang == null ? "" : lang;
        it.who = who == null ? "" : who;
        l.add(0, it);
        while (l.size() > MAX) l.remove(l.size() - 1);
        save(c, l);
    }

    private static Item at(List<Item> l, long at) {
        for (Item x : l) if (x.at == at) return x;
        return null;
    }

    static synchronized void remove(Context c, long at) {
        List<Item> l = all(c);
        Item x = at(l, at);
        if (x == null) return;
        l.remove(x);
        save(c, l);
    }

    static int count(Context c) {
        return all(c).size();
    }

    private static void save(Context c, List<Item> l) {
        try {
            JSONArray a = new JSONArray();
            for (Item x : l) a.put(new JSONObject().put("at", x.at).put("app", x.app).put("text", x.text).put("lang", x.lang).put("who", x.who));
            // Written beside it first, so a phone switched off half way never leaves half a list.
            File f = file(c), t = new File(f.getPath() + ".new");
            Files.write(t.toPath(), a.toString().getBytes(StandardCharsets.UTF_8));
            if (!t.renameTo(f)) Logs.d(c, "the words to fix could not be saved");
        } catch (Exception e) {
            Logs.d(c, "the words to fix could not be saved: " + e);
        }
    }
}
