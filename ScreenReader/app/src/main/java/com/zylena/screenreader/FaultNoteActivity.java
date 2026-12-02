package com.zylena.screenreader;

import android.app.Activity;
import android.os.Bundle;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * "That was wrong", then "Type a note" or "A word": a small box over the app being read to say what was wrong, in the
 * owner's own words. It goes with the fault just saved. Reading carries on afterwards if it was going.
 */
public class FaultNoteActivity extends Activity {
    static final String EXTRA_HINT = "hint", EXTRA_RESUME = "resume";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String hint = getIntent().getStringExtra(EXTRA_HINT);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Theme.dp(this, 20);
        col.setPadding(p, p, p, p);
        col.setBackgroundColor(Theme.BG);
        TextView title = Theme.title(this, "What was wrong?", 20);
        col.addView(title);
        TextView sub = Theme.body(this, "The sentences just read are saved with it. Send the log when you are done, and the faults are at the top.", Theme.MUTED, 13);
        sub.setPadding(0, Theme.dp(this, 6), 0, Theme.dp(this, 10));
        col.addView(sub);
        EditText note = new EditText(this);
        note.setHint(hint == null || hint.isEmpty() ? "For example: \"Schabowski\" sounded wrong, or the wrong voice read Jesus's words" : hint);
        note.setTextColor(Theme.INK);
        note.setHintTextColor(Theme.MUTED);
        note.setMinLines(2);
        col.addView(note, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button skip = Theme.button(this, "Skip", false);
        Button save = Theme.button(this, "Save", true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(Theme.dp(this, 8));
        row.addView(skip, lp);
        row.addView(save, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(row, Theme.spaced(this, 14));
        setContentView(col);
        getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.92f), ViewGroup.LayoutParams.WRAP_CONTENT);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        note.requestFocus();
        skip.setOnClickListener(v -> finish());
        save.setOnClickListener(v -> {
            String t = note.getText().toString().trim();
            if (!t.isEmpty()) Faults.addToLast(this, "note: " + t);
            android.widget.Toast.makeText(this, "Saved with the fault.", android.widget.Toast.LENGTH_SHORT).show();
            finish();
        });
    }

    @Override
    public void finish() {
        super.finish();
        // Reading goes on where it was paused for the note.
        if (getIntent().getBooleanExtra(EXTRA_RESUME, false)) {
            Speaker sp = Speaker.get(this);
            if (sp.isPaused()) sp.resume();
        }
    }
}
