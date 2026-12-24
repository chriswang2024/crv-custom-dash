package com.crv.dash.rangebridge;

final class RangeValue {
    static final int KILOMETERS = 0;
    static final int MILES = 1;
    static final RangeValue UNAVAILABLE = new RangeValue(-1, -1);

    final int distance;
    final int unit;

    private RangeValue(int distance, int unit) {
        this.distance = distance;
        this.unit = unit;
    }

    static RangeValue fromHonda(int connectionStatus, int distance, int unit) {
        // The factory trip computer clamps high readings and treats 2046–2047 as status codes.
        if (connectionStatus != 1 || distance < 0 || distance >= 2046
                || (unit != KILOMETERS && unit != MILES)) {
            return UNAVAILABLE;
        }
        return new RangeValue(Math.min(distance, 1610), unit);
    }

    boolean isValid() {
        return distance >= 0;
    }
}
