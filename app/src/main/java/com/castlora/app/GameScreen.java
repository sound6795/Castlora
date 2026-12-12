package com.castlora.app;

import android.Manifest;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.castlora.app.chess.Engine;
import com.castlora.app.chess.Game;
import com.castlora.app.chess.Move;
import com.castlora.app.chess.Position;
import com.castlora.app.chess.Puzzle;
import com.castlora.app.chess.Review;
import com.castlora.app.chess.Speak;
import com.castlora.app.chess.VoiceParser;
import com.castlora.app.online.Json;
import com.castlora.app.online.Lichess;
import com.castlora.app.online.OnlineGame;
import com.castlora.app.online.Room;

import java.io.IOException;
import java.util.Map;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The playing board, used for games, puzzles and analysis. */
final class GameScreen implements BoardView.Listener, Voice.Listener {
    static final int COMPUTER = 0, FRIEND = 1, PUZZLE = 2, ANALYSIS = 3, ONLINE = 4, ROOM = 5;

    /** What kind of board to open. */
    static final class Setup {
        int mode;
        String title = "";
        String opponent = "Computer";
        int level = 3;
        boolean userWhite = true;
        String fen = Position.START;
        String moves = "";
        Puzzle puzzle;
        String puzzleTopic; // null: puzzles near the player's rating
        String review = ""; // "tags;best moves" from a game review
        String gameId = "";  // Lichess game
        String roomCode = "";
        boolean roomHost;
    }

    private final MainActivity app;
    private final Setup setup;
    private Game game;
    private final Voice voice;

    private BoardView board;
    private LinearLayout root, confirmRow;
    private Button confirmButton;

    private int viewPly;
    private int selected = -1;
    private final Set<Integer> targets = new HashSet<Integer>();
    private final Set<Integer> victims = new HashSet<Integer>();
    private Move waiting;                 // heard, not yet confirmed
    private List<Move> choices;           // heard, but more than one move fits
    private boolean busy;                 // the computer is thinking
    private int generation;               // changes whenever a pending computer reply must be dropped
    private boolean over, closed;
    private boolean puzzleFailed;

    // Game review: one tag per move, and the engine's best move before each move.
    private String tags = "";
    private String[] bests = new String[0];

    // Lichess game state
    private Lichess.Handle stream;
    private boolean connected, everConnected, clockGame, oppDraw, oppTakeback, oppGone;
    private String startFen = Position.START, serverMoves = "", pendingUci, whiteName = "White", blackName = "Black";
    private long wtime = -1, btime = -1, stateAt, daysPerTurn, lastMine = Long.MAX_VALUE;
    private TextView clockView;
    private Room room;
    private String lastOffer = "", oppSeen = "";
    private long oppSeenAt, increment;
    private boolean oppSilent, claimed;
    private final Runnable heartbeat = new Runnable() {
        public void run() { roomHeartbeat(); }
    };
    private final Runnable ticker = new Runnable() {
        public void run() { tick(); }
    };

    GameScreen(MainActivity app, Setup setup) {
        this.app = app;
        this.setup = setup;
        this.voice = new Voice(app);
        game = Game.fromUci(setup.fen, setup.moves);
        viewPly = setup.mode == ANALYSIS ? 0 : game.plies();
        over = (setup.mode == COMPUTER || setup.mode == FRIEND) && game.result() != null;
        if (setup.review != null && setup.review.contains(";")) {
            String[] parts = setup.review.split(";", 2);
            tags = parts[0];
            bests = parts[1].split(" ");
        }
    }

    View view() {
        root = new LinearLayout(app);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(app.ui.background);

        LinearLayout top = new LinearLayout(app);
        top.setBaselineAligned(false);
        top.addView(button("Move list", new Runnable() { public void run() { moveList(); } }), weight(1));
        if (setup.mode == PUZZLE)
            top.addView(button("Actions", new Runnable() { public void run() { actions(); } }), weight(1));
        else
            top.addView(button("Announce pieces", new Runnable() { public void run() { announcePieces(); } }), weight(1));
        if (net())
            top.addView(button("Clock", new Runnable() { public void run() { app.say(clockSpeech()); } }), weight(1));
        top.addView(button("Board settings", new Runnable() { public void run() { settings(); } }), weight(1));
        root.addView(top);
        if (net()) {
            clockView = new TextView(app);
            clockView.setTextSize(22);
            clockView.setTextColor(app.ui.text);
            clockView.setGravity(Gravity.CENTER);
            // Read with the Clock button or the "time" voice command, so it does not interrupt.
            clockView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(clockView);
        }

        TextView status = app.statusView();
        // A fixed height keeps the squares in the same place whatever the message.
        status.setLines(3);
        root.addView(status);

        confirmRow = new LinearLayout(app);
        confirmButton = button("Confirm", new Runnable() { public void run() { confirm(); } });
        confirmRow.addView(confirmButton, weight(2));
        confirmRow.addView(button("Cancel", new Runnable() { public void run() { cancel(); } }), weight(1));
        confirmRow.setVisibility(View.INVISIBLE);
        root.addView(confirmRow);

        board = new BoardView(app, this);
        FrameLayout holder = new FrameLayout(app);
        holder.addView(board, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        root.addView(holder, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout bottom = new LinearLayout(app);
        bottom.setBaselineAligned(false);
        if (setup.mode == PUZZLE) {
            Button white = button("White pieces", new Runnable() { public void run() { app.say(Speak.army(game.positionAt(viewPly), true)); } });
            white.setContentDescription("Announce white pieces");
            bottom.addView(white, weight(1));
            bottom.addView(recordButton(), weight(1.3f));
            Button black = button("Black pieces", new Runnable() { public void run() { app.say(Speak.army(game.positionAt(viewPly), false)); } });
            black.setContentDescription("Announce black pieces");
            bottom.addView(black, weight(1));
        } else if (setup.mode == ANALYSIS) {
            bottom.addView(button("Previous", new Runnable() { public void run() { step(-1); } }), weight(1));
            bottom.addView(button("Best move", new Runnable() { public void run() { bestMove(); } }), weight(1));
            bottom.addView(button("Check move", new Runnable() { public void run() { checkMove(); } }), weight(1));
            bottom.addView(button("Next", new Runnable() { public void run() { step(1); } }), weight(1));
        } else {
            bottom.addView(button("Previous", new Runnable() { public void run() { step(-1); } }), weight(1));
            bottom.addView(button("Repeat", new Runnable() { public void run() { repeat(); } }), weight(1));
            bottom.addView(recordButton(), weight(1.3f));
            bottom.addView(button("Actions", new Runnable() { public void run() { actions(); } }), weight(1));
            bottom.addView(button("Next", new Runnable() { public void run() { step(1); } }), weight(1));
        }
        root.addView(bottom);

        render();
        return root;
    }

    private Button recordButton() {
        Button record = button("Record", new Runnable() { public void run() { record(); } });
        record.setContentDescription("Record a move");
        record.setMinHeight(app.dp(72));
        return record;
    }

    /** Spoken once the screen is showing. */
    void start() {
        if (setup.mode == ONLINE) {
            app.say("Connecting to Lichess.");
            connect();
            return;
        }
        if (setup.mode == ROOM) {
            app.say("Connecting to room " + Room.spaced(setup.roomCode) + ".");
            connectRoom();
            return;
        }
        String intro;
        Position p = game.position();
        if (setup.mode == PUZZLE) {
            Puzzle z = setup.puzzle;
            intro = z.categoryName() + ", puzzle " + z.number + ", rating " + z.rating + ". " + side(p.whiteToMove)
                    + " to move. " + (z.isMate() ? "Find the checkmate." : "Find the best move.");
        } else if (setup.mode == ANALYSIS) {
            if (!tags.isEmpty()) intro = "Game review ready. " + Review.summary(tags, game.positionAt(0).whiteToMove)
                    + " Press Next to step through the moves.";
            else intro = game.plies() > 0 ? "Press Next to step through the game." : "Analysis board. Move either colour.";
        } else if (over) {
            intro = game.result();
        } else if (setup.mode == FRIEND) {
            intro = side(p.whiteToMove) + " to move.";
        } else {
            intro = "You are " + side(setup.userWhite).toLowerCase(Locale.ROOT) + " against " + setup.opponent + "."
                    + (game.plies() > 0 ? " " + lastMoveText() : "");
        }
        app.say(intro);
        maybeComputer();
    }

    void close() {
        closed = true;
        if (stream != null) stream.close();
        app.handler.removeCallbacks(ticker);
        app.handler.removeCallbacks(heartbeat);
        generation++;
        if (busy) app.brain.stop();
        voice.stop();
    }

    void pause() { voice.stop(); }

    // ----- display -----

    private Button button(String text, Runnable action) { return app.button(text, action); }

    private static LinearLayout.LayoutParams weight(float w) { return new LinearLayout.LayoutParams(0, -2, w); }

    private boolean flipped() {
        boolean base = setup.mode == PUZZLE ? !Position.fromFen(setup.fen).whiteToMove
                : (setup.mode == COMPUTER || net()) && !setup.userWhite;
        return base ^ app.store.flag("flip", false);
    }

    private void render() {
        Move last = viewPly > 0 ? game.move(viewPly - 1) : null;
        board.show(game.positionAt(viewPly), flipped(), selected, targets, victims, last, BoardView.Style.from(app.store));
        confirmRow.setVisibility(waiting == null ? View.INVISIBLE : View.VISIBLE);
    }

    private static String side(boolean white) { return white ? "White" : "Black"; }

    /** "White, knight to f3". */
    private static String said(boolean white, String move) {
        return side(white) + ", " + Character.toLowerCase(move.charAt(0)) + move.substring(1);
    }

    private String moveText(int ply) { return Speak.move(game.positionAt(ply), game.move(ply)); }

    private String lastMoveText() {
        if (game.plies() == 0) return "No moves yet.";
        int ply = game.plies() - 1;
        return said(game.positionAt(ply).whiteToMove, moveText(ply)) + ".";
    }

    /** The sound and vibration for a move, chosen from the position before it. */
    private void feedback(Position before, Move m) {
        Position after = before.make(m);
        if (after.inCheck()) app.sound(Sounds.CHECK);
        else if (before.isCastle(m)) app.sound(Sounds.CASTLE);
        else if (before.isCapture(m)) app.sound(Sounds.CAPTURE);
        else app.sound(Sounds.MOVE);
        if (app.store.flag("vibrate", true)) root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private void endSound() {
        app.handler.postDelayed(new Runnable() {
            public void run() { if (!closed) app.sound(Sounds.END); }
        }, 350);
    }

    private boolean userTurn() {
        if (net()) return connected && game.position().whiteToMove == setup.userWhite;
        return setup.mode != COMPUTER || game.position().whiteToMove == setup.userWhite;
    }

    private void clearInput() {
        selected = -1;
        targets.clear();
        victims.clear();
        waiting = null;
        choices = null;
    }

    private String blocked() {
        if (viewPly != game.plies() && setup.mode != ANALYSIS) return "You are looking at an earlier move. Press Next to return.";
        if (over) return setup.mode == PUZZLE ? "The puzzle is solved. Choose Actions for the next puzzle."
                : "The game is over. Choose Actions for a new game.";
        if (net() && !connected) return setup.mode == ROOM ? "Still connecting to the room." : "Still connecting to Lichess.";
        if (net() && !userTurn()) return "Waiting for " + setup.opponent + " to move.";
        if (busy || !userTurn()) return "Please wait, " + setup.opponent + " is thinking.";
        return null;
    }

    // ----- touch -----

    @Override public void onSquare(int sq) {
        Position p = game.positionAt(viewPly);
        String no = blocked();
        if (no != null) {
            app.say(Speak.square(p, sq) + ". " + no);
            return;
        }
        List<Move> legal = p.legalMoves();
        if (selected >= 0 && (targets.contains(sq) || victims.contains(sq))) {
            int to = victims.contains(sq) ? p.ep : sq;
            List<Move> fit = new ArrayList<Move>();
            for (Move m : legal) if (m.from == selected && m.to == to) fit.add(m);
            if (fit.size() == 1) perform(fit.get(0));
            else choosePromotion(fit);
            return;
        }
        boolean wasSelected = sq == selected;
        clearInput();
        int piece = p.board[sq];
        if (wasSelected) {
            app.say("Selection cleared.");
        } else if (piece != 0 && (piece > 0) == p.whiteToMove) {
            selected = sq;
            for (Move m : legal) {
                if (m.from != sq) continue;
                targets.add(m.to);
                if (p.isEnPassant(m)) victims.add(p.enPassantVictim());
            }
            String name = Speak.colourPiece(piece);
            app.say(Character.toUpperCase(name.charAt(0)) + name.substring(1) + " on " + Position.name(sq) + " selected."
                    + (app.store.flag("listmoves", false) ? " " + Speak.targets(p, sq, legal) : "")
                    + (victims.isEmpty() ? "" : " It can take en passant."));
        } else {
            app.say(Speak.square(p, sq) + ".");
        }
        render();
    }

    private void choosePromotion(final List<Move> fit) {
        String[] names = new String[fit.size()];
        for (int i = 0; i < names.length; i++) names[i] = Speak.piece(fit.get(i).promo);
        new AlertDialog.Builder(app).setTitle("Promote to which piece?")
                .setItems(names, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (blocked() == null) perform(fit.get(which));
                    }
                }).show();
    }

    // ----- making moves -----

    private void perform(Move m) {
        clearInput();
        if (setup.mode == ANALYSIS) {
            while (game.plies() > viewPly) game.undo();
            // A new move replaces the reviewed game from here on.
            if (tags.length() > viewPly) tags = tags.substring(0, viewPly);
        }
        Position before = game.position();
        if (setup.mode == PUZZLE) {
            puzzleMove(before, m);
            return;
        }
        String text = Speak.move(before, m);
        if (!game.play(m)) return;
        viewPly = game.plies();
        feedback(before, m);
        String message = said(before.whiteToMove, text) + ".";
        String result = setup.mode == ANALYSIS || setup.mode == ONLINE ? null : game.result();
        if (result != null) message += " " + result;
        render();
        app.say(message);
        if (result != null && setup.mode != ONLINE) {
            endSound();
            finish(result, message);
        }
        if (setup.mode == ONLINE) sendMove(m.uci());
        if (setup.mode == ROOM) sendRoomMove(before, m, result);
        save();
        maybeComputer();
    }

    /** Records the result, then shows it in a dialog that returns to the Play tab. */
    private void finish(String result, final String message) {
        over = true;
        app.handler.postDelayed(new Runnable() {
            public void run() { if (!closed) gameOverDialog(message); }
        }, 1300);
        if (setup.mode == COMPUTER) {
            if (result.startsWith("Draw")) app.store.add("draws");
            else if (result.startsWith(side(setup.userWhite))) app.store.add("wins");
            else app.store.add("losses");
        }
        app.store.addHistory(setup.title + ". " + result, game.uciList());
    }

    private void gameOverDialog(String message) {
        new AlertDialog.Builder(app).setTitle("Game over").setMessage(message)
                .setPositiveButton("Back to Play", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { app.backToPlay(); }
                })
                .setNeutralButton("Review this game", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { app.reviewGame(0); }
                })
                .setOnCancelListener(new DialogInterface.OnCancelListener() {
                    public void onCancel(DialogInterface d) { app.backToPlay(); }
                })
                .show();
    }

    /** Games in progress are saved after every move. */
    private void save() {
        if (setup.mode != COMPUTER && setup.mode != FRIEND) return;
        app.store.setText("resume", over ? "" : setup.mode + "|" + setup.level + "|" + (setup.userWhite ? 1 : 0) + "|"
                + setup.opponent + "|" + setup.title + "|" + game.uciList());
    }

    private void maybeComputer() {
        if (setup.mode != COMPUTER || over || userTurn() || busy) return;
        busy = true;
        final int mine = ++generation;
        final Position p = game.position();
        final long started = System.currentTimeMillis();
        new Thread("computer-move") {
            @Override public void run() {
                final Move m = app.brain.play(p, setup.level);
                // Leave time for the previous announcement to be heard.
                long wait = Math.max(0, 800 - (System.currentTimeMillis() - started));
                app.handler.postDelayed(new Runnable() {
                    public void run() { computerMoved(mine, m); }
                }, wait);
            }
        }.start();
    }

    private void computerMoved(int mine, Move m) {
        if (closed || mine != generation) return;
        busy = false;
        if (m == null) return;
        Position before = game.position();
        String text = Speak.move(before, m);
        boolean following = viewPly == game.plies();
        if (!game.play(m)) return;
        feedback(before, m);
        clearInput();
        if (following) viewPly = game.plies();
        String result = game.result();
        render();
        String msg = said(before.whiteToMove, text) + "." + (result == null ? "" : " " + result);
        app.say(msg);
        if (result != null) {
            endSound();
            finish(result, msg);
        }
        save();
    }

    // ----- puzzles -----

    private void puzzleMove(Position before, Move m) {
        Puzzle z = setup.puzzle;
        int i = game.plies();
        Move want = before.parse(z.moves[i]);
        boolean last = i == z.moves.length - 1;
        Position after = before.make(m);
        boolean mates = after.inCheck() && after.legalMoves().isEmpty();
        if (!m.equals(want) && !(last && z.isMate() && mates)) {
            render();
            app.sound(Sounds.ERROR);
            String rating = "";
            if (!puzzleFailed) {
                puzzleFailed = true;
                rating = " Puzzle rating " + app.ratePuzzle(z, false) + ".";
            }
            app.say(Speak.move(before, m) + " is not the answer. Try again." + rating);
            return;
        }
        String text = said(before.whiteToMove, Speak.move(before, m));
        game.play(m);
        feedback(before, m);
        viewPly = game.plies();
        if (last) {
            over = true;
            app.store.markSolved(z.fen);
            int before0 = app.store.puzzleRating();
            int r = puzzleFailed ? before0 : app.ratePuzzle(z, true);
            render();
            endSound();
            String change = r > before0 ? ", up " + (r - before0) : r < before0 ? ", down " + (before0 - r) : "";
            final String msg = text + ". Puzzle solved. Puzzle rating " + r + change + "."
                    + (puzzleFailed ? " There was a wrong move first, so the rating did not go up." : "");
            if (!app.screenReaderSpeaks()) app.say(msg);
            app.handler.postDelayed(new Runnable() {
                public void run() { if (!closed) puzzleDoneDialog(msg); }
            }, 700);
            return;
        }
        final Position replyFrom = game.position();
        final Move reply = replyFrom.parse(z.moves[i + 1]);
        String replyText = said(replyFrom.whiteToMove, Speak.move(replyFrom, reply));
        game.play(reply);
        viewPly = game.plies();
        render();
        app.handler.postDelayed(new Runnable() {
            public void run() { if (!closed) feedback(replyFrom, reply); }
        }, 600);
        app.say(text + ". Correct. " + replyText + ". Find the next move.");
    }

    // ----- voice -----

    private void record() {
        if (voice.listening()) {
            voice.stop();
            app.say("Stopped listening.");
            return;
        }
        if (app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            app.say("Allow the microphone, then press Record again.");
            app.requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        app.quiet();
        root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        final ArrayList<String> hints = new ArrayList<String>();
        for (String s : new String[] {"knight", "bishop", "rook", "queen", "king", "pawn", "takes", "castle short",
                "castle long", "en passant", "yes", "no", "repeat", "undo"}) hints.add(s);
        hints.addAll(VoiceParser.letterHints());
        for (Move m : game.positionAt(viewPly).legalMoves()) {
            String t = Position.name(m.to);
            if (!hints.contains(t)) hints.add(t);
        }
        // A short pause, so that the screen reader is not recorded.
        app.handler.postDelayed(new Runnable() {
            public void run() {
                if (!closed) voice.listen(app.store.flag("offline", false), hints, GameScreen.this);
            }
        }, 300);
    }

    @Override public void onVoiceProblem(String message) { app.say(message); }

    @Override public void onHeard(List<String> guesses) {
        if (closed) return;
        String first = guesses.get(0);
        String said = " " + first.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim() + " ";
        if (waiting != null) {
            if (said.matches(" (yes|yeah|yep|confirm|ok|okay|correct) ")) { confirm(); return; }
            if (said.matches(" (no|nope|cancel|wrong) ")) { cancel(); return; }
        }
        if (command(said)) return;

        String no = blocked();
        if (no != null) { app.say(no); return; }
        Position p = game.positionAt(viewPly);
        List<Move> found = new ArrayList<Move>();
        if (choices != null) found = VoiceParser.narrow(guesses, p, choices);
        if (found.isEmpty()) found = VoiceParser.best(guesses, p, p.legalMoves());
        clearInput();
        if (found.isEmpty()) {
            app.sound(Sounds.ERROR);
            app.say("I heard " + first + ". That is not a legal move. Try again.");
        } else if (found.size() > 1) {
            choices = found;
            if (found.get(0).promo != 0) {
                app.say("Promote to which piece? Press Record and say queen, rook, bishop or knight.");
            } else {
                StringBuilder s = new StringBuilder("Which one? ");
                for (int i = 0; i < found.size(); i++)
                    s.append(i == 0 ? "" : ", or ").append(Speak.move(p, found.get(i)));
                app.say(s + ". Press Record and say the starting square.");
            }
        } else if (app.store.flag("confirm", true)) {
            waiting = found.get(0);
            String text = Speak.move(p, waiting);
            confirmButton.setText("Confirm " + text);
            app.say(text + "? Press Record and say yes, or press Confirm.");
        } else {
            perform(found.get(0));
            return;
        }
        render();
    }

    private boolean command(String said) {
        if (said.contains(" repeat ") || said.contains(" say again ")) repeat();
        else if (said.contains(" undo ") || said.contains(" take back ")) takeBack();
        else if (said.equals(" previous ") || said.equals(" back ")) step(-1);
        else if (said.equals(" next ")) step(1);
        else if (said.contains(" hint ")) hint();
        else if (net() && (said.contains(" time ") || said.contains(" clock "))) app.say(clockSpeech());
        else if (setup.mode == ONLINE && said.contains(" draw ")) onlineDraw(!said.contains(" decline ") && !said.contains(" no "));
        else if (setup.mode == ROOM && said.contains(" draw ")) roomDraw(!said.contains(" decline ") && !said.contains(" no "));
        else if (said.contains(" resign ")) resign();
        else if (said.contains(" where ")) {
            Position p = game.positionAt(viewPly);
            int type = VoiceParser.pieceNamed(said);
            boolean mine = setup.mode == COMPUTER ? setup.userWhite : p.whiteToMove;
            if (said.contains(" white ")) mine = true;
            else if (said.contains(" black ")) mine = false;
            else if (said.contains(" opponent") || said.contains(" his ") || said.contains(" her ")) mine = !mine;
            app.say(type == 0 ? "Say, for example, where is my queen." : Speak.where(p, mine, type));
        } else if (said.contains(" what ")) {
            List<Integer> squares = VoiceParser.squares(said);
            if (squares.isEmpty()) app.say("Say, for example, what is on e4.");
            else app.say(Speak.square(game.positionAt(viewPly), squares.get(0)) + ".");
        } else if (said.contains(" pieces ") || said.contains(" position ")) announcePieces();
        else return false;
        return true;
    }

    private void confirm() {
        Move m = waiting;
        if (m == null || blocked() != null) return;
        perform(m);
    }

    private void cancel() {
        clearInput();
        render();
        app.say("Cancelled.");
    }

    // ----- buttons -----

    /** "Book move, Sicilian Defense." or "Mistake. Best was knight to f3." for a reviewed move. */
    private String verdict(int ply) {
        if (ply >= tags.length()) return "";
        char t = tags.charAt(ply);
        StringBuilder s = new StringBuilder(" ").append(Review.describe(t));
        if (t == Review.BOOK) {
            String name = app.book().name(game.positionAt(ply + 1));
            if (!name.isEmpty()) s.append(", ").append(name);
        }
        s.append('.');
        if (Review.isError(t) && ply < bests.length) {
            Position before = game.positionAt(ply);
            Move best = before.parse(bests[ply]);
            if (best != null) s.append(" Best was ").append(Speak.move(before, best)).append('.');
        }
        return s.toString();
    }

    private void step(int delta) {
        int target = viewPly + delta;
        if (target < 0) { app.say("This is the start position."); return; }
        if (target > game.plies()) { app.say("This is the latest position."); return; }
        viewPly = target;
        clearInput();
        render();
        int shown = delta > 0 ? viewPly - 1 : viewPly;
        feedback(game.positionAt(shown), game.move(shown));
        if (viewPly == 0) {
            app.say("Start position.");
        } else {
            Position before = game.positionAt(viewPly - 1);
            app.say("Move " + before.fullmove + ", " + said(before.whiteToMove, moveText(viewPly - 1)) + "."
                    + (setup.mode == ANALYSIS ? verdict(viewPly - 1) : viewPly == game.plies() ? " Current position." : ""));
        }
    }

    private void repeat() {
        if (waiting != null) app.say("Waiting for you to confirm " + Speak.move(game.positionAt(viewPly), waiting) + ".");
        else if (viewPly == 0) app.say("No moves yet. " + side(game.positionAt(0).whiteToMove) + " to move.");
        else app.say(said(game.positionAt(viewPly - 1).whiteToMove, moveText(viewPly - 1)) + ".");
    }

    private void announcePieces() {
        Position p = game.positionAt(viewPly);
        app.say(Speak.army(p, true) + " " + Speak.army(p, false) + " " + side(p.whiteToMove) + " to move.");
    }

    private void moveList() {
        if (game.plies() == 0) { app.say("No moves yet."); return; }
        String[] lines = new String[game.plies()];
        for (int i = 0; i < lines.length; i++) {
            Position before = game.positionAt(i);
            lines[i] = before.fullmove + ", " + said(before.whiteToMove, moveText(i))
                    + (i < tags.length() ? ". " + Review.describe(tags.charAt(i)) : "");
        }
        new AlertDialog.Builder(app).setTitle("Move list")
                .setItems(lines, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        viewPly = which;
                        step(1);
                    }
                })
                .setNegativeButton("Close", null).show();
    }

    private void settings() {
        LinearLayout list = new LinearLayout(app);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(app.dp(16), app.dp(8), app.dp(16), app.dp(8));
        Runnable changed = new Runnable() { public void run() { render(); } };
        app.fillSettings(list, 0, changed);
        app.fillSettings(list, 1, changed);
        ScrollView scroll = new ScrollView(app);
        scroll.addView(list);
        new AlertDialog.Builder(app).setTitle("Board settings").setView(scroll)
                .setPositiveButton("Done", null).show();
    }

    private void actions() {
        final List<String> names = new ArrayList<String>();
        if (setup.mode == ONLINE) {
            onlineActions();
            return;
        }
        if (setup.mode == ROOM) {
            roomActions();
            return;
        }
        if (setup.mode == PUZZLE) {
            if (!over) names.add("Hint");
            if (!over) names.add("Show the next move");
            names.add("Restart puzzle");
            names.add("Next puzzle");
        } else {
            if (!over) names.add("Take back");
            if (!over) names.add("Hint");
            if (!over) names.add("Resign");
            if (over && game.plies() > 0) names.add("Review this game");
            names.add("New game");
        }
        new AlertDialog.Builder(app).setTitle("Actions")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        String a = names.get(which);
                        if (a.equals("Take back")) takeBack();
                        else if (a.equals("Hint")) hint();
                        else if (a.equals("Resign")) resign();
                        else if (a.equals("New game")) newGame();
                        else if (a.equals("Review this game")) app.reviewGame(0);
                        else if (a.equals("Show the next move")) showNext();
                        else if (a.equals("Restart puzzle")) app.replaceBoard(setup);
                        else app.nextPuzzle(setup.puzzleTopic, setup.puzzle);
                    }
                })
                .setNegativeButton("Close", null).show();
    }

    private void newGame() {
        setup.moves = "";
        app.store.setText("resume", "");
        app.replaceBoard(setup);
    }

    private void takeBack() {
        if (setup.mode == ROOM) { roomOffer("takeback"); return; }
        if (setup.mode == ONLINE) { onlineCall("Takeback requested.", new MainActivity.Call() { public void run() throws IOException { api().takeback(setup.gameId, true); } }); return; }
        if (setup.mode == PUZZLE) { app.say("Use Actions, then Restart puzzle."); return; }
        if (over && setup.mode != ANALYSIS) { app.say("The game is over."); return; }
        if (game.plies() == 0) { app.say("Nothing to take back."); return; }
        generation++;
        if (busy) app.brain.stop();
        busy = false;
        game.undo();
        // Against the computer, go back to the player's own turn.
        if (setup.mode == COMPUTER && !userTurn() && game.plies() > 0) game.undo();
        viewPly = game.plies();
        clearInput();
        render();
        save();
        app.say("Taken back. " + side(game.position().whiteToMove) + " to move.");
        maybeComputer();
    }

    private void resign() {
        if (setup.mode == ONLINE || setup.mode == ROOM) { onlineResign(); return; }
        if (over || (setup.mode != COMPUTER && setup.mode != FRIEND)) { app.say("There is no game to resign."); return; }
        new AlertDialog.Builder(app).setTitle("Resign this game?")
                .setPositiveButton("Resign", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (over || closed) return;
                        boolean loser = setup.mode == COMPUTER ? setup.userWhite : game.position().whiteToMove;
                        generation++;
                        if (busy) app.brain.stop();
                        busy = false;
                        String result = side(!loser) + " wins by resignation.";
                        finish(result, result);
                        save();
                        endSound();
                        app.say(result);
                    }
                })
                .setNegativeButton("Keep playing", null).show();
    }

    private void puzzleDoneDialog(String message) {
        new AlertDialog.Builder(app).setTitle("Puzzle solved").setMessage(message)
                .setPositiveButton("Next puzzle", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { app.nextPuzzle(setup.puzzleTopic, setup.puzzle); }
                })
                .setNegativeButton("Back to puzzles", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) { app.backToPuzzles(); }
                })
                .show();
    }

    private void showNext() {
        if (over) return;
        Position p = game.position();
        Move m = p.parse(setup.puzzle.moves[game.plies()]);
        if (!puzzleFailed) {
            puzzleFailed = true;
            app.ratePuzzle(setup.puzzle, false);
        }
        perform(m);
    }

    private void hint() {
        if (setup.mode == ONLINE) { app.say("Hints are not allowed in Lichess games."); return; }
        if (setup.mode == ROOM) { app.say("Hints are off in games against a friend."); return; }
        if (setup.mode == PUZZLE) {
            if (over) { app.say("The puzzle is solved."); return; }
            Move m = game.position().parse(setup.puzzle.moves[game.plies()]);
            int piece = game.position().board[m.from];
            app.say("Use the " + Speak.piece(piece) + " on " + Position.name(m.from) + ".");
            return;
        }
        String no = blocked();
        if (no != null) { app.say(no); return; }
        bestMove();
    }

    private void bestMove() {
        final Position p = game.positionAt(viewPly);
        if (p.legalMoves().isEmpty()) { app.say("There are no legal moves."); return; }
        final int mine = generation;
        app.say("Thinking.");
        new Thread("best-move") {
            @Override public void run() {
                final Engine.Result r = app.brain.best(p, 1);
                app.handler.post(new Runnable() {
                    public void run() {
                        if (closed || mine != generation || game.positionAt(viewPly) != p) return;
                        app.say(r.move == null ? "There are no legal moves."
                                : "Best move: " + Speak.move(p, r.move) + ". " + judge(r.score, p.whiteToMove));
                    }
                });
            }
        }.start();
    }

    private void checkMove() {
        if (viewPly == 0) { app.say("Press Next to reach a move first."); return; }
        if (viewPly - 1 < tags.length()) {
            Position before = game.positionAt(viewPly - 1);
            app.say(said(before.whiteToMove, moveText(viewPly - 1)) + "." + verdict(viewPly - 1));
            return;
        }
        final Position before = game.positionAt(viewPly - 1);
        final Move played = game.move(viewPly - 1);
        final Position after = game.positionAt(viewPly);
        app.say("Checking.");
        new Thread("check-move") {
            @Override public void run() {
                final Engine.Result best = app.brain.best(before, 1);
                final int score = after.legalMoves().isEmpty() ? (after.inCheck() ? Engine.MATE : 0)
                        : -app.brain.best(after, 1).score;
                app.handler.post(new Runnable() {
                    public void run() {
                        if (closed) return;
                        boolean isBest = played.equals(best.move);
                        char t = Review.tag(best.score, score, isBest, false);
                        String better = Review.isError(t) && best.move != null
                                ? " Best was " + Speak.move(before, best.move) + "." : "";
                        app.say(Review.describe(t) + "." + better + " " + judge(score, before.whiteToMove));
                    }
                });
            }
        }.start();
    }

    // ----- Lichess games -----

    boolean isOnline(String id) { return setup.mode == ONLINE && setup.gameId.equals(id); }

    /** A running real-time Lichess game asks before the board is left. */
    boolean canLeave() {
        if (setup.mode == ROOM) return over || !connected;
        return setup.mode != ONLINE || over || !clockGame;
    }

    private boolean net() { return setup.mode == ONLINE || setup.mode == ROOM; }

    void confirmLeave(final Runnable leave) {
        final boolean roomGame = setup.mode == ROOM;
        new AlertDialog.Builder(app).setTitle("Leave the game?")
                .setMessage(roomGame ? "Leaving resigns this game. Your friend will be told."
                        : "The game keeps running on Lichess and your clock keeps going. You can come back from Play online.")
                .setPositiveButton(roomGame ? "Resign and leave" : "Leave", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        if (roomGame && !over) {
                            final Room r = room;
                            final String res = "resign|" + (setup.userWhite ? "black" : "white");
                            app.background(new MainActivity.Call() { public void run() throws IOException { r.result(res); } });
                        }
                        if (leave != null) leave.run();
                    }
                })
                .setNegativeButton("Stay", null).show();
    }

    private Lichess api() { return app.lichess.api(); }

    /** Keeps the game stream open, reconnecting after network trouble, until the game ends. */
    private void connect() {
        final Lichess li = api();
        new Thread("lichess-game") {
            @Override public void run() {
                boolean warned = false;
                while (!closed && !over) {
                    Lichess.Handle h = new Lichess.Handle();
                    stream = h;
                    if (closed) return;
                    try {
                        li.game(setup.gameId, new Lichess.Lines() {
                            @Override public void onLine(final Map<String, Object> json) {
                                app.handler.post(new Runnable() { public void run() { if (!closed) onServer(json); } });
                            }
                        }, h);
                    } catch (final IOException e) {
                        if (!warned && !closed) {
                            warned = true;
                            app.handler.post(new Runnable() {
                                public void run() { if (!closed) app.say("Connection to Lichess lost. Reconnecting. " + MainActivity.problem(e)); }
                            });
                        }
                    }
                    app.handler.post(new Runnable() { public void run() { connected = false; } });
                    try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
                }
            }
        }.start();
    }

    private void onServer(Map<String, Object> m) {
        String type = Json.text(m, "type");
        if (type.equals("gameFull")) {
            Map<String, Object> white = Json.map(m, "white"), black = Json.map(m, "black");
            String me = app.lichess.id();
            if (!me.isEmpty()) setup.userWhite = Json.text(white, "id").equalsIgnoreCase(me);
            whiteName = name(white, "White");
            blackName = name(black, "Black");
            setup.opponent = setup.userWhite ? blackName : whiteName;
            String fen = Json.text(m, "initialFen");
            startFen = fen.isEmpty() || fen.equals("startpos") ? Position.START : fen;
            Map<String, Object> clock = Json.map(m, "clock");
            clockGame = clock != null;
            daysPerTurn = Json.number(m, "daysPerTurn", 0);
            boolean first = !everConnected;
            connected = true;
            everConnected = true;
            Map<String, Object> state = Json.map(m, "state");
            if (first) {
                Map<String, Object> opp = setup.userWhite ? black : white;
                long rating = Json.number(opp, "rating", 0);
                String control = clockGame ? OnlineGame.timeControl(timeControl(clock)) : daysPerTurn > 0
                        ? "Correspondence, " + daysPerTurn + (daysPerTurn == 1 ? " day" : " days") + " per move" : "No time limit";
                String intro = "Lichess game. You are " + side(setup.userWhite).toLowerCase(Locale.ROOT) + " against " + setup.opponent
                        + (rating > 0 ? ", rated " + rating : "") + ". " + control + ", " + (Json.flag(m, "rated") ? "rated" : "casual") + ".";
                applyState(state, intro);
            } else {
                applyState(state, null);
            }
            app.handler.removeCallbacks(ticker);
            if (clockGame) app.handler.post(ticker);
        } else if (type.equals("gameState")) {
            applyState(m, null);
        } else if (type.equals("opponentGone")) {
            oppGone = Json.flag(m, "gone");
            long secs = Json.number(m, "claimWinInSeconds", -1);
            app.say(oppGone ? setup.opponent + " has left the game." + (secs > 0 ? " You can claim victory in " + secs + " seconds, from Actions."
                    : " You can claim victory from Actions.") : setup.opponent + " is back.");
        } else if (type.equals("chatLine") && "player".equals(Json.text(m, "room"))) {
            String who = Json.text(m, "username");
            if (!who.equalsIgnoreCase(app.lichess.name()) && !who.equals("lichess")) app.say(who + " says: " + Json.text(m, "text"));
        }
    }

    private static String name(Map<String, Object> player, String fallback) {
        String n = Json.text(player, "name");
        if (n.isEmpty()) n = Json.text(player, "aiLevel").isEmpty() ? fallback : "Lichess computer level " + Json.text(player, "aiLevel");
        return n;
    }

    private static Map<String, Object> timeControl(Map<String, Object> clock) {
        Map<String, Object> tc = new java.util.HashMap<String, Object>();
        tc.put("type", "clock");
        tc.put("limit", Json.number(clock, "initial", 0) / 1000);
        tc.put("increment", Json.number(clock, "increment", 0) / 1000);
        return tc;
    }

    private void rebuild(List<String> moves) {
        game = Game.fromUci(startFen, android.text.TextUtils.join(" ", moves));
    }

    /** Brings the board in line with Lichess and says what changed. intro: spoken first, on connecting. */
    private void applyState(Map<String, Object> st, String intro) {
        if (st == null) return;
        StringBuilder say = new StringBuilder(intro == null ? "" : intro);
        boolean following = viewPly == game.plies();
        List<String> server = OnlineGame.split(Json.text(st, "moves"));
        serverMoves = Json.text(st, "moves");
        List<String> local = OnlineGame.split(game.uciList());
        List<String> added = OnlineGame.newMoves(local, server);
        if (intro != null && !local.equals(server)) added = null;
        if (added == null) {
            rebuild(server);
            pendingUci = null;
            clearInput();
            viewPly = game.plies();
            if (intro == null) say.append(" The position was taken back.");
            else if (game.plies() > 0) say.append(' ').append(lastMoveText());
        } else {
            for (String uci : added) {
                Position before = game.position();
                Move mv = before.parse(uci);
                if (mv == null) { rebuild(server); break; }
                String text = Speak.move(before, mv);
                game.play(mv);
                if (uci.equals(pendingUci)) { pendingUci = null; continue; } // already announced
                clearInput();
                feedback(before, mv);
                say.append(' ').append(said(before.whiteToMove, text)).append('.');
            }
            if (following) viewPly = game.plies();
        }
        wtime = Json.number(st, "wtime", -1);
        btime = Json.number(st, "btime", -1);
        stateAt = System.currentTimeMillis();
        boolean draw = Json.flag(st, setup.userWhite ? "bdraw" : "wdraw");
        if (draw && !oppDraw) say.append(' ').append(setup.opponent).append(" offers a draw. Open Actions to accept or decline.");
        oppDraw = draw;
        boolean takeback = Json.flag(st, setup.userWhite ? "btakeback" : "wtakeback");
        if (takeback && !oppTakeback) say.append(' ').append(setup.opponent).append(" asks to take back a move. Open Actions to answer.");
        oppTakeback = takeback;
        String status = Json.text(st, "status");
        if (OnlineGame.finished(status) && !over) {
            String result = OnlineGame.result(status, Json.text(st, "winner"), whiteName, blackName);
            say.append(' ').append(result);
            endSound();
            finish(result, say.toString().trim());
            if (stream != null) stream.close();
            app.handler.removeCallbacks(ticker);
        } else if (intro != null && !over) {
            say.append(userTurn() ? " Your move." : " Waiting for " + setup.opponent + ".");
        }
        render();
        tick();
        if (say.length() > 0) app.say(say.toString().trim());
    }

    private void sendMove(final String uci) {
        pendingUci = uci;
        final Lichess li = api();
        new Thread("lichess-move") {
            @Override public void run() {
                try {
                    li.move(setup.gameId, uci);
                } catch (final IOException e) {
                    app.handler.post(new Runnable() {
                        public void run() {
                            if (closed) return;
                            app.sound(Sounds.ERROR);
                            pendingUci = null;
                            rebuild(OnlineGame.split(serverMoves));
                            viewPly = game.plies();
                            clearInput();
                            render();
                            app.say("Lichess did not accept the move. " + MainActivity.problem(e));
                        }
                    });
                }
            }
        }.start();
    }

    /** Remaining time in milliseconds, counting down for the side to move. */
    private long remaining(boolean white) {
        long t = white ? wtime : btime;
        if (t < 0) return -1;
        boolean running = !over && game.plies() >= 2 && game.position().whiteToMove == white;
        return running ? Math.max(0, t - (System.currentTimeMillis() - stateAt)) : t;
    }

    private void tick() {
        app.handler.removeCallbacks(ticker);
        if (!net() || closed || clockView == null) return;
        if (!clockGame || wtime < 0) {
            clockView.setText(daysPerTurn > 0 ? "Correspondence, " + daysPerTurn + " days per move" : "");
            return;
        }
        long mine = remaining(setup.userWhite), theirs = remaining(!setup.userWhite);
        clockView.setText("You " + OnlineGame.shownTime(mine) + "     " + setup.opponent + " " + OnlineGame.shownTime(theirs));
        long[] marks = {60000, 30000, 10000};
        String[] words = {"One minute left.", "30 seconds left.", "10 seconds left."};
        if (setup.mode == ROOM && !over && !claimed && game.plies() >= 2) {
            boolean myTurn = game.position().whiteToMove == setup.userWhite;
            if (myTurn && mine == 0) {
                // Flag fall: the player whose time ran out records the loss.
                claimed = true;
                final String res = "outoftime|" + (setup.userWhite ? "black" : "white");
                app.background(new MainActivity.Call() { public void run() throws IOException { room.result(res); } });
            } else if (!myTurn && theirs == 0 && System.currentTimeMillis() - stateAt > (setup.userWhite ? btime : wtime) + 5000) {
                // The friend's phone did not record it (for example, it went offline): claim the win on time.
                claimed = true;
                final String res = "outoftime|" + (setup.userWhite ? "white" : "black");
                app.background(new MainActivity.Call() { public void run() throws IOException { room.result(res); } });
            }
        }
        for (int i = 0; i < marks.length; i++)
            if (lastMine > marks[i] && mine <= marks[i] && mine > 0 && game.position().whiteToMove == setup.userWhite) app.say(words[i]);
        lastMine = mine;
        if (!over) app.handler.postDelayed(ticker, 1000);
    }

    private String clockSpeech() {
        if (!clockGame) return daysPerTurn > 0 ? "Correspondence game, " + daysPerTurn + (daysPerTurn == 1 ? " day" : " days") + " per move."
                : "This game has no clock.";
        if (wtime < 0) return "The clock has not started.";
        return "You have " + OnlineGame.spokenTime(remaining(setup.userWhite)) + ". " + setup.opponent + " has "
                + OnlineGame.spokenTime(remaining(!setup.userWhite)) + "."
                + (game.plies() < 2 ? " Clocks start after both players have moved." : "");
    }

    private void onlineCall(final String done, final MainActivity.Call call) {
        if (over) { app.say("The game is over."); return; }
        new Thread("lichess-action") {
            @Override public void run() {
                String msg;
                try {
                    call.run();
                    msg = done;
                } catch (IOException e) {
                    msg = MainActivity.problem(e);
                }
                final String m = msg;
                app.handler.post(new Runnable() { public void run() { if (!closed && m != null) app.say(m); } });
            }
        }.start();
    }

    private void onlineDraw(final boolean yes) {
        String done = oppDraw ? (yes ? null : "Draw declined.") : (yes ? "Draw offered." : null);
        if (!oppDraw && !yes) return;
        onlineCall(done, new MainActivity.Call() { public void run() throws IOException { api().draw(setup.gameId, yes); } });
    }

    private void onlineResign() {
        if (over) { app.say("The game is over."); return; }
        new AlertDialog.Builder(app).setTitle("Resign this game?")
                .setPositiveButton("Resign", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        if (setup.mode == ROOM) {
                            final String res = "resign|" + (setup.userWhite ? "black" : "white");
                            roomCall(null, new MainActivity.Call() { public void run() throws IOException { room.result(res); } });
                            return;
                        }
                        onlineCall(null, new MainActivity.Call() { public void run() throws IOException { api().resign(setup.gameId); } });
                    }
                })
                .setNegativeButton("Keep playing", null).show();
    }

    private void onlineActions() {
        final List<String> names = new ArrayList<String>();
        if (!over) {
            if (oppDraw) { names.add("Accept draw"); names.add("Decline draw"); } else names.add("Offer draw");
            if (oppTakeback) { names.add("Accept takeback"); names.add("Decline takeback"); }
            else if (game.plies() > 0) names.add("Ask to take back a move");
            if (game.plies() < 2) names.add("Abort game");
            if (oppGone) names.add("Claim victory");
            names.add("Resign");
        } else {
            names.add("Review this game");
            names.add("Back to Play online");
        }
        new AlertDialog.Builder(app).setTitle("Actions")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        String a = names.get(which);
                        final String id = setup.gameId;
                        if (a.equals("Accept draw")) onlineDraw(true);
                        else if (a.equals("Decline draw")) onlineDraw(false);
                        else if (a.equals("Offer draw")) onlineDraw(true);
                        else if (a.equals("Accept takeback")) onlineCall(null, new MainActivity.Call() { public void run() throws IOException { api().takeback(id, true); } });
                        else if (a.equals("Decline takeback")) onlineCall("Takeback declined.", new MainActivity.Call() { public void run() throws IOException { api().takeback(id, false); } });
                        else if (a.equals("Ask to take back a move")) takeBack();
                        else if (a.equals("Abort game")) onlineCall(null, new MainActivity.Call() { public void run() throws IOException { api().abort(id); } });
                        else if (a.equals("Claim victory")) onlineCall(null, new MainActivity.Call() { public void run() throws IOException { api().claimVictory(id); } });
                        else if (a.equals("Resign")) onlineResign();
                        else if (a.equals("Review this game")) app.reviewGame(0);
                        else app.onBackPressed();
                    }
                })
                .setNegativeButton("Close", null).show();
    }

    // ----- room games -----

    private void connectRoom() {
        room = new Room(app.roomServer(), setup.roomCode);
        final Room r = room;
        new Thread("room-game") {
            @Override public void run() {
                boolean warned = false;
                while (!closed) {
                    Lichess.Handle h = new Lichess.Handle();
                    stream = h;
                    if (closed) return;
                    try {
                        r.listen(new Lichess.Lines() {
                            @Override public void onLine(final Map<String, Object> st) {
                                app.handler.post(new Runnable() { public void run() { if (!closed) applyRoom(st); } });
                            }
                        }, h);
                    } catch (final IOException e) {
                        if (!warned && !closed && !over) {
                            warned = true;
                            app.handler.post(new Runnable() {
                                public void run() { if (!closed && !over) app.say("Connection to the room lost. Reconnecting."); }
                            });
                        }
                    }
                    if (over) return;
                    try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
                }
            }
        }.start();
    }

    /** Brings the board in line with the room and says what changed. */
    private void applyRoom(Map<String, Object> st) {
        if (st.isEmpty()) {
            if (!over) app.say("The room was closed.");
            return;
        }
        StringBuilder say = new StringBuilder();
        boolean first = !connected;
        if (first) {
            connected = true;
            boolean hostWhite = Json.flag(st, "hostWhite");
            setup.userWhite = setup.roomHost == hostWhite;
            setup.opponent = Json.text(st, setup.roomHost ? "guest" : "host");
            if (setup.opponent.isEmpty()) setup.opponent = "your friend";
            whiteName = setup.userWhite ? "You" : setup.opponent;
            blackName = setup.userWhite ? setup.opponent : "You";
            long limit = Json.number(st, "limit", 0);
            increment = Json.number(st, "inc", 0);
            clockGame = limit > 0;
            String control = clockGame ? OnlineGame.timeControl(clockMap(limit, increment)) : "No clock";
            say.append("Room ").append(Room.spaced(setup.roomCode)).append(". You are ")
                    .append(side(setup.userWhite).toLowerCase(Locale.ROOT)).append(" against ").append(setup.opponent)
                    .append(". ").append(control).append('.');
            app.handler.post(heartbeat);
        }
        boolean following = viewPly == game.plies();
        List<String> server = OnlineGame.split(Json.text(st, "moves"));
        serverMoves = Json.text(st, "moves");
        List<String> local = OnlineGame.split(game.uciList());
        List<String> added = OnlineGame.newMoves(local, server);
        boolean moved = false;
        if (first && !local.equals(server)) added = null;
        if (added == null) {
            rebuild(server);
            pendingUci = null;
            clearInput();
            viewPly = game.plies();
            moved = true;
            if (!first) say.append(" The position was taken back.");
            else if (game.plies() > 0) say.append(' ').append(lastMoveText());
        } else {
            for (String uci : added) {
                Position before = game.position();
                Move mv = before.parse(uci);
                if (mv == null) { rebuild(server); break; }
                String text = Speak.move(before, mv);
                game.play(mv);
                moved = true;
                if (uci.equals(pendingUci)) { pendingUci = null; continue; }
                clearInput();
                feedback(before, mv);
                say.append(' ').append(said(before.whiteToMove, text)).append('.');
            }
            if (following) viewPly = game.plies();
        }
        // Clocks: each player writes their own time after moving; the side to move counts down from now.
        long w = Json.number(st, "wms", -1), b = Json.number(st, "bms", -1);
        if (clockGame && (moved || first || wtime < 0)) {
            wtime = w;
            btime = b;
            stateAt = System.currentTimeMillis();
        }
        String offer = Json.text(st, "offer");
        String mine = setup.userWhite ? "w:" : "b:";
        if (!offer.equals(lastOffer)) {
            if (!offer.isEmpty() && !offer.startsWith(mine))
                say.append(' ').append(setup.opponent).append(offer.endsWith("draw") ? " offers a draw." : " asks to take back a move.")
                        .append(" Open Actions to answer.");
            else if (offer.isEmpty() && lastOffer.startsWith(mine) && Json.text(st, "result").isEmpty() && !moved)
                say.append(' ').append(setup.opponent).append(" declined your offer.");
            lastOffer = offer;
        }
        oppDraw = offer.equals((setup.userWhite ? "b" : "w") + ":draw");
        oppTakeback = offer.equals((setup.userWhite ? "b" : "w") + ":takeback");
        String seen = String.valueOf(Json.number(Json.map(st, "seen"), setup.userWhite ? "b" : "w", 0));
        if (!seen.equals(oppSeen)) {
            oppSeen = seen;
            oppSeenAt = System.currentTimeMillis();
            if (oppSilent) { oppSilent = false; say.append(' ').append(setup.opponent).append(" is back."); }
        }
        String result = Json.text(st, "result");
        if (!result.isEmpty() && !over) {
            String[] r = result.split("\\|", -1);
            String text = OnlineGame.result(r[0], r.length > 1 ? r[1] : "", "White", "Black");
            say.append(' ').append(text);
            endSound();
            finish(text, say.toString().trim());
            if (stream != null) stream.close();
            app.handler.removeCallbacks(ticker);
        } else if (first && !over) {
            say.append(userTurn() ? " Your move." : " Waiting for " + setup.opponent + ".");
        }
        render();
        tick();
        if (say.length() > 0) app.say(say.toString().trim());
        if (first) {
            app.handler.removeCallbacks(ticker);
            if (clockGame) app.handler.post(ticker);
        }
    }

    private static Map<String, Object> clockMap(long limit, long inc) {
        Map<String, Object> tc = new java.util.HashMap<String, Object>();
        tc.put("type", "clock");
        tc.put("limit", limit);
        tc.put("increment", inc);
        return tc;
    }

    private void sendRoomMove(Position before, Move m, String localResult) {
        pendingUci = m.uci();
        boolean white = before.whiteToMove;
        long ms = white ? wtime : btime;
        if (clockGame && ms >= 0) {
            // The clock runs from each player's second move, as on Lichess.
            if (game.plies() > 2) ms = Math.max(0, ms - (System.currentTimeMillis() - stateAt)) + increment * 1000;
            if (white) wtime = ms; else btime = ms;
            stateAt = System.currentTimeMillis();
        }
        String result = "";
        if (localResult != null) {
            String status = localResult.contains("checkmate") ? "mate" : localResult.contains("stalemate") ? "stalemate" : "draw";
            result = status + "|" + (status.equals("mate") ? (white ? "white" : "black") : "");
        }
        final String moves = game.uciList(), res = result;
        final long remaining = ms;
        final boolean w = white;
        final Room r = room;
        new Thread("room-move") {
            @Override public void run() {
                try {
                    r.move(moves, w, remaining, res);
                } catch (final IOException e) {
                    app.handler.post(new Runnable() {
                        public void run() {
                            if (closed) return;
                            app.sound(Sounds.ERROR);
                            pendingUci = null;
                            over = false;
                            rebuild(OnlineGame.split(serverMoves));
                            viewPly = game.plies();
                            clearInput();
                            render();
                            app.say("The move could not be sent. Check the internet connection, then play it again.");
                        }
                    });
                }
            }
        }.start();
    }

    /** Sends a heartbeat every 20 seconds, and notices when the friend has stopped sending theirs. */
    private void roomHeartbeat() {
        if (closed || over || room == null) return;
        final Room r = room;
        final boolean w = setup.userWhite;
        new Thread("room-seen") {
            @Override public void run() {
                try { r.seen(w); } catch (IOException ignored) { /* the next one may get through */ }
            }
        }.start();
        if (!oppSilent && oppSeenAt > 0 && System.currentTimeMillis() - oppSeenAt > 60000) {
            oppSilent = true;
            app.say(setup.opponent + " may have lost connection. You can wait, or choose Actions to end the game.");
        }
        app.handler.postDelayed(heartbeat, 20000);
    }

    /** Runs a room write off the main thread. done: spoken when it worked. */
    private void roomCall(final String done, final MainActivity.Call call) {
        if (over) { app.say("The game is over."); return; }
        new Thread("room-action") {
            @Override public void run() {
                String msg;
                try {
                    call.run();
                    msg = done;
                } catch (IOException e) {
                    msg = "That did not reach the room. Check the internet connection.";
                }
                final String m = msg;
                app.handler.post(new Runnable() { public void run() { if (!closed && m != null) app.say(m); } });
            }
        }.start();
    }

    private void roomOffer(final String what) {
        if (what.equals("takeback") && game.plies() == 0) { app.say("There is no move to take back."); return; }
        final String offer = (setup.userWhite ? "w:" : "b:") + what;
        lastOffer = offer;
        roomCall(what.equals("draw") ? "Draw offered." : "Takeback requested.",
                new MainActivity.Call() { public void run() throws IOException { room.offer(offer); } });
    }

    private void roomDraw(boolean yes) {
        if (!oppDraw) { if (yes) roomOffer("draw"); return; }
        if (yes) roomCall(null, new MainActivity.Call() { public void run() throws IOException { room.result("draw|"); } });
        else roomCall("Draw declined.", new MainActivity.Call() { public void run() throws IOException { room.offer(""); } });
    }

    private void roomTakeback(boolean yes) {
        if (!yes) {
            roomCall("Takeback declined.", new MainActivity.Call() { public void run() throws IOException { room.offer(""); } });
            return;
        }
        // Undo the asker's last move: one move if it is now my turn to answer it, two if I have already replied.
        boolean askerWhite = !setup.userWhite;
        int remove = game.position().whiteToMove == askerWhite ? 2 : 1;
        List<String> moves = new ArrayList<String>(OnlineGame.split(game.uciList()));
        for (int i = 0; i < remove && !moves.isEmpty(); i++) moves.remove(moves.size() - 1);
        final String list = android.text.TextUtils.join(" ", moves);
        roomCall(null, new MainActivity.Call() { public void run() throws IOException { room.takeback(list); } });
    }

    private void roomActions() {
        final List<String> names = new ArrayList<String>();
        if (!over) {
            if (oppDraw) { names.add("Accept draw"); names.add("Decline draw"); } else names.add("Offer draw");
            if (oppTakeback) { names.add("Accept takeback"); names.add("Decline takeback"); }
            else if (game.plies() > 0) names.add("Ask to take back a move");
            if (game.plies() < 2) names.add("Abort game");
            if (oppSilent) names.add("End game, friend has left");
            names.add("Resign");
        } else {
            names.add("Review this game");
            names.add("Back to Play");
        }
        new AlertDialog.Builder(app).setTitle("Actions")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        String a = names.get(which);
                        if (a.equals("Accept draw")) roomDraw(true);
                        else if (a.equals("Decline draw")) roomDraw(false);
                        else if (a.equals("Offer draw")) roomOffer("draw");
                        else if (a.equals("Accept takeback")) roomTakeback(true);
                        else if (a.equals("Decline takeback")) roomTakeback(false);
                        else if (a.equals("Ask to take back a move")) roomOffer("takeback");
                        else if (a.equals("Abort game")) roomCall(null, new MainActivity.Call() { public void run() throws IOException { room.result("aborted|"); } });
                        else if (a.startsWith("End game")) {
                            final String res = "timeout|" + (setup.userWhite ? "white" : "black");
                            roomCall(null, new MainActivity.Call() { public void run() throws IOException { room.result(res); } });
                        }
                        else if (a.equals("Resign")) onlineResign();
                        else if (a.equals("Review this game")) app.reviewGame(0);
                        else app.backToPlay();
                    }
                })
                .setNegativeButton("Close", null).show();
    }

    private static String judge(int score, boolean scoreIsForWhite) {
        int white = scoreIsForWhite ? score : -score;
        String who = white > 0 ? "White" : "Black";
        int a = Math.abs(white);
        if (a > Engine.MATE / 2) return who + " can force checkmate.";
        if (a < 50) return "The position is about level.";
        return who + (a < 150 ? " is slightly better." : a < 350 ? " is clearly better." : " is winning.");
    }
}
