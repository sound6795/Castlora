package com.castlora.app;

import android.content.Context;
import android.content.res.AssetFileDescriptor;

import com.castlora.app.chess.Engine;
import com.castlora.app.chess.Move;
import com.castlora.app.chess.Position;
import com.castlora.app.chess.UciEngine;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Stockfish 19 when it can run on this phone, the small built-in engine otherwise. */
final class Brain {
    static final String NET = "nn-1a298aa575a0.nnue";
    private static final long NET_SIZE = 98511183L;

    private final Context context;
    private final Store store;
    private final CountDownLatch started = new CountDownLatch(1);
    private volatile UciEngine stockfish;
    private volatile String problem = "Not started yet";
    private boolean launched;

    Brain(Context c, Store store) {
        context = c.getApplicationContext();
        this.store = store;
        // If the app closed while Stockfish was starting last time, do not try again automatically.
        if (store.flag("engineStarting", false)) {
            store.setFlag("engineStarting", false);
            store.setFlag("useStockfish", false);
            CrashLog.note(context, "The app closed while starting Stockfish. Stockfish has been switched off; "
                    + "it can be switched on again in Settings, Engine and analysis.", null);
        }
    }

    /** Starts Stockfish in the background, once. Called when a board opens, not at app launch. */
    synchronized void launch() {
        if (launched) return;
        launched = true;
        if (!store.flag("useStockfish", true)) {
            problem = "Stockfish is switched off in Settings";
            started.countDown();
            return;
        }
        new Thread("stockfish-start") {
            @Override public void run() { startEngine(); }
        }.start();
    }

    private void startEngine() {
        store.setFlag("engineStarting", true);
        try {
            File exe = new File(context.getApplicationInfo().nativeLibraryDir, "libstockfish.so");
            if (!exe.exists()) throw new IOException("Stockfish is not built for this phone's processor");
            File net = new File(context.getFilesDir(), NET);
            if (net.length() != NET_SIZE) copyNet(net);
            UciEngine e = new UciEngine(Arrays.asList(exe.getAbsolutePath()), context.getFilesDir());
            e.option("EvalFile", net.getAbsolutePath());
            e.option("Threads", String.valueOf(Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2))));
            e.option("Hash", "64");
            e.ready();
            stockfish = e;
            problem = null;
        } catch (Throwable ex) {
            problem = ex.getMessage() == null ? ex.toString() : ex.getMessage();
            CrashLog.note(context, "Stockfish could not start: " + problem, null);
        } finally {
            store.setFlag("engineStarting", false);
            started.countDown();
        }
    }

    private void copyNet(File net) throws IOException {
        File tmp = new File(net.getPath() + ".tmp");
        InputStream in = context.getAssets().open(NET);
        OutputStream out = new FileOutputStream(tmp);
        try {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            in.close();
            out.close();
        }
        if (tmp.length() != NET_SIZE || !tmp.renameTo(net)) throw new IOException("Could not unpack the Stockfish network");
    }

    /** Waits for Stockfish to start, the first time only. */
    private UciEngine engine() {
        launch();
        try {
            started.await(90, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        return stockfish;
    }

    String status() {
        if (stockfish != null) return stockfish.name() + " is ready.";
        if (launched && started.getCount() > 0) return "Stockfish is starting.";
        if (!launched) return "Stockfish starts when a board is opened.";
        return "Using the built-in engine. Stockfish could not start: " + problem;
    }

    // Levels 1 and 2 are for true beginners: Stockfish cannot play that weakly.
    private static final int[] SKILL = {0, 0, 1, 4, 8, 12, 16, 20};
    private static final String[] GO = {"", "", "depth 4", "depth 7", "depth 10 movetime 400", "depth 14 movetime 600",
            "movetime 800", "movetime 1200"};

    /** A move for a computer opponent of level 1 to 8. */
    Move play(Position p, int level) {
        int i = Math.max(1, Math.min(8, level)) - 1;
        UciEngine e = i < 2 ? null : engine();
        if (e != null) {
            try {
                Move m = p.parse(e.search(p.fen(), GO[i], 1, SKILL[i]).best);
                if (m != null) return m;
            } catch (Throwable ex) {
                lost(ex);
            }
        }
        return new Engine().choose(p, level);
    }

    private static final String[] STRENGTH = {"depth 10 movetime 150", "depth 13 movetime 350", "depth 18 movetime 1200"};

    /** The best move and its score for the side to move. strength: 0 fast, 1 normal, 2 deep. */
    Engine.Result best(Position p, int strength) {
        UciEngine e = engine();
        if (e != null) {
            try {
                UciEngine.Result r = e.search(p.fen(), STRENGTH[Math.max(0, Math.min(2, strength))], 1, 20);
                Move m = r.best == null ? null : p.parse(r.best);
                int value = r.lines.isEmpty() ? 0 : r.lines.get(0).value();
                if (m != null) return new Engine.Result(m, value);
            } catch (Throwable ex) {
                lost(ex);
            }
        }
        return new Engine().search(p, 3 + strength, 1500 + 1500 * strength, 0);
    }

    private void lost(Throwable ex) {
        stockfish = null;
        problem = ex.getMessage();
    }

    void stop() {
        UciEngine e = stockfish;
        if (e != null) e.stop();
    }

    void quit() {
        UciEngine e = stockfish;
        if (e != null) e.quit();
    }
}
