package com.castlora.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.speech.tts.TextToSpeech;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.Toast;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import com.castlora.app.chess.Book;
import com.castlora.app.chess.Engine;
import com.castlora.app.chess.Game;
import com.castlora.app.chess.Position;
import com.castlora.app.chess.Puzzle;
import com.castlora.app.chess.Review;
import com.castlora.app.chess.VoiceParser;
import com.castlora.app.online.Json;
import com.castlora.app.online.Lichess;
import com.castlora.app.online.OnlineGame;
import com.castlora.app.online.Room;
import com.castlora.app.online.Release;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The four tabs, the pages behind them, settings, and spoken output. */
public class MainActivity extends Activity {
    static final String VERSION = "1.5.1";
    private static final String[] TABS = {"Play", "Puzzle", "Analyse", "Menu"};
    static final String[] PLAYER_TYPES = {"Beginner", "Intermediate", "Advanced"};
    static final String[] LETTER_STYLES = {"Any words (recommended)", "Indian words: Apple, Bombay, Chennai, Delhi, Elephant, Fox, Gold, Hotel",
            "NATO words: Alpha, Bravo, Charlie, Delta, Echo, Foxtrot, Golf, Hotel", "Letters only"};
    static final String[] RATES = {"Slow", "Normal", "Fast", "Very fast"};
    private static final float[] RATE_VALUES = {0.75f, 1f, 1.35f, 1.75f};
    static final String[] PITCHES = {"Low", "Normal", "High"};
    private static final float[] PITCH_VALUES = {0.8f, 1f, 1.2f};
    static final String[] STRENGTHS = {"Fast", "Normal", "Deep"};

    final Handler handler = new Handler();
    /** Colours of the current app theme. */
    Palette ui;
    private String reopen;
    private Release pendingRelease;      // waiting for "install unknown apps" to be allowed
    private Lichess.Handle updateDownload;
    Store store;
    Sounds sounds;
    Brain brain;
    List<Puzzle> puzzles = new ArrayList<Puzzle>();
    private Book book;
    private int tab;
    private Runnable back;
    private GameScreen game;
    private TextView status;
    private TextToSpeech tts;
    private boolean ttsReady;
    private String unspoken;
    private Runnable pendingStatus;
    private volatile boolean reviewCancelled;
    static final String TAGLINE = "Accessibility first, conquer next!";
    private boolean welcoming, started;
    private long lastBack;
    private String pendingReport;
    LichessSession lichess;
    private String waitingFor;            // challenge id, or "seek", while a waiting page is open
    private String acceptedChallenge;     // the incoming challenge just accepted
    private Lichess.Handle seekHandle;
    private java.util.Set<String> knownGames = new java.util.HashSet<String>();
    private final Map<String, AlertDialog> challengeDialogs = new java.util.HashMap<String, AlertDialog>();
    static final String[] FRIEND_TIMES = {"Blitz, 5 minutes plus 3 seconds", "Blitz, 10 minutes", "Rapid, 15 minutes plus 10 seconds",
            "Rapid, 30 minutes", "Correspondence, 1 day per move", "Correspondence, 3 days per move"};
    private static final int[][] FRIEND_CLOCKS = {{300, 3, 0}, {600, 0, 0}, {900, 10, 0}, {1800, 0, 0}, {0, 0, 1}, {0, 0, 3}};
    static final String[] SEEK_TIMES = {"Rapid, 10 minutes", "Rapid, 15 minutes plus 10 seconds", "Classical, 30 minutes",
            "Correspondence, 3 days per move"};
    private static final int[][] SEEK_CLOCKS = {{10, 0, 0}, {15, 10, 0}, {30, 0, 0}, {0, 0, 3}};
    static final String[] COLOURS = {"Random", "White", "Black"};
    /** The Firebase Realtime Database used for room codes. Set by the app owner; can be changed in Settings. */
    static final String ROOM_SERVER = "https://castlora-default-rtdb.asia-southeast1.firebasedatabase.app";
    static final String[] ROOM_TIMES = {"No clock", "Blitz, 5 minutes plus 3 seconds", "Blitz, 10 minutes",
            "Rapid, 15 minutes plus 10 seconds", "Rapid, 30 minutes"};
    private static final int[][] ROOM_CLOCKS = {{0, 0}, {300, 3}, {600, 0}, {900, 10}, {1800, 0}};
    private Lichess.Handle roomWait;

    @Override protected void onCreate(Bundle state) {
        store = new Store(this);
        ui = Palette.resolve(this, store);
        setTheme(ui.style());
        super.onCreate(state);
        try {
            sounds = new Sounds(this, store);
        } catch (Throwable t) {
            sounds = null;
            CrashLog.note(this, "Sounds could not load", t);
        }
        brain = new Brain(this, store);
        lichess = new LichessSession(store, handler);
        lichess.listener = new LichessSession.Listener() {
            @Override public void onLichessEvent(Map<String, Object> e) { lichessEvent(e); }
            @Override public void onLichessSignedOut(String reason) {
                if (game == null) showTab(tab);
                say(reason);
            }
        };
        try {
            VoiceParser.setLetterMode(store.num("letters", 0));
            puzzles = Puzzle.parse(asset("puzzles.tsv"));
        } catch (Throwable t) {
            CrashLog.note(this, "Puzzles could not load", t);
        }
        try {
            tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
                @Override public void onInit(int code) {
                    if (code != TextToSpeech.SUCCESS) return;
                    ttsReady = true;
                    tts.setLanguage(new Locale("en", "IN"));
                    if (unspoken != null && useOwnVoice()) speakOwn(unspoken);
                    unspoken = null;
                }
            });
        } catch (Throwable t) {
            CrashLog.note(this, "Text to speech could not start", t);
        }
        pendingReport = CrashLog.takeReport(this);
        boolean fromLogin = getIntent() != null && getIntent().getData() != null;
        reopen = state == null ? null : state.getString("reopen");
        if (state == null && !fromLogin) showWelcome();
        else afterWelcome();
        if ("themes".equals(reopen)) {
            reopen = null;
            tab = 3;
            section("App and board themes", 0);
        }
        handleLogin(getIntent());
        handler.postDelayed(new Runnable() { public void run() { brain.launch(); } }, 1500);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLogin(intent);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (reopen != null) out.putString("reopen", reopen);
    }

    /** Follows the phone's dark mode when the app theme is "Same as the phone's setting". */
    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (Palette.chosen(store) == Palette.SYSTEM && Palette.resolve(this, store).kind != ui.kind && game == null) recreate();
    }

    /** Applies a new app theme by rebuilding the screen, then returns to the themes page. */
    private void applyAppTheme() {
        reopen = "themes";
        recreate();
    }

    @Override protected void onResume() {
        super.onResume();
        if (pendingRelease != null && installsAllowed()) {
            Release r = pendingRelease;
            pendingRelease = null;
            downloadUpdate(r);
        }
        lichess.start();
    }

    // ----- welcome and exit -----

    /** The animated welcome screen: name and tag line for 3 seconds, read aloud, then the tabs. */
    private void showWelcome() {
        welcoming = true;
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0B1F4D);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher_foreground);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        col.addView(icon, new LinearLayout.LayoutParams(dp(220), dp(220)));
        TextView name = new TextView(this);
        name.setText("Castlora");
        name.setTextSize(46);
        name.setTextColor(0xFFFFD400);
        name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        name.setGravity(Gravity.CENTER);
        name.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        col.addView(name);
        final TextView tag = new TextView(this);
        tag.setTextSize(23);
        tag.setTextColor(0xFFFFFFFF);
        tag.setGravity(Gravity.CENTER);
        tag.setPadding(dp(24), dp(12), dp(24), 0);
        tag.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        col.addView(tag);
        root.addView(col, new FrameLayout.LayoutParams(-1, -1));
        // A tap skips the welcome. The screen reader hears the window title and the tag line instead.
        root.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { afterWelcome(); }
        });
        root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        setTitle("Castlora");
        setContentView(root);
        // Animations follow the phone's animation setting, so "Remove animations" turns them off.
        icon.setAlpha(0f);
        icon.setScaleX(0.5f);
        icon.setScaleY(0.5f);
        icon.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(900).start();
        name.setAlpha(0f);
        name.setTranslationY(dp(24));
        name.animate().alpha(1f).translationY(0).setStartDelay(500).setDuration(700).start();
        tag.setAlpha(0f);
        tag.animate().alpha(1f).setStartDelay(1100).setDuration(700).start();
        handler.postDelayed(new Runnable() {
            public void run() {
                if (!welcoming) return;
                tag.setText(TAGLINE);
                if (useOwnVoice()) {
                    if (ttsReady) speakOwn("Castlora. " + TAGLINE);
                    else unspoken = "Castlora. " + TAGLINE;
                }
            }
        }, 400);
        handler.postDelayed(new Runnable() {
            public void run() { afterWelcome(); }
        }, 3000);
    }

    /** Shows the tabs, once, after the welcome screen (or at once when there was none). */
    private void afterWelcome() {
        welcoming = false;
        if (started) return;
        started = true;
        showTab(0);
        if (System.currentTimeMillis() - Long.parseLong("0" + store.text("updateChecked")) > 6 * 3600 * 1000L) {
            handler.postDelayed(new Runnable() { public void run() { checkForUpdate(false); } }, 2500);
        }
        if (pendingReport != null) {
            String r = pendingReport;
            pendingReport = null;
            showReport(r);
        }
    }

    /** Spoken by the screen reader (as a short message) or by the app's own voice. */
    private void notice(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
        if (useOwnVoice() && ttsReady) speakOwn(message);
    }

    /** Shows what went wrong last time, with a way to send it. */
    private void showReport(final String report) {
        TextView text = new TextView(this);
        text.setText(report);
        text.setTextSize(14);
        text.setTextIsSelectable(true);
        text.setPadding(dp(16), dp(8), dp(16), dp(8));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(text);
        new AlertDialog.Builder(this).setTitle("Castlora had a problem last time")
                .setView(scroll)
                .setPositiveButton("Share report", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        Intent send = new Intent(Intent.ACTION_SEND);
                        send.setType("text/plain");
                        send.putExtra(Intent.EXTRA_SUBJECT, "Castlora problem report");
                        send.putExtra(Intent.EXTRA_TEXT, report);
                        startActivity(Intent.createChooser(send, "Share report"));
                    }
                })
                .setNegativeButton("Close", null).show();
    }

    @Override protected void onStop() {
        super.onStop();
        // Challenges and game starts arrive only while the app is open.
        lichess.stop();
    }

    @Override protected void onPause() {
        super.onPause();
        if (game != null) game.pause();
        quiet();
    }

    @Override protected void onDestroy() {
        reviewCancelled = true;
        cancelSeek();
        lichess.stop();
        if (game != null) game.close();
        handler.removeCallbacksAndMessages(null);
        if (tts != null) tts.shutdown();
        if (sounds != null) sounds.release();
        brain.quit();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (welcoming) { afterWelcome(); return; }
        if (game != null && !game.canLeave()) game.confirmLeave(back);
        else if (back != null) back.run();
        else {
            // On a tab: press Back twice to leave the app.
            long now = System.currentTimeMillis();
            if (now - lastBack < 2500) {
                finish();
            } else {
                lastBack = now;
                notice("Press back again to exit Castlora.");
            }
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        boolean ok = results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        say(ok ? "Microphone allowed. Press Record to speak."
                : "Microphone not allowed. You can still play by touching the squares.");
    }

    void sound(int which) {
        if (sounds != null) sounds.play(which);
    }

    String asset(String name) throws IOException {
        InputStream in = getAssets().open(name);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1 << 15];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }

    /** Loaded on first use, from a background thread. */
    synchronized Book book() {
        if (book == null) {
            try {
                book = new Book(asset("book.tsv"));
            } catch (IOException e) {
                book = new Book("");
            }
        }
        return book;
    }

    // ----- speech -----

    /** The app's voice is used only when no screen reader is on, unless chosen in settings. */
    private boolean useOwnVoice() {
        AccessibilityManager am = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        return !am.isTouchExplorationEnabled() || store.flag("ownvoice", false);
    }

    private void speakOwn(String message) {
        tts.setSpeechRate(RATE_VALUES[store.num("rate", 1)]);
        tts.setPitch(PITCH_VALUES[store.num("pitch", 1)]);
        tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "chess");
    }

    TextView statusView() {
        status = new TextView(this);
        status.setTextSize(18);
        status.setTextColor(ui.text);
        status.setPadding(dp(12), dp(6), dp(12), dp(6));
        status.setFocusable(true);
        applyVoiceSetting();
        return status;
    }

    void applyVoiceSetting() {
        if (status != null)
            status.setAccessibilityLiveRegion(useOwnVoice() ? View.ACCESSIBILITY_LIVE_REGION_NONE
                    : View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    /** Shows a message and has it read once, by the screen reader or by the app. */
    void say(final String message) {
        if (status == null) return;
        if (pendingStatus != null) handler.removeCallbacks(pendingStatus);
        applyVoiceSetting();
        if (useOwnVoice()) {
            status.setText(message);
            if (ttsReady) speakOwn(message);
            else unspoken = message;
        } else {
            // Clearing first makes the screen reader read a repeated message again.
            final TextView target = status;
            target.setText("");
            pendingStatus = new Runnable() {
                @Override public void run() { target.setText(message); }
            };
            handler.postDelayed(pendingStatus, 200);
        }
    }

    void quiet() {
        unspoken = null;
        if (ttsReady && tts != null) tts.stop();
    }

    // ----- building blocks -----

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    Button button(String text, final Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setMinHeight(dp(56));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(4), dp(4), dp(4), dp(4));
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        styleButton(b);
        return b;
    }

    /** High contrast buttons: black, with a thick yellow border and bold white text. */
    void styleButton(Button b) {
        if (!ui.contrast()) return;
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(0xFF000000);
        d.setStroke(dp(3), 0xFFFFFF00);
        d.setCornerRadius(dp(6));
        android.graphics.drawable.GradientDrawable pressed = new android.graphics.drawable.GradientDrawable();
        pressed.setColor(0xFF333300);
        pressed.setStroke(dp(3), 0xFFFFFF00);
        pressed.setCornerRadius(dp(6));
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed}, pressed);
        states.addState(new int[] {android.R.attr.state_focused}, pressed);
        states.addState(new int[0], d);
        b.setBackground(states);
        b.setTextColor(0xFFFFFFFF);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setStateListAnimator(null);
    }

    private LinearLayout page(String heading) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(16), dp(16), dp(16), dp(16));
        TextView title = new TextView(this);
        title.setText(heading);
        title.setTextSize(26);
        title.setTextColor(ui.text);
        title.setPadding(0, 0, 0, dp(12));
        markHeading(title);
        list.addView(title);
        return list;
    }

    private void markHeading(View v) {
        if (android.os.Build.VERSION.SDK_INT < 28) return;
        // Added in Android 9; called by name because the app is built against an older SDK.
        try {
            View.class.getMethod("setAccessibilityHeading", boolean.class).invoke(v, true);
        } catch (Exception ignored) {
            // Still read as text.
        }
    }

    private void subheading(LinearLayout list, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(20);
        t.setTextColor(ui.accent);
        t.setPadding(0, dp(18), 0, dp(6));
        markHeading(t);
        list.addView(t);
    }

    private void note(LinearLayout list, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(17);
        t.setTextColor(ui.note);
        t.setFocusable(true);
        t.setPadding(0, dp(8), 0, dp(8));
        list.addView(t);
    }

    private void item(LinearLayout list, String text, Runnable action) {
        Button b = button(text, action);
        b.setTextSize(18);
        b.setGravity(Gravity.CENTER);
        list.addView(b, new LinearLayout.LayoutParams(-1, -2));
    }

    private void leaveGame() {
        if (game != null) game.close();
        game = null;
        status = null;
        quiet();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /** Shows a page above the tab bar. backTo: where Back goes, or null for a tab's own page. */
    private void show(String title, LinearLayout list, Runnable backTo) {
        leaveGame();
        reviewCancelled = true;
        cancelSeek();
        if (roomWait != null) { roomWait.close(); roomWait = null; }
        waitingFor = null;
        back = backTo;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(ui.background);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(new TabBar(this, TABS, tab, ui, new TabBar.Listener() {
            @Override public void onTab(int index) { showTab(index); }
        }));
        setTitle(title);
        setContentView(root);
    }

    // ----- tabs -----

    private void showTab(int index) {
        tab = index;
        if (index == 0) playTab();
        else if (index == 1) puzzleTab();
        else if (index == 2) analyseTab();
        else menuTab();
    }

    private final Runnable toTab = new Runnable() {
        @Override public void run() { showTab(tab); }
    };

    private void playTab() {
        LinearLayout list = page("Play");
        item(list, "Play with bots", new Runnable() { public void run() { botsMenu(); } });
        item(list, "Play with AI", new Runnable() { public void run() { chooseLevel(); } });
        item(list, "Play online", new Runnable() { public void run() { onlineMenu(); } });
        item(list, "Play with friends", new Runnable() { public void run() { friendsMenu(); } });
        final String[] saved = store.text("resume").split("\\|", 6);
        if (saved.length == 6) {
            subheading(list, "Unfinished game");
            item(list, "Resume: " + saved[4], new Runnable() {
                public void run() {
                    GameScreen.Setup s = new GameScreen.Setup();
                    s.mode = Integer.parseInt(saved[0]);
                    s.level = Integer.parseInt(saved[1]);
                    s.userWhite = saved[2].equals("1");
                    s.opponent = saved[3];
                    s.title = saved[4];
                    s.moves = saved[5];
                    openBoard(s);
                }
            });
        }
        show("Play", list, null);
    }

    private void botsMenu() {
        LinearLayout list = page("Play with bots");
        final String[] names = {"Tara", "Ravi", "Meera", "Arjun", "Kavya", "Vikram", "Lakshmi", "Raja"};
        String[] about = {"just learning, often gives pieces away", "beginner", "casual player", "improving player",
                "club player", "strong club player", "expert", "master, full Stockfish strength"};
        for (int i = 0; i < names.length; i++) {
            final int n = i;
            item(list, names[i] + ", " + about[i], new Runnable() { public void run() { chooseColour(names[n], n + 1); } });
        }
        show("Play with bots", list, toTab);
    }

    private void chooseLevel() {
        LinearLayout list = page("Play with AI");
        note(list, "Choose a level. Level 1 is the easiest. Levels 3 to 8 use Stockfish 19.");
        for (int i = 1; i <= 8; i++) {
            final int level = i;
            item(list, "Level " + i, new Runnable() { public void run() { chooseColour("Computer", level); } });
        }
        show("Play with AI", list, toTab);
    }

    private void chooseColour(final String opponent, final int level) {
        String[] colours = {"White, you move first", "Black", "Random"};
        new AlertDialog.Builder(this).setTitle("Choose your colour")
                .setItems(colours, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        GameScreen.Setup s = new GameScreen.Setup();
                        s.mode = GameScreen.COMPUTER;
                        s.opponent = opponent;
                        s.level = level;
                        s.userWhite = which == 0 || (which == 2 && Math.random() < 0.5);
                        s.title = opponent.equals("Computer") ? "AI level " + level : opponent + ", bot level " + level;
                        openBoard(s);
                    }
                }).show();
    }

    // ----- Lichess -----

    private final Runnable toOnline = new Runnable() {
        @Override public void run() { onlineMenu(); }
    };

    private void onlineMenu() {
        tab = 0;
        LinearLayout list = page("Play online");
        if (!lichess.signedIn()) {
            note(list, "Online play uses a free Lichess account. Sign in opens the Lichess website in your browser. "
                    + "After you allow Castlora to play for you, you come back here.");
            item(list, "Sign in with Lichess", new Runnable() { public void run() { startLogin(); } });
            item(list, "Create a free Lichess account", new Runnable() { public void run() { openWeb(Lichess.SITE + "/signup"); } });
            item(list, "Sign in with a personal token instead", new Runnable() { public void run() { tokenPage(); } });
            show("Play online", list, toTab);
            return;
        }
        note(list, "Signed in to Lichess as " + lichess.name() + ".");
        if (!lichess.games.isEmpty()) {
            subheading(list, "Your games in progress");
            for (final Map<String, Object> g : new ArrayList<Map<String, Object>>(lichess.games.values())) {
                Map<String, Object> opp = Json.map(g, "opponent");
                String label = "Continue against " + Json.text(opp, "username") + (Json.flag(g, "isMyTurn") ? ", your turn" : ", their turn");
                item(list, label, new Runnable() { public void run() { openOnline(g); } });
            }
        }
        subheading(list, "Play a random opponent");
        switchRow(list, "lichessRated", false, "Rated games", null);
        for (int i = 0; i < SEEK_TIMES.length; i++) {
            final int n = i;
            item(list, SEEK_TIMES[i], new Runnable() { public void run() { seek(n); } });
        }
        note(list, "Lichess rules: no hints or engine help during online games, so Hint is switched off there.");
        item(list, "Sign out of Lichess", new Runnable() {
            public void run() {
                lichess.signOut();
                onlineMenu();
                say("Signed out.");
            }
        });
        show("Play online", list, toTab);
    }

    private void friendsMenu() {
        tab = 0;
        LinearLayout list = page("Play with friends");
        item(list, "Two players on this phone", new Runnable() {
            public void run() {
                GameScreen.Setup s = new GameScreen.Setup();
                s.mode = GameScreen.FRIEND;
                s.title = "Two players";
                openBoard(s);
            }
        });
        subheading(list, "Friend on another phone, with a room code");
        item(list, "Create a room", new Runnable() { public void run() { createRoomPage(); } });
        item(list, "Join a room", new Runnable() { public void run() { joinRoomPage(); } });
        subheading(list, "Friend on another phone, with Lichess");
        if (!lichess.signedIn()) {
            note(list, "To play a friend on another phone, both of you need a free Lichess account.");
            item(list, "Sign in to Lichess", new Runnable() { public void run() { onlineMenu(); } });
        } else {
            item(list, "Challenge a friend by Lichess name", new Runnable() { public void run() { challengePage(); } });
            item(list, "Share my Lichess name", new Runnable() {
                public void run() {
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType("text/plain");
                    send.putExtra(Intent.EXTRA_TEXT, "Play chess with me on Lichess. My Lichess name is " + lichess.name()
                            + ". Challenge me from the Castlora app or at " + Lichess.SITE + "/@/" + lichess.name());
                    startActivity(Intent.createChooser(send, "Share my Lichess name"));
                }
            });
            for (final Map<String, Object> c : new ArrayList<Map<String, Object>>(lichess.incoming.values()))
                item(list, "Answer: " + describeChallenge(c), new Runnable() { public void run() { askChallenge(c); } });
            note(list, "Challenges from friends appear while Castlora is open.");
        }
        show("Play with friends", list, toTab);
    }

    private final Runnable toFriends = new Runnable() {
        @Override public void run() { friendsMenu(); }
    };

    // ----- room codes -----

    String roomServer() {
        String s = store.text("roomServer").trim();
        return s.isEmpty() ? ROOM_SERVER : s;
    }

    private boolean roomsReady(LinearLayout list) {
        if (!roomServer().isEmpty()) return true;
        note(list, "Room codes are not set up yet. The app owner needs to add the room server address in "
                + "Menu, Settings, Online rooms.");
        return false;
    }

    private EditText nameField(LinearLayout list) {
        TextView label = new TextView(this);
        label.setText("Your name");
        label.setTextSize(17);
        list.addView(label);
        EditText name = new EditText(this);
        name.setId(View.generateViewId());
        label.setLabelFor(name.getId());
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        name.setText(store.text("name"));
        list.addView(name, new LinearLayout.LayoutParams(-1, -2));
        return name;
    }

    private String playerName(EditText field) {
        String n = field.getText().toString().trim().replace('|', ' ');
        if (n.length() > 30) n = n.substring(0, 30);
        if (!n.isEmpty()) store.setText("name", n);
        return n.isEmpty() ? "Castlora player" : n;
    }

    private void createRoomPage() {
        LinearLayout list = page("Create a room");
        if (roomsReady(list)) {
            note(list, "You get a 4-digit code. Tell it to your friend, who chooses Join a room and enters it.");
            final EditText name = nameField(list);
            choiceRow(list, "roomTime", 0, "Time", ROOM_TIMES, null);
            choiceRow(list, "roomColour", 0, "Your colour", COLOURS, null);
            item(list, "Create room", new Runnable() { public void run() { createRoom(playerName(name)); } });
        }
        show("Create a room", list, toFriends);
    }

    private void createRoom(final String me) {
        final int[] clock = ROOM_CLOCKS[store.num("roomTime", 0)];
        int colour = store.num("roomColour", 0);
        final boolean white = colour == 1 || (colour == 0 && Math.random() < 0.5);
        waitingPage("Creating a room", "Creating a room.", null, toFriends);
        final Lichess.Handle h = new Lichess.Handle();
        roomWait = h;
        new Thread("room-create") {
            @Override public void run() {
                try {
                    final Room room = Room.create(roomServer(), me, white, clock[0], clock[1], new java.security.SecureRandom());
                    handler.post(new Runnable() { public void run() { if (!h.closed()) roomWaiting(room, h); } });
                    room.listen(new Lichess.Lines() {
                        @Override public void onLine(final Map<String, Object> st) {
                            if (!"playing".equals(Json.text(st, "state"))) return;
                            h.close();
                            handler.post(new Runnable() { public void run() { if (roomWait == h || roomWait == null) openRoom(room.code, true); } });
                        }
                    }, h);
                } catch (final IOException e) {
                    handler.post(new Runnable() {
                        public void run() { if (!h.closed()) say("The room could not be created. " + roomProblem(e)); }
                    });
                }
            }
        }.start();
    }

    private void roomWaiting(final Room room, final Lichess.Handle h) {
        final String spoken = Room.spaced(room.code);
        LinearLayout list = page("Room " + room.code);
        TextView big = new TextView(this);
        big.setText(room.code);
        big.setContentDescription("Room code " + spoken);
        big.setTextSize(64);
        big.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        big.setGravity(Gravity.CENTER);
        big.setTextColor(ui.accent);
        big.setFocusable(true);
        list.addView(big);
        TextView text = statusView();
        list.addView(text);
        item(list, "Share the code", new Runnable() {
            public void run() {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_TEXT, "Play chess with me in Castlora. Open Play, Play with friends, Join a room, and enter the code "
                        + room.code + ".");
                startActivity(Intent.createChooser(send, "Share the room code"));
            }
        });
        item(list, "Cancel the room", new Runnable() {
            public void run() {
                h.close();
                background(new Call() { public void run() throws IOException { room.delete(); } });
                friendsMenu();
            }
        });
        roomWait = null; // so that show() does not close this wait
        show("Room " + room.code, list, toFriends);
        roomWait = h;
        status = text;
        say("Your room code is " + spoken + ". Waiting for your friend to join.");
    }

    private void joinRoomPage() {
        LinearLayout list = page("Join a room");
        if (roomsReady(list)) {
            final EditText name = nameField(list);
            TextView label = new TextView(this);
            label.setText("Room code, 4 digits");
            label.setTextSize(17);
            label.setPadding(0, dp(12), 0, 0);
            list.addView(label);
            final EditText code = new EditText(this);
            code.setId(View.generateViewId());
            label.setLabelFor(code.getId());
            code.setInputType(InputType.TYPE_CLASS_NUMBER);
            code.setSingleLine(true);
            code.setTextSize(28);
            list.addView(code, new LinearLayout.LayoutParams(-1, -2));
            final TextView result = statusView();
            list.addView(result);
            item(list, "Join room", new Runnable() {
                public void run() {
                    final String c = code.getText().toString().replaceAll("\\D", "");
                    if (c.length() != 4) { code.setError("Enter the 4-digit room code."); code.requestFocus(); return; }
                    final String me = playerName(name);
                    say("Joining room " + Room.spaced(c) + ".");
                    new Thread("room-join") {
                        @Override public void run() {
                            try {
                                new Room(roomServer(), c).join(me);
                                handler.post(new Runnable() { public void run() { openRoom(c, false); } });
                            } catch (final IOException e) {
                                handler.post(new Runnable() { public void run() { say(roomProblem(e)); } });
                            }
                        }
                    }.start();
                }
            });
            show("Join a room", list, toFriends);
            status = result;
            return;
        }
        show("Join a room", list, toFriends);
    }

    static String roomProblem(IOException e) {
        String m = e.getMessage();
        return m != null && (m.startsWith("There is") || m.startsWith("That room") || m.startsWith("No free") || m.startsWith("The room"))
                ? m : "Check the internet connection.";
    }

    private void openRoom(String code, boolean host) {
        GameScreen.Setup s = new GameScreen.Setup();
        s.mode = GameScreen.ROOM;
        s.roomCode = code;
        s.roomHost = host;
        s.opponent = "your friend";
        s.title = "Room " + code;
        tab = 0;
        openBoard(s);
    }

    private void challengePage() {
        LinearLayout list = page("Challenge a friend");
        TextView label = new TextView(this);
        label.setText("Friend's Lichess name");
        label.setTextSize(17);
        list.addView(label);
        final EditText name = new EditText(this);
        name.setId(View.generateViewId());
        label.setLabelFor(name.getId());
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        name.setText(store.text("friendName"));
        list.addView(name, new LinearLayout.LayoutParams(-1, -2));
        choiceRow(list, "friendTime", 0, "Time", FRIEND_TIMES, null);
        choiceRow(list, "friendColour", 0, "Your colour", COLOURS, null);
        switchRow(list, "friendRated", false, "Rated game", null);
        item(list, "Send challenge", new Runnable() {
            public void run() {
                String who = name.getText().toString().trim();
                if (who.isEmpty()) { name.setError("Enter your friend's Lichess name first."); name.requestFocus(); return; }
                store.setText("friendName", who);
                sendChallenge(who);
            }
        });
        show("Challenge a friend", list, toFriends);
    }

    /** A page that waits for an opponent. cancel runs when the player gives up. */
    private TextView waitingPage(String title, String message, final Runnable cancel, Runnable backTo) {
        LinearLayout list = page(title);
        TextView text = statusView();
        list.addView(text);
        item(list, "Cancel", new Runnable() {
            public void run() {
                if (cancel != null) cancel.run();
                showTab(0);
            }
        });
        show(title, list, backTo);
        status = text;
        say(message);
        return text;
    }

    private void sendChallenge(final String who) {
        final int[] c = FRIEND_CLOCKS[store.num("friendTime", 0)];
        final String colour = COLOURS[store.num("friendColour", 0)].toLowerCase(Locale.ROOT);
        final boolean rated = store.flag("friendRated", false);
        waitingPage("Waiting for " + who, "Sending the challenge to " + who + ".", null, toFriends);
        waitingFor = "sending";
        new Thread("lichess-challenge") {
            @Override public void run() {
                try {
                    final Map<String, Object> ch = lichess.api().challenge(who, c[0], c[1], c[2], rated, colour);
                    handler.post(new Runnable() {
                        public void run() {
                            if (!"sending".equals(waitingFor)) return;
                            final String id = Json.text(ch, "id");
                            waitingPage("Waiting for " + who, "Challenge sent. Waiting for " + who + " to accept.", new Runnable() {
                                public void run() { background(new Call() { public void run() throws IOException { lichess.api().cancel(id); } }); }
                            }, toFriends);
                            waitingFor = id;
                        }
                    });
                } catch (final IOException e) {
                    handler.post(new Runnable() {
                        public void run() {
                            if (!"sending".equals(waitingFor)) return;
                            say("The challenge could not be sent. " + problem(e));
                        }
                    });
                }
            }
        }.start();
    }

    private void seek(int which) {
        final int[] c = SEEK_CLOCKS[which];
        final boolean rated = store.flag("lichessRated", false);
        final boolean correspondence = c[2] > 0;
        final Lichess.Handle h = new Lichess.Handle();
        waitingPage("Looking for an opponent", "Looking for an opponent: " + SEEK_TIMES[which] + ". This can take a minute.",
                new Runnable() { public void run() { h.close(); } }, toOnline);
        seekHandle = h;
        waitingFor = "seek";
        knownGames = new java.util.HashSet<String>(lichess.games.keySet());
        new Thread("lichess-seek") {
            @Override public void run() {
                String msg;
                try {
                    lichess.api().seek(c[0], c[1], c[2], rated, h);
                    msg = correspondence ? "Your game request is posted. When someone joins, the game appears in Play online."
                            : "No opponent was found. Try again, or choose another time.";
                } catch (IOException e) {
                    msg = "Lichess could not start the search. " + problem(e);
                }
                final String m = msg;
                handler.post(new Runnable() {
                    public void run() { if (seekHandle == h && !h.closed() && "seek".equals(waitingFor)) say(m); }
                });
            }
        }.start();
    }

    private void cancelSeek() {
        if (seekHandle != null) seekHandle.close();
        seekHandle = null;
    }

    private String describeChallenge(Map<String, Object> c) {
        Map<String, Object> from = Json.map(c, "challenger");
        String colour = Json.text(c, "color");
        String yours = colour.equals("white") ? "you play black" : colour.equals("black") ? "you play white" : "random colours";
        return "Challenge from " + Json.text(from, "name") + ", rating " + Json.number(from, "rating", 0) + ". "
                + OnlineGame.timeControl(Json.map(c, "timeControl")) + ", " + (Json.flag(c, "rated") ? "rated" : "casual")
                + ", " + yours + "."
                + (Json.text(Json.map(c, "variant"), "key").equals("standard") ? "" : " This is not standard chess.");
    }

    private void askChallenge(final Map<String, Object> c) {
        final String id = Json.text(c, "id");
        if (challengeDialogs.containsKey(id)) return;
        sound(Sounds.CHECK);
        String text = describeChallenge(c);
        if (useOwnVoice() && ttsReady) speakOwn(text + " Accept or decline?");
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Lichess challenge").setMessage(text)
                .setPositiveButton("Accept", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        acceptedChallenge = id;
                        background(new Call() { public void run() throws IOException { lichess.api().accept(id); } });
                    }
                })
                .setNegativeButton("Decline", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        lichess.incoming.remove(id);
                        background(new Call() { public void run() throws IOException { lichess.api().decline(id); } });
                    }
                })
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    public void onDismiss(DialogInterface dialog) { challengeDialogs.remove(id); }
                })
                .create();
        challengeDialogs.put(id, d);
        d.show();
    }

    private void lichessEvent(Map<String, Object> e) {
        String type = Json.text(e, "type");
        Map<String, Object> c = Json.map(e, "challenge");
        String id = Json.text(c, "id");
        if (type.equals("challenge") && lichess.incoming.containsKey(id)) {
            askChallenge(c);
        } else if (type.equals("challengeCanceled")) {
            AlertDialog d = challengeDialogs.remove(id);
            if (d != null) {
                d.dismiss();
                say(Json.text(Json.map(c, "challenger"), "name") + " cancelled the challenge.");
            }
        } else if (type.equals("challengeDeclined")) {
            if (id.equals(waitingFor)) say(Json.text(Json.map(c, "destUser"), "name") + " declined the challenge.");
        } else if (type.equals("gameStart")) {
            Map<String, Object> g = Json.map(e, "game");
            String gameId = Json.text(g, "gameId");
            // Open games we were waiting for; games already in progress are listed in Play online instead.
            boolean expected = gameId.equals(acceptedChallenge) || gameId.equals(waitingFor)
                    || ("seek".equals(waitingFor) && !knownGames.contains(gameId));
            if (expected && (game == null || !game.isOnline(gameId))) {
                acceptedChallenge = null;
                openOnline(g);
            }
        }
    }

    void openOnline(Map<String, Object> g) {
        GameScreen.Setup s = new GameScreen.Setup();
        s.mode = GameScreen.ONLINE;
        s.gameId = Json.text(g, "gameId");
        s.userWhite = Json.text(g, "color").equals("white");
        Map<String, Object> opp = Json.map(g, "opponent");
        s.opponent = Json.text(opp, "username");
        if (s.opponent.isEmpty()) s.opponent = "your opponent";
        s.title = "Lichess game against " + s.opponent;
        waitingFor = null;
        tab = 0;
        openBoard(s);
    }

    // ----- Lichess sign-in -----

    private void startLogin() {
        String verifier = Lichess.randomString(), state = Lichess.randomString();
        store.setText("lichessVerifier", verifier);
        store.setText("lichessState", state);
        openWeb(Lichess.authorizeUrl(Lichess.SITE, verifier, state));
    }

    private void handleLogin(Intent intent) {
        android.net.Uri uri = intent == null ? null : intent.getData();
        if (uri == null || !Lichess.REDIRECT.startsWith(uri.getScheme() + "://" + uri.getHost())) return;
        intent.setData(null);
        String state = uri.getQueryParameter("state"), code = uri.getQueryParameter("code"), error = uri.getQueryParameter("error");
        onlineMenu();
        if (error != null) { say(error.equals("access_denied") ? "Lichess sign-in was cancelled." : "Lichess sign-in failed: " + error); return; }
        if (code == null || state == null || !state.equals(store.text("lichessState"))) { say("Lichess sign-in failed. Please try again."); return; }
        final String c = code, verifier = store.text("lichessVerifier");
        store.setText("lichessState", "");
        say("Finishing Lichess sign-in.");
        new Thread("lichess-login") {
            @Override public void run() {
                try {
                    String token = Lichess.exchange(Lichess.SITE, c, verifier);
                    finishLogin(token);
                } catch (final IOException e) {
                    handler.post(new Runnable() { public void run() { say("Lichess sign-in failed. " + problem(e)); } });
                }
            }
        }.start();
    }

    /** Checks the token, then remembers the account. Runs on a background thread. */
    private void finishLogin(final String token) throws IOException {
        final Map<String, Object> me = new Lichess(Lichess.SITE, token).account();
        handler.post(new Runnable() {
            public void run() {
                lichess.signIn(token, Json.text(me, "id"), Json.text(me, "username"));
                onlineMenu();
                say("Signed in to Lichess as " + lichess.name() + ".");
            }
        });
    }

    private void tokenPage() {
        LinearLayout list = page("Sign in with a token");
        note(list, "First open the Lichess token page, create a token with the boxes already ticked, and copy it. Then paste it below.");
        item(list, "Open the Lichess token page", new Runnable() {
            public void run() {
                openWeb(Lichess.SITE + "/account/oauth/token/create?scopes[]=board:play&scopes[]=challenge:read"
                        + "&scopes[]=challenge:write&description=Castlora");
            }
        });
        TextView label = new TextView(this);
        label.setText("Personal token");
        label.setTextSize(17);
        list.addView(label);
        final EditText token = new EditText(this);
        token.setId(View.generateViewId());
        label.setLabelFor(token.getId());
        token.setSingleLine(true);
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        list.addView(token, new LinearLayout.LayoutParams(-1, -2));
        final TextView result = statusView();
        list.addView(result);
        item(list, "Sign in", new Runnable() {
            public void run() {
                final String t = token.getText().toString().trim();
                if (t.isEmpty()) return;
                say("Checking the token.");
                new Thread("lichess-token") {
                    @Override public void run() {
                        try {
                            finishLogin(t);
                        } catch (final IOException e) {
                            handler.post(new Runnable() { public void run() { say("That token did not work. " + problem(e)); } });
                        }
                    }
                }.start();
            }
        });
        show("Sign in with a token", list, toOnline);
        status = result;
    }

    private void openWeb(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)));
        } catch (Exception e) {
            say("No web browser was found on this phone.");
        }
    }

    /** A network call made off the main thread; failures are spoken. */
    interface Call {
        void run() throws IOException;
    }

    void background(final Call call) {
        new Thread("lichess-call") {
            @Override public void run() {
                try {
                    call.run();
                } catch (final IOException e) {
                    handler.post(new Runnable() { public void run() { say(problem(e)); } });
                }
            }
        }.start();
    }

    static String problem(IOException e) {
        if (e instanceof Lichess.Refused) return "Lichess says: " + e.getMessage();
        return "Check the internet connection.";
    }

    // ----- puzzles -----

    private int solvedIn(String category) {
        int n = 0;
        for (Puzzle p : puzzles) if (p.category.equals(category) && store.solved(p.fen)) n++;
        return n;
    }

    private int countIn(String category) {
        int n = 0;
        for (Puzzle p : puzzles) if (p.category.equals(category)) n++;
        return n;
    }

    private void puzzleTab() {
        LinearLayout list = page("Puzzle");
        note(list, "Your puzzle rating: " + store.puzzleRating() + ". Solved " + store.solvedCount() + " of " + puzzles.size() + ".");
        item(list, "Puzzles near your rating", new Runnable() { public void run() { nextPuzzle(null, null); } });
        subheading(list, "Topics");
        for (int i = 0; i < Puzzle.CATEGORIES.length; i++) {
            final String cat = Puzzle.CATEGORIES[i];
            item(list, Puzzle.NAMES[i] + ", " + solvedIn(cat) + " of " + countIn(cat) + " solved",
                    new Runnable() { public void run() { nextPuzzle(cat, null); } });
        }
        show("Puzzle", list, null);
    }

    /** The unsolved puzzle closest to the player's rating, in a topic or in all topics. */
    void nextPuzzle(String category, Puzzle after) {
        int rating = store.puzzleRating();
        Puzzle best = null;
        for (int pass = 0; pass < 2 && best == null; pass++) {
            for (Puzzle p : puzzles) {
                if (category != null && !p.category.equals(category)) continue;
                if (p == after || (pass == 0 && store.solved(p.fen))) continue;
                if (best == null || Math.abs(p.rating - rating) < Math.abs(best.rating - rating)) best = p;
            }
        }
        if (best == null) best = after;
        if (best == null) return;
        GameScreen.Setup s = new GameScreen.Setup();
        s.mode = GameScreen.PUZZLE;
        s.puzzle = best;
        s.puzzleTopic = category;
        s.fen = best.fen;
        s.title = best.categoryName() + ", puzzle " + best.number;
        openBoard(s);
    }

    /** Rates the player's first attempt at a puzzle. Returns the new rating. */
    int ratePuzzle(Puzzle p, boolean solved) {
        int r = store.puzzleRating();
        if (store.attempted(p.fen)) return r;
        store.markAttempted(p.fen);
        double expected = 1 / (1 + Math.pow(10, (p.rating - r) / 400.0));
        int k = store.attemptedCount() <= 20 ? 40 : 24;
        r = (int) Math.round(r + k * ((solved ? 1 : 0) - expected));
        r = Math.max(400, Math.min(3000, r));
        store.setPuzzleRating(r);
        return r;
    }

    // ----- analysis -----

    private void analyseTab() {
        LinearLayout list = page("Analyse");
        item(list, "Empty analysis board", new Runnable() {
            public void run() {
                GameScreen.Setup s = new GameScreen.Setup();
                s.mode = GameScreen.ANALYSIS;
                s.title = "Analysis board";
                openBoard(s);
            }
        });
        List<String[]> games = store.history();
        subheading(list, games.isEmpty() ? "Finished games will appear here" : "Your finished games");
        for (int i = 0; i < games.size(); i++) {
            final int index = i;
            final String[] g = games.get(i);
            item(list, g[0] + (g[2].isEmpty() ? "" : ", reviewed"), new Runnable() { public void run() { reviewGame(index); } });
        }
        show("Analyse", list, null);
    }

    /** Opens a finished game, analysing it with the engine first if that was not done before. */
    void reviewGame(final int index) {
        List<String[]> games = store.history();
        if (index >= games.size()) return;
        final String[] g = games.get(index);
        if (!g[2].isEmpty() || g[1].trim().isEmpty()) {
            openReview(g[0], g[1], g[2]);
            return;
        }
        tab = 2;
        LinearLayout list = page("Analysing game");
        final TextView progress = statusView();
        progress.setText("Analysing the game with the engine.");
        list.addView(progress);
        item(list, "Cancel", new Runnable() { public void run() { showTab(2); } });
        show("Analysing game", list, toTab);
        status = progress; // show() cleared it
        reviewCancelled = false;
        final int strength = store.num("analysis", 1);
        say("Analysing the game. Please wait.");
        new Thread("review") {
            @Override public void run() {
                final Game game = Game.fromUci(Position.START, g[1]);
                int n = game.plies();
                int[] value = new int[n + 1];
                String[] best = new String[n + 1];
                int lastQuarter = 0;
                for (int i = 0; i <= n; i++) {
                    if (reviewCancelled) return;
                    Position p = game.positionAt(i);
                    if (p.legalMoves().isEmpty()) {
                        value[i] = p.inCheck() ? -Engine.MATE : 0;
                    } else {
                        Engine.Result r = brain.best(p, strength);
                        value[i] = r.score;
                        best[i] = r.move == null ? "" : r.move.uci();
                    }
                    final int done = i, quarter = 4 * i / Math.max(1, n);
                    final boolean announce = quarter > lastQuarter && quarter < 4;
                    if (announce) lastQuarter = quarter;
                    handler.post(new Runnable() {
                        public void run() {
                            if (reviewCancelled) return;
                            if (announce) say("Analysing, " + (25 * quarter) + " percent done.");
                            else if (useOwnVoice()) progress.setText("Analysing position " + done + " of " + game.plies());
                        }
                    });
                }
                Book bk = book();
                StringBuilder tags = new StringBuilder(), bests = new StringBuilder();
                boolean inBook = true;
                for (int i = 0; i < n; i++) {
                    inBook = inBook && bk.contains(game.positionAt(i + 1));
                    String played = game.move(i).uci();
                    tags.append(Review.tag(value[i], -value[i + 1], played.equals(best[i]), inBook));
                    bests.append(i == 0 ? "" : " ").append(best[i] == null || best[i].isEmpty() ? "-" : best[i]);
                }
                final String review = tags + ";" + bests;
                store.setReview(index, g[1], review);
                handler.post(new Runnable() {
                    public void run() { if (!reviewCancelled) openReview(g[0], g[1], review); }
                });
            }
        }.start();
    }

    private void openReview(String title, String moves, String review) {
        GameScreen.Setup s = new GameScreen.Setup();
        s.mode = GameScreen.ANALYSIS;
        s.title = title;
        s.moves = moves;
        s.review = review;
        tab = 2;
        openBoard(s);
    }

    // ----- menu, profile and settings -----

    private void menuTab() {
        LinearLayout list = page("Menu");
        item(list, "Profile", new Runnable() { public void run() { profilePage(); } });
        item(list, "Settings", new Runnable() { public void run() { settingsPage(); } });
        item(list, "Voice commands help", new Runnable() { public void run() { helpPage(); } });
        item(list, "Check for updates", new Runnable() { public void run() { checkForUpdate(true); } });
        item(list, "Share Castlora", new Runnable() {
            public void run() {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_TEXT, "Castlora: accessible chess for blind and low vision players. "
                        + TAGLINE + " Download it here: " + Release.PAGE);
                startActivity(Intent.createChooser(send, "Share Castlora"));
            }
        });
        item(list, "Exit Castlora", new Runnable() { public void run() { finish(); } });
        note(list, "Castlora version " + VERSION + ". " + brain.status());
        note(list, "Uses Stockfish 19, free software under the GNU General Public License version 3. "
                + "Opening names from the Lichess chess-openings list.");
        show("Menu", list, null);
    }

    private void profilePage() {
        LinearLayout list = page("Profile");
        TextView label = new TextView(this);
        label.setText("Player name");
        label.setTextSize(17);
        list.addView(label);
        EditText name = new EditText(this);
        name.setId(View.generateViewId());
        label.setLabelFor(name.getId());
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        name.setSingleLine(true);
        name.setText(store.text("name"));
        name.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { store.setText("name", s.toString().trim()); }
        });
        list.addView(name, new LinearLayout.LayoutParams(-1, -2));

        TextView typeLabel = new TextView(this);
        typeLabel.setText("Player type");
        typeLabel.setTextSize(17);
        typeLabel.setPadding(0, dp(16), 0, 0);
        list.addView(typeLabel);
        Spinner type = new Spinner(this);
        type.setId(View.generateViewId());
        typeLabel.setLabelFor(type.getId());
        type.setContentDescription("Player type");
        type.setMinimumHeight(dp(56));
        type.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, PLAYER_TYPES));
        type.setSelection(store.num("playerType", 0));
        type.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View v, int position, long id) { store.setNum("playerType", position); }
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        list.addView(type, new LinearLayout.LayoutParams(-1, -2));

        int won = store.count("wins"), lost = store.count("losses"), drawn = store.count("draws");
        subheading(list, "Games against bots and AI");
        note(list, "Games played: " + (won + lost + drawn));
        note(list, "Won: " + won);
        note(list, "Lost: " + lost);
        note(list, "Drawn: " + drawn);
        subheading(list, "Puzzles");
        note(list, "Puzzle rating: " + store.puzzleRating());
        note(list, "Puzzles solved: " + store.solvedCount());
        note(list, "Puzzles tried: " + store.attemptedCount());
        subheading(list, lichess.signedIn() ? "Lichess, " + lichess.name() : "Lichess");
        final LinearLayout online = new LinearLayout(this);
        online.setOrientation(LinearLayout.VERTICAL);
        list.addView(online);
        if (!lichess.signedIn()) {
            note(online, "Sign in from Play online to see your Lichess games and ratings here.");
        } else {
            note(online, "Loading Lichess statistics.");
            new Thread("lichess-profile") {
                @Override public void run() {
                    List<String> lines;
                    try {
                        lines = OnlineGame.accountStats(lichess.api().account());
                    } catch (IOException e) {
                        lines = new ArrayList<String>();
                        lines.add("Lichess statistics could not be loaded. " + problem(e));
                    }
                    final List<String> l = lines;
                    handler.post(new Runnable() {
                        public void run() {
                            if (!online.isAttachedToWindow()) return;
                            online.removeAllViews();
                            for (String line : l) note(online, line);
                        }
                    });
                }
            }.start();
        }
        show("Profile", list, toTab);
    }

    private final Runnable toSettings = new Runnable() {
        @Override public void run() { settingsPage(); }
    };

    private void settingsPage() {
        LinearLayout list = page("Settings");
        item(list, "App and board themes", new Runnable() {
            public void run() { section("App and board themes", 0); }
        });
        item(list, "Tap and moves", new Runnable() {
            public void run() { section("Tap and moves", 1); }
        });
        item(list, "Voice moves", new Runnable() {
            public void run() { section("Voice moves", 2); }
        });
        item(list, "Accessibility and speech", new Runnable() {
            public void run() { section("Accessibility and speech", 3); }
        });
        item(list, "Engine and analysis", new Runnable() {
            public void run() { section("Engine and analysis", 4); }
        });
        item(list, "Online rooms", new Runnable() {
            public void run() { section("Online rooms", 5); }
        });
        show("Settings", list, toTab);
    }

    private void section(String title, int which) {
        LinearLayout list = page(title);
        if (which == 0) {
            choiceRow(list, "appTheme", Palette.DARK, "App theme", Palette.NAMES, new Runnable() {
                public void run() { applyAppTheme(); }
            });
            subheading(list, "Board");
        }
        fillSettings(list, which, null);
        show(title, list, toSettings);
    }

    /** Fills a list with one settings section. Also used by the board's settings dialog. */
    void fillSettings(LinearLayout list, int which, Runnable changed) {
        if (which == 0) {
            choiceRow(list, "theme", 0, "Board theme", BoardView.THEMES, changed);
            choiceRow(list, "pieceSize", 1, "Piece size", BoardView.PIECE_SIZES, changed);
            switchRow(list, "thickOutline", true, "Thick outlines around pieces", changed);
            choiceRow(list, "dotSize", 1, "Size of move dots", BoardView.DOT_SIZES, changed);
            switchRow(list, "coordinates", true, "Show square letters and numbers", changed);
            switchRow(list, "lastMove", true, "Highlight the last move", changed);
            switchRow(list, "flip", false, "Flip the board", changed);
        } else if (which == 1) {
            switchRow(list, "sounds", true, "Wooden move sounds", changed);
            switchRow(list, "vibrate", true, "Vibrate when a move is made", changed);
            switchRow(list, "listmoves", false, "When a piece is selected, also say where it can move", changed);
            note(list, "To move by touch, double tap a piece, then double tap a square with a dot. "
                    + "For en passant you can also double tap the pawn being taken.");
        } else if (which == 2) {
            choiceRow(list, "letters", 0, "Words for square letters", LETTER_STYLES, new Runnable() {
                public void run() { VoiceParser.setLetterMode(store.num("letters", 0)); }
            });
            switchRow(list, "confirm", true, "Ask before playing a voice move", changed);
            switchRow(list, "offline", false, "Prefer offline speech recognition", changed);
            note(list, "Examples: knight fox 3, bishop chennai 4, e takes d5, castle short, takes en passant.");
        } else if (which == 3) {
            switchRow(list, "ownvoice", false, "Use the app's own voice instead of the screen reader", new Runnable() {
                public void run() { applyVoiceSetting(); }
            });
            choiceRow(list, "rate", 1, "App voice speed", RATES, null);
            choiceRow(list, "pitch", 1, "App voice pitch", PITCHES, null);
            note(list, "Voice speed and pitch apply to the app's own voice. With TalkBack, moves are read in TalkBack's voice and speed.");
            item(list, "Test the app voice", new Runnable() {
                public void run() { if (ttsReady) speakOwn("White, knight to f3. Black, pawn to d5."); }
            });
            item(list, "Text to speech settings", new Runnable() {
                public void run() { openSystem("com.android.settings.TTS_SETTINGS"); }
            });
            item(list, "Accessibility and TalkBack settings", new Runnable() {
                public void run() { openSystem(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS); }
            });
        } else if (which == 5) {
            note(list, "Room codes need a Firebase Realtime Database. Paste its address, for example "
                    + "https://castlora-default-rtdb.asia-southeast1.firebasedatabase.app. Both players need the same address.");
            TextView label = new TextView(this);
            label.setText("Room server address");
            label.setTextSize(17);
            list.addView(label);
            final EditText field = new EditText(this);
            field.setId(View.generateViewId());
            label.setLabelFor(field.getId());
            field.setSingleLine(true);
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
            field.setText(roomServer());
            list.addView(field, new LinearLayout.LayoutParams(-1, -2));
            item(list, "Save address", new Runnable() {
                public void run() {
                    String v = field.getText().toString().trim();
                    if (!v.isEmpty() && !v.startsWith("https://")) { field.setError("The address must start with https://"); return; }
                    store.setText("roomServer", v);
                    Toast.makeText(MainActivity.this, "Room server saved", Toast.LENGTH_SHORT).show();
                }
            });
            note(list, "Leave the address empty to use Castlora's own room server.");
            final TextView testResult = statusView();
            list.addView(testResult);
            item(list, "Test the room server", new Runnable() {
                public void run() {
                    status = testResult;
                    say("Testing the room server.");
                    new Thread("room-test") {
                        @Override public void run() {
                            String msg;
                            try {
                                long t = System.currentTimeMillis();
                                Room r = Room.create(roomServer(), "Test", true, 0, 0, new java.security.SecureRandom());
                                boolean ok = r.get() != null;
                                r.delete();
                                msg = ok ? "The room server works. A test room was made and removed in "
                                        + (System.currentTimeMillis() - t) + " milliseconds."
                                        : "The test room could not be read back. Check the rules.";
                            } catch (IOException e) {
                                msg = "The room server did not work. " + (e.getMessage() == null ? "Check the internet connection." : e.getMessage());
                            }
                            final String m = msg;
                            handler.post(new Runnable() { public void run() { status = testResult; say(m); } });
                        }
                    }.start();
                }
            });
        } else {
            switchRow(list, "useStockfish", true, "Use Stockfish 19 (takes effect when the app is restarted)", null);
            choiceRow(list, "analysis", 1, "Game review depth", STRENGTHS, null);
            note(list, brain.status());
        }
    }

    private void openSystem(String action) {
        try {
            startActivity(new Intent(action));
        } catch (Exception e) {
            startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));
        }
    }

    private void switchRow(LinearLayout list, final String key, boolean def, String label, final Runnable changed) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextSize(18);
        sw.setTextColor(ui.text);
        sw.setMinHeight(dp(56));
        sw.setChecked(store.flag(key, def));
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) {
                store.setFlag(key, on);
                if (changed != null) changed.run();
            }
        });
        list.addView(sw, new LinearLayout.LayoutParams(-1, -2));
    }

    private void choiceRow(LinearLayout list, final String key, final int def, final String label, final String[] options,
                           final Runnable changed) {
        final Button b = new Button(this);
        styleButton(b);
        b.setAllCaps(false);
        b.setTextSize(18);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setMinHeight(dp(56));
        b.setText(label + ": " + options[Math.min(options.length - 1, store.num(key, def))]);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this).setTitle(label)
                        .setSingleChoiceItems(options, store.num(key, def), new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                store.setNum(key, which);
                                b.setText(label + ": " + options[which]);
                                d.dismiss();
                                if (changed != null) changed.run();
                            }
                        }).setNegativeButton("Cancel", null).show();
            }
        });
        list.addView(b, new LinearLayout.LayoutParams(-1, -2));
    }

    private void helpPage() {
        LinearLayout list = page("Voice commands");
        note(list, "Press Record, wait for the beep, then speak.");
        note(list, "Moves: knight f3, e4, e takes d5, bishop takes c4, castle short, castle long, a8 queen, takes en passant.");
        note(list, "Letter words: apple, bombay, chennai, delhi, elephant, fox, gold, hotel. "
                + "Or alpha, bravo, charlie, delta, echo, foxtrot, golf, hotel. Example: knight fox 3.");
        note(list, "Answers: yes, no.");
        note(list, "Commands: repeat, undo, previous, next, hint, resign, pieces.");
        note(list, "Questions: where is my queen, where is the black knight, what is on e4.");
        show("Voice commands", list, toTab);
    }

    // ----- updates -----

    /** Looks for a newer release on GitHub. manual: say the result even when there is nothing new. */
    void checkForUpdate(final boolean manual) {
        if (manual) notice("Checking for updates.");
        new Thread("update-check") {
            @Override public void run() {
                Release r = null;
                String problem = null;
                try {
                    r = Release.latest();
                    store.setText("updateChecked", String.valueOf(System.currentTimeMillis()));
                } catch (IOException e) {
                    problem = "Could not check for updates. Check the internet connection.";
                }
                final Release rel = r;
                final String p = problem;
                handler.post(new Runnable() {
                    public void run() {
                        if (rel != null && Release.newer(rel.version, VERSION)) {
                            if (manual || game == null) updateDialog(rel);
                        } else if (manual) {
                            notice(p != null ? p : "You have the latest version, Castlora " + VERSION + ".");
                        }
                    }
                });
            }
        }.start();
    }

    private void updateDialog(final Release r) {
        String size = r.apkSize > 0 ? " Download size about " + Math.round(r.apkSize / 1048576.0) + " megabytes." : "";
        String notes = r.shortNotes();
        new AlertDialog.Builder(this).setTitle("Update available")
                .setMessage("Castlora " + r.version + " is available. You have version " + VERSION + "."
                        + (notes.isEmpty() ? "" : " What's new: " + notes) + size)
                .setPositiveButton("Update now", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { startUpdate(r); }
                })
                .setNegativeButton("Later", null).show();
    }

    /** Android 8 and later ask once whether Castlora may install apps (its own updates). */
    private boolean installsAllowed() {
        try {
            return (Boolean) getPackageManager().getClass().getMethod("canRequestPackageInstalls").invoke(getPackageManager());
        } catch (Exception e) {
            return true;
        }
    }

    private void startUpdate(final Release r) {
        if (installsAllowed()) {
            downloadUpdate(r);
            return;
        }
        new AlertDialog.Builder(this).setTitle("Allow updates")
                .setMessage("Android needs your permission, once, for Castlora to install its own updates. "
                        + "On the next screen, turn on Allow from this source, then press Back.")
                .setPositiveButton("Open the setting", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        pendingRelease = r;
                        try {
                            startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES",
                                    android.net.Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) {
                            openSystem(android.provider.Settings.ACTION_SECURITY_SETTINGS);
                        }
                    }
                })
                .setNegativeButton("Not now", null).show();
    }

    private void downloadUpdate(final Release r) {
        tab = 3;
        LinearLayout list = page("Updating Castlora");
        final TextView text = statusView();
        list.addView(text);
        item(list, "Cancel", new Runnable() { public void run() { if (updateDownload != null) updateDownload.close(); showTab(3); } });
        show("Updating Castlora", list, toTab);
        status = text;
        final Lichess.Handle h = new Lichess.Handle();
        updateDownload = h;
        say("Downloading Castlora " + r.version + ". This can take a minute.");
        new Thread("update-download") {
            @Override public void run() {
                try {
                    final java.io.File apk = Updater.download(MainActivity.this, r.apkUrl, r.apkSize, new Updater.Progress() {
                        int lastQuarter = 0;
                        public void onProgress(final int percent) {
                            final boolean announce = percent / 25 > lastQuarter && percent < 100;
                            if (announce) lastQuarter = percent / 25;
                            handler.post(new Runnable() {
                                public void run() {
                                    if (h.closed()) return;
                                    if (announce) say(percent + " percent downloaded.");
                                    else if (useOwnVoice()) text.setText("Downloaded " + percent + " percent.");
                                }
                            });
                        }
                    }, h);
                    Updater.install(MainActivity.this, apk);
                    handler.post(new Runnable() {
                        public void run() { if (!h.closed()) say("Download complete. Android will now ask you to confirm the update. Choose Update."); }
                    });
                } catch (final IOException e) {
                    handler.post(new Runnable() {
                        public void run() {
                            if (!h.closed()) say("The update could not be downloaded. " + (e.getMessage() == null ? "" : e.getMessage()));
                        }
                    });
                }
            }
        }.start();
    }

    // ----- board -----

    private void openBoard(GameScreen.Setup setup) {
        leaveGame();
        reviewCancelled = true;
        back = toTab;
        brain.launch();
        game = new GameScreen(this, setup);
        // The screen must not lock while a player is thinking.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setTitle(setup.title);
        setContentView(game.view());
        final GameScreen opened = game;
        // Wait for the screen reader to finish reading the new screen's name.
        handler.postDelayed(new Runnable() {
            public void run() { if (game == opened) opened.start(); }
        }, 600);
    }

    void replaceBoard(GameScreen.Setup setup) { openBoard(setup); }

    /** Closes the board and shows the Play tab. */
    void backToPlay() { showTab(0); }

    /** Closes the board and shows the Puzzle tab. */
    void backToPuzzles() { showTab(1); }

    /** True when the screen reader reads the app's messages (not the app's own voice). */
    boolean screenReaderSpeaks() { return !useOwnVoice(); }
}
