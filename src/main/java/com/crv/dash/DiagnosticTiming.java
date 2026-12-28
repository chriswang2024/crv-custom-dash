package com.crv.dash;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** Read only playback counters. Some Honda payloads use different capitalization or numeric types. */
final class DiagnosticTiming {
    private static final Pattern COUNTER = Pattern.compile(
            "get(?:(?:current|total|track|song|audio|playback|play|elapsed|remaining|media)*"
                    + "(?:time|duration|position|elapsed))(?:ms|millis|milliseconds|sec|seconds)?",
            Pattern.CASE_INSENSITIVE);

    static final class Reading {
        final Number value;
        final String detail;

        Reading(Number value, String detail) {
            this.value = value;
            this.detail = detail;
        }
    }

    static Reading read(Class<?> type, Object target, String name) {
        return read(type, target, name, new Class<?>[0]);
    }

    static Reading read(Class<?> type, Object target, String name, Class<?>[] parameters, Object... args) {
        try {
            return read(type.getMethod(name, parameters), target, args);
        } catch (NoSuchMethodException missing) {
            return new Reading(null, "missing");
        } catch (RuntimeException | LinkageError error) {
            return new Reading(null, "unavailable(" + error.getClass().getSimpleName() + ")");
        }
    }

    private static Reading read(Method method, Object target, Object... args) {
        String type = method.getReturnType().getSimpleName();
        try {
            Object value = method.invoke(target, args);
            if (value instanceof Number) return new Reading((Number) value, value + "(" + type + ")");
            return new Reading(null, value == null ? "empty(" + type + ")" : "non-numeric(" + type + ")");
        } catch (InvocationTargetException error) {
            return new Reading(null, "unavailable(" + error.getCause().getClass().getSimpleName() + ")");
        } catch (IllegalAccessException | RuntimeException | LinkageError error) {
            return new Reading(null, "unavailable(" + error.getClass().getSimpleName() + ")");
        }
    }

    static String describe(Object payload, String... alreadyRead) {
        TreeMap<String, String> values = new TreeMap<>();
        for (Method method : payload.getClass().getMethods()) {
            String name = method.getName();
            if (name.length() > 60 || !COUNTER.matcher(name).matches() || method.getParameterTypes().length != 0
                    || java.lang.reflect.Modifier.isStatic(method.getModifiers())
                    || Arrays.asList(alreadyRead).contains(name)) continue;
            values.put(name, read(method, payload).detail);
            if (values.size() >= 16) break;
        }
        return values.isEmpty() ? "none" : values.toString();
    }
}
