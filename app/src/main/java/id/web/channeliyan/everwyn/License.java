package id.web.channeliyan.everwyn;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;

import com.android.vending.licensing.ILicenseResultListener;
import com.android.vending.licensing.ILicensingService;

/**
 * Asks Google Play Licensing one question. The answer is signed by Google for the website, which alone decides what it
 * means; nothing is judged here. A phone without Google Play, or without a connection, answers with code 257.
 */
final class License {
    interface Answer { void got(int code, String data, String signature); }

    static void ask(Context context, long nonce, Answer answer) {
        final Context app = context.getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        final boolean[] state = {false, false}; // answered, bound
        final ServiceConnection[] line = new ServiceConnection[1];
        final Answer once = (code, data, signature) -> main.post(() -> {
            if (state[0]) return;
            state[0] = true;
            if (state[1]) try { app.unbindService(line[0]); } catch (RuntimeException e) { /* it is gone already */ }
            answer.got(code, data == null ? "" : data, signature == null ? "" : signature);
        });
        line[0] = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder service) {
                try {
                    ILicensingService.Stub.asInterface(service).checkLicense(nonce, app.getPackageName(), new ILicenseResultListener.Stub() {
                        @Override public void verifyLicense(int code, String data, String signature) { once.got(code, data, signature); }
                    });
                } catch (RemoteException | RuntimeException e) { once.got(257, "", ""); }
            }
            @Override public void onServiceDisconnected(ComponentName name) { once.got(257, "", ""); }
        };
        try {
            Intent i = new Intent("com.android.vending.licensing.ILicensingService").setPackage("com.android.vending");
            state[1] = app.bindService(i, line[0], Context.BIND_AUTO_CREATE);
        } catch (RuntimeException e) { state[1] = false; }
        if (!state[1]) once.got(257, "", "");
        else main.postDelayed(() -> once.got(257, "", ""), 20000);
    }

    private License() {}
}
