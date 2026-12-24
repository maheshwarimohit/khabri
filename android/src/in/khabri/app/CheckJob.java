package in.khabri.app;

import android.app.job.JobParameters;
import android.app.job.JobService;

public final class CheckJob extends JobService {
    @Override public boolean onStartJob(JobParameters p) {
        new Thread(() -> {
            try { Alerts.check(this); } catch (Exception nextTime) { }
            Alerts.schedule(this);
            jobFinished(p, false);
        }).start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) { return false; }
}
