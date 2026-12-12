package com.castlora.app;

import android.os.Handler;

import com.castlora.app.online.Json;
import com.castlora.app.online.Lichess;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** The signed-in Lichess account and its event stream (challenges and game starts) while the app is open. */
final class LichessSession {
    interface Listener {
        void onLichessEvent(Map<String, Object> event);
        void onLichessSignedOut(String reason);
    }

    private final Store store;
    private final Handler handler;
    Listener listener;
    private volatile boolean running;
    private volatile Lichess.Handle events;
    /** Games in progress, by game id, from gameStart events. */
    final Map<String, Map<String, Object>> games = new LinkedHashMap<String, Map<String, Object>>();
    /** Challenges sent to this player, by challenge id. */
    final Map<String, Map<String, Object>> incoming = new LinkedHashMap<String, Map<String, Object>>();

    LichessSession(Store store, Handler handler) {
        this.store = store;
        this.handler = handler;
    }

    boolean signedIn() { return !store.text("lichessToken").isEmpty(); }

    String id() { return store.text("lichessId"); }

    String name() { return store.text("lichessName"); }

    Lichess api() { return new Lichess(Lichess.SITE, store.text("lichessToken")); }

    void signIn(String token, String id, String name) {
        store.setText("lichessToken", token);
        store.setText("lichessId", id);
        store.setText("lichessName", name);
        start();
    }

    void signOut() {
        final Lichess old = api();
        stop();
        store.setText("lichessToken", "");
        store.setText("lichessId", "");
        store.setText("lichessName", "");
        games.clear();
        incoming.clear();
        new Thread("lichess-sign-out") {
            @Override public void run() {
                try { old.signOut(); } catch (IOException ignored) { /* the token is forgotten anyway */ }
            }
        }.start();
    }

    /** Opens the event stream, reconnecting until stop() is called. */
    synchronized void start() {
        if (running || !signedIn()) return;
        running = true;
        final Lichess li = api();
        new Thread("lichess-events") {
            @Override public void run() {
                while (running) {
                    Lichess.Handle h = new Lichess.Handle();
                    events = h;
                    try {
                        li.events(new Lichess.Lines() {
                            @Override public void onLine(final Map<String, Object> json) {
                                handler.post(new Runnable() {
                                    public void run() { dispatch(json); }
                                });
                            }
                        }, h);
                    } catch (Lichess.Refused r) {
                        if (r.status == 401) {
                            running = false;
                            handler.post(new Runnable() {
                                public void run() {
                                    signOut();
                                    if (listener != null) listener.onLichessSignedOut("Lichess sign-in has expired. Please sign in again.");
                                }
                            });
                            return;
                        }
                    } catch (IOException ignored) {
                        // network trouble: try again shortly
                    }
                    try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
                }
            }
        }.start();
    }

    synchronized void stop() {
        running = false;
        Lichess.Handle h = events;
        if (h != null) h.close();
    }

    private void dispatch(Map<String, Object> e) {
        if (!running) return;
        String type = Json.text(e, "type");
        if (type.equals("gameStart")) {
            Map<String, Object> g = Json.map(e, "game");
            games.put(Json.text(g, "gameId"), g);
        } else if (type.equals("gameFinish")) {
            games.remove(Json.text(Json.map(e, "game"), "gameId"));
        } else if (type.equals("challenge")) {
            Map<String, Object> c = Json.map(e, "challenge");
            if (!Json.text(Json.map(c, "challenger"), "id").equals(id())) incoming.put(Json.text(c, "id"), c);
        } else if (type.equals("challengeCanceled") || type.equals("challengeDeclined")) {
            incoming.remove(Json.text(Json.map(e, "challenge"), "id"));
        }
        if (listener != null) listener.onLichessEvent(e);
    }
}
