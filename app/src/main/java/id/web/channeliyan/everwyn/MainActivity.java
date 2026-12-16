package id.web.channeliyan.everwyn;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

/** Shows the game, which is a folder of web files, and offers new versions of that folder when there are any. */
public class MainActivity extends Activity {
    private static final String RELEASES = "https://github.com/Iyanazka/everwyn/releases/latest";
    private FrameLayout frame;
    private WebView web;
    private GameFiles files;
    private long lastCheck;
    private boolean updating;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams p = getWindow().getAttributes();
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(p);
        }
        files = new GameFiles(this);
        frame = new FrameLayout(this);
        setContentView(frame);
        try {
            openGame();
        } catch (RuntimeException e) { // no WebView on this device, or it is being updated right now
            askForWebView();
        }
    }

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
        if (web != null) { frame.removeView(web); web.destroy(); }
        web = new WebView(this);
        web.setBackgroundColor(0xFF14121C);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setLongClickable(true);
        web.setOnLongClickListener(v -> true); // no text selection while a button is held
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
        frame.addView(web, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        files.start();
        web.loadUrl(GameFiles.ORIGIN + "index.html");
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
            runOnUiThread(MainActivity.this::checkForUpdate);
        }

        /** The page found out that this WebView cannot run the game. */
        @JavascriptInterface
        public void old() { runOnUiThread(MainActivity.this::askForWebView); }

        @JavascriptInterface
        public String shell() { return String.valueOf(BuildConfig.SHELL); }
    }

    private void open(String url) {
        Uri u = Uri.parse(url);
        if (!"https".equals(u.getScheme())) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException ignored) { /* no browser */ }
    }

    private void checkForUpdate() {
        long now = System.currentTimeMillis();
        if (updating || now - lastCheck < 6 * 3600_000L) return;
        lastCheck = now;
        new Thread(() -> {
            Updater.Update u = Updater.look();
            if (u != null && u.build > files.build()) runOnUiThread(() -> offer(u));
        }).start();
    }

    private void offer(Updater.Update u) {
        if (isFinishing() || isDestroyed() || updating) return;
        if (u.shell > BuildConfig.SHELL) {
            new AlertDialog.Builder(this).setTitle(R.string.shell_title).setMessage(R.string.shell_text)
                .setPositiveButton(R.string.open_page, (d, w) -> open(RELEASES)).setNegativeButton(R.string.later, null).show();
            return;
        }
        long mb = Math.max(1, Math.round(u.size / 1e6));
        new AlertDialog.Builder(this).setTitle(getString(R.string.update_title, u.version)).setMessage(getString(R.string.update_text, u.notes, mb).trim())
            .setPositiveButton(R.string.update_now, (d, w) -> download(u)).setNegativeButton(R.string.later, null).show();
    }

    private void download(Updater.Update u) {
        updating = true;
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        bar.setPadding(pad, pad, pad, pad);
        AlertDialog box = new AlertDialog.Builder(this).setTitle(R.string.downloading).setView(bar).setCancelable(false).show();
        new Thread(() -> {
            boolean ok = Updater.install(files, u, p -> runOnUiThread(() -> bar.setProgress(p)));
            runOnUiThread(() -> {
                updating = false;
                if (isFinishing() || isDestroyed()) return;
                box.dismiss();
                if (ok) openGame(); else Toast.makeText(this, R.string.update_failed, Toast.LENGTH_LONG).show();
            });
        }).start();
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

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override
    protected void onDestroy() {
        if (web != null) { frame.removeView(web); web.destroy(); web = null; }
        super.onDestroy();
    }
}
