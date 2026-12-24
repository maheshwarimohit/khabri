package in.khabri.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class CheckAlarm extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        Alerts.schedule(c);
        PendingResult r = goAsync();
        new Thread(() -> {
            try { Alerts.check(c); } catch (Exception nextTime) { } finally { r.finish(); }
        }).start();
    }
}
