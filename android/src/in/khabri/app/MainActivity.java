package in.khabri.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;

public final class MainActivity extends Activity {
    // A name that is never looked up: every request to it is answered by the app.
    private static final String HOST = "khabri.invalid", HOME = "https://" + HOST + "/index.html";
    private static final String PUBLIC_PAGE = "https://claude.ai/artifact/QAYcabFzdGCPN5hBJAqJf7";
    private static final long OLD = 5 * 60_000;
    private WebView web;
    private long loaded;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.setWebViewClient(new Client());
        setContentView(web);
        load();
        Alerts.schedule(this);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != 0)
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        else ready();
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        if (results.length > 0 && results[0] == 0) ready();
    }

    /** First time only: show that alerts work, and ask Android not to put the app to sleep. */
    private void ready() {
        if (Alerts.prefs(this).getBoolean("ready", false)) return;
        Alerts.prefs(this).edit().putBoolean("ready", true).apply();
        Alerts.hello(this);
        if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()))
            open(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName())));
    }

    private void load() {
        loaded = System.currentTimeMillis();
        // A different address each time, so that a # change alone never skips the reload.
        web.loadUrl(HOME + "?" + loaded + "#" + (Alerts.hindi(this) ? "hi" : "en"));
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.getBooleanExtra("alert", false)) load();
    }

    @Override protected void onStart() {
        super.onStart();
        if (System.currentTimeMillis() - loaded > OLD) load();
    }

    @Override public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }

    private void open(Intent i) {
        try { startActivity(i); } catch (ActivityNotFoundException nothingOpensIt) { }
    }

    private final class Client extends WebViewClient {
        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (!HOST.equals(u.getHost())) return null;
            try {
                if ("/index.html".equals(u.getPath())) return answer("text/html", Feed.saved(MainActivity.this, Feed.PAGE));
                if ("/data.json".equals(u.getPath())) {
                    byte[] b = Feed.newest(MainActivity.this, Feed.DATA);
                    // They are looking at the list now, so these need no alert later.
                    Alerts.compare(MainActivity.this, b, false);
                    return answer("application/json", b);
                }
            } catch (IOException | org.json.JSONException e) { }
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, new ByteArrayInputStream(new byte[0]));
        }

        private WebResourceResponse answer(String type, byte[] b) {
            return new WebResourceResponse(type, "utf-8", new ByteArrayInputStream(b));
        }

        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (HOST.equals(u.getHost())) return false;
            if (u.toString().startsWith(PUBLIC_PAGE)) load();
            else if ("https".equals(u.getScheme())) open(new Intent(Intent.ACTION_VIEW, u));
            return true;
        }

        /** The page keeps the chosen language in its address (#hi or #en). */
        @Override public void doUpdateVisitedHistory(WebView v, String url, boolean reload) {
            String f = Uri.parse(url).getFragment();
            if (f != null && (f.startsWith("hi") || f.startsWith("en")))
                Alerts.prefs(MainActivity.this).edit().putString("lang", f.substring(0, 2)).apply();
        }
    }
}
