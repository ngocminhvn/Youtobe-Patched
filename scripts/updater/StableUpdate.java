// SPDX-License-Identifier: GPL-3.0-only
package app.youtobepatched.update;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import android.content.Intent;
import android.app.Application;
import android.os.Bundle;
import android.provider.MediaStore;
import android.content.ContentValues;
import java.io.OutputStream;
import java.security.MessageDigest;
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
    private static final String APP = "@@APP@@";
    private static final String APP_VERSION = "@@VERSION@@";
    private static final String PATCH = "@@PATCH@@";
    private static final String DATE = "@@DATE@@";
    private static final String REVISION = "@@REVISION@@";
    private static final AtomicBoolean RUNNING = new AtomicBoolean();
    private static final AtomicBoolean DOWNLOADING = new AtomicBoolean();
    // null = unknown, empty = checked and current, otherwise a newer APK.
    private static final String[] CURRENT = new String[0];
    private static volatile String[] cachedUpdate;
    private static final String PREF_KEY = "morphe_patches_update_notice";

    private static final AtomicBoolean MANUAL = new AtomicBoolean();
    private static final String DOWNLOAD = "https://youtobe-patched.invalid/download";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean registered;
    private static Activity foreground;
    private static AlertDialog notice;

    private static boolean vi() { return "vi".equals(java.util.Locale.getDefault().getLanguage()); }

    // Morphe calls this at entry to main Activity.onCreate, before onStart.
    public static void check(Activity activity) {
        if (activity == null || registered || activity.getApplication() == null) return;
        activity.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            int started;
            boolean entering, rotating;
            public void onActivityCreated(Activity a, Bundle b) {}
            public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            public void onActivityDestroyed(Activity a) {
                if (notice != null && notice.getOwnerActivity() == a) notice.dismiss();
            }
            public void onActivityStarted(Activity a) {
                if (started++ == 0) entering = !rotating;
                rotating = false;
            }
            public void onActivityResumed(Activity a) {
                foreground = a;
                if (entering) {
                    entering = false;
                    checkLatest(a);
                }
            }
            public void onActivityPaused(Activity a) { if (foreground == a) foreground = null; }
            public void onActivityStopped(Activity a) {
                started = Math.max(0, started - 1);
                rotating = started == 0 && a.isChangingConfigurations();
            }
        });
        registered = true;
    }


    private static void checkLatest(Activity activity) {
        if (!autoEnabled(activity)) { cachedUpdate = null; return; }
        if (!RUNNING.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                String[] info = refresh();
                if (info != null) MAIN.post(() -> {
                    Activity a = foreground;
                    if (a != null && autoEnabled(a) && !DOWNLOADING.get() && notice == null) show(a, info);
                });
            } catch (Exception ex) { Log.d("YoutobeUpdate", "Stable check unavailable", ex); }
            finally { RUNNING.set(false); }
        }, "YoutobeStableCheck").start();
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

    private static synchronized String[] refresh() throws Exception {
        cachedUpdate = null;
        String[] update = findUpdate(fetch(API));
        cachedUpdate = update == null ? CURRENT : update;
        return update;
    }

    private static synchronized void checkAboutIfUnknown() {
        if (cachedUpdate != null) return;
        try { refresh(); }
        catch (Exception ex) { Log.d("YoutobeUpdate", "About check unavailable", ex); }
    }

    private static String[] aboutState() {
        if (cachedUpdate == null) {
            if (Looper.myLooper() != Looper.getMainLooper()) checkAboutIfUnknown();
            else if (!RUNNING.get()) new Thread(StableUpdate::checkAboutIfUnknown, "YoutobeAboutCheck").start();
        }
        return cachedUpdate;
    }

    private static final String TOGGLE = "https://youtobe-patched.invalid/auto-update";

    public static String augmentAbout(String html, android.preference.Preference pref) {
        try {
            String marker = "<div class=\"section\"><div class=\"group-label\">";
            int i = html.indexOf(marker);
            if (i < 0) return html;
            // Replace only the Morphe status row. Rebuilds can share the same patch version.
            int cardEnd = html.lastIndexOf("</div></div>", i);
            int status = html.indexOf("<div class=\"version-status");
            if (cardEnd >= 0 && (status < 0 || status < cardEnd)) {
                String[] latest = aboutState();
                String row = "";
                if (latest == CURRENT) {
                    // Keep Morphe's localized status when its version agrees with ours.
                    row = status >= 0 && html.startsWith("<div class=\"version-status\">", status)
                            ? html.substring(status, cardEnd)
                            : "<div class=\"version-status\">" + (vi() ? "Đã cập nhật" : "Up to date") + "</div>";
                } else if (latest != null) {
                    String label = (vi() ? "Đã có bản cập nhật: " : "Update available: ") + latest[1];
                    row = "<div class=\"version-status update\"><div class=\"version-status-text\">" + label
                            + "<div class=\"version-hint\">" + APP + " " + latest[0]
                            + "</div></div><a class=\"update-button\" href=\"" + DOWNLOAD + "\">"
                            + (vi() ? "Cập nhật" : "Update") + "</a></div>";
                }
                html = html.substring(0, status < 0 ? cardEnd : status) + row + html.substring(cardEnd);
                i = html.indexOf(marker);
            }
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
        String url = request.getUrl().toString();
        if (DOWNLOAD.equals(url) || "https://morphe.software/manager/".equals(url)) {
            Context context = view.getContext().getApplicationContext();
            if (!MANUAL.compareAndSet(false, true)) return true;
            new Thread(() -> {
                try {
                    String[] info = refresh();
                    if (info == null) MAIN.post(() -> toast(context, vi() ? "Đã cập nhật" : "Up to date"));
                    else MAIN.post(() -> openLink(context, info[3]));
                } catch (Exception ex) {
                    MAIN.post(() -> toast(context, vi() ? "Không lấy được APK mới nhất" : "Latest APK unavailable"));
                } finally { MANUAL.set(false); }
            }, "YoutobeDirectLink").start();
            return true;
        }
        if (!TOGGLE.equals(url)) return false;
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
            c.setUseCaches(false);
            c.setRequestProperty("Cache-Control", "no-cache");
            c.setInstanceFollowRedirects(false);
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
            selected = new String[]{version, patch, date, ROOT + "/releases/download/" + tag + "/" + name,
                    name, asset.optString("size"), asset.optString("digest")};
        }
        if (yt != 1 || music != 1) throw new IllegalStateException("Incomplete or ambiguous Stable release");
        return selected;
    }

    private static void toast(Context c, String message) {
        Toast.makeText(c, message, Toast.LENGTH_LONG).show();
    }

    private static void openLink(Context c, String url) {
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ex) { toast(c, vi() ? "Không thể mở liên kết" : "Cannot open download"); }
    }

    private static void show(Activity a, String[] info) {
        if (a.isFinishing() || a.isDestroyed()) return;
        try {
            String text = APP + " " + APP_VERSION + " → " + info[0] + "\nMorphe " + PATCH + " → " + info[1]
                    + "\n" + info[4];
            AlertDialog dialog = new AlertDialog.Builder(a)
                    .setTitle(vi() ? "Có bản cập nhật" : "Update available")
                    .setMessage(text)
                    .setNegativeButton(vi() ? "Để sau" : "Later", null)
                    .setNeutralButton(vi() ? "Link tải" : "Direct link", (d, w) -> openLink(a, info[3]))
                    .setPositiveButton(vi() ? "Cập nhật" : "Update", (d, w) -> download(a, info))
                    .create();
            dialog.setOwnerActivity(a);
            dialog.setOnDismissListener(d -> { if (notice == dialog) notice = null; });
            dialog.show();
            notice = dialog;
        } catch (Exception ex) { Log.d("YoutobeUpdate", "Cannot show notice", ex); }
    }

    private static void download(Activity a, String[] info) {
        if (android.os.Build.VERSION.SDK_INT < 29) { openLink(a, info[3]); return; }
        if (!DOWNLOADING.compareAndSet(false, true)) return;
        ProgressDialog progress = new ProgressDialog(a);
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setMax(100);
        progress.setTitle(vi() ? "Đang tải cập nhật" : "Downloading update");
        AtomicBoolean cancelled = new AtomicBoolean();
        progress.setOnCancelListener(d -> cancelled.set(true));
        progress.setCanceledOnTouchOutside(false);
        try { progress.show(); }
        catch (Exception ex) { DOWNLOADING.set(false); return; }
        Context context = a.getApplicationContext();
        new Thread(() -> {
            try {
                Uri apk = verifiedDownload(context, info, progress, cancelled);
                MAIN.post(() -> {
                    if (!cancelled.get()) install(context, apk);
                });
            } catch (Exception ex) {
                Log.w("YoutobeUpdate", "Download failed", ex);
                if (!cancelled.get()) MAIN.post(() -> toast(context, vi()
                        ? "Không tải hoặc xác minh được APK. Thử lại sau." : "APK download or verification failed."));
            } finally {
                MAIN.post(() -> {
                    DOWNLOADING.set(false);
                    if (!a.isDestroyed() && progress.isShowing()) progress.dismiss();
                });
            }
        }, "YoutobeDownload").start();
    }

    // Keep the Downloads entry pending and private until both length and digest match.
    private static Uri verifiedDownload(Context c, String[] info, ProgressDialog progress,
                                        AtomicBoolean cancelled) throws Exception {
        long size = Long.parseLong(info[5]);
        if (size <= 0 || size > 512L * 1024 * 1024 || !info[6].matches("sha256:[a-fA-F0-9]{64}"))
            throw new IllegalStateException("Missing or invalid release metadata");
        android.content.ContentResolver resolver = c.getContentResolver();
        ContentValues values = new ContentValues();
        values.put("_display_name", info[4]);
        values.put("mime_type", "application/vnd.android.package-archive");
        values.put("is_pending", 1);
        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new java.io.IOException("Downloads unavailable");
        boolean complete = false;
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(info[3]).openConnection();
            try {
                conn.setUseCaches(false);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("Accept-Encoding", "identity");
                if (conn.getResponseCode() != 200 || !"https".equals(conn.getURL().getProtocol()))
                    throw new java.io.IOException("APK unavailable");
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                long received = 0;
                int last = -1;
                try (InputStream in = conn.getInputStream(); OutputStream out = resolver.openOutputStream(uri)) {
                    byte[] buffer = new byte[65536];
                    for (int n; (n = in.read(buffer)) != -1;) {
                        received += n;
                        if (cancelled.get() || received > size) throw new java.io.IOException("Download interrupted");
                        out.write(buffer, 0, n);
                        digest.update(buffer, 0, n);
                        int percent = (int) (received * 100 / size);
                        if (percent != last) {
                            last = percent;
                            MAIN.post(() -> progress.setProgress(percent));
                        }
                    }
                }
                String hash = String.format(java.util.Locale.ROOT, "%064x", new java.math.BigInteger(1, digest.digest()));
                if (received != size || !hash.equalsIgnoreCase(info[6].substring(7)) || cancelled.get())
                    throw new java.io.IOException("APK verification failed");
            } finally { conn.disconnect(); }
            values.clear();
            values.put("is_pending", 0);
            if (resolver.update(uri, values, null, null) != 1) throw new java.io.IOException("Cannot save APK");
            complete = true;
            return uri;
        } finally { if (!complete) resolver.delete(uri, null, null); }
    }

    private static void install(Context c, Uri uri) {
        Activity a = foreground;
        if (a != null && !a.isFinishing() && !a.isDestroyed()) {
            try {
                if (a.getPackageManager().canRequestPackageInstalls()) {
                    a.startActivity(new Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uri, "application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                    return;
                }
            } catch (Exception ex) { Log.d("YoutobeUpdate", "Installer unavailable", ex); }
            try {
                a.startActivity(new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS));
            } catch (Exception ex) { Log.d("YoutobeUpdate", "Downloads unavailable", ex); }
        }
        toast(c, vi() ? "Mở APK trong Tải xuống để cài đặt" : "Open the APK in Downloads to install");
    }
}
