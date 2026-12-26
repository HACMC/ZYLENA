package com.zylena.screenreader;

import android.accessibilityservice.AccessibilityService;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "Show translation": every block of text on the screen is covered, in its own place, by its translation, so the page
 * reads (and can be screenshotted) in the other language. The boxes follow the page as it scrolls, and the app below
 * still takes every tap and swipe. Turning it off takes the boxes away; the spoken translation (Translate) is a choice
 * of its own and stays as it is.
 */
final class TranslateOverlay {
    private final AccessibilityService svc;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final TextPaint paint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private FrameLayout layer;
    /** The app it was turned on in: other apps (the home screen, say) are not covered. */
    private String app = "";
    /** Each box by its text (and which one of that text on the screen, for a line seen twice). */
    private final Map<String, FrameLayout> boxes = new HashMap<>();
    private final Set<String> asked = new HashSet<>(), failed = new HashSet<>();
    private final Map<String, String> done = lru(400);
    /** A block's letter size on the page, measured while it was all on screen (a block half scrolled away looks smaller). */
    private final Map<String, Float> whole = lru(400);
    private final Map<String, Float> measured = lru(600);
    private boolean pending;
    private long cost;
    private int shown;

    TranslateOverlay(AccessibilityService svc, WindowManager wm) {
        this.svc = svc;
        this.wm = wm;
    }

    private static <V> Map<String, V> lru(int most) {
        return new LinkedHashMap<String, V>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> e) {
                return size() > most;
            }
        };
    }

    boolean isOn() {
        return layer != null;
    }

    /** On or off. True when it is on now. */
    boolean toggle() {
        paused = false;
        if (layer != null) {
            hide();
            return false;
        }
        return show();
    }

    private boolean show() {
        AccessibilityNodeInfo root = svc.getRootInActiveWindow();
        if (root == null) return false;
        CharSequence p = root.getPackageName();
        app = p == null ? "" : p.toString();
        root.recycle();
        FrameLayout f = new FrameLayout(svc);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        try {
            wm.addView(f, lp);
        } catch (Exception e) {
            Logs.d(svc, "show translation: could not cover the screen: " + e.getMessage());
            return false;
        }
        layer = f;
        shown = 0;
        Logs.d(svc, "show translation: on, in " + app);
        f.post(this::refresh); // once it is laid out, so its place on the screen is known
        return true;
    }

    /** Off for now (the page is being scanned: the boxes would hide the page from the scan); resume() puts it back. */
    void pause() {
        pause("the page is scanned");
    }

    /** Off for now, while something else is done (why: for the log); resume() puts it back. */
    void pause(String why) {
        if (layer == null) return;
        off();
        paused = true;
        Logs.d(svc, "show translation: paused while " + why);
    }

    /** Back on after pause(), if the same app is still in front. True when it came back. */
    boolean resume() {
        if (!paused) return false;
        paused = false;
        if (layer != null) return false;
        AccessibilityNodeInfo root = svc.getRootInActiveWindow();
        if (root == null) return false;
        CharSequence p = root.getPackageName();
        root.recycle();
        if (p == null || !p.toString().equals(app)) return false; // another app came up: it stays off
        return show();
    }

    private boolean paused;

    void hide() {
        paused = false;
        off();
    }

    private void off() {
        main.removeCallbacks(refresher);
        pending = false;
        if (layer != null) {
            try {
                wm.removeView(layer);
            } catch (Exception ignored) {
            }
            Logs.d(svc, "show translation: off (" + shown + " blocks were shown)");
        }
        layer = null;
        boxes.clear();
        failed.clear(); // tried again the next time
        chosen = null;
    }

    /** The page moved or changed: the boxes follow it at once, and are placed again from the page a moment later. */
    void onEvent(AccessibilityEvent e) {
        if (layer == null) return;
        int type = e.getEventType();
        CharSequence p = e.getPackageName();
        String from = p == null ? "" : p.toString();
        if (from.equals(svc.getPackageName())) return; // ZYLENA's own button and cards
        boolean here = from.equals(app);
        if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED && here && android.os.Build.VERSION.SDK_INT >= 28) {
            int dy = e.getScrollDeltaY();
            if (dy != -1 && dy != 0) for (FrameLayout b : boxes.values()) b.setTranslationY(b.getTranslationY() - dy);
        }
        if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED) schedule(50);
        else if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) schedule(250);
        else if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && here) schedule(150);
    }

    private final Runnable refresher = () -> {
        pending = false;
        refresh();
    };

    private void schedule(long ms) {
        if (pending || layer == null) return;
        pending = true;
        // A big, busy page takes long to look through: look less often, so the phone keeps answering taps.
        main.postDelayed(refresher, Math.min(1500, ms + 2 * cost));
    }

    /** Looks at the page and puts each translated block's box over it; blocks not translated yet are asked for. */
    private void refresh() {
        if (layer == null) return;
        long began = SystemClock.uptimeMillis();
        List<Rect> where = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        AccessibilityNodeInfo root = svc.getRootInActiveWindow();
        if (root != null) {
            CharSequence p = root.getPackageName();
            if (app.equals(p == null ? "" : p.toString())) texts = ScreenText.visible(root, where);
            root.recycle();
        }
        String target = target(texts);
        if (target == null) target = TextPrep.FIL; // (nothing on the screen yet)
        int[] at = new int[2];
        layer.getLocationOnScreen(at);
        int screenH = svc.getResources().getDisplayMetrics().heightPixels;
        int pad = Theme.dp(svc, 2);

        // The usual letter size of the page's paragraphs, for a paragraph half scrolled away that was never seen whole.
        List<Float> bodies = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            if (texts.get(i).length() < 80) continue;
            Rect r = where.get(i);
            bodies.add(pageSize(texts.get(i), r.width() - 2 * pad, r.height() - 2 * pad));
        }
        bodies.sort(Float::compare);
        float body = bodies.isEmpty() ? 0 : bodies.get(bodies.size() / 2);

        Set<String> keep = new HashSet<>();
        Map<String, Integer> times = new HashMap<>();
        List<Object[]> todo = new ArrayList<>(); // key, source, translation, place
        StringBuilder seenNow = new StringBuilder(), seenKey = new StringBuilder(); // (the key: the same blocks, wherever scrolled)
        for (int i = 0; i < texts.size(); i++) {
            String t = texts.get(i);
            Rect r = where.get(i);
            if (r.width() < pad * 6 || r.height() < pad * 3 || !hasLetters(t)) continue;
            String why = nested(i, texts, where) ? "inside another" : TextPrep.detect(t).equals(target) ? "already in that language" : null;
            if (t.length() >= 30) {
                String line = (why == null ? (done.containsKey(t) ? "shown" : failed.contains(t) ? "not translated" : "asked") : why)
                        + ": " + (t.length() > 50 ? t.substring(0, 50) + "\u2026" : t);
                seenNow.append("\n  ").append(r.toShortString()).append(' ').append(line);
                seenKey.append(line).append('\n');
            }
            if (why != null) continue;
            int n = times.merge(t, 1, Integer::sum);
            String key = n == 1 ? t : t + "\u0000" + n;
            String tr = done.get(t);
            if (tr == null) {
                ask(t, Translate.other(target));
                continue;
            }
            todo.add(new Object[]{key, t, tr, r});
            keep.add(key);
        }
        // One letter size for the page's boxes (each fitted alone, a longer Tagalog came out smaller than its neighbour):
        // the size most of them fit at; a box that needs smaller still gets smaller.
        List<Float> fits = new ArrayList<>();
        for (Object[] d : todo) {
            String t = (String) d[1], tr = (String) d[2];
            Rect r = (Rect) d[3];
            if (t.length() < 80) continue;
            int tw = r.width() - 2 * pad, th = r.height() - 2 * pad;
            fits.add(fitSize(tr, tw, th, pageSize(t, tw, th)));
        }
        fits.sort(Float::compare);
        float common = fits.size() < 2 ? 0 : fits.get(fits.size() / 4);
        for (Object[] d : todo) place((String) d[0], (String) d[1], (String) d[2], (Rect) d[3], at, body, screenH, pad, common);
        // (Debug mode: what the page's blocks are and what became of each, when that changes.)
        String blocks = seenKey.toString();
        if (!blocks.equals(lastBlocks) && seenNow.length() > 0) {
            lastBlocks = blocks;
            Logs.t(svc, "show translation blocks:" + seenNow);
        }
        for (java.util.Iterator<Map.Entry<String, FrameLayout>> it = boxes.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, FrameLayout> b = it.next();
            if (keep.contains(b.getKey())) continue;
            layer.removeView(b.getValue());
            it.remove();
        }
        shown = Math.max(shown, boxes.size());
        cost = SystemClock.uptimeMillis() - began;
        if (Logs.toLogcat) { // for the phone test: the boxes are there, and move with the page
            int top = Integer.MAX_VALUE;
            for (FrameLayout b : boxes.values()) top = Math.min(top, ((FrameLayout.LayoutParams) b.getLayoutParams()).topMargin);
            String now = boxes.size() + (boxes.isEmpty() ? "" : ", top one at y " + top);
            if (!now.equals(lastTold)) Logs.t(svc, "translation boxes " + now);
            lastTold = now;
        }
    }

    private String lastTold = "", lastBlocks = "";

    private String chosen;

    /**
     * The language the page is shown in: the one Translate speaks, when it is on; otherwise the page's other language
     * (an English page in Tagalog, a Tagalog page in English), decided once from what the screen shows and then kept.
     */
    private String target(List<String> texts) {
        String to = Prefs.translateTo(svc);
        if (!to.isEmpty()) return "en".equals(to) ? TextPrep.EN : TextPrep.FIL;
        if (chosen != null) return chosen;
        int en = 0, fil = 0;
        for (String t : texts) {
            if (t.length() < 20) continue;
            if (TextPrep.detect(t).equals(TextPrep.FIL)) fil += t.length();
            else en += t.length();
        }
        if (en + fil == 0) return null;
        chosen = fil > en ? TextPrep.EN : TextPrep.FIL;
        Logs.d(svc, "show translation: the page is in " + (fil > en ? "Tagalog, shown in English" : "English, shown in Tagalog"));
        return chosen;
    }

    private static boolean hasLetters(String t) {
        for (int i = 0; i < t.length(); i++) if (Character.isLetter(t.charAt(i))) return true;
        return false;
    }

    /**
     * Blocks inside blocks: a link inside its paragraph (a Bible reference) is part of the paragraph's translation, so only
     * the paragraph is covered; a card whose description sums up its own lines is not covered over them, the lines are.
     */
    private static boolean nested(int i, List<String> texts, List<Rect> where) {
        Rect r = where.get(i);
        String t = texts.get(i);
        for (int k = 0; k < where.size(); k++) {
            if (k == i) continue;
            Rect o = where.get(k);
            String u = texts.get(k);
            if (o.contains(r) && !o.equals(r) && u.contains(t)) return true; // a piece of the block around it
            if (r.contains(o) && !r.equals(o) && !t.contains(u)) return true; // a summary over other lines
        }
        return false;
    }

    private void ask(String t, String from) {
        if (asked.contains(t) || failed.contains(t)) return;
        asked.add(t);
        Translate.text(svc, t, from, got -> main.post(() -> {
            asked.remove(t);
            String g = got == null ? "" : clean(got);
            if (g.isEmpty()) {
                failed.add(t);
                Logs.d(svc, "show translation: could not translate: " + Logs.snip(t));
                return;
            }
            done.put(t, g);
            if (layer != null) schedule(0);
        }));
    }

    /** The marks the reader puts in for its voices (Bible text, verses from Ang Biblia) are not for the eye. */
    static String clean(String s) {
        return s.replaceAll("[\\u0000-\\u0008\\u000B-\\u001F\\uE000-\\uF8FF]", "").replaceAll("[ \\t]{2,}", " ").trim();
    }

    private void place(String key, String src, String tr, Rect r, int[] at, float body, int screenH, int pad, float common) {
        int w = r.width(), h = r.height(), tw = w - 2 * pad, th = h - 2 * pad;
        FrameLayout box = boxes.get(key);
        TextView tv;
        if (box == null) {
            box = newBox();
            layer.addView(box);
            boxes.put(key, box);
        }
        tv = (TextView) box.getChildAt(0);
        float own = pageSize(src, tw, th);
        String wk = src + "|" + w;
        Float seen = whole.get(wk);
        // Part of the block is scrolled away (the box is cut off at the top or bottom of the list): the translation keeps the
        // page's letter size and only the part that is on the screen shows, the way the page itself is cut.
        boolean cut = seen != null ? own < seen * 0.8f : body > 0 && src.length() >= 40 && own < body * 0.7f;
        float size;
        int boxH = h;
        if (cut) {
            size = seen != null ? seen : body;
        } else {
            if (seen == null || own > seen) whole.put(wk, own);
            size = fitSize(tr, tw, th, own);
            if (common > 0 && src.length() >= 40) size = Math.min(size, common);
            boxH = Math.max(h, height(tr, tw, size) + 2 * pad); // still too long at the smallest size: the box grows
        }
        if (!tr.contentEquals(tv.getText())) tv.setText(tr);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        FrameLayout.LayoutParams in = (FrameLayout.LayoutParams) tv.getLayoutParams();
        int g = cut && r.centerY() < screenH / 2 ? Gravity.BOTTOM : Gravity.TOP; // cut off at the top: its end is what shows
        int textH = height(tr, tw, size) + 2; // its full height (taller than the box when cut off), so the right end shows
        if (in.gravity != g || in.height != textH) {
            in.gravity = g;
            in.height = textH;
            tv.setLayoutParams(in);
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) box.getLayoutParams();
        lp.width = w;
        lp.height = boxH;
        lp.leftMargin = r.left - at[0];
        lp.topMargin = r.top - at[1];
        box.setLayoutParams(lp);
        box.setTranslationY(0);
    }

    private FrameLayout newBox() {
        boolean night = (svc.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        FrameLayout box = new FrameLayout(svc);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(night ? 0xFF1C1B1A : 0xFFFFFCF5);
        bg.setCornerRadius(Theme.dp(svc, 3));
        box.setBackground(bg);
        box.setClipChildren(true);
        box.setClipToOutline(true);
        int pad = Theme.dp(svc, 2);
        box.setPadding(pad, pad, pad, pad);
        TextView tv = new TextView(svc);
        tv.setTextColor(night ? 0xFFF1EEE8 : 0xFF1A1A1A);
        tv.setIncludeFontPadding(false);
        tv.setPadding(0, 0, 0, 0);
        // Lines broken as the size is measured (StaticLayout's defaults), so what was measured to fit does fit.
        tv.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        tv.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        box.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        box.setLayoutParams(new FrameLayout.LayoutParams(0, 0));
        return box;
    }

    private float minSize() {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 9, svc.getResources().getDisplayMetrics());
    }

    private float maxSize() {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 34, svc.getResources().getDisplayMetrics());
    }

    /** About the letter size the page shows this text in: the largest at which it fills its block. */
    private float pageSize(String text, int w, int h) {
        return fitSize(text, w, h, maxSize());
    }

    /** The largest letter size, up to most, at which the text fits w × h (the smallest readable size when none does). */
    private float fitSize(String text, int w, int h, float most) {
        float lo = minSize(), hi = Math.max(lo, most);
        if (w <= 0 || h <= 0) return lo;
        String k = text.length() + ":" + text.hashCode() + "|" + w + "|" + h + "|" + Math.round(hi);
        Float had = measured.get(k);
        if (had != null) return had;
        if (height(text, w, hi) <= h) lo = hi;
        else {
            for (int i = 0; i < 9 && hi - lo > 0.5f; i++) {
                float mid = (lo + hi) / 2;
                if (height(text, w, mid) <= h) lo = mid;
                else hi = mid;
            }
        }
        measured.put(k, lo);
        return lo;
    }

    private int height(String text, int w, float size) {
        paint.setTextSize(size);
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, Math.max(1, w)).setIncludePad(false).build().getHeight();
    }
}
