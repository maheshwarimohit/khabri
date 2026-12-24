package in.khabri.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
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
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;

public final class MainActivity extends Activity {
    // A name that is never looked up: every request to it is answered by the app.
    private static final String HOST = "khabri.invalid", HOME = "https://" + HOST + "/index.html";
    private static final String PUBLIC_PAGE = "https://claude.ai/artifact/QAYcabFzdGCPN5hBJAqJf7";
    private static final long OLD = 5 * 60_000;
    static volatile boolean front;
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
        if (code == 3 && Popup.allowed(this)) {
            Alerts.sample(this);
            if (web != null) load();
        }
    }

    private void start() {
        if (web != null || isFinishing()) return;
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        web.addJavascriptInterface(new Page(), "App");
        web.setWebViewClient(new Client());
        setContentView(web);
        load();
        Troubles.show(this);
        SharedPreferences p = Alerts.prefs(this);
        if (!p.getBoolean("popup asked", false) && !Popup.allowed(this)) {
            p.edit().putBoolean("popup asked", true).apply();
            askPopup();
        }
    }

    private void askPopup() {
        boolean hi = Alerts.hindi(this);
        new AlertDialog.Builder(this)
            .setTitle(hi ? "नया शेयर आने पर पॉप-अप देखें?" : "Show a pop-up for new stocks?")
            .setMessage(hi ? "नया शेयर जुड़ने पर स्क्रीन पर खबरी का पॉप-अप आएगा, चाहे कोई और ऐप खुला हो। अगली स्क्रीन पर Khabri चुनें और अनुमति चालू करें।"
                : "When a new stock is added, a Khabri pop-up will appear on the screen, even while another app is open. On the next screen, choose Khabri and turn the permission on.")
            .setPositiveButton(hi ? "चालू करें" : "Turn on", (d, i) -> {
                try {
                    startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())), 3);
                } catch (ActivityNotFoundException | SecurityException notOnThisPhone) { }
            })
            .setNegativeButton(hi ? "अभी नहीं" : "Not now", null).show();
    }

    @Override protected void onResume() {
        super.onResume();
        front = true;
    }

    @Override protected void onPause() {
        front = false;
        super.onPause();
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

    /** What the page can tell the app: only the language. Alerts use it, and the app opens in it next time. */
    final class Page {
        @JavascriptInterface public void lang(String l) {
            if ("hi".equals(l) || "en".equals(l)) Alerts.prefs(MainActivity.this).edit().putString("lang", l).commit();
        }
    }

    private final class Client extends WebViewClient {
        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (!HOST.equals(u.getHost())) return null;
            try {
                if ("/index.html".equals(u.getPath())) return answer("text/html", dress(Feed.saved(MainActivity.this, Feed.PAGE)));
                if ("/data.json".equals(u.getPath())) {
                    byte[] b = Feed.newest(MainActivity.this, Feed.DATA);
                    // They are looking at the list now, so these need no alert later.
                    Alerts.compare(MainActivity.this, b, false);
                    return answer("application/json", b);
                }
            } catch (IOException | JSONException e) { }
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, new ByteArrayInputStream(new byte[0]));
        }

        /** The app's own top of the page: the pop-up's blue, with खबरी as the logo. Also reports the chosen language. */
        private byte[] dress(byte[] page) {
            return new String(page, StandardCharsets.UTF_8).replace("</head>", "<style>"
                + "header{background:linear-gradient(#2f63ff,#0b2fb8);color:#fff;border:0;padding-top:18px;padding-bottom:20px}"
                + "header h1{font-size:0;line-height:1.3}header h1::after{content:'खबरी';font:700 40px/1.3 sans-serif}"
                + "header .lang{border-color:#fff}header .lang button{background:transparent;color:#fff}"
                + "header .lang button[aria-pressed=true]{background:#fff;color:#1240e0}"
                + "header nav button,header nav select,header #again{border-color:#fff}header nav button:disabled{opacity:.55}"
                + "header :focus-visible{outline-color:#fff}#stale{background:#0b0d14}</style>"
                + "<script>new MutationObserver(()=>App.lang(document.documentElement.lang)).observe(document.documentElement,{attributes:true,attributeFilter:['lang']})</script></head>").getBytes(StandardCharsets.UTF_8);
        }

        private WebResourceResponse answer(String type, byte[] b) {
            return new WebResourceResponse(type, "utf-8", new ByteArrayInputStream(b));
        }

        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (HOST.equals(u.getHost())) {
                if (!"/popup".equals(u.getPath())) return false;
                if (Popup.allowed(MainActivity.this)) Alerts.sample(MainActivity.this); else askPopup();
                return true;
            }
            if (u.toString().startsWith(PUBLIC_PAGE)) load();
            else if ("https".equals(u.getScheme())) open(new Intent(Intent.ACTION_VIEW, u));
            return true;
        }

        /** Shows which version of the app this is, at the bottom of the page. */
        @Override public void onPageFinished(WebView v, String url) {
            boolean on = Popup.allowed(MainActivity.this);
            v.evaluateJavascript("(()=>{const f=document.querySelector('footer');if(!f||document.getElementById('appv'))return;"
                + "const p=document.createElement('p'),a=document.createElement('a');p.id='appv';a.href='/popup';a.className='go';"
                + "const w=()=>{a.textContent=document.documentElement.lang=='hi'?'" + (on ? "पॉप-अप का नमूना देखें" : "नए शेयर का पॉप-अप चालू करें")
                + "':'" + (on ? "See a sample pop-up" : "Turn on pop-ups for new stocks") + "'};w();"
                + "new MutationObserver(w).observe(document.documentElement,{attributes:true,attributeFilter:['lang']});"
                + "p.append('Khabri app " + version() + " · ',a);f.append(p)})()", null);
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
    }
}
