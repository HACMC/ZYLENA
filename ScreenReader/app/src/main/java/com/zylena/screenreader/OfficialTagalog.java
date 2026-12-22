package com.zylena.screenreader;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * EGW Writings has many books in Tagalog, translated by people (The Desire of Ages is "Bukal ng Buhay"). Each paragraph
 * has a small languages icon: its list names the same paragraph in other languages, "BB 11.1 (Tagalog)" among them.
 * With Translate on Tagalog, Read first opens the Tagalog book this way (on a new screen, the choice remembered), so
 * the reading is the real book instead of a machine's translation. A book with no Tagalog is translated as before.
 */
final class OfficialTagalog {
    static final String EGW = "com.whiteestate.egwwritings";
    private static final String ICON = "ic_translate";

    private final AccessibilityService svc;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** Books (by their short code, "SC", "1SP") seen to have no Tagalog: not looked for again. */
    private final Set<String> none = new HashSet<>();
    private int gen;

    OfficialTagalog(AccessibilityService svc) {
        this.svc = svc;
    }

    /** Stops a search going on (Stop was pressed). */
    void cancel() {
        gen++;
        windows(false);
    }

    /**
     * Seeing the app's other windows (the languages list is one): only while the Tagalog book is being opened. Banking apps
     * (Maya) won't open while a helper app may see every window, so it is not kept on.
     */
    private void windows(boolean on) {
        try {
            android.accessibilityservice.AccessibilityServiceInfo info = svc.getServiceInfo();
            if (info == null) return;
            int f = android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
            if (((info.flags & f) != 0) == on) return;
            info.flags = on ? info.flags | f : info.flags & ~f;
            svc.setServiceInfo(info);
        } catch (Exception e) {
            Logs.d(svc, "official Tagalog: could not " + (on ? "see" : "stop seeing") + " the app's windows (" + e + ")");
        }
    }

    /**
     * Opens the Tagalog book of the English one on the screen, then runs then(true); then(false) at once (or after a
     * look) when there is nothing to do: not EGW Writings, Translate not on Tagalog, already Tagalog, or no Tagalog.
     */
    boolean start(Runnable done) {
        if (!Prefs.translateTo(svc).equals("fil")) return false;
        target = null;
        windows(true);
        final Runnable then = () -> {
            windows(false);
            done.run();
        };
        int r = look(then);
        if (r == NONE) windows(false);
        if (r != WAIT) return r == STARTED;
        // EGW Writings shares a page's text only a moment after a reader first asks: looked at again shortly.
        final int g = ++gen;
        final Rect at = near;
        main.postDelayed(() -> {
            near = at;
            try {
                again(g, then, 1);
            } finally {
                near = null;
            }
        }, 500);
        return true;
    }

    /** The paragraph Read from here starts at (on the English page), or null for the whole page. */
    private Rect near;
    /** Where the languages icon was tapped (to open the list again), and how the list is scrolled. */
    private float[] tapAt;
    private boolean swipe, reopened;
    private int gone;
    /** The Tagalog paragraph's code picked in the list ("BB 11.1"), once the Tagalog book is open. */
    private String target;

    String target() {
        return target;
    }

    /** As start, for Read from here: the touched paragraph's own icon is used, so the Tagalog book opens at it. */
    boolean startAt(Rect paragraph, Runnable then) {
        near = new Rect(paragraph);
        try {
            return start(then);
        } finally {
            near = null;
        }
    }

    private void again(int g, Runnable then, int n) {
        if (g != gen) return;
        int r = look(then);
        if (r == STARTED) return;
        if (r == WAIT && n < 6) main.postDelayed(() -> again(g, then, n + 1), 500);
        else then.run();
    }

    private static final int NONE = 0, STARTED = 1, WAIT = 2;

    private int look(Runnable then) {
        AccessibilityNodeInfo root = svc.getRootInActiveWindow();
        if (root == null || root.getPackageName() == null || !EGW.equals(root.getPackageName().toString())) {
            // (The window in front may be a moment behind, just after a menu closed: EGW Writings' own window, if it is up.)
            for (AccessibilityWindowInfo w : svc.getWindows()) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null && EGW.equals(r.getPackageName().toString())) {
                    if (root != null) root.recycle();
                    root = r;
                    break;
                }
                if (r != null) r.recycle();
            }
        }
        if (root == null) return NONE;
        try {
            CharSequence p = root.getPackageName();
            if (p == null || !EGW.equals(p.toString())) {
                if (p != null && p.toString().equals(svc.getPackageName())) Logs.d(svc, "official Tagalog: ZYLENA's own window is in front");
                return NONE;
            }
            List<Rect> where = new ArrayList<>();
            List<String> texts = ScreenText.visible(root, where);
            StringBuilder all = new StringBuilder();
            String book = null;
            for (String t : texts) {
                if (t.length() >= 40) all.append(t).append(' ');
            }
            // The paragraph's code after it ("DA 22.3", "1SP 105.2"): a link, so not among the texts above.
            AccessibilityNodeInfo code = near == null ? first(root, n -> REF.matcher(label(n)).matches() && n.isVisibleToUser() && onScreen(n))
                    : closest(root, n -> REF.matcher(label(n)).matches() && n.isVisibleToUser() && onScreen(n), near.right, near.bottom, near.top);
            if (code != null) book = label(code).replaceAll(" .*", "");
            if (all.length() < 80) { // (no page of a book here)
                Logs.d(svc, "official Tagalog: no paragraphs on the screen yet (" + texts.size() + " lines)");
                return texts.isEmpty() ? WAIT : NONE; // (nothing shared yet, or a list and not a book)
            }
            if (TextPrep.detect(all.toString()).equals(TextPrep.FIL)) { // the Tagalog book already
                Logs.d(svc, "official Tagalog: the page is Tagalog already");
                return NONE;
            }
            if (book != null && none.contains(book)) {
                Logs.d(svc, "official Tagalog: " + book + " has none (seen before), translating");
                return NONE;
            }
            // (A web page's picture names itself in its text or its description, whichever the app fills in.)
            Predicate<AccessibilityNodeInfo> isIcon = n -> (ICON.equals(str(n.getContentDescription()).trim()) || ICON.equals(str(n.getText()).trim()))
                    && n.isVisibleToUser() && onScreen(n);
            AccessibilityNodeInfo icon;
            if (near == null) icon = first(root, isIcon);
            else { // the icon on the line of the paragraph's code (else at the paragraph's end)
                Rect c = new Rect(near.right, near.bottom, near.right, near.bottom);
                if (code != null) code.getBoundsInScreen(c);
                icon = closest(root, isIcon, c.left, c.centerY(), near.top);
            }
            if (icon == null && code == null) {
                Logs.d(svc, "official Tagalog: no languages icon on the screen, translating instead");
                return NONE;
            }
            Logs.d(svc, "official Tagalog: looking for the Tagalog book" + (book == null ? "" : " of " + book));
            final int g = ++gen;
            final String bk = book;
            if (icon != null) { // a finger tap (a web page's picture may ignore a click sent to it)
                Rect ir = new Rect();
                icon.getBoundsInScreen(ir);
                tapAt = new float[]{ir.exactCenterX(), ir.exactCenterY()};
                tap(tapAt[0], tapAt[1]);
                icon.recycle();
            } else {
                // The icon has no name the app shares: it sits just before the paragraph's code, so a tap there.
                Rect r = new Rect();
                code.getBoundsInScreen(r);
                Logs.d(svc, "official Tagalog: tapping the icon beside " + label(code));
                tapAt = new float[]{r.left - r.height() * 0.8f, r.exactCenterY()};
                tap(tapAt[0], tapAt[1]);
            }
            if (code != null) code.recycle();
            reopened = false;
            gone = 0;
            main.postDelayed(() -> findTagalog(g, bk, 0, then), 700);
            return STARTED;
        } finally {
            root.recycle();
        }
    }

    /** The languages list: "(Tagalog)" tapped, scrolling down the list to find it. */
    private void findTagalog(int g, String book, int step, Runnable then) {
        findTagalog(g, book, step, then, null);
    }

    /** seen: the first language shown before the last scroll; the same one after it means the end of the list. */
    private void findTagalog(int g, String book, int step, Runnable then, String seen) {
        if (g != gen) return;
        AccessibilityNodeInfo tl = findAny(n -> label(n).endsWith("(Tagalog)") && n.isVisibleToUser());
        if (tl != null) {
            Logs.d(svc, "official Tagalog: found " + label(tl));
            target = label(tl).replaceAll("\\s*\\(Tagalog\\)$", "");
            if (!REF.matcher(target).matches()) target = null; // (the code in a line of its own: read from the top)
            press(tl);
            tl.recycle();
            main.postDelayed(() -> openBook(g, 0, then), 700);
            return;
        }
        AccessibilityNodeInfo lang = findAny(n -> LANG.matcher(label(n)).find() && n.isVisibleToUser());
        if (lang == null && seen != null && ++gone < 3) { // (a moment between the list's pictures as it moves)
            main.postDelayed(() -> findTagalog(g, book, step, then, seen), 300);
            return;
        }
        if (lang != null) gone = 0;
        if (lang == null && seen != null && tapAt != null && !reopened) {
            gone = 0;
            // The list was open and closed when it was scrolled (Steps to Christ's long list): opened again, and scrolled
            // the other way this time (a finger's swipe instead of the list's own scrolling, or the other way round).
            reopened = true;
            swipe = !swipe;
            Logs.d(svc, "official Tagalog: the list closed when scrolled, opening it again and scrolling by " + (swipe ? "a swipe" : "the list itself"));
            tap(tapAt[0], tapAt[1]);
            main.postDelayed(() -> findTagalog(g, book, 0, then, null), 900);
            return;
        }
        if (lang == null) {
            if (seen != null) { // closed again: not taken as "no Tagalog"
                Logs.d(svc, "official Tagalog: the list closed again when scrolled, translating instead");
                then.run();
                return;
            }
            if (step < 12) { // the list not up yet
                main.postDelayed(() -> findTagalog(g, book, step + 1, then, seen), 400);
                return;
            }
            // The list never came: the tap missed. Not taken as "no Tagalog", so the next Read tries again.
            Logs.d(svc, "official Tagalog: the languages list did not open, translating instead; on the screen: " + shown());
            then.run();
            return;
        }
        String first = label(lang);
        if (step == 0 || seen == null) Logs.d(svc, "official Tagalog: the languages list is open (" + first + " …)");
        boolean end = first.equals(seen) || step > 40;
        if (!end) {
            AccessibilityNodeInfo list = scroller(lang);
            boolean moved = !swipe && list != null && list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            if (step < 3) Logs.d(svc, "official Tagalog: scrolling the list by " + (moved ? "the list itself" : "a swipe"));
            if (!moved) { // a list that only moves under a finger: a slow swipe up over its middle (not a fling)
                Rect r = new Rect();
                if (list != null) list.getBoundsInScreen(r);
                else lang.getBoundsInScreen(r);
                int h = svc.getResources().getDisplayMetrics().heightPixels;
                float top = list != null ? r.top + r.height() * 0.3f : h * 0.35f, bottom = list != null ? r.bottom - r.height() * 0.3f : h * 0.65f;
                Path p = new Path();
                p.moveTo(r.exactCenterX(), bottom);
                p.lineTo(r.exactCenterX(), top);
                svc.dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 600)).build(), null, null);
            }
            if (list != null) list.recycle();
            lang.recycle();
            main.postDelayed(() -> findTagalog(g, book, step + 1, then, first), moved ? 350 : 700);
            return;
        }
        lang.recycle();
        // The end of the list: this book has no Tagalog. The list is closed and the English is read, translated.
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        if (book != null) none.add(book);
        Logs.d(svc, "official Tagalog: the list ends at " + first + ", none for " + (book == null ? "this book" : book) + ", translating instead");
        main.postDelayed(then, 600);
    }

    /** "Open Book?": "Remember my choice" ticked, then "On new screen". Not asked again once remembered. */
    private void openBook(int g, int step, Runnable then) {
        if (g != gen) return;
        AccessibilityNodeInfo newScreen = findAny(n -> "On new screen".equalsIgnoreCase(str(n.getText()).trim()));
        if (newScreen == null) {
            // The question can take a few seconds to come; with the choice remembered, the Tagalog page comes instead.
            if (tagalogPage()) {
                Logs.d(svc, "official Tagalog: the Tagalog book is open (the choice was remembered)");
                main.postDelayed(() -> {
                    if (g == gen) then.run();
                }, 800);
                return;
            }
            if (step < 20) {
                main.postDelayed(() -> openBook(g, step + 1, then), 350);
                return;
            }
            Logs.d(svc, "official Tagalog: neither the Open Book question nor the Tagalog page came, reading what is there");
            then.run();
            return;
        }
        AccessibilityNodeInfo remember = findAny(n -> str(n.getText()).trim().equalsIgnoreCase("Remember my choice"));
        if (remember != null) {
            AccessibilityNodeInfo box = remember.isCheckable() ? AccessibilityNodeInfo.obtain(remember)
                    : first(remember.getParent(), AccessibilityNodeInfo::isCheckable);
            if (box != null && !box.isChecked()) press(box);
            if (box == null) press(remember);
            if (box != null) box.recycle();
            remember.recycle();
        }
        final AccessibilityNodeInfo ns = newScreen;
        main.postDelayed(() -> {
            press(ns);
            ns.recycle();
            Logs.d(svc, "official Tagalog: opened on a new screen, the choice remembered");
            main.postDelayed(() -> {
                if (g == gen) then.run();
            }, 2200);
        }, 300);
    }

    /** Whether the page in front is a book page in Tagalog (the Tagalog book has opened). */
    private boolean tagalogPage() {
        AccessibilityNodeInfo root = svc.getRootInActiveWindow();
        if (root == null) return false;
        try {
            if (root.getPackageName() == null || !EGW.equals(root.getPackageName().toString())) return false;
            StringBuilder all = new StringBuilder();
            for (String t : ScreenText.visible(root, new ArrayList<>())) {
                if (t.length() >= 40) all.append(t).append(' ');
            }
            return all.length() >= 80 && TextPrep.detect(all.toString()).equals(TextPrep.FIL);
        } finally {
            root.recycle();
        }
    }

    // ---------------------------------------------------------------- nodes

    private static String label(AccessibilityNodeInfo n) {
        String t = str(n.getText()).trim();
        return t.isEmpty() ? str(n.getContentDescription()).trim() : t;
    }

    private static String str(CharSequence c) {
        return c == null ? "" : c.toString();
    }

    private boolean onScreen(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        int w = svc.getResources().getDisplayMetrics().widthPixels, h = svc.getResources().getDisplayMetrics().heightPixels;
        return !r.isEmpty() && r.left >= 0 && r.right <= w && r.top >= 0 && r.bottom <= h;
    }

    /** Taps a node: its own click (or its tappable parent's), else a finger tap on its middle. */
    private void press(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo t = AccessibilityNodeInfo.obtain(n);
        for (int i = 0; i < 4 && t != null; i++) {
            if (t.isClickable() && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                t.recycle();
                return;
            }
            AccessibilityNodeInfo up = t.getParent();
            t.recycle();
            t = up;
        }
        if (t != null) t.recycle();
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        tap(r.exactCenterX(), r.exactCenterY());
    }

    private void tap(float x, float y) {
        Path p = new Path();
        p.moveTo(Math.max(1, x), Math.max(1, y));
        svc.dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
    }

    /** A line of the languages list: "JE 11.1 (Hungarian)", "DTN 9.1 (Português)", "AKT 11.1 (ru)", "(Southern Sotho)". */
    private static final java.util.regex.Pattern LANG = java.util.regex.Pattern.compile("^(?:\\S+ [0-9]+\\.[0-9]+ \\((?:\\p{L}+[ -]?){1,4}\\)|\\((?:\\p{Lu}\\p{Ll}+ ?){1,3}\\))$");

    /** For the log when the list isn't found: each window (kind, app) and its first lines. */
    private String shown() {
        StringBuilder b = new StringBuilder();
        for (AccessibilityWindowInfo w : svc.getWindows()) {
            AccessibilityNodeInfo r = w.getRoot();
            b.append("[window ").append(w.getType()).append(' ').append(r == null ? "?" : str(r.getPackageName())).append(':');
            if (r != null) {
                final int[] k = {0};
                AccessibilityNodeInfo none = first(r, n -> {
                    String t = label(n);
                    if (!t.isEmpty() && k[0]++ < 6) b.append(" \"").append(t.length() > 30 ? t.substring(0, 30) + "…" : t).append('"');
                    return false;
                });
                if (none != null) none.recycle();
                r.recycle();
            }
            b.append("] ");
        }
        return b.length() == 0 ? "no windows shared" : b.toString().trim();
    }

    private static final java.util.regex.Pattern REF = java.util.regex.Pattern.compile("[0-9]?[A-Za-z]{1,6}[0-9]? [0-9]+\\.[0-9]+");

    private static AccessibilityNodeInfo scroller(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo t = n.getParent();
        for (int i = 0; i < 8 && t != null; i++) {
            if (t.isScrollable()) return t;
            AccessibilityNodeInfo up = t.getParent();
            t.recycle();
            t = up;
        }
        if (t != null) t.recycle();
        return null;
    }

    /** In any of the app's windows (the languages list and the question come up in windows of their own). */
    private AccessibilityNodeInfo findAny(Predicate<AccessibilityNodeInfo> want) {
        List<AccessibilityWindowInfo> ws = svc.getWindows();
        for (AccessibilityWindowInfo w : ws) { // (front first; a list may be a window of any kind)
            AccessibilityNodeInfo r = w.getRoot();
            if (r == null) continue;
            CharSequence p = r.getPackageName();
            AccessibilityNodeInfo got = p != null && EGW.equals(p.toString()) ? first(r, want) : null;
            r.recycle();
            if (got != null) return got;
        }
        AccessibilityNodeInfo r = svc.getRootInActiveWindow();
        if (r == null) return null;
        AccessibilityNodeInfo got = first(r, want);
        r.recycle();
        return got;
    }

    /** The wanted node nearest x, y (not above the line top): the caller recycles it. */
    private static AccessibilityNodeInfo closest(AccessibilityNodeInfo root, Predicate<AccessibilityNodeInfo> want, int x, int y, int top) {
        final AccessibilityNodeInfo[] best = new AccessibilityNodeInfo[1];
        final long[] score = {Long.MAX_VALUE};
        Rect r = new Rect();
        first(root, n -> {
            if (!want.test(n)) return false;
            n.getBoundsInScreen(r);
            if (r.bottom < top) return false;
            long dx = r.centerX() - x, dy = r.centerY() - y, d = dx * dx + 4 * dy * dy; // (a line away counts more than across)
            if (d < score[0]) {
                score[0] = d;
                if (best[0] != null) best[0].recycle();
                best[0] = AccessibilityNodeInfo.obtain(n);
            }
            return false; // (looks at them all)
        });
        return best[0];
    }

    /** Where a paragraph's code ("BB 11.1") is on the screen now, or null. */
    Rect locate(String code) {
        AccessibilityNodeInfo n = findAny(x -> code.equals(label(x)) && x.isVisibleToUser() && onScreen(x));
        if (n == null) return null;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        n.recycle();
        return r;
    }

    /** The first node (in reading order) that is wanted; the caller recycles it. */
    private static AccessibilityNodeInfo first(AccessibilityNodeInfo root, Predicate<AccessibilityNodeInfo> want) {
        if (root == null) return null;
        java.util.ArrayDeque<AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
        todo.add(AccessibilityNodeInfo.obtain(root));
        AccessibilityNodeInfo found = null;
        int seen = 0;
        while (!todo.isEmpty()) {
            AccessibilityNodeInfo n = todo.pollFirst();
            if (found == null && ++seen < 4000) {
                if (want.test(n)) {
                    found = n;
                    continue;
                }
                List<AccessibilityNodeInfo> kids = new ArrayList<>();
                for (int i = 0; i < n.getChildCount(); i++) {
                    AccessibilityNodeInfo c = n.getChild(i);
                    if (c != null) kids.add(c);
                }
                for (int i = kids.size() - 1; i >= 0; i--) todo.addFirst(kids.get(i)); // depth first, in order
            }
            n.recycle();
        }
        return found;
    }
}
