package com.zylena.screenreader;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** "Words to fix": every sentence marked with "Sounds wrong", to fix one by one later, with suggestions from the dictionary. */
public class WrongWordsActivity extends Activity {
    private LinearLayout list;
    /** The suggested word whose ways are open ("" none), and the way heard last. */
    private String open = "", picked = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.applyWindow(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Theme.dp(this, 16);
        col.setPadding(p, Theme.dp(this, 30), p, p);
        col.addView(Theme.eyebrow(this, "Pronunciation"));
        col.addView(Theme.title(this, "Words to fix", 32));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);
        ScrollView s = new ScrollView(this);
        s.addView(col);
        setContentView(s);
        new Thread(() -> {
            Stress.load(getApplicationContext());
            runOnUiThread(() -> {
                if (!isFinishing() && !isDestroyed()) show();
            });
        }, "zylena-stress").start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        show(); // (back from a fix: that one is gone)
    }

    private void show() {
        list.removeAllViews();
        List<WrongWords.Item> all = WrongWords.all(this);
        list.addView(Theme.body(this, all.isEmpty()
                ? "Nothing to fix. While listening, open What's playing and tap Sounds wrong: the sentence is kept here, and you can fix it any time."
                : "Tap a suggested word to hear ways to say it, then keep the one that sounds right. Fix lets you choose the word yourself. Once it is fixed it leaves this list.", Theme.MUTED, 14), Theme.spaced(this, 6));
        SimpleDateFormat when = new SimpleDateFormat("MMM d, h:mm a", Locale.US);
        for (WrongWords.Item it : all) {
            LinearLayout card = Theme.cardLayout(this);
            card.addView(Theme.body(this, "\u201C" + it.text + "\u201D", Theme.INK, 16));
            card.addView(Theme.body(this, when.format(new Date(it.at)) + (it.app.isEmpty() ? "" : " \u00B7 " + it.app), Theme.FAINT, 12), Theme.spaced(this, 6));
            if (TextPrep.FIL.equals(it.lang)) for (String[] w : Stress.toCheck(it.text, 3)) {
                TextView t = Theme.body(this, (open.equals(it.at + w[0]) ? "\u25BE  " : "\u25B8  ") + w[0] + "  \u2192  " + w[1] + (w[2].equals("1") ? "" : "  (probably)"), Theme.GOLD_LIGHT, 15);
                int v = Theme.dp(this, 9);
                t.setPadding(0, v, 0, v);
                t.setOnClickListener(x -> {
                    open = open.equals(it.at + w[0]) ? "" : it.at + w[0];
                    picked = "";
                    show();
                });
                card.addView(t);
                if (open.equals(it.at + w[0])) card.addView(ways(it, w[0]));
            }
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            Button fix = Theme.button(this, "Fix", true), drop = Theme.button(this, "Remove", false);
            fix.setMinHeight(Theme.dp(this, 46));
            drop.setMinHeight(Theme.dp(this, 46));
            fix.setOnClickListener(x -> fix(it, null, null));
            drop.setOnClickListener(x -> {
                WrongWords.remove(this, it.at);
                show();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMarginEnd(Theme.dp(this, 8));
            row.addView(fix, lp);
            row.addView(drop, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(row, Theme.spaced(this, 8));
            list.addView(card, Theme.spaced(this, 12));
        }
    }

    /** The word as it is said now and other ways to say it: each is heard when tapped, then kept or changed. */
    private LinearLayout ways(WrongWords.Item it, String word) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Theme.dp(this, 14), 0, 0, Theme.dp(this, 8));
        Button now = Theme.button(this, "\u25B6  As it is said now", false);
        now.setMinHeight(Theme.dp(this, 46));
        now.setOnClickListener(x -> hear(it, TextPrep.withoutHalts(TextPrep.say(word, it.lang))));
        col.addView(now, Theme.spaced(this, 2));
        List<String> all = TextPrep.sayIdeas(word, true);
        for (String way : all.size() > 4 ? all.subList(0, 4) : all) {
            Button b = Theme.button(this, "\u25B6  " + way + (way.equals(picked) ? "   \u2713" : ""), false);
            b.setMinHeight(Theme.dp(this, 46));
            b.setOnClickListener(x -> {
                hear(it, TextPrep.tryFix(word, way, it.lang));
                if (way.equals(picked)) return;
                picked = way;
                show();
            });
            col.addView(b, Theme.spaced(this, 6));
        }
        if (picked.isEmpty()) return col;
        final String way = picked;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button use = Theme.button(this, "Use this", true), change = Theme.button(this, "Change it", false);
        use.setMinHeight(Theme.dp(this, 46));
        change.setMinHeight(Theme.dp(this, 46));
        use.setOnClickListener(x -> {
            FixActivity.use(this, word, way);
            WrongWords.remove(this, it.at);
            open = picked = "";
            show();
        });
        change.setOnClickListener(x -> fix(it, word, way));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(Theme.dp(this, 8));
        row.addView(use, lp);
        row.addView(change, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(row, Theme.spaced(this, 10));
        return col;
    }

    private void hear(WrongWords.Item it, String text) {
        Speaker sp = Speaker.get(this);
        if (sp.isSpeaking()) sp.pause();
        sp.sayNow(text, it.lang, it.who);
    }

    private void fix(WrongWords.Item it, String word, String way) {
        // Paused, so "Hear the word" can be heard.
        Speaker sp = Speaker.get(this);
        if (sp.isSpeaking()) sp.pause();
        ArrayList<String> page = new ArrayList<>(), langs = new ArrayList<>();
        page.add(it.text);
        langs.add(it.lang.isEmpty() ? TextPrep.FIL : it.lang);
        startActivity(new Intent(this, FixActivity.class).putStringArrayListExtra(FixActivity.EXTRA_PAGE, page)
                .putStringArrayListExtra(FixActivity.EXTRA_LANGS, langs).putExtra(FixActivity.EXTRA_ITEM, it.at).putExtra(FixActivity.EXTRA_WORD, word)
                .putExtra(FixActivity.EXTRA_RIGHT, way).putExtra(FixActivity.EXTRA_WHO, it.who));
    }
}
