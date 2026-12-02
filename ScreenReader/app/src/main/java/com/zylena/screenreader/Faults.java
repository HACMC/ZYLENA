package com.zylena.screenreader;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The fault list: only what went wrong, kept apart from the long log and put at the top of it when the log is shared.
 * The owner's own "That was wrong" taps (with the sentences just said, the voice, and a note if one was typed), and what
 * the reader noticed itself: a pause that could be heard, a voice effect or the phone's voice failing, a reference it
 * could not find.
 */
final class Faults {
    private static final int MAX = 40_000, KEEP = 30_000;
    private static final SimpleDateFormat TIME = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
    private static final String SEP = "\n\n";

    private Faults() {
    }

    private static File file(Context c) {
        return new File(c.getApplicationContext().getFilesDir(), "faults.txt");
    }

    /** One fault: who noticed it ("you" or "auto"), what kind, and the details (several lines are fine). */
    static synchronized void add(Context c, boolean mine, String kind, String details) {
        if (c == null) return;
        String entry = TIME.format(new Date()) + "  " + (mine ? "YOU MARKED: " : "FOUND: ") + kind
                + (details == null || details.isEmpty() ? "" : "\n" + details.trim().replaceAll("(?m)^", "    "));
        try {
            String all = read(c);
            all = all.isEmpty() ? entry : all + SEP + entry;
            if (all.length() > MAX) {
                all = all.substring(all.length() - KEEP);
                int cut = all.indexOf(SEP);
                if (cut >= 0) all = all.substring(cut + SEP.length());
            }
            write(c, all);
        } catch (Exception ignored) {
        }
        Logs.d(c, (mine ? "fault marked: " : "fault found: ") + kind);
    }

    /** A line added to the newest fault ("what: a word", "note: Schabowski sounded wrong"). */
    static synchronized void addToLast(Context c, String line) {
        if (c == null || line == null || line.trim().isEmpty()) return;
        String all = read(c);
        if (all.isEmpty()) return;
        write(c, all + "\n    " + line.trim().replace("\n", " "));
        Logs.d(c, "fault: " + line.trim());
    }

    static synchronized String read(Context c) {
        File f = file(c);
        if (!f.exists()) return "";
        try {
            byte[] b = new byte[(int) f.length()];
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                int off = 0, n;
                while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            }
            return new String(b, StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return "";
        }
    }

    static int count(Context c) {
        String all = read(c);
        return all.isEmpty() ? 0 : all.split(SEP).length;
    }

    static synchronized void clear(Context c) {
        //noinspection ResultOfMethodCallIgnored
        file(c).delete();
    }

    /** For the top of a shared log: the faults, then a line where the full log starts. "" when there are none. */
    static String section(Context c) {
        String all = read(c);
        if (all.isEmpty()) return "";
        return "=== FAULTS (" + count(c) + ", oldest first) ===\n" + all + "\n\n=== FULL LOG ===\n";
    }

    private static void write(Context c, String s) {
        try (FileOutputStream o = new FileOutputStream(file(c), false)) {
            o.write(s.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }
}
