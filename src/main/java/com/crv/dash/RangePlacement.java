package com.crv.dash;

enum RangePlacement {
    BOTTOM_RIGHT("Bottom right"),
    UNDER_DIRECTIONS("Under directions"),
    BESIDE_PLAYBACK("Beside playback");

    final String label;

    RangePlacement(String label) {
        this.label = label;
    }
}
