package in.khabri.app;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;

public final class MainActivity extends Activity {
    // A name that is never looked up: every request to it is answered by the app.
    private static final String HOST = "khabri.invalid", HOME = "https://" + HOST + "/index.html";
    private static final String PUBLIC_PAGE = "https://claude.ai/artifact/QAYcabFzdGCPN5hBJAqJf7";
    private static final long OLD = 5 * 60_000;
    static volatile boolean front;
    private static WeakReference<MainActivity> current = new WeakReference<>(null);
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
        if (code == 4 && getPackageManager().canRequestPackageInstalls()) update();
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
        setContentView(frame());
        load();
        current = new WeakReference<>(this);
        Alerts.clearUpdated(this);
        new Thread(() -> {
            try { Updater.check(this); } catch (IOException nextTime) { }
            showUpdate();
        }).start();
        Troubles.show(this);
        SharedPreferences p = Alerts.prefs(this);
        if (!p.getBoolean("popup asked", false) && !Popup.allowed(this)) {
            p.edit().putBoolean("popup asked", true).apply();
            askPopup();
        }
    }

    /** The page between the phone's own bars: blue above it, white below. */
    private View frame() {
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(LinearLayout.VERTICAL);
        View top = new View(this), bottom = new View(this);
        top.setBackgroundColor(0xFF2F63FF);
        all.addView(top, new LinearLayout.LayoutParams(MATCH_PARENT, 0));
        all.addView(web, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        all.addView(bottom, new LinearLayout.LayoutParams(MATCH_PARENT, 0));
        if (Build.VERSION.SDK_INT >= 30) {
            all.setOnApplyWindowInsetsListener((v, w) -> {
                Insets i = w.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                top.getLayoutParams().height = i.top;
                bottom.getLayoutParams().height = i.bottom;
                v.setPadding(i.left, 0, i.right, 0);
                v.requestLayout();
                return WindowInsets.CONSUMED;
            });
        }
        return all;
    }

    /** Puts the page's update bar in the right state. Can be called from any thread. */
    static void showUpdate() {
        MainActivity a = current.get();
        if (a != null) a.runOnUiThread(() -> a.bar(Updater.ready(a) ? "ready" : ""));
    }

    private void bar(String state) {
        if (web != null) web.evaluateJavascript("window.khabriUpdate&&khabriUpdate('" + state + "')", null);
    }

    private void update() {
        if (!getPackageManager().canRequestPackageInstalls()) {
            boolean hi = Alerts.hindi(this);
            new AlertDialog.Builder(this)
                .setTitle(hi ? "अपडेट की अनुमति दें" : "Allow updates")
                .setMessage(hi ? "यह सिर्फ एक बार करना है। अगली स्क्रीन पर स्विच चालू करें, फिर वापस आएँ।"
                    : "You need to do this only once. Turn on the switch on the next screen, then come back.")
                .setPositiveButton(hi ? "आगे बढ़ें" : "Continue", (d, i) -> {
                    try {
                        startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())), 4);
                    } catch (ActivityNotFoundException | SecurityException notOnThisPhone) { Updater.failed(this, "settings"); }
                })
                .setNegativeButton(hi ? "अभी नहीं" : "Not now", null).show();
            return;
        }
        bar("loading");
        new Thread(() -> {
            try {
                Updater.install(getApplicationContext());
            } catch (IOException | RuntimeException e) {
                runOnUiThread(() -> Updater.failed(getApplicationContext(), "download"));
            }
        }).start();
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
                + "header :focus-visible{outline-color:#fff}#stale{background:#0b0d14}"
                + "#update{background:#e8edfd;display:flex;flex-wrap:wrap;gap:10px 16px;align-items:center;justify-content:space-between;padding-block:12px;font-weight:600}"
                + "#update a{background:#1240e0;color:#fff;text-decoration:none;border-radius:8px;min-height:48px;padding:0 22px;display:inline-flex;align-items:center}</style>"
                + "<script>new MutationObserver(()=>App.lang(document.documentElement.lang)).observe(document.documentElement,{attributes:true,attributeFilter:['lang']});"
                + "function khabriUpdate(s){let b=document.getElementById('update');if(b)b.remove();if(!s)return;const w={ready:['New version of Khabri is ready','नया वर्शन आ गया है'],loading:['Updating. Please wait…','अपडेट हो रहा है। थोड़ा रुकें…']}[s];"
                + "b=document.createElement('div');b.id='update';b.className='band';b.setAttribute('role','status');const p=document.createElement('p'),a=document.createElement('a');a.href='/update';b.append(p);if(s=='ready')b.append(a);"
                + "const t=()=>{const h=document.documentElement.lang=='hi'?1:0;p.textContent=w[h];a.textContent=['Update','अपडेट करें'][h]};t();"
                + "new MutationObserver(t).observe(document.documentElement,{attributes:true,attributeFilter:['lang']});document.querySelector('header').after(b)}</script></head>").getBytes(StandardCharsets.UTF_8);
        }

        private WebResourceResponse answer(String type, byte[] b) {
            return new WebResourceResponse(type, "utf-8", new ByteArrayInputStream(b));
        }

        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (HOST.equals(u.getHost())) {
                if ("/update".equals(u.getPath())) {
                    update();
                    return true;
                }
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
            showUpdate();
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
