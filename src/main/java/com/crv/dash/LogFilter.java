package com.crv.dash;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides which lines of the head unit's log are worth keeping for diagnosing CarPlay, wireless CarPlay and the card.
 *
 * The head unit's own log ring holds only a few minutes, because Honda's iPod/iAP2 code writes about a megabyte of
 * enumeration messages in that time. What is kept is what explains a connection, an audio stream or a button press:
 * the wireless receiver and its helper, the AirPlay engine, Honda's CarPlay audio and screen drivers, the services
 * that route audio and Bluetooth, the Wi-Fi and Bluetooth stacks, and this app. Pure Java, so it runs in the tests.
 */
final class LogFilter {
    /** One line of {@code logcat -v threadtime}. The year is optional: stock Android leaves it out. */
    static final class Entry {
        final String time, level, tag, message;

        Entry(String time, String level, String tag, String message) {
            this.time = time;
            this.level = level;
            this.tag = tag;
            this.message = message;
        }
    }

    private static final Pattern THREADTIME = Pattern.compile(
            "^((?:\\d{4}-)?\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d{3})\\s+\\d+\\s+\\d+\\s+([VDIWEF])\\s+(.*?)\\s*: ?(.*)$");

    /** Tags handed to logcat, so that the rest never leaves the log daemon. Event log tags are listed too. */
    static final String[] TAGS = {
        "WCP", "AP_MCS", "MCS", "MC", "mcreset",
        "AvApService", "AVPlayer", "CarPlayApService", "StrgSwApService", "ExternalDisplayOutService",
        "LinkManager", "LinkManagerIAP", "HftApService", "BluetoothA2dpService", "WifiApService", "WifiService",
        "wpa_supplicant", "hostapd", "ActivityManager", "DEBUG", "libc", "AndroidRuntime",
        "CrvSample", "CrvLog", "CrvFeed", "CrvVolume", "CrvTouch", "CrvStartup", "CrvBarBan", "CrvSetup",
        "CrvDash", "CrvDiagnostic", "CrvRange", "CrvJam",
        "CrvUpdate", "CrvBubbles", "CrvClimate", "ClusterNav", "ClusterPage", "ClusterIgnition",
        "am_crash", "am_anr", "am_proc_start", "power_sleep_requested", "power_screen_state", "boot_progress_start"
    };

    private static final Pattern MCS_COMPONENT = Pattern.compile("\\[(DMEDIA_[A-Z0-9_]+|DPORT_[A-Z0-9_]+)\\s*:");
    private static final Pattern FAILED = Pattern.compile("(?i)fail|error|timeout|timed out|died|crash|fatal|denied");
    private static final Pattern NUMBER = Pattern.compile("0x[0-9a-fA-F]+|[0-9]+");

    private LogFilter() {
    }

    /** Null when the line is not a logcat line, such as a header or the "beginning of" marker. */
    static Entry parse(String line) {
        Matcher match = THREADTIME.matcher(line);
        if (!match.matches()) return null;
        return new Entry(match.group(1), match.group(2), match.group(3), match.group(4));
    }

    /** Whether the line is worth keeping. The rate limit and the masking come after this. */
    static boolean keep(Entry entry) {
        String tag = entry.tag, message = entry.message;
        switch (tag) {
            case "WCP":
            case "AP_MCS":
            case "mcreset":
            case "CrvSample":
            case "CrvLog":
            case "wpa_supplicant":
            case "hostapd":
            case "DEBUG":
            case "libc":
            case "AndroidRuntime":
            case "am_crash":
            case "am_anr":
            case "am_proc_start":
            case "power_sleep_requested":
            case "power_screen_state":
            case "boot_progress_start":
            case "AvApService":
            case "AVPlayer":
            case "CarPlayApService":
            case "StrgSwApService":
            case "LinkManagerIAP":
            case "BluetoothA2dpService":
            case "WifiApService":
                return true;
            case "MCS":
                return keepMcs(message);
            case "MC":
                // The media service's own half of Honda's stack: connection trouble and anything about Bluetooth.
                return FAILED.matcher(message).find() || message.contains("luetooth") || message.contains("wiap");
            case "LinkManager":
                // State changes and failures, not the network queries it repeats every second.
                return !message.contains("getNetworkInfo") && !message.contains("getLinkProperties");
            case "HftApService":
                return message.contains("BLUETOOTH_CONNECTION_STATE") || message.contains("AutoConnect")
                        || message.contains("onReceiveCarPlayAuthentication");
            case "ExternalDisplayOutService":
                // Wheel volume and the current source. The rest is the list scan repeating itself.
                return message.contains("requestStrgSwEventFb") || message.contains("AV_CHANGE_AUDIO")
                        || message.contains("getSmartPhoneState") || message.contains("NOTIFY_CARPLAY");
            case "WifiService":
                return message.contains("setWifiEnabled") || message.contains("Tether")
                        || message.contains("ConnectivityChange for WIFI");
            case "ActivityManager":
                return message.contains("has died") || message.contains("mcservice") || message.contains("crv")
                        || message.contains("carplay") || message.contains("ANR") || message.contains("Force");
            default:
                // Everything this app logs, under the tags it uses.
                return tag.startsWith("Crv") || tag.startsWith("Cluster");
        }
    }

    private static boolean keepMcs(String message) {
        Matcher match = MCS_COMPONENT.matcher(message);
        if (!match.find()) return false;
        String component = match.group(1);
        if (component.startsWith("DMEDIA_DRV_CARPLAY")) {
            // Each property the phone asks for and each property set is logged twice. The second line says only "Done".
            if (message.contains("SetProperty: Done") || message.contains("CopyProperty: Done. err [0]")) return false;
            return true;
        }
        if (component.equals("DPORT_BT_TRNS")) return true;
        // The links between the receiver and the media service, only when they fail.
        if (component.equals("DPORT_IPC")) return message.contains("ailed");
        return false;
    }

    /** What makes two lines "the same message" for the rate limit: the text with its numbers removed. */
    static String key(Entry entry) {
        String text = entry.message.length() > 120 ? entry.message.substring(0, 120) : entry.message;
        return entry.tag + ' ' + NUMBER.matcher(text).replaceAll("#");
    }
}
