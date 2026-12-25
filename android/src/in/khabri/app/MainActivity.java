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
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;

public final class MainActivity extends Activity {
    // A name that is never looked up: every request to it is answered by the app.
    private static final String HOST = "khabri.invalid", HOME = "https://" + HOST + "/index.html";
    private static final String PUBLIC_PAGE = "https://claude.ai/artifact/QAYcabFzdGCPN5hBJAqJf7";
    private static final long OLD = 5 * 60_000, PAGE_WAIT = 3_000;
    static volatile boolean front;
    private static WeakReference<MainActivity> current = new WeakReference<>(null);
    private WebView web;
    private long loaded;
    private boolean menu, askedForPopup;
    private volatile String agent; // this phone's own browser name: NSE does not answer without one
    private Object back; // an OnBackInvokedCallback, which older Android versions don't have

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
        if (code == 3 && askedForPopup && Popup.allowed(this)) Alerts.sample(this);
    }

    private void start() {
        if (web != null || isFinishing()) return;
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.getSettings().setAllowFileAccess(false);
        agent = web.getSettings().getUserAgentString();
        Alerts.prefs(this).edit().putString("agent", agent).apply(); // for checks while the app is closed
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
            .setPositiveButton(hi ? "चालू करें" : "Turn on", (d, i) -> popupSettings())
            .setNegativeButton(hi ? "अभी नहीं" : "Not now", null).show();
    }

    private void popupSettings() {
        askedForPopup = !Popup.allowed(this);
        try {
            startActivityForResult(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())), 3);
        } catch (ActivityNotFoundException | SecurityException notOnThisPhone) { }
    }

    private void checkNow() {
        new Thread(() -> {
            String say;
            boolean hi = Alerts.hindi(this);
            try {
                Updater.check(this);
                say = Updater.ready(this) ? null : hi ? "आपके पास सबसे नया वर्शन है।" : "You have the newest version.";
            } catch (IOException e) {
                say = hi ? "जाँच नहीं हो पाई। इंटरनेट देखें और फिर कोशिश करें।" : "Could not check. Look at your internet connection and try again.";
            }
            String told = say;
            runOnUiThread(() -> {
                if (told != null) Toast.makeText(this, told, Toast.LENGTH_LONG).show();
                else if (web != null) web.scrollTo(0, 0); // to the update bar
            });
            showUpdate();
        }).start();
    }

    /** While the menu or the starred list is open, the phone's Back button closes it instead of leaving the app. */
    private void menuOpen(boolean open) {
        if (menu == open) return;
        menu = open;
        if (Build.VERSION.SDK_INT < 33) return;
        if (back == null) back = (OnBackInvokedCallback) this::closeMenu;
        OnBackInvokedDispatcher d = getOnBackInvokedDispatcher();
        if (open) d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, (OnBackInvokedCallback) back);
        else d.unregisterOnBackInvokedCallback((OnBackInvokedCallback) back);
    }

    private void closeMenu() {
        if (web != null) web.evaluateJavascript("window.khabriBack&&khabriBack()", null);
    }

    @Override public void onBackPressed() {
        if (menu) closeMenu(); else super.onBackPressed();
    }

    @Override protected void onResume() {
        super.onResume();
        front = true;
        if (web != null) web.evaluateJavascript("window.khabriPopup&&khabriPopup(" + Popup.allowed(this) + ")", null);
    }

    @Override protected void onPause() {
        front = false;
        super.onPause();
    }

    /** After an alert about one share, that share. Used once. */
    private String share() {
        if (!getIntent().getBooleanExtra("alert", false)) return null;
        getIntent().removeExtra("alert");
        String share = getIntent().getStringExtra("share");
        return share == null || share.isEmpty() ? null : share;
    }

    private void load() {
        loaded = System.currentTimeMillis();
        // A different address each time, so that a # change alone never skips the reload.
        String share = share();
        web.loadUrl(HOME + "?" + loaded + (share == null ? "" : "&share=" + Uri.encode(share)) + "#" + (Alerts.hindi(this) ? "hi" : "en"));
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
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

    /** What the page can tell the app. */
    final class Page {
        @JavascriptInterface public void menu(boolean open) { runOnUiThread(() -> menuOpen(open)); }

        /** The starred stories, as the page saved them. */
        @JavascriptInterface public String stars() {
            try { return new String(Feed.saved(MainActivity.this, Feed.STARS), StandardCharsets.UTF_8); }
            catch (IOException noneYet) { return "{}"; }
        }

        @JavascriptInterface public boolean saveStars(String json) {
            try { Feed.save(MainActivity.this, Feed.STARS, json.getBytes(StandardCharsets.UTF_8)); return true; }
            catch (IOException notSaved) { return false; }
        }

        /** My shares: see Mine. */
        @JavascriptInterface public String mine() { return Mine.all(MainActivity.this).toString(); }

        @JavascriptInterface public boolean setMine(String symbol, String name, String series, boolean on) {
            try { Mine.set(MainActivity.this, symbol, name, series, on); return true; }
            catch (IOException | JSONException notSaved) { return false; }
        }

        /** The shares this phone asked about and has no answer for yet: see Asks. */
        @JavascriptInterface public String asks() { return Asks.all(MainActivity.this).toString(); }

        /** Returns false if it could not be saved. Sending happens after this; the page hears when it is done. */
        @JavascriptInterface public boolean ask(String symbol, String name) {
            try { Asks.add(MainActivity.this, symbol, name); } catch (IOException | JSONException e) { return false; }
            new Thread(() -> {
                Asks.send(MainActivity.this);
                runOnUiThread(() -> { if (web != null) web.evaluateJavascript("window.khabriAsked&&khabriAsked()", null); });
            }).start();
            return true;
        }

        /** Alerts use this language too, and the app opens in it next time. */
        @JavascriptInterface public void lang(String l) {
            if ("hi".equals(l) || "en".equals(l)) Alerts.prefs(MainActivity.this).edit().putString("lang", l).commit();
        }
    }

    private final class Client extends WebViewClient {
        @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (!HOST.equals(u.getHost())) return null;
            try {
                if ("/index.html".equals(u.getPath())) return answer("text/html", dress(Feed.newest(MainActivity.this, Feed.PAGE, PAGE_WAIT)));
                if ("/data.json".equals(u.getPath())) {
                    byte[] b = Feed.newest(MainActivity.this, Feed.DATA);
                    // They are looking at the list now, so these need no alert later.
                    Alerts.compare(MainActivity.this, b, false);
                    return answer("application/json", b);
                }
                if ("/shares.json".equals(u.getPath())) return answer("application/json", Feed.newest(MainActivity.this, Feed.SHARES, PAGE_WAIT));
                if ("/nse".equals(u.getPath())) {
                    String url = String.valueOf(u.getQueryParameter("u"));
                    if (Feed.nse(url)) return answer("text/plain", Feed.fetch(url, agent, 15_000));
                }
            } catch (IOException | JSONException e) { }
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not found", null, new ByteArrayInputStream(new byte[0]));
        }

        /** Adds the app's own header, menu and update bar (dress.html) to the page. */
        private byte[] dress(byte[] page) throws IOException {
            String extra = new String(Feed.asset(MainActivity.this, "dress.html"), StandardCharsets.UTF_8)
                .replace("/*VERSION*/", version()).replace("/*POPUP*/false", String.valueOf(Popup.allowed(MainActivity.this)));
            return new String(page, StandardCharsets.UTF_8).replace("</head>", extra).getBytes(StandardCharsets.UTF_8);
        }

        private WebResourceResponse answer(String type, byte[] b) {
            return new WebResourceResponse(type, "utf-8", new ByteArrayInputStream(b));
        }

        @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
            Uri u = r.getUrl();
            if (HOST.equals(u.getHost())) {
                switch (String.valueOf(u.getPath())) {
                    case "/update": update(); return true;
                    case "/check": checkNow(); return true;
                    case "/popup": if (Popup.allowed(MainActivity.this)) Alerts.sample(MainActivity.this); else askPopup(); return true;
                    case "/popups": if (Popup.allowed(MainActivity.this)) popupSettings(); else askPopup(); return true;
                    case "/alerts":
                        open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
                        return true;
                    default: return false;
                }
            }
            if (u.toString().startsWith(PUBLIC_PAGE)) load();
            else if ("https".equals(u.getScheme())) open(new Intent(Intent.ACTION_VIEW, u));
            return true;
        }

        @Override public void onPageFinished(WebView v, String url) {
            menuOpen(false);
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
