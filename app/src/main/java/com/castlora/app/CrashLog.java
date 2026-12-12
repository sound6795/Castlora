package com.castlora.app;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

/** Saves the reason for an unexpected close, so it can be shown and shared on the next launch. */
final class CrashLog {
    private CrashLog() {}

    private static File file(Context c) { return new File(c.getFilesDir(), "crash.txt"); }

    static void install(final Context context) {
        final Context app = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                note(app, "Crash in thread " + t.getName(), e);
                if (previous != null) previous.uncaughtException(t, e);
            }
        });
    }

    /** Adds a problem to the report. e may be null. */
    static void note(Context c, String what, Throwable e) {
        try {
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            pw.println(what);
            if (e != null) e.printStackTrace(pw);
            pw.flush();
            FileOutputStream out = new FileOutputStream(file(c), true);
            out.write(sw.toString().getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {
            // Nothing more can be done.
        }
    }

    /** The saved report with phone details, or null. Clears it. */
    static String takeReport(Context c) {
        File f = file(c);
        if (!f.exists()) return null;
        try {
            byte[] b = new byte[(int) Math.min(f.length(), 60000)];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(b);
            in.close();
            f.delete();
            return "Castlora " + MainActivity.VERSION + ", Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT
                    + "), " + Build.MANUFACTURER + " " + Build.MODEL + ", processor " + Build.SUPPORTED_ABIS[0] + "\n\n"
                    + new String(b, 0, Math.max(0, n), "UTF-8");
        } catch (Throwable e) {
            f.delete();
            return null;
        }
    }
}
