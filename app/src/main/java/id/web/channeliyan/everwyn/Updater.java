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

/**
 * Looks for a newer game and puts it in place. The list of the newest version is signed by the maker of Everwyn, and names every
 * file by its SHA-256. So it does not matter who hands it over: the bridge program (ArenHost), GitHub, or a mirror of it.
 */
final class Updater {
    /** The same folder in two places: some mobile networks block the first. */
    private static final String[] BASES = { "https://raw.githubusercontent.com/Iyanazka/everwyn/main/game/", "https://cdn.jsdelivr.net/gh/Iyanazka/everwyn@main/game/" };
    private static final String KEY = "MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEArQKrjMDUwRGNzzk1ddoK" +
        "0eSYDJpXSFY/JBYBZI3A/WlwUkv80EN+R5TZ24TSyNC428kFjB78GW6xa4mY7ZrO" +
        "XLzs18Aq14hHffXz4i93pzAaA3c/MTJQpT9uoxhiXmQawzyuMmQXb9vTdeBnhJO0" +
        "fDOG+JMnaHj6EBibFr8F7G0YMfy8+A9T7BExBsJrZah60B2LSqBncCFJZOJmHmb2" +
        "eI1h+5wNIcBT4GNO0ambSpGCExB9LMOVKB3RzNShQ8i+WuIGbVRQUnao8ny5sIMd" +
        "3PolPshWhe3JNOqDW3gsEjt7Bv1iCxEnHVUPBJQqe8yiJMr8RMAt1HOBXQyRp+t6" +
        "5om8nezolWyqm3Sd7wtL4PF9mOJ4nbThAM3BJWogvfZ5m2+CIPS9t/UUBRbdIIk5" +
        "B/Rwq8wShO/TP1sVH+GKgyUDF5os42T/cucMujqgKC7FNeh1AeJQ+h1UtruWR+um" +
        "r48v9YwgAkTypLaiSYR6VaYe2wHDUNh/kmo1caVwUUoHAgMBAAE=";
    private static final long MAX_ZIP = 80_000_000L, MAX_FILES = 250_000_000L;

    static final class Update { int build, shell, important; String version, file, sha256, notes, manifest; long size; }
    interface Progress { void at(int percent); }

    private static HttpURLConnection get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10_000); c.setReadTimeout(20_000); c.setUseCaches(false);
        if (c.getResponseCode() != 200) { c.disconnect(); throw new IOException("HTTP " + c.getResponseCode()); }
        return c;
    }

    /** The bridge program first; the files themselves it only points to. */
    private static String[] bases(String bot) { return bot == null || bot.isEmpty() ? BASES : new String[] { bot + "?op=game&f=", BASES[0], BASES[1] }; }

    private static boolean genuine(String text, String sig) {
        try {
            java.security.Signature s = java.security.Signature.getInstance("SHA256withRSA");
            s.initVerify(java.security.KeyFactory.getInstance("RSA").generatePublic(new java.security.spec.X509EncodedKeySpec(android.util.Base64.decode(KEY, android.util.Base64.DEFAULT))));
            s.update(text.getBytes("UTF-8")); return s.verify(android.util.Base64.decode(sig, android.util.Base64.DEFAULT));
        } catch (Exception e) { return false; }
    }

    /** The newest version, or null without a connection. */
    static Update look(String bot) {
        for (String base : bases(bot)) { Update u = one(base); if (u != null) return u; }
        return null;
    }

    private static Update one(String base) {
        try {
            HttpURLConnection c = get(base + "update.sig.json");
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) { byte[] b = new byte[4096]; for (int n; (n = in.read(b)) > 0 && o.size() < 65536; ) o.write(b, 0, n); } finally { c.disconnect(); }
            JSONObject w = new JSONObject(o.toString("UTF-8")); if (!genuine(w.getString("m"), w.getString("s"))) return null;
            JSONObject j = new JSONObject(w.getString("m"));
            Update u = new Update();
            u.build = j.getInt("build"); u.shell = j.optInt("shell", 1); u.important = j.optInt("important", u.build); u.manifest = j.optString("manifest"); u.version = j.getString("version"); u.file = j.getString("file"); u.sha256 = j.getString("sha256"); u.size = j.getLong("size");
            JSONObject notes = j.optJSONObject("notes");
            u.notes = notes == null ? "" : notes.optString(Locale.getDefault().getLanguage().matches("in|id") ? "id" : "en");
            return u.file.matches("[A-Za-z0-9._-]+\\.zip") && u.size > 0 && u.size <= MAX_ZIP ? u : null;
        } catch (Exception e) { return null; }
    }

    /** Only what changed, usually a few megabytes; the whole game when that does not work. */
    static boolean install(GameFiles files, Update u, String bot, Progress p) {
        if (u.manifest.matches("[a-f0-9]{64}")) for (String base : bases(bot)) if (patch(files, u, p, base)) return true;
        for (String base : bases(bot)) if (install(files, u, p, base)) return true;
        return false;
    }

    private static boolean install(GameFiles files, Update u, Progress p, String base) {
        File home = files.home(), zip = new File(home, "download.zip"), part = new File(home, "part"), to = files.folder(u.build);
        try {
            if (!home.isDirectory() && !home.mkdirs()) return false;
            GameFiles.remove(part); GameFiles.remove(to);
            MessageDigest sum = MessageDigest.getInstance("SHA-256");
            HttpURLConnection c = get(base + u.file);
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
            files.use(u.build, true);
            return true;
        } catch (Exception e) { return false; } finally { GameFiles.remove(zip); GameFiles.remove(part); }
    }

    private static String hex(byte[] sum) { StringBuilder h = new StringBuilder(); for (byte x : sum) h.append(String.format(Locale.ROOT, "%02x", x)); return h.toString(); }
    private static byte[] all(InputStream in, int max) throws IOException { ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[16384]; for (int n; (n = in.read(b)) > 0; ) { if (o.size() + n > max) throw new IOException("too big"); o.write(b, 0, n); } return o.toByteArray(); }
    /** Copies a stream into a file and says whether it is what it should be. */
    private static boolean keep(InputStream in, File to, String sha, long size, java.util.function.LongConsumer moved) throws Exception {
        File up = to.getParentFile(); if (up != null && !up.isDirectory() && !up.mkdirs()) return false;
        MessageDigest sum = MessageDigest.getInstance("SHA-256"); long got = 0; byte[] b = new byte[65536];
        try (OutputStream out = new FileOutputStream(to)) { for (int n; (n = in.read(b)) > 0; ) { if ((got += n) > size) return false; out.write(b, 0, n); sum.update(b, 0, n); moved.accept(n); } }
        return got == size && hex(sum.digest()).equals(sha);
    }

    private static boolean patch(GameFiles files, Update u, Progress p, String base) {
        File home = files.home(), part = new File(home, "part"), to = files.folder(u.build);
        try {
            if (!home.isDirectory() && !home.mkdirs()) return false;
            GameFiles.remove(part); GameFiles.remove(to);
            JSONObject mine; try (InputStream in = files.packed("files.json")) { mine = new JSONObject(new String(all(in, 2_000_000), "UTF-8")); }
            HttpURLConnection c = get(base + "files.json"); byte[] raw; try (InputStream in = c.getInputStream()) { raw = all(in, 2_000_000); } finally { c.disconnect(); }
            if (!hex(MessageDigest.getInstance("SHA-256").digest(raw)).equals(u.manifest)) return false;
            JSONObject want = new JSONObject(new String(raw, "UTF-8")); java.util.List<String> need = new java.util.ArrayList<>(); long total = 0;
            for (java.util.Iterator<String> i = want.keys(); i.hasNext(); ) {
                String f = i.next(); org.json.JSONArray w = want.getJSONArray(f), m = mine.optJSONArray(f);
                if (!f.matches("[A-Za-z0-9_./-]{1,200}") || f.contains("..") || f.startsWith("/") || !w.getString(0).matches("[a-f0-9]{64}")) return false;
                if (m == null || !m.getString(0).equals(w.getString(0))) { need.add(f); total += w.getLong(1); }
            }
            if (total > MAX_ZIP) return false;
            final long[] got = { 0 }; final long all = Math.max(1, total);
            java.util.function.LongConsumer moved = n -> { got[0] += n; p.at((int) Math.min(99, got[0] * 100 / all)); };
            for (String f : need) {
                String sha = want.getJSONArray(f).getString(0); long size = want.getJSONArray(f).getLong(1); File out = new File(part, f), old = files.current() == null ? null : new File(files.current(), f);
                if (old != null && old.isFile() && old.length() == size) { try (InputStream in = new FileInputStream(old)) { if (keep(in, out, sha, size, moved)) continue; } }
                HttpURLConnection d = get(base + "files/" + sha); boolean ok; try (InputStream in = d.getInputStream()) { ok = keep(in, out, sha, size, moved); } finally { d.disconnect(); }
                if (!ok) return false;
            }
            if (!new File(part, "index.html").isFile() || !part.renameTo(to)) return false;
            p.at(100); files.use(u.build, false); return true;
        } catch (Exception e) { return false; } finally { GameFiles.remove(part); }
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
