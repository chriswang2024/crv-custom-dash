package com.crv.wcp;

/**
 * Decides when to ask Honda's media service for the iPhone's Bluetooth CarPlay channel, and when to ask again.
 * Kept free of Android classes so local/helper/test can run it on a laptop.
 *
 * <p>Honda's bluetoothConnect halts any channel thread that is already running before it looks at anything else, so a
 * second request destroys a channel that is still coming up. Never ask once the receiver has attached the phone, and
 * leave a request that was accepted time to attach before asking again.
 */
final class ChannelOpener {
    static final int ATTEMPTS = 4;
    static final long ATTACH_WAIT_MS = 10_000; // an accepted request attached within 2 s in every saved log
    static final long RETRY_MS = 3_000;
    static final long HUNG_MS = 20_000; // an absent phone held the media service for 92 s; never repeat that
    static final long QUIET_LIMIT_MS = 8_000;
    static final long QUIET_MS = 1_000;
    private static final long CONNECTED_MS = 1_000;
    private static final long STEP_MS = 250;

    static final int AUDIO_OFF = 0;
    static final int AUDIO_ON = 1;
    static final int AUDIO_CHANGING = 2; // connecting, disconnecting, or not known yet

    interface Car {
        boolean attached();
        /** Why the phone must not be asked for right now, or null. */
        String blocker();
        int audio();
        void dropAudio();
        /** 0 when Honda accepted the request. Blocks while the phone answers. */
        int connect();
        void note(String event);
        long now();
        void sleep(long ms) throws InterruptedException;
    }

    /** One per phone. A completed disconnect and permission to start CarPlay have different timing. */
    static final class AudioLink {
        private int previous = AUDIO_CHANGING;
        private long since;
        private boolean pending;

        void observe(int state, long now) {
            if (state != previous) {
                previous = state;
                since = now;
            }
            // Honda may reconnect in less than a second. Only a confirmed OFF sample
            // completes the old request, even if the next link comes up before the quiet period ends.
            if (state == AUDIO_OFF) pending = false;
        }

        boolean requestDrop(long now) {
            if (pending || previous != AUDIO_ON || now - since < CONNECTED_MS) return false;
            pending = true;
            return true;
        }

        boolean quietFor(long now, long duration) {
            return previous == AUDIO_OFF && now - since >= duration;
        }
    }

    private final Car car;
    private final AudioLink link = new AudioLink();

    private ChannelOpener(Car car) {
        this.car = car;
    }

    /** True once the receiver has attached the phone, whoever opened the channel. */
    static boolean open(Car car) throws InterruptedException {
        return new ChannelOpener(car).open();
    }

    private boolean open() throws InterruptedException {
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            if (attempt > 1) waitForAttach(RETRY_MS);
            if (car.attached()) break;
            String blocker = car.blocker();
            if (blocker == null && !quiet()) blocker = "Bluetooth audio would not stay off";
            // The wait for Bluetooth audio can be long enough for Honda to have opened the channel.
            if (car.attached()) break;
            if (blocker != null) {
                car.note("request " + attempt + " held back, " + blocker);
                continue;
            }
            long asked = car.now();
            int result = car.connect();
            long took = car.now() - asked;
            car.note("request " + attempt + " result " + result + " in " + took + " ms");
            if (result == 0 && waitForAttach(ATTACH_WAIT_MS)) break;
            if (took >= HUNG_MS && !car.attached()) {
                car.note("request hung, not asking again");
                return false;
            }
        }
        boolean attached = car.attached();
        car.note(attached ? "channel attached" : "gave up without a channel");
        return attached;
    }

    private boolean waitForAttach(long limit) throws InterruptedException {
        long deadline = car.now() + limit;
        while (!car.attached() && car.now() < deadline) car.sleep(STEP_MS);
        return car.attached();
    }

    /**
     * The iPhone can bring ordinary Bluetooth audio back after it was dropped. Dropping it again is only safe before
     * there is a session, which is why this stops at the first sign of one.
     */
    private boolean quiet() throws InterruptedException {
        if (!link.pending && car.audio() == AUDIO_OFF) return true;
        long deadline = car.now() + QUIET_LIMIT_MS;
        while (car.now() < deadline && !car.attached()) {
            int audio = car.audio();
            long now = car.now();
            link.observe(audio, now);
            if (link.quietFor(now, QUIET_MS)) return true;
            if (!car.attached() && link.requestDrop(now)) {
                car.note("Bluetooth audio came back, dropping it");
                car.dropAudio();
            }
            car.sleep(STEP_MS);
        }
        return false;
    }
}
