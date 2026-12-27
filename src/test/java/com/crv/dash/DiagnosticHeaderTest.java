package com.crv.dash;

public final class DiagnosticHeaderTest {
    public static void main(String[] args) {
        String dual = DiagnosticHeader.describe(new int[] {2, 11},
                new String[] {"0", "18.5", "1", "HI"}, null);
        check(dual.contains("[0,18.5,1,HI]") && dual.endsWith("temperature change"), "known temperature change");
        String unknown = DiagnosticHeader.describe(new int[] {2, 90},
                new String[] {"42", "73", null, "private text", "123456789"}, new int[] {14, 90000});
        check(unknown.contains("function=[2,90]") && unknown.contains("textParts=[42,73,null,text,text]")
                && unknown.contains("intParts=[14,number]") && unknown.endsWith("unrecognized"),
                "unknown layout keeps control values and drops arbitrary text");
        check(DiagnosticHeader.describe(null, null, null).contains("function=absent"), "missing extras");
        check(DiagnosticHeader.extra("private").equals("[text]"), "layout strings filtered");
        check(DiagnosticHeader.extra(new int[] {1, 42}).equals("[1,42]"), "layout codes");
        System.out.println("Diagnostic header checks passed");
    }

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
