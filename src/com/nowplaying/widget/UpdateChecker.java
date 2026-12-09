package com.nowplaying.widget;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Checks the newest GitHub release. If it is newer than this build, reports its version and the
 * APK's download link. Nothing installs by itself: the link opens in the browser, and Android
 * asks the user before installing.
 */
final class UpdateChecker {
    private static final String LATEST =
            "https://api.github.com/repos/dsjiffry/Minimal-Spotify-Widget/releases/latest";
    private static final String APK_NAME = "NowPlayingWidget.apk";
    private static final int TIMEOUT_MS = 10_000;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    interface Found {
        void onUpdate(String version, String apkUrl);
    }

    private UpdateChecker() {}

    static void check(Context ctx, Found found) {
        String current = installedVersion(ctx);
        if (current == null) return;
        new Thread(() -> {
            try {
                String[] release = latest();
                if (release != null && isNewer(release[0], current)) {
                    MAIN.post(() -> found.onUpdate(release[0], release[1]));
                }
            } catch (Exception ignored) {
                // Offline or GitHub unavailable: no banner this time.
            }
        }, "update-check").start();
    }

    private static String installedVersion(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** {version, apkUrl} for the newest release, or null if it has no APK attached. */
    private static String[] latest() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(LATEST).openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "NowPlayingWidget");
        try {
            if (c.getResponseCode() != 200) return null;
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] chunk = new byte[8192];
                int n;
                while ((n = in.read(chunk)) != -1) buf.write(chunk, 0, n);
            }
            JSONObject release = new JSONObject(new String(buf.toByteArray(), StandardCharsets.UTF_8));
            String tag = release.getString("tag_name");
            String version = tag.startsWith("v") ? tag.substring(1) : tag;
            JSONArray assets = release.getJSONArray("assets");
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                if (APK_NAME.equals(a.getString("name"))) {
                    return new String[] {version, a.getString("browser_download_url")};
                }
            }
            return null;
        } finally {
            c.disconnect();
        }
    }

    /** True if version [remote] is higher than [local], comparing dot-separated numbers. */
    static boolean isNewer(String remote, String local) {
        int[] a = numbers(remote);
        int[] b = numbers(local);
        if (a == null || b == null) return false;
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private static int[] numbers(String version) {
        String[] parts = version.split("\\.");
        int[] out = new int[parts.length];
        try {
            for (int i = 0; i < parts.length; i++) out[i] = Integer.parseInt(parts[i].trim());
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }
}
