package id.web.channeliyan.everwyn;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

/** Shows the game, which is a folder of web files, and offers new versions of that folder when there are any. */
public class MainActivity extends Activity {
    private FrameLayout frame;
    private WebView web;
    private GameFiles files;
    private SiteLine line;
    private long lastCheck;
    private boolean updating;
    private Store store;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams p = getWindow().getAttributes();
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(p);
        }
        opened(getIntent());
        files = new GameFiles(this);
        frame = new FrameLayout(this);
        setContentView(frame);
        roomForKeyboard();
        try {
            openGame();
        } catch (RuntimeException e) { // no WebView on this device, or it is being updated right now
            askForWebView();
        }
    }

    /** The game fills the whole screen, so Android does not move it for the keyboard by itself. The page gets the space above it and keeps the field in sight. */
    private void roomForKeyboard() {
        if (Build.VERSION.SDK_INT >= 30) {
            frame.setOnApplyWindowInsetsListener((v, in) -> { room(in.getInsets(WindowInsets.Type.ime()).bottom); return new WindowInsets.Builder(in).setInsets(WindowInsets.Type.ime(), android.graphics.Insets.NONE).build(); }); // newer WebViews would make room a second time
        } else {
            frame.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                android.graphics.Rect seen = new android.graphics.Rect();
                frame.getWindowVisibleDisplayFrame(seen);
                int all = frame.getRootView().getHeight(), gone = all - seen.bottom;
                room(gone > all / 5 ? gone : 0); // less than that is a navigation bar
            });
        }
    }

    private void room(int below) { if (frame.getPaddingBottom() != below) frame.setPadding(0, 0, 0, below); }

    private void askForWebView() {
        if (isFinishing() || isDestroyed()) return;
        String name = "com.google.android.webview";
        if (Build.VERSION.SDK_INT >= 26) {
            PackageInfo p = WebView.getCurrentWebViewPackage();
            if (p != null && p.packageName.startsWith("com.")) name = p.packageName;
        }
        String id = name;
        new AlertDialog.Builder(this).setTitle(R.string.webview_title).setMessage(R.string.webview_old).setCancelable(false)
            .setPositiveButton(R.string.update_now, (d, w) -> { open("https://play.google.com/store/apps/details?id=" + id); finish(); })
            .setNegativeButton(R.string.close, (d, w) -> finish()).show();
    }

    private void openGame() {
        if (line != null) { line.close(); line = null; }
        if (web != null) { frame.removeView(web); web.destroy(); }
        web = new WebView(this);
        web.setBackgroundColor(0xFF14121C);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setLongClickable(true);
        web.setOnLongClickListener(v -> ((WebView) v).getHitTestResult().getType() != WebView.HitTestResult.EDIT_TEXT_TYPE); // no text selection while a button is held, but a code can be pasted into a field
        web.setHapticFeedbackEnabled(false);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        web.addJavascriptInterface(new Bridge(), "EverwynApp");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        frame.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        line = new SiteLine(this, frame, web);
        if (store != null) store.close();
        store = new Store(this, web);
        files.start();
        web.loadUrl(GameFiles.ORIGIN + "index.html" + (getIntent().getBooleanExtra("test", false) ? "?test=1" : ""));
    }

    private final class Client extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest r) {
            return files.owns(r.getUrl()) ? files.answer(r.getUrl()) : null;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest r) {
            if (files.owns(r.getUrl())) return false;
            open(r.getUrl().toString());
            return true;
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) { // the phone ran out of memory
            if (!isFinishing()) openGame();
            return true;
        }
    }

    /** What the page can call. It gives the page no access to the phone. */
    private final class Bridge {
        @JavascriptInterface
        public void ready() {
            files.confirm();
            runOnUiThread(() -> { if (web != null) web.postDelayed(MainActivity.this::checkForUpdate, 12_000); });
        }

        /** Which updates may arrive by themselves, as set on the admin page. */
        @JavascriptInterface
        public void ota(String mode) { if (mode != null && mode.matches("important|all|off")) getSharedPreferences("app", MODE_PRIVATE).edit().putString("ota", mode).apply(); }

        /** Where the bridge program is. It knows the way to updates as well, also when GitHub cannot be reached from this network. */
        @JavascriptInterface
        public void home(String bot) { if (bot != null && bot.length() < 300 && bot.matches("https://[A-Za-z0-9.-]+(:\\d+)?/[A-Za-z0-9._~/-]*")) getSharedPreferences("app", MODE_PRIVATE).edit().putString("bot", bot).apply(); }

        /** Fetches the newest game now. How it goes arrives in window.everwynUpdate(what, percent). */
        @JavascriptInterface
        public void update() { runOnUiThread(MainActivity.this::updateNow); }

        /** The button that closes the game on the page that asks for an update. */
        @JavascriptInterface
        public void leave() { runOnUiThread(MainActivity.this::finishAndRemoveTask); }

        /** Shows the version that has already been fetched. */
        @JavascriptInterface
        public void restart() { runOnUiThread(() -> { if (!updating && files.waiting() > files.build()) openGame(); }); }

        /** The page found out that this WebView cannot run the game. */
        @JavascriptInterface
        public void old() { runOnUiThread(MainActivity.this::askForWebView); }

        /** Sends a message to the game's own website. The answer arrives in window.everwynLine(id, status, text). */
        @JavascriptInterface
        public void ask(int id, String site, String file, String body) { runOnUiThread(() -> { if (line != null) line.ask(id, site, file, body); }); }

        @JavascriptInterface
        public String shell() { return String.valueOf(BuildConfig.SHELL); }

        /** "play" in the version for Google Play, which has its own rules for updates and donations. */
        @JavascriptInterface
        public String store() { return BuildConfig.STORE; }

        /** Google Play Billing, in the Play Store version only. The page passes a scrambled account id. */
        @JavascriptInterface
        public void buy(String product, String account) { if (store != null && product != null && account != null && product.matches("[a-z0-9_.]{1,60}") && account.matches("[a-f0-9]{8,64}")) store.buy(product, account); }

        /** A reward ad. kind is "gacha" or "free"; the shop server learns from AdMob that it was watched. */
        @JavascriptInterface
        public void showAd(String kind, String account) { if (store != null && ("gacha".equals(kind) || "free".equals(kind) || kind != null && kind.matches("item:[a-z0-9_]{2,60}")) && account != null && account.matches("[A-Za-z0-9_-]{1,40}")) store.show(kind, account); }

        @JavascriptInterface
        public boolean adReady() { return store != null && store.adReady(); }

        /** Puts a photo of the game into the phone's gallery. The answer arrives in window.everwynSaved(ok). */
        @JavascriptInterface
        public void savePicture(String name, String base64) {
            if (name == null || base64 == null || !name.matches("[A-Za-z0-9._-]{1,80}\\.(png|webp|jpg)") || base64.length() > 60_000_000) { saved(false); return; }
            byte[] b;
            try { b = android.util.Base64.decode(base64, android.util.Base64.DEFAULT); } catch (IllegalArgumentException e) { saved(false); return; }
            runOnUiThread(() -> keepPicture(name, b));
        }

        /** The phone's own list of apps to send a link with. */
        @JavascriptInterface
        public void share(String text, String url) {
            if (text == null || url == null || !url.startsWith("https://") || text.length() + url.length() > 1000) return;
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text + "\n" + url);
                try { startActivity(Intent.createChooser(i, null)); } catch (ActivityNotFoundException ignored) { /* nothing to send with */ }
            });
        }

        /** SHA-256 of the certificate this app is signed with. The website compares it with the official one. */
        @JavascriptInterface
        public String cert() {
            try {
                android.content.pm.PackageManager pm = getPackageManager(); android.content.pm.Signature[] sigs;
                if (Build.VERSION.SDK_INT >= 28) { android.content.pm.PackageInfo i = pm.getPackageInfo(getPackageName(), android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES); sigs = i.signingInfo.hasMultipleSigners() ? i.signingInfo.getApkContentsSigners() : i.signingInfo.getSigningCertificateHistory(); }
                else { sigs = pm.getPackageInfo(getPackageName(), android.content.pm.PackageManager.GET_SIGNATURES).signatures; }
                byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(sigs[sigs.length - 1].toByteArray()); StringBuilder b = new StringBuilder(); for (byte x : d) b.append(String.format("%02x", x)); return b.toString();
            } catch (Exception e) { return ""; }
        }

        @JavascriptInterface
        public String pkg() { return getPackageName(); }

        // Notifications about news (Bells.java). The page passes on where they come from; the player's press turns them on.
        @JavascriptInterface
        public void notices(String config) { if (config != null && config.length() < 6000) Bells.configure(getApplicationContext(), config); }

        /** "on", "off", or "blocked" when the phone does not allow them. Changes arrive in window.everwynNotices(state). */
        @JavascriptInterface
        public String noticeState() { return Bells.state(MainActivity.this); }

        @JavascriptInterface
        public void noticeOn(String sound) {
            runOnUiThread(() -> {
                Bells.want(getApplicationContext(), true, sound);
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[] { "android.permission.POST_NOTIFICATIONS" }, 9);
                else tellBells();
            });
        }

        @JavascriptInterface
        public void noticeOff() { Bells.want(getApplicationContext(), false, null); runOnUiThread(MainActivity.this::tellBells); }

        @JavascriptInterface
        public void noticeSound(String sound) { Bells.sound(getApplicationContext(), sound); }

        @JavascriptInterface
        public void noticeTest(String sound) { Bells.sound(getApplicationContext(), sound); Bells.test(getApplicationContext(), sound); }

        @JavascriptInterface
        public void noticeSettings() { runOnUiThread(() -> { try { startActivity(Bells.settings(MainActivity.this)); } catch (RuntimeException ignored) { /* this phone has no such page */ } }); }

        /** The number of the notice whose notification opened the app, once. */
        @JavascriptInterface
        public String noticeOpened() { String s = opened; opened = ""; return s; }

        /** Google Play Licensing: did this Google account buy the app? The signed answer goes to the website, which reads it. */
        @JavascriptInterface
        public void license(String nonce) {
            if (!"play".equals(BuildConfig.STORE) || nonce == null || !nonce.matches("\\d{1,18}")) { tellLicense(258, "", ""); return; }
            runOnUiThread(() -> License.ask(MainActivity.this, Long.parseLong(nonce), MainActivity.this::tellLicense));
        }

        /** The phone's own sheet for a Google account ("google") or a passkey ("pkget", "pknew"). The answer arrives in window.__everwynCred(id, ok, text). */
        @JavascriptInterface
        public void credential(int id, String kind, String data) {
            if (kind == null || data == null || data.length() > 20_000) return;
            runOnUiThread(() -> Keys.ask(MainActivity.this, kind, data, (ok, text) -> runOnUiThread(() -> { if (web != null) web.evaluateJavascript("window.__everwynCred&&__everwynCred(" + id + "," + ok + "," + org.json.JSONObject.quote(text == null ? "" : text) + ")", null); })));
        }

        /** Opens the Telegram app at the bot. False when no app on this phone knows Telegram's own links. */
        @JavascriptInterface
        public boolean telegram(String bot, String start) {
            if (bot == null || start == null || !bot.matches("\\w{3,40}") || !start.matches("[A-Za-z0-9_-]{1,64}")) return false;
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?domain=" + bot + "&start=" + start)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true; }
            catch (ActivityNotFoundException e) { return false; }
        }

        /** What things cost, as Google Play shows it to this player. The answer arrives in __everwynShop.prices({id: text}). */
        @JavascriptInterface
        public void prices(String ids) { if (store != null && ids != null && ids.length() < 20_000) store.prices(ids); }

        /** Updates of the app itself through Google Play: "look", "flexible", "immediate" or "finish". The answer arrives in window.everwynAppUpdate(what, percent). */
        @JavascriptInterface
        public void appUpdate(String mode) { if (mode != null) runOnUiThread(() -> { if (renew == null) renew = new Renew(MainActivity.this, (what, n) -> { if (web != null) web.evaluateJavascript("window.everwynAppUpdate&&everwynAppUpdate('" + what + "'," + n + ")", null); }); renew.go(mode); }); }

        /** Google Play Integrity: Google signs what it knows about this app and phone. The website checks it with Google. */
        @JavascriptInterface
        public void integrity(String nonce, String project) {
            runOnUiThread(() -> {
                try {
                    com.google.android.play.core.integrity.IntegrityTokenRequest.Builder b = com.google.android.play.core.integrity.IntegrityTokenRequest.builder().setNonce(nonce);
                    if (project != null && project.matches("\\d{1,20}")) b.setCloudProjectNumber(Long.parseLong(project));
                    com.google.android.play.core.integrity.IntegrityManagerFactory.create(getApplicationContext()).requestIntegrityToken(b.build())
                        .addOnSuccessListener(r -> tellIntegrity(r.token())).addOnFailureListener(e -> tellIntegrity("!" + (e instanceof com.google.android.play.core.integrity.IntegrityServiceException ? ((com.google.android.play.core.integrity.IntegrityServiceException) e).getErrorCode() : 0)));
                } catch (RuntimeException e) { tellIntegrity(""); }
            });
        }
    }

    // ---------- notifications ----------
    private volatile String opened = "";
    private Renew renew;
    /** The game while it is in front of the player. */
    private static volatile MainActivity front;

    private void opened(Intent i) { String s = i == null ? null : i.getStringExtra("kabar"); if (s != null && s.matches("-?\\d{1,18}")) { opened = s; i.removeExtra("kabar"); } }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i); opened(i);
        if (!opened.isEmpty() && web != null) web.evaluateJavascript("!!(window.everwynOpened&&(everwynOpened('" + opened + "'),1))", r -> { if ("true".equals(r)) opened = ""; });
    }

    private void tellBells() { if (web != null) web.evaluateJavascript("window.everwynNotices&&everwynNotices('" + Bells.state(this) + "')", null); }

    /** Hands a notice to the open game. False when nobody is looking at it. */
    static boolean told(org.json.JSONObject n) {
        MainActivity a = front; if (a == null) return false;
        a.runOnUiThread(() -> { if (a.web != null) a.web.evaluateJavascript("window.everwynNotice&&everwynNotice(" + org.json.JSONObject.quote(n.toString()) + ")", null); }); return true;
    }

    // ---------- pictures ----------
    private byte[] picture;

    private void saved(boolean ok) { runOnUiThread(() -> { if (web != null) web.evaluateJavascript("window.everwynSaved&&everwynSaved(" + ok + ")", null); }); }

    /** Android 10 and newer let an app add to the gallery. Older ones ask the player for a place, which needs no permission either. */
    private void keepPicture(String name, byte[] b) {
        String type = name.endsWith(".png") ? "image/png" : name.endsWith(".webp") ? "image/webp" : "image/jpeg";
        if (Build.VERSION.SDK_INT < 29) {
            picture = b;
            try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type).putExtra(Intent.EXTRA_TITLE, name), 8); }
            catch (ActivityNotFoundException e) { picture = null; saved(false); }
            return;
        }
        new Thread(() -> {
            android.content.ContentValues v = new android.content.ContentValues();
            v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, type);
            v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES + "/Everwyn");
            Uri u = null;
            try { u = getContentResolver().insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v); } catch (RuntimeException e) { /* no storage */ }
            boolean ok = u != null && write(u, b);
            if (u != null && !ok) try { getContentResolver().delete(u, null, null); } catch (RuntimeException e) { /* it is gone already */ }
            saved(ok);
        }).start();
    }

    private boolean write(Uri u, byte[] b) {
        try (java.io.OutputStream out = getContentResolver().openOutputStream(u)) { if (out == null) return false; out.write(b); return true; }
        catch (java.io.IOException | RuntimeException e) { return false; }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != 8) return;
        byte[] b = picture; picture = null; Uri u = result == RESULT_OK && data != null ? data.getData() : null;
        if (b == null || u == null) { saved(false); return; }
        new Thread(() -> saved(write(u, b))).start();
    }

    private void tellLicense(int code, String data, String signature) { runOnUiThread(() -> { if (web != null) web.evaluateJavascript("window.__everwynLicense&&__everwynLicense('" + code + "'," + org.json.JSONObject.quote(data) + "," + org.json.JSONObject.quote(signature) + ")", null); }); }
    private void tellIntegrity(String token) { if (web != null) web.evaluateJavascript("window.__everwynIntegrity&&__everwynIntegrity(" + org.json.JSONObject.quote(token == null ? "" : token) + ")", null); }

    private void open(String url) {
        Uri u = Uri.parse(url);
        if (!"https".equals(u.getScheme())) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException ignored) { /* no browser */ }
    }

    /** "important", "all" or "off": what is fetched without being asked. The admin page decides, and the game passes it on. */
    private String wanted() { return getSharedPreferences("app", MODE_PRIVATE).getString("ota", "important"); }

    private String bot() { return getSharedPreferences("app", MODE_PRIVATE).getString("bot", ""); }

    /** Looks for a newer game now and then. It arrives in the background and is used the next time the app opens. */
    private void checkForUpdate() {
        long now = System.currentTimeMillis();
        if (updating || web == null || now - lastCheck < 3 * 3600_000L) return;
        lastCheck = now; String want = wanted();
        if ("off".equals(want)) return;
        new Thread(() -> {
            Updater.Update u = Updater.look(bot());
            if (u == null) { lastCheck = 0; return; } // no connection: the next time the game comes back it looks again
            if (u.build <= files.build() || u.shell > BuildConfig.SHELL) return;
            if (!"all".equals(want) && u.important <= files.build()) return; // nothing that matters
            if (files.waiting() >= u.build) { runOnUiThread(() -> tellUpdate("ready", 100)); return; }
            runOnUiThread(() -> fetch(u, false));
        }).start();
    }

    /** The game is closed until it is newer: fetch it now, with the progress on the page. */
    private void updateNow() {
        if (updating) return;
        tellUpdate("look", 0);
        new Thread(() -> {
            Updater.Update u = Updater.look(bot());
            runOnUiThread(() -> {
                if (u == null) tellUpdate("offline", 0);
                else if (u.shell > BuildConfig.SHELL) tellUpdate("store", 0);
                else if (u.build <= files.build()) tellUpdate("newest", 0);
                else if (files.waiting() >= u.build) openGame();
                else fetch(u, true);
            });
        }).start();
    }

    private void fetch(Updater.Update u, boolean now) {
        if (updating || isFinishing() || isDestroyed()) return;
        updating = true; int[] last = { -1 };
        new Thread(() -> {
            boolean ok = Updater.install(files, u, bot(), p -> { if (now && p != last[0]) { last[0] = p; runOnUiThread(() -> tellUpdate("load", p)); } });
            runOnUiThread(() -> {
                updating = false;
                if (isFinishing() || isDestroyed()) return;
                if (!ok) { if (now) tellUpdate("failed", 0); } else if (now) openGame(); else tellUpdate("ready", 100);
            });
        }).start();
    }

    private void tellUpdate(String what, int percent) { if (web != null) web.evaluateJavascript("window.everwynUpdate&&everwynUpdate('" + what + "'," + percent + ")", null); }

    // ---------- the microphone, for talking with friends ----------
    private PermissionRequest asking;

    private final class Chrome extends WebChromeClient {
        /** Only the game's own page, only the microphone, and only when the player allows it. */
        @Override
        public void onPermissionRequest(PermissionRequest r) {
            runOnUiThread(() -> {
                boolean mic = r.getResources().length == 1 && PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r.getResources()[0]);
                if (!mic || !GameFiles.HOST.equals(r.getOrigin().getHost())) { r.deny(); return; }
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { r.grant(new String[] { PermissionRequest.RESOURCE_AUDIO_CAPTURE }); return; }
                if (asking != null) asking.deny();
                asking = r; requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, 7);
            });
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (code == 9) { Bells.wake(getApplicationContext()); tellBells(); return; }
        if (code != 7 || asking == null) return;
        PermissionRequest r = asking; asking = null;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) r.grant(new String[] { PermissionRequest.RESOURCE_AUDIO_CAPTURE }); else r.deny();
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) hideBars();
    }

    @SuppressWarnings("deprecation")
    private void hideBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    /** Back closes menus and opens the pause menu. It leaves the app only from the title screen. */
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web == null) { super.onBackPressed(); return; }
        web.evaluateJavascript("!!(window.everwyn&&everwyn.back&&everwyn.back())", r -> { if (!"true".equals(r)) moveTaskToBack(true); });
    }

    /** The phone runs short of memory: the game lets go of everything that it can draw or load again. */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (web != null && level >= TRIM_MEMORY_RUNNING_LOW && level != TRIM_MEMORY_UI_HIDDEN) web.evaluateJavascript("window.everwyn&&everwyn.trim&&everwyn.trim()", null);
    }

    @Override
    protected void onPause() {
        front = null;
        if (web != null) web.onPause();
        if (line != null) line.pause(true);
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        front = this;
        if (web != null) web.onResume();
        tellBells(); // the player may come back from the phone's settings
        if (line != null) line.pause(false);
        if (web != null) web.postDelayed(this::checkForUpdate, 12_000); // left open for days, it would never hear of a new version
    }

    @Override
    protected void onDestroy() {
        if (line != null) { line.close(); line = null; }
        if (store != null) { store.close(); store = null; }
        if (web != null) { frame.removeView(web); web.destroy(); web = null; }
        super.onDestroy();
    }
}
