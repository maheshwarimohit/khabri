package in.khabri.app;

import android.app.NotificationManager;
import android.content.Context;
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
import android.view.ViewGroup.LayoutParams;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.HashMap;
import java.util.Map;

/**
 * A square with only the word खबरी and two buttons, open and close, over whatever is on the screen.
 * The notification names the stock. Needs "display over other apps".
 */
final class Popup {
    // Used on the main thread only.
    private static final Map<Integer, String> notes = new HashMap<>();
    private static FrameLayout shade;

    private Popup() {}

    static boolean allowed(Context c) { return Settings.canDrawOverlays(c); }

    /** covers: the notifications this stands for, each with the share it opens, or "" for the list. */
    static void show(Context context, Map<Integer, String> covers) {
        Context c = context.getApplicationContext();
        if (!allowed(c)) return;
        Map<Integer, String> copy = new HashMap<>(covers);
        new Handler(Looper.getMainLooper()).post(() -> {
            notes.putAll(copy);
            if (shade != null) return;
            try {
                open(c);
            } catch (RuntimeException e) {
                close(c); // the ordinary notification is still there
            }
        });
    }

    private static void open(Context c) {
        shade = new FrameLayout(c);
        shade.setBackgroundColor(0x80060A1C);
        shade.setOnClickListener(v -> close(c));
        LinearLayout card = card(c);
        shade.addView(card, new FrameLayout.LayoutParams(dp(c, 288), dp(c, 264), Gravity.CENTER));
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT);
        c.getSystemService(WindowManager.class).addView(shade, p);
        shade.setAlpha(0f);
        shade.animate().alpha(1f).setDuration(160);
        card.setScaleX(.6f);
        card.setScaleY(.6f);
        card.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(new OvershootInterpolator(1.6f));
    }

    private static void close(Context c) {
        FrameLayout old = shade;
        shade = null;
        notes.clear();
        if (old != null && old.isAttachedToWindow()) c.getSystemService(WindowManager.class).removeView(old);
    }

    private static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable blue = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {0xFF2F63FF, 0xFF0B2FB8});
        blue.setCornerRadius(dp(c, 40));
        card.setBackground(blue);
        card.setElevation(dp(c, 18));
        card.setPadding(dp(c, 20), dp(c, 20), dp(c, 20), dp(c, 20));
        card.setClickable(true); // a touch between the buttons does nothing

        TextView word = text(c, "खबरी", 62, Color.WHITE);
        card.addView(word, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout row = new LinearLayout(c);
        TextView go = button(c, "खोलें", Color.WHITE, 0xFF1240E0), no = button(c, "बंद करें", 0x33FFFFFF, Color.WHITE);
        go.setOnClickListener(v -> {
            // Opens the list if there is a new stock in it, else one share. Clears only the alerts for what it opens.
            String share = notes.isEmpty() || notes.containsValue("") ? "" : notes.values().iterator().next();
            for (Map.Entry<Integer, String> n : notes.entrySet())
                if (n.getValue().equals(share)) c.getSystemService(NotificationManager.class).cancel(n.getKey());
            close(c);
            c.startActivity(Alerts.openApp(c, share));
        });
        no.setOnClickListener(v -> close(c));
        row.addView(go, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
        LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
        second.setMarginStart(dp(c, 12));
        row.addView(no, second);
        card.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(c, 60)));
        return card;
    }

    private static TextView button(Context c, String s, int back, int ink) {
        TextView t = text(c, s, 21, ink);
        GradientDrawable d = new GradientDrawable();
        d.setColor(back);
        d.setCornerRadius(dp(c, 22));
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x401240E0), d, null));
        return t;
    }

    /** Sized in dp, not sp: the square does not grow, so large-text settings must not push the word out of it. */
    private static TextView text(Context c, String s, int size, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private static int dp(Context c, int n) { return Math.round(n * c.getResources().getDisplayMetrics().density); }
}
