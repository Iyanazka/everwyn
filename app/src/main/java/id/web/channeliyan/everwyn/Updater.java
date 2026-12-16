package id.web.channeliyan.everwyn;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONObject;

/** Looks for a newer game on GitHub and puts it in place. */
final class Updater {
    private static final String BASE = "https://raw.githubusercontent.com/Iyanazka/everwyn/main/game/";
    private static final long MAX_ZIP = 80_000_000L, MAX_FILES = 250_000_000L;

    static final class Update { int build, shell; String version, file, sha256, notes; long size; }
    interface Progress { void at(int percent); }

    private static HttpURLConnection get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000); c.setReadTimeout(20_000); c.setUseCaches(false);
        if (c.getResponseCode() != 200) { c.disconnect(); throw new IOException("HTTP " + c.getResponseCode()); }
        return c;
    }

    /** The newest version, or null without a connection. */
    static Update look() {
        try {
            HttpURLConnection c = get(BASE + "update.json");
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) { byte[] b = new byte[4096]; for (int n; (n = in.read(b)) > 0 && o.size() < 65536; ) o.write(b, 0, n); } finally { c.disconnect(); }
            JSONObject j = new JSONObject(o.toString("UTF-8"));
            Update u = new Update();
            u.build = j.getInt("build"); u.shell = j.optInt("shell", 1); u.version = j.getString("version"); u.file = j.getString("file"); u.sha256 = j.getString("sha256"); u.size = j.getLong("size");
            JSONObject notes = j.optJSONObject("notes");
            u.notes = notes == null ? "" : notes.optString(Locale.getDefault().getLanguage().matches("in|id") ? "id" : "en");
            return u.file.matches("[A-Za-z0-9._-]+\\.zip") && u.size > 0 && u.size <= MAX_ZIP ? u : null;
        } catch (Exception e) { return null; }
    }

    static boolean install(GameFiles files, Update u, Progress p) {
        File home = files.home(), zip = new File(home, "download.zip"), part = new File(home, "part"), to = files.folder(u.build);
        try {
            if (!home.isDirectory() && !home.mkdirs()) return false;
            GameFiles.remove(part); GameFiles.remove(to);
            MessageDigest sum = MessageDigest.getInstance("SHA-256");
            HttpURLConnection c = get(BASE + u.file);
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(zip)) {
                byte[] b = new byte[65536]; long got = 0;
                for (int n; (n = in.read(b)) > 0; ) { if ((got += n) > u.size) return false; out.write(b, 0, n); sum.update(b, 0, n); p.at((int) (got * 90 / u.size)); }
            } finally { c.disconnect(); }
            StringBuilder hex = new StringBuilder();
            for (byte x : sum.digest()) hex.append(String.format(Locale.ROOT, "%02x", x));
            if (!hex.toString().equals(u.sha256)) return false;
            unzip(zip, part);
            if (!new File(part, "index.html").isFile() || !part.renameTo(to)) return false;
            p.at(100);
            files.use(u.build);
            return true;
        } catch (Exception e) { return false; } finally { GameFiles.remove(zip); GameFiles.remove(part); }
    }

    static void unzip(File zip, File dir) throws IOException {
        String root = dir.getCanonicalPath() + File.separator;
        long total = 0; byte[] b = new byte[65536];
        try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(new FileInputStream(zip)))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                File f = new File(dir, e.getName());
                if (!f.getCanonicalPath().startsWith(root)) { if (e.isDirectory()) continue; throw new IOException("bad entry"); }
                if (e.isDirectory()) continue;
                File up = f.getParentFile();
                if (up != null && !up.isDirectory() && !up.mkdirs()) throw new IOException("no folder");
                try (OutputStream out = new FileOutputStream(f)) { for (int n; (n = in.read(b)) > 0; ) { if ((total += n) > MAX_FILES) throw new IOException("too big"); out.write(b, 0, n); } }
            }
        }
    }
}
