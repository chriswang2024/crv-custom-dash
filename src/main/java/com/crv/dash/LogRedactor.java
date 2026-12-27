package com.crv.dash;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Masks what identifies a person before a log line is stored, so that a log can be sent in a bug report as it is.
 *
 * Bluetooth addresses and the phone's name become short tokens. The same address always gives the same token on
 * one install, so lines can still be matched up; the token cannot be turned back into the address. Wi-Fi network
 * names and long hex dumps (the iPhone's identification data contains its Bluetooth address) are replaced. Lines
 * that could carry a password or a song's title are dropped whole. Pure Java, so it runs in the tests.
 */
final class LogRedactor {
    // Some A2DP messages concatenate an address and the next word without a space.
    private static final Pattern MAC = Pattern.compile("(?<![0-9A-Za-z])(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}");
    // Addresses written without colons: Honda's "[DUMP:6]4089C223A641" and AirPlay's "D=0x4089c223a641".
    private static final Pattern MAC_PLAIN = Pattern.compile("(\\[DUMP:\\d+\\]|D=0x)([0-9A-Fa-f]{12})(?![0-9A-Fa-f])");
    private static final Pattern LONG_HEX = Pattern.compile("(?<![0-9A-Za-z])[0-9A-Fa-f]{48,}(?![0-9A-Za-z])");
    private static final Pattern SSID = Pattern.compile("(?i)(SSID\\s*=\\s*)('[^']*'|\"[^\"]*\")");
    private static final Pattern SECRET = Pattern.compile("(?i)passphrase|\\bpsk\\b|\\bpassword\\b|wpa_passphrase|pairing key|\\bkey=");
    private static final Pattern IDENTIFIER = Pattern.compile(
            "(?i)(?:serial[ _-]?(?:number|no)|\\bvin|\\bimei|phone[ _-]?number)\\s*[=:]");
    private static final Pattern TITLE = Pattern.compile("(?i)\\b(title|artist|album|track ?name|song ?name|genre)\\s*[=:]\\s*[^\\s,;]");
    // The places the phone's name appears. The name ends at the next field.
    private static final Pattern[] NAMES = {
        Pattern.compile("(?i)(device ?name\\s*[=:]\\s*)(.+?)(?=\\s+(?:bluetoothId|address|addr|profile|state|name)\\b|[,;)\\]]|$)"),
        Pattern.compile("(?<![A-Za-z])((?:parent ?)?name\\s*[=:]\\s*)(.+?)(?=\\s+(?:bluetoothId|address|addr|profile|state)\\b|[,;)\\]]|$)", Pattern.CASE_INSENSITIVE),
        Pattern.compile("(From=)(.+?)(?= D=| A=|$)"),
    };
    private static final int MAX_NAMES = 8;

    private final String salt;
    private final List<String> learned = new ArrayList<>();

    LogRedactor(String salt) {
        this.salt = salt;
    }

    /** The line with its identifying parts masked, or null when the whole line must not be stored. */
    String clean(String line) {
        if (SECRET.matcher(line).find() || TITLE.matcher(line).find() || IDENTIFIER.matcher(line).find()) return null;
        String out = line;
        for (Pattern pattern : NAMES) {
            Matcher match = pattern.matcher(out);
            if (!match.find()) continue;
            StringBuffer replaced = new StringBuffer(out.length());
            do {
                String name = match.group(2).trim();
                if (!isPlaceholder(name) && distinctive(name)) learn(name);
                match.appendReplacement(replaced, Matcher.quoteReplacement(match.group(1) + (name.isEmpty() ? "" : "<name>")));
            } while (match.find());
            match.appendTail(replaced);
            out = replaced.toString();
        }
        // A name seen once is masked wherever it appears afterwards, such as inside a sentence.
        for (String name : learned) {
            if (out.contains(name)) out = out.replace(name, "<name>");
        }
        out = replaceAll(MAC, out, 0);
        out = replaceAll(MAC_PLAIN, out, 2);
        out = SSID.matcher(out).replaceAll("$1'<ssid>'");
        out = LONG_HEX.matcher(out).replaceAll("<hex>");
        return out;
    }

    private static boolean isPlaceholder(String name) {
        return name.equals("<name>") || name.equals("null") || name.equals("(null)") || name.equals("none");
    }

    /** Only a name that looks like a phone's is masked outside the places it was found, so common words survive. */
    private static boolean distinctive(String name) {
        String lower = name.toLowerCase(java.util.Locale.US);
        return name.length() >= 5 && (name.indexOf(' ') > 0 || name.indexOf('\'') >= 0 || name.indexOf('\u2019') >= 0
                || lower.contains("phone") || lower.contains("pad"));
    }

    private void learn(String name) {
        if (learned.contains(name)) return;
        if (learned.size() >= MAX_NAMES) learned.remove(0);
        learned.add(name);
    }

    private String replaceAll(Pattern pattern, String text, int group) {
        Matcher match = pattern.matcher(text);
        if (!match.find()) return text;
        StringBuffer out = new StringBuffer(text.length());
        do {
            String address = group == 0 ? match.group() : match.group(group);
            String prefix = group == 0 ? "" : match.group(1);
            match.appendReplacement(out, Matcher.quoteReplacement(prefix + token(address)));
        } while (match.find());
        match.appendTail(out);
        return out.toString();
    }

    private String token(String address) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] hash = digest.digest((salt + address.toLowerCase(java.util.Locale.US).replace(":", "")).getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder("bt-");
            for (int i = 0; i < 3; i++) {
                hex.append(Character.forDigit((hash[i] & 0xff) >> 4, 16));
                hex.append(Character.forDigit(hash[i] & 15, 16));
            }
            return hex.toString();
        } catch (Exception impossible) {
            return "bt-?";
        }
    }
}
