package com.yubi.bondpricing.domain;

public record AmortizationStep(int paymentEpochDay, double principalFraction) {
    public AmortizationStep {
        if (!Double.isFinite(principalFraction) || principalFraction <= 0.0 || principalFraction > 1.0) {
            throw new IllegalArgumentException("Invalid amortization principalFraction: " + principalFraction);
        }
    }
}
