package in.khabri.app;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.webkit.RenderProcessGoneDetail;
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
        Troubles.record(this);
        Alerts.schedule(this);
        // The list loads only after both questions, so nothing is loading behind them.
        if (Build.VERSION.SDK_INT >= 33 && !Alerts.prefs(this).getBoolean("asked", false)
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Alerts.prefs(this).edit().putBoolean("asked", true).commit();
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1);
        } else askBattery();
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        askBattery();
    }

    /** First time only: show that alerts work, and ask Android not to put the app to sleep. */
    private void askBattery() {
        SharedPreferences p = Alerts.prefs(this);
        if (!p.getBoolean("ready", false) && getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            p.edit().putBoolean("ready", true).commit();
            Alerts.hello(this);
            if (!getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())) {
                try {
                    startActivityForResult(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:" + getPackageName())), 2);
                    return;
                } catch (ActivityNotFoundException | SecurityException notOnThisPhone) { }
            }
        }
        start();
    }

    @Override protected void onActivityResult(int code, int result, Intent i) {
        if (code == 2) start();
    }

    private void start() {
        if (web != null || isFinishing()) return;
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.setWebViewClient(new Client());
        setContentView(web);
        load();
        Troubles.show(this);
    }

    private void load() {
        loaded = System.currentTimeMillis();
        // A different address each time, so that a # change alone never skips the reload.
        web.loadUrl(HOME + "?" + loaded + "#" + (Alerts.hindi(this) ? "hi" : "en"));
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.getBooleanExtra("alert", false) && web != null) load();
    }

    @Override protected void onStart() {
        super.onStart();
        if (web != null && System.currentTimeMillis() - loaded > OLD) load();
    }

    @Override public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack(); else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }

    private String version() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { return ""; }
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

        /** Shows which version of the app this is, at the bottom of the page. */
        @Override public void onPageFinished(WebView v, String url) {
            v.evaluateJavascript("(()=>{const f=document.querySelector('footer');if(!f||document.getElementById('appv'))return;"
                + "const p=document.createElement('p');p.id='appv';p.textContent='Khabri app " + version() + "';f.append(p)})()", null);
        }

        /** If the phone's web engine stops, start it again instead of letting it close the app. */
        @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            Troubles.add(MainActivity.this, "web engine stopped, crash=" + d.didCrash());
            boolean soon = System.currentTimeMillis() - loaded < 3000;
            v.destroy();
            if (v != web) return true;
            web = null;
            if (soon) finish(); else start();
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
