package com.crv.dash;

/** Plain Java checks for the masking applied before a log line is stored. */
public final class LogRedactorTest {
    public static void main(String[] args) {
        LogRedactor r = new LogRedactor("salt-one");

        String mac = r.clean("I LinkManager: device:40:89:C2:23:A6:41 connected");
        check(mac != null && !mac.contains("40:89") && mac.contains("bt-"), "address with a colon before it: " + mac);
        String again = r.clean("I x: 40:89:c2:23:a6:41");
        check(again != null && again.contains(token(mac)), "same address, same token regardless of case");
        String other = r.clean("I x: 40:89:C2:23:A6:42");
        check(other != null && !other.contains(token(mac)), "different address, different token");
        check(r.clean("40:89:C2:23:A6:41 and 40:89:C2:23:A6:42").equals(token(mac) + " and " + token(other)),
                "mask every address on a line");
        check(!new LogRedactor("salt-two").clean("I x: 40:89:C2:23:A6:41").contains(token(mac)), "salt changes the token");
        check(r.clean("BluetoothA2dpService: device:40:89:C2:23:A6:41Connected").contains(token(mac)),
                "address adjacent to text");
        check(r.clean("CarPlayApService: serialNumber=ABC1234") == null, "serial dropped");
        check(r.clean("AvApService: SerialNumber : 12345678901234567") == null, "serial with spaces dropped");
        check(r.clean("CarPlayApService: VIN=12345678901234567") == null, "VIN dropped");

        String dump = r.clean("[DUMP:6]4089C223A641 rest");
        check(dump != null && !dump.contains("4089C223A641") && dump.contains("[DUMP:6]bt-"), "dump form: " + dump);
        String airplay = r.clean("From=1.2.3.4 D=0x4089c223a641 A=1");
        check(airplay != null && !airplay.contains("4089c223a641"), "AirPlay D= form: " + airplay);
        check(r.clean("md5 551ae4e301c571760d1791e6").contains("551ae4e301c571760d1791e6"), "short hex such as a checksum survives");
        String hex = r.clean("blob " + "ab".repeat(30));
        check(hex.contains("<hex>") && !hex.contains("abab"), "long hex run");

        String ssid = r.clean("I WCP: joining SSID='Chris Wang iPhone' on channel 149");
        check(ssid.contains("'<ssid>'") && !ssid.contains("Wang") && ssid.contains("channel 149"), "ssid: " + ssid);

        LogRedactor n = new LogRedactor("s");
        String name = n.clean("I HftApService: deviceName=Chris’s iPhone bluetoothId=1");
        check(name != null && name.contains("<name>") && !name.contains("Chris") && name.contains("bluetoothId=1"), "name field: " + name);
        String later = n.clean("I x: Connecting to Chris’s iPhone now");
        check(later != null && !later.contains("Chris"), "learned name masked elsewhere: " + later);
        String plain = new LogRedactor("s").clean("I x: name=null");
        check(plain.contains("name=null") || plain.contains("<name>"), "placeholder");
        check(new LogRedactor("s").clean("I x: the phone is ready").equals("I x: the phone is ready"), "ordinary line unchanged");

        check(r.clean("I x: wpa_passphrase=hunter22") == null, "passphrase dropped");
        check(r.clean("I x: psk set") == null, "psk dropped");
        check(r.clean("I x: key=abcdef") == null, "key= dropped");
        check(r.clean("I AvApService: title=Some Song") == null, "title dropped");
        check(r.clean("I AvApService: Artist: Someone") == null, "artist dropped");
        check(r.clean("I x: the title bar") != null, "the word title alone is fine");
        System.out.println("LogRedactor checks passed");
    }

    private static String token(String line) {
        int at = line.indexOf("bt-");
        return line.substring(at, at + 9);
    }

    private static void check(boolean passed, String name) {
        if (!passed) throw new AssertionError(name);
    }
}
