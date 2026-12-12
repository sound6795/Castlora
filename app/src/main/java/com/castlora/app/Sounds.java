package com.castlora.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

/** Move, capture, castle, check, game end and error sounds. */
final class Sounds {
    static final int MOVE = 0, CAPTURE = 1, CASTLE = 2, CHECK = 3, END = 4, ERROR = 5;
    private final SoundPool pool;
    private final int[] ids = new int[6];
    private final Store store;

    Sounds(Context context, Store store) {
        this.store = store;
        pool = new SoundPool.Builder().setMaxStreams(3).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        int[] raw = {R.raw.snd_move, R.raw.snd_capture, R.raw.snd_castle, R.raw.snd_check, R.raw.snd_end, R.raw.snd_error};
        for (int i = 0; i < raw.length; i++) ids[i] = pool.load(context, raw[i], 1);
    }

    void play(int which) {
        if (store.flag("sounds", true)) pool.play(ids[which], 1f, 1f, 1, 0, 1f);
    }

    void release() { pool.release(); }
}
