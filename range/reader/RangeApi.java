package com.crv.dash.rangebridge;

import android.os.IBinder;

final class RangeApi {
    static final String DASHI_PACKAGE = "com.crv.dash";
    static final String BRIDGE_PACKAGE = DASHI_PACKAGE + ".rangebridge";
    static final String SERVICE = BRIDGE_PACKAGE + ".RangeBridgeService";
    static final String PERMISSION = DASHI_PACKAGE + ".permission.READ_VEHICLE_RANGE";
    static final String DESCRIPTOR = BRIDGE_PACKAGE + ".IRangeReaderV1";
    static final int GET_LATEST = IBinder.FIRST_CALL_TRANSACTION;

    private RangeApi() { }
}
