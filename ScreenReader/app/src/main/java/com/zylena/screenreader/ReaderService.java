package com.zylena.screenreader;

import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;

import android.util.SparseArray;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

/**
 * The part that sees the screen. Android only allows reading other apps' text through an accessibility
 * service, so this is what the user switches on in Settings. It draws a small movable button over
 * every app: tap it for Read, Pause and Stop and the shortcuts.
 */
public class ReaderService extends AccessibilityService {
    static volatile ReaderService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    /** "Show translation": the page's text covered by its translation. */
    private TranslateOverlay overlay;
    private ImageView button;
    private WindowManager.LayoutParams buttonLp;
    private OfficialTagalog official;
    private boolean opening; // the Tagalog book is being opened before reading
    private boolean fromOfficial; // (startAtTouch on the Tagalog page just opened: not opened again)
    private final Runnable autoRead = this::readScreen;
    private long lastAutoRead;

    // What is currently on screen, as read: raw lines and the speakable pieces made from them.
    private List<String> lines = new ArrayList<>();
    private List<TextPrep.Seg> segs = new ArrayList<>();
    private volatile String pkg = ""; // also set on the look thread
    private List<Rect> rects = new ArrayList<>();
    private boolean fromPicture; // the current lines came from Picture text, not the screen's own text
    // The screen is read as it is (not a scanned page): its scrolling part is not the page being read, so
    // a drag to keep the paragraph in view can move the wrong thing (Wattpad's end-of-chapter screen slid
    // to another story's card). No drags then.
    private boolean screenAsIs;
    private Controls controls;
    private View onScreenMark;
    private static VerseStore verses;
    /** Per app: the last line read on each screen or tab, newest first. Lets a revisited tab continue where it was. */
    private final Map<String, LinkedList<String>> marks = new HashMap<>();

    private LinearLayout panel;
    private ScrollView panelScroll;
    private final SparseArray<TextView> lineViews = new SparseArray<>();
    private int currentLine = -1;

    @Override
    protected void onServiceConnected() {
        instance = this;
        Logs.catchCrashes(this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        overlay = new TranslateOverlay(this, wm);
        official = new OfficialTagalog(this);
        Translate.watcher = this::showNetNote;
        Speaker.get(this).whoChanged = this::showWho; // "Show who is speaking"
        if (look == null) {
            android.os.HandlerThread t = new android.os.HandlerThread("zylena-look");
            t.start();
            look = new android.os.Handler(t.getLooper());
        }
        if (verses == null) verses = new VerseStore(this);
        Bible.source = verses;
        loadMarks();
        if (Prefs.readVerses(this) || Prefs.translate(this)) verses.warmUp();
        Prefs.applyLists(this);
        controls = new Controls(this);
        if (!lockWatching) {
            android.content.IntentFilter f = new android.content.IntentFilter();
            f.addAction(android.content.Intent.ACTION_SCREEN_OFF);
            f.addAction(android.content.Intent.ACTION_SCREEN_ON);
            f.addAction(android.content.Intent.ACTION_USER_PRESENT);
            registerReceiver(lockWatch, f);
            lockWatching = true;
        }
        Speaker.get(this).setNotice(text -> {
            if (text == null) hideBanner();
            else showBanner(text);
        });
        Speaker.get(this).setListener(speaking -> {
            updateButtonIcon();
            if (controls != null) controls.update(null);
            if (!speaking) unmarkOnScreen();
            // Stopped (not finished) while the next page was being got ready: it is not read on its own.
            if (!speaking && early) {
                earlyRead = null;
                main.removeCallbacks(earlyTurn);
                if (scanning) cancelScan();
            }
        });
        Speaker.get(this).setProgress(new Speaker.Progress() {
            @Override
            public void onRun(int first, int last, float along) {
                markAlong = along;
                onProgress(first, last);
            }

            @Override
            public void onFinished() {
                onReadingFinished();
            }
        });
        Logs.toLogcat = Prefs.testMode(this);
        Logs.d(this, "service connected");
        Prefs.setServiceWasOn(this, true);
        applyKeepAlive();
        applyPrefs();
        android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (km != null && km.isKeyguardLocked()) showOnScreen(false); // started while the phone is locked
        logLastExit();
    }

    /** Notes in the log why Android ended ZYLENA's last run (closed to save battery, not responding, ...). */
    private void logLastExit() {
        if (android.os.Build.VERSION.SDK_INT < 30) return;
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            android.content.SharedPreferences sp = getSharedPreferences("exits", MODE_PRIVATE);
            long seen = sp.getLong("seen", 0), newest = seen;
            for (android.app.ApplicationExitInfo x : am.getHistoricalProcessExitReasons(getPackageName(), 0, 5)) {
                if (x.getTimestamp() <= seen) continue;
                newest = Math.max(newest, x.getTimestamp());
                Logs.d(this, "last stop: " + exitReason(x.getReason()) + " at "
                        + android.text.format.DateFormat.format("MM-dd HH:mm:ss", x.getTimestamp())
                        + (x.getDescription() != null ? " (" + x.getDescription() + ")" : ""));
                if (x.getReason() == android.app.ApplicationExitInfo.REASON_ANR) logAnrTrace(x);
            }
            sp.edit().putLong("seen", newest).apply();
        } catch (Exception e) {
            Logs.d(this, "last stop: unknown (" + e + ")");
        }
    }

    private static String exitReason(int r) {
        switch (r) {
            case android.app.ApplicationExitInfo.REASON_ANR: return "not responding";
            case android.app.ApplicationExitInfo.REASON_CRASH: return "crash";
            case android.app.ApplicationExitInfo.REASON_CRASH_NATIVE: return "native crash";
            case android.app.ApplicationExitInfo.REASON_LOW_MEMORY: return "low memory";
            case android.app.ApplicationExitInfo.REASON_USER_REQUESTED: return "stopped (force stop or cleared from recent apps)";
            case android.app.ApplicationExitInfo.REASON_USER_STOPPED: return "user stopped";
            case android.app.ApplicationExitInfo.REASON_SIGNALED: return "killed by the system";
            case android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "too much battery or CPU";
            case android.app.ApplicationExitInfo.REASON_PERMISSION_CHANGE: return "permission changed";
            case android.app.ApplicationExitInfo.REASON_DEPENDENCY_DIED: return "dependency died";
            case android.app.ApplicationExitInfo.REASON_EXIT_SELF: return "exited";
            case android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE: return "start failed";
            case android.app.ApplicationExitInfo.REASON_FREEZER: return "frozen";
            case android.app.ApplicationExitInfo.REASON_PACKAGE_UPDATED: return "app updated";
            case android.app.ApplicationExitInfo.REASON_OTHER: return "other";
            default: return "reason " + r;
        }
    }

    /** For "not responding": the main thread's place in ZYLENA's code, so the cause can be fixed. */
    private void logAnrTrace(android.app.ApplicationExitInfo x) {
        try (java.io.InputStream in = x.getTraceInputStream()) {
            if (in == null) return;
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(in));
            String line;
            boolean inMain = false;
            int kept = 0;
            while ((line = r.readLine()) != null && kept < 40) {
                if (line.startsWith("\"main\"")) inMain = true;
                else if (inMain && line.trim().isEmpty()) break;
                if (inMain) {
                    Logs.d(this, "  anr " + line.trim());
                    kept++;
                }
            }
        } catch (Exception e) {
            Logs.d(this, "  anr trace unreadable: " + e);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        int type = e.getEventType();
        if (overlay != null) overlay.onEvent(e);
        // Another app came up (the home screen, say): the notes about the reading hide until the reading app is back.
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && (netNote != null || whoPill != null || awayFromReading)) {
            main.removeCallbacks(checkAway);
            main.postDelayed(checkAway, 150);
        }
        // The page moved or another app or tab came up: move the outline with the text, or hide it.
        if (onScreenMark != null || markFirst >= 0) {
            if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
                // At most every 120 ms, also while the page keeps moving (waiting for it to stop looked stuck).
                // A change in some other app (the status bar, say) says nothing about this page.
                boolean other = type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && e.getPackageName() != null
                        && !e.getPackageName().toString().equals(pkg);
                if (!remarkPending && !other) {
                    remarkPending = true;
                    // On a big, busy screen finding the paragraph takes long, and doing it all the time kept the
                    // phone from answering taps ("isn't responding"): wait longer the longer the last look took.
                    long base = type == AccessibilityEvent.TYPE_VIEW_SCROLLED ? 40 : 120;
                    main.postDelayed(remark, Math.min(2000, base + 3 * remarkCost));
                }
            }
        }
        if (type == AccessibilityEvent.TYPE_VIEW_SCROLLED && android.os.Build.VERSION.SDK_INT >= 28
                && e.getPackageName() != null && e.getPackageName().toString().equals(pkg)) {
            int dy = e.getScrollDeltaY();
            if (dy != -1 && dy != 0) {
                Integer was = scrolledBy;
                scrolledBy = (was == null ? 0 : was) + dy;
            }
        }
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            CharSequence fp = e.getPackageName();
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || fsHidden) checkFullscreen(fp == null ? null : fp.toString());
        }
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        // The reading app came up: the online voice is woken, so the first sentence does not wait for it.
        CharSequence up = e.getPackageName();
        if (up != null && (up.toString().equals(Prefs.lastApp(this)) || TextPrep.isFaithApp(up.toString()))) Speaker.get(this).wakeOnlineVoice();
        // Some phones are slow to tell about the unlock (or never do): an app coming up means unlocked.
        if (lockHidden) {
            android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            if (km != null && !km.isKeyguardLocked()) showOnScreen(true);
        }
        if (!Prefs.autoRead(this)) return;
        CharSequence pkg = e.getPackageName();
        if (pkg == null || pkg.toString().equals(getPackageName())) return;
        // Wait for the new screen to finish drawing, and don't chatter more than once every few seconds.
        main.removeCallbacks(autoRead);
        long wait = Math.max(900, 4000 - (System.currentTimeMillis() - lastAutoRead));
        main.postDelayed(autoRead, wait);
    }

    /** Headphone play/pause, next and previous control ZYLENA while it is reading or paused. */
    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        Speaker sp = Speaker.get(this);
        if (controls == null || (!sp.isSpeaking() && !sp.isPaused())) return false;
        String what;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_HEADSETHOOK:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                what = "toggle";
                break;
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                what = "next";
                break;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                what = "back";
                break;
            case KeyEvent.KEYCODE_MEDIA_STOP:
                what = "stop";
                break;
            default:
                return false;
        }
        if (e.getAction() == KeyEvent.ACTION_UP) controls.handle(what);
        return true;
    }

    @Override
    public void onInterrupt() {
        Speaker.get(this).stop();
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        if (lockWatching) {
            try {
                unregisterReceiver(lockWatch);
            } catch (Exception ignored) {
            }
            lockWatching = false;
        }
        Logs.d(this, "service unbound");
        hideBanner();
        hideFan();
        hidePanel();
        if (overlay != null) overlay.hide();
        Translate.watcher = null;
        hideNetNote();
        removeButton();
        unmarkOnScreen();
        Speaker.get(this).stop();
        if (controls != null) controls.release();
        controls = null;
        return super.onUnbind(intent);
    }

    private boolean keptAlive;

    /**
     * With "Stay-on notification": a quiet notification marks ZYLENA as in use, so phones that close
     * background apps (Xiaomi, Samsung, ...) are much less likely to stop it and take the button away.
     */
    void applyKeepAlive() {
        boolean want = Prefs.keepAlive(this);
        if (want == keptAlive) return;
        try {
            if (want) {
                android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                nm.createNotificationChannel(new android.app.NotificationChannel("ready", "ZYLENA is ready",
                        android.app.NotificationManager.IMPORTANCE_MIN));
                android.app.PendingIntent open = android.app.PendingIntent.getActivity(this, 7,
                        new android.content.Intent(this, MainActivity.class), android.app.PendingIntent.FLAG_IMMUTABLE);
                android.app.Notification n = new android.app.Notification.Builder(this, "ready")
                        .setSmallIcon(R.drawable.ic_speaker)
                        .setContentTitle("ZYLENA is ready")
                        .setContentText("Tap the gold button to read. This keeps the phone from closing ZYLENA.")
                        .setContentIntent(open)
                        .setOngoing(true)
                        .build();
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    startForeground(41, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
                } else {
                    startForeground(41, n);
                }
            } else {
                stopForeground(STOP_FOREGROUND_REMOVE);
            }
            keptAlive = want;
            Logs.d(this, "stay-on notification " + (want ? "on" : "off"));
        } catch (Exception e) {
            Logs.d(this, "stay-on notification not possible: " + e);
        }
    }

    private boolean lockWatching;

    /** The floating button stays off the lock screen: hidden when the screen goes off, back once unlocked. */
    private final android.content.BroadcastReceiver lockWatch = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context c, android.content.Intent i) {
            String a = String.valueOf(i.getAction());
            android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            boolean locked = a.equals(android.content.Intent.ACTION_SCREEN_OFF) || (km != null && km.isKeyguardLocked());
            if (a.equals(android.content.Intent.ACTION_USER_PRESENT)) locked = false;
            showOnScreen(!locked);
        }
    };

    private boolean lockHidden;

    private void showOnScreen(boolean on) {
        if (on == !lockHidden) return;
        lockHidden = !on;
        Logs.d(this, on ? "floating button back (unlocked)" : "floating button hidden (locked)");
        if (!on) {
            hideFan();
            hidePanel();
        }
        updateButtonVisible();
    }

    /**
     * Settings, Controls: hide the button when an app is full screen (a video, a game). A reading app that is full screen
     * too (Wattpad's reading view) keeps it: the app last read in is never counted.
     */
    private boolean fsHidden;
    private String frontPkg = "";
    private long fsCheckedAt;

    private void updateButtonVisible() {
        if (button != null) button.setVisibility(lockHidden || fsHidden ? View.GONE : View.VISIBLE);
    }

    private void checkFullscreen(String front) {
        if (front != null && !front.isEmpty()) frontPkg = front;
        boolean want = false;
        if (Prefs.flag(this, "hide_fullscreen", false) && android.os.Build.VERSION.SDK_INT >= 30 && wm != null && panel == null && fan == null) {
            long now = System.currentTimeMillis();
            if (now - fsCheckedAt < 700) return;
            fsCheckedAt = now;
            try {
                // No status bar showing: the app in front uses the whole screen.
                android.graphics.Insets in = wm.getMaximumWindowMetrics().getWindowInsets().getInsets(android.view.WindowInsets.Type.statusBars());
                want = in.top == 0 && !frontPkg.equals(Prefs.lastApp(this)) && !frontPkg.equals(getPackageName());
            } catch (Exception ignored) {
            }
        }
        if (want != fsHidden) {
            fsHidden = want;
            Logs.d(this, want ? "floating button hidden (full screen in " + frontPkg + ")" : "floating button back (not full screen)");
            updateButtonVisible();
        }
    }

    /** Call after a setting changes. */
    void applyPrefs() {
        fsCheckedAt = 0;
        checkFullscreen(null);
        applyKeepAlive();
        if (Prefs.floatingButton(this)) {
            showButton();
            if (tucked && !Prefs.tuck(this)) untuck();
            if (buttonLp != null && buttonLp.width != buttonPx()) resizeButton(); // e.g. after Restore defaults
        } else {
            removeButton();
        }
    }

    private String kindLogged = "";

    /** The screen's lines as language-tagged pieces; notes in the log why a long paragraph got the Tagalog voice. */
    private List<TextPrep.Seg> prep(List<String> ls) {
        TextPrep.lastWhy = "";
        if (!pkg.isEmpty() && !pkg.equals(getPackageName())) Prefs.setLastApp(this, pkg);
        TextPrep.scope(pkg); // a story's voice carries on from page to page within the same app only
        if (!pkg.equals(kindLogged)) {
            kindLogged = pkg;
            Logs.d(this, "app " + pkg + ": " + (TextPrep.faithApp ? "religious (only God, Satan and demons have voices)" : "story (every character has a voice)"));
        }
        Bible.tagalogVerses = "fil".equals(Prefs.translateTo(this));
        List<TextPrep.Seg> out = TextPrep.prepare(ls, Prefs.skipTimestamps(this), Prefs.skipRefs(this), Prefs.readVerses(this));
        if (!TextPrep.lastWhy.isEmpty()) Logs.d(this, "read in Tagalog: " + TextPrep.lastWhy);
        if (!TextPrep.lastMood.isEmpty()) Logs.d(this, "kind of text: " + TextPrep.lastMood);
        if (!TextPrep.lastCast.isEmpty()) Logs.d(this, "story characters: " + TextPrep.lastCast);
        if (!TextPrep.lastBibleCast.isEmpty()) Logs.d(this, "Bible speakers: " + TextPrep.lastBibleCast);
        if (!TextPrep.lastRefLine.isEmpty()) Logs.d(this, "a line with Bible references that is read: " + TextPrep.lastRefLine);
        // Checks, so the log shows what went wrong without listening for it: what each reference was taken as, and the
        // words the voice may say wrong.
        synchronized (Bible.refNotes) {
            for (String n : Bible.refNotes) {
                Logs.d(this, "reference check: " + n);
                // A reference whose verses could not be read goes on the fault list too.
                if (n.endsWith("book not known") || n.endsWith("verses not found")) Faults.add(this, false, "a Bible reference was not read", n);
            }
        }
        String check = TextPrep.wordsToCheck(out);
        if (!check.isEmpty()) Logs.d(this, "words to listen for: " + check);
        // A page reading went on to by itself: a soft chime first, the way a radio drama marks a new chapter, so you know
        // without looking that the next one has begun (Settings, Reading: "A chime when the next page begins").
        if (turnedTo && !out.isEmpty() && out.get(0).sfx.isEmpty() && Prefs.flag(this, "chapter_chime", true)) {
            out.get(0).sfx = "chapter";
            Logs.d(this, "next page: a chime before it");
        }
        return out;
    }

    void readScreenSoon(long delayMs) {
        main.postDelayed(this::readScreen, delayMs);
    }

    /*
     * Asking the app on screen about its text is a call into that app, and Android makes the caller wait for
     * the answer: seconds while the app is busy (just after a page was flicked, say). Asked on ZYLENA's main
     * thread, that wait kept it from answering taps, and Android said "ZYLENA isn't responding". So the
     * questions go to the look thread, one at a time, and the answer comes back here.
     */
    private interface Question<T> {
        T ask();
    }

    private <T> void ask(Question<T> q, java.util.function.Consumer<T> then) {
        if (look == null) {
            then.accept(q.ask());
            return;
        }
        look.post(() -> {
            T a = null;
            try {
                a = q.ask();
            } catch (RuntimeException e) {
                Logs.d(this, "screen question failed: " + e);
            }
            final T answer = a;
            main.post(() -> then.accept(answer));
        });
    }

    /** The screen's text as read on the look thread. */
    private static final class Snap {
        String pkg;
        List<String> lines;
        List<Rect> rects;
        List<String> skipped;
        String scrollers; // debug mode: every scrolling area on screen
    }

    private Snap readSnap() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        Snap sn = new Snap();
        sn.pkg = String.valueOf(root.getPackageName());
        sn.lines = ScreenText.read(root, Prefs.wholePage(this), Prefs.skipButtons(this));
        if (Prefs.flag(this, "debug", false)) sn.scrollers = describeScrollers(root);
        sn.rects = ScreenText.lastRects;
        sn.skipped = ScreenText.lastSkipped;
        root.recycle();
        return sn;
    }

    /** Reads what is on screen now into lines/segs, asking on the look thread; then(false): no window to read. */
    private void snapshot(java.util.function.Consumer<Boolean> then) {
        ask(this::readSnap, sn -> then.accept(useSnap(sn)));
    }

    /** The same, waiting here for the answer (only where nothing else is going on). */
    private boolean snapshot() {
        return useSnap(readSnap());
    }

    private boolean useSnap(Snap sn) {
        if (sn == null) {
            Logs.d(this, "no active window to read");
            return false;
        }
        pkg = sn.pkg;
        lines = sn.lines;
        rects = sn.rects;
        fromPicture = false;
        segs = prep(lines);
        currentLine = -1;
        turnedFor = markedFirst = -1; // line numbers start over with every new read of the screen
        scanned = false;
        markedAlong = -1f;
        Logs.d(this, "screen " + pkg + ": " + lines.size() + " lines, " + segs.size() + " pieces, "
                + TextPrep.lastDropped + " timestamp lines skipped" + (TextPrep.lastVerseMode ? ", verse numbers skipped" : ""));
        if (!TextPrep.lastCodes.isEmpty()) Logs.d(this, "  left out as page numbers / book codes: " + TextPrep.lastCodes);
        if (Prefs.skipButtons(this) && !sn.skipped.isEmpty()) {
            Logs.d(this, "  left out as buttons: " + sn.skipped);
        }
        if (sn.scrollers != null) Logs.d(this, "  scrolling areas: " + sn.scrollers);
        // Debug mode: every line, so a missed or misread one can be found.
        int show = Prefs.flag(this, "debug", false) ? Math.min(120, lines.size()) : Math.min(6, lines.size());
        for (int i = 0; i < show; i++) {
            String l = lines.get(i);
            String codes = "";
            if (!l.isEmpty() && !Character.isLetter(l.charAt(0))) {
                // What a verse number really is in this app (superscript? special space?), for fixing readers.
                StringBuilder c = new StringBuilder(" [");
                for (int k = 0; k < Math.min(4, l.length()); k++) c.append(k > 0 ? " " : "").append(Integer.toHexString(l.charAt(k)));
                codes = c.append("]").toString();
            }
            Logs.d(this, "  line " + i + ": " + Logs.snip(l) + codes);
        }
        return true;
    }

    /** Opens an app (e.g. Sabbath School) and reads its first screen once it has drawn. */
    void openAndRead(android.content.Intent launch) {
        startActivity(launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        main.postDelayed(this::readScreen, 4500);
    }

    void readScreen() {
        readScreen(0);
    }

    private int readGen;

    private void readScreen(int tries) {
        int gen = tries == 0 ? ++readGen : readGen;
        if (tries == 0) {
            turnedTo = false;
            resumeNote = null;
            early = false;
            earlyRead = null;
            screenAsIs = false;
            main.removeCallbacks(earlyTurn);
        }
        pagesTurned = 0;
        lastAutoRead = System.currentTimeMillis();
        Speaker sp = Speaker.get(this);
        cancelScan();
        if (Prefs.wholePage(this)) {
            readWholePage(handled -> {
                if (!handled && gen == readGen) snapshot(ok -> {
                    if (gen == readGen) readScreenAsItIs(tries, ok);
                });
            });
        } else {
            snapshot(ok -> {
                if (gen == readGen) readScreenAsItIs(tries, ok);
            });
        }
    }

    private void readScreenAsItIs(int tries, boolean ok) {
        int gen = readGen;
        Speaker sp = Speaker.get(this);
        if (!ok || segs.isEmpty()) {
            // Some apps (EGW Writings) share a page's text only a moment after a reader first asks.
            if (tries < 3) {
                Logs.d(this, "no text yet, looking again");
                if (tries == 0) showBanner("Looking for the page's text\u2026");
                main.postDelayed(() -> {
                    if (gen == readGen && !sp.isSpeaking() && !scanning) readScreen(tries + 1);
                }, 700);
                return;
            }
            hideBanner();
            if (saveFor == readGen) {
                saveFor = -1;
                android.widget.Toast.makeText(this, "No text found on this screen to save.", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            if (PictureText.supported()) readPictureText();
            else sp.speakText("I can't find any text on this screen. It may be a picture or a video.");
            return;
        }
        withPictureWords(() -> {
            if (savingInstead()) return;
            int start = resumeLine();
            if (start > 0) Logs.d(this, "resuming at line " + start + ": " + Logs.snip(lines.get(start)));
            speakFrom(start);
            showResumeNote();
        });
    }

    private int pictureGen;

    /**
     * When the screen shows pictures, the words inside them are read too, each in its place among the
     * screen's own text (a poster between two paragraphs is read between them). Then go runs.
     */
    private void withPictureWords(Runnable go) {
        DisplayMetrics real = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(real);
        ask(() -> PictureText.hasPictures(getRootInActiveWindow(), real.widthPixels, real.heightPixels), has -> {
            if (has == null || !has) go.run();
            else withPictureWords(go, real);
        });
    }

    private void withPictureWords(Runnable go, DisplayMetrics real) {
        final int gen = ++pictureGen;
        final List<String> screenLines = lines;
        final List<Rect> screenRects = rects;
        Logs.d(this, "pictures on screen: looking for words in them");
        PictureText.read(this, (found, where, error) -> {
            if (gen != pictureGen || lines != screenLines) return; // stopped or read again meanwhile
            if (error == null && !found.isEmpty()) {
                PictureText.keepContent(getRootInActiveWindow(), found, where, real.widthPixels, real.heightPixels,
                        systemDimen("status_bar_height", 24), systemDimen("navigation_bar_height", 48), true);
            }
            if (error != null || found.isEmpty()) {
                Logs.d(this, "pictures: " + (error != null ? error : "no words in them"));
                go.run();
                return;
            }
            List<String> merged = new ArrayList<>(screenLines);
            List<Rect> mergedRects = new ArrayList<>();
            for (int i = 0; i < merged.size(); i++) mergedRects.add(i < screenRects.size() ? screenRects.get(i) : new Rect());
            for (int k = 0; k < found.size(); k++) {
                Rect r = where.get(k);
                int at = merged.size();
                for (int i = 0; i < merged.size(); i++) {
                    Rect o = mergedRects.get(i);
                    if (!o.isEmpty() && o.top > r.top) {
                        at = i;
                        break;
                    }
                }
                merged.add(at, found.get(k));
                mergedRects.add(at, r);
            }
            lines = merged;
            rects = mergedRects;
            fromPicture = true; // outline from the saved positions, which cover the picture's words too
            segs = prep(lines);
            Logs.d(this, "pictures: added " + found.size() + " blocks of words in their place");
            go.run();
        });
    }

    /** Reads the words inside pictures on screen (photos, posters, screenshots) with on-device text recognition. */
    void readPictureText() {
        hidePanel();
        Speaker.get(this).stop();
        Logs.d(this, "reading text in the picture");
        // Let the panel disappear before the screenshot.
        main.postDelayed(() -> PictureText.read(this, (found, where, error) -> {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (error == null && !found.isEmpty()) {
                DisplayMetrics real = new DisplayMetrics();
                wm.getDefaultDisplay().getRealMetrics(real);
                int before = found.size();
                PictureText.keepContent(root, found, where, real.widthPixels, real.heightPixels,
                        systemDimen("status_bar_height", 24), systemDimen("navigation_bar_height", 48), false);
                Logs.d(this, "picture text: kept " + found.size() + " of " + before + " blocks (names, times and labels left out)");
            }
            if (error != null || found.isEmpty()) {
                Logs.d(this, "picture text: " + (error != null ? error : "none found"));
                Speaker.get(this).speakText(error != null ? error : "I can't find any text on this screen, even in the pictures.");
                return;
            }
            if (root != null) pkg = String.valueOf(root.getPackageName());
            lines = found;
            rects = where;
            fromPicture = true;
            segs = prep(lines);
            Logs.d(this, "picture text: " + lines.size() + " blocks");
            speakFrom(0);
        }), 300);
    }

    /** The reading (readGen) whose text goes into an audio file once it is all found, instead of being read aloud; -1: none. */
    private int saveFor = -1;

    /**
     * Saves the whole chapter as one audio file in Downloads, as it would be heard: the whole page is gone through first (as when
     * reading), then every voice, the translation and the sound effects go into the file. Nothing is heard meanwhile.
     */
    private void saveAudio() {
        hidePanel();
        Speaker sp = Speaker.get(this);
        if (sp.isSaving()) {
            android.widget.Toast.makeText(this, "Already saving. Tap the button, then Stop, to cancel.", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        cancelScan();
        sp.stop();
        Logs.d(this, "save audio: getting the whole page first");
        showBanner("Getting the whole chapter for the audio file\u2026");
        Bible.newReading(); // (verses are read in full, as in a new reading)
        readScreen(0);
        saveFor = readGen;
    }

    /** The text was found for a reading that was asked to be saved: true when it goes to the file (and so is not read aloud). */
    private boolean savingInstead() {
        if (saveFor < 0 || saveFor != readGen) return false;
        saveFor = -1;
        if (segs.isEmpty()) return false;
        Speaker sp = Speaker.get(this);
        sp.setSaveProgress((at, of) -> {
            if (sp.isSaving()) showBanner("Saving audio: paragraph " + at + " of " + of + " (tap the button, then Stop, to cancel)");
        });
        Logs.d(this, "save audio: " + lines.size() + " paragraphs");
        showBanner("Saving audio\u2026");
        sp.saveAudio(segs, () -> {
            hideBanner();
            updateButtonIcon();
        });
        updateButtonIcon();
        return true;
    }

    // --------------------------------------------- highlight on the screen

    private int markFirst = -1, markLast = -1;
    private int markDx, markDy; // how far this phone shifts overlay windows; measured once, then corrected
    private boolean markMeasured;
    private long lastSwipe;

    /**
     * Turns the page like a reader would: when the paragraph about to be read is cut off at the bottom
     * (or too tall to fit), the page moves up so that paragraph's first line becomes the new top.
     * Only ever forward, so reading never jumps back. The swipe runs down the empty left margin
     * (touching words would select them) and holds still before lifting, so the page doesn't slide on.
     */
    /**
     * The part of the page where text can really be read: the scrolling area, minus the app's title bar
     * when the page runs underneath it (text under the bar counts as "on screen" but can't be seen).
     */
    private Rect readArea(AccessibilityNodeInfo root) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        Rect view = new Rect(0, 0, dm.widthPixels, dm.heightPixels);
        AccessibilityNodeInfo list = root == null ? null : textArea(root);
        if (list == null) return view;
        pageBounds(list, view);
        return visibleArea(root, list, view);
    }

    private int turnedFor = -1;
    private int markedFirst = -1;
    private float markAlong, markedAlong = -1f;
    private Rect markArea = new Rect(); // the paragraph the page was last turned for: once per paragraph

    /**
     * The whole paragraph being read stays visible. Cut off at the bottom: the page moves up so it starts
     * at the top. Cut off at the top: the page moves down to show its start. Taller than the screen: the
     * page follows the voice, showing the part being read, but never past the paragraph's end.
     * Checked when a paragraph (or a part of a long one) starts, not continuously.
     */
    private int checksFor = -1, checks;

    private void keepInView(AccessibilityNodeInfo root, Rect para, int paragraph) {
        if (android.os.Build.VERSION.SDK_INT < 26) return;
        if (paragraph != checksFor) {
            checksFor = paragraph;
            checks = 0;
        }
        if (++checks > 5) return; // give up on this paragraph rather than keep moving the page
        if (System.currentTimeMillis() - lastSwipe < 800) {
            // The page is still moving from the last scroll: look again once it has settled.
            main.postDelayed(() -> {
                markedFirst = -1;
                if (Speaker.get(this).isSpeaking() && markFirst >= 0) markOnScreen(markFirst, markLast);
            }, 850);
            return;
        }
        AccessibilityNodeInfo list = textArea(root);
        if (list == null) return;
        DisplayMetrics dm = getResources().getDisplayMetrics();
        Rect area = readArea(root);
        int top = area.top + Theme.dp(this, 10);
        int bottom = Math.min(area.bottom, dm.heightPixels) - Theme.dp(this, 10);
        int room = bottom - top;
        if (room <= 0) return;
        Rect listBox = new Rect();
        list.getBoundsInScreen(listBox);
        // Android reports only the visible part of a paragraph: one cut off at the top seems to start
        // exactly at the top edge of the list, so how much is hidden is unknown. Then scroll down in
        // steps and look again until its first line shows.
        boolean hiddenStart = markAlong == 0f && para.top <= Math.max(listBox.top, 0) + Theme.dp(this, 4)
                && para.top < top;
        int shift; // > 0 moves the text up, < 0 down
        if (hiddenStart) {
            shift = -room / 2;
        } else if (para.height() <= room) {
            if (para.top >= top && para.bottom <= bottom) return; // all of it is visible
            shift = para.top - top; // put its first line at the top: all of it fits
        } else if (markAlong == 0f) {
            if (para.top >= top && para.top <= top + Theme.dp(this, 24)) return; // starts at the top: fine
            shift = para.top - top; // a tall paragraph: begin with its first line at the top
        } else {
            // Further into a tall paragraph: show the part being read, but not beyond its end.
            int reading = para.top + (int) (markAlong * para.height()) - Theme.dp(this, 8);
            shift = Math.min(reading - top, para.bottom - bottom);
            if (shift <= 0) return;
        }
        int max = (int) (room * 0.9f);
        shift = Math.max(-max, Math.min(max, shift));
        Logs.t(this, "keep in view: paragraph " + paragraph + " at " + para.toShortString() + ", room " + top + "-"
                + bottom + ", along " + markAlong + ", check " + checks + ", shift " + shift);
        if (Math.abs(shift) < Theme.dp(this, 24)) return;

        if (fan != null || panel != null) return; // (not on top of the open shortcuts or controls: see swipe)
        // Down the empty left margin (touching words selects them); hold still before lifting so it stops.
        float x = swipeX(area);
        if (shift < 0) shift = Math.max(shift, -room / 2); // pulled down from below the middle (see swipe)
        float startY = shift > 0 ? bottom - Theme.dp(this, 6) : top + room * 0.45f;
        float endY = startY - shift;
        android.graphics.Path move = new android.graphics.Path();
        move.moveTo(x, startY);
        move.lineTo(x, endY);
        long ms = Math.max(300, Math.min(700, Math.abs(shift)));
        final android.accessibilityservice.GestureDescription.StrokeDescription drag =
                new android.accessibilityservice.GestureDescription.StrokeDescription(move, 0, ms, true);
        lastSwipe = System.currentTimeMillis();
        turnedFor = paragraph;
        boolean ok = dispatchGesture(new android.accessibilityservice.GestureDescription.Builder().addStroke(drag).build(),
                new GestureResultCallback() {
                    @Override
                    public void onCompleted(android.accessibilityservice.GestureDescription g) {
                        android.graphics.Path hold = new android.graphics.Path();
                        hold.moveTo(x, endY);
                        hold.lineTo(x, endY + 1);
                        dispatchGesture(new android.accessibilityservice.GestureDescription.Builder()
                                .addStroke(drag.continueStroke(hold, 0, 180, false)).build(), null, null);
                    }
                }, null);
        Logs.d(this, "keeping the whole paragraph visible: scroll " + shift + " px" + (hiddenStart ? " (start hidden, stepping)" : "")
                + (ok ? "" : ", refused"));
        // Look again once the page has stopped: a hidden start may need another step.
        main.postDelayed(() -> {
            if (Speaker.get(this).isSpeaking() && markFirst == paragraph) {
                markedFirst = -1;
                markOnScreen(markFirst, markLast);
            }
        }, 1000);
    }

    private boolean remarkPending;
    private List<AccessibilityNodeInfo> markNodes = new ArrayList<>();
    private java.util.Set<String> markWant = new java.util.HashSet<>();
    private final Rect lastMark = new Rect();

    /** Where the paragraph being read is right now (empty if it has scrolled away). */
    private Rect liveBounds() {
        return liveBounds(markNodes, markWant);
    }

    /** Asks the app where these nodes are now. Can take long while the app is busy: see follow. */
    private Rect liveBounds(List<AccessibilityNodeInfo> nodes, java.util.Set<String> want) {
        Rect all = new Rect(), one = new Rect();
        for (AccessibilityNodeInfo n : nodes) {
            // Lists reuse rows for other text when scrolling; only count the node while it still shows ours.
            if (!n.refresh() || !n.isVisibleToUser() || !want.contains(ScreenText.ownText(n))) continue;
            n.getBoundsInScreen(one);
            // The same text on a neighbouring page (to the side) or far below the screen is not this one.
            DisplayMetrics dm = getResources().getDisplayMetrics();
            if (one.right <= 0 || one.left >= dm.widthPixels || one.top >= dm.heightPixels) continue;
            if (!one.isEmpty()) all.union(one);
        }
        return all;
    }

    // Follows the paragraph frame by frame while reading, so the outline stays on the text while scrolling.
    private boolean tracking;
    private int idleFrames;
    private long lastFollow;
    private boolean looking; // a look is under way on the look thread
    private android.os.Handler look; // a thread of its own for asking the app where the text is
    private final android.view.Choreographer.FrameCallback follow = new android.view.Choreographer.FrameCallback() {
        @Override
        public void doFrame(long t) {
            if (!tracking) return;
            // A moment's silence between two pieces of speech is no reason to stop following the text.
            idleFrames = Speaker.get(ReaderService.this).isSpeaking() ? 0 : idleFrames + 1;
            if (markNodes.isEmpty() || idleFrames > 90) { // ~1.5 s
                tracking = false;
                return;
            }
            // About every 50 ms (each look asks the app): close enough to stay on the moving text, and it leaves
            // time for everything else, which on a slow phone was held up by a look every frame.
            if (t - lastFollow >= 45_000_000L && !looking) {
                lastFollow = t;
                if (look == null) {
                    Rect r = liveBounds();
                    if (!r.equals(lastMark)) placeMark(r);
                } else {
                    // Asked on the side: while the app is busy moving the page an answer can take seconds,
                    // and waiting here froze the outline and everything else until it came.
                    final List<AccessibilityNodeInfo> nodes = markNodes;
                    final java.util.Set<String> want = markWant;
                    looking = true;
                    look.post(() -> {
                        Rect r;
                        try {
                            r = liveBounds(nodes, want);
                        } catch (RuntimeException e) {
                            r = null; // the nodes were let go meanwhile
                        }
                        final Rect found = r;
                        main.post(() -> {
                            looking = false;
                            if (found != null && tracking && nodes == markNodes && !found.equals(lastMark)) placeMark(found);
                        });
                    });
                }
            }
            android.view.Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private void startTracking() {
        if (tracking) return;
        tracking = true;
        android.view.Choreographer.getInstance().postFrameCallback(follow);
    }

    private void releaseMarkNodes() {
        final List<AccessibilityNodeInfo> old = markNodes;
        markNodes = new ArrayList<>();
        // Let go of them on the look thread, after any look that may still be using them.
        if (look != null) look.post(() -> {
            for (AccessibilityNodeInfo n : old) n.recycle();
        });
        else for (AccessibilityNodeInfo n : old) n.recycle();
    }

    /** Moves the outline to r, hiding it while the text is off screen. */
    private void placeMark(Rect r) {
        lastMark.set(r);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        Rect v = new Rect(r);
        Rect clip = markArea.isEmpty() ? new Rect(0, 0, dm.widthPixels, dm.heightPixels) : markArea;
        if (v.isEmpty() || !v.intersect(clip)) {
            if (onScreenMark != null) onScreenMark.setVisibility(View.INVISIBLE);
            logMark(new Rect());
            return;
        }
        if (onScreenMark == null || markLp == null) return;
        logMark(v);
        int pad = Theme.dp(this, 4);
        markLp.width = v.width() + 2 * pad;
        markLp.height = v.height() + 2 * pad;
        markLp.x = v.left - pad - markDx;
        markLp.y = v.top - pad - markDy;
        onScreenMark.setVisibility(View.VISIBLE);
        try {
            wm.updateViewLayout(onScreenMark, markLp);
        } catch (Exception ignored) {
        }
    }
    private WindowManager.LayoutParams markLp;
    /** remark, reading the page afresh: Android's copy of it may still hold where the text was before a swipe. */
    private int freshWaits;
    private final Runnable remarkFresh = () -> {
        // (Not in a moment's silence between pieces: that would take the outline away. Try again shortly.)
        Speaker sp = Speaker.get(this);
        if (markFirst < 0 || !sp.isSpeaking()) {
            if (sp.isPaused() || freshWaits >= 8) return;
            freshWaits++;
            Logs.t(this, "outline refresh waits: " + (markFirst < 0 ? "no paragraph yet" : "between pieces"));
            main.postDelayed(this.remarkFresh, 120);
            return;
        }
        freshWaits = 0;
        if (android.os.Build.VERSION.SDK_INT >= 33) clearCache();
        this.remark.run();
    };

    private int settleGen, settleTicks, settleSame, settleY;

    /**
     * After a swipe: reads the page afresh and moves the outline every 150 ms until it has stayed in the
     * same place for 600 ms (the page has stopped), for up to 4.5 s.
     */
    private void settleOutline() {
        final int gen = ++settleGen;
        settleTicks = 0;
        settleSame = 0;
        settleY = Integer.MIN_VALUE;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (gen != settleGen || markFirst < 0 || Speaker.get(ReaderService.this).isPaused()) return;
                if (Speaker.get(ReaderService.this).isSpeaking()) {
                    // The follow asks the app on its own thread; keep it going and watch where the outline is.
                    if (markNodes.isEmpty()) markOnScreen(markFirst, markLast);
                    else startTracking();
                    int y = lastMark.isEmpty() ? Integer.MIN_VALUE : lastMark.top;
                    settleSame = y == settleY ? settleSame + 1 : 0;
                    settleY = y;
                }
                if (++settleTicks >= 30 || (settleSame >= 4 && settleTicks >= 8)) {
                    Logs.t(ReaderService.this, "outline settled after " + settleTicks + " looks");
                    return;
                }
                main.postDelayed(this, 150);
            }
        }, 60);
    }

    private volatile long remarkCost; // how long the last look for the paragraph took (on the look thread)
    private boolean slowNoted;

    private final Runnable remark = () -> {
        remarkPending = false;
        if (remarkCost > 400 && !slowNoted) {
            slowNoted = true;
            Logs.d(this, "finding the paragraph is slow here (" + remarkCost + " ms): looking less often");
        }
        if (markFirst >= 0 && Speaker.get(this).isSpeaking()) markOnScreen(markFirst, markLast);
        else unmarkOnScreen();
    };

    /**
     * A soft gold outline around the paragraph being read, over the app itself. The paragraph is looked up
     * where it is now (the page may have scrolled since it was read in), and the outline goes away when
     * that text isn't on screen, e.g. in another app or tab.
     */
    /** What a look for the paragraph found, on the look thread. */
    private static final class MarkLook {
        boolean samePage;
        Rect r = new Rect();
        Rect area = new Rect();
        List<AccessibilityNodeInfo> nodes = new ArrayList<>();
        java.util.Set<String> want = new java.util.HashSet<>();
        Boolean shown; // asked the app to bring it into view: did it?
    }

    private String lastParaLogged = "";
    private int markGen;
    private boolean markBusy, markAgain;

    private void markOnScreen(int first, int last) {
        markFirst = first;
        markLast = last;
        boolean follow = Prefs.wholePage(this);
        if ((!Prefs.highlight(this) && !follow) || panel != null) {
            unmarkOnScreen();
            return;
        }
        // One look at a time: asked again meanwhile, look once more when this one is back.
        if (markBusy) {
            markAgain = true;
            return;
        }
        markBusy = true;
        final int g = ++markGen;
        final boolean picture = fromPicture, sc = scanned, asIs = screenAsIs;
        final List<String> ls = lines;
        final List<Rect> rs = rects;
        final String p = pkg;
        // Only when a paragraph starts (not on every refresh while it is read): turning again
        // mid-paragraph pushed a long paragraph off the top.
        final boolean starts = first != markedFirst || markAlong != markedAlong;
        markedFirst = first;
        markedAlong = markAlong;
        ask(() -> {
            long t0 = android.os.SystemClock.uptimeMillis();
            MarkLook m = new MarkLook();
            AccessibilityNodeInfo root = getRootInActiveWindow();
            m.samePage = root != null && String.valueOf(root.getPackageName()).equals(p);
            if (m.samePage && picture) {
                // Text found in a screenshot has no live position; use where it was in the picture.
                for (int i = first; i <= last && i < rs.size(); i++) if (!rs.get(i).isEmpty()) m.r.union(rs.get(i));
            } else if (m.samePage) {
                for (int i = first; i <= last && i < ls.size(); i++) m.want.add(ls.get(i));
                m.nodes = ScreenText.find(root, m.want);
                m.r = liveBounds(m.nodes, m.want);
                // (Not on a screen read as it is: dragging its scrolling part moves the wrong content.)
                if (follow && !sc && !asIs && !m.r.isEmpty() && starts) keepInView(root, m.r, first);
                m.area = readArea(root);
                // (Not for a scanned page: putInView swipes it there, and the app's own scroll on top of that overshot.)
                if (m.r.isEmpty() && !m.nodes.isEmpty() && !sc) {
                    // The paragraph is further down the page: scroll it into view, like turning the page.
                    m.shown = m.nodes.get(0).performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
                }
            }
            remarkCost = android.os.SystemClock.uptimeMillis() - t0;
            return m;
        }, m -> {
            markBusy = false;
            if (m != null && g == markGen) showMark(first, last, m, picture);
            if (markAgain) {
                markAgain = false;
                if (markFirst >= 0 && Speaker.get(this).isSpeaking()) markOnScreen(markFirst, markLast);
            }
        });
    }

    private void showMark(int first, int last, MarkLook m, boolean picture) {
        if (markFirst != first) { // reading moved on meanwhile
            if (look != null) look.post(() -> {
                for (AccessibilityNodeInfo n : m.nodes) n.recycle();
            });
            return;
        }
        final List<AccessibilityNodeInfo> old = markNodes;
        markNodes = new ArrayList<>();
        if (look != null) look.post(() -> {
            for (AccessibilityNodeInfo n : old) n.recycle();
        });
        Rect r = m.r;
        if (m.samePage && !picture) {
            markWant = m.want;
            markNodes = m.nodes;
            String where = first + " at " + r.toShortString();
            if (!where.equals(lastParaLogged)) Logs.t(this, "paragraph " + where);
            lastParaLogged = where;
            markArea = m.area;
            if (m.shown != null) {
                Logs.d(this, "bringing the paragraph into view: " + (m.shown ? "ok" : "not possible"));
                if (m.shown) {
                    main.postDelayed(remark, 350);
                    remarkPending = true;
                }
            }
            startTracking();
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        Rect clip = picture || markArea.isEmpty() ? new Rect(0, 0, dm.widthPixels, dm.heightPixels) : markArea;
        if (r.isEmpty() || !r.intersect(clip)) {
            unmarkOnScreen();
            return;
        }
        if (!Prefs.highlight(this)) return; // only following the reading, no outline
        int pad = Theme.dp(this, 4);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(r.width() + 2 * pad, r.height() + 2 * pad,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = r.left - pad - markDx;
        lp.y = r.top - pad - markDy;
        try {
            if (onScreenMark == null) {
                View v = new View(this);
                GradientDrawable d = new GradientDrawable();
                d.setCornerRadius(Theme.dp(this, 8));
                d.setColor(0x1FF0D690);
                d.setStroke(Theme.dp(this, 2), 0xCCD6AD55);
                v.setBackground(d);
                wm.addView(v, lp);
                onScreenMark = v;
            } else {
                wm.updateViewLayout(onScreenMark, lp);
            }
            onScreenMark.setVisibility(View.VISIBLE);
            lastMark.set(r);
            markLp = lp;
            logMark(r);
            if (!markMeasured) measureMark();
        } catch (Exception e) {
            onScreenMark = null;
        }
    }

    private int calibTries, lastOffX = Integer.MIN_VALUE, lastOffY;

    /**
     * Some phones place overlays a little off (status bar, camera cutout). Measure where the outline
     * really landed, compared with where it was asked to go, and correct for it from now on. The page
     * may be moving meanwhile, so a value only counts when two looks agree and it is a small offset.
     */
    private void measureMark() {
        View v = onScreenMark;
        if (v == null || markMeasured || calibTries > 30) return;
        v.postDelayed(() -> {
            WindowManager.LayoutParams lp = markLp;
            if (v != onScreenMark || lp == null || !v.isAttachedToWindow() || markMeasured) return;
            int[] at = new int[2];
            v.getLocationOnScreen(at);
            int ox = at[0] - lp.x, oy = at[1] - lp.y;
            int limit = systemDimen("status_bar_height", 24) + Theme.dp(this, 16);
            calibTries++;
            if (Math.abs(ox) <= limit && Math.abs(oy) <= limit && ox == lastOffX && oy == lastOffY) {
                markDx = ox;
                markDy = oy;
                markMeasured = true;
                Logs.d(this, "outline offset " + markDx + "," + markDy);
                if (markDx != 0 || markDy != 0) markOnScreen(markFirst, markLast);
                return;
            }
            lastOffX = ox;
            lastOffY = oy;
            measureMark();
        }, 150);
    }

    private final Rect loggedMark = new Rect();

    /** For the emulator test: where the outline is (only when it moved). */
    private void logMark(Rect r) {
        if (!Logs.toLogcat || r.equals(loggedMark)) return;
        loggedMark.set(r);
        Logs.t(this, "mark " + (r.isEmpty() ? "hidden" : r.left + "," + r.top + "," + r.right + "," + r.bottom));
    }

    private void unmarkOnScreen() {
        if (onScreenMark != null) logMark(new Rect());
        if (onScreenMark == null) return;
        if (!Speaker.get(this).isSpeaking()) markFirst = markLast = -1;
        try {
            wm.removeView(onScreenMark);
        } catch (Exception ignored) {
        }
        onScreenMark = null;
        markLp = null;
        tracking = false;
        if (!Speaker.get(this).isSpeaking()) releaseMarkNodes();
    }


    // ------------------------------------------------- scan, then read the page

    /*
     * Android tells a screen reader only where the visible part of each paragraph is. So for a whole
     * page ZYLENA first scrolls through it once, top to bottom, and notes every paragraph's text and its
     * position on the whole page (each scroll's real distance is measured from paragraphs seen on
     * both screens). Back at the top it reads, and before each paragraph it knows exactly how far to
     * scroll so the whole paragraph is visible. At the end it turns to the next page and does the same;
     * with no next page it says so and stops.
     */

    private static final class Shot {
        final List<String> lines = new ArrayList<>(); // text inside the page's scrolling area
        final List<Rect> rects = new ArrayList<>();
        final Rect list = new Rect(); // the scrolling area on screen
        final Rect view = new Rect(); // the part of it where text can be seen: below a title bar, above the bottom
        int edge; // an edge this close to the view's border may be where the app clips the text, not its real end
        boolean atTop, atEnd; // can't scroll further up / down
        boolean noUp; // the app offers no "scroll up" right now (some apps never do)
    }

    private static final class Spot {
        int top = Integer.MIN_VALUE, bottom = Integer.MIN_VALUE; // exact, once an edge has been seen
        int minTop = Integer.MAX_VALUE, maxBottom = Integer.MIN_VALUE; // what showed of it, when an edge never did
        int step, seenTop; // the scan step it was first seen in, and where on that screen it was
    }

    private boolean scanning, scanned;
    private int scanGen; // bumped to cancel a scan in progress
    private int showGen; // bumped when another paragraph is being put in view
    private final List<String> scanOrder = new ArrayList<>();
    private final Map<String, Spot> spots = new HashMap<>();
    private int scanY, scanSteps, scanStuck, knownY;
    private String scanPkg = "";
    private volatile AccessibilityNodeInfo lastList;
    private int pageEndY; // how far the scanned page scrolls
    private volatile boolean upSeen;
    private long scanTime;

    /** The page's main scrolling area, also when it is already at the bottom (then it can't scroll down). */
    private static AccessibilityNodeInfo pageList(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo best = null;
        long bestArea = 0;
        java.util.ArrayDeque<AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
        todo.add(root);
        Rect r = new Rect();
        int visited = 0;
        while (!todo.isEmpty() && visited++ < 3000) {
            AccessibilityNodeInfo n = todo.poll();
            if (n.isVisibleToUser() && ScreenText.scrollsVertically(n) && (canScroll(n, true) || canScroll(n, false))) {
                n.getBoundsInScreen(r);
                long area = (long) r.width() * r.height();
                if (area > bestArea) {
                    bestArea = area;
                    best = n;
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) todo.add(c);
            }
        }
        return best;
    }

    private static boolean canScroll(AccessibilityNodeInfo n, boolean down) {
        List<AccessibilityNodeInfo.AccessibilityAction> a = n.getActionList();
        return down ? a.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
                || a.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN)
                : a.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
                || a.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP);
    }

    /** The app's own one-screen scroll, as a reader's "page up" (quick, no swiping). */
    private static boolean scrollUp(AccessibilityNodeInfo list) {
        if (list.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP)) {
            return list.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.getId());
        }
        return list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
    }

    private int systemDimen(String name, int fallbackDp) {
        int id = getResources().getIdentifier(name, "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : Theme.dp(this, fallbackDp);
    }

    /**
     * Where text in the scrolling area can really be seen. Many apps run the page under a see-through
     * title bar; its buttons and title are not part of the page, so text above their lower edge is
     * hidden. Likewise a player or bar at the bottom, and the phone's own status and navigation bars.
     */
    private Rect visibleArea(AccessibilityNodeInfo root, AccessibilityNodeInfo list, Rect lr) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        Rect v = new Rect(lr);
        Rect use = usableScreen();
        v.top = Math.max(v.top, use.top);
        v.bottom = Math.min(v.bottom, use.bottom);
        int barBottom = Integer.MIN_VALUE, bottomTop = Integer.MAX_VALUE;
        int topBand = lr.top + lr.height() * 3 / 10, bottomBand = lr.bottom - lr.height() * 3 / 10;
        java.util.ArrayDeque<AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
        todo.add(root);
        Rect b = new Rect();
        int visited = 0;
        while (!todo.isEmpty() && visited++ < 3000) {
            AccessibilityNodeInfo n = todo.poll();
            if (n.equals(list)) continue; // the page itself
            if (n.isVisibleToUser() && (!ScreenText.ownText(n).isEmpty() || n.isClickable())) {
                n.getBoundsInScreen(b);
                if (!b.isEmpty() && Rect.intersects(b, lr) && b.height() < lr.height() / 3) {
                    if (b.bottom <= topBand) barBottom = Math.max(barBottom, b.bottom);
                    else if (b.top >= bottomBand) bottomTop = Math.min(bottomTop, b.top);
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) todo.add(c);
            }
        }
        // Bar buttons are a little shorter than the bar they sit in.
        if (barBottom != Integer.MIN_VALUE) v.top = Math.max(v.top, barBottom + Theme.dp(this, 8));
        if (bottomTop != Integer.MAX_VALUE) v.bottom = Math.min(v.bottom, bottomTop - Theme.dp(this, 4));
        if (v.height() < lr.height() / 3) { // something odd: better the whole area than almost nothing
            v.set(lr);
            v.bottom = Math.min(v.bottom, dm.heightPixels);
        }
        return v;
    }

    /**
     * The screen without the phone's status bar and navigation (or gesture) bar, in screen coordinates.
     * Pages often run underneath them, but text there can't be read.
     */
    private final Rect lastUsable = new Rect();

    private Rect usableScreen() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            try {
                // The whole display with its bars (the "current" size may already leave the bar out).
                android.view.WindowMetrics m = wm.getMaximumWindowMetrics();
                Rect b = m.getBounds();
                android.graphics.Insets in = m.getWindowInsets().getInsets(
                        android.view.WindowInsets.Type.statusBars() | android.view.WindowInsets.Type.navigationBars());
                int most = Theme.dp(this, 64); // no bar is taller; anything more is a wrong answer
                Rect u = new Rect(b.left + Math.min(in.left, most), b.top + Math.min(in.top, most),
                        b.right - Math.min(in.right, most), b.bottom - Math.min(in.bottom, most));
                if (!u.equals(lastUsable)) {
                    lastUsable.set(u);
                    Logs.t(this, "screen " + b.toShortString() + ", bars " + in + ", usable " + u.toShortString());
                }
                if (u.height() > dm.heightPixels / 2) return u;
            } catch (Exception ignored) {
            }
        }
        // Older phones: the app area already ends above the navigation bar.
        return new Rect(0, systemDimen("status_bar_height", 24), dm.widthPixels, dm.heightPixels);
    }

    /**
     * Where the page's scrolling area is on screen. Some phones report it shorter than it is drawn
     * (the virtual test phone cut it 128 px above the gesture bar); its items show how far it reaches.
     */
    private void pageBounds(AccessibilityNodeInfo list, Rect out) {
        list.getBoundsInScreen(out);
        Rect c = new Rect();
        for (int i = 0; i < list.getChildCount(); i++) {
            AccessibilityNodeInfo ch = list.getChild(i);
            if (ch == null) continue;
            if (ch.isVisibleToUser()) {
                ch.getBoundsInScreen(c);
                if (!c.isEmpty() && c.left < out.right && c.right > out.left) out.bottom = Math.max(out.bottom, c.bottom);
            }
            ch.recycle();
        }
        Rect use = usableScreen();
        out.intersect(0, 0, Math.max(use.right, out.left + 1), Math.max(use.bottom, out.top + 1));
    }

    /** A shot of the page, taken on the look thread; use gets it here. */
    private void shootThen(java.util.function.Consumer<Shot> use) {
        ask(this::shoot, use);
    }

    /** A shot of the page being read; null if another app or tab is in front (then nothing is swiped). */
    private Shot shoot() {
        // Read the page as it is now: Android may still hold the text from before the last scroll.
        if (android.os.Build.VERSION.SDK_INT >= 33) clearCache();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        if (!pkg.isEmpty() && !String.valueOf(root.getPackageName()).equals(pkg)) return null;
        // The scrolling area that holds the text on screen; else the biggest one.
        AccessibilityNodeInfo list = textScroller(root);
        if (list == null) list = pageList(root);
        // Some apps stop offering any scroll at all at the page's end; the page itself is still there.
        if (list == null && lastList != null && lastList.refresh() && lastList.isVisibleToUser()) list = lastList;
        if (list == null) return null;
        lastList = list;
        Shot sh = new Shot();
        pageBounds(list, sh.list);
        sh.view.set(visibleArea(root, list, sh.list));
        sh.edge = Theme.dp(this, 8);
        // Only the page's own text: a title bar repeating the heading, or its buttons, are not part of it.
        List<String> ls = ScreenText.read(list, false, Prefs.skipButtons(this));
        List<Rect> rs = ScreenText.lastRects;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < ls.size(); i++) {
            Rect r = rs.get(i);
            if (r.isEmpty() || !Rect.intersects(r, sh.list)) continue;
            if (!seen.add(key(ls.get(i)))) continue; // the same text twice on one screen can't be told apart
            sh.lines.add(ls.get(i));
            sh.rects.add(r);
        }
        if (titleLook) {
            titleLook = false;
            addTitle(root, sh);
        }
        sh.noUp = !canScroll(list, false);
        if (!sh.noUp) upSeen = true;
        // An app that never offers "scroll up" (EGW Writings) can't say it is at the top; the page not moving does.
        sh.atTop = sh.noUp && upSeen;
        sh.atEnd = !canScroll(list, true);
        return sh;
    }

    private static boolean topSeen(Shot sh, Rect r) {
        return r.top > sh.view.top + sh.edge && r.top < sh.view.bottom;
    }

    /** The box reaches past the visible part: it is the paragraph's whole box, not cut to what shows. */
    private static boolean beyond(Shot sh, Rect r) {
        return r.top < sh.list.top - 2 || r.bottom > sh.list.bottom + 2;
    }

    private static boolean bottomSeen(Shot sh, Rect r) {
        return r.bottom < sh.view.bottom - sh.edge && r.bottom > sh.view.top;
    }

    /** The first look at a page, asked on the look thread. */
    private static final class FirstLook {
        String pkg;
        Shot shot;
        int allChars;
    }

    /** Starts reading a scrolling page: scan it first, then read. handled(false): this screen doesn't scroll. */
    private void readWholePage(java.util.function.Consumer<Boolean> handled) {
        final int asked = readGen; // tapped again meanwhile: this answer is old
        ask(() -> {
            AccessibilityNodeInfo front = getRootInActiveWindow();
            if (front == null) return null;
            FirstLook f = new FirstLook();
            f.pkg = String.valueOf(front.getPackageName());
            if (!pkg.equals(f.pkg)) lastList = null;
            pkg = f.pkg;
            f.shot = shoot();
            if (f.shot != null && !f.shot.lines.isEmpty()) {
                for (String l : ScreenText.read(front, false, Prefs.skipButtons(this))) f.allChars += l.length();
            }
            return f;
        }, f -> handled.accept(f != null && asked == readGen && startWholePage(f)));
    }

    private boolean startWholePage(FirstLook f) {
        Shot first = f.shot;
        if (first == null || first.lines.isEmpty()) {
            Logs.d(this, "whole page: no scrolling page here, reading the screen as it is");
            screenAsIs = true;
            return false;
        }
        Logs.t(this, "page area " + first.list.toShortString() + ", readable " + first.view.toShortString());
        if (first.noUp && first.atEnd) {
            screenAsIs = true;
            return false; // all of it is on screen already
        }
        // The page must hold most of the screen's words; otherwise read the screen as it is.
        int inPage = 0, all = f.allChars;
        for (String l : first.lines) inPage += l.length();
        if (inPage * 10 < all * 6) {
            Logs.d(this, "whole page: most of the text is outside the scrolling part, reading the screen as it is");
            screenAsIs = true;
            return false;
        }
        final int gen = ++scanGen;
        if (alreadyScanned(first)) {
            Logs.d(this, "whole page: this page was scanned already, reading");
            startScannedReading(gen, false);
            return true;
        }
        scanning = true;
        // The shown translation is off while the page is scanned (it covered the page and its language icon, and the
        // scan looked broken), and back on only when the reading starts (stopped before then: it stays off until a reading).
        if (overlay != null) overlay.pause();
        scanned = false;
        scanOrder.clear();
        spots.clear();
        scanY = 0;
        scanDoubt = false;
        knownY = 0;
        pageEndY = 0;
        upSeen = false;
        scanSteps = 0;
        scanStuck = 0;
        Logs.d(this, "whole page: scanning before reading in " + pkg);
        updateButtonIcon();
        showBanner("Scanning the page\u2026 please wait");
        toTop(gen, 0, () -> {
            titleLook = true;
            scanStep(gen, null);
        });
        return true;
    }

    /** The scan's first look, at the page's top: the chapter's title above the first paragraph is taken too. */
    private volatile boolean titleLook;

    /**
     * The chapter's title, shown above the first paragraph at the page's top but outside the text the scan reads (EGW Writings
     * puts it in the screen's header, apart from the chapter's text, and "The Plan of Salvation" could look like a button's
     * label): put first, so the title is heard and you know the next chapter has begun. Only plain text below the app's
     * title bar is taken, never a button; at most three lines.
     */
    private void addTitle(AccessibilityNodeInfo root, Shot sh) {
        int firstTop = Integer.MAX_VALUE;
        for (Rect r : sh.rects) if (r.top >= sh.view.top - 2) firstTop = Math.min(firstTop, r.top);
        if (firstTop == Integer.MAX_VALUE || firstTop < sh.view.top + Theme.dp(this, 16)) return;
        java.util.Set<String> have = new java.util.HashSet<>();
        for (String l : sh.lines) have.add(key(l));
        List<String> found = new ArrayList<>();
        List<Rect> where = new ArrayList<>();
        java.util.ArrayDeque<AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
        todo.add(root);
        Rect b = new Rect();
        int visited = 0;
        while (!todo.isEmpty() && visited++ < 3000) {
            AccessibilityNodeInfo n = todo.poll();
            if (!n.isVisibleToUser()) continue;
            n.getBoundsInScreen(b);
            String t = ScreenText.ownText(n).trim();
            if (!t.isEmpty() && !ScreenText.buttonClass(n) && b.top >= sh.view.top && b.bottom <= firstTop + Theme.dp(this, 4)
                    && b.left < sh.view.right && b.right > sh.view.left && b.width() >= sh.view.width() / 5 // (a count beside an icon, "1.2K", is narrow)
                    && t.length() >= 3 && t.length() <= 100 && t.chars().anyMatch(Character::isLetter)
                    && have.add(key(t))) {
                found.add(t);
                where.add(new Rect(b));
                continue; // (its children repeat it)
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) todo.add(c);
            }
        }
        if (found.isEmpty() || found.size() > 3) return; // more than that is not a title: a menu, a list
        // In order down the screen, before the page's own text.
        Integer[] idx = new Integer[found.size()];
        for (int i = 0; i < idx.length; i++) idx[i] = i;
        java.util.Arrays.sort(idx, (x, y) -> Integer.compare(where.get(x).top, where.get(y).top));
        for (int i = idx.length - 1; i >= 0; i--) {
            sh.lines.add(0, found.get(idx[i]));
            sh.rects.add(0, where.get(idx[i]));
        }
        Logs.d(this, "whole page: its title too: " + Logs.snip(String.join(" | ", found)));
    }

    /** Same app, and every paragraph on screen is one the last scan found: no need to scan again. */
    private boolean alreadyScanned(Shot sh) {
        if (spots.isEmpty() || !pkg.equals(scanPkg) || System.currentTimeMillis() - scanTime > 30 * 60_000L) return false;
        int known = 0;
        for (String l : sh.lines) {
            if (spots.containsKey(key(l))) known++;
            else if (l.length() >= 20) return false;
        }
        return known > 0;
    }

    /** The page is scanned and being put in place, the voice about to start: a tap on the button still means stop. */
    private boolean placing;

    private void cancelScan() {
        placing = false;
        goingUp = false;
        scanGen++;
        showGen++;
        if (scanning) Logs.d(this, "whole page: scan stopped");
        scanning = false;
        hideBanner();
        updateButtonIcon();
    }

    /**
     * Back to the top of the page with the app's own "scroll up", in quick succession: a new one before
     * the last has finished sliding makes most apps jump instead, so the top comes almost at once.
     * Then a look makes sure it really is the top before going on.
     */
    private void toTop(int gen, int n, Runnable then) {
        topJumped = false;
        toTop(gen, n, 0, then);
    }

    private String topSig = "";
    /** The scrolling area being scrolled up to the top, kept between quick scroll-ups. */
    private AccessibilityNodeInfo upList;
    /** The app itself leapt to its first row: the top is one quick check away, no flicking needed. */
    private boolean topJumped;

    /** The app's own leap to the first row (lists like Wattpad's): the top at once, without scrolling up. */
    private static boolean jumpToTop(AccessibilityNodeInfo list) {
        if (android.os.Build.VERSION.SDK_INT < 23) return false;
        if (!list.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_TO_POSITION)) return false;
        android.os.Bundle b = new android.os.Bundle();
        b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_ROW_INT, 0);
        b.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_COLUMN_INT, 0);
        return list.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_TO_POSITION.getId(), b);
    }

    /** The first words in the scrolling area, when they are above the screen: shown, so the page is at its top at once. */
    private static boolean showFirst(AccessibilityNodeInfo list) {
        AccessibilityNodeInfo first = firstText(list, 0);
        if (first == null || first.isVisibleToUser()) return false; // (on screen already, or a list that only holds what is shown)
        return first.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
    }

    /**
     * The page's first paragraph as the scan found it (a title, or the first verse on a Bible page without one), asked to show
     * itself when it is above the screen. The second one when the first is not in the scrolling part (a title fixed above it).
     */
    private boolean showTitle(AccessibilityNodeInfo list) {
        List<String> ls = lines;
        if (ls == null) return false;
        for (int k = 0; k < Math.min(2, ls.size()); k++) {
            java.util.Set<String> w = new java.util.HashSet<>();
            w.add(ls.get(k));
            List<AccessibilityNodeInfo> found = ScreenText.find(list, w);
            if (found.isEmpty()) continue;
            if (found.get(0).isVisibleToUser()) return false; // on screen already
            return found.get(0).performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
        }
        return false;
    }

    /**
     * The first paragraph the scan found (or the second: the first can be a title outside the scrolling area) shows in the upper
     * half of the scrolling area: the page is at its top (checkTop then makes sure from the picture). Looked for inside the
     * scrolling area only, so a title fixed above it, on screen all the time, is not taken for the top.
     */
    private boolean firstParagraphShows(AccessibilityNodeInfo root) {
        List<String> ls = lines;
        if (ls == null || ls.isEmpty()) return false;
        for (int k = 0; k < Math.min(2, ls.size()); k++) if (shows(root, ls.get(k))) return true;
        return false;
    }

    private boolean shows(AccessibilityNodeInfo root, String line) {
        String want = norm(line);
        if (want.length() < 6) return false;
        if (want.length() > 40) want = want.substring(0, 40);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        java.util.ArrayDeque<AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
        todo.add(root);
        Rect b = new Rect();
        int visited = 0;
        while (!todo.isEmpty() && visited++ < 3000) {
            AccessibilityNodeInfo n = todo.poll();
            String t = ScreenText.ownText(n);
            if (t.length() >= 6 && n.isVisibleToUser() && norm(t).startsWith(want)) {
                n.getBoundsInScreen(b);
                return b.top >= 0 && b.top < dm.heightPixels / 2;
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) todo.add(c);
            }
        }
        return false;
    }

    /** Letters and digits only, in lower case (the text as read and as on screen differ in spaces and marks). */
    private static String norm(String t) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isLetterOrDigit(c)) sb.append(Character.toLowerCase(c));
        }
        return sb.toString();
    }

    private static AccessibilityNodeInfo firstText(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 25) return null;
        CharSequence t = n.getText();
        if (depth > 0 && t != null && t.toString().trim().length() > 0) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo f = firstText(n.getChild(i), depth + 1);
            if (f != null) return f;
        }
        return null;
    }

    private void toTop(int gen, int n, int refused, Runnable then) {
        if (gen != scanGen) return;
        // 0: can't scroll up (or no page), 1: scrolled up, 2: the app refused this one
        ask(() -> {
            // (Fresh from the app only every few steps: on a long page, asking for all of it again at every scroll-up made each
            // one take more than a second.)
            if (android.os.Build.VERSION.SDK_INT >= 33 && n % 6 == 0) clearCache();
            AccessibilityNodeInfo root = getRootInActiveWindow();
            // The area that holds the text on screen; the biggest scrolling area may be another one (EGW). Between quick
            // scroll-ups the same area is used again (looking it up on a long page took most of a second each time).
            AccessibilityNodeInfo list = n > 0 && n % 6 != 0 && upList != null && upList.refresh() ? upList : null;
            if (list == null) list = root == null ? null : scrollerOfText(root, true);
            if (list == null && root != null && paragraphOnScreen(root, 60) == null) list = pageList(root);
            upList = list;
            if (list != null && (n == 0 || n % 20 == 0)) Logs.d(this, "whole page: going up in " + describe(list));
            // (An app that always says it can go further up would keep this going: 80 is plenty for a long page.)
            if (list == null || !canScroll(list, false) || n >= 80) return 0;
            // The app's own leap to its first row first: the top at once instead of scroll-up by scroll-up.
            if (n == 0 && jumpToTop(list)) return 3;
            // A page that holds all its text at once (EGW Writings' book view): its first paragraph is asked to show itself,
            // which brings the page to its top in one go.
            // (The page may stop short of its top after the leap, a long chapter in EGW Writings: asked again, twice at most,
            // rather than scrolled up step by step, which took 10 seconds there.)
            // After the scan the page's title (its first paragraph, as the scan found it) is asked for by its words: the first
            // words the app holds can be something else above it.
            if ((n == 0 || topJumped && n <= 2) && (scanned && showTitle(list) || showFirst(list))) return 3;
            // The page's first paragraph (as the scan found it) is on screen: that is the top, reading can start. On a long page
            // (EGW Writings, 191 paragraphs) each scroll-up took about a second, and after the leap to the top another 20
            // seconds went by scrolling up until the app stopped.
            if (scanned && (n < 4 || n % 3 == 0) && firstParagraphShows(list)) return 4; // (after this page's scan: before it, the lines are another page's)
            // Every few scroll-ups: the same paragraph in the same place means the page stopped moving (EGW
            // Writings kept saying "scroll up" at the top, and 80 scroll-ups held up reading for seconds).
            if (n % 6 == 0 && root != null) {
                AccessibilityNodeInfo para = paragraphOnScreen(root, 60);
                String sig = "";
                if (para != null) {
                    Rect b = new Rect();
                    para.getBoundsInScreen(b);
                    sig = b.top + "|" + ScreenText.ownText(para);
                }
                if (n > 0 && !sig.isEmpty() && sig.equals(topSig)) {
                    Logs.d(this, "whole page: the page stopped moving, that is the top");
                    return 0;
                }
                topSig = sig;
            }
            return scrollUp(list) ? 1 : 2;
        }, r -> toTopNext(gen, n, refused, r == null ? 0 : r, then));
    }

    private AccessibilityNodeInfo upText;

    /** Scroll-ups on the area that holds the text on screen until it can't go further. */
    private void upOnText(int gen, int n, int refused, Runnable then) {
        if (gen != scanGen) return;
        ask(() -> {
            // (The area found once is used again: looking it up on a long page took half a second before each scroll-up.)
            AccessibilityNodeInfo t = n > 0 && n % 8 != 0 && upText != null && upText.refresh() ? upText : null;
            if (t == null) {
                AccessibilityNodeInfo root = getRootInActiveWindow();
                t = root == null ? null : scrollerOfText(root, true);
            }
            upText = t;
            if (t == null || !canScroll(t, false) || n >= 80) return 0;
            return scrollUp(t) ? 1 : 2;
        }, r -> {
            if (gen != scanGen) return;
            int res = r == null ? 0 : r;
            if (res == 1) main.postDelayed(() -> upOnText(gen, n + 1, 0, then), 40);
            else if (res == 2 && refused < 4) main.postDelayed(() -> upOnText(gen, n + 1, refused + 1, then), 150);
            else {
                Logs.d(this, "whole page: " + n + " scroll-ups on the text's own area");
                main.postDelayed(then, 300);
            }
        });
    }

    /**
     * The scrolling area that holds the text being read: the nearest scrolling parent of a paragraph on
     * screen. (The biggest scrolling area can be another one: in EGW Writings the book's pages sit side by
     * side, and scrolling the biggest one moved nothing that could be seen.)
     */
    private AccessibilityNodeInfo textScroller(AccessibilityNodeInfo root) {
        return scrollerOfText(root, false);
    }

    /**
     * Starting from a paragraph on screen (not a title: EGW Writings' chapter title sits in a header that
     * scrolls with the whole screen), its nearest scrolling parent. up: the nearest one that can still
     * scroll up, so going to the top first scrolls the chapter itself, then the screen around it (which
     * opens the header again).
     */
    private AccessibilityNodeInfo scrollerOfText(AccessibilityNodeInfo root, boolean up) {
        // Only a real paragraph: with the page's text not there yet (EGW Writings, a moment after opening), a
        // short title led to a list of chapter names. Then the page's biggest scrolling area is used instead.
        AccessibilityNodeInfo para = paragraphOnScreen(root, 60);
        if (para == null) return null;
        AccessibilityNodeInfo p = para.getParent(), upOnly = null;
        for (int i = 0; p != null && i < 30; i++) {
            if (ScreenText.scrollsVertically(p)) {
                if (canScroll(p, !up)) return p;
                // EGW Writings: the chapter's WebView inside the screen's scroller can say it goes only up. Taking
                // it made the scan think the page ended after one step, leaving the last paragraphs out.
                if (upOnly == null && !up && canScroll(p, false)) upOnly = p;
            }
            p = p.getParent();
        }
        return upOnly;
    }

    /** The first text on screen at least this long, fully within the screen's width. */
    private AccessibilityNodeInfo paragraphOnScreen(AccessibilityNodeInfo root, int minChars) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        java.util.ArrayDeque<AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
        todo.add(root);
        Rect b = new Rect();
        int visited = 0;
        while (!todo.isEmpty() && visited++ < 3000) {
            AccessibilityNodeInfo n = todo.poll();
            if (n.isVisibleToUser() && ScreenText.ownText(n).length() >= minChars) {
                n.getBoundsInScreen(b);
                if (b.left >= 0 && b.right <= dm.widthPixels && b.bottom > 0 && b.top < dm.heightPixels) return n;
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) todo.add(c);
            }
        }
        return null;
    }

    /** The scrolling area of the text on screen, else the biggest one. */
    private AccessibilityNodeInfo textArea(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo t = textScroller(root);
        return t != null ? t : pageList(root);
    }

    private String describe(AccessibilityNodeInfo n) {
        Rect b = new Rect();
        n.getBoundsInScreen(b);
        String id = n.getViewIdResourceName();
        return n.getClassName() + (id == null ? "" : " " + id.replaceAll(".*/", "")) + " " + b.toShortString()
                + (canScroll(n, false) ? " up" : "") + (canScroll(n, true) ? " down" : "") + (n.isVisibleToUser() ? "" : " hidden");
    }

    /** Every scrolling area on screen, for the log. */
    private String describeScrollers(AccessibilityNodeInfo root) {
        StringBuilder sb = new StringBuilder();
        java.util.ArrayDeque<AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
        todo.add(root);
        int visited = 0, found = 0;
        while (!todo.isEmpty() && visited++ < 3000 && found < 10) {
            AccessibilityNodeInfo n = todo.poll();
            if (n.isScrollable()) {
                found++;
                sb.append(found == 1 ? "" : "; ").append(describe(n));
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) todo.add(c);
            }
        }
        AccessibilityNodeInfo t = textScroller(root), p = pageList(root);
        sb.append(" | text's own: ").append(t == null ? "none" : describe(t)).append(" | biggest: ").append(p == null ? "none" : describe(p));
        return sb.toString();
    }

    private void toTopNext(int gen, int n, int refused, int result, Runnable then) {
        if (gen != scanGen) return;
        if (result == 4) {
            Logs.d(this, "whole page: the first paragraph is on screen" + (n > 0 ? " after " + n + " scroll-ups" : "") + ", reading");
            main.postDelayed(() -> checkTop(gen, 0, then), 120);
            return;
        }
        if (result == 3) {
            Logs.d(this, "whole page: jumped straight to the top" + (topJumped ? " (again)" : ""));
            topJumped = true;
            main.postDelayed(() -> toTop(gen, n + 1, 0, then), 350);
            return;
        }
        boolean more = result != 0;
        if (result == 2) {
            // Busy with the last one: that is not the top. Try again a moment later, a few times.
            if (refused < 4) {
                main.postDelayed(() -> toTop(gen, n + 1, refused + 1, then), 150);
                return;
            }
            more = false;
        }
        if (!more) {
            if (topJumped) {
                // After the leap no flicking back: one check that the top is really there, then read.
                main.postDelayed(() -> checkTop(gen, 0, then), 120);
                return;
            }
            if (n == 0) {
                swipeToTop(gen, 0, 0, null, () -> checkTop(gen, 0, then)); // no quick "scroll up" here: flick back by finger
                return;
            }
            Logs.d(this, "whole page: back at the top after " + n + " scroll-ups");
            // The app's scroll-up stops at the text's top; a header above it that folds away (EGW Writings'
            // book title) only opens again when the finger pulls the page down, so flick once more.
            main.postDelayed(() -> swipeToTop(gen, 0, 0, null, () -> checkTop(gen, 0, then)), 250);
            return;
        }
        main.postDelayed(() -> toTop(gen, n + 1, 0, then), 40);
    }

    /**
     * Flicks the page down until it stops moving: the top. (Overshooting doesn't matter there.) It must stay
     * still twice in a row: an app can ignore a single flick, and the page then looks as if it were at the top.
     */
    private void swipeToTop(int gen, int n, int still, Shot prev, Runnable then) {
        if (gen != scanGen) return;
        shootThen(sh -> swipeToTop(gen, n, still, prev, sh, then));
    }

    private void swipeToTop(int gen, int n, int still, Shot prev, Shot sh, Runnable then) {
        if (gen != scanGen) return;
        // ("Can't scroll up" isn't trusted here: EGW Writings stops offering it far from the top.)
        boolean top = sh == null || n >= 40;
        int nowStill = still;
        if (!top && prev != null) {
            Integer moved = movedBy(prev, sh);
            nowStill = moved != null && Math.abs(moved) < Theme.dp(this, 4) ? still + 1 : 0;
            top = nowStill >= 2;
        }
        if (top) {
            if (n > 0) Logs.d(this, "whole page: back at the top after " + n + " swipes");
            main.postDelayed(() -> {
                if (gen == scanGen) then.run();
            }, n == 0 ? 0 : 150);
            return;
        }
        final int s2 = nowStill;
        // The app's own "scroll up" (a pulled-down finger could land on a header picture and open it).
        scrollPage(false, ok -> {
            if (gen != scanGen) return;
            if (!ok) {
                if (n > 0) Logs.d(this, "whole page: back at the top after " + n + " scroll-ups");
                then.run();
                return;
            }
            main.postDelayed(() -> swipeToTop(gen, n + 1, s2, sh, then), 300);
        });
    }

    /**
     * Before reading from the top: where the scan says the page is now. Not at the top (the app stopped
     * short), then flick on up, twice at most.
     */
    private void checkTop(int gen, int tries, Runnable then) {
        if (gen != scanGen) return;
        if (spots.isEmpty()) {
            checkTop(gen, tries, null, then);
            return;
        }
        shootThen(sh -> checkTop(gen, tries, sh, then));
    }

    private void checkTop(int gen, int tries, Shot sh, Runnable then) {
        if (gen != scanGen) return;
        Integer y = sh == null ? null : pageY(sh);
        if (y != null && y > Theme.dp(this, 24) && tries < 3) {
            Logs.d(this, "whole page: not at the top yet (" + y + " px down), going on up");
            if (tries == 0) {
                // What scrolls on this screen, for the log, then scroll-ups on the area that holds the text.
                ask(() -> {
                    AccessibilityNodeInfo root = getRootInActiveWindow();
                    return root == null ? "no window" : describeScrollers(root);
                }, d -> Logs.d(this, "whole page: scrolling areas here: " + d));
                upOnText(gen, 0, 0, () -> checkTop(gen, tries + 1, then));
            } else {
                swipeToTop(gen, 0, 0, null, () -> checkTop(gen, tries + 1, then));
            }
            return;
        }
        knownY = y != null ? y : 0;
        then.run();
    }

    private void scanStep(int gen, Shot prev) {
        scanStep(gen, prev, null, 0);
    }

    /**
     * One scan step. The page is measured once two looks in a row agree: at the page's end it stretches and
     * springs back after the swipe, and a look during that made the page seem hundreds of pixels longer.
     */
    private void scanStep(int gen, Shot prev, Shot before, int looks) {
        if (gen != scanGen) return;
        // With no shot: is the same app still in front (then it stopped answering) or another one?
        ask(() -> {
            Shot s1 = shoot();
            if (s1 != null) return new Object[]{s1, false};
            AccessibilityNodeInfo r = getRootInActiveWindow();
            return new Object[]{null, r != null && String.valueOf(r.getPackageName()).equals(pkg)};
        }, a -> scanStep(gen, prev, before, looks, a == null ? null : (Shot) a[0], a != null && (Boolean) a[1]));
    }

    private void scanStep(int gen, Shot prev, Shot before, int looks, Shot sh, boolean samePage) {
        if (gen != scanGen) return;
        if (prev != null && sh != null && looks < 6 && (before == null || !sh.lines.equals(before.lines) || !sh.rects.equals(before.rects))) {
            main.postDelayed(() -> scanStep(gen, prev, sh, looks + 1), 90);
            return;
        }
        if (sh == null) {
            if (samePage && !scanOrder.isEmpty()) {
                Logs.d(this, "whole page: the page stopped answering, reading what was found");
                endScan(gen);
            } else {
                Logs.d(this, "whole page: another app or screen came up");
                cancelScan();
            }
            return;
        }
        if (prev != null) {
            Integer moved = movedBy(prev, sh);
            Integer told = scrolledBy;
            if (moved == null && told != null && told != 0) {
                moved = told; // the page said how far it scrolled
            } else if (moved == null) {
                // Nothing seen on both screens: the size of the step asked for.
                moved = lastScrollAsked;
                Logs.d(this, "whole page: step " + scanSteps + " not measured, taking " + moved + " px");
            }
            // Scrolling down must move the page down, by no more than the step asked (plus a little). A step that
            // measured otherwise (EGW Writings once gave -28 px for a whole chapter) is not believed: the
            // page's own report is used, else what shows of the page; and the paragraphs then keep the order
            // they were found in (the page is scrolled down from its top, so that is the reading order).
            int measuredMove = moved;
            int cap = Math.max(Math.abs(lastScrollAsked), sh.view.height()) * 12 / 10 + Theme.dp(this, 24);
            if (lastScrollAsked > 0 && (moved < 0 || moved > cap)) {
                int guess = told != null && told > 0 && told <= cap ? told : Math.min(lastScrollAsked, sh.view.height());
                Logs.d(this, "whole page: step " + scanSteps + " measured " + measuredMove + " px, not believable, taking " + guess + " px");
                moved = guess;
                scanDoubt = true;
            }
            Logs.t(this, "scan step " + scanSteps + ": moved " + moved + " (measured " + measuredMove + ", told " + told
                    + ", asked " + lastScrollAsked + "), " + sh.lines.size() + " lines, view " + sh.view.toShortString());
            scanY += moved;
            scanStuck = Math.abs(moved) < Theme.dp(this, 4) ? scanStuck + 1 : 0;
        }
        note(sh);
        scanSteps++;
        showBanner("Scanning the page\u2026 " + scanOrder.size() + " paragraphs so far");
        if (sh.atEnd || scanStuck >= 2 || scanSteps > 80) {
            endScan(gen);
            return;
        }
        // The app's own "scroll down", never a finger: a touch on the page can land on something that opens
        // (EGW Writings' book cover opens the chapter list).
        scrollPage(true, ok -> {
            if (gen != scanGen) return;
            if (!ok) {
                Logs.d(this, "whole page: the page scrolls no further");
                endScan(gen);
                return;
            }
            main.postDelayed(() -> scanStep(gen, sh), 250);
        });
    }

    /** Sum of the page's own reports of how far it scrolled, since the last scrollPage (null: none came). */
    private volatile Integer scrolledBy;

    /**
     * The app's own one-screen scroll on the area that holds the text (no touch on the screen). ok: false
     * when it can't scroll that way. Sets lastScrollAsked to the area's height, the usual size of the step.
     */
    private void scrollPage(boolean down, java.util.function.Consumer<Boolean> done) {
        ask(() -> {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return false;
            AccessibilityNodeInfo t = scrollerOfText(root, !down);
            if (t == null && paragraphOnScreen(root, 60) == null) t = pageList(root);
            if (t == null || !canScroll(t, down)) return false;
            Rect b = new Rect();
            t.getBoundsInScreen(b);
            lastScrollAsked = down ? b.height() : -b.height();
            scrolledBy = null;
            lastSwipe = System.currentTimeMillis();
            return down ? scrollDown(t) : scrollUp(t);
        }, ok -> done.accept(ok != null && ok));
    }

    private static boolean scrollDown(AccessibilityNodeInfo list) {
        if (list.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN)) {
            return list.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId());
        }
        return list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
    }

    private void endScan(int gen) {
        Logs.d(this, "whole page: " + scanOrder.size() + " paragraphs, " + scanY + " px long, " + scanSteps + " steps");
        scanPkg = pkg;
        knownY = scanY; // where the page is now, if the next screen can't be measured
        pageEndY = scanY;
        scanTime = System.currentTimeMillis();
        startScannedReading(gen, true);
    }

    private int lastScrollAsked;
    private boolean scanDoubt;

    /** How far the page really moved between two shots, from paragraphs whose edge shows on both. */
    private Integer movedBy(Shot a, Shot b) {
        List<Integer> d = new ArrayList<>();
        for (int i = 0; i < b.lines.size(); i++) {
            int j = a.lines.indexOf(b.lines.get(i));
            if (j < 0) continue;
            Rect ra = a.rects.get(j), rb = b.rects.get(i);
            if (topSeen(a, ra) && topSeen(b, rb)) d.add(ra.top - rb.top);
            else if (bottomSeen(a, ra) && bottomSeen(b, rb)) d.add(ra.bottom - rb.bottom);
            else if (Math.abs(ra.height() - rb.height()) <= 2 && (beyond(a, ra) || beyond(b, rb))) d.add(ra.top - rb.top);
        }
        if (d.isEmpty()) return null;
        java.util.Collections.sort(d);
        return d.get(d.size() / 2); // the middle one: a paragraph that moved on its own doesn't count
    }

    /** Records where each paragraph on screen sits on the whole page. */
    private void note(Shot sh) {
        for (int i = 0; i < sh.lines.size(); i++) {
            Rect r = sh.rects.get(i);
            String k = key(sh.lines.get(i));
            Spot sp = spots.get(k);
            if (sp == null) {
                sp = new Spot();
                sp.step = scanSteps;
                sp.seenTop = r.top;
                spots.put(k, sp);
                scanOrder.add(sh.lines.get(i));
            }
            int top = scanY + r.top, bottom = scanY + r.bottom; // page position = scroll + place on screen
            if (topSeen(sh, r)) sp.top = top;
            if (bottomSeen(sh, r)) sp.bottom = bottom;
            sp.minTop = Math.min(sp.minTop, top);
            sp.maxBottom = Math.max(sp.maxBottom, bottom);
        }
    }

    private int topOf(String line) {
        Spot sp = spots.get(key(line));
        if (sp == null) return 0;
        return sp.top != Integer.MIN_VALUE ? sp.top : sp.minTop == Integer.MAX_VALUE ? 0 : sp.minTop;
    }

    private int bottomOf(String line) {
        Spot sp = spots.get(key(line));
        if (sp == null) return 0;
        if (sp.bottom != Integer.MIN_VALUE) return sp.bottom;
        return Math.max(sp.maxBottom, topOf(line) + Theme.dp(this, 24));
    }

    /**
     * After the scan (or straight away for a page scanned before): the page's paragraphs in order, then
     * reading from the top, or from where the reading stopped last time. back = go to the top first.
     */
    private void startScannedReading(int gen, boolean back) {
        if (gen != scanGen) return;
        scanning = false;
        if (scanOrder.isEmpty()) {
            hideBanner();
            updateButtonIcon();
            return;
        }
        List<String> ordered = new ArrayList<>(scanOrder);
        // (Stable sort; after a step that couldn't be measured the order found is kept as it is.)
        // The order is the order the page was met in: screen by screen, and on one screen by where each paragraph sat there.
        // (Not by each paragraph's place on the whole page: one scan whose first step was measured off, because the page
        // was still settling after the jump to the top, put "Hello?" and the first paragraphs out of order.)
        if (!scanDoubt) ordered.sort((x, y) -> {
            Spot a = spots.get(key(x)), b = spots.get(key(y));
            if (a == null || b == null) return Integer.compare(topOf(x), topOf(y));
            return a.step != b.step ? Integer.compare(a.step, b.step) : Integer.compare(a.seenTop, b.seenTop);
        });
        lines = ordered;
        rects = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) rects.add(new Rect());
        fromPicture = false;
        long prepAt = android.os.SystemClock.uptimeMillis();
        segs = prep(lines);
        Logs.d(this, "whole page: prepared in " + (android.os.SystemClock.uptimeMillis() - prepAt) + " ms");
        scanned = true;
        currentLine = -1;
        if (savingInstead()) {
            placing = false;
            return;
        }
        if (segs.isEmpty()) {
            hideBanner();
            updateButtonIcon();
            finishScannedPage();
            return;
        }
        long resumeAt = android.os.SystemClock.uptimeMillis();
        int start = resumeLine();
        List<TextPrep.Seg> from = segsFrom(start);
        long tookMs = android.os.SystemClock.uptimeMillis() - resumeAt;
        if (tookMs > 300) Logs.d(this, "whole page: finding where to start took " + tookMs + " ms");
        Logs.d(this, "whole page: reading " + lines.size() + " paragraphs" + (start > 0 ? ", from paragraph " + start : ""));
        // The first paragraphs' translation is asked for now, while the page goes back to the top (it took 4 seconds more after).
        Speaker.get(this).warm(from);
        startPage();
        turnedFor = markedFirst = -1;
        markedAlong = -1f;
        placing = true;
        goingUp = false;
        Runnable read = () -> {
            placing = false;
            if (gen != scanGen) return;
            translationBack();
            hideBanner();
            showResumeNote();
            // The first paragraph is already in place, before the voice starts.
            held(() -> {
                if (gen == scanGen) Speaker.get(this).speak(from, true);
            }, from);
        };
        TextPrep.Seg first = from.get(0);
        Runnable place = () -> {
            if (gen == scanGen) putInView(first.line, first.lastLine, 0f, true, read);
        };
        // From the top: the app's quick "scroll up" first. From further down: go straight there.
        showBanner(back && start == 0 ? "Scanned. Going back to the top\u2026" : "Going to where you stopped\u2026");
        boolean atOnce = scanSteps >= 4 && !early && Prefs.flag(this, "read_at_once", false) && !Prefs.testMode(this);
        // (start == 0: from the beginning, even when the page's first lines are not read, like a title that is skipped.)
        if (back && start == 0 && atOnce) {
            // A long page takes many seconds to scroll back up: the voice starts now, and the page and the
            // outline catch up with it once the top is reached.
            Logs.d(this, "whole page: a long page, reading starts while it goes back to the top");
            placing = false;
            goingUp = true;
            upFirst = upLast = -1;
            hideBanner();
            translationBack();
            Speaker.get(this).speak(from, true);
            toTop(gen, 0, () -> {
                goingUp = false;
                if (gen != scanGen || !Speaker.get(this).isSpeaking()) return;
                if (upFirst >= 0) showLine(upFirst, upLast);
            });
        } else if (atOnce) {
            // Going on from further down a long page: the voice starts, and the page is brought there meanwhile.
            Logs.d(this, "whole page: a long page, reading starts while it goes to the paragraph");
            placing = false;
            hideBanner();
            showResumeNote();
            translationBack();
            Speaker.get(this).speak(from, true);
        } else if (back && start == 0) toTop(gen, 0, place);
        else place.run();
    }

    private List<TextPrep.Seg> segsFrom(int line) {
        List<TextPrep.Seg> from = new ArrayList<>();
        for (TextPrep.Seg sg : segs) if (sg.lastLine >= line) from.add(sg);
        return from.isEmpty() ? segs : from;
    }

    /** Where the page is scrolled to now, from the paragraphs whose edge is on screen; null if none is. */
    private Integer pageY(Shot sh) {
        List<Integer> ys = new ArrayList<>();
        for (int i = 0; i < sh.lines.size(); i++) {
            Spot sp = spots.get(key(sh.lines.get(i)));
            if (sp == null) continue;
            Rect r = sh.rects.get(i);
            if (sp.top != Integer.MIN_VALUE && topSeen(sh, r)) ys.add(sp.top - r.top);
            else if (sp.bottom != Integer.MIN_VALUE && bottomSeen(sh, r)) ys.add(sp.bottom - r.bottom);
        }
        if (ys.isEmpty()) return null;
        java.util.Collections.sort(ys);
        return knownY = ys.get(ys.size() / 2);
    }

    /**
     * Before a paragraph (or the next part of a long one) is read: scroll so all of it is visible,
     * below the app's title bar. Far away (reading resumed further down): several swipes. Measures
     * again after each move and corrects, a few times at most. early = before the voice starts.
     */
    private void putInView(int first, int last, float along, boolean early, Runnable then) {
        int g = ++showGen;
        showStep(g, first, last, along, early, 0, 0, Integer.MIN_VALUE, then);
    }

    private void showStep(int g, int first, int last, float along, boolean early, int steps, int fixes, int lastY, Runnable then) {
        // The first look is at a page at rest; after one of our swipes, wait until the app has caught up.
        if (steps == 0) {
            if (g != showGen) return;
            shootThen(sh -> place(g, sh, first, last, along, early, steps, fixes, lastY, then));
        }
        else settled(g, null, 0, sh -> place(g, sh, first, last, along, early, steps, fixes, lastY, then));
    }

    /** A look at the page once two looks in a row agree: the page has stopped and the app has caught up. */
    private void settled(int g, Shot before, int tries, java.util.function.Consumer<Shot> use) {
        if (g != showGen) return;
        shootThen(sh -> settled(g, before, tries, sh, use));
    }

    private void settled(int g, Shot before, int tries, Shot sh, java.util.function.Consumer<Shot> use) {
        if (g != showGen) return;
        if (sh == null || tries >= 2 || (before != null && sh.lines.equals(before.lines) && sh.rects.equals(before.rects))) {
            use.accept(sh);
            return;
        }
        main.postDelayed(() -> settled(g, sh, tries + 1, use), 120);
    }

    private void place(int g, Shot sh, int first, int last, float along, boolean early, int steps, int fixes, int lastY, Runnable then) {
        if (g != showGen) return; // another paragraph took over
        if (!(early || Speaker.get(this).isSpeaking()) || steps > 40 || fixes > 3) sh = null;
        if (sh == null) {
            then.run();
            return;
        }
        Integer measured = pageY(sh);
        int y = measured != null ? measured : knownY;
        if (measured != null && lastY != Integer.MIN_VALUE && Math.abs(y - lastY) < Theme.dp(this, 4)) {
            Logs.t(this, "place " + first + ": page didn't move (y " + y + ")");
            then.run(); // the last swipe didn't move the page: it is as far as it goes
            return;
        }
        int top = topOf(lines.get(first)), bottom = bottomOf(lines.get(Math.min(last, lines.size() - 1)));
        // Placed a little further in than the edge margin, so the paragraph's own edge counts as seen next time.
        int viewTop = sh.view.top + Theme.dp(this, 12);
        int viewBottom = sh.view.bottom - Theme.dp(this, 12);
        int room = viewBottom - viewTop;
        int visTop = top - y, visBottom = bottom - y;
        // Already on screen: where it really is counts, not the scan's estimate (a little off after long paragraphs).
        int li = sh.lines.indexOf(lines.get(first));
        if (li >= 0) {
            Rect r = sh.rects.get(li);
            if (topSeen(sh, r)) {
                visTop = r.top;
                visBottom = r.top + (bottom - top);
            } else if (first == last && bottomSeen(sh, r)) {
                visBottom = r.bottom;
                visTop = r.bottom - (bottom - top);
                // Its top is still hidden above: the scan's height can be short (the paragraph was cut by the screen's edge
                // when it was measured), so it is taken to start at least a third of a screen higher. The page goes past it,
                // and the next look, with its top in sight, puts it in place. (Going back a paragraph to continue left one
                // with its first lines under the title bar.)
                if (bottom - top <= room && r.top <= sh.view.top + Theme.dp(this, 4)) visTop = Math.min(visTop, r.top - room / 3);
            }
        }
        int move;
        if (bottom - top <= room) {
            if (visTop >= viewTop && visBottom <= viewBottom) {
                then.run();
                return;
            }
            move = visTop - viewTop; // its first line just under the title bar: all of it fits
        } else if (along <= 0f) {
            move = visTop - viewTop; // too tall: start with its first line
        } else {
            // Further into a tall paragraph: keep the part being read in view, never past the paragraph's end.
            int reading = visTop + (int) (along * (bottom - top));
            if (reading >= viewTop && reading <= viewTop + room * 2 / 3) {
                then.run();
                return;
            }
            move = Math.min(reading - viewTop - Theme.dp(this, 8), visBottom - viewBottom);
        }
        // A small move is skipped only when the paragraph is fully visible anyway; a hidden edge always moves.
        // (Only for a paragraph that fits: a taller one always has a hidden part.)
        boolean hidden = bottom - top <= room && (visTop < sh.view.top || visBottom > sh.view.bottom);
        // "Can't scroll up" only counts when the scan agrees the page is near its top (EGW says it far down).
        boolean atTop = sh.atTop && (measured == null || y < Theme.dp(this, 24));
        if ((!hidden && Math.abs(move) < Theme.dp(this, 10)) || move == 0 || (move > 0 && sh.atEnd) || (move < 0 && atTop)) {
            then.run(); // in place, or the page ends here and can't move that way
            return;
        }
        Logs.t(this, "place " + first + "-" + last + " along " + along + ": y " + y + (measured == null ? " (guessed)" : "")
                + " page " + top + ".." + bottom + " live " + (li >= 0 ? sh.rects.get(li).toShortString() : "none")
                + " shows " + visTop + ".." + visBottom + " in " + viewTop + ".." + viewBottom + " move " + move);
        int most = (int) (sh.view.height() * 0.8f);
        boolean far = Math.abs(move) > most;
        int m = far ? Integer.signum(move) * most : move;
        // Far away (continuing paragraph 20 of 72 right after the scan left the page at its end): one swipe moves less than a
        // screen, and looking at the page after each took about 4 s (the owner's log: 30 s and seven looks to go up 6700 px).
        // So the swipes on the way follow each other without a look in between; the page is measured once it gets near.
        int each = move < 0 ? (int) (sh.view.height() * 0.48f) : most; // (as far as one swipe goes, see swipe)
        int count = far ? Math.min(12, Math.max(1, (Math.abs(move) - most / 2) / each)) : 1;
        if (far) m = Integer.signum(move) * each * count;
        // Never past the page's ends (known from the scan): dragging on at the end stretches the page, and the
        // text bounces back after the outline has been placed.
        if (measured != null && pageEndY > 0) m = Math.max(-y, Math.min(m, pageEndY - y));
        if (Math.abs(m) < Theme.dp(this, 10)) {
            then.run(); // as far as the page goes
            return;
        }
        // Far away: the app is first asked to show that paragraph itself (EGW Writings holds the whole chapter, off-screen
        // paragraphs too), which brings it there at once, then a look puts it right. Swiping there a screen at a time took
        // many seconds on a long chapter. Twice at most; swipes when the app can't.
        if (far && (jumpGen != g || jumps < 2)) {
            if (jumpGen != g) {
                jumpGen = g;
                jumps = 0;
            }
            jumps++;
            final String want = lines.get(first);
            final Shot was = sh;
            ask(() -> {
                AccessibilityNodeInfo root = getRootInActiveWindow();
                if (root == null) return false;
                java.util.Set<String> w = new java.util.HashSet<>();
                w.add(want);
                List<AccessibilityNodeInfo> found = ScreenText.find(root, w);
                if (found.isEmpty()) return false;
                AccessibilityNodeInfo nd = found.get(0);
                return !nd.isVisibleToUser() && nd.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
            }, ok -> {
                if (g != showGen) return;
                if (ok != null && ok) {
                    Logs.d(this, "showing the whole paragraph: jumped to paragraph " + first);
                    settleOutline();
                    main.postDelayed(() -> showStep(g, first, last, along, early, steps + 1, fixes, Integer.MIN_VALUE, then), 150);
                } else {
                    jumps = 2; // the app can't: swipe there
                    place(g, was, first, last, along, early, steps, fixes, lastY, then);
                }
            });
            return;
        }
        Logs.d(this, "showing the whole paragraph: move " + move + " px" + (far ? " (on the way, " + count + (count == 1 ? " swipe)" : " swipes)")
                : fixes > 0 ? " (correction " + fixes + ")" : ""));
        // If the next screen can't be measured, assume the swipe moved the page as asked (less the finger's slack).
        knownY = y + m;
        int nextFixes = far ? fixes : fixes + 1;
        int seenY = measured != null ? y : Integer.MIN_VALUE;
        // Also timed from the start: the swipe's "done" can come late, or not at all if the app takes over the touch.
        freshWaits = 0;
        for (int at : new int[]{1300, 1900, 2600}) main.postDelayed(remarkFresh, at);
        int n = far ? Math.max(1, (Math.abs(m) + each - 1) / each) : 1; // (fewer when the page's end is nearer)
        swipes(g, sh, m / n, n, () -> {
            // The outline catches up as soon as the page stops (the app may send no more scroll events).
            // "done" can come well before the page has come to rest, so keep looking until it has.
            settleOutline();
            main.postDelayed(() -> showStep(g, first, last, along, early, steps + 1, nextFixes, seenY, then), 200);
        });
    }

    /** The paragraph-showing (showGen) the app was asked to jump for, and how many times. */
    private int jumpGen = -1, jumps;

    /** n swipes of move each, one after another (a short pause for the page to stop between them), then done. */
    private void swipes(int g, Shot sh, int move, int n, Runnable done) {
        swipe(sh, move, () -> {
            if (n <= 1 || g != showGen) done.run();
            else main.postDelayed(() -> swipes(g, sh, move, n - 1, done), 150);
        });
    }

    /** End of a scanned page: turn to the next one and scan it, or say that this is the end. */
    private void finishScannedPage() {
        scanned = false;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !String.valueOf(root.getPackageName()).equals(pkg)) return;
        if (nextPage(root)) return;
        boolean fil = TextPrep.mostlyTagalog(lines);
        Logs.d(this, "whole page: the end");
        Speaker.get(this).speakText(fil ? "Tapos na." : "The end.");
    }

    /**
     * Moves the page by a finger swipe down the empty left margin (touching words would select them),
     * inside the part of the page that shows (a swipe that starts on a title bar moves nothing).
     * move > 0 moves the text up. Holds still before lifting, so the page stops where it is put.
     */
    private void swipe(Shot sh, int move, Runnable done) {
        if (android.os.Build.VERSION.SDK_INT < 26) {
            done.run();
            return;
        }
        // Not while the shortcuts or the controls are open: the swipe landed on them and closed them, and the owner's tap
        // on a shortcut was lost (the phone test's "That was wrong"). It waits until they are closed.
        if (fan != null || panel != null) {
            main.postDelayed(() -> swipe(sh, move, done), 300);
            return;
        }
        Rect area = sh.view;
        int room = (int) (area.height() * 0.8f);
        // Pulling the page down starts below the middle: higher up can be a header picture that the app
        // takes as a tap (EGW Writings' book cover opens the chapter list). So at most half a page each time.
        int m = Math.max(-(int) (area.height() * 0.48f), Math.min(room, move));
        lastScrollAsked = m;
        float x = swipeX(sh.list);
        float startY = m > 0 ? area.top + area.height() * 0.9f : area.top + area.height() * 0.45f;
        // A finger moves a little before the page follows: add that, so the page moves by m itself.
        int slop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        float endY = startY - m - Integer.signum(m) * slop;
        // Fast for most of the way, then slowly into place and a still hold before lifting: a finger that
        // lifts while moving flings the page on by hundreds of pixels.
        float slowY = startY + (endY - startY) * 0.8f;
        long ms = Math.max(200, Math.min(400, Math.abs(m) / 3));
        android.graphics.Path fast = new android.graphics.Path();
        fast.moveTo(x, startY);
        fast.lineTo(x, slowY);
        final android.accessibilityservice.GestureDescription.StrokeDescription drag =
                new android.accessibilityservice.GestureDescription.StrokeDescription(fast, 0, ms, true);
        android.graphics.Path slow = new android.graphics.Path();
        slow.moveTo(x, slowY);
        slow.lineTo(x, endY);
        android.graphics.Path hold = new android.graphics.Path();
        hold.moveTo(x, endY);
        hold.lineTo(x, endY + 1);
        lastSwipe = System.currentTimeMillis();
        boolean ok = gestureChain(drag, new android.graphics.Path[]{slow, hold}, new long[]{350, 200}, 0, done);
        if (!ok) done.run();
    }



    /** Plays a stroke, then each next part as its continuation; done once the last part has lifted. */
    private boolean gestureChain(android.accessibilityservice.GestureDescription.StrokeDescription stroke,
                                 android.graphics.Path[] next, long[] ms, int i, Runnable done) {
        return dispatchGesture(new android.accessibilityservice.GestureDescription.Builder().addStroke(stroke).build(),
                new GestureResultCallback() {
                    @Override
                    public void onCompleted(android.accessibilityservice.GestureDescription g) {
                        if (i >= next.length) {
                            done.run();
                            return;
                        }
                        android.accessibilityservice.GestureDescription.StrokeDescription more =
                                stroke.continueStroke(next[i], 0, ms[i], i < next.length - 1);
                        if (!gestureChain(more, next, ms, i + 1, done)) done.run();
                    }

                    @Override
                    public void onCancelled(android.accessibilityservice.GestureDescription g) {
                        done.run();
                    }
                }, null);
    }

    // ------------------------------------------------- whole-page reading

    private final java.util.Set<String> pageSeen = new java.util.HashSet<>();
    private String pagePkg;
    private int pageScrolls;

    /** A new reading starts: what's on screen now counts as this page's text. */
    /** The same text shown twice (the title in a collapsing header) can differ by invisible characters. */
    private static String key(String line) {
        return Bible.normalize(line).toLowerCase(java.util.Locale.ROOT);
    }

    private void startPage() {
        pageSeen.clear();
        for (String l : lines) pageSeen.add(key(l));
        pagePkg = pkg;
        pageScrolls = 0;
    }

    /** Reached the end of the screen: scroll the page down and read what's new, until it can't scroll. */
    private void continuePage(int tries) {
        if (!Prefs.wholePage(this)) return;
        if (pageScrolls >= 60) {
            Logs.d(this, "whole page: stopped after 60 scrolls");
            return;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            Logs.d(this, "whole page: no window to scroll");
            return;
        }
        if (!String.valueOf(root.getPackageName()).equals(pagePkg)) {
            Logs.d(this, "whole page: another app is in front (" + root.getPackageName() + "), not scrolling");
            return;
        }
        AccessibilityNodeInfo list = biggestScrollable(root);
        boolean scrolled = false;
        if (list != null) {
            // Prefer "scroll down" where the app offers it; "forward" can mean sideways in some apps.
            int down = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId();
            scrolled = list.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN)
                    ? list.performAction(down) : list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            Logs.d(this, "whole page: scrolling " + list.getClassName());
        }
        if (!scrolled) {
            Logs.d(this, "end of page after " + pageScrolls + " scrolls");
            nextPage(root);
            return;
        }
        pageScrolls++;
        // Give the app a moment to draw the new part of the page.
        main.postDelayed(() -> {
            if (Speaker.get(this).isSpeaking()) return;
            if (!snapshot()) {
                Logs.d(this, "whole page: couldn't read after scrolling");
                return;
            }
            hidePanel();
            List<TextPrep.Seg> fresh = new ArrayList<>();
            for (TextPrep.Seg sg : segs) {
                boolean seen = true;
                for (int i = sg.line; i <= sg.lastLine; i++) if (!pageSeen.contains(key(lines.get(i)))) seen = false;
                if (!seen) fresh.add(sg);
            }
            for (String l : lines) pageSeen.add(key(l));
            Logs.d(this, "scrolled down (" + pageScrolls + "), " + fresh.size() + " new pieces");
            if (!fresh.isEmpty()) Speaker.get(this).speak(fresh, true);
            else if (tries < 2) continuePage(tries + 1); // only old text came into view: scroll a bit more
            else {
                AccessibilityNodeInfo r = getRootInActiveWindow();
                if (r != null) nextPage(r);
                else Logs.d(this, "whole page: no window");
            }
        }, 700);
    }

    private int pagesTurned;

    /**
     * The bottom of the page: turn to the next page of a sideways pager (tomorrow's lesson, the next
     * chapter) and read it from the top, the way you would swipe yourself.
     */
    private boolean nextPage(AccessibilityNodeInfo root) {
        if (!Prefs.nextPage(this)) return false;
        if (pagesTurned >= 30) {
            Logs.d(this, "next page: stopped after 30 pages");
            return false;
        }
        // Every app turns its pages its own way: the user's choice for this app, else for every app.
        String how = Prefs.nextMode(this, pkg);
        if (how.equals("off")) return false;
        if (lines.hashCode() == noNextFor) return false; // tried on this very page already: it is the last one
        AccessibilityNodeInfo pager = how.equals("auto") || how.equals("pager") ? biggestPager(root) : null;
        if (pager == null) {
            if (how.equals("pager")) {
                Logs.d(this, "next page: this screen has no pages to turn");
                return false;
            }
            return otherNextPage(root, how);
        }
        boolean turned = false;
        if (android.os.Build.VERSION.SDK_INT >= 29
                && pager.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_RIGHT)) {
            turned = pager.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_PAGE_RIGHT.getId());
        }
        if (!turned && pager.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT)) {
            turned = pager.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.getId());
        }
        if (!turned) turned = pager.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
        Logs.d(this, "next page (" + pager.getClassName() + "): " + (turned ? "turned" : "last page"));
        if (!turned) return false;
        pagesTurned++;
        // Let the new page slide in and draw, then scan it and read it from the top.
        main.postDelayed(() -> {
            if (Speaker.get(this).isSpeaking() && !early) return;
            readTurnedPage();
        }, 1200);
        return true;
    }

    /** The page a next-page try changed nothing on (its lines' hash): not tried again there. */
    private int noNextFor;

    /**
     * Apps without a sideways pager: tap the app's own "Next" button (a story's "Continue to next part"),
     * swipe a finger from right to left, or tap the right edge, as the user chose for this app; "auto" looks
     * for the button. The page is then looked at: when nothing new shows, that was the last page.
     */
    private boolean otherNextPage(AccessibilityNodeInfo root, String how) {
        boolean done = false;
        String what = "";
        if (how.equals("auto") || how.equals("button")) {
            AccessibilityNodeInfo b = nextButton(root);
            if (b != null) {
                what = "button \"" + Logs.snip(label(b)) + "\"";
                AccessibilityNodeInfo c = b;
                for (int i = 0; c != null && i < 6 && !c.isClickable(); i++) c = c.getParent();
                done = c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
        }
        DisplayMetrics dm = getResources().getDisplayMetrics();
        if (!done && (how.equals("swipe") || how.equals("tap")) && android.os.Build.VERSION.SDK_INT >= 24) {
            android.graphics.Path path = new android.graphics.Path();
            float y = dm.heightPixels * 0.5f;
            if (how.equals("swipe")) {
                path.moveTo(dm.widthPixels * 0.88f, y);
                path.lineTo(dm.widthPixels * 0.12f, y);
            } else {
                path.moveTo(dm.widthPixels * 0.94f, y);
                path.lineTo(dm.widthPixels * 0.94f + 1, y);
            }
            what = how.equals("swipe") ? "a swipe to the left" : "a tap on the right edge";
            done = dispatchGesture(new android.accessibilityservice.GestureDescription.Builder().addStroke(
                    new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, how.equals("swipe") ? 220 : 60)).build(), null, null);
        }
        if (!done) {
            Logs.d(this, "next page: " + (what.isEmpty() ? "no pages to turn and no Next button on this screen" : what + " did not work")
                    + " (Settings, Reading: How the next page is reached)");
            return false;
        }
        Logs.d(this, "next page: by " + what);
        final List<String> before = new ArrayList<>(lines);
        final int was = lines.hashCode();
        pagesTurned++;
        main.postDelayed(() -> shootThen(sh -> {
            int same = 0, all = 0;
            if (sh != null) for (String l : sh.lines) {
                if (l.trim().length() < 25) continue;
                all++;
                if (before.contains(l)) same++;
            }
            Logs.t(this, "next page: " + same + " of " + all + " long lines are the same as before");
            if (sh == null || all > 0 && same * 2 > all) {
                // The same text is still there: no further page.
                Logs.d(this, "next page: nothing new came up, this was the last page");
                noNextFor = was;
                boolean waiting = early;
                early = false;
                earlyRead = null;
                if (!waiting && !Speaker.get(this).isSpeaking()) {
                    Speaker.get(this).speakText(TextPrep.mostlyTagalog(before) ? "Tapos na." : "The end.");
                }
                return;
            }
            if (Speaker.get(this).isSpeaking() && !early) return;
            readTurnedPage();
        }), 1800);
        return true;
    }

    private static String label(AccessibilityNodeInfo n) {
        CharSequence t = n.getText(), d = n.getContentDescription();
        return (t != null && t.length() > 0 ? t : d != null ? d : "").toString().trim();
    }

    /** The app's own way on: a short label like "Next", "Next part", "Continue to next part", "Susunod". */
    private AccessibilityNodeInfo nextButton(AccessibilityNodeInfo root) {
        List<String> words = new ArrayList<>();
        for (String w : Prefs.nextWords(this).split("[,\\n]")) if (!w.trim().isEmpty()) words.add(w.trim().toLowerCase(java.util.Locale.ROOT));
        AccessibilityNodeInfo best = null;
        int bestScore = 0;
        List<String> seen = Prefs.flag(this, "debug", false) ? new ArrayList<>() : null;
        java.util.ArrayDeque<AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
        todo.add(root);
        int visited = 0;
        while (!todo.isEmpty() && visited++ < 4000) {
            AccessibilityNodeInfo n = todo.poll();
            String l = label(n).toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s\u203A\u00BB>\u2192]+$", "");
            if (!l.isEmpty() && l.length() <= 40 && n.isVisibleToUser()) {
                if (seen != null && seen.size() < 25) seen.add(l);
                for (String w : words) {
                    // The whole label, or the label's beginning ("Next part: 03 The Lake"); the longest wording wins.
                    if (l.equals(w) || l.startsWith(w + " ") || l.startsWith(w + ":")) {
                        int score = w.length() * 2 + (l.equals(w) ? 1 : 0);
                        if (score > bestScore) {
                            bestScore = score;
                            best = n;
                        }
                    }
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) todo.add(c);
            }
        }
        if (best == null && seen != null) Logs.d(this, "next page: no Next button; short labels here: " + seen);
        return best;
    }

    /** The largest area on screen that turns pages sideways. */
    private static AccessibilityNodeInfo biggestPager(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo best = null;
        long bestArea = 0;
        java.util.ArrayDeque<AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
        todo.add(root);
        android.graphics.Rect r = new android.graphics.Rect();
        int visited = 0;
        while (!todo.isEmpty() && visited++ < 3000) {
            AccessibilityNodeInfo n = todo.poll();
            if (n.isScrollable() && n.isVisibleToUser() && !ScreenText.scrollsVertically(n)) {
                n.getBoundsInScreen(r);
                long area = (long) r.width() * r.height();
                if (area > bestArea) {
                    bestArea = area;
                    best = n;
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) todo.add(c);
            }
        }
        // A small strip (a row of photos or stories) is not the page itself: it must fill much of the screen.
        android.graphics.Rect whole = new android.graphics.Rect();
        root.getBoundsInScreen(whole);
        return best != null && bestArea * 10 >= (long) whole.width() * whole.height() * 4 ? best : null;
    }

    /** The page's main scrolling area: the largest one on screen that can scroll down. */
    private static AccessibilityNodeInfo biggestScrollable(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo best = null;
        long bestArea = 0;
        java.util.ArrayDeque<AccessibilityNodeInfo> todo = new java.util.ArrayDeque<>();
        todo.add(root);
        android.graphics.Rect r = new android.graphics.Rect();
        int visited = 0;
        while (!todo.isEmpty() && visited++ < 3000) {
            AccessibilityNodeInfo n = todo.poll();
            // Only up-and-down areas: scrolling a sideways pager would jump to the next day's lesson.
            if (n.isScrollable() && n.isVisibleToUser() && ScreenText.scrollsVertically(n)
                    && n.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)) {
                n.getBoundsInScreen(r);
                long area = (long) r.width() * r.height();
                if (area > bestArea) {
                    bestArea = area;
                    best = n;
                }
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) todo.add(c);
            }
        }
        return best;
    }

    private void speakFrom(int line) {
        startPage();
        turnedFor = markedFirst = -1;
        markedAlong = -1f;
        List<TextPrep.Seg> from = new ArrayList<>();
        for (TextPrep.Seg s : segs) if (s.lastLine >= line) from.add(s);
        if (from.isEmpty()) from = segs;
        Speaker.get(this).speak(from, true);
    }

    /** Where to continue: the newest remembered line for this app that is on this screen, else the top. */
    private int resumeLine() {
        // "Read from here": the paragraph the user touched.
        if (startText != null && android.os.SystemClock.uptimeMillis() - startTextAt > 60_000) startText = null; // (a touch long ago)
        if (startText != null) {
            String want = startText;
            startText = null;
            int at = lineLike(want);
            Logs.d(this, "read from here: " + (at >= 0 ? "starting at line " + at + ": " + Logs.snip(lines.get(at)) : "the paragraph touched isn't in what was read, from the top"));
            if (at >= 0) return at;
        }
        if (!Prefs.resume(this)) return 0;
        LinkedList<String> list = marks.get(pkg);
        if (list == null) return 0;
        if (turnedTo) { // reading went on to this page by itself: from its top (a place kept from another day skipped its title)
            if (list.removeIf(m -> lines.contains(m))) saveMarks();
            return 0;
        }
        for (String m : list) {
            int i = lines.indexOf(m);
            if (i < 0) continue;
            // One paragraph back: what was heard last before falling asleep or stopping is heard again, so the story is
            // picked up where it was left, not a step past it.
            int from = Math.max(0, i - 1);
            Logs.d(this, "continuing where reading stopped: paragraph " + (i + 1) + " of " + lines.size() + ", from one before it");
            resumeNote = "Continuing from paragraph " + (from + 1) + " of " + lines.size();
            return from;
        }
        return 0;
    }

    /** Where reading goes on from, shown for a few seconds once the voice starts (null: from the top). */
    private String resumeNote;

    /** The voice is starting: where it goes on from is shown for a few seconds, so it is clear it did not start over. */
    private void showResumeNote() {
        String note = resumeNote;
        resumeNote = null;
        if (note == null) return;
        showBanner(note);
        main.postDelayed(() -> {
            if (banner != null && note.contentEquals(banner.getText())) hideBanner();
        }, 4000);
    }

    // ---- Where reading stopped, kept on the phone: still there after a restart, after ZYLENA was turned off, or after the
    // phone closed it in the night ----

    private static final String MARKS_KEY = "reading_marks";

    /** The places kept on the phone are taken back (once, when ZYLENA starts). */
    private void loadMarks() {
        try {
            String raw = getSharedPreferences("zylena_reader", MODE_PRIVATE).getString(MARKS_KEY, "");
            if (raw.isEmpty()) return;
            org.json.JSONObject o = new org.json.JSONObject(raw);
            for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
                String app = it.next();
                org.json.JSONArray a = o.getJSONArray(app);
                LinkedList<String> list = new LinkedList<>();
                for (int i = 0; i < a.length(); i++) list.add(a.getString(i));
                if (!list.isEmpty() && !marks.containsKey(app)) marks.put(app, list);
            }
        } catch (Exception e) {
            Logs.d(this, "the places where reading stopped could not be read back: " + e);
        }
    }

    /** The places where reading stopped are written to the phone (each time one changes). */
    private void saveMarks() {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            for (Map.Entry<String, LinkedList<String>> e : marks.entrySet()) {
                if (e.getValue().isEmpty()) continue;
                org.json.JSONArray a = new org.json.JSONArray();
                for (String m : e.getValue()) a.put(m);
                o.put(e.getKey(), a);
            }
            getSharedPreferences("zylena_reader", MODE_PRIVATE).edit().putString(MARKS_KEY, o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    // ---- The next page is turned to and scanned while the last paragraph is still being read ----

    /** The next page is on screen already, while the voice finishes the page before it. */
    private boolean early;
    /** The next page, scanned and ready: starts reading it. Run when the voice finishes. */
    private Runnable earlyRead;
    // How long before the voice is expected to finish the page the next one is turned to: Settings, "How early the page is turned".

    private final Runnable earlyTurn = () -> {
        Speaker sp = Speaker.get(this);
        if (early || !scanned || scanning || !sp.isSpeaking() || !sp.onLastRun() || panel != null) return;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !String.valueOf(root.getPackageName()).equals(pkg)) return;
        // This page is as good as read: next time it starts from the top again.
        LinkedList<String> list = marks.get(pkg);
        if (list != null && list.removeIf(m -> lines.contains(m))) saveMarks();
        early = true;
        if (!nextPage(root)) {
            early = false; // the last page: the voice just finishes
            return;
        }
        Logs.d(this, "next page: turned early, scanning it while the last paragraph is read");
        unmarkOnScreen();
    };

    /** Starts reading, or keeps it for when the voice has finished the page before. */
    private void held(Runnable read, List<TextPrep.Seg> from) {
        if (early && Speaker.get(this).isSpeaking()) {
            earlyRead = read;
            Logs.d(this, "next page: ready, starts when the last paragraph ends");
            if (from != null) Speaker.get(this).warm(from);
            return;
        }
        // The voice has just finished but its "finished" has not come yet: that one is for the page before.
        if (early) staleFinishUntil = System.currentTimeMillis() + 1500;
        early = false;
        read.run();
    }

    private long staleFinishUntil;

    /** The page on screen was turned to by reading going on (not started by the user): it is read from its top. */
    private boolean turnedTo;

    /** The page just turned to: scan it and read it from the top. */
    private void readTurnedPage() {
        turnedTo = true;
        hidePanel();
        Runnable asItIs = () -> snapshot(ok -> {
            if (!ok || segs.isEmpty()) {
                Logs.d(this, "next page: nothing to read");
                return;
            }
            held(() -> speakFrom(0), segs);
        });
        if (Prefs.wholePage(this)) readWholePage(handled -> {
            if (!handled) asItIs.run();
        });
        else asItIs.run();
    }

    /** The page is being scrolled back to its top after a scan while the voice already reads (a long page). */
    private boolean goingUp;
    private int upFirst = -1, upLast = -1;

    /** Brings the paragraph being read into view and puts the outline on it. */
    private void showLine(int first, int last) {
        // The outline goes on at once and rides along with the text while the page moves into place.
        markOnScreen(first, last);
        putInView(first, last, markAlong, false, () -> {
            if (markFirst != first) return;
            markOnScreen(first, last);
            // Once more when the page has come to rest, in case the app reported a position mid-move.
            main.postDelayed(() -> {
                if (markFirst == first && Speaker.get(this).isSpeaking()) markOnScreen(first, last);
            }, 400);
        });
    }

    private void onProgress(int first, int last) {
        if (early) return; // the page on screen is the next one already
        if (first < 0 || first >= lines.size()) return;
        currentLine = first;
        LinkedList<String> list = marks.get(pkg);
        if (list == null) marks.put(pkg, list = new LinkedList<>());
        // One remembered spot per screen: drop older marks that belong to the text on this screen.
        list.removeIf(m -> lines.contains(m));
        list.addFirst(lines.get(first));
        while (list.size() > 8) list.removeLast();
        saveMarks();
        highlight(first);
        Logs.t(this, "reading line " + first + ": " + Logs.snip(lines.get(first)));
        if (scanned && goingUp) {
            // The page is still on its way back to the top while the voice has begun: shown once it is there.
            upFirst = first;
            upLast = last;
        } else if (scanned) {
            showLine(first, last);
        } else {
            markOnScreen(first, last);
        }
        if (controls != null) controls.update(Logs.snip(lines.get(first)));
        // The page's last piece: shortly before it ends, the next page is turned to and scanned.
        main.removeCallbacks(earlyTurn);
        Speaker sp = Speaker.get(this);
        if (scanned && Prefs.nextPage(this) && Prefs.wholePage(this) && !Prefs.testMode(this) && sp.onLastRun() && Prefs.flag(this, "early_turn", true)) {
            // The estimate is for the phone's slower voice: the online voice reads a long paragraph faster (the owner's log: 744
            // letters in 45 s, not 68), and the turn came only after the paragraph had ended. Turning a little too soon costs
            // nothing (the voice reads on), so it goes by 60% of the estimate.
            main.postDelayed(earlyTurn, Math.max(300, sp.currentRunMs() * 6 / 10 - (long) (Prefs.num(this, "early_seconds", 9f) * 1000)));
        }
    }

    private void onReadingFinished() {
        main.removeCallbacks(earlyTurn);
        if (System.currentTimeMillis() < staleFinishUntil) {
            staleFinishUntil = 0;
            return;
        }
        if (early) {
            early = false;
            currentLine = -1;
            Runnable r = earlyRead;
            earlyRead = null;
            if (r != null) r.run();              // scanned and waiting: reads at once
            else if (!scanning) readTurnedPage(); // the scan was stopped (a pause): scan now
            return;                              // (still scanning: it reads as soon as it is done)
        }
        // Read to the end: next time this screen starts from the top again.
        LinkedList<String> list = marks.get(pkg);
        if (list != null && list.removeIf(m -> lines.contains(m))) saveMarks();
        currentLine = -1;
        highlight(-1);
        if (scanned) finishScannedPage();
        else continuePage(0);
    }

    // ---------------------------------------------------- tap-a-line panel

    /** A sheet listing the screen's text. Tap a line to start reading from there; it follows along. */
    private boolean panelComing;

    private void showPanel() {
        if (panel != null || panelComing) return;
        Speaker spk = Speaker.get(this);
        if (lines.isEmpty() || (!spk.isSpeaking() && !spk.isPaused())) {
            // Not reading: list what is on screen now (asked on the look thread), then open.
            panelComing = true;
            snapshot(ok -> {
                panelComing = false;
                if (ok) openPanel();
            });
            return;
        }
        openPanel();
    }

    private void openPanel() {
        if (panel != null) return;
        Speaker spk = Speaker.get(this);
        // Reading pauses while the panel is open: changes then don't restart the voice again and again
        // (restarting it quickly froze the phone's voice and ZYLENA with it). Close carries on, once.
        panelPaused = spk.isSpeaking();
        panelChanged = false;
        if (panelPaused) spk.pause();
        Logs.d(this, "panel opened" + (panelPaused ? ", reading paused" : ""));
        unmarkOnScreen();
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int pad = Theme.dp(this, 12);

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2161113);
        bg.setCornerRadii(new float[]{Theme.dp(this, 18), Theme.dp(this, 18), Theme.dp(this, 18), Theme.dp(this, 18), 0, 0, 0, 0});
        bg.setStroke(Theme.dp(this, 1), Theme.LINE_STRONG);
        panel.setBackground(bg);
        panel.setPadding(pad, pad, pad, pad);

        // One row of buttons that scrolls sideways, so there is room for all of them.
        Speaker sp = Speaker.get(this);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(chip("\uD83D\uDC46 Read from here", this::pickStart));
        bar.addView(chip("\uD83D\uDCCA What's playing", () -> {
            closePanel();
            toggleNowCard();
        }));
        bar.addView(chip("From top", () -> speakFrom(0)));
        bar.addView(chip("\u23EE Back", () -> sp.skip(-1)));
        android.widget.Button[] pauseBtn = new android.widget.Button[1];
        pauseBtn[0] = chip(sp.isPaused() ? "\u25B6 Resume" : "\u23F8 Pause", () -> {
            if (sp.isPaused()) sp.resume();
            else sp.pause();
            pauseBtn[0].setText(sp.isPaused() ? "\u25B6 Resume" : "\u23F8 Pause");
        });
        bar.addView(pauseBtn[0]);
        bar.addView(chip("Skip \u23ED", () -> sp.skip(1)));
        bar.addView(chip("\u25A0 Stop", sp::stop));
        // Translate: English is read in Tagalog and Tagalog in English. On or off, it starts again at this paragraph.
        android.widget.Button[] trBtn = new android.widget.Button[1];
        trBtn[0] = chip(translateLabel(), () -> chooseTranslate(() -> {
            trBtn[0].setText(translateLabel());
            if (panelPaused && sp.isPaused()) panelChanged = true; // takes effect on Close
            else if (sp.isSpeaking() || sp.isPaused()) speakFrom(Math.max(0, currentLine));
        }));
        bar.addView(trBtn[0]);
        android.widget.Button[] sizeBtn = new android.widget.Button[1];
        sizeBtn[0] = chip(sizeLabel(), () -> {
            Prefs.setButtonSize(this, (Prefs.buttonSize(this) + 1) % SIZES.length);
            sizeBtn[0].setText(sizeLabel());
            resizeButton();
        });
        bar.addView(sizeBtn[0]);
        bar.addView(chip("\u21BB Scan again", this::scanAgain));
        bar.addView(chip("Picture text", this::readPictureText));
        bar.addView(chip("Save audio", this::saveAudio));
        bar.addView(chip("\uD83D\uDD0D Settings search", () -> {
            hidePanel();
            openSettingsSearch();
        }));
        bar.addView(chip("\u2699 Settings", () -> {
            hidePanel();
            startActivity(new android.content.Intent(this, MainActivity.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP));
        }));
        android.widget.HorizontalScrollView strip = new android.widget.HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        strip.addView(bar);
        // Close stays put at the end of the row, outside the sideways scroll, so it's always in reach.
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(strip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        android.widget.Button close = chip("\u2715 Close", this::closePanel);
        ((LinearLayout.LayoutParams) close.getLayoutParams()).setMarginEnd(0);
        ((LinearLayout.LayoutParams) close.getLayoutParams()).setMarginStart(Theme.dp(this, 6));
        top.addView(close);
        panel.addView(top);

        // Speed, right here: the new speed starts at once from the beginning of the current paragraph.
        LinearLayout speed = new LinearLayout(this);
        speed.setOrientation(LinearLayout.HORIZONTAL);
        speed.setGravity(Gravity.CENTER_VERTICAL);
        speed.setPadding(pad / 2, Theme.dp(this, 8), 0, 0);
        TextView label = Theme.body(this, "", Theme.INK, 14);
        label.setTypeface(Theme.sansBold(this));
        label.setMinWidth(Theme.dp(this, 96));
        final float min = 0.6f, step = 0.1f;
        label.setText(String.format(java.util.Locale.US, "Speed %.1f\u00D7", Prefs.rate(this)));
        speed.addView(label);
        android.widget.SeekBar bar2 = new android.widget.SeekBar(this);
        bar2.setMax(12);
        bar2.setProgress(Math.round((Prefs.rate(this) - min) / step));
        bar2.setProgressTintList(android.content.res.ColorStateList.valueOf(Theme.GOLD));
        bar2.setThumbTintList(android.content.res.ColorStateList.valueOf(Theme.GOLD_LIGHT));
        bar2.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Theme.LINE_STRONG));
        bar2.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar b, int p, boolean user) {
                label.setText(String.format(java.util.Locale.US, "Speed %.1f\u00D7", min + p * step));
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar b) {
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar b) {
                Prefs.setRate(ReaderService.this, min + b.getProgress() * step);
                Logs.d(ReaderService.this, "speed " + Prefs.rate(ReaderService.this));
                if (panelPaused && sp.isPaused()) panelChanged = true; // takes effect on Close
                else if (sp.isSpeaking()) sp.skip(0); // queued speech keeps its old speed, so restart this paragraph
            }
        });
        speed.addView(bar2, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        panel.addView(speed);
        TextView hint = Theme.body(this, "Tap a line to start reading there", Theme.MUTED, 13);
        hint.setPadding(pad / 2, pad / 2, 0, 0);
        panel.addView(hint);
        // Search the page's text: only the lines that have the words stay; tap one to read from there.
        final android.widget.EditText find = new android.widget.EditText(this);
        find.setHint("\uD83D\uDD0D Search this page");
        find.setSingleLine(true);
        find.setTextColor(Theme.INK);
        find.setHintTextColor(Theme.MUTED);
        find.setTextSize(15);
        find.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        find.setPadding(pad, pad / 2, pad, pad / 2);
        GradientDrawable fbg = new GradientDrawable();
        fbg.setCornerRadius(Theme.dp(this, 10));
        fbg.setColor(0x33FFFFFF);
        fbg.setStroke(Theme.dp(this, 1), Theme.LINE_STRONG);
        find.setBackground(fbg);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Theme.dp(this, 6);
        panel.addView(find, flp);
        // The panel never takes the keyboard's focus (it would steal it from the app below), except while this box is being typed in.
        find.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_DOWN) panelTyping(true, find);
            return false;
        });
        find.setOnEditorActionListener((v, action, ev) -> {
            panelTyping(false, find);
            return true;
        });
        find.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence c, int a, int b, int d) {
            }

            @Override
            public void onTextChanged(CharSequence c, int a, int b, int d) {
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                filterPanel(e.toString(), hint);
            }
        });

        panelScroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        panelScroll.addView(list);
        panel.addView(panelScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        lineViews.clear();
        boolean[] spoken = new boolean[lines.size() + 1];
        for (TextPrep.Seg s : segs) for (int i = s.line; i <= s.lastLine && i < spoken.length; i++) spoken[i] = true;
        for (int i = 0; i < lines.size(); i++) {
            if (!spoken[i]) continue;
            final int line = i;
            TextView tv = Theme.body(this, lines.get(i), Theme.INK, 15);
            tv.setPadding(pad, pad, pad, pad);
            tv.setOnClickListener(v -> {
                Logs.d(this, "start from line " + line + ": " + Logs.snip(lines.get(line)));
                panelTyping(false, find);
                speakFrom(line);
            });
            list.addView(tv);
            lineViews.put(i, tv);
        }

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (dm.heightPixels * 0.55f),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM;
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        panelLp = lp;
        try {
            wm.addView(panel, lp);
        } catch (Exception e) {
            panel = null;
            panelLp = null;
            return;
        }
        highlight(currentLine);
    }

    private WindowManager.LayoutParams panelLp;

    /** The keyboard for the panel's search box: the panel can take focus only while it is being typed in. */
    private void panelTyping(boolean on, android.widget.EditText box) {
        if (panel == null || panelLp == null || wm == null) return;
        int flag = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        boolean focusable = (panelLp.flags & flag) == 0;
        if (on == focusable) return;
        panelLp.flags = on ? panelLp.flags & ~flag : panelLp.flags | flag;
        try {
            wm.updateViewLayout(panel, panelLp);
        } catch (Exception ignored) {
        }
        android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm == null) return;
        if (on) {
            box.post(() -> {
                box.requestFocus();
                imm.showSoftInput(box, 0);
            });
        } else {
            imm.hideSoftInputFromWindow(box.getWindowToken(), 0);
            box.clearFocus();
        }
    }

    /** Only the lines that have every word typed stay (the words marked); an empty box shows them all again. */
    private void filterPanel(String query, TextView hint) {
        if (panel == null) return;
        String[] words = query.trim().toLowerCase(java.util.Locale.ROOT).split("\\s+");
        boolean any = !query.trim().isEmpty();
        int shown = 0;
        for (int i = 0; i < lineViews.size(); i++) {
            int line = lineViews.keyAt(i);
            TextView tv = lineViews.valueAt(i);
            String text = lines.get(line);
            String low = text.toLowerCase(java.util.Locale.ROOT);
            boolean ok = true;
            if (any) for (String w : words) if (!w.isEmpty() && !low.contains(w)) ok = false;
            tv.setVisibility(ok ? View.VISIBLE : View.GONE);
            if (ok) shown++;
            if (ok && any) {
                android.text.SpannableString sp = new android.text.SpannableString(text);
                for (String w : words) {
                    if (w.isEmpty()) continue;
                    for (int at = low.indexOf(w); at >= 0; at = low.indexOf(w, at + w.length())) {
                        sp.setSpan(new android.text.style.BackgroundColorSpan(0x66D6AD55), at, at + w.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
                tv.setText(sp);
            } else {
                tv.setText(text);
            }
        }
        if (hint != null) {
            hint.setText(!any ? "Tap a line to start reading there"
                    : shown == 0 ? "No line has that" : shown + (shown == 1 ? " line found" : " lines found") + " \u2014 tap one to start reading there");
        }
        if (panelScroll != null) panelScroll.scrollTo(0, 0);
    }

    private static final int[] SIZES = {40, 52, 64, 76}; // dp
    private static final String[] SIZE_NAMES = {"Small", "Medium", "Large", "Extra large"};

    private String sizeLabel() {
        return "\u25CF Button: " + SIZE_NAMES[Math.max(0, Math.min(SIZES.length - 1, Prefs.buttonSize(this)))];
    }

    private int buttonPx() {
        int i = Math.max(0, Math.min(SIZES.length - 1, Prefs.buttonSize(this)));
        return Theme.dp(this, SIZES[i]);
    }

    /** New size from the panel: grows around its middle, still inside the screen. */
    private void resizeButton() {
        if (button == null || buttonLp == null) return;
        int size = buttonPx(), old = buttonLp.width;
        buttonLp.x -= (size - old) / 2;
        buttonLp.y -= (size - old) / 2;
        buttonLp.width = buttonLp.height = size;
        button.setPadding(size / 4, size / 4, size / 4, size / 4);
        snapToSide(false);
    }

    /** The button stays fully on screen, clear of the status and navigation bars. */
    private void keepButtonOnScreen() {
        if (button == null || buttonLp == null) return;
        Rect u = usableScreen();
        int size = buttonLp.width;
        buttonLp.x = Math.max(u.left, Math.min(buttonLp.x, u.right - size));
        buttonLp.y = Math.max(u.top, Math.min(buttonLp.y, u.bottom - size));
        try {
            wm.updateViewLayout(button, buttonLp);
        } catch (Exception ignored) {
        }
    }

    private android.animation.ValueAnimator snap;

    /** Slides the button to the nearer side of the screen, keeping its height, and remembers the spot. */
    private void snapToSide(boolean animate) {
        if (button == null || buttonLp == null) return;
        if (tuckAnim != null) tuckAnim.cancel();
        tucked = false;
        if (snap != null) snap.cancel();
        Rect u = usableScreen();
        int size = buttonLp.width;
        int to = buttonLp.x + size / 2 < u.centerX() ? u.left : u.right - size;
        buttonLp.y = Math.max(u.top, Math.min(buttonLp.y, u.bottom - size));
        if (!animate || to == buttonLp.x) {
            buttonLp.x = to;
            keepButtonOnScreen();
            Prefs.setButtonPos(this, buttonLp.x, buttonLp.y);
            return;
        }
        snap = android.animation.ValueAnimator.ofInt(buttonLp.x, to);
        snap.setDuration(220);
        snap.setInterpolator(new android.view.animation.DecelerateInterpolator());
        snap.addUpdateListener(a -> {
            if (button == null) return;
            buttonLp.x = (int) a.getAnimatedValue();
            try {
                wm.updateViewLayout(button, buttonLp);
            } catch (Exception ignored) {
            }
        });
        snap.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator a) {
                if (buttonLp != null) Prefs.setButtonPos(ReaderService.this, buttonLp.x, buttonLp.y);
            }
        });
        snap.start();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        // Turned sideways and back: a spot near the old edge may now be off the screen.
        main.postDelayed(() -> snapToSide(false), 300);
    }

    private String translateLabel() {
        return "🌐 " + translateName();
    }

    private String translateName() {
        switch (Prefs.translateTo(this)) {
            case "fil":
                return "Translate: Tagalog";
            case "en":
                return "Translate: English";
            default:
                return "Translate: off";
        }
    }

    private android.widget.FrameLayout chooser;

    /**
     * A card in the middle of the screen: what to turn the reading into. Off, Tagalog or English. The chosen one is green, and the floating button turns
     * green while one is on.
     */
    @SuppressLint("ClickableViewAccessibility")
    private void chooseTranslate(Runnable after) {
        if (chooser != null || wm == null) return;
        String now = Prefs.translateTo(this);
        String[][] opts = {
                {"", "Off", "Read as it is"},
                {"fil", "Tagalog", "English read in Tagalog"},
                {"en", "English", "Tagalog read in English"}};
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        f.setBackgroundColor(0x99000000);
        f.setOnClickListener(v -> hideChooser());
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = Theme.dp(this, 16);
        card.setPadding(pad, pad, pad, pad);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setColor(0xFF1B1718);
        cbg.setCornerRadius(Theme.dp(this, 20));
        cbg.setStroke(Theme.dp(this, 1), 0x66D6AD55);
        card.setBackground(cbg);
        card.setClickable(true);
        TextView title = new TextView(this);
        title.setText("\uD83C\uDF10  Translate to");
        title.setTextColor(0xFFF0D690);
        title.setTextSize(18);
        title.setPadding(0, 0, 0, Theme.dp(this, 10));
        card.addView(title);
        for (String[] o : opts) {
            boolean sel = o[0].equals(now);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(Theme.dp(this, 14), Theme.dp(this, 10), Theme.dp(this, 14), Theme.dp(this, 10));
            GradientDrawable rbg = new GradientDrawable();
            rbg.setCornerRadius(Theme.dp(this, 14));
            rbg.setColor(sel ? 0xFF2EAD5B : 0xFF2A2425);
            if (sel) rbg.setStroke(Theme.dp(this, 2), 0xFFFFFFFF);
            row.setBackground(rbg);
            TextView t = new TextView(this);
            t.setText((sel ? "\u2713  " : "") + o[1]);
            t.setTextColor(0xFFFFFFFF);
            t.setTextSize(17);
            row.addView(t);
            TextView d = new TextView(this);
            d.setText(o[2]);
            d.setTextColor(sel ? 0xFFE9FFF0 : 0xFFB8AEB0);
            d.setTextSize(12);
            row.addView(d);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = Theme.dp(this, 8);
            card.addView(row, lp);
            row.setOnClickListener(v -> {
                Prefs.setTranslateTo(this, o[0]);
                Logs.d(this, "translate: " + translateName());
                if (Prefs.translate(this) && verses != null) verses.warmUp(); // quoted verses come from Ang Biblia
                hideChooser();
                updateButtonIcon();
                android.widget.Toast.makeText(this, translateName(), android.widget.Toast.LENGTH_SHORT).show();
                if (after != null && !o[0].equals(now)) after.run();
            });
        }
        android.widget.FrameLayout.LayoutParams cl = new android.widget.FrameLayout.LayoutParams(
                getResources().getDisplayMetrics().widthPixels * 8 / 10, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        f.addView(card, cl);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        try {
            wm.addView(f, lp);
            chooser = f;
        } catch (Exception ignored) {
        }
    }

    private void hideChooser() {
        if (chooser == null) return;
        try {
            wm.removeView(chooser);
        } catch (Exception ignored) {
        }
        chooser = null;
    }

    /** A button sized to its label, for the sideways-scrolling row. */
    private android.widget.Button chip(String label, Runnable r) {
        android.widget.Button b = Theme.button(this, label, false);
        b.setMinHeight(Theme.dp(this, 40));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setTextSize(13);
        b.setSingleLine(true);
        b.setPadding(Theme.dp(this, 14), 0, Theme.dp(this, 14), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(Theme.dp(this, 6));
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> r.run());
        return b;
    }

    private boolean panelPaused, panelChanged;

    /** Close from the panel: reading paused by opening it carries on, with any new speed or Translate. */
    private void closePanel() {
        boolean carryOn = panelPaused && Speaker.get(this).isPaused();
        boolean changed = panelChanged;
        hidePanel();
        if (!carryOn) return;
        Logs.d(this, "panel closed, reading on" + (changed ? " with the new settings" : ""));
        if (changed) speakFrom(Math.max(0, currentLine));
        else Speaker.get(this).resume();
    }

    private void hidePanel() {
        panelPaused = false;
        if (panel == null) return;
        try {
            wm.removeView(panel);
        } catch (Exception ignored) {
        }
        panel = null;
        panelLp = null;
        panelScroll = null;
        lineViews.clear();
    }

    private void highlight(int line) {
        if (panel == null) return;
        for (int i = 0; i < lineViews.size(); i++) {
            TextView tv = lineViews.valueAt(i);
            boolean on = lineViews.keyAt(i) == line;
            tv.setTextColor(on ? Theme.BG : Theme.INK);
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(Theme.dp(this, 10));
            d.setColor(on ? Theme.GOLD : 0x00000000);
            tv.setBackground(d);
        }
        TextView cur = lineViews.get(line);
        ScrollView sv = panelScroll;
        // The panel can be closed before this runs (Close while reading): use this panel, never a later null.
        if (cur != null && sv != null) sv.post(() -> sv.smoothScrollTo(0, Math.max(0, cur.getTop() - Theme.dp(this, 40))));
    }

    /**
     * Covers the page's text with its translation, or takes the translation away. Only what is shown changes: the spoken
     * translation (Translate) stays as it was chosen.
     */
    private void toggleShownTranslation() {
        if (overlay == null) return;
        boolean was = overlay.isOn();
        if (!overlay.toggle()) {
            android.widget.Toast.makeText(this, was ? "Translation hidden" : "Can't read this screen. Try again in a moment.",
                    android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        android.widget.Toast.makeText(this, "Showing the translation. Tap \u201CHide translation\u201D to see the page again.",
                android.widget.Toast.LENGTH_LONG).show();
        // The reading's outline, the "who is speaking" label, the internet note and the button go back above the
        // translation (the owner: the outline was behind it), so the reading can be followed and the button tapped.
        raise(onScreenMark);
        raise(whoPill);
        raise(netNote);
        raise(button);
    }

    /** Fix a word closed: the shown translation comes back, once the page is in front again. */
    void fixClosed() {
        main.postDelayed(this::translationBack, 600);
    }

    /** The shown translation, paused for the scan, comes back, with the reading's outline and the button above it. */
    private void translationBack() {
        if (overlay == null || !overlay.resume()) return;
        raise(onScreenMark);
        raise(whoPill);
        raise(netNote);
        raise(button);
    }

    /** Puts one of ZYLENA's own windows back on top of the others (the newest window is drawn over the rest). */
    private void raise(View v) {
        if (v == null || v.getParent() == null || !(v.getLayoutParams() instanceof WindowManager.LayoutParams)) return;
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) v.getLayoutParams();
        try {
            wm.removeView(v);
            wm.addView(v, lp);
        } catch (Exception e) {
            Logs.d(this, "could not bring a window to the front: " + e);
        }
    }

    // ------------------------------------------------------ floating button

    @SuppressLint("ClickableViewAccessibility")
    private void showButton() {
        if (button != null) return;
        int size = buttonPx();
        button = new ImageView(this);
        int pad = size / 4;
        button.setPadding(pad, pad, pad, pad);
        button.setColorFilter(0xFF0D0B0C);
        button.setContentDescription("Read screen");
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFFF0D690, 0xFFD6AD55});
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke((int) getResources().getDisplayMetrics().density, 0x99FFFFFF);
        button.setBackground(bg);
        updateButtonIcon();

        DisplayMetrics dm = getResources().getDisplayMetrics();
        buttonLp = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        buttonLp.gravity = Gravity.TOP | Gravity.START;
        int x = Prefs.buttonX(this), y = Prefs.buttonY(this);
        buttonLp.x = x >= 0 ? x : dm.widthPixels - size - size / 4;
        buttonLp.y = y >= 0 ? y : dm.heightPixels / 2;
        Rect u = usableScreen();
        buttonLp.x = buttonLp.x + size / 2 < u.centerX() ? u.left : u.right - size; // on a side
        buttonLp.y = Math.max(u.top, Math.min(buttonLp.y, u.bottom - size));

        button.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                switch (ev.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        main.removeCallbacks(fade);
                        main.removeCallbacks(tuck);
                        // Tucked into the edge: this touch brings it out; a plain tap does nothing more.
                        wokeUp = tucked;
                        if (tucked) untuck();
                        button.animate().alpha(1f).setDuration(120).start();
                        downX = ev.getRawX();
                        downY = ev.getRawY();
                        if (snap != null) snap.cancel();
                        startX = buttonLp.x;
                        startY = buttonLp.y;
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = ev.getRawX() - downX, dy = ev.getRawY() - downY;
                        if (!dragging && Math.hypot(dx, dy) > 16) {
                            dragging = true;
                            showDismissTarget();
                        }
                        if (dragging) {
                            Rect u = usableScreen();
                            buttonLp.x = Math.max(u.left, Math.min(startX + (int) dx, u.right - buttonLp.width));
                            buttonLp.y = Math.max(u.top, Math.min(startY + (int) dy, u.bottom - buttonLp.height));
                            try {
                                wm.updateViewLayout(button, buttonLp);
                            } catch (Exception ignored) {
                            }
                            if (dismiss != null) dismiss.setAlpha(overDismiss(ev) ? 1f : 0.6f);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        boolean drop = dragging && overDismiss(ev);
                        removeDismissTarget();
                        if (drop) hideButtonForGood();
                        else if (dragging) snapToSide(true);
                        else if (ev.getAction() == MotionEvent.ACTION_UP && !wokeUp) tapButton();
                        fadeSoon();
                        return true;
                    default:
                        return false;
                }
            }
        });
        if (lockHidden || fsHidden) button.setVisibility(View.GONE);
        try {
            wm.addView(button, buttonLp);
            fadeSoon();
            if (Logs.toLogcat) {
                ImageView b = button;
                b.postDelayed(() -> {
                    int[] at = new int[2];
                    b.getLocationOnScreen(at);
                    Logs.t(this, "button at " + (at[0] + b.getWidth() / 2) + "," + (at[1] + b.getHeight() / 2));
                }, 500);
            }
        } catch (Exception e) {
            button = null;
        }
    }

    private TextView netNote;

    /** The app in front is not the one being read: the internet note and "who is speaking" don't show there. */
    private boolean awayFromReading;
    private final Runnable checkAway = this::checkAway;

    private void checkAway() {
        AccessibilityNodeInfo r = getRootInActiveWindow();
        if (r == null) return;
        String p = String.valueOf(r.getPackageName());
        // (ZYLENA's own cards and the pulled-down notifications leave things as they are.)
        if (p.equals(getPackageName()) || p.equals("com.android.systemui")) return;
        boolean away = !pkg.isEmpty() && !p.equals(pkg);
        if (away == awayFromReading) return;
        awayFromReading = away;
        Logs.d(this, away ? "notes hidden: " + p + " is in front" : "notes shown again: back in " + p);
        int vis = away ? View.GONE : View.VISIBLE;
        if (netNote != null) netNote.setVisibility(vis);
        if (whoPill != null) whoPill.setVisibility(vis);
    }

    /**
     * Under the button, while translating has stopped for want of internet: "Please connect to the internet to
     * translate". It goes when a translation works again, or after a while.
     */
    private void showNetNote(String why) {
        if (why == null) {
            hideNetNote();
            return;
        }
        main.removeCallbacks(netNoteGone);
        main.postDelayed(netNoteGone, 20_000);
        if (button == null || buttonLp == null) return;
        if (netNote == null) {
            TextView t = new TextView(this);
            t.setTextSize(14);
            t.setTextColor(0xFFFFFFFF);
            t.setTypeface(Theme.sansBold(this));
            int ph = Theme.dp(this, 10), pv = Theme.dp(this, 6);
            t.setPadding(ph, pv, ph, pv);
            t.setMaxWidth(Theme.dp(this, 230));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(Theme.dp(this, 12));
            bg.setColor(0xE6161113);
            bg.setStroke(Theme.dp(this, 1), 0xFFF0D690);
            t.setBackground(bg);
            netNote = t;
        }
        netNote.setText("\uD83D\uDCF6 " + why);
        if (netNote.getParent() == null) checkAway(); // (which app is in front now, before it first shows)
        netNote.setVisibility(awayFromReading ? View.GONE : View.VISIBLE);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int size = buttonLp.width;
        boolean right = buttonLp.x + size / 2 > dm.widthPixels / 2;
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | (right ? Gravity.END : Gravity.START);
        lp.x = right ? Math.max(0, dm.widthPixels - buttonLp.x - size) : Math.max(0, buttonLp.x);
        lp.y = buttonLp.y + size + Theme.dp(this, 6);
        try {
            if (netNote.getParent() == null) wm.addView(netNote, lp);
            else wm.updateViewLayout(netNote, lp);
        } catch (Exception e) {
            netNote = null;
        }
    }

    private final Runnable netNoteGone = this::hideNetNote;

    private void hideNetNote() {
        main.removeCallbacks(netNoteGone);
        if (netNote != null && netNote.getParent() != null) {
            try {
                wm.removeView(netNote);
            } catch (Exception ignored) {
            }
        }
        netNote = null;
    }

    // The button fades while idle so it doesn't get in the way, and lights up while reading or touched.
    private static final float IDLE_ALPHA = 0.4f;
    private final Runnable fade = () -> {
        if (button != null && !Speaker.get(this).isSpeaking()) button.animate().alpha(IDLE_ALPHA).setDuration(400).start();
    };

    private void fadeSoon() {
        main.removeCallbacks(fade);
        main.postDelayed(fade, 2500);
        main.removeCallbacks(tuck);
        main.postDelayed(tuck, 3000);
    }

    private boolean tucked, wokeUp;
    private android.animation.ValueAnimator tuckAnim;

    /** Like a phone's quick ball: untouched for 3 seconds, the button slides half into the screen's edge. */
    private final Runnable tuck = () -> {
        // (Not in the emulator test: it taps the button where it first appeared.)
        if (button == null || buttonLp == null || tucked || !Prefs.tuck(this) || Prefs.testMode(this)
                || panel != null || ReaderService.this.fan != null || ReaderService.this.dismiss != null) return;
        Rect u = usableScreen();
        int size = buttonLp.width;
        boolean right = buttonLp.x + size / 2 > u.centerX();
        tucked = true;
        slideButton(right ? u.right - size / 2 : u.left - size / 2);
    };

    /** Out of the edge again, fully on screen. */
    private void untuck() {
        if (button == null || buttonLp == null) return;
        if (tuckAnim != null) tuckAnim.cancel();
        Rect u = usableScreen();
        int size = buttonLp.width;
        boolean right = buttonLp.x + size / 2 > u.centerX();
        tucked = false;
        buttonLp.x = right ? u.right - size : u.left;
        try {
            wm.updateViewLayout(button, buttonLp);
        } catch (Exception ignored) {
        }
    }

    private void slideButton(int to) {
        if (tuckAnim != null) tuckAnim.cancel();
        tuckAnim = android.animation.ValueAnimator.ofInt(buttonLp.x, to);
        tuckAnim.setDuration(250);
        tuckAnim.addUpdateListener(a -> {
            if (button == null || buttonLp == null) return;
            buttonLp.x = (int) a.getAnimatedValue();
            try {
                wm.updateViewLayout(button, buttonLp);
            } catch (Exception ignored) {
            }
        });
        tuckAnim.start();
    }

    /** True when the floating button sits on the left side: ZYLENA's own swipes then use the right margin. */
    private boolean buttonOnLeft() {
        if (button == null || buttonLp == null) return false;
        return buttonLp.x + buttonLp.width / 2 < getResources().getDisplayMetrics().widthPixels / 2;
    }

    /**
     * Where ZYLENA's own swipe runs: a third of the way into the page, through the text (a moving finger
     * doesn't select or tap words). Not down the very edge: EGW Writings has a small arrow there that opens
     * the chapter list, and the floating button sits at the edges.
     */
    private float swipeX(Rect list) {
        return list.left + list.width() * 0.3f;
    }

    private View dismiss;

    /** A ✕ at the bottom while dragging: drop the button there to hide it. */
    private void showDismissTarget() {
        if (dismiss != null) return;
        int size = Theme.dp(this, 60);
        TextView x = new TextView(this);
        x.setText("\u2715");
        x.setTextSize(24);
        x.setTextColor(0xFFFFFFFF);
        x.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xCC8A2A33);
        bg.setStroke(Theme.dp(this, 2), 0xCCFFFFFF);
        x.setBackground(bg);
        x.setAlpha(0.6f);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(size, size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = Theme.dp(this, 48);
        try {
            wm.addView(x, lp);
            dismiss = x;
        } catch (Exception ignored) {
        }
    }

    private boolean overDismiss(MotionEvent ev) {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        float cx = dm.widthPixels / 2f, cy = dm.heightPixels - Theme.dp(this, 78);
        return Math.hypot(ev.getRawX() - cx, ev.getRawY() - cy) < Theme.dp(this, 70);
    }

    private void removeDismissTarget() {
        if (dismiss == null) return;
        try {
            wm.removeView(dismiss);
        } catch (Exception ignored) {
        }
        dismiss = null;
    }

    /** Brings the paragraph being read back into view (after scrolling away from it by hand). */
    private void locateHighlight() {
        Speaker sp = Speaker.get(this);
        if (markFirst < 0 || (!sp.isSpeaking() && !sp.isPaused())) {
            android.widget.Toast.makeText(this, "Nothing is being read right now", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        Logs.d(this, "locate the paragraph being read: " + markFirst);
        int first = markFirst, last = markLast;
        if (scanned) {
            putInView(first, last, Math.max(0f, markAlong), true, () -> {
                if (markFirst == first) markOnScreen(first, last);
            });
        } else {
            markedFirst = -1; // counts as a paragraph start: the page is turned to it again
            checksFor = -1;
            markOnScreen(first, last);
        }
    }

    /** Pauses and opens "Fix a word" on the whole page being read (or just read), as the voice says it. */
    private void fixWord() {
        Speaker sp = Speaker.get(this);
        java.util.ArrayList<String> page = sp.pageSpoken();
        if (page.isEmpty()) {
            android.widget.Toast.makeText(this, "Read a page first. Then Fix a word shows it, and you can correct any word in it.",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        int at = sp.pageAt();
        java.util.ArrayList<String> langs = sp.pageLangs();
        if (sp.isSpeaking()) sp.pause();
        main.removeCallbacks(earlyTurn);
        // The shown translation is taken away while a word is fixed (it covered the page and the fix box), and comes back after.
        if (overlay != null) overlay.pause("a word is fixed");
        startActivity(new android.content.Intent(this, FixActivity.class)
                .putStringArrayListExtra(FixActivity.EXTRA_PAGE, page)
                .putExtra(FixActivity.EXTRA_AT, at)
                .putStringArrayListExtra(FixActivity.EXTRA_LANGS, langs)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP));
    }

    /** ZYLENA's settings, with the search box ready to type in: every control can be found by its name. */
    private void openSettingsSearch() {
        startActivity(new android.content.Intent(this, MainActivity.class).putExtra("focus_search", true)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP));
    }

    private void runShortcut(String id) {
        Speaker sp = Speaker.get(this);
        Logs.d(this, "shortcut: " + id);
        switch (id) {
            case "scan":
                scanAgain();
                break;
            case "translate":
                chooseTranslate(() -> {
                    if (sp.isSpeaking() || sp.isPaused()) speakFrom(Math.max(0, currentLine));
                });
                break;
            case "locate":
                locateHighlight();
                break;
            case "settings":
                startActivity(new android.content.Intent(this, MainActivity.class)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP));
                break;
            case "search":
                openSettingsSearch();
                break;
            case "pause":
                if (sp.isPaused()) sp.resume();
                else if (sp.isSpeaking()) sp.pause();
                break;
            case "play":
                toggle(); // nothing going on: reads the screen (the log says "button: read")
                break;
            case "stop":
                Logs.d(this, "button: stop");
                saveFor = -1;
                cancelScan();
                sp.stop();
                break;
            case "back":
                sp.skip(-1);
                break;
            case "off":
                turnOff();
                break;
            case "skip":
                sp.skip(1);
                break;
            case "top":
                if (lines.isEmpty()) readScreen();
                else speakFrom(0);
                break;
            case "picture":
                readPictureText();
                break;
            case "audio":
                saveAudio();
                break;
            case "panel":
                showPanel();
                break;
            case "here":
                pickStart();
                break;
            case "showtr":
                toggleShownTranslation();
                break;
            case "now":
                toggleNowCard();
                break;
            case "fix":
                fixWord();
                break;
            case "wrong":
                markWrong();
                break;
        }
    }

    private android.widget.FrameLayout fan;

    // ---- "What's playing": a small card that says, in plain words, who is speaking and how ----

    private LinearLayout nowCard;
    private TextView nowText;
    private WindowManager.LayoutParams nowLp;
    private final Runnable nowTick = new Runnable() {
        @Override
        public void run() {
            if (nowCard == null) return;
            fillNowCard();
            main.postDelayed(this, 1000);
        }
    };

    @SuppressLint("ClickableViewAccessibility")
    // ---- "That was wrong": the fault list ----

    private View faultCard;
    private final Runnable hideFault = this::hideFaultCard;

    /**
     * The owner heard something wrong: the sentence being said and the one before it are saved on the fault list at once,
     * with who said them, in which voice and how. A small card then asks what was wrong (one tap, or skip it: it goes away
     * by itself). Reading is not stopped, unless they choose to type a note.
     */
    private void markWrong() {
        Speaker sp = Speaker.get(this);
        java.util.List<Speaker.Now> parts = sp.recentParts();
        StringBuilder d = new StringBuilder();
        String app = pkg == null || pkg.isEmpty() ? "" : appLabel(pkg);
        if (!app.isEmpty()) d.append("app: ").append(app).append('\n');
        if (parts.isEmpty()) d.append("nothing had been read yet\n");
        for (int k = 0; k < parts.size(); k++) {
            Speaker.Now n = parts.get(k);
            String said = n.text == null ? "" : n.text.replace('\n', ' ');
            if (said.length() > 400) said = said.substring(0, 400) + "\u2026";
            d.append(k == parts.size() - 1 ? "being said: " : "just before: ").append('"').append(TextPrep.unmark(said)).append("\"\n");
            d.append("  by ").append(n.who).append(" \u00B7 ").append(n.voice).append('\n');
            d.append("  ").append(n.effect).append(" \u00B7 feeling ").append(n.feeling).append(" \u00B7 ").append(n.tone).append(" \u00B7 ").append(n.levels).append('\n');
        }
        Faults.add(this, true, "that was wrong", d.toString());
        Logs.d(this, "MARK sounded wrong: " + sp.describeCurrent());
        showFaultCard();
    }

    /**
     * A word sounded wrong (said badly): the words heard just then are saved on the fault list at once, with the voice,
     * so the log lists them all for new pronunciations. Nothing to answer, and reading goes on.
     */
    private void markSoundsWrong() {
        Speaker sp = Speaker.get(this);
        String near = sp.wordsNow();
        if (near.isEmpty()) {
            android.widget.Toast.makeText(this, "Nothing is being read now.", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        StringBuilder d = new StringBuilder();
        String app = pkg == null || pkg.isEmpty() ? "" : appLabel(pkg);
        if (!app.isEmpty()) d.append("app: ").append(app).append('\n');
        d.append("heard: \"").append(near).append("\"\n");
        Speaker.Now n = sp.now;
        if (n != null) d.append("  by ").append(n.who).append(" \u00B7 ").append(n.voice).append('\n');
        Faults.add(this, true, "sounds wrong", d.toString());
        Logs.d(this, "MARK sounds wrong: " + near);
        String[] whole = sp.sentenceNow();
        if (whole != null) WrongWords.add(this, app, whole[0], whole[1], whole[2]); // to fix later, in "Words to fix"
        faultButton(); // (the count goes up)
        android.widget.Toast.makeText(this, "Saved in Words to fix: " + (near.length() > 60 ? near.substring(0, 60) + "\u2026" : near), android.widget.Toast.LENGTH_SHORT).show();
    }

    private void showFaultCard() {
        hideFaultCard();
        // While "What's playing" is open (the owner is checking how it reads), the question is asked on that card.
        if (nowCard != null && nowFaultBox != null) {
            nowFaultBox.removeAllViews();
            TextView q = Theme.body(this, "\u2691  Saved. What was wrong?", Theme.GOLD_LIGHT, 13);
            q.setTypeface(Theme.sansBold(this));
            nowFaultBox.addView(q);
            addFaultChips(nowFaultBox);
            main.postDelayed(hideFault, 15000);
            return;
        }
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dp(this, 16));
        bg.setColor(0xF0161113);
        bg.setStroke(Theme.dp(this, 1), Theme.LINE_STRONG);
        card.setBackground(bg);
        int p = Theme.dp(this, 12);
        card.setPadding(p, p, p, p);
        TextView title = Theme.body(this, "\u2691  Saved. What was wrong?", Theme.GOLD_LIGHT, 14);
        title.setTypeface(Theme.sansBold(this));
        card.addView(title);
        addFaultChips(card);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams((int) (dm.widthPixels * 0.86f), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = (int) (dm.widthPixels * 0.07f);
        lp.y = usableScreen().top + Theme.dp(this, 60);
        try {
            wm.addView(card, lp);
            faultCard = card;
        } catch (Exception e) {
            Logs.d(this, "that was wrong: could not show the card (" + e + ")");
            android.widget.Toast.makeText(this, "Saved on the fault list.", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        // Not answered: it goes away by itself, and the fault stays saved.
        main.postDelayed(hideFault, 10000);
    }

    /** The answers to "What was wrong?", two to a row. */
    private void addFaultChips(LinearLayout card) {
        int p = Theme.dp(this, 12);
        String[][] what = {{"A word", "word"}, {"The voice", "voice"}, {"A long pause", "pause"}, {"Wrong part read", "part"},
                {"Type a note\u2026", "note"}, {"Done", "done"}};
        LinearLayout row = null;
        for (int k = 0; k < what.length; k++) {
            if (k % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                card.addView(row, Theme.spaced(this, 8));
            }
            final String id = what[k][1], label = what[k][0];
            row.addView(faultChip(label, id.equals("done"), v -> faultChosen(id, label)), chipLp(k % 2 == 0));
        }
    }

    private TextView faultChip(String label, boolean plain, View.OnClickListener tap) {
        int p = Theme.dp(this, 12);
        TextView chip = Theme.body(this, label, Theme.INK, 14);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(p, p * 2 / 3, p, p * 2 / 3);
        GradientDrawable cb = new GradientDrawable();
        cb.setCornerRadius(Theme.dp(this, 12));
        cb.setColor(plain ? 0x00000000 : Theme.WINE);
        cb.setStroke(Theme.dp(this, 1), Theme.LINE_STRONG);
        chip.setBackground(cb);
        chip.setContentDescription(label);
        chip.setOnClickListener(tap);
        return chip;
    }

    private LinearLayout.LayoutParams chipLp(boolean gapAfter) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (gapAfter) lp.setMarginEnd(Theme.dp(this, 8));
        return lp;
    }

    private void faultChosen(String id, String label) {
        hideFaultCard();
        if (id.equals("done")) return;
        if (!id.equals("note")) Faults.addToLast(this, "what: " + label.toLowerCase(java.util.Locale.ROOT));
        if (id.equals("note") || id.equals("word")) {
            // Typing needs reading to wait; it goes on when the box is closed.
            Speaker sp = Speaker.get(this);
            boolean was = sp.isSpeaking() && !sp.isPaused();
            if (was) sp.pause();
            startActivity(new android.content.Intent(this, FaultNoteActivity.class)
                    .putExtra(FaultNoteActivity.EXTRA_RESUME, was)
                    .putExtra(FaultNoteActivity.EXTRA_HINT, id.equals("word") ? "Which word, and how should it sound? For example: Schabowski = Sha-bov-ski" : "")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP));
            return;
        }
        android.widget.Toast.makeText(this, "Saved. Send the log when you are done: the faults are at the top.", android.widget.Toast.LENGTH_SHORT).show();
    }

    private void hideFaultCard() {
        main.removeCallbacks(hideFault);
        // On "What's playing": back to its button.
        if (nowFaultBox != null) faultButton();
        if (faultCard == null) return;
        try {
            wm.removeView(faultCard);
        } catch (Exception ignored) {
        }
        faultCard = null;
    }

    /** Where "What's playing" asks what was wrong; between times it holds the "That was wrong" button and the count. */
    private LinearLayout nowFaultBox;

    private void faultButton() {
        if (nowFaultBox == null) return;
        nowFaultBox.removeAllViews();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // "Sounds wrong": one tap while listening saves the words just heard (no questions, reading goes on).
        row.addView(faultChip("\uD83D\uDD0A  Sounds wrong", false, v -> markSoundsWrong()), chipLp(true));
        row.addView(faultChip("\u2691  That was wrong", false, v -> markWrong()), chipLp(false));
        nowFaultBox.addView(row);
        int n = Faults.count(this);
        TextView count = Theme.body(this, n == 0 ? "No faults saved" : n == 1 ? "1 fault saved" : n + " faults saved", Theme.MUTED, 12);
        count.setPadding(0, Theme.dp(this, 6), 0, 0);
        nowFaultBox.addView(count);
        int fix = WrongWords.count(this);
        if (fix == 0) return;
        TextView open = Theme.body(this, "\u270E  Words to fix (" + fix + ")", Theme.GOLD_LIGHT, 14);
        open.setPadding(0, Theme.dp(this, 8), 0, Theme.dp(this, 6));
        open.setOnClickListener(v -> {
            hideNowCard();
            startActivity(new android.content.Intent(this, WrongWordsActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        });
        nowFaultBox.addView(open);
    }

    private void toggleNowCard() {
        if (nowCard != null) {
            hideNowCard();
            return;
        }
        Logs.d(this, "what's playing: shown");
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dp(this, 16));
        bg.setColor(0xE6161113);
        bg.setStroke(Theme.dp(this, 1), Theme.LINE_STRONG);
        card.setBackground(bg);
        int p = Theme.dp(this, 12);
        card.setPadding(p, p / 2, p / 2, p);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = Theme.body(this, "\uD83D\uDCCA  What's playing", Theme.GOLD_LIGHT, 14);
        title.setTypeface(Theme.sansBold(this));
        top.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView close = Theme.body(this, "\u2715", Theme.INK, 18);
        close.setPadding(p, p / 2, p / 2, p / 2);
        close.setContentDescription("Close");
        close.setOnClickListener(v -> hideNowCard());
        top.addView(close);
        card.addView(top);
        nowText = Theme.body(this, "", Theme.INK, 13);
        nowText.setLineSpacing(0, 1.15f);
        nowText.setPadding(0, Theme.dp(this, 4), Theme.dp(this, 6), 0);
        card.addView(nowText);
        // Open means the owner is checking how it reads: "That was wrong" is right here.
        nowFaultBox = new LinearLayout(this);
        nowFaultBox.setOrientation(LinearLayout.VERTICAL);
        card.addView(nowFaultBox, Theme.spaced(this, 10));
        faultButton();
        TextView hint = Theme.body(this, "Drag the title to move it. Hold the card to copy what it says.", Theme.MUTED, 11);
        hint.setPadding(0, Theme.dp(this, 6), 0, 0);
        card.addView(hint);
        // Drag by the title row.
        final float[] down = new float[4];
        top.setOnTouchListener((v, ev) -> {
            switch (ev.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = ev.getRawX();
                    down[1] = ev.getRawY();
                    down[2] = nowLp.x;
                    down[3] = nowLp.y;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    nowLp.x = Math.round(down[2] + ev.getRawX() - down[0]);
                    nowLp.y = Math.round(down[3] + ev.getRawY() - down[1]);
                    try {
                        wm.updateViewLayout(nowCard, nowLp);
                    } catch (Exception ignored) {
                    }
                    return true;
                default:
                    return false;
            }
        });
        card.setOnLongClickListener(v -> {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("What's playing", nowText.getText()));
            android.widget.Toast.makeText(this, "Copied. Paste it in a message to send it.", android.widget.Toast.LENGTH_SHORT).show();
            return true;
        });
        DisplayMetrics dm = getResources().getDisplayMetrics();
        nowLp = new WindowManager.LayoutParams((int) (dm.widthPixels * 0.86f), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        nowLp.gravity = Gravity.TOP | Gravity.START;
        nowLp.x = (int) (dm.widthPixels * 0.07f);
        nowLp.y = usableScreen().top + Theme.dp(this, 60);
        try {
            wm.addView(card, nowLp);
            nowCard = card;
        } catch (Exception e) {
            Logs.d(this, "what's playing: could not show the card (" + e + ")");
            return;
        }
        Speaker.get(this).nowChanged = this::fillNowCard;
        main.post(nowTick);
    }

    private void hideNowCard() {
        main.removeCallbacks(nowTick);
        Speaker.get(this).nowChanged = null;
        nowFaultBox = null;
        if (nowCard == null) return;
        try {
            wm.removeView(nowCard);
        } catch (Exception ignored) {
        }
        nowCard = null;
        Logs.d(this, "what's playing: hidden");
    }

    /** The card's words: what ZYLENA is doing, and who is speaking in which voice, plainly. */
    private void fillNowCard() {
        if (nowCard == null || nowText == null) return;
        Speaker sp = Speaker.get(this);
        String doing = scanning ? "Scanning the page before reading\u2026" : placing || goingUp ? "Going to where reading starts\u2026"
                : sp.isPaused() ? "Paused" : sp.isSpeaking() ? "Reading" : "Not reading";
        StringBuilder t = new StringBuilder();
        t.append("Now: ").append(doing).append('\n');
        String app = pkg == null || pkg.isEmpty() ? "" : appLabel(pkg);
        if (!app.isEmpty()) t.append("App: ").append(app).append(TextPrep.faithApp ? " (religious: only God, Jesus, the Spirit and Satan have voices)" : " (story: every character has a voice)").append('\n');
        t.append("Translate: ").append(Prefs.translate(this) ? translateName().replace("Translate: ", "") : "off");
        // (In a religious app, Tagalog is always the formal kind, as in a printed book.)
        if (Prefs.translate(this) && !"en".equals(Prefs.translateTo(this))) t.append(TextPrep.faithApp ? " (formal, religious app)" : " (" + Prefs.tagStyle(this) + ")");
        t.append('\n');
        Speaker.Now n = sp.now;
        if (n != null && (sp.isSpeaking() || sp.isPaused())) {
            t.append('\n');
            t.append("Speaking: ").append(n.who).append('\n');
            t.append("Voice: ").append(n.voice).append('\n');
            t.append("Sound: ").append(n.effect).append('\n');
            t.append("Feeling: ").append(n.feeling).append('\n');
            t.append("Said as: ").append(n.tone).append('\n');
            t.append("Kind of text: ").append(n.kind).append('\n');
            t.append(n.levels).append('\n');
            if (n.total > 0) t.append("Part ").append(n.run + 1).append(" of ").append(n.total).append('\n');
        }
        String fell = sp.phoneVoiceNote();
        if (!fell.isEmpty()) t.append("Online voice: ").append(fell);
        nowText.setText(t.toString().trim());
    }

    private String appLabel(String p) {
        try {
            return String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(p, 0)));
        } catch (Exception e) {
            return p;
        }
    }

    // ---- "Read from here": touch a paragraph on the page itself and reading starts there ----

    /** The paragraph touched, until the reading that starts from it has found it. */
    private String startText;
    private long startTextAt;
    private android.widget.FrameLayout picker;

    /** The line of what was read that is the paragraph touched (the same text, or most of it); -1 if none. */
    private int lineLike(String want) {
        int at = lines.indexOf(want);
        if (at >= 0) return at;
        String w = want.trim();
        String head = w.length() > 40 ? w.substring(0, 40) : w;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i).trim();
            if (l.isEmpty()) continue;
            if (l.startsWith(head) || w.startsWith(l.length() > 40 ? l.substring(0, 40) : l) || (l.length() > 20 && w.contains(l)) || (w.length() > 20 && l.contains(w))) return i;
        }
        return -1;
    }

    /** Dims the screen a little: the next touch on the page picks the paragraph to read from. */
    @SuppressLint("ClickableViewAccessibility")
    private void pickStart() {
        if (picker != null) return;
        hideFan();
        if (panel != null) closePanel();
        Speaker sp = Speaker.get(this);
        if (sp.isSpeaking() || sp.isPaused() || scanning || placing) {
            cancelScan();
            sp.stop();
        }
        Logs.d(this, "read from here: waiting for a touch on the page");
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        f.setBackgroundColor(0x26000000);
        TextView tip = Theme.body(this, "\uD83D\uDC46  Touch the paragraph to start reading there\n(tap here to cancel)", 0xFF1A1410, 15);
        tip.setGravity(Gravity.CENTER);
        tip.setTypeface(Theme.sansBold(this));
        int ph = Theme.dp(this, 16), pv = Theme.dp(this, 10);
        tip.setPadding(ph, pv, ph, pv);
        GradientDrawable tbg = new GradientDrawable();
        tbg.setCornerRadius(Theme.dp(this, 18));
        tbg.setColor(0xF2F0D690);
        tip.setBackground(tbg);
        android.widget.FrameLayout.LayoutParams tlp = new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        tlp.topMargin = usableScreen().top + Theme.dp(this, 8);
        f.addView(tip, tlp);
        tip.setOnClickListener(v -> {
            Logs.d(this, "read from here: cancelled");
            hidePicker();
        });
        f.setOnTouchListener((v, ev) -> {
            if (ev.getAction() != MotionEvent.ACTION_UP) return true;
            int x = Math.round(ev.getRawX()), y = Math.round(ev.getRawY());
            hidePicker();
            main.postDelayed(() -> startAtTouch(x, y), 120);
            return true;
        });
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        try {
            wm.addView(f, lp);
            picker = f;
        } catch (Exception e) {
            Logs.d(this, "read from here: could not cover the screen (" + e + ")");
        }
    }

    private void hidePicker() {
        if (picker == null) return;
        try {
            wm.removeView(picker);
        } catch (Exception ignored) {
        }
        picker = null;
    }

    /** The paragraph under the touch is outlined for a moment, then reading starts from it. */
    private void startAtTouch(int x, int y) {
        ask(this::readSnap, sn -> {
            if (sn == null || sn.lines == null || sn.rects == null) {
                Logs.d(this, "read from here: no text on this screen");
                android.widget.Toast.makeText(this, "No text found there.", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            int hit = -1;
            long best = Long.MAX_VALUE;
            int n = Math.min(sn.lines.size(), sn.rects.size());
            for (int i = 0; i < n; i++) {
                Rect r = sn.rects.get(i);
                if (r == null || !r.contains(x, y) || sn.lines.get(i).trim().isEmpty()) continue;
                long area = (long) r.width() * r.height();
                if (area < best) {
                    best = area;
                    hit = i;
                }
            }
            // Between two paragraphs: the nearest one, if it is close.
            if (hit < 0) {
                int near = Theme.dp(this, 60);
                for (int i = 0; i < n; i++) {
                    Rect r = sn.rects.get(i);
                    if (r == null || r.isEmpty() || x < r.left - near || x > r.right + near || sn.lines.get(i).trim().isEmpty()) continue;
                    int d = y < r.top ? r.top - y : y > r.bottom ? y - r.bottom : 0;
                    if (d < near) {
                        near = d;
                        hit = i;
                    }
                }
            }
            if (hit < 0) {
                Logs.d(this, "read from here: nothing to read at " + x + "," + y);
                android.widget.Toast.makeText(this, "No text there. Touch a paragraph.", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            Rect r = sn.rects.get(hit);
            Logs.d(this, "read from here: touched " + x + "," + y + ", paragraph at " + r.toShortString() + ": " + Logs.snip(sn.lines.get(hit)));
            flashOutline(r);
            // EGW Writings with Translate on Tagalog: this paragraph's own Tagalog (the book's Tagalog edition) is opened,
            // and reading starts at the same paragraph there.
            final String touched = sn.lines.get(hit);
            boolean opened = fromOfficial;
            fromOfficial = false;
            if (!opened && official != null && official.startAt(r, () -> {
                if (!opening) return;
                opening = false;
                hideBanner();
                String code = official.target();
                Rect at = code == null ? null : official.locate(code);
                fromOfficial = true;
                if (at != null) startAtTouch(at.left - Theme.dp(this, 12), at.centerY());
                else if (code != null) startAtTouch(usableScreen().centerX(), usableScreen().top + Theme.dp(this, 120)); // (its end is further down)
                else { // no Tagalog edition: read from the touched paragraph, translated
                    fromOfficial = false;
                    startText = touched;
                    startTextAt = android.os.SystemClock.uptimeMillis();
                    readScreen(0);
                }
            })) {
                opening = true;
                showBanner("Opening the Tagalog book\u2026");
                return;
            }
            startText = sn.lines.get(hit);
            startTextAt = android.os.SystemClock.uptimeMillis();
            main.postDelayed(() -> readScreen(0), 450);
        });
    }

    /** A gold outline around the paragraph touched, for a moment. */
    private void flashOutline(Rect r) {
        View v = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(Theme.dp(this, 8));
        g.setColor(0x33F0D690);
        g.setStroke(Theme.dp(this, 3), Theme.GOLD);
        v.setBackground(g);
        int m = Theme.dp(this, 4);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(r.width() + 2 * m, r.height() + 2 * m,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = r.left - m;
        lp.y = r.top - m;
        try {
            wm.addView(v, lp);
            main.postDelayed(() -> {
                try {
                    wm.removeView(v);
                } catch (Exception ignored) {
                }
            }, 1200);
        } catch (Exception ignored) {
        }
    }

    /**
     * GCash and bank apps refuse to work while an app that can read the screen is on. ZYLENA switches itself off (Android lets an
     * accessibility service do that, not switch itself on): back on with the accessibility shortcut or in Settings.
     */
    private void turnOff() {
        Logs.d(this, "turned off from the menu");
        cancelScan();
        Speaker.get(this).stop();
        android.widget.Toast.makeText(this, "ZYLENA is off. To turn it on again: hold both volume keys for 3 seconds "
                + "(if ZYLENA is your accessibility shortcut), or Settings \u2192 Accessibility \u2192 ZYLENA.", android.widget.Toast.LENGTH_LONG).show();
        main.postDelayed(this::disableSelf, 300);
    }

    /** A tap on the button: the shortcuts open (or close, or the panel closes). Reading starts and stops from there. */
    private void tapButton() {
        button.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        if (panel != null) closePanel();
        else if (fan != null) hideFan();
        else showFan();
    }

    /**
     * Tap the button: a column of shortcuts opens beside it, like a phone's quick ball. At the top, Read / Pause /
     * Resume and Stop, as fits what is going on; then the four chosen in Controls; "All controls" opens the full panel.
     * Tap anywhere else to close it.
     */
    @SuppressLint("ClickableViewAccessibility")
    private void showFan() {
        if (fan != null || button == null) return;
        List<String[]> items = new ArrayList<>(Shortcuts.chosen(this));
        // Play and pause are always at the top, so "Pause / Resume" is not needed twice.
        for (int k = items.size() - 1; k >= 0; k--) if (items.get(k)[0].equals("pause")) items.remove(k);
        Speaker spk = Speaker.get(this);
        List<String[]> top = new ArrayList<>();
        if (spk.isSaving()) top.add(new String[]{"stop", "\u23F9", "Stop saving the audio"});
        else if (scanning || placing) top.add(new String[]{"stop", "\u23F9", "Stop"});
        else if (spk.isSpeaking()) {
            top.add(new String[]{"pause", "\u23F8", "Pause"});
            top.add(new String[]{"stop", "\u23F9", "Stop"});
        } else if (spk.isPaused()) {
            top.add(new String[]{"pause", "\u25B6", "Resume"});
            top.add(new String[]{"stop", "\u23F9", "Stop"});
        } else top.add(new String[]{"play", "\u25B6", "Read this screen"});
        // (Not twice when "That was wrong" is one of the four chosen.)
        boolean wrongChosen = false;
        for (String[] it : items) wrongChosen |= it[0].equals("wrong");
        if (!wrongChosen) items.add(new String[]{"wrong", "\u2691", "That was wrong"});
        boolean hereChosen = false;
        for (String[] it : items) hereChosen |= it[0].equals("here");
        if (!hereChosen) items.add(0, new String[]{"here", "\uD83D\uDC46", "Read from here"});
        boolean nowChosen = false;
        for (String[] it : items) nowChosen |= it[0].equals("now");
        if (!nowChosen) items.add(new String[]{"now", "\uD83D\uDCCA", nowCard != null ? "Hide what's playing" : "What's playing"});
        boolean showChosen = false;
        for (String[] it : items) showChosen |= it[0].equals("showtr");
        if (!showChosen) items.add(Math.min(items.size(), 1), Shortcuts.find("showtr"));
        items.add(new String[]{"panel", "\u2630", "All controls"});
        items.add(new String[]{"search", "\uD83D\uDD0D", "Search settings"});
        items.add(new String[]{"off", "\u23FB", "Turn off ZYLENA (for GCash, banks)"});
        items.addAll(0, top);
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        f.setBackgroundColor(0x33000000);
        f.setOnClickListener(v -> {
            Logs.d(this, "shortcuts closed (tapped beside them)");
            hideFan();
        });
        // (For the phone test: where a touch landed, to tell a missed row from a lost touch.)
        if (Prefs.testMode(this)) f.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) Logs.t(this, "fan touched at " + (int) ev.getRawX() + "," + (int) ev.getRawY());
            return false;
        });
        // A short column of labelled rows beside the button (no overlapping circles): small, with text that is easy to read.
        // The size and the opacity are set in Controls; the words stay solid whatever the opacity.
        final float scale = Math.max(0.6f, Math.min(1.4f, Prefs.fanScale(this)));
        final int alpha = Math.round(255 * Math.max(30f, Math.min(100f, Prefs.fanOpacity(this))) / 100f);
        final int ballSize = Theme.dp(this, Math.round(34 * scale));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        // The rows line up on the button's side, so short ones sit next to it rather than out in the middle. (Set before
        // the first layout, so the places the phone test reads are the rows' real places.)
        if (buttonLp != null) col.setGravity(buttonLp.x + buttonLp.width / 2 > getResources().getDisplayMetrics().widthPixels / 2
                ? Gravity.END : Gravity.START);
        for (String[] it0 : items) {
            String[] it = it0;
            boolean shownTr = it0[0].equals("showtr") && overlay != null && overlay.isOn();
            boolean on = it0[0].equals("translate") && Prefs.translate(this) || shownTr;
            boolean isTr = it0[0].equals("translate");
            if (shownTr) it = new String[]{it0[0], it0[1], "Hide translation"};
            else if (on) it = new String[]{it0[0], it0[1], translateName().replace("Translate: ", "") + ": ON"};
            else if (isTr) it = new String[]{it0[0], it0[1], "Translate: OFF"};
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int padH = Theme.dp(this, Math.round(6 * scale)), padV = Theme.dp(this, Math.round(4 * scale));
            row.setPadding(padH, padV, Theme.dp(this, Math.round(14 * scale)), padV);
            GradientDrawable pill = new GradientDrawable();
            pill.setCornerRadius(Theme.dp(this, 40));
            pill.setColor(0xFF161113);
            pill.setStroke(Theme.dp(this, 1), on ? 0xFF7BE495 : Theme.LINE_STRONG);
            pill.setAlpha(alpha);
            row.setBackground(pill);
            TextView ball = new TextView(this);
            ball.setText(it[1]);
            ball.setTextSize(15 * scale);
            ball.setGravity(Gravity.CENTER);
            ball.setTextColor(0xFF0D0B0C);
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    on ? new int[]{0xFF7BE495, 0xFF2EAD5B} : isTr ? new int[]{0xFF8A8A8A, 0xFF5E5E5E} : new int[]{0xFFF0D690, 0xFFD6AD55});
            bg.setShape(GradientDrawable.OVAL);
            bg.setAlpha(alpha);
            ball.setBackground(bg);
            ball.setContentDescription(it[2]);
            row.addView(ball, new LinearLayout.LayoutParams(ballSize, ballSize));
            TextView name = new TextView(this);
            name.setText(it[2]);
            name.setTextSize(15 * scale);
            name.setTextColor(0xFFFFFFFF);
            name.setTypeface(Theme.sansBold(this));
            name.setMaxLines(1);
            name.setPadding(Theme.dp(this, Math.round(10 * scale)), 0, 0, 0);
            row.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            final String id = it[0];
            row.setTag(id);
            row.setOnClickListener(v -> {
                hideFan();
                runShortcut(id);
            });
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rp.topMargin = Theme.dp(this, Math.round(5 * scale));
            col.addView(row, rp);
        }
        f.addView(col, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        try {
            wm.addView(f, lp);
            fan = f;
        } catch (Exception e) {
            return;
        }
        Logs.d(this, "shortcuts opened");
        Speaker.get(this).wakeOnlineVoice(); // (Play is likely next: the online voice is ready for it)
        // Placed once the window is up: on the side of the button that has room, as high as the button, kept on the screen.
        f.post(() -> {
            if (fan != f || button == null) return;
            int[] o = new int[2], b = new int[2];
            f.getLocationOnScreen(o);
            button.getLocationOnScreen(b);
            int cx = b[0] + button.getWidth() / 2 - o[0], cy = b[1] + button.getHeight() / 2 - o[1];
            boolean right = cx > f.getWidth() / 2;
            int gap = Theme.dp(this, 8), w = col.getWidth(), h = col.getHeight();
            int x = right ? cx - button.getWidth() / 2 - gap - w : cx + button.getWidth() / 2 + gap;
            int y = cy - h / 2;
            col.setX(Math.max(0, Math.min(f.getWidth() - w, x)));
            col.setY(Math.max(0, Math.min(f.getHeight() - h, y)));
            // (For the phone test: where each shortcut is, once placed: "fan play at x,y", "fan here at x,y", ...)
            if (Prefs.testMode(this)) f.post(() -> {
                for (int k = 0; k < col.getChildCount(); k++) {
                    View row = col.getChildAt(k);
                    String tag = row.getTag() instanceof String ? (String) row.getTag() : null;
                    if (tag == null) continue;
                    int[] at = new int[2];
                    row.getLocationOnScreen(at);
                    Logs.t(this, "fan " + tag + " at " + (at[0] + row.getWidth() / 2) + "," + (at[1] + row.getHeight() / 2));
                }
            });
        });
    }

    private void hideFan() {
        if (fan == null) return;
        try {
            wm.removeView(fan);
        } catch (Exception ignored) {
        }
        fan = null;
    }

    /** Forgets this page's scan and reads it again from the top, scanning first. */
    private void scanAgain() {
        Logs.d(this, "scan again");
        hidePanel();
        Speaker.get(this).stop();
        spots.clear();
        scanOrder.clear();
        scanPkg = "";
        // From the top: forget where reading stopped on this page.
        LinkedList<String> list = marks.get(pkg);
        if (list != null && lines != null && list.removeIf(m -> lines.contains(m))) saveMarks();
        currentLine = -1;
        main.postDelayed(this::readScreen, 300); // the panel goes away first
    }

    private TextView banner;

    /** A message at the top of the screen that stays until the scan is done, so nothing looks broken meanwhile. */
    private void showBanner(String text) {
        if (wm == null) return;
        if (banner != null) {
            banner.setText(text);
            return;
        }
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(0xFF0D0B0C);
        t.setTextSize(15);
        int ph = Theme.dp(this, 16), pv = Theme.dp(this, 10);
        t.setPadding(ph, pv, ph, pv);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dp(this, 99));
        bg.setColor(0xF2F0D690);
        t.setBackground(bg);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = usableScreen().top + Theme.dp(this, 8);
        try {
            wm.addView(t, lp);
            banner = t;
        } catch (Exception ignored) {
        }
    }

    // ---- "Show who is speaking": a small label at the top of the screen ----

    private TextView whoPill;
    private final Runnable whoTick = new Runnable() {
        @Override
        public void run() {
            if (whoPill == null) return;
            Speaker sp = Speaker.get(ReaderService.this);
            if (!sp.isSpeaking() && !sp.isPaused()) {
                hideWho();
                return;
            }
            main.postDelayed(this, 1000);
        }
    };

    /** Another part started: the label says who is speaking now (when "Show who is speaking" is on). */
    private void showWho() {
        Speaker.Now n = Speaker.get(this).now;
        if (n == null || n.badge.isEmpty() || !Prefs.flag(this, "show_speaker", true) || wm == null) {
            hideWho();
            return;
        }
        String text = "\uD83C\uDF99  " + n.badge;
        if (whoPill != null) {
            whoPill.setText(text);
            return;
        }
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(0xFF0D0B0C);
        t.setTextSize(14);
        t.setTypeface(Theme.sansBold(this));
        int ph = Theme.dp(this, 14), pv = Theme.dp(this, 7);
        t.setPadding(ph, pv, ph, pv);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dp(this, 99));
        bg.setColor(0xE6F0D690);
        t.setBackground(bg);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = usableScreen().top + Theme.dp(this, 8);
        checkAway();
        t.setVisibility(awayFromReading ? View.GONE : View.VISIBLE);
        try {
            wm.addView(t, lp);
            whoPill = t;
            main.removeCallbacks(whoTick);
            main.postDelayed(whoTick, 1000);
        } catch (Exception ignored) {
        }
    }

    private void hideWho() {
        main.removeCallbacks(whoTick);
        if (whoPill == null) return;
        try {
            wm.removeView(whoPill);
        } catch (Exception ignored) {
        }
        whoPill = null;
    }

    private void hideBanner() {
        if (banner == null) return;
        try {
            wm.removeView(banner);
        } catch (Exception ignored) {
        }
        banner = null;
    }

    /** Puts the floating button away; opening ZYLENA brings it back. */
    private void hideButtonForGood() {
        Logs.d(this, "floating button hidden");
        hidePanel();
        removeButton();
        android.widget.Toast.makeText(this, "Button hidden. Open ZYLENA to bring it back, or use the Read screen tile in Quick Settings.",
                android.widget.Toast.LENGTH_LONG).show();
    }

    /** The page is being scanned (or put in place) before the voice starts: the app's player card says so. */
    boolean isScanning() {
        return scanning || placing;
    }

    /** Stop from the app's player card: a scan under way stops too, as with the floating button. */
    void stopReading() {
        Logs.d(this, "player card: stop");
        saveFor = -1;
        cancelScan();
        Speaker.get(this).stop();
    }

    private void toggle() {
        Speaker sp = Speaker.get(this);
        Logs.d(this, sp.isSpeaking() || scanning || placing || opening ? "button: stop" : "button: read");
        if (opening) { // Stop while the Tagalog book was being opened
            opening = false;
            official.cancel();
            hideBanner();
        } else if (scanning || placing) {
            cancelScan();
            if (early) sp.stop(); // the last paragraph was still being read while the next page was scanned
        } else if (sp.isSpeaking()) {
            if (goingUp) { // the page was still going back to the top: that stops too
                goingUp = false;
                cancelScan();
            }
            sp.stop();
        }
        else if (sp.isPaused()) sp.resume();
        else {
            Bible.newReading(); // verses are read once until the reading ends
            // EGW Writings with Translate on Tagalog: the book's own Tagalog edition is opened first, when it has one.
            if (official != null && official.start(() -> {
                if (!opening) return;
                opening = false;
                hideBanner();
                readScreen();
            })) {
                opening = true;
                showBanner("Opening the Tagalog book\u2026");
            } else readScreen();
        }
    }

    private void updateButtonIcon() {
        if (button == null) return;
        if (Speaker.get(this).isSpeaking()) {
            main.removeCallbacks(fade);
            button.animate().alpha(1f).setDuration(150).start();
            main.removeCallbacks(tuck);
            main.postDelayed(tuck, 3000);
        } else {
            fadeSoon();
        }
        // Green with a thick white ring while Translate is on, gold otherwise.
        boolean tr = Prefs.translate(this);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                tr ? new int[]{0xFF7BE495, 0xFF2EAD5B} : new int[]{0xFFF0D690, 0xFFD6AD55});
        bg.setShape(GradientDrawable.OVAL);
        bg.setStroke(tr ? Theme.dp(this, 3) : (int) getResources().getDisplayMetrics().density, tr ? 0xFFFFFFFF : 0x99FFFFFF);
        button.setBackground(bg);
        // Paused: a play sign, since a tap goes on reading from where it stopped.
        boolean busy = Speaker.get(this).isSpeaking() || scanning, paused = !busy && Speaker.get(this).isPaused();
        button.setImageResource(busy ? R.drawable.ic_stop : paused ? R.drawable.ic_play : R.drawable.ic_speaker);
        button.setContentDescription(busy ? "Stop reading" : paused ? "Go on reading" : "Read screen");
    }

    private void removeButton() {
        removeDismissTarget();
        if (button == null) return;
        StackTraceElement[] st = new Throwable().getStackTrace();
        Logs.d(this, "floating button removed (" + (st.length > 1 ? st[1].getMethodName() : "?") + ")");
        try {
            wm.removeView(button);
        } catch (Exception ignored) {
        }
        button = null;
    }
}
