package in.khabri.app;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** If the app closed by itself, says why the next time it opens. Nothing is sent anywhere. */
final class Troubles {
    private static boolean watching;

    private Troubles() {}

    static void add(Context c, String what) {
        SharedPreferences p = Alerts.prefs(c);
        String old = p.getString("trouble", "");
        if (old.length() < 3000) p.edit().putString("trouble", old + time(System.currentTimeMillis()) + " " + what + "\n").commit();
    }

    static void record(Context context) {
        Context c = context.getApplicationContext();
        if (!watching) {
            watching = true;
            Thread.UncaughtExceptionHandler next = Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
                String s = Log.getStackTraceString(e);
                add(c, s.substring(0, Math.min(1200, s.length())));
                if (next != null) next.uncaughtException(t, e);
            });
        }
        if (Build.VERSION.SDK_INT < 30) return;
        SharedPreferences p = Alerts.prefs(c);
        long last = p.getLong("exit", 0), newest = last;
        for (ApplicationExitInfo x : c.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 6)) {
            if (x.getTimestamp() <= last) continue;
            newest = Math.max(newest, x.getTimestamp());
            int r = x.getReason();
            boolean odd = r == ApplicationExitInfo.REASON_CRASH || r == ApplicationExitInfo.REASON_CRASH_NATIVE
                || r == ApplicationExitInfo.REASON_ANR || r == ApplicationExitInfo.REASON_INITIALIZATION_FAILURE
                || r == ApplicationExitInfo.REASON_PERMISSION_CHANGE || r == ApplicationExitInfo.REASON_DEPENDENCY_DIED;
            if (odd) add(c, "exit " + time(x.getTimestamp()) + " reason " + r + ", status " + x.getStatus() + ", " + x.getDescription());
        }
        p.edit().putLong("exit", newest).commit();
    }

    static void show(Activity a) {
        SharedPreferences p = Alerts.prefs(a);
        String s = p.getString("trouble", "");
        if (s.isEmpty()) return;
        p.edit().remove("trouble").commit();
        new AlertDialog.Builder(a).setTitle("Khabri closed by itself earlier")
            .setMessage("Please share a screenshot of this.\n\nAndroid " + Build.VERSION.RELEASE + ", " + Build.MANUFACTURER + " " + Build.MODEL + "\n" + s)
            .setPositiveButton(android.R.string.ok, null).show();
    }

    private static String time(long t) { return new SimpleDateFormat("d MMM HH:mm:ss", Locale.ENGLISH).format(new Date(t)); }
}
