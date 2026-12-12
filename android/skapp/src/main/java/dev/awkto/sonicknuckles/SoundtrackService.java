// SPDX-License-Identifier: MIT
package dev.awkto.sonicknuckles;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Downloads Sonic 3 A.I.R.'s remastered soundtrack (#37) as a foreground service with a progress notification.
 *
 * Sources: upstream (sonic3air.org, as A.I.R.'s own download) plus the mirrors of the build (BuildConfig.SOUNDTRACK_MIRRORS,
 * injected at build time; their addresses are never shown or logged: the log says "mirror 1/2"). Before downloading, every
 * source is probed in parallel with a 512 KB range request (3 s); the ones that report the expected total size are tried
 * fastest first. A failure or a stall (no data for 15 s) moves to the next source, which goes on where the file stopped
 * (HTTP range). The finished file must have the mirrors' SHA-256; a file that came from upstream alone may also just have
 * the expected size (upstream may update its file). Anything else is deleted and the next round starts over (3 rounds).
 * The file is written as data/audioremaster.bin.part and renamed to data/audioremaster.bin (where A.I.R. loads it) once
 * verified. State for the menu: the static fields below (same process).
 */
public class SoundtrackService extends Service {
    static final long SIZE = 131677405L;
    static final String SHA256 = "5763d6c997a8cae1eb85459f4312e4fb6f819095fd82fa8b9337fedb0648be3f";
    private static final String TAG = "sonic123";
    private static final String CHANNEL = "soundtrack";
    private static final int NOTE_ID = 37, NOTE_DONE = 38;
    private static final int PROBE_BYTES = 512 * 1024, PROBE_MS = 3000, STALL_MS = 15000, ROUNDS = 3;

    static volatile boolean running, cancel;
    static volatile long bytes, total = SIZE;
    static volatile int result; // 0 none / running, 1 done, 2 failed

    private Thread worker;

    private static final class Source {
        final String url, name;
        double rate; // bytes per second in the probe

        Source(String url, String name) {
            this.url = url;
            this.name = name;
        }
    }

    static List<Source> sources() {
        List<Source> l = new ArrayList<>();
        l.add(new Source(Soundtrack.URL, "upstream"));
        String[] m = BuildConfig.SOUNDTRACK_MIRRORS.trim().isEmpty() ? new String[0] : BuildConfig.SOUNDTRACK_MIRRORS.trim().split("\\s+");
        for (int i = 0; i < m.length; i++) l.add(new Source(m[i], "mirror " + (i + 1) + "/" + m.length));
        return l;
    }

    static void start(Context c) {
        if (running) return;
        cancel = false;
        result = 0;
        Intent i = new Intent(c, SoundtrackService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(NOTE_DONE); // an old "ready" / "failed"
        startAsForeground(note("Starting…", 0, true));
        if (worker == null || !worker.isAlive()) {
            running = true;
            cancel = false;
            result = 0;
            worker = new Thread(this::work, "soundtrack");
            worker.start();
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        cancel = true;
        super.onDestroy();
    }

    private void startAsForeground(Notification n) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(NOTE_ID, n);
    }

    // ---------------------------------------------------------------- the work (worker thread)
    private void work() {
        File part = new File(getExternalFilesDir(null), "data/audioremaster.bin.part");
        File done = Soundtrack.file(this);
        part.getParentFile().mkdirs();
        boolean ok = false;
        // where the part file's bytes came from (a part file left from before: unknown, so the SHA-256 must match)
        boolean[] usedMirror = { part.length() > 0 }, usedUpstream = { false };
        try {
            for (int round = 0; round < ROUNDS && !ok && !cancel; round++) {
                List<Source> order = probe();
                if (order.isEmpty()) {
                    Log.i(TAG, "soundtrack: no source answered (round " + (round + 1) + ")");
                    sleep(5000);
                    continue;
                }
                boolean complete = false;
                for (Source s : order) {
                    if (cancel) break;
                    if (fetch(s, part)) {
                        if (s.name.equals("upstream")) usedUpstream[0] = true;
                        else usedMirror[0] = true;
                        complete = true;
                        break;
                    }
                    // what it delivered before failing stays (the next source resumes)
                    if (part.length() > 0) {
                        if (s.name.equals("upstream")) usedUpstream[0] = true;
                        else usedMirror[0] = true;
                    }
                }
                if (!complete || cancel) continue;
                String sha = sha256(part);
                boolean shaOk = SHA256.equals(sha);
                boolean upstreamOnly = usedUpstream[0] && !usedMirror[0];
                if (shaOk || (upstreamOnly && part.length() == SIZE)) {
                    done.delete();
                    ok = part.renameTo(done);
                    Log.i(TAG, "soundtrack: verified (" + (shaOk ? "sha-256" : "size, upstream") + "), " + (ok ? "in place" : "rename failed"));
                } else {
                    Log.i(TAG, "soundtrack: verification failed, starting over");
                    part.delete();
                    usedMirror[0] = usedUpstream[0] = false;
                }
            }
        } catch (Exception e) {
            Log.i(TAG, "soundtrack: " + e.getClass().getSimpleName());
        }
        if (cancel) part.delete();
        result = ok ? 1 : cancel ? 0 : 2;
        running = false;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        if (ok) nm.notify(NOTE_DONE, note("Soundtrack ready – plays from the next start", 100, false));
        else if (!cancel) nm.notify(NOTE_DONE, note("Download failed – try again in Extras", 0, false));
        stopSelf();
    }

    /** every source at once: 512 KB, 3 s; the ones with the expected total size, fastest first */
    private List<Source> probe() throws InterruptedException {
        List<Source> all = sources();
        ExecutorService ex = Executors.newFixedThreadPool(all.size());
        List<Future<Double>> fs = new ArrayList<>();
        for (Source s : all) fs.add(ex.submit(() -> probeOne(s)));
        ex.shutdown();
        ex.awaitTermination(PROBE_MS + 2000, TimeUnit.MILLISECONDS);
        List<Source> ok = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            double r = 0;
            try {
                r = fs.get(i).isDone() ? fs.get(i).get() : 0;
            } catch (Exception ignored) {
            }
            Source s = all.get(i);
            s.rate = r;
            Log.i(TAG, "soundtrack: probe " + s.name + ": " + (r > 0 ? Math.round(r / 1024) + " KB/s" : "no"));
            if (r > 0) ok.add(s);
        }
        ok.sort((a, b) -> Double.compare(b.rate, a.rate));
        if (!ok.isEmpty()) Log.i(TAG, "soundtrack: using " + ok.get(0).name + " first");
        return ok;
    }

    private static double probeOne(Source s) {
        HttpURLConnection c = null;
        long t0 = SystemClock.elapsedRealtime();
        try {
            c = (HttpURLConnection) new URL(s.url).openConnection();
            c.setConnectTimeout(PROBE_MS);
            c.setReadTimeout(PROBE_MS);
            c.setRequestProperty("Range", "bytes=0-" + (PROBE_BYTES - 1));
            int code = c.getResponseCode();
            long size = code == 206 ? totalOf(c.getHeaderField("Content-Range")) : code == 200 ? c.getContentLengthLong() : -1;
            if (size != SIZE) return 0;
            byte[] buf = new byte[32768];
            long n = 0;
            try (InputStream in = c.getInputStream()) {
                int r;
                while (n < PROBE_BYTES && (r = in.read(buf)) > 0) {
                    n += r;
                    if (SystemClock.elapsedRealtime() - t0 > PROBE_MS) break;
                }
            }
            long ms = Math.max(1, SystemClock.elapsedRealtime() - t0);
            return n * 1000.0 / ms;
        } catch (Exception e) {
            return 0;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static long totalOf(String contentRange) {
        if (contentRange == null) return -1;
        int slash = contentRange.lastIndexOf('/');
        try {
            return slash >= 0 ? Long.parseLong(contentRange.substring(slash + 1).trim()) : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** the rest of the file from one source, resuming at the part file's length; true when complete */
    private boolean fetch(Source s, File part) {
        long have = part.length();
        if (have > SIZE) {
            part.delete();
            have = 0;
        }
        if (have == SIZE) return true;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(s.url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(STALL_MS);
            if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");
            int code = c.getResponseCode();
            if (code == 200) {
                if (c.getContentLengthLong() != SIZE) throw new java.io.IOException("size");
                have = 0; // no range: from the start
            } else if (code == 206) {
                String cr = c.getHeaderField("Content-Range");
                if (totalOf(cr) != SIZE || cr == null || !cr.contains(" " + have + "-")) throw new java.io.IOException("range");
            } else {
                throw new java.io.IOException("http " + code);
            }
            Log.i(TAG, "soundtrack: downloading from " + s.name + " at " + have);
            try (InputStream in = c.getInputStream(); RandomAccessFile out = new RandomAccessFile(part, "rw")) {
                out.setLength(have);
                out.seek(have);
                byte[] buf = new byte[65536];
                int r;
                long lastNote = 0;
                bytes = have;
                while (!cancel && (r = in.read(buf)) > 0) {
                    out.write(buf, 0, r);
                    have += r;
                    bytes = have;
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastNote > 1000) {
                        lastNote = now;
                        int pct = (int) (have * 100 / SIZE);
                        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTE_ID,
                                note("Downloading " + pct + "% (" + (have + 500000) / 1000000 + " of " + (SIZE + 500000) / 1000000 + " MB)", pct, true));
                    }
                }
            }
            if (have == SIZE) return true;
            Log.i(TAG, "soundtrack: " + s.name + " ended early at " + have);
        } catch (Exception e) {
            Log.i(TAG, "soundtrack: " + s.name + " failed at " + part.length() + " (" + e.getClass().getSimpleName() + ")");
        } finally {
            if (c != null) c.disconnect();
        }
        return false;
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[1 << 16];
            int r;
            while ((r = in.read(buf)) > 0) md.update(buf, 0, r);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private Notification note(String text, int pct, boolean ongoing) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Soundtrack download", NotificationManager.IMPORTANCE_LOW));
        Intent open = new Intent(this, MainActivity.class).putExtra("openTab", "extras");
        PendingIntent pi = PendingIntent.getActivity(this, 37, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Sonic 3 & Knuckles remastered soundtrack").setContentText(text)
                .setContentIntent(pi).setOnlyAlertOnce(true).setOngoing(ongoing).setAutoCancel(!ongoing);
        if (ongoing) b.setProgress(100, pct, pct == 0);
        else b.setSmallIcon(android.R.drawable.stat_sys_download_done);
        return b.build();
    }
}
