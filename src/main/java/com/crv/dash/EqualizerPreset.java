package com.crv.dash;

enum EqualizerPreset {
    // Half-dB steps, in the same frequency order as CardSettings.EQ_FREQUENCIES.
    FLAT("Flat",             0,  0,  0,  0,  0,  0,  0,  0),
    BASS_BOOST("Bass Boost", 5,  4,  2,  0,  0,  0,  0,  0),
    ROCK("Rock",            2,  3,  2,  0, -2, -1,  2,  3),
    VOCAL("Vocal",          -2, -2, -1,  0,  0,  3,  4,  1),
    BRIGHT("Bright",         0,  0,  0,  0, -1,  0,  2,  5),
    REDUCE_RATTLE("Reduce Rattle", 0, -3, -5, -3, -1, 0, 0, 0),
    CUSTOM("Custom");

    final String label;
    private final int[] gains;

    EqualizerPreset(String label, int... gains) {
        this.label = label;
        this.gains = gains;
    }

    int[] gains() { return gains.clone(); }
}
