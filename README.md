# Castlora

**Accessibility first, conquer next!**

Castlora is a free Android chess app for blind and low vision players. Every square is read by TalkBack, and every move can be played by voice.

- Download page: https://sound6795.github.io/Castlora/
- Latest app: https://github.com/sound6795/Castlora/releases/latest/download/Castlora.apk

Castlora uses the Stockfish 19 chess engine (GNU GPL version 3), so Castlora is GPL version 3 too (see COPYING and LICENSES.md).

## Releasing a new version
1. Raise the version in `build.sh`, `app/build.gradle` and `MainActivity.VERSION`.
2. Add `release-notes/vX.Y.Z.md`.
3. On GitHub, publish a release with the tag `vX.Y.Z` and the notes. The Release workflow then builds and signs
   `Castlora.apk` from that tag and attaches it, with the source code, to the release (about 5 minutes).
   Installed apps then offer the update.

---

## Developer notes

A chess app for blind and low vision players, for Android 8.0 and later.
Installs over 1.0.1 and 1.0.2 and keeps saved games, puzzle progress and settings.

## Name and icon
App name: **Castlora**. Icon: a gold castle tower on deep navy (high contrast), with an adaptive icon and a
one-colour version for themed icons (tools/make_icon.py). The internal package name stays com.castlora.app,
so updates install over earlier Voice Chess versions and keep all progress.

## Install
Copy Castlora-1.2.0.apk to the phone and open it. On first launch the app unpacks the
Stockfish network (about 100 MB) in the background; the first computer move may take a few seconds.

## Tabs
- **Play**: Play with bots (8 bots), Play with AI (levels 1 to 8), Play online (Lichess),
  Play with friends (two players on one phone, or a friend on another phone through Lichess).
  Resume appears below when a game is unfinished.

## Lichess (online and friends on other phones)
- Sign in from Play online. The Lichess website opens in the browser; after allowing access it returns to
  the app. If that does not return, use "Sign in with a personal token instead".
- Play a random opponent: rapid 10 or 15+10, classical 30, or correspondence 3 days (Board API limits).
- Play with friends: challenge by Lichess name (blitz 5+3, blitz 10, rapid 15+10, rapid 30, correspondence
  1 or 3 days; colour; rated or casual). Incoming challenges pop up while the app is open.
- On the board: moves are sent to Lichess, opponent moves are spoken with sounds, Clock button and the voice
  command "time" read both clocks, warnings at 1 minute, 30 and 10 seconds. Actions: offer, accept or decline
  draws and takebacks, abort, resign, claim victory. Opponent chat is read aloud.
- Lichess rules forbid engine help, so Hint is off in Lichess games. Back asks before leaving a clock game.
- **Puzzle**: puzzles near your rating, or by topic: mate in 1, 2, 3, 4, middlegame tactics, endgame.
- **Analyse**: finished games. Opening a game runs a Stockfish review first; Next and Previous then say
  each move with its tag: Book move (with the opening name), Best move, Excellent, Good, Inaccuracy,
  Mistake or Blunder, and the best move after an error.
- **Menu**: Profile (name, player type, stats, puzzle rating), Settings, voice help.

## Settings
- App and board themes: app theme (dark, light, high contrast, system), 5 board themes including high contrast and low vision yellow and blue, piece size,
  thick outlines, move dot size, coordinates, last move highlight, flip.
- Tap and moves: wooden sounds, vibration, say where a selected piece can move.
- Voice moves: letter words (any, Indian words, NATO, letters only), confirm voice moves, offline.
- Accessibility and speech: app voice or screen reader, app voice speed and pitch, links to
  text to speech and TalkBack settings.
- Engine and analysis: review depth (fast, normal, deep).

## Voice
knight f3 | knight fox 3 | bishop chennai 4 | e takes d5 | takes en passant | castle short | a8 queen
yes | no | repeat | undo | previous | next | hint | resign | where is my queen | what is on e4

Letter words: Apple, Bombay, Chennai, Delhi, Elephant, Fox, Gold, Hotel (or Alpha ... Hotel).

## Engine
Stockfish 19 for arm64, 32-bit ARM and x86_64, running as a separate program. Bots and AI levels 1 and 2
use a small built-in engine, because Stockfish cannot play weakly enough for new players. If Stockfish
cannot start on a phone, the built-in engine is used everywhere and Menu says so.

## Licence
Ships Stockfish (GPL version 3), so the whole app is GPL version 3. See LICENSES.md.

## Build
1. `tools/build_stockfish.sh` (Stockfish binaries into engine-bin/, network into assets).
2. `./build.sh` (needs openjdk, android-sdk-platform-23, aapt, dalvik-exchange, apksigner, zipalign).
Data files: `tools/make_book.py`, `tools/make_puzzles.py`, `tools/make_sounds.py`.

Tests: compile `app/src/main/java/com/castlora/app/chess/*.java` with `tests/*.java`, then run
`CoreTest`, `LegalCheck <file>` and `EngineTest <stockfish> <network> <book.tsv> <puzzles.tsv>`.

## Test checklist with TalkBack
1. Bottom tabs are read as "tab, 1 of 4" and the selected one as selected.
2. Selecting a piece says only "White knight on f3 selected"; squares with dots say "can move here".
3. En passant: double tap the pawn, then either the dotted square or the pawn being taken.
4. "Knight fox 3" and "bishop chennai 4" are understood.
5. A reviewed game says the tag after each move with Next.
6. The screen stays on during games, puzzles and analysis.
