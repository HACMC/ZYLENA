package com.zylena.screenreader;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Joins the pieces of a saved reading into one audio file the user can keep or share. */
final class Audio {
    private Audio() {
    }

    private static final class Pcm {
        int rate, channels;
        short[] samples; // mono 16-bit
    }

    /**
     * Joins the saved reading's pieces, in order, into one file in Downloads/ZYLENA; returns where it went, e.g.
     * "Download/ZYLENA/ZYLENA-20261205-2130.m4a". An .m4a (AAC) file, about a seventh of the size of a .wav; a .wav when the phone
     * cannot make one. One piece at a time is held in memory: the sound goes to a file as it is joined (a long chapter, all of it in
     * memory, ran the phone out of memory and closed ZYLENA).
     */
    static String save(Context c, File dir, java.util.List<Speaker.Slot> slots) throws Exception {
        int rate = 0;
        for (Speaker.Slot s : slots) { // the phone voice's own rate, which most of it is in
            if (s.wav != null && s.wav.exists() && s.wav.length() >= 44) {
                Pcm p = read(s.wav);
                if (p != null) {
                    rate = p.rate;
                    break;
                }
            }
        }
        if (rate == 0) for (Speaker.Slot s : slots) if (s.pcm != null && s.sr > 0) {
            rate = s.sr;
            break;
        }
        if (rate == 0) throw new Exception("the voice made no sound");
        long bytes = 0;
        File joined = new File(dir, "joined.pcm");
        try {
            try (OutputStream all = new java.io.BufferedOutputStream(new FileOutputStream(joined), 1 << 16)) {
                for (Speaker.Slot s : slots) {
                    short[] pcm = null;
                    int sr = rate;
                    if (s.wav != null) {
                        if (s.wav.exists() && s.wav.length() >= 44) {
                            Pcm p = read(s.wav);
                            if (p != null) {
                                pcm = p.samples;
                                sr = p.rate;
                            }
                        }
                        s.wav.delete();
                    } else if (s.pcm != null) {
                        pcm = s.pcm;
                        sr = s.sr;
                    }
                    if (pcm != null && pcm.length > 0) {
                        if (sr != rate) pcm = resample(pcm, sr, rate);
                        if (s.gain < 0.999f) for (int i = 0; i < pcm.length; i++) pcm[i] = (short) (pcm[i] * s.gain);
                        bytes += write(all, pcm);
                    }
                    if (s.silence > 0) bytes += write(all, new short[(int) (s.silence * rate / 1000)]);
                }
            }
            if (bytes == 0) throw new Exception("the voice made no sound");
            String stamp = "ZYLENA-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
            File m4a = new File(dir, "joined.m4a");
            try {
                aac(joined, rate, m4a);
                try {
                    return keep(c, stamp + ".m4a", "audio/mp4", m4a, null);
                } finally {
                    m4a.delete();
                }
            } catch (Exception e) {
                m4a.delete();
                Logs.d(c, "saving audio: no .m4a (" + e + "), saving a .wav");
            }
            // A WAV file holds at most 4 GB; hours of speech are far below that.
            if (bytes > Integer.MAX_VALUE - 64) throw new Exception("the reading is too long for one audio file");
            return keep(c, stamp + ".wav", "audio/wav", joined, header((int) bytes, rate));
        } finally {
            joined.delete();
        }
    }

    /**
     * The phone test: 20 seconds of a tone, at the two rates the phone's voices make (24000 and 48000), into .m4a files; "ok" when
     * the encoder kept all of it, else why not.
     */
    static String selfTest(Context c) {
        StringBuilder out = new StringBuilder();
        for (int rate : new int[]{24000, 48000}) {
            File dir = c.getCacheDir(), pcm = new File(dir, "aac-test.pcm"), m4a = new File(dir, "aac-test.m4a");
            try {
                short[] tone = new short[rate * 20];
                for (int i = 0; i < tone.length; i++) {
                    double t = (double) i / rate;
                    tone[i] = (short) (9000 * Math.sin(2 * Math.PI * 220 * t) * (0.6 + 0.4 * Math.sin(2 * Math.PI * 3 * t)));
                }
                try (OutputStream o = new FileOutputStream(pcm)) {
                    write(o, tone);
                }
                long t0 = System.currentTimeMillis();
                aac(pcm, rate, m4a);
                android.media.MediaExtractor ex = new android.media.MediaExtractor();
                ex.setDataSource(m4a.getPath());
                ex.selectTrack(0);
                long last = 0;
                while (ex.getSampleTime() >= 0) {
                    last = ex.getSampleTime();
                    ex.advance();
                }
                ex.release();
                float secs = last / 1e6f;
                boolean whole = secs > 19.5f;
                out.append(out.length() > 0 ? "; " : "").append(whole ? "ok" : "FAIL").append(String.format(Locale.US,
                        " at %d Hz (%.1f s of 20 in the file, %d ms)", rate, secs, System.currentTimeMillis() - t0));
            } catch (Throwable e) {
                out.append(out.length() > 0 ? "; " : "").append("FAIL at ").append(rate).append(" Hz: ").append(e);
            } finally {
                pcm.delete();
                m4a.delete();
            }
        }
        return out.toString();
    }

    /** Puts the file in Downloads/ZYLENA (in ZYLENA's Music folder before Android 10); head goes first when given. */
    private static String keep(Context c, String name, String mime, File body, byte[] head) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ZYLENA");
            Uri uri = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) throw new Exception("Downloads isn't available");
            try (OutputStream o = c.getContentResolver().openOutputStream(uri)) {
                if (o == null) throw new Exception("Downloads isn't available");
                if (head != null) o.write(head);
                copy(body, o);
            }
            return "Download/ZYLENA/" + name;
        }
        File out = new File(c.getExternalFilesDir(Environment.DIRECTORY_MUSIC), name);
        try (OutputStream o = new FileOutputStream(out)) {
            if (head != null) o.write(head);
            copy(body, o);
        }
        return out.getAbsolutePath();
    }

    /**
     * Mono 16-bit sound (little-endian, as Android holds it) into an .m4a file, AAC at 64 kbit/s, with the phone's encoder. It is
     * given one AAC frame (1024 samples) at a time and everything it has made is taken each time round: given 8192 samples at once,
     * a phone's encoder kept only the first part of each and the file came out chopped, a quarter as long. If it still loses sound,
     * this fails and a .wav is saved instead.
     */
    private static void aac(File pcm, int rate, File out) throws Exception {
        android.media.MediaFormat fmt = android.media.MediaFormat.createAudioFormat(android.media.MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1);
        fmt.setInteger(android.media.MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        fmt.setInteger(android.media.MediaFormat.KEY_BIT_RATE, 64000);
        android.media.MediaCodec enc = android.media.MediaCodec.createEncoderByType(android.media.MediaFormat.MIMETYPE_AUDIO_AAC);
        android.media.MediaMuxer mux = null;
        boolean muxing = false;
        long frames = 0, made = 0;
        try (InputStream in = new java.io.BufferedInputStream(new FileInputStream(pcm), 1 << 16)) {
            enc.configure(fmt, null, null, android.media.MediaCodec.CONFIGURE_FLAG_ENCODE);
            enc.start();
            mux = new android.media.MediaMuxer(out.getPath(), android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            android.media.MediaCodec.BufferInfo info = new android.media.MediaCodec.BufferInfo();
            byte[] buf = new byte[2048]; // one AAC frame
            int track = -1;
            boolean inDone = false, outDone = false;
            long idle = 0;
            while (!outDone) {
                if (!inDone) {
                    int ix = enc.dequeueInputBuffer(5_000);
                    if (ix >= 0) {
                        ByteBuffer ib = enc.getInputBuffer(ix);
                        ib.clear();
                        int want = Math.min(ib.remaining(), buf.length) & ~1, n = 0, r;
                        while (n < want && (r = in.read(buf, n, want - n)) > 0) n += r;
                        n &= ~1;
                        long pts = frames * 1_000_000L / rate;
                        if (n <= 0) {
                            enc.queueInputBuffer(ix, 0, 0, pts, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            ib.put(buf, 0, n);
                            enc.queueInputBuffer(ix, 0, n, pts, 0);
                            frames += n / 2;
                        }
                    }
                }
                // Everything the encoder has ready is taken now (one at a time, it fell behind and held up the input).
                while (true) {
                    int ox = enc.dequeueOutputBuffer(info, inDone ? 10_000 : 0);
                    if (ox == android.media.MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (inDone && ++idle > 300) throw new Exception("the encoder stopped answering");
                        break;
                    }
                    idle = 0;
                    if (ox == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mux.addTrack(enc.getOutputFormat());
                        mux.start();
                        muxing = true;
                    } else if (ox >= 0) {
                        ByteBuffer ob = enc.getOutputBuffer(ox);
                        if ((info.flags & android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                        if (info.size > 0 && muxing && ob != null) {
                            ob.position(info.offset);
                            ob.limit(info.offset + info.size);
                            mux.writeSampleData(track, ob, info);
                            made++;
                        }
                        enc.releaseOutputBuffer(ox, false);
                        if ((info.flags & android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outDone = true;
                            break;
                        }
                    }
                }
            }
            if (!muxing) throw new Exception("the encoder gave no sound");
            // Each AAC frame is 1024 samples: far fewer than were given means sound was lost.
            if (made * 1024 < frames * 97 / 100) throw new Exception("the encoder lost sound (" + made * 1024 + " of " + frames + " samples)");
        } finally {
            try {
                enc.stop();
            } catch (Exception ignored) {
            }
            enc.release();
            if (mux != null) {
                try {
                    if (muxing) mux.stop();
                } catch (Exception ignored) {
                }
                mux.release();
            }
        }
    }

    private static void copy(File from, OutputStream to) throws Exception {
        byte[] buf = new byte[1 << 16];
        try (InputStream in = new FileInputStream(from)) {
            int n;
            while ((n = in.read(buf)) > 0) to.write(buf, 0, n);
        }
    }

    /** Writes the samples as 16-bit little-endian; returns how many bytes that was. */
    private static int write(OutputStream out, short[] s) throws Exception {
        ByteBuffer b = ByteBuffer.allocate(s.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (short x : s) b.putShort(x);
        out.write(b.array(), 0, b.capacity());
        return b.capacity();
    }

    /** Reads a 16-bit PCM WAV into mono samples; null if it's some other format. */
    private static Pcm read(File f) throws Exception {
        byte[] data;
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            data = o.toByteArray();
        }
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (data.length < 12 || !new String(data, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")) return null;
        Pcm p = new Pcm();
        int bits = 16, pos = 12;
        while (pos + 8 <= data.length) {
            String id = new String(data, pos, 4, StandardCharsets.US_ASCII);
            int len = b.getInt(pos + 4);
            int body = pos + 8;
            if (id.equals("fmt ")) {
                p.channels = b.getShort(body + 2);
                p.rate = b.getInt(body + 4);
                bits = b.getShort(body + 14);
            } else if (id.equals("data")) {
                if (bits != 16 || p.rate <= 0) return null;
                int end = (len <= 0 || body + len > data.length) ? data.length : body + len; // streams may leave the size at 0
                int ch = Math.max(1, p.channels);
                int frames = (end - body) / (2 * ch);
                p.samples = new short[frames];
                for (int i = 0; i < frames; i++) {
                    int sum = 0;
                    for (int k = 0; k < ch; k++) sum += b.getShort(body + (i * ch + k) * 2);
                    p.samples[i] = (short) (sum / ch);
                }
                return p;
            }
            pos = body + Math.max(0, len) + (len & 1);
        }
        return null;
    }

    private static short[] resample(short[] in, int from, int to) {
        int n = (int) ((long) in.length * to / from);
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double x = (double) i * from / to;
            int a = (int) x;
            int bIdx = Math.min(a + 1, in.length - 1);
            double t = x - a;
            out[i] = (short) Math.round(in[Math.min(a, in.length - 1)] * (1 - t) + in[bIdx] * t);
        }
        return out;
    }

    private static byte[] header(int pcmBytes, int rate) {
        ByteBuffer b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + pcmBytes).put("WAVE".getBytes(StandardCharsets.US_ASCII));
        b.put("fmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1)
                .putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        b.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(pcmBytes);
        return b.array();
    }
}
