package id.web.channeliyan.everwyn;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import org.json.JSONException;
import org.json.JSONObject;

/** A notice that Firebase brought. The message holds only data, so the app itself draws the notification. */
public class Push extends FirebaseMessagingService {
    @Override
    public void onMessageReceived(RemoteMessage m) {
        String n = m.getData().get("n");
        if (n == null) return;
        try { Bells.arrived(this, new JSONObject(n)); } catch (JSONException ignored) { /* not one of ours */ }
    }

    @Override
    public void onNewToken(String token) { Bells.wake(getApplicationContext()); }
}
