package com.zylena.screenreader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.nio.charset.StandardCharsets;

/**
 * A Tagalog AI voice made on the phone itself, without internet while reading. A trial, off unless it is switched on (Voice settings):
 * it reads the storyteller's Tagalog only; the Bible voice, the characters, English and figures keep their voices, and when it can't read
 * a line the phone's voice does.
 *
 * The voice: "Filipino Voice, Piper TTS (medium)" by Ihor Shevchuk, CC BY-NC-SA 4.0, trained on Ridhesh Bhati's filipino-tts-10k
 * (CC BY 4.0). It is not in the app: it is downloaded once (64 MB) from Hugging Face. The engine is the one Kokoro uses.
 */
final class FilVoice {
    private FilVoice() {
    }

    /** Stands beside Kokoro's voice numbers where Speaker records a line. */
    static final int ID = 1000;
    static final String NAME = "Tagalog AI voice (test)";
    private static final String URL = "https://huggingface.co/IhorShevchuk/piper-voice-tl-filipino/resolve/f2cfe5d746916654b656a441bee21d5bb6e0886b/tl_PH-filipino-medium-model.onnx";
    private static final String SHA = "eaf95311ff5c97ee6142440913b2b397986c622abeb1d548bccd896707ffb570";
    private static final long BYTES = 63_516_051L;
    /** It speaks fast: slowed, so that its 1.0 is about the pace of the phone's voice. */
    private static final float PACE = 0.75f;
    private static final int RATE = 22050;

    private static File dir(Context c) {
        return new File(c.getFilesDir(), "filvoice");
    }

    private static File model(Context c) {
        return new File(dir(c), "voice.onnx");
    }

    static boolean installed(Context c) {
        return model(c).length() == BYTES + FilSound.about().length;
    }

    static boolean on(Context c) {
        return Prefs.flag(c, "fil_ai_on", false) && installed(c) && !broken;
    }

    /** It reads this part: Tagalog, in the storyteller's own voice. */
    static boolean reads(Context c, String lang, String who) {
        if (!TextPrep.FIL.equals(lang) || !on(c)) return false;
        String v = Cast.voice(who == null ? "" : who);
        return v == null || v.isEmpty() || who.startsWith("~");
    }

    // ------------------------------------------------------------ the engine

    private static com.k2fsa.sherpa.onnx.OfflineTts tts;
    static volatile boolean broken;
    static volatile String brokenWhy = "";
    private static final java.util.concurrent.ExecutorService WORK = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile int epoch;
    private static boolean proved; // it has started and spoken since the app was opened

    /** Kept on the disk while the voice starts and says its first line: still there next time, the app was closed by it. */
    private static void trying(Context c, boolean v) {
        c.getSharedPreferences("fil_voice", Context.MODE_PRIVATE).edit().putBoolean("trying", v).commit();
    }

    private static com.k2fsa.sherpa.onnx.OfflineTts engine(Context c) {
        if (tts != null || broken) return tts;
        if (c.getSharedPreferences("fil_voice", Context.MODE_PRIVATE).getBoolean("trying", false)) {
            trying(c, false);
            Prefs.setFlag(c, "fil_ai_on", false);
            broken = true;
            brokenWhy = "the app closed while it was starting";
            Logs.d(c, "Tagalog AI voice: switched off, " + brokenWhy);
            return null;
        }
        trying(c, true);
        try {
            Stress.load(c);
            File tokens = new File(dir(c), "tokens.txt");
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(tokens)) {
                o.write(FilSound.tokens().getBytes(StandardCharsets.UTF_8));
            }
            com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig v = new com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig();
            v.setModel(model(c).getPath());
            v.setTokens(tokens.getPath());
            v.setNoiseScale(0.667f); // (as the voice was made)
            v.setNoiseScaleW(0.8f);
            com.k2fsa.sherpa.onnx.OfflineTtsModelConfig m = new com.k2fsa.sherpa.onnx.OfflineTtsModelConfig();
            m.setVits(v);
            m.setNumThreads(Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2)));
            m.setProvider("cpu");
            com.k2fsa.sherpa.onnx.OfflineTtsConfig cfg = new com.k2fsa.sherpa.onnx.OfflineTtsConfig();
            cfg.setModel(m);
            cfg.setSilenceScale(1f); // (its pauses at commas as they are, not shortened)
            long t0 = System.currentTimeMillis();
            tts = new com.k2fsa.sherpa.onnx.OfflineTts(null, cfg);
            Logs.d(c, "Tagalog AI voice: ready in " + (System.currentTimeMillis() - t0) + " ms");
        } catch (Throwable e) {
            trying(c, false);
            broken = true;
            brokenWhy = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            Logs.d(c, "Tagalog AI voice: could not start (" + brokenWhy + "), the usual voice reads");
        }
        return tts;
    }

    static void cancelAll() {
        epoch++;
    }

    static void warmUp(Context c) {
        if (!on(c)) return;
        final Context app = c.getApplicationContext();
        WORK.execute(() -> {
            if (engine(app) != null && !proved) say(app, "Opo.", 1f, epoch); // its first word, not heard: from here on it is known to work
        });
    }

    /** The text in short phrases, joined with a pause between them; empty when reading stopped meanwhile. */
    private static float[] say(Context c, String text, float speed, int asked) {
        java.util.List<String> phrases = FilSound.phrases(text);
        java.util.List<float[]> made = new java.util.ArrayList<>();
        int total = 0;
        float sp = Math.max(0.5f, Math.min(2f, speed));
        for (int i = 0; i < phrases.size(); i++) {
            if (asked != epoch) return new float[0];
            float[] s = tts.generate(phrases.get(i), 0, sp * PACE).getSamples();
            if (!proved) {
                proved = true;
                trying(c, false);
            }
            made.add(s);
            total += s.length;
            if (i == phrases.size() - 1) continue;
            float[] rest = new float[(int) (RATE * FilSound.restAfter(phrases.get(i)) / sp)];
            made.add(rest);
            total += rest.length;
        }
        float[] all = new float[total];
        int at = 0;
        for (float[] s : made) {
            System.arraycopy(s, 0, all, at, s.length);
            at += s.length;
        }
        return all;
    }

    /** Records the text to a WAV file on its own thread, one line after another; done is called on the main thread. */
    static void record(Context c, String text, float speed, File out, Kokoro.Done done) {
        final Context app = c.getApplicationContext();
        final int asked = epoch;
        WORK.execute(() -> {
            String why = "";
            final int sr = RATE;
            if (asked != epoch) {
                why = "no longer wanted";
            } else try {
                if (engine(app) == null) {
                    why = "the Tagalog AI voice could not start";
                } else {
                    long t0 = System.currentTimeMillis();
                    float[] s = say(app, text, speed, asked);
                    if (s.length < sr / 10) {
                        why = "the Tagalog AI voice made no sound";
                    } else {
                        float peak = 0.01f;
                        for (float x : s) peak = Math.max(peak, Math.abs(x));
                        if (peak > 0.95f) for (int i = 0; i < s.length; i++) s[i] *= 0.95f / peak; // (never cut)
                        Kokoro.writeWav(out, s, sr);
                        long took = System.currentTimeMillis() - t0, len = s.length * 1000L / sr;
                        if (took > len) Logs.d(app, "Tagalog AI voice: slower than reading (" + took + " ms for " + len + " ms of speech)");
                    }
                }
            } catch (Throwable e) {
                trying(app, false);
                why = "the Tagalog AI voice failed: " + e.getClass().getSimpleName();
            }
            final String fWhy = why;
            MAIN.post(() -> done.done(fWhy.isEmpty(), fWhy, sr));
        });
    }

    // ------------------------------------------------------------ the download

    private static volatile boolean downloading;

    static boolean downloading() {
        return downloading;
    }

    /** Downloads the voice and checks that it is exactly the one expected. It is not switched on by this. */
    static void download(Context c, Kokoro.Progress p) {
        if (downloading) return;
        downloading = true;
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            File tmp = new File(dir(app), "voice.part");
            String why = "";
            try {
                dir(app).mkdirs();
                java.net.HttpURLConnection con = (java.net.HttpURLConnection) new java.net.URL(URL).openConnection();
                con.setConnectTimeout(20000);
                con.setReadTimeout(60000);
                java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-256");
                try (java.io.InputStream in = con.getInputStream(); java.io.OutputStream o = new java.io.FileOutputStream(tmp)) {
                    byte[] buf = new byte[1 << 16];
                    long got = 0, shown = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        o.write(buf, 0, n);
                        sha.update(buf, 0, n);
                        got += n;
                        if (got > BYTES) break;
                        if (got - shown > 1_000_000L) {
                            shown = got;
                            final long mb = got / 1_000_000L;
                            MAIN.post(() -> p.step("Downloading the voice\u2026 " + mb + " of 64 MB", mb / 64f, false, false));
                        }
                    }
                    o.write(FilSound.about());
                }
                StringBuilder hex = new StringBuilder();
                for (byte b : sha.digest()) hex.append(String.format(java.util.Locale.ROOT, "%02x", b));
                if (!SHA.contentEquals(hex)) throw new java.io.IOException("the download was not complete");
                if (!tmp.renameTo(model(app))) throw new java.io.IOException("it could not be saved");
                broken = false;
            } catch (Throwable e) {
                why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            } finally {
                tmp.delete();
                downloading = false;
            }
            final String fWhy = why;
            Logs.d(app, fWhy.isEmpty() ? "Tagalog AI voice: downloaded" : "Tagalog AI voice: download failed (" + fWhy + ")");
            MAIN.post(() -> p.step(fWhy.isEmpty() ? "Tagalog AI voice ready" : "Download failed: " + fWhy, 1f, true, fWhy.isEmpty()));
        }, "fil-voice-download").start();
    }

    static void remove(Context c) {
        Prefs.setFlag(c, "fil_ai_on", false);
        final Context app = c.getApplicationContext();
        cancelAll();
        WORK.execute(() -> {
            if (tts != null) try {
                tts.release();
            } catch (Throwable ignored) {
            }
            tts = null;
            File[] f = dir(app).listFiles();
            if (f != null) for (File x : f) x.delete();
        });
    }

    /** After it could not start: the user may try again. */
    static void again() {
        broken = false;
    }
}
