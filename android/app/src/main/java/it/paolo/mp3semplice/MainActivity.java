package it.paolo.mp3semplice;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int AUDIO_PERMISSION = 11, PICK_FOLDER = 12;
    private static final int BG = Color.rgb(17, 25, 29), SURFACE = Color.rgb(29, 40, 45);
    private static final int TEXT = Color.rgb(244, 247, 248), MUTED = Color.rgb(171, 188, 194), ACCENT = Color.rgb(113, 227, 200);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService scanner = Executors.newSingleThreadExecutor();
    private final ArrayList<Row> rows = new ArrayList<>();
    private final ArrayList<Track> visibleTracks = new ArrayList<>();
    private final Button[] tabs = new Button[3];
    private MusicLibrary library;
    private PlaybackService playback;
    private boolean binding, scanning, seeking, active, previousPermission;
    private int tab;
    private String selectedFolder, selectedPlaylist;
    private String searchText = "";
    private TextView location, status, nowTitle, nowDetail, time;
    private Button contextAction, playlistMenu, scanButton, playButton, shuffleButton, repeatButton, currentStar;
    private EditText search;
    private SeekBar seek;
    private RowAdapter adapter;
    private ArrayList<Track> pendingQueue;
    private int pendingIndex;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            playback = ((PlaybackService.LocalBinder) binder).service();
            playback.onChange = () -> { updatePlayer(); adapter.notifyDataSetChanged(); };
            if (pendingQueue != null) {
                ArrayList<Track> q = pendingQueue; pendingQueue = null;
                beginPlayback(q, pendingIndex);
            }
            updatePlayer(); adapter.notifyDataSetChanged();
        }
        @Override public void onServiceDisconnected(ComponentName name) { playback = null; updatePlayer(); }
    };

    private final Runnable ticker = new Runnable() {
        @Override public void run() { if (active) { updatePlayer(); handler.postDelayed(this, 500); } }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        library = MusicLibrary.get(this);
        if (state != null) {
            tab = state.getInt("tab"); selectedFolder = state.getString("folder");
            selectedPlaylist = state.getString("playlist"); searchText = state.getString("search", "");
        }
        buildUi(); render();
        previousPermission = audioAllowed();
        if (previousPermission || !library.roots.isEmpty()) scanLibrary();
        if (!library.loadError.isEmpty()) toast(library.loadError);
        if (Build.VERSION.SDK_INT >= 33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
    }

    private int dp(float size) { return Math.round(getResources().getDisplayMetrics().density * size); }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout line() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    private TextView text(String value, int size, int color) {
        TextView v = new TextView(this); v.setText(value); v.setTextSize(size); v.setTextColor(color); return v;
    }
    private Button button(String title, View.OnClickListener listener) {
        Button b = new Button(this); b.setText(title); b.setTextSize(14); b.setTextColor(TEXT); b.setAllCaps(false);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(dp(48)); b.setPadding(dp(7), dp(4), dp(7), dp(4));
        b.setOnClickListener(listener); return b;
    }
    private GradientDrawable surface(int color, int radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    private void weighted(LinearLayout row, View v, float weight) { row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)); }

    private void buildUi() {
        LinearLayout root = column(); root.setBackgroundColor(BG);
        root.setPadding(dp(12), dp(8), dp(12), dp(8));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                root.setPadding(dp(12) + safe.left, dp(8) + safe.top, dp(12) + safe.right, dp(8) + safe.bottom);
            } else root.setPadding(dp(12) + insets.getSystemWindowInsetLeft(), dp(8) + insets.getSystemWindowInsetTop(),
                dp(12) + insets.getSystemWindowInsetRight(), dp(8) + insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout header = line();
        LinearLayout heading = column();
        TextView title = text("MaoP3", 25, TEXT); title.setTypeface(null, Typeface.BOLD);
        heading.addView(title); heading.addView(text("La tua musica, offline", 13, ACCENT));
        weighted(header, heading, 1);
        Button menu = button("⋮", v -> appMenu()); menu.setTextSize(24); menu.setContentDescription("Altre opzioni");
        header.addView(menu, new LinearLayout.LayoutParams(dp(48), dp(52))); root.addView(header);

        LinearLayout actions = line();
        scanButton = button("Scansiona", v -> requestScan());
        weighted(actions, scanButton, 1); weighted(actions, button("Aggiungi cartella", v -> chooseFolder()), 1);
        root.addView(actions);
        LinearLayout navigation = line();
        String[] labels = { "Cartelle", "Playlist", "Preferiti" };
        for (int i = 0; i < 3; i++) {
            final int index = i;
            tabs[i] = button(labels[i], v -> { tab = index; selectedFolder = null; selectedPlaylist = null; clearSearch(); render(); });
            weighted(navigation, tabs[i], 1);
        }
        root.addView(navigation);

        LinearLayout context = line();
        location = text("Cartelle", 15, TEXT); location.setMaxLines(2); location.setPadding(dp(4), dp(6), dp(4), dp(6));
        location.setOnClickListener(v -> backToList());
        weighted(context, location, 1);
        contextAction = button("", v -> contextClick()); context.addView(contextAction);
        playlistMenu = button("⋮", v -> playlistOptions()); playlistMenu.setContentDescription("Opzioni playlist");
        context.addView(playlistMenu, new LinearLayout.LayoutParams(dp(48), dp(48))); root.addView(context);

        search = new EditText(this); search.setSingleLine(true); search.setTextSize(15); search.setTextColor(TEXT);
        search.setHintTextColor(MUTED); search.setHint("Cerca nell'elenco"); search.setPadding(dp(8), dp(6), dp(8), dp(6));
        search.setBackground(surface(SURFACE, 8)); search.setMinHeight(dp(42)); search.setText(searchText);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { searchText = s.toString(); render(); }
            public void afterTextChanged(Editable e) {}
        });
        root.addView(search);
        status = text("", 12, MUTED); status.setPadding(dp(4), dp(5), dp(4), dp(5)); root.addView(status);
        ListView list = new ListView(this); list.setDividerHeight(dp(1)); list.setDivider(new android.graphics.drawable.ColorDrawable(SURFACE));
        adapter = new RowAdapter(); list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Row row = rows.get(position);
            if (row.track != null) beginPlayback(new ArrayList<>(visibleTracks), visibleTracks.indexOf(row.track));
            else if (row.kind == 1) { selectedFolder = row.id; clearSearch(); render(); }
            else if (row.kind == 2) { selectedPlaylist = row.id; clearSearch(); render(); }
            ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(), 0);
            search.clearFocus();
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            Row row = rows.get(position);
            if (row.track != null) trackOptions(row.track);
            else if (row.kind == 2) { selectedPlaylist = row.id; render(); playlistOptions(); }
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout player = column(); player.setPadding(dp(8), dp(7), dp(8), dp(4)); player.setBackground(surface(SURFACE, 12));
        LinearLayout now = line(); nowTitle = text("Scegli un MP3", 16, TEXT); nowTitle.setTypeface(null, Typeface.BOLD); nowTitle.setMaxLines(2);
        nowTitle.setOnClickListener(v -> { if (playback != null && playback.current() != null) trackOptions(playback.current()); });
        weighted(now, nowTitle, 1);
        currentStar = button("☆", v -> { if (playback != null && playback.current() != null) toggleFavorite(playback.current()); });
        currentStar.setTextSize(25); currentStar.setContentDescription("Aggiungi o rimuovi il brano attuale dai preferiti");
        now.addView(currentStar, new LinearLayout.LayoutParams(dp(48), dp(48))); player.addView(now);
        nowDetail = text("Tocca un file nell'elenco", 12, MUTED); nowDetail.setMaxLines(1); player.addView(nowDetail);
        seek = new SeekBar(this); seek.setContentDescription("Posizione nel brano");
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar b) { seeking = true; }
            public void onStopTrackingTouch(SeekBar b) { if (playback != null) playback.seek(b.getProgress()); seeking = false; }
            public void onProgressChanged(SeekBar b, int value, boolean user) {
                if (user && playback != null) time.setText(Track.clock(value) + "  /  " + Track.clock(playback.duration()));
            }
        });
        player.addView(seek); time = text("0:00  /  0:00", 12, MUTED); time.setGravity(Gravity.END); player.addView(time);
        LinearLayout controls = line();
        Button prev = button("⏮", v -> { if (playback != null) playback.previous(); });
        prev.setTextSize(26); prev.setContentDescription("Brano precedente"); weighted(controls, prev, 1);
        playButton = button("▶  Riproduci", v -> {
            if (playback != null && playback.current() != null) {
                if (!playback.isPlaying() && !playback.isLoading()) startForegroundService(new Intent(this, PlaybackService.class).setAction(PlaybackService.START));
                playback.toggle();
            } else if (!visibleTracks.isEmpty()) beginPlayback(new ArrayList<>(visibleTracks), 0);
            else toast("Apri una cartella e tocca un file MP3.");
        });
        playButton.setTextSize(18); playButton.setTextColor(ACCENT); playButton.setMinHeight(dp(58)); weighted(controls, playButton, 2.4f);
        Button next = button("⏭", v -> { if (playback != null) playback.next(); });
        next.setTextSize(26); next.setContentDescription("Brano successivo"); weighted(controls, next, 1); player.addView(controls);
        LinearLayout modes = line();
        shuffleButton = button("Casuale: no", v -> { if (playback != null) playback.setShuffle(!playback.shuffled()); });
        repeatButton = button("Ripeti: no", v -> { if (playback != null) playback.cycleRepeat(); });
        weighted(modes, shuffleButton, 1); weighted(modes, repeatButton, 1); player.addView(modes);
        root.addView(player);
        setContentView(root); root.requestApplyInsets();
        root.setFocusableInTouchMode(true); root.requestFocus();
    }

    private void clearSearch() { searchText = ""; if (search != null) search.setText(""); }
    private boolean matches(String name) { return name.toLowerCase(Locale.ITALY).contains(searchText.trim().toLowerCase(Locale.ITALY)); }
    private final Comparator<Track> trackComparator = (a, b) -> a.name.compareToIgnoreCase(b.name);

    private void render() {
        if (adapter == null) return;
        rows.clear(); visibleTracks.clear();
        for (int i = 0; i < 3; i++) { tabs[i].setTextColor(i == tab ? ACCENT : MUTED); tabs[i].setTypeface(null, i == tab ? Typeface.BOLD : Typeface.NORMAL); }
        playlistMenu.setVisibility(tab == 1 && selectedPlaylist != null ? View.VISIBLE : View.GONE);
        if (tab == 0 && selectedFolder == null) {
            location.setText("Cartelle"); contextAction.setText("Tutti gli MP3");
            TreeMap<String, Integer> folders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (Track t : library.catalog.values()) folders.put(t.folder, folders.getOrDefault(t.folder, 0) + 1);
            for (Map.Entry<String, Integer> e : folders.entrySet()) if (matches(e.getKey()))
                rows.add(new Row(1, e.getKey(), e.getKey(), e.getValue() + " file MP3", null));
        } else if (tab == 1 && selectedPlaylist == null) {
            location.setText("Playlist"); contextAction.setText("Nuova playlist");
            for (MusicLibrary.Playlist p : library.playlists.values()) if (matches(p.name))
                rows.add(new Row(2, p.id, p.name, p.tracks.size() + " file MP3", null));
        } else {
            ArrayList<Track> tracks = new ArrayList<>();
            if (tab == 0) {
                String label = "*".equals(selectedFolder) ? "Tutti gli MP3" : selectedFolder;
                location.setText("‹  " + label); location.setContentDescription("Torna alle cartelle. " + label);
                for (Track t : library.catalog.values()) if ("*".equals(selectedFolder) || t.folder.equals(selectedFolder)) tracks.add(t);
                Collections.sort(tracks, trackComparator);
            } else if (tab == 2) {
                location.setText("Preferiti"); tracks.addAll(library.favorites.values()); Collections.sort(tracks, trackComparator);
            } else {
                MusicLibrary.Playlist p = library.playlists.get(selectedPlaylist);
                if (p == null) { selectedPlaylist = null; render(); return; }
                location.setText("‹  " + p.name); location.setContentDescription("Torna alle playlist. " + p.name); tracks.addAll(p.tracks);
            }
            contextAction.setText("Riproduci tutti");
            for (Track t : tracks) if (matches(t.name)) { visibleTracks.add(t); rows.add(new Row(0, t.key, t.name, t.duration > 0 ? Track.clock(t.duration) : "MP3", t)); }
        }
        if (rows.isEmpty()) {
            String empty;
            if (!searchText.trim().isEmpty()) empty = "Nessun risultato per questa ricerca.";
            else if (tab == 2) empty = "Tocca la stella accanto a un MP3 per aggiungerlo ai preferiti.";
            else if (tab == 1 && selectedPlaylist == null) empty = "Crea una playlist. Poi usa ⋮ accanto ai file per aggiungere i brani.";
            else if (tab == 1) empty = "La playlist è vuota. Apri Cartelle e usa ⋮ accanto a un MP3 per aggiungerlo.";
            else empty = "Premi Scansiona e consenti l'accesso a Musica e audio. Puoi anche usare Aggiungi cartella.";
            rows.add(new Row(3, "", empty, "", null));
        }
        if (!scanning) status.setText(library.catalog.size() + " MP3 sul telefono" + (!visibleTracks.isEmpty() ? "  ·  " + visibleTracks.size() + " nell'elenco" : ""));
        adapter.notifyDataSetChanged(); updatePlayer();
    }

    private void contextClick() {
        if (tab == 0 && selectedFolder == null) { selectedFolder = "*"; clearSearch(); render(); }
        else if (tab == 1 && selectedPlaylist == null) promptPlaylist(null, null);
        else if (!visibleTracks.isEmpty()) beginPlayback(new ArrayList<>(visibleTracks), 0);
        else toast("Nessun MP3 in questo elenco.");
    }

    private void backToList() {
        if (selectedFolder != null || selectedPlaylist != null) { selectedFolder = null; selectedPlaylist = null; clearSearch(); render(); }
    }
    private void back() {
        if (!searchText.isEmpty()) { clearSearch(); render(); }
        else if (selectedFolder != null || selectedPlaylist != null) backToList();
        else finish();
    }
    @Override public void onBackPressed() { back(); }

    private void beginPlayback(ArrayList<Track> tracks, int index) {
        if (tracks.isEmpty()) return;
        if (playback == null) { pendingQueue = tracks; pendingIndex = Math.max(0, index); return; }
        startForegroundService(new Intent(this, PlaybackService.class).setAction(PlaybackService.START));
        playback.playQueue(tracks, Math.max(0, index));
    }

    private void updatePlayer() {
        if (nowTitle == null) return;
        Track t = playback == null ? null : playback.current();
        boolean playing = playback != null && playback.isPlaying();
        nowTitle.setText(t == null ? "Scegli un MP3" : t.name);
        nowDetail.setText(t == null ? "Tocca un file nell'elenco" : playback.isLoading() ? "Apertura del file…" : (playback.queueIndex() + 1) + " di " + playback.queueSize() + "  ·  " + t.folder);
        playButton.setText(playing ? "Ⅱ  Pausa" : "▶  Riproduci"); playButton.setContentDescription(playing ? "Pausa" : "Riproduci");
        currentStar.setText(t != null && library.favorites.containsKey(t.key) ? "★" : "☆"); currentStar.setTextColor(ACCENT); currentStar.setEnabled(t != null);
        if (!seeking) {
            long duration = playback == null ? 0 : playback.duration(), position = playback == null ? 0 : playback.position();
            seek.setMax((int)Math.min(Integer.MAX_VALUE, Math.max(1, duration))); seek.setProgress((int)Math.min(Integer.MAX_VALUE, position));
            seek.setEnabled(t != null && duration > 0); time.setText(Track.clock(position) + "  /  " + Track.clock(duration));
        }
        shuffleButton.setText(playback != null && playback.shuffled() ? "Casuale: sì" : "Casuale: no");
        int repeat = playback == null ? 0 : playback.repeatMode(); repeatButton.setText(repeat == 1 ? "Ripeti: tutti" : repeat == 2 ? "Ripeti: uno" : "Ripeti: no");
    }

    private void saveLibrary() { library.saveAsync(message -> { if (!isDestroyed()) toast(message); }); }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }
    private void toggleFavorite(Track t) {
        if (library.favorites.containsKey(t.key)) library.favorites.remove(t.key); else library.favorites.put(t.key, t);
        saveLibrary(); render();
    }

    private void trackOptions(Track t) {
        ArrayList<String> options = new ArrayList<>();
        options.add("Aggiungi a una playlist");
        options.add(library.favorites.containsKey(t.key) ? "Rimuovi dai preferiti" : "Aggiungi ai preferiti");
        if (tab == 1 && selectedPlaylist != null) { options.add("Rimuovi da questa playlist"); options.add("Sposta su nella playlist"); options.add("Sposta giù nella playlist"); }
        new AlertDialog.Builder(this).setTitle(t.name).setItems(options.toArray(new String[0]), (d, which) -> {
            if (which == 0) choosePlaylist(t);
            else if (which == 1) toggleFavorite(t);
            else {
                MusicLibrary.Playlist p = library.playlists.get(selectedPlaylist);
                if (p == null) return;
                int at = -1; for (int i = 0; i < p.tracks.size(); i++) if (p.tracks.get(i).key.equals(t.key)) { at = i; break; }
                if (at < 0) return;
                if (which == 2) p.tracks.remove(at);
                else if (which == 3 && at > 0) Collections.swap(p.tracks, at, at - 1);
                else if (which == 4 && at < p.tracks.size() - 1) Collections.swap(p.tracks, at, at + 1);
                saveLibrary(); render();
            }
        }).show();
    }

    private void choosePlaylist(Track t) {
        ArrayList<MusicLibrary.Playlist> lists = new ArrayList<>(library.playlists.values());
        String[] names = new String[lists.size() + 1];
        names[0] = "+ Nuova playlist";
        for (int i = 0; i < lists.size(); i++) names[i + 1] = lists.get(i).name;
        new AlertDialog.Builder(this).setTitle("Aggiungi a playlist").setItems(names, (d, which) -> {
            if (which == 0) promptPlaylist(null, t);
            else addToPlaylist(lists.get(which - 1), t);
        }).show();
    }

    private void addToPlaylist(MusicLibrary.Playlist p, Track t) {
        if (library.contains(p, t)) { toast("Il brano è già nella playlist."); return; }
        p.tracks.add(t); saveLibrary(); render(); toast("Aggiunto a " + p.name);
    }

    private void promptPlaylist(MusicLibrary.Playlist existing, Track add) {
        EditText name = new EditText(this); name.setSingleLine(true); name.setHint("Nome della playlist"); name.setPadding(dp(20), dp(12), dp(20), dp(12));
        if (existing != null) { name.setText(existing.name); name.selectAll(); }
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(existing == null ? "Nuova playlist" : "Rinomina playlist")
            .setView(name).setPositiveButton("Salva", null).setNegativeButton("Annulla", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = name.getText().toString().trim();
            if (value.isEmpty()) { name.setError("Inserisci un nome"); return; }
            if (value.length() > 120) { name.setError("Usa al massimo 120 caratteri"); return; }
            MusicLibrary.Playlist p = existing == null ? library.create(value) : existing; p.name = value;
            if (add != null && !library.contains(p, add)) p.tracks.add(add);
            saveLibrary(); render(); dialog.dismiss();
        }));
        dialog.show();
    }

    private void playlistOptions() {
        MusicLibrary.Playlist p = library.playlists.get(selectedPlaylist); if (p == null) return;
        new AlertDialog.Builder(this).setTitle(p.name).setItems(new String[] { "Rinomina", "Elimina playlist" }, (d, which) -> {
            if (which == 0) promptPlaylist(p, null);
            else new AlertDialog.Builder(this).setTitle("Eliminare questa playlist?")
                .setMessage("I file MP3 rimangono sul telefono.")
                .setPositiveButton("Elimina", (dd, w) -> { library.playlists.remove(p.id); selectedPlaylist = null; saveLibrary(); render(); })
                .setNegativeButton("Annulla", null).show();
        }).show();
    }

    private String audioPermission() { return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE; }
    private boolean audioAllowed() { return checkSelfPermission(audioPermission()) == PackageManager.PERMISSION_GRANTED; }

    private void requestScan() {
        if (scanning) return;
        if (audioAllowed()) { scanLibrary(); return; }
        boolean asked = getPreferences(MODE_PRIVATE).getBoolean("asked_audio", false);
        if (asked && !shouldShowRequestPermissionRationale(audioPermission())) {
            new AlertDialog.Builder(this).setTitle("Accesso alla musica")
                .setMessage("Per cercare tutti gli MP3, abilita il permesso Musica e audio nelle impostazioni. Puoi anche scegliere una singola cartella.")
                .setPositiveButton("Impostazioni", (d, w) -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                .setNeutralButton("Scegli cartella", (d, w) -> chooseFolder()).setNegativeButton("Annulla", null).show();
        } else {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked_audio", true).apply();
            requestPermissions(new String[] { audioPermission() }, AUDIO_PERMISSION);
        }
    }

    private void chooseFolder() {
        if (scanning) { toast("Attendi il completamento della scansione."); return; }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(intent, PICK_FOLDER); }
        catch (RuntimeException e) { toast("Il selettore cartelle non è disponibile. Usa Scansiona."); }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == AUDIO_PERMISSION) {
            previousPermission = audioAllowed();
            if (!previousPermission) toast("Puoi usare Aggiungi cartella anche senza il permesso di scansione generale.");
            scanLibrary();
        }
    }

    @Override public void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_FOLDER || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!LibraryScanner.isLocalTree(uri)) { toast("Scegli una cartella nella memoria del telefono o nella scheda SD."); return; }
        try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (SecurityException e) { toast("Accesso alla cartella non concesso. Selezionala di nuovo."); return; }
        if (!library.roots.contains(uri.toString())) library.roots.add(uri.toString());
        saveLibrary(); scanLibrary();
    }

    private void scanLibrary() {
        if (scanning) return;
        scanning = true; scanButton.setEnabled(false); scanButton.setText("Scansione…"); status.setText("Ricerca degli MP3 locali…");
        ArrayList<String> roots = new ArrayList<>(library.roots); boolean media = audioAllowed();
        scanner.execute(() -> {
            LibraryScanner.Result result = LibraryScanner.scan(getApplicationContext(), media, roots);
            handler.post(() -> {
                if (isDestroyed()) return;
                scanning = false; scanButton.setEnabled(true); scanButton.setText("Scansiona");
                library.replaceCatalog(result.tracks.values()); saveLibrary(); render();
                if (!result.warnings.isEmpty()) new AlertDialog.Builder(this).setTitle("Scansione completata")
                    .setMessage(result.warnings.get(0)).setPositiveButton("OK", null).show();
            });
        });
    }

    private void appMenu() {
        new AlertDialog.Builder(this).setTitle("MaoP3").setItems(new String[] { "Cartelle aggiunte", "Ferma riproduzione", "Informazioni" }, (d, which) -> {
            if (which == 0) manageRoots();
            else if (which == 1) { if (playback != null) playback.stopPlayback(); }
            else new AlertDialog.Builder(this).setTitle("MaoP3 1.1.0")
                .setMessage("File MP3 locali, playlist e preferiti.\n\nNessun account, pubblicità o permesso Internet. I brani originali non vengono modificati.\n\n★ Preferiti\n⋮ Opzioni del file\n\nLe playlist e i preferiti vengono conservati sul telefono. La disinstallazione rimuove questi elenchi.")
                .setPositiveButton("OK", null).show();
        }).show();
    }

    private void manageRoots() {
        if (library.roots.isEmpty()) { toast("Non hai aggiunto cartelle manualmente. Usa Aggiungi cartella."); return; }
        String[] labels = new String[library.roots.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = Uri.decode(Uri.parse(library.roots.get(i)).getLastPathSegment());
        new AlertDialog.Builder(this).setTitle("Tocca una cartella per rimuoverla").setItems(labels, (d, which) -> {
            if (scanning) { toast("Attendi la fine della scansione."); return; }
            String root = library.roots.remove(which);
            try { getContentResolver().releasePersistableUriPermission(Uri.parse(root), Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (SecurityException ignored) {}
            saveLibrary(); scanLibrary();
        }).setNegativeButton("Chiudi", null).show();
    }

    @Override protected void onStart() {
        super.onStart(); active = true;
        binding = bindService(new Intent(this, PlaybackService.class), connection, Context.BIND_AUTO_CREATE);
        handler.post(ticker);
    }
    @Override protected void onResume() {
        super.onResume();
        boolean allowed = audioAllowed();
        if (allowed && !previousPermission) scanLibrary();
        previousPermission = allowed;
    }
    @Override protected void onStop() {
        active = false; handler.removeCallbacks(ticker);
        if (playback != null) playback.onChange = null;
        if (binding) { unbindService(connection); binding = false; }
        playback = null; super.onStop();
    }
    @Override protected void onDestroy() { scanner.shutdownNow(); super.onDestroy(); }
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("tab", tab); out.putString("folder", selectedFolder); out.putString("playlist", selectedPlaylist); out.putString("search", searchText);
        super.onSaveInstanceState(out);
    }

    private static final class Row {
        final int kind; final String id, title, subtitle; final Track track;
        Row(int kind, String id, String title, String subtitle, Track track) { this.kind = kind; this.id = id; this.title = title; this.subtitle = subtitle; this.track = track; }
    }
    private final class Holder {
        TextView title, subtitle; Button star, more;
    }
    private final class RowAdapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public boolean isEnabled(int i) { return rows.get(i).kind != 3; }
        @Override public View getView(int position, View reusable, ViewGroup parent) {
            Holder h;
            if (reusable == null) {
                LinearLayout line = line(); line.setMinimumHeight(dp(72)); line.setPadding(dp(5), dp(5), 0, dp(5));
                h = new Holder(); LinearLayout names = column(); h.title = text("", 17, TEXT); h.title.setMaxLines(2);
                h.subtitle = text("", 12, MUTED); names.addView(h.title); names.addView(h.subtitle); weighted(line, names, 1);
                h.star = button("☆", null); h.star.setTextSize(24); h.star.setTextColor(ACCENT);
                line.addView(h.star, new LinearLayout.LayoutParams(dp(48), dp(48)));
                h.more = button("⋮", null); h.more.setTextSize(24); line.addView(h.more, new LinearLayout.LayoutParams(dp(48), dp(48)));
                reusable = line; reusable.setTag(h);
            } else h = (Holder) reusable.getTag();
            Row row = rows.get(position); h.title.setText(row.title); h.subtitle.setText(row.subtitle);
            Track current = playback == null ? null : playback.current();
            h.title.setTextColor(row.track != null && current != null && current.key.equals(row.track.key) ? ACCENT : TEXT);
            h.star.setVisibility(row.track == null ? View.GONE : View.VISIBLE); h.more.setVisibility(row.track == null ? View.GONE : View.VISIBLE);
            if (row.track != null) {
                h.star.setText(library.favorites.containsKey(row.id) ? "★" : "☆");
                h.star.setContentDescription((library.favorites.containsKey(row.id) ? "Rimuovi dai preferiti: " : "Aggiungi ai preferiti: ") + row.title);
                h.star.setOnClickListener(v -> toggleFavorite(row.track)); h.more.setContentDescription("Opzioni: " + row.title);
                h.more.setOnClickListener(v -> trackOptions(row.track));
            }
            h.star.setFocusable(false); h.more.setFocusable(false);
            return reusable;
        }
    }
}
