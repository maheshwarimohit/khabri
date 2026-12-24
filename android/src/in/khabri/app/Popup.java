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
import android.widget.TextView;
import java.util.HashSet;
import java.util.Set;

/**
 * A square with only the word खबरी, over whatever is on the screen. Touching it opens the app.
 * The notification names the stock. Needs "display over other apps".
 */
final class Popup {
    // Used on the main thread only.
    private static final Set<Integer> notes = new HashSet<>();
    private static FrameLayout shade;

    private Popup() {}

    static boolean allowed(Context c) { return Settings.canDrawOverlays(c); }

    /** noteIds: the notifications this stands for. They are cleared if the person opens the app from here. */
    static void show(Context context, Set<Integer> noteIds) {
        Context c = context.getApplicationContext();
        if (!allowed(c)) return;
        Set<Integer> ids = new HashSet<>(noteIds);
        new Handler(Looper.getMainLooper()).post(() -> {
            notes.addAll(ids);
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
        FrameLayout card = card(c);
        shade.addView(card, new FrameLayout.LayoutParams(dp(c, 232), dp(c, 232), Gravity.CENTER));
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

    private static FrameLayout card(Context c) {
        boolean hi = Alerts.hindi(c);
        FrameLayout card = new FrameLayout(c);
        GradientDrawable blue = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {0xFF2F63FF, 0xFF0B2FB8});
        blue.setCornerRadius(dp(c, 44));
        card.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), blue, null));
        card.setClipToOutline(true);
        card.setElevation(dp(c, 18));
        card.setContentDescription(hi ? "खबरी खोलें" : "Open Khabri");
        card.setOnClickListener(v -> {
            for (int id : notes) c.getSystemService(NotificationManager.class).cancel(id);
            close(c);
            c.startActivity(Alerts.openApp(c));
        });

        TextView word = text(c, "खबरी", 58);
        word.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        card.addView(word, new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        TextView x = text(c, "✕", 18);
        x.setAlpha(.85f);
        x.setContentDescription(hi ? "बंद करें" : "Close");
        x.setOnClickListener(v -> close(c));
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(dp(c, 52), dp(c, 52), Gravity.TOP | Gravity.END);
        corner.setMargins(0, dp(c, 8), dp(c, 8), 0);
        card.addView(x, corner);
        return card;
    }

    /** Sized in dp, not sp: the square does not grow, so large-text settings must not push the word out of it. */
    private static TextView text(Context c, String s, int size) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private static int dp(Context c, int n) { return Math.round(n * c.getResources().getDisplayMetrics().density); }
}
