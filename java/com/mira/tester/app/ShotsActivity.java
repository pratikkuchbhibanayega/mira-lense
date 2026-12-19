package com.mira.tester.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.List;

/**
 * The pictures from one run: the failing screen first, then the screens the run passed through, newest first,
 * each labelled with the step it belongs to. Tapping one opens it full size.
 */
public class ShotsActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String report = getIntent() == null ? "" : getIntent().getStringExtra("name");
        if (report == null) report = "";
        List<File> shots = Shots.forReport(this, report);

        LinearLayout outer = UiKit.column(this);
        outer.setBackground(UiKit.sky(this));
        ScrollView sv = new ScrollView(this);
        LinearLayout root = UiKit.column(this);
        int p = UiKit.dp(this, UiKit.S4);
        root.setPadding(p, UiKit.dp(this, UiKit.S5), p, UiKit.dp(this, UiKit.S4));
        sv.addView(root);
        outer.addView(sv);
        setContentView(outer);

        root.addView(UiKit.title(this, "Screens"));
        root.addView(UiKit.text(this, shots.isEmpty()
                ? "No pictures for this run. The failing screen and the screens it passed through are saved "
                        + "with a report when the phone can take screenshots (Android 11 and newer)."
                : shots.size() + (shots.size() == 1 ? " picture" : " pictures") + ", failing screen first.",
                13f, UiKit.TEXT2, false), UiKit.full(this, UiKit.S3));

        for (final File f : shots) {
            LinearLayout card = UiKit.card(this);
            TextView cap = UiKit.text(this, Shots.caption(f), 12.5f, UiKit.TEXT2, true);
            card.addView(cap, UiKit.full(this, UiKit.S2));
            ImageView img = new ImageView(this);
            Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
            if (bmp != null) {
                img.setImageBitmap(bmp);
                img.setAdjustViewBounds(true);
                img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                card.addView(img, UiKit.full(this, UiKit.S2));
                img.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        showFull(f);
                    }
                });
            } else {
                card.addView(UiKit.text(this, "That picture could not be opened.", 12f, UiKit.TEXT3, false));
            }
            root.addView(card, UiKit.full(this, UiKit.S3));
        }
    }

    /** One picture, as large as the screen allows. */
    private void showFull(File f) {
        ImageView big = new ImageView(this);
        Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
        if (bmp == null) return;
        big.setImageBitmap(bmp);
        big.setAdjustViewBounds(true);
        big.setScaleType(ImageView.ScaleType.FIT_CENTER);
        new AlertDialog.Builder(this)
                .setTitle(Shots.caption(f))
                .setView(big)
                .setPositiveButton("Close", null)
                .show();
    }

    public static void open(Activity from, String reportName) {
        from.startActivity(new Intent(from, ShotsActivity.class).putExtra("name", reportName));
    }
}
