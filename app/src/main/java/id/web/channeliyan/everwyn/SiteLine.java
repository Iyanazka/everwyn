package id.web.channeliyan.everwyn;

import android.app.Activity;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;

/**
 * The game's line to its own website. Some hosting only answers browsers that opened a page of the site first, so this
 * opens a small page there, out of sight, and sends the messages from it. The page gets no access to the phone.
 */
final class SiteLine {
    private static final List<String> FILES = Arrays.asList("play.php", "info.php", "room.php");
    private static final long PATIENCE = 20_000;
    /** Runs on every page that opens, but only the website's own answer, "ok", turns the line on. */
    private static final String SCRIPT = "if(document.body&&document.body.textContent.trim()==='ok'){window.ask=function(id,file,body){"
        + "fetch(file,{method:'POST',body:new URLSearchParams(body),cache:'no-store'}).then(function(r){return r.text().then(function(t){"
        + "if(/^\\s*</.test(t)){EverwynLine.answer(id,0,'');EverwynLine.again()}else EverwynLine.answer(id,r.status,t)})})"
        + ".catch(function(){EverwynLine.answer(id,0,'')})};EverwynLine.ready()}";

    private static final class Ask { final int id; final String file, body; final long at = System.currentTimeMillis(); Ask(int id, String file, String body) { this.id = id; this.file = file; this.body = body; } }

    private final Activity activity;
    private final FrameLayout frame;
    private final WebView game;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Ask> waiting = new ArrayList<>(), open = new ArrayList<>();
    private WebView page;
    private String site = "";
    private boolean ready;
    private long loaded;

    SiteLine(Activity activity, FrameLayout frame, WebView game) { this.activity = activity; this.frame = frame; this.game = game; }

    void ask(int id, String where, String file, String body) {
        main.post(() -> {
            Uri u = Uri.parse(where);
            if (game == null || !"https".equals(u.getScheme()) || u.getHost() == null || !where.endsWith("/") || !FILES.contains(file) || body.length() > 200_000) { answer(id, 0, ""); return; }
            Ask a = new Ask(id, file, body);
            open.add(a);
            if (page == null || !where.equals(site)) { site = where; connect(); } else if (!ready && System.currentTimeMillis() - loaded > PATIENCE) load();
            if (ready) pass(a); else waiting.add(a);
            main.postDelayed(() -> { waiting.remove(a); if (open.remove(a)) answer(id, 0, ""); }, PATIENCE);
        });
    }

    private void connect() {
        if (page != null) { frame.removeView(page); page.destroy(); }
        page = new WebView(activity);
        page.getSettings().setJavaScriptEnabled(true);
        page.getSettings().setDomStorageEnabled(true);
        page.getSettings().setAllowFileAccess(false);
        page.getSettings().setAllowContentAccess(false);
        page.setFocusable(false);
        page.addJavascriptInterface(new Bridge(), "EverwynLine");
        page.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { // it never leaves the website
                return !"https".equals(r.getUrl().getScheme()) || !String.valueOf(Uri.parse(site).getHost()).equalsIgnoreCase(r.getUrl().getHost());
            }

            @Override
            public void onPageFinished(WebView v, String url) { v.evaluateJavascript(SCRIPT, null); }

            @Override
            public void onReceivedSslError(WebView v, SslErrorHandler h, SslError e) { h.cancel(); }

            /** Both pages share one engine. When the phone runs out of memory it dies for both, and Android closes the app unless each of them says it can go on. */
            @Override
            public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) { if (page == v) { frame.removeView(v); page = null; ready = false; } v.destroy(); return true; }
        });
        frame.addView(page, 0, new FrameLayout.LayoutParams(1, 1)); // behind the game
        load();
    }

    private void load() { ready = false; loaded = System.currentTimeMillis(); page.loadUrl(site + "api/play.php?id=test"); }

    private void pass(Ask a) { page.evaluateJavascript("ask(" + a.id + "," + JSONObject.quote(a.file) + "," + JSONObject.quote(a.body) + ")", null); }

    private void answer(int id, int status, String text) {
        if (!activity.isDestroyed()) game.evaluateJavascript("window.everwynLine&&everwynLine(" + id + "," + status + "," + JSONObject.quote(text) + ")", null);
    }

    private final class Bridge {
        @JavascriptInterface
        public void ready() {
            main.post(() -> { ready = true; for (Ask a : waiting) pass(a); waiting.clear(); });
        }

        /** The hosting wants the page opened again. */
        @JavascriptInterface
        public void again() { main.post(() -> { if (page != null && System.currentTimeMillis() - loaded > 5000) load(); }); }

        @JavascriptInterface
        public void answer(int id, int status, String text) {
            String t = text == null || text.length() > 400_000 ? "" : text;
            main.post(() -> { for (Ask a : open) if (a.id == id) { open.remove(a); SiteLine.this.answer(id, status, t); return; } });
        }
    }

    void pause(boolean on) { if (page != null) { if (on) page.onPause(); else page.onResume(); } }

    void close() { main.removeCallbacksAndMessages(null); if (page != null) { frame.removeView(page); page.destroy(); page = null; } }
}
