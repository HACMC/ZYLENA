package com.zylena.screenreader;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;

/** Collects the visible text on screen, in the order the app lays it out (what TalkBack follows). */
final class ScreenText {
    private final List<String> lines = new ArrayList<>();
    private final List<Rect> rects = new ArrayList<>();
    /** Where each line of the last read() sits on screen, for the highlight. */
    static volatile List<Rect> lastRects = new ArrayList<>();
    private final Rect bounds = new Rect();
    private final List<Boolean> buttons = new ArrayList<>();
    private final List<String> skippedExamples = new ArrayList<>();
    /** What the last read() left out as buttons, for the log. */
    static volatile List<String> lastSkipped = new ArrayList<>();
    private final List<Boolean> listLabel = new ArrayList<>(); // a tappable item's own text, not an icon or button
    private final List<Boolean> editable = new ArrayList<>(); // a box being typed in
    private final List<Boolean> web = new ArrayList<>(); // inside a web page, where a paragraph can come in pieces
    private int webDepth;
    private int visited;
    private boolean wholePage;
    private int screenLeft, screenRight;

    /**
     * True for areas that scroll up and down (an article, a list). Sideways pagers, like the days of a
     * lesson or photo carousels, are false: their other pages are not "further down this page".
     */
    static boolean scrollsVertically(AccessibilityNodeInfo n) {
        if (!n.isScrollable()) return false;
        CharSequence cls = n.getClassName();
        String c = cls == null ? "" : cls.toString();
        if (c.contains("ViewPager") || c.contains("HorizontalScrollView") || c.contains("Carousel")) return false;
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            List<AccessibilityNodeInfo.AccessibilityAction> acts = n.getActionList();
            if (acts.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN)
                    || acts.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP)) return true;
            if (acts.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT)
                    || acts.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT)) return false;
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            List<AccessibilityNodeInfo.AccessibilityAction> acts = n.getActionList();
            if (acts.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_LEFT)
                    || acts.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_RIGHT)) return false;
        }
        AccessibilityNodeInfo.CollectionInfo ci = n.getCollectionInfo();
        return ci == null || !(ci.getRowCount() <= 1 && ci.getColumnCount() > 1);
    }

    private ScreenText() {
    }

    static List<String> read(AccessibilityNodeInfo root) {
        return read(root, false);
    }

    /**
     * wholePage: also take text that is scrolled out of view inside a scrolling area (articles, lessons,
     * web pages keep it in memory), so the whole page can be read without scrolling first. Hidden text
     * outside scrolling areas (closed menus, other tabs) is still left out.
     */
    static List<String> read(AccessibilityNodeInfo root, boolean wholePage) {
        return read(root, wholePage, false);
    }

    /** skipButtons: leave out button names, icons and short tappable labels, unless that is all the screen has. */
    static List<String> read(AccessibilityNodeInfo root, boolean wholePage, boolean skipButtons) {
        ScreenText st = new ScreenText();
        st.wholePage = wholePage;
        if (root != null) {
            Rect r = new Rect();
            root.getBoundsInScreen(r);
            st.screenLeft = r.left;
            st.screenRight = r.right;
            st.walk(root, 0, "", false, 0);
        }
        if (skipButtons) {
            int realText = 0;
            for (int i = 0; i < st.lines.size(); i++) if (!st.buttons.get(i)) realText += st.lines.get(i).length();
            // A menu or a list of lessons is only buttons; then those labels are what there is to read,
            // but icons and toolbar buttons ("Videos", "Arrow Back") still stay out.
            boolean onlyButtons = realText < 60;
            lastSkipped = st.skippedExamples;
            {
                List<String> keep = new ArrayList<>();
                List<Rect> where = new ArrayList<>();
                for (int i = 0; i < st.lines.size(); i++) {
                    if (st.buttons.get(i) && !(onlyButtons && st.listLabel.get(i))) continue;
                    keep.add(st.lines.get(i));
                    where.add(st.rects.get(i));
                }
                lastRects = where;
                return keep;
            }
        }
        lastRects = st.rects;
        return st.lines;
    }

    /**
     * The text blocks on screen now and where each is (into where), for covering them with their translation: buttons
     * and icons left out, and boxes being typed in. Unlike read(), the reading's highlight places are not touched.
     */
    static List<String> visible(AccessibilityNodeInfo root, List<Rect> where) {
        ScreenText st = new ScreenText();
        List<String> keep = new ArrayList<>();
        if (root == null) return keep;
        Rect r = new Rect();
        root.getBoundsInScreen(r);
        st.screenLeft = r.left;
        st.screenRight = r.right;
        st.walk(root, 0, "", false, 0);
        boolean lastWeb = false;
        for (int i = 0; i < st.lines.size(); i++) {
            if (st.buttons.get(i) || st.editable.get(i) || st.rects.get(i).isEmpty()) continue;
            String t = st.lines.get(i);
            Rect at = st.rects.get(i);
            boolean w = st.web.get(i);
            int last = keep.size() - 1;
            // A web page's paragraph with a word in italics comes as pieces ("... as has", "Steps to Christ", ". In countless
            // ..."), each with a box over the whole lines it touches: one block, so it is translated and covered as one.
            if (w && lastWeb && last >= 0 && samePara(keep.get(last), where.get(last), t, at)) {
                keep.set(last, join(keep.get(last), t));
                where.get(last).union(at);
                continue;
            }
            keep.add(t);
            where.add(new Rect(at));
            lastWeb = w;
        }
        return keep;
    }

    /** The next piece starts on the line the last one ends on (their boxes share most of a line). */
    static boolean samePara(String a, Rect ra, String b, Rect rb) {
        if (a.contains(b) || b.contains(a)) return false; // a block and its own piece, not two pieces
        int shared = Math.min(ra.bottom, rb.bottom) - Math.max(ra.top, rb.top);
        boolean sideBySide = Math.min(ra.right, rb.right) > Math.max(ra.left, rb.left) || Math.abs(rb.left - ra.right) < ra.height();
        // (About half a line: two paragraphs one under the other share a pixel or two at most.)
        if (sideBySide && shared > Math.min(0.4f * Math.min(ra.height(), rb.height()), 16)) return true;
        // A link that begins the next line ("2 Corinthians 5:19" after a quotation): the paragraph goes on under it, unless
        // the last piece ended the paragraph with its code ("SC 13.1") or the link is long (a paragraph of its own).
        int line = rb.height(), gap = rb.top - ra.bottom;
        return b.length() <= 40 && line > 0 && Math.abs(gap) < line * 0.3f && Math.abs(rb.left - ra.left) < line
                && !PARA_END.matcher(a).find();
    }

    /** A paragraph's code at its end, as EGW Writings prints it: "SC 13.1", "DA 22.3", "1SP 105.2". */
    private static final java.util.regex.Pattern PARA_END = java.util.regex.Pattern.compile("(?:^|\\s)[0-9]?\\p{L}{1,6}[0-9]? [0-9]+\\.[0-9]+\\s*$");

    static String join(String a, String b) {
        if (b.isEmpty()) return a;
        char c = b.charAt(0);
        return ".,;:!?)\u201D\u2019".indexOf(c) >= 0 || a.endsWith("(") || a.endsWith("\u201C") ? a + b : a + " " + b;
    }

    static boolean buttonClass(AccessibilityNodeInfo n) {
        CharSequence c = n.getClassName();
        if (c == null) return false;
        String s = c.toString();
        return s.endsWith("Button") || s.endsWith("Switch") || s.endsWith("CheckBox") || s.endsWith("Chip")
                || s.contains("Tab") || s.endsWith("Spinner") || s.endsWith("ImageView")
                || (s.endsWith("EditText") && n.isEditable()); // apps also show plain headings in text fields
    }

    /** Inside a list or grid (a list of lessons), as opposed to a toolbar. */
    private static boolean inList(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo p = n.getParent();
        for (int i = 0; p != null && i < 6; i++) {
            boolean list = p.getCollectionInfo() != null || scrollsVertically(p);
            AccessibilityNodeInfo up = p.getParent();
            p.recycle();
            if (list) {
                if (up != null) up.recycle();
                return true;
            }
            p = up;
        }
        if (p != null) p.recycle();
        return false;
    }

    private static int words(String s) {
        int n = 0;
        for (String w : s.trim().split("\\s+")) if (!w.isEmpty()) n++;
        return n;
    }

    /** tapDepth: how many levels below a tappable item this node is still its label (0 = not a label). */
    private void walk(AccessibilityNodeInfo node, int depth, String parentText, boolean inScroll, int tapDepth) {
        if (node == null || depth > 60 || ++visited > 4000) return;
        boolean visible = node.isVisibleToUser();
        if (!visible) {
            if (!(wholePage && inScroll)) return;
            // Off screen to the side means another page of a pager (tomorrow's lesson), not further down.
            node.getBoundsInScreen(bounds);
            if (!bounds.isEmpty() && (bounds.left >= screenRight || bounds.right <= screenLeft)) return;
        }
        if (visible) {
            // Some apps report a pager's neighbouring pages as visible (EGW Writings: each chapter is a web
            // page, the ones before and after kept just off the screen's sides). Those are not on screen.
            node.getBoundsInScreen(bounds);
            if (!bounds.isEmpty() && (bounds.left >= screenRight || bounds.right <= screenLeft)) return;
        }
        inScroll |= scrollsVertically(node);
        if (node.isClickable() || node.isLongClickable() || buttonClass(node)) tapDepth = 3;
        boolean tappable = tapDepth > 0;

        String own = ownText(node);
        node.getBoundsInScreen(bounds);
        // A parent that repeats its child's text (common with buttons) would be read twice.
        if (!own.isEmpty() && !own.equals(parentText) && (!visible || !isOffScreen(node))) {
            if (lines.isEmpty() || !lines.get(lines.size() - 1).equals(own)) {
                CharSequence t = node.getText();
                boolean iconLabel = (t == null || t.length() == 0) && words(own) <= 4; // "Arrow Back", "Search"
                // A line of the story that ends like a sentence ("What?!", "Oh no.", a quotation) is text, even where the whole
                // paragraph can be tapped (Wattpad's inline comments): it is not a button's label.
                boolean prose = !buttonClass(node) && own.matches("(?s).*[.!?\u2026\"\u201D\u2019)]\\s*$");
                boolean shortTap = tappable && !prose && words(own) <= 4 && own.length() <= 40; // "Komento ng Guro", "READ"
                lines.add(own);
                rects.add(new Rect(bounds));
                // Only short labels can be buttons: a paragraph is read whatever the app calls it.
                boolean shortText = words(own) <= 4 && own.length() <= 40;
                buttons.add(shortText && (iconLabel || shortTap || buttonClass(node)));
                listLabel.add(!iconLabel && !buttonClass(node) && inList(node));
                editable.add(node.isEditable());
                web.add(webDepth > 0);
                if (shortText && (iconLabel || shortTap || buttonClass(node)) && skippedExamples.size() < 6) {
                    skippedExamples.add(own + " (" + node.getClassName() + ")");
                }
            }
        }

        String passDown = own.isEmpty() ? parentText : own;
        CharSequence cls = node.getClassName();
        boolean isWeb = cls != null && cls.toString().endsWith("WebView");
        if (isWeb) webDepth++;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            walk(child, depth + 1, passDown, inScroll, Math.max(0, tapDepth - 1));
            child.recycle();
        }
        if (isWeb) webDepth--;
    }

    /** The nodes on screen showing these texts (not recycled: the caller keeps and refreshes them). */
    static List<AccessibilityNodeInfo> find(AccessibilityNodeInfo root, java.util.Set<String> texts) {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        java.util.ArrayDeque<AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
        if (root != null) todo.add(AccessibilityNodeInfo.obtain(root));
        int visited = 0;
        while (!todo.isEmpty()) {
            AccessibilityNodeInfo n = todo.poll();
            boolean keep = false;
            if (++visited <= 3000) {
                String own = ownText(n);
                if (!own.isEmpty() && texts.contains(own)) {
                    out.add(n);
                    keep = true;
                } else {
                    for (int i = 0; i < n.getChildCount(); i++) {
                        AccessibilityNodeInfo c = n.getChild(i);
                        if (c != null) todo.add(c);
                    }
                }
            }
            if (!keep) n.recycle();
        }
        return out;
    }

    static String ownText(AccessibilityNodeInfo n) {
        CharSequence t = n.getText();
        if (t == null || t.length() == 0) t = n.getContentDescription();
        if ((t == null || t.length() == 0) && n.isEditable()) t = n.getHintText();
        if (t == null) return "";
        if (n.isPassword()) return "";
        String s = t.toString().trim();
        // A programmer's name for an icon left as its label ("ic_translate", "btn_back_arrow"): not something to read.
        if (RESOURCE_NAME.matcher(s).matches()) return "";
        return s;
    }

    private static final java.util.regex.Pattern RESOURCE_NAME = java.util.regex.Pattern.compile("[a-z][a-z0-9]*(?:_[a-z0-9]+)+");

    private boolean isOffScreen(AccessibilityNodeInfo n) {
        n.getBoundsInScreen(bounds);
        return bounds.width() <= 0 || bounds.height() <= 0;
    }
}
