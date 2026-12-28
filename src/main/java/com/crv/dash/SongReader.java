package com.crv.dash;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Reads the selected factory media source. Start and stop on the main thread. */
final class SongReader {
    private static final String TAG = "CrvDash";
    private static final String SERVICE_PACKAGE =
            "com.mitsubishielectric.ada.appservice.avapservice";
    private static final String SERVICE_INTERFACE = SERVICE_PACKAGE + ".IAvApService";

    // AvConst.AudioSourceType on the 4.2.2 Honda head unit.
    private static final int USB_AUDIO = 2;
    private static final int CD_AUDIO = 15;
    private static final int DATA_DISC = 16;
    private static final int BLUETOOTH_AUDIO = 19;
    private static final int PANDORA = 27;
    private static final int IPOD = 40;
    private static final int CARPLAY = 44;
    private static final int ANDROID_AUTO = 45;
    private static final int PANDORA_USB = 224;
    private static final int PANDORA_BLUETOOTH = 225;
    private static final int IPOD_USB = 227;
    private static final int IPOD_BLUETOOTH = 228;

    // AvConst.Status values returned by getPlayStatus.
    private static final int PLAY_STARTED = 0;
    private static final int PLAY_RESUMED = 2;

    private final Context context;
    private boolean bound;
    private volatile AudioService audio;
    private volatile String connectionState = "idle";

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (!bound) return;
            try {
                audio = new AudioService(binder);
                Log.i(TAG, "Connected to factory audio service");
            } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException |
                    InvocationTargetException | RuntimeException | LinkageError error) {
                connectionState = "audio library unavailable " + error.getClass().getSimpleName();
                Log.w(TAG, "Factory audio library unavailable", error);
            }
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            connectionState = "disconnected";
            audio = null;
        }
    };

    SongReader(Context context) {
        this.context = context.getApplicationContext();
    }

    void start() {
        if (bound) return;
        Intent intent = new Intent(SERVICE_INTERFACE);
        intent.setClassName(SERVICE_PACKAGE, SERVICE_PACKAGE + ".AvApService");
        try {
            connectionState = "binding";
            bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE);
            if (!bound) {
                connectionState = "bind failed";
                Log.w(TAG, "Factory audio service unavailable");
            }
        } catch (SecurityException error) {
            connectionState = "bind denied";
            Log.w(TAG, "Factory audio service refused the connection", error);
        }
    }

    void stop() {
        audio = null;
        if (bound) {
            bound = false;
            context.unbindService(connection);
        }
    }

    /** Whether the factory audio service has answered. Unlike read(), tells "nothing playing" from "no service". */
    boolean connected() {
        return audio != null;
    }

    DiagnosticSample diagnostic(boolean volumeOnly) {
        AudioService service = audio;
        if (service == null) return new DiagnosticSample("factory audio service " + connectionState, -1, -1, -1, 0);
        try {
            return volumeOnly ? service.volumeDiagnostic() : service.timingDiagnostic();
        } catch (IllegalAccessException | InvocationTargetException | RuntimeException | LinkageError error) {
            return new DiagnosticSample("factory audio read failed " + error.getClass().getSimpleName(), -1, -1, -1, 0);
        }
    }

    static final class DiagnosticSample {
        final String detail;
        final int volume, source, status, track;

        DiagnosticSample(String detail, int volume, int source, int status, int track) {
            this.detail = detail;
            this.volume = volume;
            this.source = source;
            this.status = status;
            this.track = track;
        }

        boolean playing() {
            return status == PLAY_STARTED || status == PLAY_RESUMED;
        }
    }

    /** Poll from one background thread. Returns null when playback metadata is unavailable. */
    Song read() {
        AudioService service = audio;
        if (service == null) return null;
        try {
            Song song = service.readSong();
            if (song == null) service.metadata.clearPending();
            return audio == service ? song : null;
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException |
                RuntimeException | LinkageError error) {
            service.metadata.reset();
            service.lastSong = null;
            if (!service.readFailureLogged) {
                service.readFailureLogged = true;
                Log.w(TAG, "Could not read factory audio metadata", error);
            }
            return null;
        }
    }

    static final class Song {
        final String title;
        final String artist;
        final String album;
        final Bitmap artwork;
        final int positionSeconds;
        final int durationSeconds;
        /** Whether the song plays over CarPlay, so that its cover may also be on the CarPlay screen. */
        final boolean carPlay;

        Song(String title, String artist, String album, Bitmap artwork,
                int positionSeconds, int durationSeconds) {
            this(title, artist, album, artwork, positionSeconds, durationSeconds, false);
        }

        Song(String title, String artist, String album, Bitmap artwork,
                int positionSeconds, int durationSeconds, boolean carPlay) {
            this.carPlay = carPlay;
            this.title = title;
            this.artist = artist;
            this.album = album;
            this.artwork = artwork;
            this.positionSeconds = positionSeconds;
            this.durationSeconds = durationSeconds;
        }
    }

    private static int titleSource(int activeSource) {
        switch (activeSource) {
            case IPOD_USB:
            case IPOD_BLUETOOTH:
                return IPOD;
            case PANDORA_USB:
            case PANDORA_BLUETOOTH:
                return PANDORA;
            case USB_AUDIO:
            case CD_AUDIO:
            case DATA_DISC:
            case BLUETOOTH_AUDIO:
            case PANDORA:
            case IPOD:
            case CARPLAY:
            case ANDROID_AUTO:
                return activeSource;
            default:
                return -1;
        }
    }

    private static final class AudioService {
        private final Class<?> serviceType;
        private final Object remote;
        private final Method currentSource;
        private final Method playStatus;
        private final Method displayData;
        private final Method dataPayload;
        private final Method artwork;
        private final TrackMetadata metadata = new TrackMetadata();
        private int diagnosticTrack;
        private boolean readFailureLogged;
        private Song lastSong;
        private long trackChangedAt;
        private long nextArtworkAttempt;
        private Bitmap currentArtwork;

        AudioService(IBinder binder) throws ClassNotFoundException, NoSuchMethodException,
                IllegalAccessException, InvocationTargetException {
            serviceType = Class.forName(SERVICE_INTERFACE);
            Class<?> stubType = Class.forName(SERVICE_INTERFACE + "$Stub");
            remote = stubType.getMethod("asInterface", IBinder.class).invoke(null, binder);
            currentSource = serviceType.getMethod("getCurrentSource");
            playStatus = serviceType.getMethod("getPlayStatus", int.class);
            displayData = serviceType.getMethod("getDisplayData", int.class);
            dataPayload = displayData.getReturnType().getMethod("getData");
            Method artMethod;
            try {
                artMethod = serviceType.getMethod("getArtWork", int.class, java.util.Map.class);
            } catch (NoSuchMethodException error) {
                artMethod = null;
            }
            artwork = artMethod;
        }

        Song readSong() throws NoSuchMethodException, IllegalAccessException,
                InvocationTargetException {
            int activeSource = (Integer) currentSource.invoke(remote);
            int source = titleSource(activeSource);
            if (source < 0) return null;
            int status = (Integer) playStatus.invoke(remote, source);
            if (status != PLAY_STARTED && status != PLAY_RESUMED) return null;
            Object display = displayData.invoke(remote, source);
            if (display == null) return null;
            Object payload = dataPayload.invoke(display);
            if (payload == null) return null;

            // Bluetooth/USB use DataInfo, and projection supplies CarPlayInfo
            // or AndroidAutoInfo. Each exposes the same title getter.
            String title = field(payload, "getTrackName");
            String artist = field(payload, "getArtistName");
            String album = field(payload, "getAlbumName");
            if (title == null || (Integer) currentSource.invoke(remote) != activeSource) {
                return null;
            }
            int positionSeconds = -1;
            int durationSeconds = -1;
            if (hasTiming(source)) {
                int duration = numberField(payload, durationMethod(source));
                int position = numberField(payload, "getCurrentPlayTime");
                // The factory iPod and CarPlay metadata uses milliseconds.
                // Android Auto's metadata uses seconds.
                int unitsPerSecond = unitsPerSecond(source);
                if (duration > 0 && position >= 0 && position <= duration) {
                    durationSeconds = duration / unitsPerSecond;
                    positionSeconds = position / unitsPerSecond;
                }
                if (durationSeconds <= 0 || durationSeconds > 86400 || positionSeconds < 0) {
                    positionSeconds = -1;
                    durationSeconds = -1;
                }
            }
            long now = SystemClock.elapsedRealtime();
            TrackMetadata.Update update = metadata.update(activeSource, title, artist, album, source == CARPLAY, now);
            // Keep the previous artwork and progress together with the previous title and album.
            if (update == TrackMetadata.Update.PENDING) return lastSong;
            if (update == TrackMetadata.Update.CHANGED) {
                currentArtwork = null;
                trackChangedAt = now;
                // The artwork can arrive after the track change: over wireless CarPlay, 2 to 4 s later. The
                // factory clears the previous track's artwork within about half a second.
                nextArtworkAttempt = now + 1500;
            }
            if (artwork != null && currentArtwork == null && now >= nextArtworkAttempt) {
                nextArtworkAttempt = now + (now - trackChangedAt < 20000 ? 1000 : 10000);
                try {
                    Object image = artwork.invoke(remote, source, null);
                    // A placeholder is no cover. Ask again, and leave room for the screen's cover.
                    if (image instanceof Bitmap && !ScreenCovers.isPlaceholder((Bitmap) image)) {
                        Bitmap original = (Bitmap) image;
                        int max = Math.max(original.getWidth(), original.getHeight());
                        if (max > 256) {
                            float scale = 256f / max;
                            currentArtwork = Bitmap.createScaledBitmap(original,
                                    Math.max(1, Math.round(original.getWidth() * scale)),
                                    Math.max(1, Math.round(original.getHeight() * scale)), true);
                        } else {
                            currentArtwork = original;
                        }
                    }
                } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
                    Log.w(TAG, "Factory artwork unavailable");
                }
            }
            if ((Integer) currentSource.invoke(remote) != activeSource) {
                metadata.reset();
                lastSong = null;
                return null;
            }
            lastSong = new Song(title, artist, album, currentArtwork, positionSeconds, durationSeconds,
                    source == CARPLAY);
            return lastSong;
        }

        private DiagnosticSample volumeDiagnostic() throws IllegalAccessException, InvocationTargetException {
            DiagnosticTiming.Reading volume = DiagnosticTiming.read(
                    serviceType, remote, "getVolume", new Class<?>[] {int.class}, 0);
            DiagnosticTiming.Reading max = DiagnosticTiming.read(
                    serviceType, remote, "getVolumeMax", new Class<?>[] {int.class}, 0);
            int level = volume.value == null ? -1 : volume.value.intValue();
            int active = (Integer) currentSource.invoke(remote);
            return new DiagnosticSample("source=" + active + " getVolume(0)=" + volume.detail
                    + " getVolumeMax(0)=" + max.detail, level, active, -1, 0);
        }

        private DiagnosticSample timingDiagnostic() throws IllegalAccessException, InvocationTargetException {
            int active = (Integer) currentSource.invoke(remote);
            int source = titleSource(active);
            String line = "active=" + active + " mappedSource=" + source;
            if (active < 0) return new DiagnosticSample(line + " no active source", -1, active, -1, 0);
            // A new Civic source ID may have usable display data even when the card ignores it.
            int query = source < 0 ? active : source;
            line += hasTiming(source) ? " expected=getCurrentPlayTime," + durationMethod(source)
                    + " unitsPerSecond=" + unitsPerSecond(source) : " timing disabled for source";
            int status = -1;
            try {
                status = (Integer) playStatus.invoke(remote, query);
                line += " playStatus=" + status;
            } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
                line += " playStatus=" + error.getClass().getSimpleName();
            }
            line += " serviceElapsed=" + DiagnosticTiming.read(serviceType, remote, "getCurrentPlayTime").detail
                    + " serviceDuration=" + DiagnosticTiming.read(serviceType, remote, "getTotalPlayTime").detail
                    + "/" + DiagnosticTiming.read(serviceType, remote, "getTotalPlaytime").detail;
            int track = 0;
            try {
                Object display = displayData.invoke(remote, query);
                Object payload = display == null ? null : dataPayload.invoke(display);
                if (payload == null) {
                    line += display == null ? " display=none" : " payload=none";
                    metadata.clearPending();
                } else {
                    Class<?> type = payload.getClass();
                    String duration = durationMethod(source);
                    line += " payload=" + type.getSimpleName()
                            + " payloadElapsed=" + DiagnosticTiming.read(type, payload, "getCurrentPlayTime").detail
                            + " payloadDuration=" + DiagnosticTiming.read(type, payload, duration).detail
                            + " extraCounters=" + DiagnosticTiming.describe(payload, "getCurrentPlayTime", duration);
                    // Only the local sequence number leaves this reader. Track metadata stays in memory.
                    String title = field(payload, "getTrackName");
                    if (title != null && (Integer) currentSource.invoke(remote) == active) {
                        if (metadata.update(active, title, field(payload, "getArtistName"),
                                field(payload, "getAlbumName"), source == CARPLAY, SystemClock.elapsedRealtime())
                                == TrackMetadata.Update.CHANGED) diagnosticTrack++;
                        track = diagnosticTrack;
                    } else {
                        metadata.clearPending();
                    }
                }
            } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
                line += " display read failed " + error.getClass().getSimpleName();
            }
            return new DiagnosticSample(line + " track=" + track, -1, active, status, track);
        }

        private static boolean hasTiming(int source) {
            return source == CARPLAY || source == ANDROID_AUTO || source == IPOD;
        }

        private static String durationMethod(int source) {
            return source == ANDROID_AUTO ? "getTotalPlayTime" : "getTotalPlaytime";
        }

        private static int unitsPerSecond(int source) {
            return source == ANDROID_AUTO ? 1 : 1000;
        }

        private int numberField(Object payload, String method) {
            try {
                Object value = payload.getClass().getMethod(method).invoke(payload);
                return value instanceof Number ? ((Number) value).intValue() : -1;
            } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException
                    | RuntimeException error) {
                return -1;
            }
        }

        private String field(Object payload, String method)
                throws IllegalAccessException, InvocationTargetException {
            try {
                Object value = payload.getClass().getMethod(method).invoke(payload);
                if (!(value instanceof String)) return null;
                String text = ((String) value).replace('\r', ' ').replace('\n', ' ').trim();
                return text.isEmpty() ? null : text;
            } catch (NoSuchMethodException unavailable) {
                return null;
            }
        }
    }
}
