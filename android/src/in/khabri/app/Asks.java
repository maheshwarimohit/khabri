package in.khabri.app;

import android.content.Context;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Shares that this phone asked Khabri to research. Only the NSE symbol is sent, through the free message service
 * ntfy.sh. The update runs read it there and put the answer in data.json, under "asked".
 * The service forgets a message after 12 hours, so a request is sent again until the answer arrives.
 */
final class Asks {
    static String server = "https://ntfy.sh/khabri-2snmBzvUjzAc"; // the same topic as in asked.py
    private static final String FILE = "asks.json";
    private static final long HOUR = 3_600_000, AGAIN = 6 * HOUR, GIVE_UP = 72 * HOUR;

    private Asks() {}

    /** {symbol: {name, at, sent}}: at is when it was asked, sent when it last went out (0: not yet). */
    static synchronized JSONObject all(Context c) {
        try {
            return new JSONObject(new String(Feed.saved(c, FILE), StandardCharsets.UTF_8));
        } catch (IOException | JSONException noneYet) {
            return new JSONObject();
        }
    }

    private static void save(Context c, JSONObject all) throws IOException {
        Feed.save(c, FILE, all.toString().getBytes(StandardCharsets.UTF_8));
    }

    static synchronized void add(Context c, String symbol, String name) throws IOException, JSONException {
        if (!symbol.matches("[A-Z0-9&-]{1,20}")) throw new IOException("not a symbol");
        JSONObject all = all(c);
        all.put(symbol, new JSONObject().put("name", name).put("at", System.currentTimeMillis()).put("sent", 0));
        save(c, all);
    }

    /** Sends the requests that have not gone out, or went out long ago. Not for the main thread. */
    static void send(Context c) {
        long now = System.currentTimeMillis();
        JSONObject all = all(c);
        for (Iterator<String> i = all.keys(); i.hasNext(); ) {
            String symbol = i.next();
            JSONObject a = all.optJSONObject(symbol);
            if (a == null || now - a.optLong("sent") < AGAIN || now - a.optLong("at") > GIVE_UP) continue;
            try {
                post(symbol);
                sent(c, symbol, now);
            } catch (IOException | JSONException nextTime) { }
        }
    }

    private static synchronized void sent(Context c, String symbol, long when) throws IOException, JSONException {
        JSONObject all = all(c);
        if (!all.has(symbol)) return;
        all.getJSONObject(symbol).put("sent", when);
        save(c, all);
    }

    private static void post(String symbol) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(server).openConnection();
        h.setConnectTimeout(8000);
        h.setReadTimeout(8000);
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        try {
            try (OutputStream o = h.getOutputStream()) { o.write(symbol.getBytes(StandardCharsets.UTF_8)); }
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
        } finally {
            h.disconnect();
        }
    }

    /** Takes the requests that the newest data answers off the list, and returns those answers. */
    static synchronized List<JSONObject> answered(Context c, JSONObject data) throws JSONException {
        List<JSONObject> out = new ArrayList<>();
        JSONArray asked = data.optJSONArray("asked");
        JSONObject all = all(c);
        if (asked == null || all.length() == 0) return out;
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        for (int i = 0; i < asked.length(); i++) {
            JSONObject a = asked.getJSONObject(i), mine = all.optJSONObject(a.optString("symbol"));
            if (mine == null) continue;
            try {
                // checked_at has no seconds, so allow for the minute it leaves out.
                if (f.parse(a.optString("checked_at")).getTime() + 60_000 <= mine.optLong("at")) continue;
            } catch (ParseException unreadable) { continue; }
            all.remove(a.getString("symbol"));
            out.add(a);
        }
        if (!out.isEmpty()) try { save(c, all); } catch (IOException nextTime) { out.clear(); }
        return out;
    }
}
