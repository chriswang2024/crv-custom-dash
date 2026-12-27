package com.crv.dash;

/** Keeps the control data needed to recognize a header layout. Other strings are represented by their type. */
final class DiagnosticHeader {
    private static final int LIMIT = 16;

    static String extra(Object value) {
        if (value == null) return "absent";
        if (value instanceof int[]) return numbers((int[]) value);
        if (value instanceof String[]) return textParts((String[]) value);
        if (value instanceof Integer) return numbers(new int[] {(Integer) value});
        if (value instanceof String) return textParts(new String[] {(String) value});
        return "other";
    }

    static String describe(int[] function, String[] parts, int[] numericParts) {
        HeaderEvent event = HeaderEvent.parse(function, parts);
        String kind = "unrecognized";
        if (event != null) {
            if (event.kind == HeaderEvent.TEMPS) kind = event.interrupt ? "temperature change" : "resting temperature";
            else if (event.kind == HeaderEvent.FAN) kind = "fan";
            else if (event.kind == HeaderEvent.VOLUME) kind = "volume";
        }
        return "function=" + numbers(function) + " textParts=" + textParts(parts) + " intParts=" + numbers(numericParts)
                + " parsed=" + kind;
    }

    private static String numbers(int[] values) {
        if (values == null) return "absent";
        StringBuilder text = new StringBuilder("[");
        for (int i = 0; i < Math.min(LIMIT, values.length); i++) {
            if (i > 0) text.append(',');
            int value = values[i];
            text.append(value >= -9999 && value <= 9999 ? String.valueOf(value) : "number");
        }
        return end(text, values.length);
    }

    private static String textParts(String[] values) {
        if (values == null) return "absent";
        StringBuilder text = new StringBuilder("[");
        for (int i = 0; i < Math.min(LIMIT, values.length); i++) {
            if (i > 0) text.append(',');
            if (values[i] == null) {
                text.append("null");
                continue;
            }
            String value = values[i].trim();
            if (value.isEmpty()) text.append("blank");
            else if (value.matches("-?[0-9]{1,3}(\\.[0-9]{1,2})?|LO|HI")) text.append(value);
            else text.append("text");
        }
        return end(text, values.length);
    }

    private static String end(StringBuilder text, int size) {
        if (size > LIMIT) text.append(",… total=").append(size);
        return text.append(']').toString();
    }
}
