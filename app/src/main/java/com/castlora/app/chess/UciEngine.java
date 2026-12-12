package com.castlora.app.chess;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/** Talks to a UCI chess engine such as Stockfish running as a separate process. */
public final class UciEngine {
    private final Process process;
    private final Writer in;
    private final BufferedReader out;
    private int multiPv = 1, skill = 20;
    private String name = "UCI engine";

    /** One engine line: the first move and its score for the side to move. */
    public static final class Line {
        public String move;
        public int cp;
        public int mate; // 0 when not a mate score

        public int value() {
            if (mate > 0) return Engine.MATE - mate;
            if (mate < 0) return -Engine.MATE - mate;
            return cp;
        }
    }

    public static final class Result {
        public String best;
        public final List<Line> lines = new ArrayList<Line>();
    }

    public UciEngine(List<String> command, File dir) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(command);
        if (dir != null) pb.directory(dir);
        pb.redirectErrorStream(true);
        process = pb.start();
        in = new OutputStreamWriter(process.getOutputStream(), "UTF-8");
        out = new BufferedReader(new InputStreamReader(process.getInputStream(), "UTF-8"));
        send("uci");
        String line;
        while ((line = read()) != null && !line.equals("uciok"))
            if (line.startsWith("id name ")) name = line.substring(8);
    }

    public String name() { return name; }

    private void send(String command) throws IOException {
        synchronized (in) {
            in.write(command + "\n");
            in.flush();
        }
    }

    private String read() throws IOException {
        String line = out.readLine();
        if (line == null) throw new IOException("The engine stopped");
        return line.trim();
    }

    public synchronized void option(String name, String value) throws IOException {
        send("setoption name " + name + " value " + value);
    }

    public synchronized void ready() throws IOException {
        send("isready");
        while (!read().equals("readyok")) { /* skip output */ }
    }

    public synchronized void newGame() throws IOException {
        send("ucinewgame");
        ready();
    }

    /**
     * Runs one search. go is what follows "go", for example "depth 12 movetime 500".
     * Skill 20 is full strength.
     */
    public synchronized Result search(String fen, String go, int lines, int skillLevel) throws IOException {
        if (lines != multiPv) { option("MultiPV", String.valueOf(lines)); multiPv = lines; }
        if (skillLevel != skill) { option("Skill Level", String.valueOf(skillLevel)); skill = skillLevel; }
        send("position fen " + fen);
        send("go " + go);
        TreeMap<Integer, Line> found = new TreeMap<Integer, Line>();
        Result result = new Result();
        while (true) {
            String l = read();
            if (l.startsWith("bestmove")) {
                String[] p = l.split("\\s+");
                result.best = p.length > 1 && !p[1].equals("(none)") ? p[1] : null;
                break;
            }
            if (!l.startsWith("info") || !l.contains(" score ") || !l.contains(" pv ")) continue;
            String[] p = l.split("\\s+");
            Line line = new Line();
            int index = 1;
            for (int i = 1; i < p.length - 1; i++) {
                if (p[i].equals("multipv")) index = Integer.parseInt(p[i + 1]);
                else if (p[i].equals("score") && i + 2 < p.length) {
                    if (p[i + 1].equals("cp")) line.cp = Integer.parseInt(p[i + 2]);
                    else if (p[i + 1].equals("mate")) {
                        line.mate = Integer.parseInt(p[i + 2]);
                        if (line.mate == 0) line.mate = -1; // mated now
                    }
                } else if (p[i].equals("pv")) {
                    line.move = p[i + 1];
                    break;
                }
            }
            found.put(index, line);
        }
        result.lines.addAll(found.values());
        return result;
    }

    /** Ends a running search early. Safe to call from any thread. */
    public void stop() {
        try { send("stop"); } catch (IOException ignored) { /* already gone */ }
    }

    public void quit() {
        try { send("quit"); } catch (IOException ignored) { /* already gone */ }
        process.destroy();
    }
}
