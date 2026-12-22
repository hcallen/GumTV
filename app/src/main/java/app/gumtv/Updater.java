package app.gumtv;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Looks on GitHub for a newer GumTV and hands it to Android's installer, which asks before it installs. */
final class Updater {
    private static final String CHECKED = "update_checked", LATEST = "update_latest", OFFERED = "update_offered";
    private static final AtomicBoolean installing = new AtomicBoolean();

    private Updater() {}

    /** A line of the release notes. Its text can have **bold** parts. */
    record Note(boolean heading, boolean bullet, String text) {}

    record Release(String version, String apk, String notes) {
        /** The release GitHub describes. One without GumTV.apk can't be installed, so it doesn't count. */
        static Release parse(String json) throws JSONException {
            JSONObject o = new JSONObject(json);
            JSONArray files = o.getJSONArray("assets");
            for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.getJSONObject(i);
                if (f.getString("name").equals("GumTV.apk")) return new Release(o.getString("tag_name").replaceFirst("^v", ""),
                        f.getString("browser_download_url"), o.isNull("body") ? "" : o.getString("body"));
            }
            throw new JSONException("No GumTV.apk");
        }

        boolean newerThan(String installed) {
            return compare(version, installed) > 0;
        }

        /** What's new, without how to install it. */
        List<Note> lines() {
            List<Note> out = new ArrayList<>();
            for (String raw : notes.split("\\R")) {
                String s = raw.trim();
                if (s.isEmpty()) continue;
                if (s.matches("(?i)[#* ]*install\\b.*")) break;
                boolean heading = s.startsWith("#") || s.matches("\\*\\*[^*]+\\*\\*:?"), bullet = s.matches("[-*+]\\s.*");
                if (heading) s = s.replaceAll("^#+\\s*|\\*\\*", "");
                else if (bullet) s = s.substring(1).trim();
                out.add(new Note(heading, bullet, s.replaceAll("\\[([^\\]]+)]\\([^)]+\\)", "$1").replace("`", "")));
            }
            return out;
        }
    }

    /** Part by part, as numbers of any length: 0.10 is newer than 0.9. */
    static int compare(String a, String b) {
        String[] x = a.split("\\D+"), y = b.split("\\D+");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int by = part(x, i).compareTo(part(y, i));
            if (by != 0) return by;
        }
        return 0;
    }

    private static BigInteger part(String[] parts, int i) {
        return i >= parts.length || parts[i].isEmpty() ? BigInteger.ZERO : new BigInteger(parts[i]);
    }

    /** Once a day. A last time in the future is from before the clock was set right. */
    static boolean due(long last, long now) {
        return App.due(last, now, News.DAY);
    }

    /** Whether it's time for the day's check; saying yes uses it up, so a failed one waits for tomorrow too. */
    static boolean takeTurn() {
        long now = System.currentTimeMillis();
        if (!due(Store.prefs().getLong(CHECKED, 0), now)) return false;
        Store.prefs().edit().putLong(CHECKED, now).apply();
        return true;
    }

    /** Asks GitHub for the latest release, and remembers it. */
    static Release check() throws IOException, JSONException {
        String json = new String(Http.download(BuildConfig.UPDATES, 1 << 20, false), StandardCharsets.UTF_8);
        Release r = Release.parse(json);
        if (!json.equals(Store.prefs().getString(LATEST, ""))) Store.prefs().edit().putString(LATEST, json).apply();
        return r;
    }

    /** The newer version found by the last check, or null. */
    static Release waiting() {
        Release r = read(Store.prefs().getString(LATEST, ""));
        return r != null && r.newerThan(BuildConfig.VERSION_NAME) ? r : null;
    }

    private static String readFrom;
    private static Release readRelease;

    /** The release in a stored answer, or null. Each answer is read once: the menu asks at every load and return. */
    static synchronized Release read(String json) {
        if (json.equals(readFrom)) return readRelease;
        Release r = null;
        try {
            if (!json.isEmpty()) r = Release.parse(json);
        } catch (JSONException ignored) {
        }
        readFrom = json;
        return readRelease = r;
    }

    /** Shows a new version by itself once; after that it waits in the menu. */
    static void offer(Activity a) {
        Release r = waiting();
        if (r != null && !r.version.equals(Store.prefs().getString(OFFERED, ""))) show(a, r);
    }

    /** The pop-up with what's new in the latest release, and the way to install it if it's newer. */
    static void show(Activity a, Release r) {
        boolean newer = r.newerThan(BuildConfig.VERSION_NAME);
        if (newer) Store.prefs().edit().putString(OFFERED, r.version).apply();
        Sheet sheet = new Sheet(a, newer ? "GumTV " + r.version + " is available" : "GumTV is up to date").notes(r.lines());
        if (newer) sheet.row("Install now", "You have " + BuildConfig.VERSION_NAME + ". Your sign-in and settings stay", () -> install(a, r))
                .row("Not now", "It stays in the menu", () -> {});
        else sheet.row("Close", "You have " + BuildConfig.VERSION_NAME, () -> {});
        sheet.show();
    }

    static void failed(Context c, Exception e) {
        say(c, e instanceof UnknownHostException ? App.explain(e) : "Couldn't check for updates. Try again later");
    }

    private static void say(Context c, String what) {
        Toast.makeText(c, what, Toast.LENGTH_LONG).show();
    }

    private static void install(Activity a, Release r) {
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            say(a, "Allow GumTV to install apps, then choose the update in the menu");
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
            } catch (RuntimeException e) {
                say(a, "In the TV's settings, allow GumTV to install unknown apps");
            }
            return;
        }
        say(a, "Downloading GumTV " + r.version + "…");
        App.run(a, () -> {
            if (!installing.compareAndSet(false, true)) return null;
            try {
                handOver(App.get(), Http.download(r.apk, 32 << 20, false));
            } finally {
                installing.set(false);
            }
            return null;
        }, (done, err) -> {
            if (err != null) say(a, "Couldn't download the update. Try again later");
        });
    }

    /** Android only accepts it as an update when it's GumTV, signed with the same key. */
    private static void handOver(Context c, byte[] apk) throws IOException {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        // A try that never got its yes (Home was pressed meanwhile) still holds its copy of the update.
        for (PackageInstaller.SessionInfo old : installer.getMySessions()) {
            try {
                installer.abandonSession(old.getSessionId());
            } catch (RuntimeException ignored) {
            }
        }
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(c.getPackageName());
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (OutputStream out = session.openWrite("GumTV.apk", 0, apk.length)) {
                out.write(apk);
                session.fsync(out);
            }
            session.commit(PendingIntent.getBroadcast(c, id, new Intent(c, Result.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0)).getIntentSender());
        } catch (IOException | RuntimeException e) {
            installer.abandonSession(id);
            throw e;
        }
    }

    /** What the installer answers: it needs a yes on the TV, or it didn't work. */
    public static final class Result extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (status != PackageInstaller.STATUS_SUCCESS && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
                say(c, "The update wasn't installed");
            }
        }
    }
}
