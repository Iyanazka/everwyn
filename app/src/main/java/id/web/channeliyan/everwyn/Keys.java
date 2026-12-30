package id.web.channeliyan.everwyn;

import android.app.Activity;
import android.os.CancellationSignal;

import androidx.credentials.CreateCredentialResponse;
import androidx.credentials.CreatePublicKeyCredentialRequest;
import androidx.credentials.CreatePublicKeyCredentialResponse;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.GetPublicKeyCredentialOption;
import androidx.credentials.PublicKeyCredential;
import androidx.credentials.exceptions.CreateCredentialCancellationException;
import androidx.credentials.exceptions.CreateCredentialException;
import androidx.credentials.exceptions.CreateCredentialProviderConfigurationException;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException;
import androidx.credentials.exceptions.NoCredentialException;

import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;

import org.json.JSONObject;

/**
 * The phone's own sheets for a Google account and for passkeys (Credential Manager). They lie over the game; no browser opens.
 * What comes out is a signed answer that the page hands to the website. This class neither reads nor keeps it.
 */
final class Keys {
    interface Answer { void is(boolean ok, String text); }

    private Keys() { }

    private static java.util.concurrent.Executor main(Activity a) { return a::runOnUiThread; }

    static void ask(Activity a, String kind, String data, Answer out) {
        try {
            CredentialManager m = CredentialManager.create(a);
            if ("pknew".equals(kind)) { make(a, m, data, out); return; }
            if ("google".equals(kind)) {
                JSONObject j = new JSONObject(data); String client = j.getString("client"), nonce = j.getString("nonce");
                GetCredentialRequest button = new GetCredentialRequest.Builder().addCredentialOption(new GetSignInWithGoogleOption.Builder(client).setNonce(nonce).build()).build();
                // Some phones refuse the large window although an account is there. Then the small sheet with the accounts of the phone gets its turn.
                get(a, m, button, (ok, text) -> {
                    if (ok || "cancel".equals(text) || "offline".equals(text)) { out.is(ok, text); return; }
                    GetCredentialRequest sheet = new GetCredentialRequest.Builder().addCredentialOption(new GetGoogleIdOption.Builder().setServerClientId(client).setNonce(nonce).setFilterByAuthorizedAccounts(false).setAutoSelectEnabled(false).build()).build();
                    try { get(a, m, sheet, (ok2, text2) -> out.is(ok2, ok2 || "cancel".equals(text2) ? text2 : text)); } catch (RuntimeException e) { out.is(false, text); }
                });
            } else if ("pkget".equals(kind)) get(a, m, new GetCredentialRequest.Builder().addCredentialOption(new GetPublicKeyCredentialOption(data)).build(), out);
            else out.is(false, "other");
        } catch (Exception e) { out.is(false, "other"); }
    }

    private static void get(Activity a, CredentialManager m, GetCredentialRequest q, Answer out) {
        m.getCredentialAsync(a, q, new CancellationSignal(), main(a), new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
            @Override public void onResult(GetCredentialResponse r) {
                Credential c = r.getCredential(); String text = null;
                try {
                    if (c instanceof PublicKeyCredential) text = ((PublicKeyCredential) c).getAuthenticationResponseJson();
                    else if (c instanceof CustomCredential && GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(c.getType())) text = GoogleIdTokenCredential.createFrom(c.getData()).getIdToken();
                } catch (RuntimeException e) { text = null; }
                out.is(text != null, text != null ? text : "other");
            }
            @Override public void onError(GetCredentialException e) {
                android.util.Log.w("Everwyn", "No credential: " + e.getType() + " " + e.getMessage());
                out.is(false, e instanceof GetCredentialCancellationException ? cancelled(e.getMessage()) : e instanceof NoCredentialException ? "empty" : e instanceof GetCredentialProviderConfigurationException ? "old" : why(e.getType(), e.getMessage()));
            }
        });
    }

    private static void make(Activity a, CredentialManager m, String data, Answer out) {
        m.createCredentialAsync(a, new CreatePublicKeyCredentialRequest(data), new CancellationSignal(), main(a), new CredentialManagerCallback<CreateCredentialResponse, CreateCredentialException>() {
            @Override public void onResult(CreateCredentialResponse r) { if (r instanceof CreatePublicKeyCredentialResponse) out.is(true, ((CreatePublicKeyCredentialResponse) r).getRegistrationResponseJson()); else out.is(false, "other"); }
            @Override public void onError(CreateCredentialException e) { out.is(false, e instanceof CreateCredentialCancellationException ? "cancel" : e instanceof CreateCredentialProviderConfigurationException ? "old" : why(e.getType(), e.getMessage())); }
        });
    }

    /** Google reports an app that is missing in its console as if the player had closed the sheet: "[16] Account reauth failed." */
    private static String cancelled(String text) { return text != null && (text.contains("28444") || text.contains("[10]") || text.contains("[16]") || text.toLowerCase(java.util.Locale.ROOT).contains("reauth") || text.toLowerCase(java.util.Locale.ROOT).contains("developer console")) ? "setup" : "cancel"; }

    /** One short word for the page. The page has the sentences, in the player's language. */
    private static String why(String type, String message) {
        String t = (type + " " + message).toLowerCase(java.util.Locale.ROOT);
        if (t.contains("28444") || t.contains("developer console") || t.contains("security_error") || t.contains("securityerror") || t.contains("rp id") || t.contains("not allowed_error_rpid")) return "setup";
        if (t.contains("invalid_state") || t.contains("invalidstate")) return "have";
        if (t.contains("no_create_option") || t.contains("no create option") || t.contains("not_supported") || t.contains("constraint")) return "lock";
        if (t.contains("network") || t.contains("[7]")) return "offline";
        if (t.contains("not_allowed") || t.contains("notallowed") || t.contains("abort")) return "cancel";
        return "other";
    }
}
