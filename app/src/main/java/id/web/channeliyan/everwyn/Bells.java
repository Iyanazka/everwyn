package id.web.channeliyan.everwyn;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Notifications about important news from the team, for players who turned them on in the game.
 *
 * Firebase brings them within seconds once the Owner has connected it on the admin page. Its settings arrive through the
 * game and are not built into the app, so connecting it needs no new version. A job looks into the public list now and
 * then as well; without Firebase it is the only way. Every notice has a number and is shown once.
 */
final class Bells {
    private static final String TOPIC = "kabar";
    private static final int JOB = 71, TEST = 700_001;
    private static final List<String> SOUNDS = Arrays.asList("bell", "crystal", "harp", "horn", "lantern", "default", "silent");
    private static final int VIOLET = 0xFF6B3FA0;

    private Bells() { }

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("bells", Context.MODE_PRIVATE); }
    private static NotificationManager nm(Context c) { return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE); }
    private static String https(String u) { return u != null && u.length() < 500 && u.matches("https://[^\\s\"'<>\\\\]+") ? u : ""; }

    // ---------- the switch ----------
    /** "on", "off", or "blocked" when the player wants them and the phone does not allow them. */
    static String state(Context c) { return !p(c).getBoolean("on", false) ? "off" : nm(c).areNotificationsEnabled() ? "on" : "blocked"; }

    static void want(Context c, boolean on, String sound) {
        SharedPreferences.Editor e = p(c).edit().putBoolean("on", on).putBoolean("base", false); // what is already on the list is not news
        if (sound != null && SOUNDS.contains(sound)) e.putString("sound", sound);
        e.apply();
        if (on) wake(c); else sleep(c);
    }

    static String sound(Context c) { return p(c).getString("sound", "bell"); }
    static void sound(Context c, String s) { if (s != null && SOUNDS.contains(s)) p(c).edit().putString("sound", s).apply(); }

    /** What the bot program says about itself, passed on by the game. */
    static void configure(Context c, String json) {
        try {
            JSONObject j = new JSONObject(json);
            SharedPreferences.Editor e = p(c).edit();
            if (!https(j.optString("bot")).isEmpty()) e.putString("bot", j.optString("bot"));
            if (j.optBoolean("known")) { // it answered; otherwise what we knew stays
                e.putString("feed", https(j.optString("feed")));
                JSONObject f = j.optJSONObject("fb"); e.putString("fb", f == null ? "" : f.toString());
            }
            e.apply(); wake(c);
        } catch (JSONException ignored) { /* the page sent something odd */ }
    }

    /** Gets everything going again: when the app starts, for whatever reason, and when something changed. */
    static void wake(Context c) {
        if (!p(c).getBoolean("on", false)) return;
        boolean fire = false;
        try { fire = firebase(c); if (fire) { FirebaseMessaging m = FirebaseMessaging.getInstance(); m.setAutoInitEnabled(true); m.subscribeToTopic(TOPIC); } } catch (RuntimeException e) { fire = false; } // a phone without Google
        schedule(c, fire);
    }

    private static void sleep(Context c) {
        ((JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE)).cancel(JOB);
        try { if (firebase(c)) { FirebaseMessaging m = FirebaseMessaging.getInstance(); m.setAutoInitEnabled(false); m.unsubscribeFromTopic(TOPIC); } } catch (RuntimeException ignored) { /* nothing to leave */ }
    }

    private static boolean firebase(Context c) {
        try {
            String s = p(c).getString("fb", ""); if (s.isEmpty()) return false;
            JSONObject f = new JSONObject(s), apps = f.optJSONObject("apps"); String id = apps == null ? "" : apps.optString(c.getPackageName());
            if (id.isEmpty() || f.optString("key").isEmpty() || f.optString("project").isEmpty()) return false;
            if (!FirebaseApp.getApps(c).isEmpty()) return true;
            FirebaseApp.initializeApp(c, new FirebaseOptions.Builder().setApplicationId(id).setApiKey(f.optString("key")).setProjectId(f.optString("project")).setGcmSenderId(f.optString("sender")).build());
            return true;
        } catch (JSONException e) { return false; }
    }

    private static void schedule(Context c, boolean fire) {
        JobScheduler s = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE); long every = (fire ? 6 * 60 : 30) * 60_000L;
        for (JobInfo j : s.getAllPendingJobs()) if (j.getId() == JOB && j.getIntervalMillis() == every) return; // starting it again would start its wait again
        try { s.schedule(new JobInfo.Builder(JOB, new ComponentName(c, Look.class)).setPeriodic(every).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build()); } catch (RuntimeException ignored) { /* some phones refuse */ }
    }

    // ---------- the list ----------
    /** True when the list could be read. */
    static boolean look(Context c) {
        SharedPreferences s = p(c); if (!s.getBoolean("on", false)) return true;
        String bot = s.getString("bot", ""), feed = s.getString("feed", ""); JSONArray L = list(feed);
        if (L == null && !bot.isEmpty()) L = list(bot + "?op=kabar");
        if (L == null) return false;
        if (!s.getBoolean("base", false)) { for (int i = 0; i < L.length(); i++) if (L.optJSONObject(i) != null) fresh(c, L.optJSONObject(i).optLong("id")); s.edit().putBoolean("base", true).apply(); return true; }
        for (int i = Math.min(3, L.length()) - 1; i >= 0; i--) if (L.optJSONObject(i) != null) arrived(c, L.optJSONObject(i));
        return true;
    }

    private static JSONArray list(String url) { byte[] b = url.isEmpty() ? null : fetch(url, 200_000); if (b == null) return null; try { return new JSONObject(new String(b, StandardCharsets.UTF_8)).optJSONArray("news"); } catch (JSONException e) { return null; } }

    private static byte[] fetch(String url, int max) {
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(url).openConnection(); h.setConnectTimeout(6000); h.setReadTimeout(7000); h.setRequestProperty("User-Agent", "Everwyn/" + BuildConfig.VERSION_NAME);
            if (h.getResponseCode() != 200 || !"https".equals(h.getURL().getProtocol())) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] b = new byte[16384]; long end = System.currentTimeMillis() + 9000;
            try (InputStream in = h.getInputStream()) { for (int n; (n = in.read(b)) > 0; ) { out.write(b, 0, n); if (out.size() > max || System.currentTimeMillis() > end) return null; } }
            return out.toByteArray();
        } catch (IOException | RuntimeException e) { return null; } finally { if (h != null) h.disconnect(); }
    }

    /** True the first time a number comes by. */
    private static synchronized boolean fresh(Context c, long id) {
        List<String> seen = new ArrayList<>(Arrays.asList(p(c).getString("seen", "").split(","))); if (seen.contains(String.valueOf(id))) return false;
        seen.add(String.valueOf(id)); while (seen.size() > 60) seen.remove(0);
        p(c).edit().putString("seen", String.join(",", seen)).commit(); return true;
    }

    // ---------- showing ----------
    static void arrived(Context c, JSONObject n) {
        long id = n.optLong("id"); if (id == 0 || !p(c).getBoolean("on", false) || !fresh(c, id)) return;
        if (MainActivity.told(n)) return; // the game is open: it says so itself, without covering anything
        show(c, n, (int) (id ^ (id >>> 32)));
    }

    static void test(Context c, String sound) {
        try { show(c, new JSONObject().put("id", 0).put("title", "Everwyn").put("text", c.getString(R.string.bell_test)).put("snd", sound), TEST); } catch (JSONException ignored) { /* cannot happen */ }
    }

    private static void show(Context c, JSONObject n, int tag) {
        String mine = sound(c), own = n.optString("snd"), snd = "silent".equals(mine) ? mine : SOUNDS.contains(own) ? own : mine, title = n.optString("title", "Everwyn"), text = n.optString("text");
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, channel(c, snd)) : old(c, snd);
        b.setSmallIcon(R.drawable.ic_notice).setColor(VIOLET).setContentTitle(title).setContentText(text).setAutoCancel(true).setCategory(Notification.CATEGORY_EVENT).setVisibility(Notification.VISIBILITY_PUBLIC).setShowWhen(true).setWhen(n.optLong("at") > 0 ? n.optLong("at") * 1000 : System.currentTimeMillis());
        Intent i = new Intent(c, MainActivity.class).setAction("id.web.channeliyan.everwyn.KABAR").putExtra("kabar", String.valueOf(n.optLong("id"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        b.setContentIntent(PendingIntent.getActivity(c, tag, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        Bitmap pic = picture(n.optString("img"));
        if (pic != null) b.setLargeIcon(pic).setStyle(new Notification.BigPictureStyle().bigPicture(pic).bigLargeIcon((Bitmap) null).setSummaryText(text)); else b.setStyle(new Notification.BigTextStyle().bigText(text));
        JSONArray B = n.optJSONArray("b");
        for (int k = 0; B != null && k < Math.min(3, B.length()); k++) {
            JSONObject x = B.optJSONObject(k); String u = x == null ? "" : https(x.optString("u")); if (u.isEmpty()) continue;
            Intent v = new Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            b.addAction(new Notification.Action.Builder(null, x.optString("t", "OK"), PendingIntent.getActivity(c, tag * 4 + k + 1, v, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)).build());
        }
        try { nm(c).notify("kabar", tag, b.build()); } catch (RuntimeException ignored) { /* the phone does not let it through */ }
    }

    /** Before Android 8 a notification carries its sound itself. */
    @SuppressWarnings("deprecation")
    private static Notification.Builder old(Context c, String snd) { Notification.Builder b = new Notification.Builder(c).setPriority(Notification.PRIORITY_HIGH); Uri u = uri(c, snd); return u == null ? b : b.setSound(u, heard()); }

    private static AudioAttributes heard() { return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(); }
    private static Uri uri(Context c, String snd) { return "silent".equals(snd) ? null : "default".equals(snd) ? RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) : Uri.parse("android.resource://" + c.getPackageName() + "/raw/ev_" + snd); }

    /** Since Android 8 the sound belongs to a channel and cannot change, so every sound has one. In the phone's settings the player can give it any other tone. */
    private static String channel(Context c, String snd) {
        String id = "ev_" + snd;
        if (Build.VERSION.SDK_INT >= 26) {
            int[] names = { R.string.snd_bell, R.string.snd_crystal, R.string.snd_harp, R.string.snd_horn, R.string.snd_lantern, R.string.snd_default, R.string.snd_silent };
            NotificationChannel k = new NotificationChannel(id, c.getString(R.string.bell_channel, c.getString(names[Math.max(0, SOUNDS.indexOf(snd))])), "silent".equals(snd) ? NotificationManager.IMPORTANCE_DEFAULT : NotificationManager.IMPORTANCE_HIGH);
            k.setDescription(c.getString(R.string.bell_about)); k.setSound(uri(c, snd), "silent".equals(snd) ? null : heard()); k.enableVibration(!"silent".equals(snd)); k.enableLights(true); k.setLightColor(0xFFF0C75E);
            nm(c).createNotificationChannel(k); // changes nothing when it is there already
        }
        return id;
    }

    /** The phone's own page for these notifications. */
    static Intent settings(Context c) {
        Intent i = Build.VERSION.SDK_INT < 26 ? new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", c.getPackageName(), null))
            : "on".equals(state(c)) ? new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, channel(c, sound(c))) : new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
        return i.putExtra("android.provider.extra.APP_PACKAGE", c.getPackageName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private static Bitmap picture(String url) {
        byte[] b = https(url).isEmpty() ? null : fetch(url, 6_000_000); if (b == null) return null;
        BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true; BitmapFactory.decodeByteArray(b, 0, b.length, o); if (o.outWidth <= 0) return null;
        o.inJustDecodeBounds = false; o.inSampleSize = 1; while (Math.max(o.outWidth, o.outHeight) / o.inSampleSize > 1400) o.inSampleSize *= 2; // Android refuses very large ones
        try { return BitmapFactory.decodeByteArray(b, 0, b.length, o); } catch (OutOfMemoryError e) { return null; }
    }
}
