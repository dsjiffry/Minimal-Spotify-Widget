package com.nowplaying.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Album art saved on disk under its image URL. Spotify usually gives an art address rather than
 * a bitmap, so the widget downloads the picture once and keeps it, even after Spotify is gone.
 */
final class ArtCache {
    private static final int MAX_FILES = 60;
    private static final int TIMEOUT_MS = 10_000;

    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private ArtCache() {}

    /** The saved picture for this URL, or null if it was never downloaded. */
    static Bitmap read(Context ctx, String url) {
        File f = file(ctx, url);
        if (!f.exists()) return null;
        f.setLastModified(System.currentTimeMillis());
        return BitmapFactory.decodeFile(f.getPath());
    }

    /** Downloads the picture in the background; the widget re-renders when it arrives. */
    static void fetch(Context ctx, String url) {
        // Spotify's art address is often a content:// link into its own app, not a web URL.
        if (!(url.startsWith("https://") || url.startsWith("content://")) || !inFlight.add(url)) return;
        Context app = ctx.getApplicationContext();
        IO.execute(() -> {
            try {
                Bitmap b = download(app, url);
                if (b != null) MAIN.post(() -> NowPlayingWidget.Track.artFetched(app, url, b));
            } catch (Exception ignored) {
                // Offline or a bad response: the placeholder stays, and the next update tries again.
            } finally {
                inFlight.remove(url);
            }
        });
    }

    private static Bitmap download(Context app, String url) throws Exception {
        HttpURLConnection c = null;
        try {
            InputStream stream;
            if (url.startsWith("content://")) {
                stream = app.getContentResolver().openInputStream(Uri.parse(url));
                if (stream == null) return null;
            } else {
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(TIMEOUT_MS);
                c.setReadTimeout(TIMEOUT_MS);
                if (c.getResponseCode() != 200) return null;
                stream = c.getInputStream();
            }
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            try (InputStream in = stream) {
                byte[] chunk = new byte[8192];
                int n;
                while ((n = in.read(chunk)) != -1) buf.write(chunk, 0, n);
            }
            Bitmap b = BitmapFactory.decodeByteArray(buf.toByteArray(), 0, buf.size());
            if (b == null) return null;
            b = NowPlayingWidget.Track.shrink(b);
            try (FileOutputStream out = new FileOutputStream(file(app, url))) {
                b.compress(Bitmap.CompressFormat.JPEG, 90, out);
            }
            prune(app);
            return b;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Keeps the most recently used pictures and drops the rest. */
    private static void prune(Context app) {
        File[] files = dir(app).listFiles();
        if (files == null || files.length <= MAX_FILES) return;
        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = MAX_FILES; i < files.length; i++) files[i].delete();
    }

    private static File dir(Context ctx) {
        File d = new File(ctx.getFilesDir(), "art");
        d.mkdirs();
        return d;
    }

    private static File file(Context ctx, String url) {
        return new File(dir(ctx), key(url) + ".jpg");
    }

    private static String key(String url) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) {
            return Integer.toHexString(url.hashCode());
        }
    }
}
