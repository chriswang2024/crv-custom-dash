package com.crv.dash;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Read only playback counters. Some Honda payloads use different capitalization or numeric types. */
final class DiagnosticTiming {
    private static final Pattern COUNTER = Pattern.compile(
            "get(?:(?:current|total|track|song|audio|playback|play|elapsed|remaining|media)*"
                    + "(?:time|duration|position|elapsed))(?:ms|millis|milliseconds|sec|seconds)?",
            Pattern.CASE_INSENSITIVE);

    static String describe(Object payload) {
        TreeMap<String, String> values = new TreeMap<>();
        for (Method method : payload.getClass().getMethods()) {
            String name = method.getName();
            if (name.length() > 60 || !COUNTER.matcher(name).matches() || method.getParameterTypes().length != 0
                    || java.lang.reflect.Modifier.isStatic(method.getModifiers())) continue;
            String type = method.getReturnType().getSimpleName();
            try {
                Object value = method.invoke(payload);
                String reading = value instanceof Number ? value.toString() : "non-numeric";
                values.put(name, reading + "(" + type + ")");
            } catch (IllegalAccessException | InvocationTargetException | RuntimeException error) {
                values.put(name, "unavailable(" + type + ")");
            }
            if (values.size() >= 16) break;
        }
        return values.isEmpty() ? "none" : values.toString();
    }
}
