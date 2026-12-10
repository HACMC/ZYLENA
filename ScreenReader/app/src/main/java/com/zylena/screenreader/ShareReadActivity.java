package com.zylena.screenreader;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import java.util.List;

/**
 * Invisible. A photo shared to ZYLENA ("Read aloud" in the gallery's or the camera's Share): the text in it is found at the
 * photo's own full quality and read aloud in the order a person reads the page (PictureText.inOrder, PageLayout).
 */
public class ShareReadActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent in = getIntent();
        Uri uri = null;
        if (in != null && Intent.ACTION_SEND.equals(in.getAction())) {
            if (android.os.Build.VERSION.SDK_INT >= 33) uri = in.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            else uri = in.getParcelableExtra(Intent.EXTRA_STREAM);
        }
        if (uri == null) {
            Toast.makeText(this, "No picture came with it.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        final Uri pic = uri;
        Logs.d(this, "shared picture: reading its text");
        Toast.makeText(this, "Finding the words in the picture…", Toast.LENGTH_SHORT).show();
        Speaker.get(this).stop();
        // (Opened on a thread of its own: a big photo takes a moment to open. It stays this screen's until then, so the
        // permission to read it, given to this screen, still holds.)
        new Thread(() -> PictureText.readImage(getApplicationContext(), pic, (lines, rects, err) -> runOnUiThread(() -> done(lines, err))),
                "zylena-share").start();
    }

    private void done(List<String> lines, String err) {
        if (err != null || lines.isEmpty()) {
            Logs.d(this, "shared picture: " + (err != null ? err : "no text found"));
            Toast.makeText(this, err != null ? err : "No words found in the picture. Try it in good light, with the page flat.",
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        Logs.d(this, "shared picture: " + lines.size() + " lines, in reading order, from: " + Logs.snip(lines.get(0)));
        Speaker.get(this).readCopied(String.join("\n", lines));
        finish();
    }
}
