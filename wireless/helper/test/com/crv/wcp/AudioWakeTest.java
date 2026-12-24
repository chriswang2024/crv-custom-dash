package com.crv.wcp;

/** Run with javac and java alongside ChannelOpener.java. No head unit needed. */
public final class AudioWakeTest {
    private static class Wake implements ChannelOpener.Car {
        long time;
        long droppedAt = -1;
        int drops;
        boolean attached;

        @Override public long now() { return time; }
        @Override public void sleep(long ms) { time += ms; }
        @Override public String blocker() { return null; }
        @Override public boolean attached() { return attached; }
        @Override public void note(String event) {}
        @Override public void dropAudio() {
            drops++;
            droppedAt = time;
        }
        @Override public int audio() {
            // A wake can briefly report connected while the other audio profiles come up.
            if (time < 500) return ChannelOpener.AUDIO_ON;
            if (time < 750) return ChannelOpener.AUDIO_CHANGING;
            if (droppedAt < 0) return ChannelOpener.AUDIO_ON;
            return time - droppedAt < 3500 ? ChannelOpener.AUDIO_CHANGING : ChannelOpener.AUDIO_OFF;
        }
        @Override public int connect() {
            if (audio() != ChannelOpener.AUDIO_OFF) throw new AssertionError("audio still active");
            attached = true;
            return 0;
        }
    }

    private static void hondaReconnectsDuringPreparation() {
        ChannelOpener.AudioLink link = new ChannelOpener.AudioLink();
        int drops = 0;
        for (long ms = 0; ms <= 10_000; ms += 250) {
            // Honda completed the first drop, then reconnected within 700 ms on the second pass.
            int state;
            if (ms < 1250) state = ChannelOpener.AUDIO_ON;
            else if (ms < 4000) state = ChannelOpener.AUDIO_CHANGING;
            else if (ms < 4250) state = ChannelOpener.AUDIO_OFF;
            else if (ms < 4750) state = ChannelOpener.AUDIO_CHANGING;
            else if (ms < 6000) state = ChannelOpener.AUDIO_ON;
            else if (ms < 9000) state = ChannelOpener.AUDIO_CHANGING;
            else state = ChannelOpener.AUDIO_OFF;
            link.observe(state, ms);
            if (link.requestDrop(ms)) {
                if (ms != 1000 && ms != 5750) throw new AssertionError("unexpected disconnect at " + ms);
                drops++;
            }
            if (link.quietFor(ms, ChannelOpener.QUIET_MS) != (ms == 10_000)) {
                throw new AssertionError("wrong readiness at " + ms);
            }
        }
        if (drops != 2) throw new AssertionError("expected one disconnect per link, got " + drops);
    }

    public static void main(String[] args) throws InterruptedException {
        hondaReconnectsDuringPreparation();
        Wake wake = new Wake();
        if (!ChannelOpener.open(wake) || wake.drops != 1 || wake.droppedAt < 1750
                || wake.time - wake.droppedAt < 3500 + ChannelOpener.QUIET_MS) {
            throw new AssertionError("disconnect before the link settled or wrong number of drops");
        }

        Wake stuck = new Wake() {
            @Override public int audio() {
                // Honda briefly reports connected again after accepting the disconnect.
                if (droppedAt >= 0 && time - droppedAt < 500) return ChannelOpener.AUDIO_CHANGING;
                return ChannelOpener.AUDIO_ON;
            }
        };
        if (ChannelOpener.open(stuck) || stuck.drops != 1) {
            throw new AssertionError("repeated a pending disconnect across channel retries");
        }

        Wake attachedEarly = new Wake() {
            @Override public boolean attached() { return time >= 500; }
        };
        if (!ChannelOpener.open(attachedEarly) || attachedEarly.drops != 0) {
            throw new AssertionError("dropped audio after the phone attached");
        }
        System.out.println("PASS: wake, Honda reconnect, pending disconnect and automatic attach");
    }
}
