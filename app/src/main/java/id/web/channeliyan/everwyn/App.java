package id.web.channeliyan.everwyn;

import android.app.Application;

/** Runs before anything else, also when only a notification wakes the app: Firebase has to know its project by then. */
public class App extends Application {
    @Override
    public void onCreate() { super.onCreate(); Bells.wake(this); }
}
