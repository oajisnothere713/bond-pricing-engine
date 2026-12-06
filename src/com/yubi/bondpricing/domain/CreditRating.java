package com.yubi.bondpricing.domain;

/**
 * Ordered from highest credit quality (0) to lowest (9).
 */
public enum CreditRating {
    SOVEREIGN(0, 0.0),
    AAA(1, 35.0),
    AA_PLUS(2, 65.0),
    AA(3, 95.0),
    AA_MINUS(4, 125.0),
    A_PLUS(5, 165.0),
    A(6, 210.0),
    BBB_PLUS(7, 275.0),
    BBB(8, 340.0),
    BB(9, 520.0);

    private final int rank;
    private final double defaultSpreadBps;

    CreditRating(int rank, double defaultSpreadBps) {
        this.rank = rank;
        this.defaultSpreadBps = defaultSpreadBps;
    }

    public int rank() {
        return rank;
    }

    public double defaultSpreadBps() {
        return defaultSpreadBps;
    }

    public boolean isAtLeast(CreditRating minRequired) {
        return this.rank <= minRequired.rank;
    }

    public static CreditRating fromString(String raw) {
        if (raw == null) {
            return AAA;
        }
        String norm = raw.trim().toUpperCase()
                .replace("+", "_PLUS")
                .replace("-", "_MINUS")
                .replace(' ', '_');
        if (norm.equals("GSEC") || norm.equals("SOV")) {
            return SOVEREIGN;
        }
        return valueOf(norm);
    }
}
