package it.paolo.mp3semplice;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.AtomicFile;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

public final class PlaybackService extends Service {
    public static final String START = "it.paolo.mp3semplice.START";
    private static final String PLAY = "it.paolo.mp3semplice.PLAY";
    private static final String PAUSE = "it.paolo.mp3semplice.PAUSE";
    private static final String NEXT = "it.paolo.mp3semplice.NEXT";
    private static final String PREVIOUS = "it.paolo.mp3semplice.PREVIOUS";
    private static final String STOP = "it.paolo.mp3semplice.STOP";
    private static final String CHANNEL = "local_playback";
    private static final int NOTIFICATION = 10;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<Track> queue = new ArrayList<>();
    private final QueueOrder order = new QueueOrder();
    private final Binder binder = new LocalBinder();
    private MediaPlayer player;
    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focusRequest;
    private AudioAttributes attributes;
    private AtomicFile bookmark;
    private boolean ready, loading, wantsPlay, foreground, resumeAfterFocus, hasFocus;
    private long savedPosition;
    public Runnable onChange;

    public final class LocalBinder extends Binder {
        public PlaybackService service() { return PlaybackService.this; }
    }

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { pause(true); }
    };

    private final Runnable saveTick = new Runnable() {
        @Override public void run() {
            if (isPlaying()) persist();
            handler.postDelayed(this, 15000);
        }
    };

    private final Runnable leaveForeground = () -> {
        if (!isPlaying() && !loading) {
            stopForeground(STOP_FOREGROUND_DETACH);
            foreground = false;
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        bookmark = new AtomicFile(new File(getFilesDir(), "playback.json"));
        attributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
        audio = getSystemService(AudioManager.class);
        focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(this::focusChanged, handler).build();
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Riproduzione musica", NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Comandi per la musica presente sul telefono");
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        session = new MediaSession(this, "MaoP3");
        session.setPlaybackToLocal(attributes);
        session.setSessionActivity(PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { play(); }
            @Override public void onPause() { pause(true); }
            @Override public void onSkipToNext() { next(); }
            @Override public void onSkipToPrevious() { previous(); }
            @Override public void onSeekTo(long position) { seek(position); }
            @Override public void onStop() { stopPlayback(); }
        }, handler);
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisyReceiver, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisyReceiver, filter);
        restore();
        handler.postDelayed(saveTick, 15000);
    }

    @Override public IBinder onBind(Intent intent) { return binder; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (START.equals(action)) {
            if (current() != null) promote();
            else { stopForeground(STOP_FOREGROUND_REMOVE); foreground = false; stopSelf(startId); }
        } else if (PLAY.equals(action)) play();
        else if (PAUSE.equals(action)) pause(true);
        else if (NEXT.equals(action)) next();
        else if (PREVIOUS.equals(action)) previous();
        else if (STOP.equals(action)) stopPlayback();
        // Never start sound automatically after the system kills this process.
        return START_NOT_STICKY;
    }

    public Track current() {
        int index = order.index();
        return index >= 0 && index < queue.size() ? queue.get(index) : null;
    }
    public boolean isPlaying() { return ready && player != null && player.isPlaying(); }
    public boolean isLoading() { return loading; }
    public boolean shuffled() { return order.shuffled(); }
    public int repeatMode() { return order.repeatMode(); }
    public int queueSize() { return queue.size(); }
    public int queueIndex() { return order.index(); }
    public long duration() { return ready && player != null ? player.getDuration() : current() == null ? 0 : current().duration; }
    public long position() { return ready && player != null ? player.getCurrentPosition() : savedPosition; }

    public void playQueue(List<Track> tracks, int selected) {
        if (tracks.isEmpty()) return;
        queue.clear(); queue.addAll(tracks);
        order.reset(queue.size(), selected);
        savedPosition = 0;
        loadCurrent(true);
    }

    private boolean promote() {
        try {
            startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            foreground = true;
            handler.removeCallbacks(leaveForeground);
            return true;
        } catch (RuntimeException e) {
            Toast.makeText(this, "Apri MaoP3 e premi Riproduci per continuare.", Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private boolean acquireFocus() {
        if (hasFocus) return true;
        hasFocus = audio.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if (!hasFocus) Toast.makeText(this, "Audio occupato da un'altra app o da una chiamata. Riprova tra poco.", Toast.LENGTH_LONG).show();
        return hasFocus;
    }

    private void loadCurrent(boolean autoplay) {
        Track track = current();
        if (track == null) return;
        releasePlayer();
        wantsPlay = autoplay;
        Uri uri = Uri.parse(track.uri);
        if (!LibraryScanner.isLocalAudio(uri)) { fail("È possibile riprodurre soltanto file locali."); return; }
        loading = true;
        session.setActive(true);
        if (autoplay && (!promote() || !acquireFocus())) {
            loading = false; wantsPlay = false; changed(); scheduleIdle(); return;
        }
        MediaPlayer mp = new MediaPlayer();
        player = mp;
        mp.setAudioAttributes(attributes);
        mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
        mp.setOnPreparedListener(prepared -> {
            if (prepared != player) return;
            ready = true; loading = false;
            if (savedPosition > 0 && savedPosition < prepared.getDuration()) prepared.seekTo((int) savedPosition);
            savedPosition = 0;
            if (wantsPlay && acquireFocus()) prepared.start();
            else wantsPlay = false;
            changed(); persist();
            if (!isPlaying()) scheduleIdle();
        });
        mp.setOnCompletionListener(done -> {
            if (done != player) return;
            int next = order.next(false);
            if (next >= 0) { savedPosition = 0; loadCurrent(true); }
            else { wantsPlay = false; done.seekTo(0); pause(true); }
        });
        mp.setOnErrorListener((failed, what, extra) -> {
            if (failed == player) fail("Impossibile leggere questo MP3. Verifica che sia ancora presente e accessibile, poi premi Scansiona.");
            return true;
        });
        try { mp.setDataSource(this, uri); mp.prepareAsync(); changed(); }
        catch (Exception e) { fail("File non accessibile. Premi Scansiona oppure seleziona di nuovo la sua cartella."); }
    }

    public void play() {
        if (current() == null) return;
        resumeAfterFocus = false;
        if (!ready) {
            if (loading) {
                if (promote() && acquireFocus()) wantsPlay = true;
            } else loadCurrent(true);
            return;
        }
        if (!promote() || !acquireFocus()) return;
        wantsPlay = true;
        try { player.start(); changed(); persist(); }
        catch (RuntimeException e) { fail("Non è stato possibile avviare questo MP3."); }
    }

    public void toggle() { if (isPlaying() || (loading && wantsPlay)) pause(true); else play(); }

    public void pause(boolean abandonFocus) {
        wantsPlay = false;
        if (ready && player != null && player.isPlaying()) player.pause();
        if (abandonFocus) { resumeAfterFocus = false; releaseFocus(); }
        changed(); persist(); scheduleIdle();
    }

    public void next() {
        if (current() == null) return;
        if (order.next(true) < 0) { pause(true); return; }
        savedPosition = 0; loadCurrent(true);
    }

    public void previous() {
        if (current() == null) return;
        if (position() > 3000) { seek(0); return; }
        order.previous(); savedPosition = 0; loadCurrent(true);
    }

    public void seek(long milliseconds) {
        if (current() == null) return;
        long target = Math.max(0, Math.min(milliseconds, duration()));
        if (ready && player != null) player.seekTo((int) target);
        else savedPosition = target;
        updateSession(); persist();
    }

    public void setShuffle(boolean enabled) { order.setShuffle(enabled); changed(); persist(); }
    public void cycleRepeat() { order.setRepeat((order.repeatMode() + 1) % 3); changed(); persist(); }

    private void focusChanged(int focus) {
        if (focus == AudioManager.AUDIOFOCUS_GAIN) {
            hasFocus = true;
            if (resumeAfterFocus) { resumeAfterFocus = false; play(); }
        } else if (focus == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT || focus == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            boolean resume = isPlaying() || (loading && wantsPlay);
            hasFocus = false; pause(false); resumeAfterFocus = resume;
        } else if (focus == AudioManager.AUDIOFOCUS_LOSS) {
            hasFocus = false; resumeAfterFocus = false; pause(true);
        }
    }

    private void releaseFocus() { audio.abandonAudioFocusRequest(focusRequest); hasFocus = false; }
    private void scheduleIdle() { handler.removeCallbacks(leaveForeground); handler.postDelayed(leaveForeground, 180000); }

    private void releasePlayer() {
        if (player != null) { player.reset(); player.release(); player = null; }
        ready = false; loading = false;
    }

    private void fail(String message) {
        wantsPlay = false; savedPosition = 0;
        releasePlayer(); releaseFocus();
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        changed(); scheduleIdle(); persist();
    }

    public void stopPlayback() {
        pause(true); savedPosition = position(); releasePlayer();
        session.setActive(false);
        stopForeground(STOP_FOREGROUND_REMOVE); foreground = false;
        getSystemService(NotificationManager.class).cancel(NOTIFICATION);
        stopSelf();
        if (onChange != null) onChange.run();
    }

    private void changed() {
        updateSession();
        if (foreground) getSystemService(NotificationManager.class).notify(NOTIFICATION, notification());
        if (onChange != null) onChange.run();
    }

    private void updateSession() {
        Track track = current();
        if (track == null) return;
        session.setMetadata(new MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, track.name)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, track.name)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, track.folder)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, duration()).build());
        long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
            | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
            | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP;
        int state = loading ? PlaybackState.STATE_BUFFERING : isPlaying() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
        session.setPlaybackState(new PlaybackState.Builder().setActions(actions)
            .setState(state, position(), isPlaying() ? 1f : 0f).build());
    }

    private PendingIntent action(String name, int request) {
        return PendingIntent.getService(this, request, new Intent(this, PlaybackService.class).setAction(name),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification notification() {
        Track track = current();
        boolean playing = isPlaying() || (loading && wantsPlay);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_play)
            .setContentTitle(track == null ? "MaoP3" : track.name)
            .setContentText(track == null ? "Musica offline" : track.folder)
            .setContentIntent(PendingIntent.getActivity(this, 1, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
            .setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT).setOngoing(playing)
            .addAction(new Notification.Action.Builder(R.drawable.ic_previous, "Precedente", action(PREVIOUS, 11)).build())
            .addAction(new Notification.Action.Builder(playing ? R.drawable.ic_pause : R.drawable.ic_play,
                playing ? "Pausa" : "Riproduci", action(playing ? PAUSE : PLAY, 12)).build())
            .addAction(new Notification.Action.Builder(R.drawable.ic_next, "Successivo", action(NEXT, 13)).build())
            .addAction(new Notification.Action.Builder(R.drawable.ic_stop, "Ferma", action(STOP, 14)).build())
            .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2))
            .build();
    }

    private void persist() {
        if (current() == null) return;
        try {
            MusicLibrary.write(bookmark, new JSONObject().put("queue", MusicLibrary.trackArray(queue))
                .put("index", order.index()).put("position", position()).put("shuffle", order.shuffled())
                .put("repeat", order.repeatMode()));
        } catch (Exception e) { android.util.Log.w("MaoP3", "Posizione non salvata", e); }
    }

    private void restore() {
        try {
            JSONObject o = MusicLibrary.read(bookmark);
            JSONArray a = o.getJSONArray("queue");
            for (int i = 0; i < a.length(); i++) queue.add(Track.from(a.getJSONObject(i)));
            order.reset(queue.size(), o.optInt("index", 0));
            order.setShuffle(o.optBoolean("shuffle", false));
            order.setRepeat(o.optInt("repeat", 0));
            savedPosition = Math.max(0, o.optLong("position", 0));
        } catch (Exception ignored) { queue.clear(); order.reset(0, 0); }
    }

    @Override public void onDestroy() {
        persist(); onChange = null;
        handler.removeCallbacksAndMessages(null);
        unregisterReceiver(noisyReceiver);
        releasePlayer(); releaseFocus(); session.release();
        super.onDestroy();
    }
}
