package in.khabri.app;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.Toast;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Installs a newer version of this app from app/ in the repository (see release.sh).
 * Android refuses any file that is not this app signed with the same key.
 */
public final class Updater extends BroadcastReceiver {
    private static final String LATEST = "app/version.json";

    /** Looks for a newer version and remembers it. */
    static void check(Context c) throws IOException {
        try {
            JSONObject j = new JSONObject(new String(Feed.get(LATEST), StandardCharsets.UTF_8));
            String file = j.getString("file"), sha = j.getString("sha256");
            if (!file.matches("khabri-[0-9.]+\\.apk") || !sha.matches("[0-9a-f]{64}")) throw new IOException("bad version file");
            Alerts.prefs(c).edit().putInt("latest", j.getInt("code")).putString("latest file", file).putString("latest sha", sha).commit();
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    static boolean ready(Context c) {
        try {
            return Alerts.prefs(c).getInt("latest", 0) > c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Downloads the newer version and hands it to Android. Takes a while: not for the main thread. */
    static void install(Context c) throws IOException {
        check(c);
        SharedPreferences p = Alerts.prefs(c);
        byte[] apk = Feed.get("app/" + p.getString("latest file", ""));
        if (!sha256(apk).equals(p.getString("latest sha", ""))) throw new IOException("incomplete download");

        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        for (PackageInstaller.SessionInfo old : pi.getMySessions()) {
            try { pi.abandonSession(old.getSessionId()); } catch (SecurityException alreadyGone) { }
        }
        PackageInstaller.SessionParams want = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        want.setAppPackageName(c.getPackageName());
        // Lets Android skip its own question when its rules allow that. Otherwise it still asks.
        if (Build.VERSION.SDK_INT >= 31) want.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(want);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (OutputStream o = s.openWrite("khabri", 0, apk.length)) {
                o.write(apk);
                s.fsync(o);
            }
            p.edit().putLong("updating", System.currentTimeMillis()).commit();
            int mutable = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0; // Android adds its answer to it
            s.commit(PendingIntent.getBroadcast(c, 4, new Intent(c, Updater.class), PendingIntent.FLAG_UPDATE_CURRENT | mutable).getIntentSender());
        }
    }

    private static String sha256(byte[] b) throws IOException {
        try {
            StringBuilder s = new StringBuilder();
            for (byte x : MessageDigest.getInstance("SHA-256").digest(b)) s.append(String.format("%02x", x));
            return s.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    static void failed(Context c, String why) {
        Toast.makeText(c, (Alerts.hindi(c) ? "अपडेट नहीं हो पाया। थोड़ी देर बाद फिर कोशिश करें।" : "Could not update. Please try again in a while.")
            + " (" + why + ")", Toast.LENGTH_LONG).show();
        MainActivity.showUpdate();
    }

    @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) { replaced(c); return; }
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            MainActivity.showUpdate(); // they chose Cancel
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            failed(c, "code " + status);
        }
    }

    /** The new version runs this first. Android closed the app to update it, so open it again. */
    private static void replaced(Context c) {
        Alerts.schedule(c);
        SharedPreferences p = Alerts.prefs(c);
        boolean here = System.currentTimeMillis() - p.getLong("updating", 0) < 10 * 60_000;
        p.edit().remove("updating").commit();
        if (!here) return;
        Alerts.updated(c);
        if (Popup.allowed(c)) c.startActivity(Alerts.openApp(c, "")); // without that permission, the notification opens it
    }
}
