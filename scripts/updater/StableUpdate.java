// SPDX-License-Identifier: GPL-3.0-only
package app.youtobepatched.update;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.atomic.AtomicBoolean;

/** Local replacement for the upstream startup update notice. */
public final class StableUpdate {
    private static final String ROOT = "https://github.com/ngocminhvn/Youtobe-Patched";
    private static final String API = "https://api.github.com/repos/ngocminhvn/Youtobe-Patched/releases/latest";
    private static final String FALLBACK = "https://api.github.com/repos/ngocminhvn/youtobe-corepatch/releases/latest";
    private static final String APP = "@@APP@@";
    private static final String APP_VERSION = "@@VERSION@@";
    private static final String PATCH = "@@PATCH@@";
    private static final String DATE = "@@DATE@@";
    private static final String REVISION = "@@REVISION@@";
    private static final long DAY = 86400000L;
    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    public static void check(final Activity activity) {
        try {
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
            // Same preference key as Morphe's update-notice control.
            String setting = activity.getSharedPreferences("morphe_prefs", 0)
                    .getString("morphe_patches_update_notice", "STABLE");
            if ("OFF".equalsIgnoreCase(setting)) return;
            final SharedPreferences prefs = activity.getSharedPreferences("youtobe_update", 0);
            final long now = System.currentTimeMillis(), last = prefs.getLong("last_check", 0);
            if (now >= last && now - last < DAY) return;
            if (!RUNNING.compareAndSet(false, true)) return;
            prefs.edit().putLong("last_check", now).apply();
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        JSONObject release;
                        try { release = fetch(API); } catch (Exception ex) { release = fetch(FALLBACK); }
                        final String[] info = findUpdate(release);
                        if (info == null) return;
                        activity.runOnUiThread(new Runnable() {
                            @Override public void run() { show(activity, info); }
                        });
                    } catch (Exception ex) {
                        Log.d("YoutobeUpdate", "Stable check unavailable", ex);
                    } finally { RUNNING.set(false); }
                }
            }, "YoutobeStableCheck").start();
        } catch (Exception ex) { Log.d("YoutobeUpdate", "Startup check unavailable", ex); }
    }

    private static JSONObject fetch(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(5000);
            c.setReadTimeout(7000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("User-Agent", "Youtobe-Patched");
            if (c.getResponseCode() != 200) throw new IllegalStateException("Release API unavailable");
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192]; int n;
                while ((n = in.read(buffer)) != -1) {
                    if (out.size() + n > 1048576) throw new IllegalStateException("Oversized release");
                    out.write(buffer, 0, n);
                }
                return new JSONObject(out.toString("UTF-8"));
            }
        } finally { c.disconnect(); }
    }

    private static int versionCompare(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            long v = i < x.length ? Long.parseLong(x[i]) : 0;
            long w = i < y.length ? Long.parseLong(y[i]) : 0;
            if (v != w) return Long.compare(v, w);
        }
        return 0;
    }
    private static String dateOrder(String date) {
        return date.substring(4, 6) + date.substring(2, 4) + date.substring(0, 2);
    }

    static String[] findUpdate(JSONObject release) throws Exception {
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null;
        String tag = release.optString("tag_name");
        if (!tag.matches("morphe-\\d+(?:\\.\\d+)+")) return null;
        String patch = tag.substring(7);
        Pattern pattern = Pattern.compile("(YouTube|YouTube-Music)-(\\d+(?:\\.\\d+)+)-patch-"
                + Pattern.quote(patch) + "-(\\d{6})\\.apk");
        JSONArray assets = release.getJSONArray("assets");
        boolean yt = false, music = false;
        String[] selected = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String name = asset.optString("name");
            Matcher m = pattern.matcher(name);
            if (!m.matches() || !"uploaded".equals(asset.optString("state")) || asset.optLong("size") <= 0) continue;
            if ("YouTube".equals(m.group(1))) yt = true; else music = true;
            if (!APP.equals(m.group(1))) continue;
            String version = m.group(2), date = m.group(3), label = asset.optString("label");
            String revision = label.matches("build:\\d+\\.\\d+") ? label.substring(6) : "0.0";
            int p = versionCompare(patch, PATCH), a = versionCompare(version, APP_VERSION);
            // Never offer an app or patch downgrade.
            if (p < 0 || a < 0) continue;
            if (p == 0 && a == 0) {
                int day = dateOrder(date).compareTo(dateOrder(DATE));
                if (day < 0 || (day == 0 && versionCompare(revision, REVISION) <= 0)) continue;
            }
            if (selected != null) return null; // ambiguous asset list: fail closed
            selected = new String[]{version, patch, date, ROOT + "/releases/download/" + tag + "/" + name};
        }
        return yt && music ? selected : null;
    }

    private static void show(final Activity activity, final String[] info) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        try {
            boolean vi = "vi".equals(java.util.Locale.getDefault().getLanguage());
            String text = (vi ? "Hiện tại: " : "Installed: ") + APP_VERSION + " / " + PATCH
                    + "\n" + (vi ? "Bản mới: " : "Available: ") + info[0] + " / " + info[1]
                    + "\n\n" + (vi ? "Tải APK Stable từ GitHub rồi cài đè." : "Download the Stable APK from GitHub and install it over this version.");
            new AlertDialog.Builder(activity)
                    .setTitle(vi ? "Có bản cập nhật Youtobe Patched" : "Youtobe Patched update")
                    .setMessage(text)
                    .setNegativeButton(vi ? "Để sau" : "Later", null)
                    .setPositiveButton(vi ? "Cập nhật" : "Update", (dialog, which) -> {
                        try { activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(info[3]))); }
                        catch (Exception ex) { Log.d("YoutobeUpdate", "Cannot open download", ex); }
                    }).show();
        } catch (Exception ex) { Log.d("YoutobeUpdate", "Cannot show notice", ex); }
    }
}
