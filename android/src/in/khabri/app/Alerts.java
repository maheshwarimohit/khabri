package in.khabri.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Looks for stocks that were not on the list before and shows one notification for each. */
final class Alerts {
    private static final String DAY = "new2", NIGHT = "night";
    private static final int SAMPLE = 2, UPDATED = 3;
    private static final TimeZone INDIA = TimeZone.getTimeZone("Asia/Kolkata");
    // Minutes after midnight, India time, a little after each update is published.
    private static final int[] READY = {20, 555, 740, 980, 1160, 1280};

    private Alerts() {}

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("khabri", Context.MODE_PRIVATE); }

    static boolean hindi(Context c) {
        String l = prefs(c).getString("lang", null);
        return l != null ? l.equals("hi") : c.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("hi");
    }

    /** Checks every 15 minutes (Android may stretch this), and also just after each expected update. */
    static void schedule(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js.getPendingJob(1) == null) {
            js.schedule(new JobInfo.Builder(1, new ComponentName(c, CheckJob.class))
                .setPeriodic(15 * 60_000L).setPersisted(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
        }
        c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
            nextReady(System.currentTimeMillis()),
            PendingIntent.getBroadcast(c, 2, new Intent(c, CheckAlarm.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }

    static long nextReady(long now) {
        Calendar d = Calendar.getInstance(INDIA);
        d.setTimeInMillis(now);
        d.set(Calendar.HOUR_OF_DAY, 0);
        d.set(Calendar.MINUTE, 0);
        d.set(Calendar.SECOND, 0);
        d.set(Calendar.MILLISECOND, 0);
        long start = d.getTimeInMillis();
        for (int day = 0; ; day++)
            for (int m : READY) {
                long t = start + day * 86_400_000L + m * 60_000L;
                if (t > now + 60_000) return t;
            }
    }

    static void check(Context c) throws IOException {
        Asks.send(c);
        byte[] b = Feed.download(c, Feed.DATA);
        try { Feed.download(c, Feed.PAGE); } catch (IOException keepSavedPage) { }
        try { Updater.check(c); } catch (IOException nextTime) { }
        try { compare(c, b, true); } catch (JSONException e) { throw new IOException(e); }
    }

    /** Remembers every stock in the list. With alert true, notifies about the ones not seen before. */
    static synchronized void compare(Context c, byte[] data, boolean alert) throws JSONException {
        SharedPreferences p = prefs(c);
        Set<String> seen = p.getStringSet("seen", null), now = new HashSet<>();
        List<JSONObject> fresh = new ArrayList<>();
        JSONObject all = new JSONObject(new String(data, StandardCharsets.UTF_8));
        JSONArray lists = all.getJSONArray("lists");
        for (int i = 0; i < lists.length(); i++) {
            JSONArray stocks = lists.getJSONObject(i).getJSONArray("stocks");
            for (int j = 0; j < stocks.length(); j++) {
                JSONObject s = stocks.getJSONObject(j);
                // The same announcement can be repeated on the next day's list, so the date is not part of the key.
                String key = s.getString("symbol") + "|" + s.getString("filed");
                if (now.add(key) && seen != null && !seen.contains(key)) fresh.add(s);
            }
        }
        if (seen != null) now.addAll(seen);
        p.edit().putStringSet("seen", now).commit();
        List<JSONObject> answers = Asks.answered(c, all);
        Set<Integer> notes = new HashSet<>();
        // Told even while the app is open: the person asked for these and may be looking at something else.
        for (JSONObject a : answers) {
            answer(c, a);
            notes.add(answerId(a));
        }
        if (!alert) return;
        for (JSONObject s : fresh) {
            show(c, s);
            notes.add(id(s));
        }
        if (!notes.isEmpty() && !night() && !MainActivity.front) Popup.show(c, notes);
    }

    static int id(JSONObject s) { return (s.optString("symbol") + "|" + s.optString("filed")).hashCode(); }

    static int answerId(JSONObject a) { return ("asked|" + a.optString("symbol")).hashCode(); }

    private static void answer(Context c, JSONObject a) {
        prefs(c).edit().putString("answer", a.optString("symbol")).commit(); // opened by a touch on the alert
        boolean hi = hindi(c);
        String t = hi ? "आपने इस शेयर के बारे में पूछा था। पढ़ने के लिए दबाएँ।" : "You asked about this share. Tap to read it.";
        post(c, answerId(a), (hi ? "जानकारी आ गई: " : "Ready to read: ") + a.optString("name"), t, t);
    }

    static Intent openApp(Context c) {
        return new Intent(c, MainActivity.class).putExtra("alert", true)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    /** 10 PM to 7 AM in India: no sound and no pop-up. */
    private static boolean night() {
        int hour = Calendar.getInstance(INDIA).get(Calendar.HOUR_OF_DAY);
        return hour >= 22 || hour < 7;
    }

    private static void show(Context c, JSONObject s) throws JSONException {
        boolean hi = hindi(c);
        JSONObject words = hi && s.has("hi") ? s.getJSONObject("hi") : s;
        String text = words.getString("news") + "\n" + words.getString("amount") + "\n" + words.getString("amount_note");
        post(c, id(s), (hi ? "नया शेयर: " : "New stock: ") + s.getString("name"),
            words.getString("amount") + " · " + words.getString("news"), text);
    }

    /** Shown once when notifications are allowed, so the person can see that they work. */
    static void hello(Context c) {
        boolean hi = hindi(c);
        String t = hi ? "नया शेयर जुड़ने पर यहाँ सूचना आएगी।" : "You will get a message here when a new stock is added.";
        post(c, 1, hi ? "खबरी की सूचनाएँ चालू हैं" : "Khabri alerts are on", t, t);
    }

    /** The pop-up with the same sound and vibration as a new stock. Asked for by a touch, so it sounds at night too. */
    static void sample(Context c) {
        boolean hi = hindi(c);
        String t = hi ? "यह सिर्फ नमूना है। नए शेयर की सूचना ऐसे ही आएगी।" : "This is only a sample. A new stock will arrive like this.";
        post(c, SAMPLE, hi ? "खबरी का नमूना" : "Khabri sample", t, t, false);
        Popup.show(c, Collections.singleton(SAMPLE));
    }

    static void updated(Context c) {
        boolean hi = hindi(c);
        String t = hi ? "खोलने के लिए दबाएँ।" : "Tap to open it.";
        post(c, UPDATED, hi ? "खबरी अपडेट हो गया है" : "Khabri has been updated", t, t, true);
    }

    static void clearUpdated(Context c) { c.getSystemService(NotificationManager.class).cancel(UPDATED); }

    private static void post(Context c, int id, String title, String line, String full) { post(c, id, title, line, full, night()); }

    private static void post(Context c, int id, String title, String line, String full, boolean quiet) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        boolean hi = hindi(c);
        nm.deleteNotificationChannel("new"); // 1.3 and older: no vibration, and Android never lets an app change that later
        NotificationChannel day = new NotificationChannel(DAY, hi ? "नए शेयर" : "New stocks", NotificationManager.IMPORTANCE_HIGH);
        day.enableVibration(true);
        nm.createNotificationChannel(day);
        nm.createNotificationChannel(new NotificationChannel(NIGHT, hi ? "बिना आवाज़ की सूचनाएँ" : "Silent messages", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(c, 0, openApp(c), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        nm.notify(id, new Notification.Builder(c, quiet ? NIGHT : DAY)
            .setSmallIcon(R.drawable.note).setColor(0xFF1240E0)
            .setContentTitle(title).setContentText(line)
            .setStyle(new Notification.BigTextStyle().bigText(full))
            .setContentIntent(open).setAutoCancel(true).build());
    }
}
