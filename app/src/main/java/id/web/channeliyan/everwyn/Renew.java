package id.web.channeliyan.everwyn;

import android.app.Activity;

import com.google.android.play.core.appupdate.AppUpdateInfo;
import com.google.android.play.core.appupdate.AppUpdateManager;
import com.google.android.play.core.appupdate.AppUpdateManagerFactory;
import com.google.android.play.core.appupdate.AppUpdateOptions;
import com.google.android.play.core.install.InstallStateUpdatedListener;
import com.google.android.play.core.install.model.AppUpdateType;
import com.google.android.play.core.install.model.InstallStatus;
import com.google.android.play.core.install.model.UpdateAvailability;

/**
 * Updates of the app itself, through Google Play and over the game. Google only offers what this player may really get, for
 * example in a closed test, so nobody is sent to a version that does not exist for them.
 */
final class Renew {
    interface Tell { void say(String what, int percent); }

    private final Activity activity;
    private final Tell tell;
    private final AppUpdateManager manager;
    private boolean listening;
    private final InstallStateUpdatedListener progress = s -> {
        if (s.installStatus() == InstallStatus.DOWNLOADING) say("load", s.totalBytesToDownload() > 0 ? (int) (s.bytesDownloaded() * 100 / s.totalBytesToDownload()) : 0);
        else if (s.installStatus() == InstallStatus.DOWNLOADED) say("ready", 100);
        else if (s.installStatus() == InstallStatus.FAILED) say("failed", 0);
        else if (s.installStatus() == InstallStatus.CANCELED) say("later", 0);
    };

    Renew(Activity a, Tell t) { activity = a; tell = t; manager = "play".equals(BuildConfig.STORE) ? AppUpdateManagerFactory.create(a) : null; }

    private void say(String what, int n) { activity.runOnUiThread(() -> tell.say(what, n)); }

    void go(String mode) {
        if (manager == null) { say("none", 0); return; }
        if ("finish".equals(mode)) { manager.completeUpdate(); return; }
        manager.getAppUpdateInfo().addOnSuccessListener(i -> with(i, mode)).addOnFailureListener(e -> say("none", 0)); // not from the Play Store, or no connection
    }

    private void with(AppUpdateInfo i, String mode) {
        if (i.installStatus() == InstallStatus.DOWNLOADED) { say("ready", 100); return; }
        boolean there = i.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE || i.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS;
        if (!there) { say("newest", 0); return; }
        if ("look".equals(mode)) { say("there", 0); return; }
        int type = "immediate".equals(mode) && i.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) ? AppUpdateType.IMMEDIATE : AppUpdateType.FLEXIBLE;
        if (!i.isUpdateTypeAllowed(type)) { say("store", 0); return; }
        if (type == AppUpdateType.FLEXIBLE && !listening) { manager.registerListener(progress); listening = true; }
        manager.startUpdateFlow(i, activity, AppUpdateOptions.newBuilder(type).build()).addOnSuccessListener(r -> { if (r != Activity.RESULT_OK) say("later", 0); }).addOnFailureListener(e -> say("store", 0));
    }
}
