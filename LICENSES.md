# Licences

Voice Chess includes **Stockfish 19** (https://stockfishchess.org), which is free software under the
GNU General Public License version 3. Because the app ships Stockfish, the app as a whole must also be
distributed under GPL version 3, with its complete source code. Keep this source available to anyone
you give the app to.

- Stockfish source: https://github.com/official-stockfish/Stockfish, tag sf_19.
  Built unmodified except that `-latomic` is removed from the Makefile (see tools/build_stockfish.sh).
- Stockfish network nn-1a298aa575a0.nnue: from https://github.com/official-stockfish/networks.
- Opening names (assets/book.tsv): Lichess chess-openings, https://github.com/lichess-org/chess-openings, CC0.
- Puzzles (assets/puzzles.tsv): generated for this app by tools/make_puzzles.py using Stockfish.
- Sounds: generated for this app by tools/make_sounds.py.
