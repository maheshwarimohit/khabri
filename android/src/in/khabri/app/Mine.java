package in.khabri.app;

import android.content.Context;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * "My shares": a list kept only on this phone. The phone asks NSE itself about each company and shows an alert
 * when one of them announces something that is not routine. The list is never sent anywhere as a list.
 */
final class Mine {
    static String nse = "https://www.nseindia.in/api/corporate-announcements"; // changed only by tests
    static final int MOST = 30;
    private static final String FILE = "mine.json";
    private static final long GAP = 25 * 60_000, DAY = 86_400_000;

    private Mine() {}

    /** {symbol: {name, series, since, seen}}: announcements after since, and not in seen, are new. */
    static synchronized JSONObject all(Context c) {
        try {
            return new JSONObject(new String(Feed.saved(c, FILE), StandardCharsets.UTF_8));
        } catch (IOException | JSONException noneYet) {
            return new JSONObject();
        }
    }

    static synchronized void set(Context c, String symbol, String name, String series, boolean on) throws IOException, JSONException {
        if (!symbol.matches("[A-Z0-9&-]{1,20}") || !series.matches("[A-Z]{2}")) throw new IOException("not a share");
        JSONObject all = all(c);
        if (!on) all.remove(symbol);
        else if (all.length() >= MOST && !all.has(symbol)) throw new IOException("full");
        else all.put(symbol, new JSONObject().put("name", name).put("series", series)
            .put("since", india("yyyy-MM-dd HH:mm:ss", 0)).put("seen", new JSONArray()));
        save(c, all);
    }

    private static void save(Context c, JSONObject all) throws IOException {
        Feed.save(c, FILE, all.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String india(String pattern, long back) {
        SimpleDateFormat f = new SimpleDateFormat(pattern, Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        return f.format(System.currentTimeMillis() - back);
    }

    /** Looks for new announcements, at most about every half hour. Not for the main thread. */
    static void check(Context c) {
        JSONObject all = all(c);
        long now = System.currentTimeMillis(), last = Alerts.prefs(c).getLong("mine checked", 0);
        if (all.length() == 0 || now >= last && now - last < GAP) return;
        Alerts.prefs(c).edit().putLong("mine checked", now).commit();
        Rules rules;
        try {
            rules = new Rules(c);
        } catch (IOException | JSONException | RuntimeException unreadable) { return; }
        Map<Integer, String> notes = new HashMap<>();
        for (Iterator<String> i = all.keys(); i.hasNext(); ) {
            String symbol = i.next();
            try {
                JSONObject share = all.getJSONObject(symbol);
                List<JSONObject> fresh = fresh(c, symbol, rows(c, symbol, share), rules);
                if (fresh.isEmpty()) continue;
                Alerts.mine(c, symbol, share.getString("name"), fresh, rules);
                notes.put(Alerts.mineId(symbol), symbol);
            } catch (IOException | JSONException nextTime) { }
        }
        Alerts.pop(c, notes);
    }

    private static JSONArray rows(Context c, String symbol, JSONObject share) throws IOException, JSONException {
        String url = nse + "?index=" + (share.getString("series").startsWith("S") ? "sme" : "equities")
            + "&symbol=" + symbol.replace("&", "%26")
            + "&from_date=" + india("dd-MM-yyyy", 4 * DAY) + "&to_date=" + india("dd-MM-yyyy", 0);
        return new JSONArray(new String(Feed.fetch(url, Alerts.prefs(c).getString("agent", "Mozilla/5.0"), 15_000), StandardCharsets.UTF_8));
    }

    /** The announcements worth an alert, newest first. Remembers all of them, so none is told twice. */
    private static synchronized List<JSONObject> fresh(Context c, String symbol, JSONArray rows, Rules rules) throws IOException, JSONException {
        JSONObject all = all(c), share = all.optJSONObject(symbol);
        List<JSONObject> out = new ArrayList<>();
        if (share == null) return out; // removed meanwhile
        Set<String> before = new HashSet<>();
        JSONArray seen = share.optJSONArray("seen"), now = new JSONArray();
        for (int i = 0; seen != null && i < seen.length(); i++) before.add(seen.getString(i));
        for (int i = 0; i < rows.length(); i++) {
            JSONObject r = rows.getJSONObject(i);
            if (!symbol.equals(r.optString("symbol")) || r.optString("sort_date").compareTo(share.getString("since")) <= 0) continue;
            String id = r.getString("seq_id");
            now.put(id);
            if (!before.contains(id) && rules.matters(r)) out.add(r);
        }
        if (now.length() == 0) return out; // nothing to remember, and an empty answer must not wipe what is
        share.put("seen", now);
        save(c, all);
        Collections.sort(out, (a, b) -> b.optString("sort_date").compareTo(a.optString("sort_date")));
        return out;
    }

    /** What is routine, and plain names for the rest: "rules" in shares.json, which the page uses too. */
    static final class Rules {
        private final Pattern routine, dull;
        private final JSONArray kinds;

        Rules(Context c) throws IOException, JSONException {
            JSONObject r;
            try {
                r = read(Feed.saved(c, Feed.SHARES));
            } catch (JSONException savedByAnOlderVersion) {
                r = read(Feed.asset(c, Feed.SHARES));
            }
            routine = Pattern.compile(r.getString("routine"));
            dull = Pattern.compile(r.getString("dull"), Pattern.CASE_INSENSITIVE);
            kinds = r.getJSONArray("kinds");
        }

        private static JSONObject read(byte[] b) throws JSONException {
            return new JSONObject(new String(b, StandardCharsets.UTF_8)).getJSONObject("rules");
        }

        boolean matters(JSONObject r) {
            return !routine.matcher(r.optString("desc")).find() && !dull.matcher(text(r, "attchmntText") + " " + own(r)).find();
        }

        private static String text(JSONObject r, String key) { return r.isNull(key) ? "" : r.optString(key); }

        /** NSE's short summary if it has one, else the company's line. In English. */
        static String own(JSONObject r) {
            String s = text(r, "voiceSummary");
            return (s.isEmpty() ? text(r, "attchmntText") : s).replaceAll("\\s+", " ").trim();
        }

        String kind(JSONObject r, boolean hi) {
            String what = r.optString("desc") + " | " + own(r);
            for (int i = 0; i < kinds.length(); i++) {
                JSONArray k = kinds.optJSONArray(i);
                if (Pattern.compile(k.optString(0), Pattern.CASE_INSENSITIVE).matcher(what).find()) return k.optString(hi ? 2 : 1);
            }
            return r.optString("desc");
        }
    }
}
