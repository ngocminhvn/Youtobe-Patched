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

    public static void openAbout(Context context, Handler handler, Runnable pending, ProgressDialog progress) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (handler != null && pending != null) handler.removeCallbacks(pending);
            if (progress != null && progress.isShowing()) progress.dismiss();
            Activity activity = activityOf(context);
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
            showAbout(context, activity);
        });
    }

    private static Activity activityOf(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            Context base = ((ContextWrapper) context).getBaseContext();
            if (base == context) break;
            context = base;
        }
        return null;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static TextView label(Context context, LinearLayout parent, String text, int sp, boolean centered) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(sp);
        view.setPadding(0, dp(context, 6), 0, dp(context, 6));
        if (centered) view.setGravity(Gravity.CENTER);
        parent.addView(view);
        return view;
    }

    private static Button button(Context context, LinearLayout parent, String text, Runnable action) {
        Button button = new Button(context);
        button.setText(text);
        button.setAllCaps(false);
        button.setOnClickListener(v -> action.run());
        parent.addView(button);
        return button;
    }

    private static void openLink(Context context, String url) {
        try { context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception ex) { Toast.makeText(context, "Cannot open link", Toast.LENGTH_SHORT).show(); }
    }

    private static void showAbout(Context context, Activity activity) {
        ScrollView scroll = new ScrollView(context);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(context, 24), dp(context, 20), dp(context, 24), dp(context, 16));
        scroll.addView(content);
        ImageView logo = new ImageView(context);
        logo.setImageDrawable(context.getApplicationInfo().loadIcon(context.getPackageManager()));
        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(dp(context, 76), dp(context, 76));
        logoParams.gravity = Gravity.CENTER;
        content.addView(logo, logoParams);
        label(context, content, "Youtobe Patched", 24, true);
        label(context, content, "Powered by Morphe", 14, true);
        label(context, content, APP.replace('-', ' ') + "  " + APP_VERSION, 17, false);
        label(context, content, "Patch version  " + PATCH, 16, false);
        label(context, content, "Build date  " + DATE.substring(0, 2) + "/" + DATE.substring(2, 4) + "/20" + DATE.substring(4), 16, false);
        TextView status = label(context, content, "Check for Stable updates", 16, true);
        Button download = new Button(context);
        download.setText("Download update");
        download.setAllCaps(false);
        download.setVisibility(android.view.View.GONE);
        content.addView(download);
        Switch auto = new Switch(context);
        auto.setText("Automatically check for updates");
        auto.setChecked(autoEnabled(context));
        auto.setPadding(0, dp(context, 12), 0, dp(context, 12));
        auto.setOnCheckedChangeListener((v, checked) -> setAutoEnabled(context, checked));
        content.addView(auto);
        label(context, content, "When opening the app (at most once per day)", 13, false);
        label(context, content, "Links", 19, true);
        button(context, content, "GitHub", () -> openLink(context, ROOT));
        button(context, content, "Latest Stable release", () -> openLink(context, ROOT + "/releases/latest"));
        button(context, content, "Morphe — upstream project", () -> openLink(context, "https://github.com/MorpheApp/morphe-patches"));
        button(context, content, "License and notices", () -> openLink(context, ROOT + "/blob/main/NOTICE"));
        AlertDialog dialog = new AlertDialog.Builder(context).setView(scroll).setPositiveButton("Close", null).create();
        Button check = new Button(context);
        check.setText("Check for updates");
        check.setAllCaps(false);
        content.addView(check, content.indexOfChild(download));
        java.util.function.Consumer<String[]> render = info -> {
            if (!dialog.isShowing()) return;
            status.setText(info == null ? "No newer compatible Stable release" :
                    "Update available: " + info[0] + " / " + info[1]);
            download.setVisibility(info == null ? android.view.View.GONE : android.view.View.VISIBLE);
            if (info != null) download.setOnClickListener(v -> openLink(context, info[3]));
        };
        check.setOnClickListener(v -> {
            check.setEnabled(false);
            download.setVisibility(android.view.View.GONE);
            status.setText("Checking…");
            new Thread(() -> {
                try {
                    String[] info = refresh(true);
                    activity.runOnUiThread(() -> { if (dialog.isShowing()) { render.accept(info); check.setEnabled(true); } });
                } catch (Exception ex) {
                    activity.runOnUiThread(() -> {
                        if (dialog.isShowing()) {
                            status.setText("Unable to check for updates");
                            check.setEnabled(true);
                        }
                    });
                }
            }, "YoutobeManualCheck").start();
        });
        dialog.show();
        if (cachedKnown && android.os.SystemClock.elapsedRealtime() - cachedAt < DAY) {
            render.accept(cachedUpdate);
        } else if (auto.isChecked()) {
            check.performClick();
        }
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
