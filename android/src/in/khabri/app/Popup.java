package in.khabri.app;

import android.animation.TimeInterpolator;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/** A card over whatever is on the screen, one new stock at a time. Needs "display over other apps". */
final class Popup {
    private static final int BLUE = 0xFF1240E0, INK = 0xFF0B0D14, SOFT = 0xFF50566A;
    private static final TimeInterpolator EASE = new DecelerateInterpolator(2f);
    // Used on the main thread only.
    private static final List<JSONObject> queue = new ArrayList<>();
    private static FrameLayout shade;
    private static int at;

    private Popup() {}

    static boolean allowed(Context c) { return Settings.canDrawOverlays(c); }

    static void show(Context context, List<JSONObject> stocks) {
        Context c = context.getApplicationContext();
        if (stocks.isEmpty() || !allowed(c)) return;
        List<JSONObject> copy = new ArrayList<>(stocks);
        new Handler(Looper.getMainLooper()).post(() -> {
            queue.addAll(copy);
            try {
                if (shade == null) open(c); else draw(c, false);
            } catch (RuntimeException | JSONException e) {
                close(c); // the ordinary notification is still there
            }
        });
    }

    private static void open(Context c) throws JSONException {
        at = 0;
        shade = new FrameLayout(c);
        shade.setBackgroundColor(0x99060A1C);
        shade.setOnClickListener(v -> close(c));
        draw(c, true);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        c.getSystemService(WindowManager.class).addView(shade, p);
        shade.setAlpha(0f);
        shade.animate().alpha(1f).setDuration(180);
    }

    private static void close(Context c) {
        FrameLayout old = shade;
        shade = null;
        queue.clear();
        if (old != null && old.isAttachedToWindow()) c.getSystemService(WindowManager.class).removeView(old);
    }

    private static void draw(Context c, boolean arrive) throws JSONException {
        shade.removeAllViews();
        View card = card(c, queue.get(at), at, queue.size());
        int side = dp(c, 20), width = Math.min(c.getResources().getDisplayMetrics().widthPixels - 2 * side, dp(c, 400));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(width, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        p.setMargins(0, dp(c, 32), 0, dp(c, 32));
        shade.addView(card, p);
        if (arrive) {
            card.setTranslationY(dp(c, 70));
            card.setScaleX(.94f);
            card.setScaleY(.94f);
            card.animate().translationY(0).scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(EASE);
        }
    }

    static View card(Context c, JSONObject s, int index, int count) throws JSONException {
        boolean hi = Alerts.hindi(c);
        JSONObject w = hi && s.has("hi") ? s.getJSONObject("hi") : s;
        boolean last = index >= count - 1;

        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(c, 20), dp(c, 6), dp(c, 6), dp(c, 6));
        top.setBackgroundColor(BLUE);
        ImageView mark = new ImageView(c);
        mark.setImageResource(R.drawable.note);
        top.addView(mark, new LinearLayout.LayoutParams(dp(c, 26), dp(c, 26)));
        TextView label = text(c, (hi ? "नया शेयर" : "New stock") + (count > 1 ? "  " + (index + 1) + "/" + count : ""), 17, Color.WHITE, true);
        label.setPadding(dp(c, 12), 0, 0, 0);
        top.addView(label, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        TextView x = text(c, "✕", 20, Color.WHITE, false);
        x.setGravity(Gravity.CENTER);
        x.setContentDescription(hi ? "बंद करें" : "Close");
        x.setOnClickListener(v -> close(c));
        top.addView(x, new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        box.addView(top);

        LinearLayout body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(c, 22), dp(c, 20), dp(c, 22), dp(c, 18));
        body.addView(text(c, s.getString("name"), 23, INK, true));
        add(c, body, text(c, w.getString("news"), 18, INK, false), 6);
        add(c, body, text(c, w.getString("amount"), 30, BLUE, true), 14);
        add(c, body, text(c, w.getString("amount_note"), 16, SOFT, false), 2);

        LinearLayout row = new LinearLayout(c);
        TextView go = button(c, hi ? "खबरी खोलें" : "Open Khabri", true);
        go.setOnClickListener(v -> {
            for (JSONObject q : queue) c.getSystemService(NotificationManager.class).cancel(Alerts.id(q));
            close(c);
            c.startActivity(Alerts.openApp(c));
        });
        TextView next = button(c, last ? (hi ? "बंद करें" : "Close") : (hi ? "अगला शेयर" : "Next stock"), false);
        next.setOnClickListener(v -> {
            if (at >= queue.size() - 1) { close(c); return; }
            at++;
            try { draw(c, false); } catch (JSONException e) { close(c); }
        });
        LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1), b = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
        b.setMarginStart(dp(c, 10));
        row.addView(go, a);
        row.addView(next, b);
        add(c, body, row, 22);
        box.addView(body);

        ScrollView card = new ScrollView(c); // scrolls if the phone uses very large text
        card.setBackground(round(c, Color.WHITE, 22));
        card.setClipToOutline(true);
        card.setElevation(dp(c, 16));
        card.setClickable(true);
        card.setVerticalScrollBarEnabled(false);
        card.addView(box);
        return card;
    }

    private static void add(Context c, LinearLayout to, View v, int gap) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(c, gap);
        to.addView(v, p);
    }

    private static TextView text(Context c, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return t;
    }

    private static TextView button(Context c, String s, boolean main) {
        TextView t = text(c, s, 16, main ? Color.WHITE : BLUE, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 50));
        t.setPadding(dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 8));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(main ? 0x40FFFFFF : 0x301240E0), round(c, main ? BLUE : 0xFFE8EDFD, 14), null));
        return t;
    }

    private static GradientDrawable round(Context c, int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        return d;
    }

    private static int dp(Context c, int n) { return Math.round(n * c.getResources().getDisplayMetrics().density); }
}
