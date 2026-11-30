package it.paolo.mp3semplice;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;

/** Reads local media and explicitly selected local document trees only. */
public final class LibraryScanner {
    public static final class Result {
        public final LinkedHashMap<String, Track> tracks = new LinkedHashMap<>();
        public final ArrayList<String> warnings = new ArrayList<>();
    }

    public static boolean isLocalTree(Uri uri) {
        return "content".equals(uri.getScheme()) && (
            "com.android.externalstorage.documents".equals(uri.getAuthority()) ||
            "com.android.providers.downloads.documents".equals(uri.getAuthority()));
    }

    public static boolean isLocalAudio(Uri uri) {
        return "content".equals(uri.getScheme()) && ("media".equals(uri.getAuthority()) || isLocalTree(uri));
    }

    public static Result scan(Context context, boolean includeMedia, ArrayList<String> roots) {
        Result result = new Result();
        if (includeMedia) scanMedia(context, result);
        for (String root : roots) {
            if (Thread.currentThread().isInterrupted()) break;
            Uri uri = Uri.parse(root);
            if (!isLocalTree(uri)) continue;
            try { scanTree(context.getContentResolver(), uri, result); }
            catch (RuntimeException e) { result.warnings.add("Una cartella non è accessibile. Selezionala di nuovo con Aggiungi cartella."); }
        }
        return result;
    }

    private static String storageLabel(String volume) {
        return "external_primary".equals(volume) || "primary".equals(volume)
            ? "Memoria interna" : "Scheda " + volume;
    }

    private static String folder(String volume, String path) {
        String p = path == null ? "" : path;
        while (p.endsWith("/")) p = p.substring(0, p.length() - 1);
        return storageLabel(volume) + (p.isEmpty() ? "" : " / " + p);
    }

    private static void scanMedia(Context context, Result result) {
        try {
            Set<String> volumes = MediaStore.getExternalVolumeNames(context);
            for (String volume : volumes) {
                Uri base = MediaStore.Audio.Media.getContentUri(volume);
                try (Cursor c = context.getContentResolver().query(base, new String[] {
                    MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DURATION
                }, MediaStore.Audio.Media.IS_PENDING + "=0", null, null)) {
                    if (c == null) continue;
                    while (c.moveToNext() && !Thread.currentThread().isInterrupted()) {
                        String name = c.getString(1);
                        if (!Track.isMp3(name)) continue;
                        String path = c.getString(2);
                        String uri = ContentUris.withAppendedId(base, c.getLong(0)).toString();
                        Track t = new Track(Track.physicalKey(volume, path, name), uri, name, folder(volume, path), c.getLong(3));
                        result.tracks.put(t.key, t);
                    }
                } catch (RuntimeException e) {
                    result.warnings.add("Non è stato possibile leggere " + storageLabel(volume) + ". Controlla il permesso Musica e audio.");
                }
            }
        } catch (RuntimeException e) { result.warnings.add("L'archivio audio del telefono non è disponibile."); }
    }

    private static void scanTree(ContentResolver resolver, Uri tree, Result result) {
        ArrayDeque<String> pending = new ArrayDeque<>();
        HashSet<String> visited = new HashSet<>();
        pending.add(DocumentsContract.getTreeDocumentId(tree));
        while (!pending.isEmpty() && !Thread.currentThread().isInterrupted()) {
            String parent = pending.removeFirst();
            if (!visited.add(parent)) continue;
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent);
            try (Cursor c = resolver.query(children, new String[] {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_FLAGS
            }, null, null, null)) {
                if (c == null) continue;
                while (c.moveToNext() && !Thread.currentThread().isInterrupted()) {
                    String id = c.getString(0), name = c.getString(1), mime = c.getString(2);
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) { pending.add(id); continue; }
                    if (!Track.isMp3(name) || (c.getInt(3) & DocumentsContract.Document.FLAG_VIRTUAL_DOCUMENT) != 0) continue;
                    Uri uri = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                    String key = "document:" + uri, group = "Cartella selezionata";
                    if ("com.android.externalstorage.documents".equals(tree.getAuthority()) && id.contains(":")) {
                        int colon = id.indexOf(':');
                        String volume = id.substring(0, colon), path = id.substring(colon + 1);
                        int slash = path.lastIndexOf('/');
                        String directory = slash < 0 ? "" : path.substring(0, slash + 1);
                        key = Track.physicalKey(volume, directory, name);
                        group = folder(volume, directory);
                    } else {
                        group = "Download / " + parent;
                    }
                    if (!result.tracks.containsKey(key)) result.tracks.put(key, new Track(key, uri.toString(), name, group, 0));
                }
            }
        }
    }
}
