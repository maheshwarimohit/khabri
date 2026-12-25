package in.khabri.app;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** The list and the page: newest from the internet, else the last saved copy, else the one in the app. */
final class Feed {
    static String base = "https://raw.githubusercontent.com/maheshwarimohit/khabri/main/";
    static final String DATA = "data.json", PAGE = "index.html", STARS = "stars.json", SHARES = "shares.json";

    private Feed() {}

    /** Downloads a file and saves it. Throws, and keeps the saved copy, if it can't or the file looks wrong. */
    static byte[] download(Context c, String name) throws IOException {
        byte[] b = get(name);
        String s = new String(b, StandardCharsets.UTF_8);
        if (name.equals(DATA)) {
            try {
                new JSONObject(s).getJSONArray("lists");
            } catch (org.json.JSONException e) {
                throw new IOException("bad list", e);
            }
        } else if (name.equals(SHARES)) {
            if (!s.contains("\"shares\":[[") || !s.trim().endsWith("]]}")) throw new IOException("bad list of shares");
        } else if (!s.contains("fetch('data.json')") || !s.contains("</html>")) {
            throw new IOException("bad page");
        }
        save(c, name, b);
        return b;
    }

    /** Downloads a file only if the saved copy is a day old. */
    static void daily(Context c, String name) throws IOException {
        if (System.currentTimeMillis() - new File(c.getFilesDir(), name).lastModified() > 86_400_000) download(c, name);
    }

    /** Replaces the saved copy in one step, so a half-written file is never left behind. */
    static void save(Context c, String name, byte[] b) throws IOException {
        synchronized (Feed.class) {
            File tmp = new File(c.getFilesDir(), name + ".new");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(b); }
            if (!tmp.renameTo(new File(c.getFilesDir(), name))) throw new IOException("not saved");
        }
    }

    static byte[] get(String name) throws IOException { return fetch(base + name, null, 8000); }

    /** What a page's search may ask NSE for. Nothing else is passed on. */
    static boolean nse(String url) {
        return url.startsWith("https://www.nseindia.in/api/") || url.startsWith("https://nsearchives.nseindia.in/corporate/xbrl/");
    }

    static byte[] fetch(String url, String agent, int wait) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(4000);
        h.setReadTimeout(wait);
        h.setUseCaches(false);
        if (agent != null) h.setRequestProperty("User-Agent", agent);
        try {
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            try (InputStream in = h.getInputStream()) { return readAll(in); }
        } finally {
            h.disconnect();
        }
    }

    static byte[] saved(Context c, String name) throws IOException {
        synchronized (Feed.class) {
            File f = new File(c.getFilesDir(), name);
            try (InputStream in = f.exists() ? new FileInputStream(f) : c.getAssets().open(name)) { return readAll(in); }
        }
    }

    static byte[] asset(Context c, String name) throws IOException {
        try (InputStream in = c.getAssets().open(name)) { return readAll(in); }
    }

    static byte[] newest(Context c, String name) throws IOException {
        try { return download(c, name); } catch (IOException e) { return saved(c, name); }
    }

    /** The newest copy if it arrives within the wait, else the saved one. A late download is still saved for next time. */
    static byte[] newest(Context c, String name, long wait) throws IOException {
        Thread t = new Thread(() -> {
            try { download(c, name); } catch (IOException keepSaved) { }
        });
        t.start();
        try { t.join(wait); } catch (InterruptedException useSaved) { Thread.currentThread().interrupt(); }
        return saved(c, name);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
        return o.toByteArray();
    }
}
