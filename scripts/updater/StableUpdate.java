// SPDX-License-Identifier: GPL-3.0-only
package app.youtobepatched.update;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.*;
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
    private static final Object FETCH_LOCK = new Object();
    private static volatile long cachedAt;
    private static volatile String[] cachedUpdate;
    private static volatile boolean cachedKnown;
    private static final String PREF_KEY = "morphe_patches_update_notice";

    public static void check(final Activity activity) {
        try {
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
            // Same preference key as Morphe's update-notice control.
            if (!autoEnabled(activity)) return;
            final SharedPreferences prefs = activity.getSharedPreferences("youtobe_update", 0);
            final long now = System.currentTimeMillis(), last = prefs.getLong("last_check", 0);
            if (now >= last && now - last < DAY) return;
            if (!RUNNING.compareAndSet(false, true)) return;
            prefs.edit().putLong("last_check", now).apply();
            new Thread(new Runnable() {
                @Override public void run() {
                    try {
                        final String[] info = refresh(false);
                        if (info == null) return;
                        activity.runOnUiThread(new Runnable() {
                            @Override public void run() { if (autoEnabled(activity)) show(activity, info); }
                        });
                    } catch (Exception ex) {
                        Log.d("YoutobeUpdate", "Stable check unavailable", ex);
                    } finally { RUNNING.set(false); }
                }
            }, "YoutobeStableCheck").start();
        } catch (Exception ex) { Log.d("YoutobeUpdate", "Startup check unavailable", ex); }
    }

    private static boolean autoEnabled(Context context) {
        return !"OFF".equalsIgnoreCase(context.getSharedPreferences("morphe_prefs", 0)
                .getString(PREF_KEY, "STABLE"));
    }

    private static void setAutoEnabled(Context context, boolean enabled) {
        // Update Morphe's in-memory setting as well as its persisted value.
        try {
            Class<?> shared = Class.forName("app.morphe.extension.shared.settings.SharedSettings");
            Object setting = shared.getField("PATCHES_UPDATE_NOTICE").get(null);
            Object current = setting.getClass().getMethod("get").invoke(setting);
            @SuppressWarnings({"rawtypes", "unchecked"})
            Object value = Enum.valueOf((Class) ((Enum<?>) current).getDeclaringClass(), enabled ? "STABLE" : "OFF");
            setting.getClass().getMethod("save", Object.class).invoke(setting, value);
        } catch (Exception ex) {
            Log.d("YoutobeUpdate", "Could not synchronize Morphe setting", ex);
        }
        // Keep the same key even if upstream changes the settings implementation.
        context.getSharedPreferences("morphe_prefs", 0).edit()
                .putString(PREF_KEY, enabled ? "STABLE" : "OFF").apply();
    }

    private static String[] refresh(boolean manual) throws Exception {
        synchronized (FETCH_LOCK) {
            long now = android.os.SystemClock.elapsedRealtime();
            long maxAge = manual ? 60000L : DAY;
            if (cachedKnown && now - cachedAt < maxAge) return cachedUpdate;
            JSONObject release;
            try { release = fetch(API); } catch (Exception ex) { release = fetch(FALLBACK); }
            String[] result = findUpdate(release);
            cachedUpdate = result;
            cachedAt = android.os.SystemClock.elapsedRealtime();
            cachedKnown = true;
            return result;
        }
    }

    private static final String TOGGLE = "https://youtobe-patched.invalid/auto-update";

    public static String augmentAbout(String html, android.preference.Preference pref) {
        try {
            String marker = "<div class=\"section\"><div class=\"group-label\">";
            int i = html.indexOf(marker);
            if (i < 0) return html;
            boolean on = autoEnabled(pref.getContext());
            String section = "<div class=\"section\"><div class=\"group-label\" style=\"text-align:center\">Builder</div>"
                + "<div class=\"settings-group\"><a class=\"settings-item\" href=\"" + ROOT + "\">"
                + "<span class=\"item-icon\"><svg viewBox=\"0 0 24 24\"><path d=\"M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a1 1 0 0 0 0-1.41l-2.34-2.34a1 1 0 0 0-1.41 0l-1.83 1.83 3.75 3.75z\"/></svg></span>"
                + "<span class=\"item-text\"><span class=\"item-title\">ngocminhvn/Youtobe-Patched</span></span><span>&#8250;</span></a>"
                + "<a id=\"yp-auto\" class=\"settings-item\" role=\"switch\" aria-checked=\"" + on + "\" href=\"" + TOGGLE + "\">"
                + "<span class=\"item-icon\"><svg viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M12 4V1L8 5l4 4V6a6 6 0 1 1-6 6H4a8 8 0 1 0 8-8z\"/></svg></span>"
                + "<span class=\"item-text\"><span class=\"item-title\">Automatically check for updates</span></span>"
                + "<span class=\"item-icon\"><svg viewBox=\"0 0 44 26\" style=\"width:44px;height:26px\">"
                + "<rect id=\"yp-track\" x=\"1\" y=\"1\" width=\"42\" height=\"24\" rx=\"12\" opacity=\"" + (on ? "1" : ".35") + "\"/>"
                + "<circle id=\"yp-thumb\" cx=\"" + (on ? "31" : "13") + "\" cy=\"13\" r=\"9\" fill=\"white\"/>"
                + "</svg></span></a></div></div>";
            return html.substring(0,i) + section + html.substring(i);
        } catch (Exception ex) { Log.d("YoutobeUpdate", "About section unavailable", ex); return html; }
    }

    public static boolean handleAboutLink(android.webkit.WebView view, android.webkit.WebResourceRequest request) {
        if (!TOGGLE.equals(request.getUrl().toString())) return false;
        try {
            Context c = view.getContext();
            boolean on = !autoEnabled(c);
            setAutoEnabled(c, on);
            view.evaluateJavascript("(function(){document.getElementById('yp-auto').setAttribute('aria-checked','"
                + on + "');document.getElementById('yp-track').setAttribute('opacity','"
                + (on ? "1" : ".35") + "');document.getElementById('yp-thumb').setAttribute('cx','"
                + (on ? "31" : "13") + "');})()", null);
        } catch (Exception ex) { Log.d("YoutobeUpdate", "Toggle unavailable", ex); }
        return true;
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
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) throw new IllegalStateException("Not a Stable release");
        String tag = release.optString("tag_name");
        if (!tag.matches("morphe-\\d+(?:\\.\\d+)+")) throw new IllegalStateException("Invalid Stable tag");
        String patch = tag.substring(7);
        Pattern pattern = Pattern.compile("(YouTube|YouTube-Music)-(\\d+(?:\\.\\d+)+)-patch-"
                + Pattern.quote(patch) + "-(\\d{6})\\.apk");
        JSONArray assets = release.getJSONArray("assets");
        int yt = 0, music = 0;
        String[] selected = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String name = asset.optString("name");
            Matcher m = pattern.matcher(name);
            if (!m.matches() || !"uploaded".equals(asset.optString("state")) || asset.optLong("size") <= 0) continue;
            if ("YouTube".equals(m.group(1))) yt++; else music++;
            if (!APP.equals(m.group(1))) continue;
            String version = m.group(2), date = m.group(3), label = asset.optString("label");
            String revision = label.matches("build:\\d+\\.\\d+") ? label.substring(6) : "0.0";
            Matcher metadata = Pattern.compile("<!-- youtobe-build:" + Pattern.quote(name)
                + "=(\\d+\\.\\d+) -->").matcher(release.optString("body"));
            if (metadata.find()) revision = metadata.group(1);
            int p = versionCompare(patch, PATCH), a = versionCompare(version, APP_VERSION);
            // Never offer an app or patch downgrade.
            if (p < 0 || a < 0) continue;
            if (p == 0 && a == 0) {
                int day = dateOrder(date).compareTo(dateOrder(DATE));
                if (day < 0 || (day == 0 && versionCompare(revision, REVISION) <= 0)) continue;
            }
            if (selected != null) throw new IllegalStateException("Ambiguous Stable assets");
            selected = new String[]{version, patch, date, ROOT + "/releases/download/" + tag + "/" + name};
        }
        if (yt != 1 || music != 1) throw new IllegalStateException("Incomplete or ambiguous Stable release");
        return selected;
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
