package com.ytdlpstudio;

import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** The options as a page of their own, for phones. */
public final class SettingsActivity extends OptionsHost {
    static final String EXTRA_GROUP = "group";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        root.addView(topBar(this, "Options"));
        View line = Ui.line(this);
        line.setAlpha(0);
        root.addView(line);
        ScrollView s = optionsPage(b != null ? b.getString("open") : getIntent().getStringExtra(EXTRA_GROUP));
        s.setOnScrollChangeListener((v, x, y, ox, oy) -> line.setAlpha(Math.min(1, y / (float) Ui.dp(this, 12))));
        root.addView(s, Ui.lp(Ui.MATCH, 0, 1));
        setContentView(root);
    }

    @Override
    protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putString("open", openOptions());
    }

    @Override
    protected void onPause() {
        DownloadManager m = DownloadManager.get(this);
        m.saveOpts();
        m.saveNow();
        super.onPause();
    }
}
