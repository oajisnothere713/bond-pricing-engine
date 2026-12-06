package com.yubi.bondpricing;

/**
 * Automated verification entrypoint executing golden parity, edge-case,
 * and 10,000-bond property-based invariant test suites.
 */
public final class AllTests {
    private AllTests() {}

    public static void main(String[] args) {
        System.out.println("============================================================================");
        System.out.println(" YUBI BOND PRICING ENGINE - AUTOMATED INVARIANT & PARITY TEST SUITE");
        System.out.println("============================================================================");

        GoldenParityTests.runAll();
        EdgeCaseTests.runAll();
        InvariantPropertyTests.runAll();
        GeneralizationTests.runAll();

        int exit = TestFramework.finish();
        if (exit != 0) {
            System.exit(exit);
        }
    }
}
