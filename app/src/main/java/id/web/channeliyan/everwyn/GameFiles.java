package id.web.channeliyan.everwyn;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.webkit.WebResourceResponse;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The game's web files. The app carries one version inside it, and a downloaded version replaces that one as long as it is newer.
 * The page address never changes, so saved games survive every update.
 */
final class GameFiles {
    /** Set aside by Android for files that live inside an app. Nothing is fetched from it. */
    static final String HOST = "appassets.androidplatform.net", ORIGIN = "https://" + HOST + "/";
    private final Context app;
    private final SharedPreferences prefs;
    private volatile File dir;
    private volatile int build = BuildConfig.GAME_BUILD;

    GameFiles(Context c) { app = c.getApplicationContext(); prefs = app.getSharedPreferences("game", Context.MODE_PRIVATE); }

    int build() { return build; }
    File home() { return new File(app.getFilesDir(), "game"); }
    File folder(int build) { return new File(home(), String.valueOf(build)); }

    /** Chooses the version to show. A download that never managed to start is thrown away. */
    void start() {
        int got = prefs.getInt("build", 0), tries = prefs.getInt("tries", 0);
        boolean good = got > BuildConfig.GAME_BUILD && new File(folder(got), "index.html").isFile() && (prefs.getBoolean("works", false) || tries < 2);
        if (good) { dir = folder(got); build = got; prefs.edit().putInt("tries", tries + 1).commit(); }
        else { dir = null; build = BuildConfig.GAME_BUILD; if (got != 0) prefs.edit().clear().commit(); }
        File[] old = home().listFiles();
        if (old != null) for (File f : old) if (!f.equals(dir)) remove(f);
    }

    /** The page has started, so this version is fine. */
    void confirm() { if (dir != null) prefs.edit().putBoolean("works", true).putInt("tries", 0).apply(); }
    /** Called when a download is complete. */
    void use(int build) { prefs.edit().clear().putInt("build", build).commit(); }

    static void remove(File f) {
        File[] in = f.listFiles();
        if (in != null) for (File g : in) remove(g);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    boolean owns(Uri u) { return HOST.equals(u.getHost()); }

    WebResourceResponse answer(Uri u) {
        String p = u.getPath() == null ? "" : u.getPath().substring(1);
        if (p.isEmpty() || p.endsWith("/")) p += "index.html";
        Map<String, String> head = new HashMap<>();
        head.put("Cache-Control", "no-store");
        try {
            if (p.contains("..") || p.contains("\\")) throw new IOException("bad path");
            InputStream in = dir != null ? new FileInputStream(new File(dir, p)) : app.getAssets().open("game/" + p);
            String type = type(p);
            return new WebResourceResponse(type, type.startsWith("text/") || type.endsWith("json") ? "utf-8" : null, 200, "OK", head, in);
        } catch (IOException e) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", head, new ByteArrayInputStream(new byte[0]));
        }
    }

    private static String type(String p) {
        switch (p.substring(p.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)) {
            case "html": return "text/html";
            case "js": return "text/javascript";
            case "css": return "text/css";
            case "json": return "application/json";
            case "png": return "image/png";
            case "webp": return "image/webp";
            case "mp3": return "audio/mpeg";
            case "woff2": return "font/woff2";
            default: return "application/octet-stream";
        }
    }
}
