package com.yubi.bondpricing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Zero-dependency deterministic unit, golden-parity, and property-based test runner.
 */
public final class TestFramework {
    private static int passed = 0;
    private static int failed = 0;
    private static final List<String> failures = new ArrayList<>();

    private TestFramework() {}

    public static void test(String name, Runnable body) {
        long t0 = System.nanoTime();
        try {
            body.run();
            passed++;
            double ms = (System.nanoTime() - t0) / 1e6;
            System.out.printf(Locale.ROOT, "  [PASS] %-56s (%.2f ms)%n", name, ms);
        } catch (Throwable t) {
            failed++;
            failures.add(name + " -> " + t.getMessage());
            System.out.printf(Locale.ROOT, "  [FAIL] %-56s : %s%n", name, t.getMessage());
        }
    }

    public static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError(msg);
        }
    }

    public static void assertFalse(boolean cond, String msg) {
        if (cond) {
            throw new AssertionError(msg);
        }
    }

    public static void assertEquals(int expected, int actual, String msg) {
        if (expected != actual) {
            throw new AssertionError(msg + " | expected=" + expected + ", actual=" + actual);
        }
    }

    public static void assertEquals(String expected, String actual, String msg) {
        if (!expected.equals(actual)) {
            throw new AssertionError(msg + " | expected=" + expected + ", actual=" + actual);
        }
    }

    public static void assertClose(double expected, double actual, double tol, String msg) {
        if (!Double.isFinite(actual) || Math.abs(expected - actual) > tol) {
            throw new AssertionError(String.format(Locale.ROOT,
                    "%s | expected=%.12f, actual=%.12f, diff=%.3e > tol=%.3e",
                    msg, expected, actual, Math.abs(expected - actual), tol));
        }
    }

    public static void assertThrows(Class<? extends Throwable> exType, Runnable action, String msg) {
        try {
            action.run();
        } catch (Throwable t) {
            if (exType.isInstance(t)) {
                return;
            }
            throw new AssertionError(msg + " | expected " + exType.getSimpleName() + ", got " + t.getClass().getSimpleName());
        }
        throw new AssertionError(msg + " | expected " + exType.getSimpleName() + " to be thrown");
    }

    public static int finish() {
        System.out.println("----------------------------------------------------------------------------");
        System.out.printf(Locale.ROOT, "TEST SUMMARY: %d passed, %d failed%n", passed, failed);
        if (!failures.isEmpty()) {
            System.out.println("FAILURES:");
            for (String f : failures) {
                System.out.println("  - " + f);
            }
        }
        return failed == 0 ? 0 : 1;
    }
}
