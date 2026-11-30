package it.paolo.mp3semplice;

import android.content.Context;
import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.UUID;

/** Private, atomic local storage. Never modifies or removes an original MP3. */
public final class MusicLibrary {
    private static MusicLibrary instance;
    public static synchronized MusicLibrary get(Context context) {
        if (instance == null) instance = new MusicLibrary(context.getApplicationContext());
        return instance;
    }
    private final java.util.concurrent.ExecutorService writer = java.util.concurrent.Executors.newSingleThreadExecutor();
    public static final class Playlist {
        public final String id;
        public String name;
        public final ArrayList<Track> tracks = new ArrayList<>();
        Playlist(String id, String name) { this.id = id; this.name = name; }
    }

    public final LinkedHashMap<String, Track> catalog = new LinkedHashMap<>();
    public final LinkedHashMap<String, Track> favorites = new LinkedHashMap<>();
    public final LinkedHashMap<String, Playlist> playlists = new LinkedHashMap<>();
    public final ArrayList<String> roots = new ArrayList<>();
    public String loadError = "";
    private final AtomicFile file;

    public MusicLibrary(Context context) {
        file = new AtomicFile(new File(context.getFilesDir(), "library.json"));
        if (!file.getBaseFile().exists() && !new File(file.getBaseFile() + ".bak").exists()) return;
        try {
            JSONObject o = read(file);
            loadMap(o.optJSONArray("catalog"), catalog);
            loadMap(o.optJSONArray("favorites"), favorites);
            JSONArray rs = o.optJSONArray("roots");
            if (rs != null) for (int i = 0; i < rs.length(); i++) roots.add(rs.getString(i));
            JSONArray ps = o.optJSONArray("playlists");
            if (ps != null) for (int i = 0; i < ps.length(); i++) {
                JSONObject p = ps.getJSONObject(i);
                Playlist list = new Playlist(p.getString("id"), p.getString("name"));
                JSONArray ts = p.optJSONArray("tracks");
                if (ts != null) for (int j = 0; j < ts.length(); j++) list.tracks.add(Track.from(ts.getJSONObject(j)));
                playlists.put(list.id, list);
            }
        } catch (IOException | JSONException e) {
            loadError = "Non è stato possibile recuperare l'elenco salvato. Esegui una nuova scansione.";
        }
    }

    private static void loadMap(JSONArray a, LinkedHashMap<String, Track> map) throws JSONException {
        if (a != null) for (int i = 0; i < a.length(); i++) {
            Track t = Track.from(a.getJSONObject(i)); map.put(t.key, t);
        }
    }

    public static JSONArray trackArray(Collection<Track> tracks) throws JSONException {
        JSONArray a = new JSONArray();
        for (Track track : tracks) a.put(track.json());
        return a;
    }

    public void save() throws IOException {
        write(file, snapshot());
    }

    public void saveAsync(java.util.function.Consumer<String> onError) {
        try {
            final JSONObject snapshot = snapshot();
            writer.execute(() -> {
                try { write(file, snapshot); }
                catch (IOException e) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> onError.accept("Impossibile salvare le modifiche. Controlla lo spazio libero sul telefono."));
                }
            });
        } catch (IOException e) { onError.accept("Impossibile salvare le modifiche."); }
    }

    private JSONObject snapshot() throws IOException {
        try {
            JSONObject o = new JSONObject();
            o.put("version", 1).put("catalog", trackArray(catalog.values()))
                .put("favorites", trackArray(favorites.values())).put("roots", new JSONArray(roots));
            JSONArray lists = new JSONArray();
            for (Playlist p : playlists.values()) lists.put(new JSONObject()
                .put("id", p.id).put("name", p.name).put("tracks", trackArray(p.tracks)));
            o.put("playlists", lists);
            return o;
        } catch (JSONException e) { throw new IOException(e); }
    }

    public Playlist create(String name) {
        Playlist p = new Playlist(UUID.randomUUID().toString(), name.trim());
        playlists.put(p.id, p);
        return p;
    }

    public boolean contains(Playlist p, Track t) {
        for (Track item : p.tracks) if (item.key.equals(t.key)) return true;
        return false;
    }

    public void replaceCatalog(Collection<Track> tracks) {
        catalog.clear();
        for (Track t : tracks) catalog.put(t.key, t);
        for (String key : new ArrayList<>(favorites.keySet()))
            if (catalog.containsKey(key)) favorites.put(key, catalog.get(key));
        for (Playlist p : playlists.values()) for (int i = 0; i < p.tracks.size(); i++) {
            Track fresh = catalog.get(p.tracks.get(i).key);
            if (fresh != null) p.tracks.set(i, fresh);
        }
    }

    public static JSONObject read(AtomicFile file) throws IOException, JSONException {
        try (FileInputStream in = file.openRead(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[8192]; int n;
            while ((n = in.read(b)) != -1) out.write(b, 0, n);
            return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
        }
    }

    public static void write(AtomicFile file, JSONObject o) throws IOException {
        FileOutputStream out = null;
        try {
            out = file.startWrite();
            out.write(o.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch (IOException e) {
            if (out != null) file.failWrite(out);
            throw e;
        }
    }
}
