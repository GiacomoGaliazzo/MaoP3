package it.paolo.mp3semplice.tests;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import it.paolo.mp3semplice.LibraryScanner;
import it.paolo.mp3semplice.MusicLibrary;
import it.paolo.mp3semplice.PlaybackService;
import it.paolo.mp3semplice.Track;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** End-to-end smoke test for an API 36 emulator containing 01_Prova.mp3 and 02_Prova.MP3. */
public final class SmokeInstrumentation extends Instrumentation {
    private int checks;
    private PlaybackService service;
    private Activity activity;
    private ServiceConnection connection;
    private void check(boolean value, String reason) { checks++; if (!value) throw new AssertionError(reason); }
    private boolean mainValue(BooleanSupplier supplier) {
        AtomicBoolean value = new AtomicBoolean(); runOnMainSync(() -> value.set(supplier.getAsBoolean())); return value.get();
    }
    private void until(BooleanSupplier supplier, long timeout) throws Exception {
        long end = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < end) { if (mainValue(supplier)) return; Thread.sleep(100); }
        final String[] state = new String[1];
        runOnMainSync(() -> state[0] = service == null ? "unbound" : "index=" + service.queueIndex()
            + ", playing=" + service.isPlaying() + ", loading=" + service.isLoading()
            + ", position=" + service.position() + ", duration=" + service.duration() + ", repeat=" + service.repeatMode());
        throw new AssertionError("Timeout waiting for player state: " + state[0]);
    }
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Context c = getTargetContext();
            activity = startActivitySync(new Intent(Intent.ACTION_MAIN).setClassName(c, "it.paolo.mp3semplice.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync(); Thread.sleep(1200);
            String[] permissions = c.getPackageManager().getPackageInfo(c.getPackageName(), android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions;
            check(!Arrays.asList(permissions).contains("android.permission.INTERNET"), "No Internet permission");
            LibraryScanner.Result scan = LibraryScanner.scan(c, true, new ArrayList<>());
            Track longTrack = null, shortTrack = null;
            for (Track t : scan.tracks.values()) {
                if ("01_Prova.mp3".equals(t.name)) longTrack = t;
                if ("02_Prova.MP3".equals(t.name)) shortTrack = t;
            }
            check(longTrack != null && shortTrack != null, "MediaStore discovers lowercase and uppercase MP3; names="
                + scan.tracks.keySet() + "; warnings=" + scan.warnings + "; permission="
                + c.checkSelfPermission("android.permission.READ_MEDIA_AUDIO") + "; volumes="
                + android.provider.MediaStore.getExternalVolumeNames(c));
            check(scan.warnings.isEmpty(), "Local scan has no warnings");
            final Track a = longTrack, b = shortTrack;
            runOnMainSync(() -> {
                MusicLibrary lib = MusicLibrary.get(c);
                lib.replaceCatalog(scan.tracks.values());
                lib.favorites.put(a.key, a);
                MusicLibrary.Playlist list = lib.create("Prova offline"); list.tracks.add(b); list.tracks.add(a);
                try { lib.save(); } catch (Exception e) { throw new RuntimeException(e); }
            });
            MusicLibrary reloaded = new MusicLibrary(c);
            check(reloaded.favorites.containsKey(a.key), "Favorites survive local reload");
            MusicLibrary.Playlist p = reloaded.playlists.values().iterator().next();
            check(p.tracks.size() == 2 && p.tracks.get(0).key.equals(b.key), "Playlist and order survive local reload");
            CountDownLatch bound = new CountDownLatch(1);
            connection = new ServiceConnection() {
                public void onServiceConnected(ComponentName name, IBinder binder) { service = ((PlaybackService.LocalBinder) binder).service(); bound.countDown(); }
                public void onServiceDisconnected(ComponentName name) { service = null; }
            };
            runOnMainSync(() -> c.bindService(new Intent(c, PlaybackService.class), connection, Context.BIND_AUTO_CREATE));
            check(bound.await(10, TimeUnit.SECONDS), "Playback service binds");
            ArrayList<Track> queue = new ArrayList<>(); queue.add(b); queue.add(a);
            runOnMainSync(() -> {
                service.setShuffle(false);
                while (service.repeatMode() != 0) service.cycleRepeat();
                c.startForegroundService(new Intent(c, PlaybackService.class).setAction(PlaybackService.START));
                service.playQueue(queue, 0);
            });
            until(() -> service.isPlaying(), 15000);
            until(() -> service.position() > 100, 15000);
            check(true, "MP3 actually decodes and advances");
            runOnMainSync(() -> service.pause(true));
            check(mainValue(() -> !service.isPlaying()), "Pause stops audio");
            runOnMainSync(() -> { service.seek(3400); service.play(); });
            until(() -> service.queueIndex() == 1 && service.isPlaying(), 10000);
            check(true, "End of MP3 automatically advances to next item");
            runOnMainSync(() -> { service.cycleRepeat(); service.cycleRepeat(); service.seek(17400); });
            until(() -> service.position() > 15000, 5000);
            until(() -> service.isPlaying() && service.queueIndex() == 1 && service.position() < 2000, 10000);
            check(true, "Repeat one restarts the same MP3");
            until(() -> service.isPlaying() && service.position() > 1000, 15000);
            final long[] beforeSleep = new long[1];
            runOnMainSync(() -> beforeSleep[0] = service.position());
            runOnMainSync(() -> activity.moveTaskToBack(true));
            getUiAutomation().executeShellCommand("input keyevent 223").close(); Thread.sleep(1800);
            check(!c.getSystemService(android.os.PowerManager.class).isInteractive(), "Display is actually asleep");
            until(() -> service.isPlaying() && service.position() > beforeSleep[0] + 300, 15000);
            check(true, "Playback continues in background with display asleep");
            getUiAutomation().executeShellCommand("input keyevent 224").close();
            runOnMainSync(() -> { service.cycleRepeat(); service.seek(service.duration() - 350); });
            until(() -> !service.isPlaying() && !service.isLoading(), 10000);
            check(mainValue(() -> service.queueIndex() == 1), "End of playlist stops without losing selection");
            until(() -> service.position() < 1000, 5000);
            runOnMainSync(() -> service.previous());
            until(() -> service.queueIndex() == 0 && service.isPlaying(), 10000);
            check(true, "Previous returns to prior MP3");
            runOnMainSync(() -> service.pause(true));
            result.putString("stream", "MaoP3: " + checks + " end-to-end checks passed on Android " + android.os.Build.VERSION.RELEASE);
            finish(Activity.RESULT_OK, result);
        } catch (Throwable e) {
            android.util.Log.e("MP3Smoke", "Test failed", e);
            result.putString("stream", "FAILED after " + checks + " checks: " + e.toString()); finish(Activity.RESULT_CANCELED, result);
        }
    }
}
