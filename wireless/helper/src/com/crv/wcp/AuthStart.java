package com.crv.wcp;

import android.app.Service;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.FileOutputStream;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;

/**
 * When a CarPlay iPhone is plugged in, the car's phone manager tells its CarPlay service that a phone is being
 * authenticated, and the service only opens the CarPlay screen for a session that follows. Nothing does that for a
 * phone on Wi-Fi, so this makes the same call. The receiver library asks for it over a local socket at the moment
 * the iPhone attaches, and carries on once it is answered: the service gives an authentication only a minute.
 *
 * <p>The car's audio service opens the iPhone's Bluetooth CarPlay channel when the phone's Bluetooth connects. A
 * receiver restarted while the phone is already connected can be left without it, so this asks the media service for
 * the channel if nothing has attached in the meantime.
 *
 * <p>The iPhone only sends its sound over CarPlay once ordinary Bluetooth audio is gone, and asks the car to drop it.
 * The car's own code can only do that for a phone on a cable, so this drops the audio link, before there is a
 * session: the iPhone left the Wi-Fi when the link was dropped under a running one. Hands-free is left connected: the
 * audio service closes the CarPlay channel when both are gone.
 */
public class AuthStart extends Service {
    private static final String SOCKET = "com.crv.wcp"; // abstract namespace; the same name is in wcp.c
    private static final int ROOT = 0;
    private static final String TAG = "WCP";
    private static final String CARPLAY_PACKAGE = "com.mitsubishielectric.ada.appservice.carplayapservice";
    private static final String CARPLAY = CARPLAY_PACKAGE + ".ICarPlayApService";
    private static final int START_IAP_AUTHENTICATION = 6; // transaction code
    private static final int WIRED_AUTHENTICATION_TYPE = 3; // what the cable passes
    private static final int STOP = 15; // transaction code of stop(int reason), returns a boolean
    private static final int DEVICE_REMOVED = 4; // the reason the service passes itself when the phone's device goes
    private static final long STOP_WAIT_MS = 10_000;

    private static final String MEDIA_PACKAGE = "com.mitsubishielectric.ada.framework.mcservice";
    private static final String MEDIA = MEDIA_PACKAGE + ".IMediaCoreService";
    private static final int BLUETOOTH_CONNECT = 31; // transaction code
    private static final int BLUETOOTH_PHONE = 0; // transport type, what the audio service passes
    private static final int NO_SUCH_TYPE = -1; // refused before anything is opened
    private static final long FIRST_WAIT_MS = 10_000; // the audio service tries 5 s after a restart, when it tries
    private static final String EVENTS = "wireless.channel"; // the launcher copies these lines to its session log
    private static final int MAX_EVENTS = 40;
    private static final long AUDIO_CHECK_MS = 2_000;
    private static final int AUDIO_CHECKS = 60; // two minutes of noting whether Bluetooth audio comes back
    private static final long AUDIO_WATCH_MS = 300_000; // the same once the phone is ready, through the first minutes

    private volatile IBinder carPlay;
    private volatile IBinder media;
    private volatile boolean attached; // the receiver has asked for the authentication call
    private volatile Thread channel;
    private volatile Thread signal;
    private boolean mediaBound;
    private volatile BluetoothA2dp audio;
    private volatile BluetoothProfile headset;
    private int hfProfile = -1;
    private Thread audioDrop;
    private volatile List<BluetoothDevice> present; // the phones that had Bluetooth audio before it was dropped
    private volatile boolean preparing;
    private volatile String preparedTicket;
    private int events;

    private final BluetoothProfile.ServiceListener audioListener = new BluetoothProfile.ServiceListener() {
        @Override
        public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile == BluetoothProfile.A2DP) audio = (BluetoothA2dp) proxy;
            if (profile == hfProfile) headset = proxy;
        }

        @Override
        public void onServiceDisconnected(int profile) {
            if (profile == BluetoothProfile.A2DP) audio = null;
            if (profile == hfProfile) headset = null;
        }
    };
    private LocalServerSocket server;
    private boolean bound;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            carPlay = binder;
            Log.i(TAG, "helper: connected to the CarPlay service");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            carPlay = null;
            Log.i(TAG, "helper: the CarPlay service went away");
        }
    };

    private final ServiceConnection mediaConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            media = binder;
            Log.i(TAG, "helper: connected to the media service");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            media = null; // it restarts with the receiver, and the binding comes back by itself
        }
    };

    @Override
    public void onCreate() {
        bound = bindService(new Intent(CARPLAY).setPackage(CARPLAY_PACKAGE), connection, BIND_AUTO_CREATE);
        if (!bound) {
            Log.i(TAG, "helper: could not connect to the CarPlay service");
        }
        mediaBound = bindService(new Intent(MEDIA).setPackage(MEDIA_PACKAGE), mediaConnection, BIND_AUTO_CREATE);
        if (!mediaBound) {
            Log.i(TAG, "helper: could not connect to the media service");
        }
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.getProfileProxy(this, audioListener, BluetoothProfile.A2DP)) {
            Log.i(TAG, "helper: could not connect to the Bluetooth audio service");
        }
        // The head unit is the hands-free client. HEADSET is the other end of that link.
        try {
            hfProfile = BluetoothProfile.class.getField("HEADSET_HF").getInt(null);
            if (adapter != null) adapter.getProfileProxy(this, audioListener, hfProfile);
        } catch (Exception unavailable) {
            Log.w(TAG, "No hands-free profile", unavailable);
        }
        try {
            server = new LocalServerSocket(SOCKET);
        } catch (IOException e) {
            Log.i(TAG, "helper: could not listen: " + e);
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                listen(server);
            }
        }).start();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getBooleanExtra("profiles", false)) {
            after(3000, () -> {
                BluetoothProfile hf = headset;
                Log.i(TAG, "profile check: A2DP=" + (audio != null) + " HF=" +
                        (hf == null ? "unavailable" : hf.getClass().getName() + " peers=" + hf.getConnectedDevices().size()));
                stopSelf(startId);
            });
            return START_NOT_STICKY;
        }
        if (intent != null && (intent.hasExtra("prepare") || intent.hasExtra("stage")) && audioDrop == null) {
            final boolean staged = intent.hasExtra("stage");
            final String session = intent.getStringExtra(staged ? "stage" : "prepare");
            if (session != null && session.matches("[0-9a-z-]{1,80}")) {
                preparing = true;
                audioDrop = after(0, new Runnable() {
                    @Override
                    public void run() {
                        if (staged) {
                            try (FileOutputStream status = openFileOutput("wireless.phone", MODE_PRIVATE)) {
                                status.write(("warming-" + session).getBytes("US-ASCII"));
                            } catch (IOException unavailable) {
                                Log.w(TAG, "helper: cannot report warmup", unavailable);
                            }
                            if (!awaitSignal("prepare", session, 12_000)) return;
                        }
                        prepare(session, staged);
                    }
                });
            }
        }
        if (intent != null && intent.getBooleanExtra("check", false)) {
            after(2_000, new Runnable() {
                @Override
                public void run() {
                    check();
                }
            });
        }
        if (intent != null && intent.getBooleanExtra("stop", false)) {
            after(0, new Runnable() {
                @Override
                public void run() {
                    endSession();
                }
            });
        }
        if (intent != null && intent.getBooleanExtra("quiet", false) && audioDrop == null) {
            dropBluetoothAudio();
        }
        if (intent != null && intent.getBooleanExtra("connect", false)) {
            // Only the controller that prepared this phone can request an early start.
            // Older launchers still leave time for the factory automatic connection.
            String ticket = intent.getStringExtra("prepared");
            requestChannel(ticket);
        }
        return START_NOT_STICKY;
    }

    private static Thread after(final long delay, final Runnable task) {
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException stopped) {
                    return;
                }
                task.run();
            }
        });
        thread.start();
        return thread;
    }

    private synchronized void dropBluetoothAudio() {
        audioDrop = after(AUDIO_CHECK_MS, new Runnable() {
            @Override
            public void run() {
                present = connectedPhones();
                Log.i(TAG, "helper: phones with Bluetooth audio connected: " + present.size());
                disconnectAudio(present);
                int last = present.size();
                for (int check = 0; check < AUDIO_CHECKS; check++) {
                    try {
                        Thread.sleep(AUDIO_CHECK_MS);
                    } catch (InterruptedException stopped) {
                        return;
                    }
                    int now = connectedPhones().size();
                    if (now != last) {
                        Log.i(TAG, "helper: phones with Bluetooth audio connected: " + now);
                        last = now;
                    }
                }
            }
        });
    }

    private static boolean callActive(BluetoothProfile hf, BluetoothDevice phone) {
        try {
            return (Boolean) hf.getClass().getMethod("isAudioConnected", BluetoothDevice.class).invoke(hf, phone);
        } catch (Exception unavailable) {
            Log.w(TAG, "Hands-free status unavailable", unavailable);
            return true;
        }
    }

    private synchronized void requestChannel(String ticket) {
        if (channel != null || attached || (ticket != null && !ticket.equals(preparedTicket))) return;
        channel = after(ticket == null ? FIRST_WAIT_MS : 0, this::openChannel);
    }

    // Only the root controller can create these per-attempt signals. The
    // launcher's normal checks still gate both Bluetooth operations.
    private boolean awaitSignal(String phase, String session, long limit) {
        File marker = new File("/data/local/crv-wcp", phase + "-" + session);
        long deadline = SystemClock.elapsedRealtime() + limit;
        try {
            while (!attached && SystemClock.elapsedRealtime() < deadline) {
                if (marker.isFile()) return true;
                Thread.sleep(100);
            }
        } catch (InterruptedException stopped) {
            return false;
        }
        return false;
    }

    /** On ignition, wait for pairing to settle before the receiver or Wi-Fi is touched. */
    private void prepare(String session, boolean staged) {
        BluetoothDevice candidate = null;
        long quietSince = 0;
        boolean requested = false;
        deleteFile(EVENTS);
        try {
            long deadline = SystemClock.elapsedRealtime() + 40_000;
            while (SystemClock.elapsedRealtime() < deadline) {
                Thread.sleep(250);
                BluetoothProfile hfp = headset;
                BluetoothA2dp a2dp = audio;
                if (hfp == null || a2dp == null) {
                    quietSince = 0;
                    continue;
                }
                List<BluetoothDevice> connected = hfp.getConnectedDevices();
                if (connected.size() != 1) {
                    quietSince = 0;
                    continue;
                }
                BluetoothDevice phone = connected.get(0);
                if (callActive(hfp, phone)) {
                    note("not ready, call in progress or its state unknown");
                    return;
                }
                if (candidate != null && !candidate.equals(phone)) {
                    note("not ready, a different phone connected");
                    return;
                }
                candidate = phone;
                List<BluetoothDevice> playing = a2dp.getConnectedDevices();
                if (!playing.isEmpty()) {
                    if (playing.size() != 1 || !playing.contains(phone)) {
                        note("not ready, another device has Bluetooth audio");
                        return;
                    }
                    if (!requested) disconnectAudio(Collections.singletonList(phone));
                    requested = true;
                    quietSince = 0;
                    continue;
                }
                if (a2dp.getConnectionState(phone) != BluetoothProfile.STATE_DISCONNECTED) {
                    quietSince = 0;
                    continue;
                }
                // Require consecutive disconnected samples. A phone without a prior
                // audio link gets extra time, then openChannel rechecks before use.
                long now = SystemClock.elapsedRealtime();
                if (quietSince == 0) quietSince = now;
                if (now - quietSince < (requested ? 1000 : 1500)) continue;
                present = Collections.singletonList(phone);
                preparedTicket = session;
                if (staged) {
                    signal = after(0, () -> {
                        if (awaitSignal("connect", session, 60_000)) requestChannel(session);
                    });
                }
                try (FileOutputStream ready = openFileOutput("wireless.phone", MODE_PRIVATE)) {
                    ready.write((staged ? "staged-" + session : session).getBytes("US-ASCII"));
                }
                Log.i(TAG, "helper: hands-free ready, Bluetooth audio inactive");
                watchAudio(phone);
                return;
            }
            note("not ready, no settled hands-free phone in 40 s");
        } catch (InterruptedException ignored) {
            // Stopped by the controller.
        } catch (IOException | RuntimeException error) {
            Log.i(TAG, "helper: Bluetooth preparation failed: " + error);
        }
    }

    /** BluetoothA2dp.disconnect is hidden from apps but open to any that may administer Bluetooth. */
    private void disconnectAudio(List<BluetoothDevice> phones) {
        BluetoothA2dp service = audio;
        if (service == null) {
            return;
        }
        for (BluetoothDevice phone : phones) {
            try {
                Object done = BluetoothA2dp.class.getMethod("disconnect", BluetoothDevice.class).invoke(service, phone);
                Log.i(TAG, "helper: asked to drop Bluetooth audio, accepted: " + done);
            } catch (Exception e) {
                Log.i(TAG, "helper: could not drop Bluetooth audio: " + e);
            }
        }
    }

    /** Notes when Bluetooth audio comes or goes. Sound can leave CarPlay for it while the screen stays up. */
    private void watchAudio(BluetoothDevice phone) throws InterruptedException {
        int last = ChannelOpener.AUDIO_OFF;
        int early = 0;
        long deadline = SystemClock.elapsedRealtime() + AUDIO_WATCH_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            int now = audioState(phone);
            if (now != last && now != ChannelOpener.AUDIO_CHANGING) {
                note(now == ChannelOpener.AUDIO_ON ? "Bluetooth audio connected" : "Bluetooth audio disconnected");
                last = now;
                // After a wake the iPhone brings audio back while the receiver is still starting. Dropping it now
                // saves the wait at the channel request, which took 5 s on December 18. Never once there is a
                // session or a request in progress: the request drops it again itself if it must.
                if (now == ChannelOpener.AUDIO_ON && !attached && channel == null && early < 2) {
                    early++;
                    disconnectAudio(Collections.singletonList(phone));
                }
            }
            Thread.sleep(500);
        }
    }

    private int audioState(BluetoothDevice phone) {
        BluetoothA2dp a2dp = audio;
        if (a2dp == null) return ChannelOpener.AUDIO_CHANGING;
        int state = a2dp.getConnectionState(phone);
        return state == BluetoothProfile.STATE_DISCONNECTED ? ChannelOpener.AUDIO_OFF
                : state == BluetoothProfile.STATE_CONNECTED ? ChannelOpener.AUDIO_ON : ChannelOpener.AUDIO_CHANGING;
    }

    /** Fixed text and numbers only: these lines end up in logs that are kept. No names or addresses. */
    private synchronized void note(String event) {
        Log.i(TAG, "helper: " + event);
        if (++events > MAX_EVENTS) return;
        try (FileOutputStream out = openFileOutput(EVENTS, MODE_PRIVATE | MODE_APPEND)) {
            out.write((event + "\n").getBytes("US-ASCII"));
        } catch (IOException error) {
            Log.i(TAG, "helper: could not save an event: " + error);
        }
    }

    /**
     * Only a phone that is connected right now is asked for. Asking one that is not there holds the media service for a
     * minute and a half, after which it declares itself hung and has the head unit reboot at key off.
     */
    private void openChannel() {
        List<BluetoothDevice> before = present;
        List<BluetoothDevice> phones = before == null || before.isEmpty() ? connectedPhones() : before;
        if (phones.isEmpty()) note("no phone to ask for");
        try {
            for (final BluetoothDevice phone : phones) {
                if (ChannelOpener.open(new PhoneCar(phone))) return;
            }
        } catch (InterruptedException stopped) {
            // Stopped by the controller.
        }
    }

    private final class PhoneCar implements ChannelOpener.Car {
        private final BluetoothDevice phone;

        PhoneCar(BluetoothDevice phone) {
            this.phone = phone;
        }

        @Override
        public boolean attached() {
            return attached;
        }

        @Override
        public String blocker() {
            // Both services restart with the receiver, and Android takes a moment to bind this one again.
            if (media == null || carPlay == null) return "car services not connected";
            BluetoothProfile hfp = headset;
            boolean live = hfp != null && hfp.getConnectedDevices().contains(phone);
            if (preparing ? !live : !live && !connectedPhones().contains(phone)) return "phone not connected";
            if (live && callActive(hfp, phone)) return "call in progress or its state unknown";
            return null;
        }

        @Override
        public int audio() {
            // Older test scripts drop Bluetooth audio themselves, or keep it on purpose.
            return preparing ? audioState(phone) : ChannelOpener.AUDIO_OFF;
        }

        @Override
        public void dropAudio() {
            disconnectAudio(Collections.singletonList(phone));
        }

        @Override
        public int connect() {
            int bounced = bounceHandsFree(phone);
            if (bounced >= 0) return bounced;
            return AuthStart.this.connect(BLUETOOTH_PHONE, phone.getAddress());
        }

        @Override
        public void note(String event) {
            AuthStart.this.note(event);
        }

        @Override
        public long now() {
            return SystemClock.elapsedRealtime();
        }

        @Override
        public void sleep(long ms) throws InterruptedException {
            Thread.sleep(ms);
        }
    }

    /**
     * Honda's own service opens the channel when a phone's hands-free link comes up, and only then has the head unit
     * show CarPlay. Calling the media service directly gave sound with no screen (December 18): Honda's service never
     * learned of the channel, then kept asking for it and closing it. A reconnect of hands-free made Honda ask itself
     * and the screen appeared within 15 s. Returns 0 once the receiver has the phone, 10 if it did not come, and -1 when
     * the hands-free profile cannot be driven, so that the caller falls back to the direct request.
     */
    private int bounceHandsFree(BluetoothDevice phone) {
        BluetoothProfile hfp = headset;
        if (hfp == null) return -1;
        java.lang.reflect.Method disconnect;
        java.lang.reflect.Method connect;
        try {
            disconnect = hfp.getClass().getMethod("disconnect", BluetoothDevice.class);
            connect = hfp.getClass().getMethod("connect", BluetoothDevice.class);
        } catch (NoSuchMethodException unavailable) {
            note("hands-free reconnect not available");
            return -1;
        }
        try {
            note("hands-free reconnect: dropping the link");
            Object dropped = disconnect.invoke(hfp, phone);
            long deadline = SystemClock.elapsedRealtime() + 8_000;
            while (hfp.getConnectedDevices().contains(phone) && SystemClock.elapsedRealtime() < deadline && !attached) {
                Thread.sleep(250);
            }
            boolean down = !hfp.getConnectedDevices().contains(phone);
            note(down ? "hands-free link dropped" : "hands-free link did not drop, result " + dropped);
            // Whether or not the iPhone has already come back by itself, ask for the link.
            if (!hfp.getConnectedDevices().contains(phone)) connect.invoke(hfp, phone);
            deadline = SystemClock.elapsedRealtime() + 25_000;
            boolean noted = false;
            while (!attached && SystemClock.elapsedRealtime() < deadline) {
                if (!noted && hfp.getConnectedDevices().contains(phone)) {
                    note("hands-free link back, waiting for Honda");
                    noted = true;
                }
                Thread.sleep(250);
            }
            return attached ? 0 : 10;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return 10;
        } catch (Exception failed) {
            note("hands-free reconnect failed: " + failed.getClass().getSimpleName());
            return -1;
        }
    }

    private List<BluetoothDevice> connectedPhones() {
        BluetoothA2dp service = audio;
        return service == null ? new ArrayList<BluetoothDevice>() : service.getConnectedDevices();
    }

    /** Shows that the media service can be called, without opening anything. */
    private void check() {
        int result = connect(NO_SUCH_TYPE, "00:00:00:00:00:00");
        Log.i(TAG, "helper: check: media service answered " + result);
        for (BluetoothDevice phone : connectedPhones()) {
            Log.i(TAG, "helper: check: would ask for " + phone.getName() + " " + phone.getAddress());
        }
    }

    /** The media service's bluetoothConnect: 0 when the channel is open; -1 here when the call could not be made. */
    private int connect(int type, String phone) {
        IBinder service = media;
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (service == null || adapter == null || adapter.getAddress() == null) {
            Log.i(TAG, "helper: no media service or no Bluetooth");
            return -1;
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(MEDIA);
            data.writeInt(type);
            data.writeByteArray(bytes(phone));
            data.writeByteArray(bytes(adapter.getAddress())); // the car's own
            service.transact(BLUETOOTH_CONNECT, data, reply, 0);
            reply.readException();
            return reply.readInt();
        } catch (Exception e) {
            Log.i(TAG, "helper: the Bluetooth request failed: " + e);
            return -1;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    /** "40:89:C2:..." as six bytes, in the order written. */
    private static byte[] bytes(String address) {
        String[] parts = address.split(":");
        byte[] bytes = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) {
            bytes[i] = (byte) Integer.parseInt(parts[i], 16);
        }
        return bytes;
    }

    /** One byte from the receiver asks for the call; the answer byte says whether it was made. */
    private void listen(LocalServerSocket listening) {
        while (true) {
            LocalSocket client = null;
            try {
                client = listening.accept();
                if (client.getPeerCredentials().getUid() == ROOT && client.getInputStream().read() >= 0) {
                    attached = true;
                    note("receiver attached the phone");
                    client.getOutputStream().write(call() ? 1 : 0);
                }
            } catch (IOException e) {
                Log.i(TAG, "helper: stopped listening: " + e);
                return;
            } finally {
                if (client != null) {
                    try {
                        client.close();
                    } catch (IOException ignored) {
                        // Nothing to do about it.
                    }
                }
            }
        }
    }

    private boolean call() {
        IBinder service = carPlay;
        if (service == null) {
            Log.i(TAG, "helper: asked to call before the CarPlay service was connected");
            return false;
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(CARPLAY);
            data.writeInt(1); // a storage device follows; nothing is known about it, so every field is empty
            data.writeInt(0);
            data.writeString("");
            data.writeInt(0);
            data.writeString("");
            for (int i = 0; i < 5; i++) {
                data.writeInt(0);
            }
            data.writeString("");
            data.writeInt(0);
            data.writeString(""); // serial number
            data.writeInt(0); // the screen is not restricted
            data.writeInt(WIRED_AUTHENTICATION_TYPE);
            service.transact(START_IAP_AUTHENTICATION, data, reply, 0);
            reply.readException();
            Log.i(TAG, "helper: told the CarPlay service a phone is being authenticated");
            return true;
        } catch (Exception e) {
            Log.i(TAG, "helper: the call failed: " + e);
            return false;
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    /**
     * After the test's receiver is replaced, the restarted media service never reports the iPhone gone, so the CarPlay
     * service keeps the session: the home screen offers CarPlay and opens a frozen or black screen. When the media
     * service does report it (test 10), the CarPlay service calls its own stop(4); this makes the same call.
     */
    private void endSession() {
        long deadline = System.currentTimeMillis() + STOP_WAIT_MS;
        while (carPlay == null && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(200);
            } catch (InterruptedException stopped) {
                return;
            }
        }
        IBinder service = carPlay;
        if (service == null) {
            Log.i(TAG, "helper: could not end the CarPlay session: no CarPlay service");
            return;
        }
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(CARPLAY);
            data.writeInt(DEVICE_REMOVED);
            service.transact(STOP, data, reply, 0);
            reply.readException();
            Log.i(TAG, "helper: asked the CarPlay service to end the session, answered " + (reply.readInt() != 0));
        } catch (Exception e) {
            Log.i(TAG, "helper: ending the CarPlay session failed: " + e);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    @Override
    public void onDestroy() {
        if (signal != null) signal.interrupt();
        if (channel != null) {
            channel.interrupt();
        }
        synchronized (this) {
            if (audioDrop != null) {
                audioDrop.interrupt();
            }
        }
        BluetoothA2dp proxy = audio;
        if (proxy != null) {
            BluetoothAdapter.getDefaultAdapter().closeProfileProxy(BluetoothProfile.A2DP, proxy);
        }
        BluetoothProfile hfp = headset;
        if (hfp != null) BluetoothAdapter.getDefaultAdapter().closeProfileProxy(hfProfile, hfp);
        if (bound) {
            unbindService(connection);
        }
        if (mediaBound) {
            unbindService(mediaConnection);
        }
        if (server != null) {
            try {
                server.close();
            } catch (IOException ignored) {
                // The process is going away.
            }
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
