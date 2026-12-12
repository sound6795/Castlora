package com.castlora.app;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Downloads a new Castlora APK and hands it to Android's installer. */
final class Updater {
    interface Progress {
        void onProgress(int percent);
    }

    private Updater() {}

    static File download(Context c, String url, long size, Progress progress, com.castlora.app.online.Lichess.Handle cancel)
            throws IOException {
        File out = new File(c.getCacheDir(), "update.apk");
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "Castlora-app");
        cancel.attach(conn);
        try {
            if (conn.getResponseCode() >= 400) throw new IOException("The download failed (" + conn.getResponseCode() + ").");
            long total = conn.getContentLength() > 0 ? conn.getContentLength() : size;
            InputStream in = conn.getInputStream();
            OutputStream o = new FileOutputStream(out);
            try {
                byte[] buf = new byte[1 << 16];
                long done = 0;
                int n, last = -1;
                while ((n = in.read(buf)) > 0) {
                    o.write(buf, 0, n);
                    done += n;
                    int p = total > 0 ? (int) (100 * done / total) : 0;
                    if (p != last) { last = p; progress.onProgress(p); }
                }
            } finally {
                o.close();
                in.close();
            }
            if (cancel.closed()) throw new IOException("Cancelled.");
            if (total > 0 && out.length() != total) throw new IOException("The download was incomplete. Please try again.");
            return out;
        } finally {
            conn.disconnect();
        }
    }

    /** Starts installing; Android then asks the user to confirm. */
    static void install(Context c, File apk) throws IOException {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setSize(apk.length());
        int id = pi.createSession(params);
        PackageInstaller.Session s = pi.openSession(id);
        try {
            OutputStream o = s.openWrite("castlora", 0, apk.length());
            InputStream in = new FileInputStream(apk);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            in.close();
            s.fsync(o);
            o.close();
            Intent result = new Intent(c, Done.class);
            // FLAG_MUTABLE (Android 12): the installer adds its result to this intent.
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0);
            PendingIntent pending = PendingIntent.getBroadcast(c, id, result, flags);
            s.commit(pending.getIntentSender());
        } catch (IOException | RuntimeException e) {
            s.abandon();
            throw e;
        } finally {
            s.close();
        }
    }

    /** Receives the installer's answer: shows Android's confirmation, or reports a failure. */
    public static final class Done extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(confirm);
                }
            } else if (status != PackageInstaller.STATUS_SUCCESS) {
                String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                CrashLog.note(c, "The update did not install: " + (msg == null ? "status " + status : msg), null);
                android.widget.Toast.makeText(c, "The update did not install. "
                        + (status == PackageInstaller.STATUS_FAILURE_ABORTED ? "It was cancelled." : "Please try again."),
                        android.widget.Toast.LENGTH_LONG).show();
            }
        }
    }
}
