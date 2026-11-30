package it.paolo.mp3semplice;

import org.json.JSONException;
import org.json.JSONObject;
import java.util.Locale;

public final class Track {
    public final String key, uri, name, folder;
    public final long duration;

    public Track(String key, String uri, String name, String folder, long duration) {
        this.key = key;
        this.uri = uri;
        this.name = name;
        this.folder = folder;
        this.duration = Math.max(0, duration);
    }

    public JSONObject json() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("key", key).put("uri", uri).put("name", name).put("folder", folder).put("duration", duration);
        return o;
    }

    public static Track from(JSONObject o) throws JSONException {
        return new Track(o.getString("key"), o.getString("uri"), o.getString("name"),
                o.getString("folder"), o.optLong("duration", 0));
    }

    public static boolean isMp3(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).endsWith(".mp3");
    }

    public static String physicalKey(String volume, String path, String name) {
        String v = "external_primary".equals(volume) ? "primary" : volume.toLowerCase(Locale.ROOT);
        String p = path == null ? "" : path;
        if (!p.isEmpty() && !p.endsWith("/")) p += "/";
        return v + ":" + p + name;
    }

    public static String clock(long milliseconds) {
        long seconds = Math.max(0, milliseconds) / 1000;
        if (seconds >= 3600) return String.format(Locale.ITALY, "%d:%02d:%02d", seconds / 3600, (seconds / 60) % 60, seconds % 60);
        return String.format(Locale.ITALY, "%d:%02d", seconds / 60, seconds % 60);
    }
}
