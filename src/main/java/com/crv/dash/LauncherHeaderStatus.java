package com.crv.dash;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.SystemClock;
import android.text.format.DateFormat;

import java.util.Date;

/** Collects Honda's feedback and Android's local connection state on the main thread. */
final class LauncherHeaderStatus extends BroadcastReceiver {
    interface Listener {
        void updateHeader(LauncherHeaderStatus status);
        void showFan(int level);
    }

    static final int UNKNOWN = -1;
    private static final long VOLUME_FEEDBACK_MS = 2400;
    private static final String GPS_FIX = "android.location.GPS_FIX_CHANGE";
    private static final String GPS_ENABLED = "android.location.GPS_ENABLED_CHANGE";
    private static final String EXTRA_ICONS = "dataPartsInt";
    private static final int SHOW_HEADER = 1, UPDATE_HEADER = 8;
    private static final int ICON_BLUETOOTH = 4, ICON_PHONE_SIGNAL = 7, ICON_WIFI = 8, ICON_COMPASS = 36;
    private static final String[] HEADINGS = {"—", "N", "NE", "E", "SE", "S", "SW", "W", "NW"};

    private final Context context;
    private final WifiManager wifiManager;
    private Listener listener;
    private int factoryBluetooth = UNKNOWN;
    private int factoryWifi = UNKNOWN;
    private int volume = UNKNOWN;
    private long volumeUntil;
    private int presentedPopup = UNKNOWN;
    private int lastFan = UNKNOWN;
    private long lastFanAt;
    String driver, passenger;
    String heading = HEADINGS[0];
    boolean gps;
    int phoneSignal = UNKNOWN;

    LauncherHeaderStatus(Context context) {
        this.context = context;
        wifiManager = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
        String[] temperatures = CardSettings.temperatures(context);
        passenger = temperatures[0];
        driver = temperatures[1];
        IntentFilter events = new IntentFilter(HeaderEvent.ACTION);
        events.addAction(HeaderEvent.ACTION_LAYOUT_CHANGED);
        events.addAction(GPS_FIX);
        events.addAction(GPS_ENABLED);
        events.addAction(Intent.ACTION_TIME_TICK);
        events.addAction(Intent.ACTION_TIME_CHANGED);
        events.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        events.addAction(Intent.ACTION_LOCALE_CHANGED);
        events.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        events.addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION);
        events.addAction(WifiManager.RSSI_CHANGED_ACTION);
        events.addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED);
        events.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        context.registerReceiver(this, events);
    }

    void setListener(Listener listener) {
        this.listener = listener;
        lastFan = UNKNOWN;
        if (listener != null) {
            dismissPopup(presentedPopup);
            listener.updateHeader(this);
        }
    }

    @Override public void onReceive(Context ignored, Intent intent) {
        String action = intent.getAction();
        if (HeaderEvent.ACTION.equals(action)) {
            int[] function = intent.getIntArrayExtra(HeaderEvent.EXTRA_FUNCTION);
            HeaderEvent feedback = HeaderEvent.launcherFeedback(function, intent.getStringArrayExtra(HeaderEvent.EXTRA_PARTS));
            if (feedback != null) updateFeedback(feedback);
            dismissPopup(HeaderEvent.popupLayout(function));
            if (function != null && function.length > 0 && (function[0] == SHOW_HEADER || function[0] == UPDATE_HEADER)) {
                updateIcons(intent.getIntArrayExtra(EXTRA_ICONS));
            }
        } else if (HeaderEvent.ACTION_LAYOUT_CHANGED.equals(action)) {
            // SystemUI may handle an original request after Dashi receives it. Dismiss the
            // same layout again if Honda reports that it actually became visible.
            presentedPopup = HeaderEvent.presentedPopupLayout(intent.getIntExtra(HeaderEvent.EXTRA_NEW_LAYOUT, 0));
            dismissPopup(presentedPopup);
            return;
        } else if (GPS_FIX.equals(action)) {
            gps = intent.getBooleanExtra("enabled", false);
        } else if (GPS_ENABLED.equals(action) && !intent.getBooleanExtra("enabled", false)) {
            gps = false;
        }
        if (listener != null) listener.updateHeader(this);
    }

    private void dismissPopup(int layout) {
        if (listener == null || layout == UNKNOWN) return;
        context.sendBroadcast(new Intent(HeaderEvent.ACTION).setPackage("com.android.systemui")
                .putExtra(HeaderEvent.EXTRA_FUNCTION, new int[] {HeaderEvent.FUNCTION_DISMISS, layout}));
    }

    private void updateFeedback(HeaderEvent event) {
        switch (event.kind) {
            case HeaderEvent.TEMPS:
                updateTemperatures(event);
                break;
            case HeaderEvent.FAN:
                showFan(event.level);
                break;
            case HeaderEvent.VOLUME:
                volume = event.level;
                volumeUntil = SystemClock.uptimeMillis() + VOLUME_FEEDBACK_MS;
                break;
            default:
                break;
        }
    }

    private void showFan(int level) {
        if (listener == null || level > HeaderEvent.FAN_STEPS) return;
        long now = SystemClock.uptimeMillis();
        if (level == lastFan && now - lastFanAt < HeaderListener.DUPLICATE_MS) return;
        lastFan = level;
        lastFanAt = now;
        listener.showFan(level);
    }

    int volume() {
        return SystemClock.uptimeMillis() < volumeUntil ? volume : UNKNOWN;
    }

    long volumeRemaining() {
        return Math.max(0, volumeUntil - SystemClock.uptimeMillis());
    }

    String time() {
        return DateFormat.format(DateFormat.is24HourFormat(context) ? "HH:mm" : "h:mm", new Date()).toString();
    }

    int wifi() {
        try {
            if (wifiManager != null) {
                if (!wifiManager.isWifiEnabled()) return UNKNOWN;
                WifiInfo info = wifiManager.getConnectionInfo();
                if (info == null || info.getSupplicantState() != SupplicantState.COMPLETED) return 0;
                return 1 + WifiManager.calculateSignalLevel(info.getRssi(), 3);
            }
        } catch (SecurityException ignored) {
            // Honda also reports Wi-Fi through its header protocol.
        }
        return factoryWifi;
    }

    boolean bluetooth() {
        if (factoryBluetooth != UNKNOWN) return factoryBluetooth != 0;
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) return false;
        try {
            return adapter.getProfileConnectionState(BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED
                    || adapter.getProfileConnectionState(BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED;
        } catch (SecurityException ignored) {
            return false;
        }
    }

    private void updateTemperatures(HeaderEvent climate) {
        if (climate.driver.equals(driver) && climate.passenger.equals(passenger)) return;
        driver = climate.driver;
        passenger = climate.passenger;
        CardSettings.setTemperatures(context, passenger.isEmpty() ? null : passenger, driver.isEmpty() ? null : driver);
    }

    /** Each value is paired with its slot number. Updates can carry only the slots that changed. */
    private void updateIcons(int[] parts) {
        if (parts == null) return;
        for (int i = 0; i + 1 < parts.length; i += 2) {
            int value = parts[i + 1];
            switch (parts[i]) {
                case ICON_BLUETOOTH:
                    factoryBluetooth = value;
                    break;
                case ICON_PHONE_SIGNAL:
                    // OEM levels 1–6 are encoded as 2–7. Off and out of service have no lit bars.
                    phoneSignal = value <= 0 ? UNKNOWN : value <= 1 || value >= 8 ? 0
                            : Math.max(1, Math.round((value - 1) * 4f / 6));
                    break;
                case ICON_WIFI:
                    factoryWifi = value <= 0 ? UNKNOWN : Math.min(value, 3);
                    break;
                case ICON_COMPASS:
                    heading = value >= 0 && value < HEADINGS.length ? HEADINGS[value] : HEADINGS[0];
                    break;
                default:
                    break;
            }
        }
    }
}
