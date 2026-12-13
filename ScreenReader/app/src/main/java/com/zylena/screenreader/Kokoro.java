package com.zylena.screenreader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;

/**
 * Kokoro: natural English voices made on the phone itself (no internet while reading, no drop to the phone's voice). Its
 * voices (about 100 MB) are downloaded once from Settings; until then, and for Tagalog, the usual voices read.
 * Each English line is recorded by Kokoro ahead of its turn and played by ZYLENA, the way an online voice's lines are.
 */
final class Kokoro {
    private Kokoro() {
    }

    static final String PACK = "kokoro-int8-en-v0_19";
    static final String URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/" + PACK + ".tar.bz2";
    static final long PACK_BYTES = 103_248_205L;

    /** The voices in the pack, in its own order (the number is Kokoro's speaker id). */
    static final String[] NAMES = {"af", "af_bella", "af_nicole", "af_sarah", "af_sky", "am_adam", "am_michael",
            "bf_emma", "bf_isabella", "bm_george", "bm_lewis"};
    static final String[] LABELS = {"Ava (American woman, warm)", "Bella (American woman)", "Nicole (American woman, soft)",
            "Sarah (American woman)", "Sky (American woman, light)", "Adam (American man)", "Michael (American man, deep)",
            "Emma (British woman)", "Isabella (British woman)", "George (British man)", "Lewis (British man, very deep)"};
    /** Characters: women's and men's voices, the clearest first. */
    private static final int[] WOMEN = {3, 7, 8, 0, 4, 2}, MEN = {5, 9, 6};
    static final int BELLA = 1, ADAM = 5, MICHAEL = 6, EMMA = 7, GEORGE = 9, LEWIS = 10;

    static File dir(Context c) {
        return new File(c.getFilesDir(), "kokoro/" + PACK);
    }

    /** The voices have been downloaded. */
    static boolean installed(Context c) {
        File d = dir(c);
        return new File(d, "model.int8.onnx").length() > 50_000_000L && new File(d, "voices.bin").isFile()
                && new File(d, "tokens.txt").isFile() && new File(d, "espeak-ng-data/phontab").isFile();
    }

    /** Kokoro reads English: switched on, downloaded, and its engine runs on this phone. */
    static boolean on(Context c) {
        return Prefs.flag(c, "kokoro_on", false) && installed(c) && !broken;
    }

    /** The storyteller's Kokoro voice (Settings). */
    static int teller(Context c) {
        int v = Math.round(Prefs.num(c, "kokoro_teller", BELLA));
        return v >= 0 && v < NAMES.length ? v : BELLA;
    }

    /**
     * The Kokoro voice for this line, or -1 when Kokoro doesn't read it (another language, not switched on). who: the part's
     * voice code ("" the storyteller, "m" the Bible voice, "cd0" God, "cm1" a man, "cf0" a woman…).
     */
    static int speakerFor(Context c, String lang, String who) {
        if (!TextPrep.EN.equals(lang) || !on(c)) return -1;
        String v = Cast.voice(who == null ? "" : who);
        if (who != null && (who.contains("^villain") || who.contains("^demon"))) return LEWIS;
        if (v == null || v.isEmpty() || (who != null && who.startsWith("~"))) return teller(c);
        if (v.equals("m")) return GEORGE; // the Bible voice: a man's
        if (v.equals(Cast.DIVINE_CODE)) return MICHAEL;
        if (v.equals(Cast.JESUS_CODE)) return ADAM;
        if (v.equals(Cast.SPIRIT_CODE)) return EMMA;
        if (!Cast.isCode(v)) return teller(c);
        int slot = Cast.slotOf(v), mine = teller(c);
        int[] set = Cast.genderOf(v) == 'f' ? WOMEN : MEN;
        // Each character keeps one voice; the storyteller's own is left for the storyteller.
        int pick = set[Math.floorMod(slot, set.length)];
        if (pick == mine) pick = set[Math.floorMod(slot + 1, set.length)];
        return pick;
    }

    // ------------------------------------------------------------ the engine

    private static com.k2fsa.sherpa.onnx.OfflineTts tts;
    /** The engine would not start on this phone (no engine for its chip, a damaged download): the usual voices read. */
    static volatile boolean broken;
    static volatile String brokenWhy = "";
    private static final java.util.concurrent.ExecutorService WORK = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    interface Done {
        void done(boolean ok, String why, int sampleRate);
    }

    /** Started once, on the recording thread (it takes a few seconds). */
    private static com.k2fsa.sherpa.onnx.OfflineTts engine(Context c) {
        if (tts != null || broken) return tts;
        try {
            String d = dir(c).getPath();
            com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig k = new com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig();
            k.setModel(d + "/model.int8.onnx");
            k.setVoices(d + "/voices.bin");
            k.setTokens(d + "/tokens.txt");
            k.setDataDir(d + "/espeak-ng-data");
            com.k2fsa.sherpa.onnx.OfflineTtsModelConfig m = new com.k2fsa.sherpa.onnx.OfflineTtsModelConfig();
            m.setKokoro(k);
            m.setNumThreads(Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));
            m.setProvider("cpu");
            com.k2fsa.sherpa.onnx.OfflineTtsConfig cfg = new com.k2fsa.sherpa.onnx.OfflineTtsConfig();
            cfg.setModel(m);
            long t0 = System.currentTimeMillis();
            tts = new com.k2fsa.sherpa.onnx.OfflineTts(null, cfg);
            Logs.d(c, "Kokoro: ready in " + (System.currentTimeMillis() - t0) + " ms, " + tts.numSpeakers() + " voices");
        } catch (Throwable e) { // (UnsatisfiedLinkError: no engine for this phone's chip)
            broken = true;
            brokenWhy = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            Logs.d(c, "Kokoro: could not start (" + brokenWhy + "), the usual English voice reads");
            Faults.add(c, false, "the Kokoro voice could not start", brokenWhy);
        }
        return tts;
    }

    private static volatile int epoch;

    /** Reading stopped: lines still waiting to be recorded are dropped. */
    static void cancelAll() {
        epoch++;
    }

    /** Starts the engine now, so the first line doesn't wait for it. */
    static void warmUp(Context c) {
        if (!on(c)) return;
        final Context app = c.getApplicationContext();
        WORK.execute(() -> engine(app));
    }

    /**
     * Records the text in this voice to a WAV file (16-bit mono), on Kokoro's own thread, one line after another in the order
     * asked. done is called on the main thread.
     */
    static void record(Context c, String text, int speaker, float speed, File out, Done done) {
        final Context app = c.getApplicationContext();
        final int asked = epoch;
        WORK.execute(() -> {
            boolean ok = false;
            String why = "";
            int sr = 0;
            try {
                if (asked != epoch) { // reading stopped or moved on since: not made (the new lines are not kept waiting behind it)
                    MAIN.post(() -> done.done(false, "no longer wanted", 0));
                    return;
                }
                com.k2fsa.sherpa.onnx.OfflineTts t = engine(app);
                if (t == null) {
                    why = "Kokoro could not start";
                } else {
                    long t0 = System.currentTimeMillis();
                    com.k2fsa.sherpa.onnx.GeneratedAudio a = t.generate(speakable(text), speaker, Math.max(0.5f, Math.min(2f, speed)));
                    float[] s = a.getSamples();
                    sr = a.getSampleRate();
                    if (s == null || s.length < sr / 10) {
                        why = "Kokoro made no sound";
                    } else {
                        writeWav(out, s, sr);
                        ok = true;
                        long took = System.currentTimeMillis() - t0;
                        if (took > s.length * 1000L / sr) {
                            Logs.d(app, "Kokoro: slower than reading (" + took + " ms for " + (s.length * 1000L / sr) + " ms of speech)");
                        }
                    }
                }
            } catch (Throwable e) {
                why = "Kokoro failed: " + e.getClass().getSimpleName();
            }
            final boolean fOk = ok;
            final String fWhy = why;
            final int fSr = sr;
            MAIN.post(() -> done.done(fOk, fWhy, fSr));
        });
    }

    /** Kokoro says curly quotes and dashes oddly or not at all: plain ones. */
    static String speakable(String t) {
        return t.replace('“', '"').replace('”', '"').replace('‘', '\'').replace('’', '\'')
                .replace("—", ", ").replace("–", "-").replace("…", "...").trim();
    }

    static void writeWav(File f, float[] s, int sr) throws java.io.IOException {
        byte[] b = new byte[44 + s.length * 2];
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        bb.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(36 + s.length * 2).put(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '})
                .putInt(16).putShort((short) 1).putShort((short) 1).putInt(sr).putInt(sr * 2).putShort((short) 2).putShort((short) 16)
                .put(new byte[]{'d', 'a', 't', 'a'}).putInt(s.length * 2);
        for (float x : s) bb.putShort((short) Math.max(-32768, Math.min(32767, Math.round(x * 32767f))));
        try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) {
            o.write(b);
        }
    }

    // ------------------------------------------------------------ the download

    interface Progress {
        /** On the main thread: what is happening, how far (0..1, or -1), and whether it is over (ok or not). */
        void step(String what, float part, boolean over, boolean ok);
    }

    private static volatile boolean downloading;

    static boolean downloading() {
        return downloading;
    }

    /** Downloads the voices (about 100 MB) and unpacks them; on Wi-Fi is best. */
    static void download(Context c, Progress p) {
        if (downloading) return;
        downloading = true;
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            File tmp = new File(app.getCacheDir(), PACK + ".tar.bz2");
            File root = new File(app.getFilesDir(), "kokoro");
            boolean ok = false;
            String why = "";
            try {
                java.net.HttpURLConnection con = (java.net.HttpURLConnection) new java.net.URL(URL).openConnection();
                con.setInstanceFollowRedirects(true);
                con.setConnectTimeout(20000);
                con.setReadTimeout(60000);
                long total = con.getContentLengthLong() > 0 ? con.getContentLengthLong() : PACK_BYTES;
                try (java.io.InputStream in = new java.io.BufferedInputStream(con.getInputStream());
                     java.io.OutputStream o = new java.io.FileOutputStream(tmp)) {
                    byte[] buf = new byte[1 << 16];
                    long got = 0, shown = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        o.write(buf, 0, n);
                        got += n;
                        if (got - shown > 1_000_000L) {
                            shown = got;
                            final float part = Math.min(1f, got / (float) total);
                            final long mb = got / 1_000_000L;
                            MAIN.post(() -> p.step("Downloading the Kokoro voices… " + mb + " of " + (total / 1_000_000L) + " MB", part, false, false));
                        }
                    }
                }
                if (tmp.length() < total * 9 / 10) throw new java.io.IOException("the download stopped early");
                MAIN.post(() -> p.step("Unpacking the voices…", -1, false, false));
                deleteAll(new File(root, PACK));
                root.mkdirs();
                String base = root.getCanonicalPath() + File.separator;
                try (org.apache.commons.compress.archivers.tar.TarArchiveInputStream tar = new org.apache.commons.compress.archivers.tar.TarArchiveInputStream(
                        new org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(tmp), 1 << 16)))) {
                    org.apache.commons.compress.archivers.tar.TarArchiveEntry e;
                    byte[] buf = new byte[1 << 16];
                    while ((e = tar.getNextTarEntry()) != null) {
                        File f = new File(root, e.getName());
                        if (!f.getCanonicalPath().startsWith(base)) continue; // (nothing outside the voices' folder)
                        if (e.isDirectory()) {
                            f.mkdirs();
                            continue;
                        }
                        if (!e.isFile()) continue;
                        f.getParentFile().mkdirs();
                        try (java.io.OutputStream o = new java.io.FileOutputStream(f)) {
                            int n;
                            while ((n = tar.read(buf)) > 0) o.write(buf, 0, n);
                        }
                    }
                }
                ok = installed(app);
                if (!ok) why = "the download was not complete";
            } catch (Throwable e) {
                why = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            } finally {
                tmp.delete();
                downloading = false;
            }
            if (ok) {
                broken = false;
                Prefs.setFlag(app, "kokoro_on", true);
                Logs.d(app, "Kokoro: voices downloaded");
            } else {
                Logs.d(app, "Kokoro: download failed (" + why + ")");
            }
            final boolean fOk = ok;
            final String fWhy = why;
            MAIN.post(() -> p.step(fOk ? "Kokoro voices ready" : "Download failed: " + fWhy, fOk ? 1f : -1, true, fOk));
        }, "kokoro-download").start();
    }

    /** Removes the downloaded voices (frees about 150 MB). */
    static void remove(Context c) {
        Prefs.setFlag(c, "kokoro_on", false);
        WORK.execute(() -> {
            if (tts != null) {
                try {
                    tts.release();
                } catch (Throwable ignored) {
                }
                tts = null;
            }
            deleteAll(dir(c));
        });
    }

    private static void deleteAll(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteAll(k);
        f.delete();
    }
}
