package id.web.channeliyan.everwyn;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** Looks for news now and then, for phones and set-ups where Firebase does not bring them. */
public class Look extends JobService {
    @Override
    public boolean onStartJob(JobParameters p) {
        new Thread(() -> { boolean ok = Bells.look(getApplicationContext()); jobFinished(p, !ok); }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters p) { return true; }
}
