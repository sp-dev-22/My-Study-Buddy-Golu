package com.spdev.mypetgolu;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Home screen of My Study Buddy Golu (Batch 3): study-first
 * sections instead of one crowded grid, and the app's SINGLE
 * Day/Night/System control lives here - nowhere else (not in
 * Settings, not in Themes, no separate logo day/night). The Logo
 * section (style, colour, animation, on/off) is here too, so
 * Settings stays uncluttered. The logo can also be edited by
 * asking in Chats or Talk.
 */
public class MainActivity extends Activity {

    private JarvisLogoView avatar;
    private TextView status;
    private TextView logoStyleBtn;
    private TextView logoColourBtn;
    private TextView logoAnimBtn;
    private TextView logoOnBtn;
    private final TextView[] dayNightBtns = new TextView[3];

    // Night mode / theme this Home instance was built with, so
    // onResume can rebuild it when they changed while Home sat in
    // the back stack (Ui's palette is process-wide).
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
        Ui.applyStatusBar(this);

        // Seed the built-in skills once, off the UI thread. The
        // version flags re-run seeding once on existing installs
        // for new skills / prompt updates (v0.3.0.0 adds Story
        // Writer + Book Writer). Seeding is idempotent by name and
        // never overwrites the user's own skills.
        if (!Prefs.isSkillsSeeded(this) || !Prefs.isSkillsSeededV60(this)
                || !Prefs.isSkillsSeededV70(this) || !Prefs.isSkillsSeededV80(this)
                || !Prefs.isSpAiAgentRemovedV94(this) || !Prefs.isSkillsSeededV92(this)
                || !Prefs.isSkillsSeededV93(this)
                || !Prefs.isSkillsSeededV030(this)) {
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
                    Prefs.setSkillsSeededV030(MainActivity.this);
                    BuiltinWebApps.removeSpAiAgent(MainActivity.this);
                }
            }).start();
        }

        Prefs.removeLegacyKeys(this);
        setContentView(buildUi());
        try { AutoBackup.schedule(this); } catch (Exception ignored) { }
        // Board item 2: if the auto-backup folder is not set up /
        // missing, one clear setup reminder (throttled, not spammy).
        try { AutoBackup.checkFolderSetup(this); } catch (Exception ignored) { }
        try { SystemAlerts.schedule(this); } catch (Exception ignored) { }
        // Batch 5: re-arm Study Manager / Popups / Checklist / Focus alarms.
        try { StudyTools.rescheduleAll(this); } catch (Exception ignored) { }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (avatar != null && (Ui.isNight(this) != nightAtCreate
                || !ThemeWallpaper.globalThemeId(this).equals(themeAtCreate)
                || !Ui.currentPreset.id.equals(themeAtCreate))) {
            recreate();
            return;
        }
        if (avatar != null) {
            avatar.onResume();
            avatar.refreshFromPrefs();
            avatar.setVisibility(LogoConfig.load(this).logoOn
                    ? View.VISIBLE : View.GONE);
        }
        refreshLogoButtons();
        refreshDayNightButtons();
        if (status != null) {
            status.setText(Prefs.getBuddyName(this) + " is ready to study with you");
        }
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
        root.setBackground(ThemeWallpaper.isNone(Ui.currentPreset.id)
                ? new android.graphics.drawable.ColorDrawable(Ui.BG)
                : ThemeWallpaper.gradient(Ui.currentPreset,
                        Ui.isPaletteNight()));

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        avatar = new JarvisLogoView(this);
        if (!LogoConfig.load(this).logoOn) avatar.setVisibility(View.GONE);
        column.addView(avatar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                JarvisLogoView.stripHeightPx(this)));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(buildPanel(), Ui.matchWrap());
        column.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    private LinearLayout buildPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12), dp(10), dp(12), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadii(new float[]{dp(22), dp(22), dp(22), dp(22),
                0, 0, 0, 0});
        bg.setColor(Ui.PANEL);
        panel.setBackground(bg);

        // Friendly greeting - study first, no clutter.
        TextView greeting = new TextView(this);
        greeting.setText("Namaste! What shall we study today?");
        greeting.setTextSize(18f);
        greeting.setTypeface(Typeface.DEFAULT_BOLD);
        greeting.setTextColor(Ui.INK);
        greeting.setGravity(Gravity.CENTER);
        greeting.setPadding(dp(8), dp(4), dp(8), dp(2));
        panel.addView(greeting, Ui.matchWrap());

        status = new TextView(this);
        status.setText(Prefs.getBuddyName(this) + " is ready to study with you");
        status.setTextSize(13f);
        status.setTextColor(Ui.MUTED);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(8), 0, dp(8), dp(6));
        panel.addView(status, Ui.matchWrap());

        // ---- Study
        panel.addView(sectionLabel("Study"));
        panel.addView(navRow(
                new String[][]{
                        {"Chats", "Ask doubts"},
                        {"Talk", "Speak & listen"},
                        {"Live", "Voice conversation"}},
                new Class<?>[]{ChatListActivity.class, TalkActivity.class,
                        ConversationActivity.class}));
        panel.addView(navRow(
                new String[][]{
                        {"Library", "Notes & quizzes"},
                        {"Files", "Your PDFs & files"},
                        {"Skills", "Study helpers"}},
                new Class<?>[]{LibraryActivity.class, FilesActivity.class,
                        SkillsActivity.class}));
        panel.addView(navRow(
                new String[][]{
                        {"Study Manager", "Courses & classes"},
                        {"Study Popups", "Cards that pop up"},
                        {"Focus", "Timed study"}},
                new Class<?>[]{StudyManagerActivity.class,
                        StudyPopupsActivity.class, FocusActivity.class}));

        // ---- My Progress
        panel.addView(sectionLabel("My Progress"));
        panel.addView(navRow(
                new String[][]{
                        {"Revision", "Revise weak topics"},
                        {"Stats", "Streak & score"},
                        {"Doubts", "Saved doubts"}},
                new Class<?>[]{ReviewActivity.class, StatsActivity.class,
                        DoubtsActivity.class}));
        panel.addView(navRow(
                new String[][]{
                        {"Time Table", "Plan & tick done"},
                        {"Memory", "What Golu remembers"},
                        {"Reminders", "Never forget"}},
                new Class<?>[]{TimeTableActivity.class, MemoryActivity.class,
                        RemindersActivity.class}));
        panel.addView(navRow(
                new String[][]{
                        {"Flashcards", "Quick revision"},
                        {"Goals", "Daily targets"},
                        {"Checklist", "Tasks & reminders"}},
                new Class<?>[]{FlashcardsActivity.class, GoalsActivity.class,
                        ChecklistActivity.class}));
        panel.addView(navRow(
                new String[][]{
                        {"Progress", "7-day progress"}},
                new Class<?>[]{ProgressActivity.class}));

        // ---- Look & Logo (the single Day/Night/System control)
        panel.addView(sectionLabel("Look & Logo"));
        TextView dayNightLabel = new TextView(this);
        dayNightLabel.setText("Day / Night / System");
        dayNightLabel.setTextSize(13f);
        dayNightLabel.setTypeface(Typeface.DEFAULT_BOLD);
        dayNightLabel.setTextColor(Ui.INK);
        dayNightLabel.setPadding(dp(4), dp(2), dp(4), dp(4));
        panel.addView(dayNightLabel, Ui.matchWrap());
        panel.addView(buildDayNightRow());
        TextView dayNightNote = new TextView(this);
        dayNightNote.setText("One control for the whole app, logo included. "
                + "System follows your phone's dark mode.");
        dayNightNote.setTextSize(11f);
        dayNightNote.setTextColor(Ui.MUTED);
        dayNightNote.setPadding(dp(4), dp(4), dp(4), dp(6));
        panel.addView(dayNightNote, Ui.matchWrap());

        LinearLayout logoRow1 = new LinearLayout(this);
        logoRow1.setOrientation(LinearLayout.HORIZONTAL);
        logoStyleBtn = actionButton("", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickLogoStyle();
            }
        });
        logoRow1.addView(logoStyleBtn, weightedLp());
        logoColourBtn = actionButton("", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickLogoColour();
            }
        });
        logoRow1.addView(logoColourBtn, weightedLp());
        panel.addView(logoRow1, Ui.matchWrap());

        LinearLayout logoRow2 = new LinearLayout(this);
        logoRow2.setOrientation(LinearLayout.HORIZONTAL);
        logoAnimBtn = actionButton("", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LogoConfig c = LogoConfig.load(MainActivity.this);
                c.animationOn = !c.animationOn;
                c.save(MainActivity.this);
                if (avatar != null) avatar.refreshFromPrefs();
                refreshLogoButtons();
            }
        });
        logoRow2.addView(logoAnimBtn, weightedLp());
        logoOnBtn = actionButton("", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LogoConfig c = LogoConfig.load(MainActivity.this);
                c.logoOn = !c.logoOn;
                c.save(MainActivity.this);
                if (avatar != null) {
                    avatar.refreshFromPrefs();
                    avatar.setVisibility(c.logoOn
                            ? View.VISIBLE : View.GONE);
                }
                refreshLogoButtons();
            }
        });
        logoRow2.addView(logoOnBtn, weightedLp());
        panel.addView(logoRow2, Ui.matchWrap());

        // ---- More
        panel.addView(sectionLabel("More"));
        panel.addView(navRow(
                new String[][]{
                        {"Themes", "Colours & wallpapers"},
                        {"Settings", "API key, backup & more"}},
                new Class<?>[]{ThemesActivity.class, SettingsActivity.class}));

        refreshLogoButtons();
        refreshDayNightButtons();
        return panel;
    }

    private TextView sectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Ui.SECTION);
        tv.setPadding(dp(4), dp(14), dp(4), dp(4));
        return tv;
    }

    private LinearLayout.LayoutParams weightedLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(4);
        return lp;
    }

    private LinearLayout navRow(String[][] labels, Class<?>[] targets) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < labels.length; i++) {
            row.addView(navButton(labels[i][0], labels[i][1], targets[i]));
        }
        return row;
    }

    /** Clear student-friendly button: name + what it does, in small text. */
    private TextView navButton(String label, String sub,
                               final Class<?> target) {
        TextView tv = new TextView(this);
        SpannableStringBuilder b = new SpannableStringBuilder(label);
        b.append("\n").append(sub);
        int subStart = label.length() + 1;
        b.setSpan(new RelativeSizeSpan(0.78f), subStart, b.length(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new ForegroundColorSpan(Ui.MUTED), subStart, b.length(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        tv.setText(b);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Ui.CHIP_INK);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(4), dp(10), dp(4), dp(10));
        tv.setBackground(Ui.pill(this, Ui.CHIP_BG, Ui.LINE, 14));
        tv.setContentDescription(label + " - " + sub);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, target));
            }
        });
        tv.setLayoutParams(weightedLp());
        return tv;
    }

    private TextView actionButton(String label, View.OnClickListener click) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Ui.CHIP_INK);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(6), dp(10), dp(6), dp(10));
        tv.setBackground(Ui.pill(this, Ui.CHIP_BG, Ui.LINE, 14));
        tv.setOnClickListener(click);
        return tv;
    }

    // ------------------------------------- Day / Night / System (only here)

    private LinearLayout buildDayNightRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = {"Day", "Night", "System"};
        final int[] modes = {Prefs.NIGHT_LIGHT, Prefs.NIGHT_DARK,
                Prefs.NIGHT_SYSTEM};
        for (int i = 0; i < 3; i++) {
            final int mode = modes[i];
            TextView btn = new TextView(this);
            btn.setText(labels[i]);
            btn.setTextSize(14f);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setGravity(Gravity.CENTER);
            btn.setPadding(dp(6), dp(10), dp(6), dp(10));
            btn.setContentDescription(labels[i] + " mode");
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (Prefs.getNightMode(MainActivity.this) == mode) return;
                    Prefs.setNightMode(MainActivity.this, mode);
                    // Rebuild Home in the new palette at once; every
                    // other screen picks it up when next opened, and
                    // the choice is saved, so it survives app restart.
                    recreate();
                }
            });
            dayNightBtns[i] = btn;
            row.addView(btn, weightedLp());
        }
        return row;
    }

    private void refreshDayNightButtons() {
        int mode = Prefs.getNightMode(this);
        int[] modes = {Prefs.NIGHT_LIGHT, Prefs.NIGHT_DARK,
                Prefs.NIGHT_SYSTEM};
        for (int i = 0; i < 3; i++) {
            TextView btn = dayNightBtns[i];
            if (btn == null) continue;
            boolean selected = modes[i] == mode;
            btn.setTextColor(selected ? Ui.ON_ACCENT : Ui.CHIP_INK);
            btn.setBackground(Ui.pill(this,
                    selected ? Ui.ACCENT : Ui.CHIP_BG,
                    selected ? 0 : Ui.LINE, 14));
        }
    }

    // ------------------------------------------------------------- logo row

    private void refreshLogoButtons() {
        LogoConfig cfg = LogoConfig.load(this);
        if (logoStyleBtn != null) {
            logoStyleBtn.setText("Logo style\n"
                    + LogoConfig.styleName(cfg.style));
        }
        if (logoColourBtn != null) {
            logoColourBtn.setText("Logo colour\n"
                    + LogoConfig.colorName(cfg.color));
        }
        if (logoAnimBtn != null) {
            logoAnimBtn.setText("Animation\n"
                    + (cfg.animationOn ? "ON" : "OFF"));
        }
        if (logoOnBtn != null) {
            logoOnBtn.setText("Logo\n" + (cfg.logoOn ? "Shown" : "Hidden"));
        }
    }

    private void pickLogoStyle() {
        LogoConfig cfg = LogoConfig.load(this);
        int checked = 0;
        for (int i = 0; i < LogoConfig.STYLE_KEYS.length; i++) {
            if (LogoConfig.STYLE_KEYS[i].equals(cfg.style)) checked = i;
        }
        Ui.singleChoice(this, "Logo style", LogoConfig.STYLE_NAMES, checked,
                new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        LogoConfig c = LogoConfig.load(MainActivity.this);
                        c.style = LogoConfig.STYLE_KEYS[index];
                        c.save(MainActivity.this);
                        if (avatar != null) avatar.refreshFromPrefs();
                        refreshLogoButtons();
                    }
                });
    }

    private void pickLogoColour() {
        LogoConfig cfg = LogoConfig.load(this);
        int checked = 0;
        for (int i = 0; i < LogoConfig.COLOR_PRESETS.length; i++) {
            if (LogoConfig.COLOR_PRESETS[i] == cfg.color) checked = i;
        }
        Ui.singleChoice(this, "Logo colour", LogoConfig.COLOR_NAMES, checked,
                new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        LogoConfig c = LogoConfig.load(MainActivity.this);
                        c.color = LogoConfig.COLOR_PRESETS[index];
                        c.save(MainActivity.this);
                        if (avatar != null) avatar.refreshFromPrefs();
                        refreshLogoButtons();
                    }
                });
    }
}
