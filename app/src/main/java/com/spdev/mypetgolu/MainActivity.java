package com.spdev.mypetgolu;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Home screen of My Study Buddy Golu: the Jarvis logo on top and a
 * bottom panel with the study screens. The logo is edited by ASKING
 * in Chats or Talk, or from Settings > Jarvis Logo.
 */
public class MainActivity extends Activity {

    private JarvisLogoView avatar;
    private TextView status;

    // Night mode / accent this Home instance was built with, so onResume
    // can rebuild it when Settings changed them while Home sat in the
    // back stack (Ui's palette is process-wide, hence per-instance flags).
    private boolean nightAtCreate = false;
    private String themeAtCreate = "";

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        nightAtCreate = Ui.isNight(this);
        themeAtCreate = ThemeWallpaper.globalThemeId(this);
        super.onCreate(savedInstanceState);
        // v0.12.0 status-bar fix: no fullscreen flag (it hid/mismatched
        // the bar); bar matches theme with correct icon contrast.
        Ui.applyStatusBar(this);

        // seed the built-in skills once, off the UI thread (the version
        // flags re-run seeding once on existing installs for new skills
        // and prompt updates; the v0.9.4 flag removes the built-in
        // SP Ai Agent web app from the Library once)
        if (!Prefs.isSkillsSeeded(this) || !Prefs.isSkillsSeededV60(this)
                || !Prefs.isSkillsSeededV70(this) || !Prefs.isSkillsSeededV80(this)
                || !Prefs.isSpAiAgentRemovedV94(this) || !Prefs.isSkillsSeededV92(this)
                || !Prefs.isSkillsSeededV93(this)) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    Skills.seed(new AppDb(MainActivity.this));
                    Prefs.setSkillsSeeded(MainActivity.this);
                    Prefs.setSkillsSeededV60(MainActivity.this);
                    Prefs.setSkillsSeededV70(MainActivity.this);
                    Prefs.setSkillsSeededV80(MainActivity.this);
                    Prefs.setSkillsSeededV92(MainActivity.this);
                    Prefs.setSkillsSeededV93(MainActivity.this);
                    BuiltinWebApps.removeSpAiAgent(MainActivity.this);
                }
            }).start();
        }

        Prefs.removeLegacyKeys(this);
        setContentView(buildUi());
        status.setText(Prefs.getBuddyName(this) + " is happy");
        try { AutoBackup.schedule(this); } catch (Exception ignored) { }
        try { SystemAlerts.schedule(this); } catch (Exception ignored) { }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Night mode or accent may have changed while this home screen
        // sat in the back stack: rebuild it in the new palette.
        if (avatar != null && (Ui.isNight(this) != nightAtCreate
                || !ThemeWallpaper.globalThemeId(this).equals(themeAtCreate)
                || !Ui.currentPreset.id.equals(themeAtCreate))) {
            recreate();
            return;
        }
        if (avatar != null) {
            avatar.onResume();
            // the avatar may have been edited in Chats/Talk meanwhile
            avatar.refreshFromPrefs();
        }
        if (status != null) status.setText(Prefs.getBuddyName(this));
    }

    @Override
    protected void onPause() {
        if (avatar != null) avatar.onPause();
        super.onPause();
    }

    // -------------------------------------------------------------------- UI

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackground(ThemeWallpaper.isNone(Ui.currentPreset.id) ? new android.graphics.drawable.ColorDrawable(Ui.BG) : ThemeWallpaper.gradient(Ui.currentPreset, Ui.isPaletteNight()));

        // Column: the avatar gets all the space ABOVE the bottom panel,
        // so he is never hidden under the buttons.
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        // v0.11.0: Jarvis logo at the very top, within the top 10%
        // strip, exactly centered; waves use the full width.
        avatar = new JarvisLogoView(this);
        column.addView(avatar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                JarvisLogoView.stripHeightPx(this)));
        TextView homeHint = new TextView(this);
        homeHint.setText(Prefs.getBuddyName(this)
                + " — Talk ya Live, kuch bhi chuno!");
        homeHint.setTextSize(15f);
        homeHint.setTextColor(Ui.MUTED);
        homeHint.setGravity(Gravity.CENTER);
        homeHint.setPadding(dp(16), dp(10), dp(16), dp(10));
        column.addView(homeHint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        column.addView(buildBottomArea(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // status pill
        status = new TextView(this);
        status.setText(Prefs.getBuddyName(this));
        status.setTextSize(14f);
        status.setTextColor(Ui.INK);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(16), dp(8), dp(16), dp(8));
        status.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 20));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        slp.topMargin = JarvisLogoView.stripHeightPx(this) + dp(6);
        root.addView(status, slp);

        return root;
    }

    /** Bottom area holding the navigation grid. */
    private LinearLayout buildBottomArea() {
        LinearLayout area = new LinearLayout(this);
        area.setOrientation(LinearLayout.VERTICAL);
        area.setPadding(dp(10), dp(10), dp(10), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadii(new float[]{dp(22), dp(22), dp(22), dp(22), 0, 0, 0, 0});
        bg.setColor(Ui.PANEL);
        area.setBackground(bg);
        area.addView(buildNavPanel());
        return area;
    }

    private LinearLayout buildNavPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        // v0.1.0.0: Play and Schedules removed; remaining screens
        // regrouped into tidy rows of three.
        String[][] nav = {
                {"Chats", "Talk", "Live"},
                {"Library", "Files", "Skills"},
                {"Memory", "Themes", "Revision"},
                {"Stats", "Doubts", "Reminders"},
                {"Settings"}
        };
        Class<?>[][] targets = {
                {ChatListActivity.class, TalkActivity.class, ConversationActivity.class},
                {LibraryActivity.class, FilesActivity.class, SkillsActivity.class},
                {MemoryActivity.class, ThemesActivity.class, ReviewActivity.class},
                {StatsActivity.class, DoubtsActivity.class, RemindersActivity.class},
                {SettingsActivity.class}
        };
        for (int r = 0; r < nav.length; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < nav[r].length; i++) {
                row.addView(navButton(nav[r][i], targets[r][i]));
            }
            panel.addView(row);
        }

        return panel;
    }

    private TextView navButton(String label, final Class<?> target) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(12f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Ui.CHIP_INK);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(4), dp(11), dp(4), dp(11));
        tv.setBackground(Ui.pill(this, Ui.CHIP_BG, Ui.LINE, 14));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, target));
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(5);
        lp.leftMargin = dp(5);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(4);
        tv.setLayoutParams(lp);
        return tv;
    }
}
