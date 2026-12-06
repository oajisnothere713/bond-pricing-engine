package com.yubi.bondpricing.domain;

public record CouponStep(int effectiveEpochDay, double annualRate) {
    public CouponStep {
        if (!Double.isFinite(annualRate) || annualRate < -0.10 || annualRate > 1.0) {
            throw new IllegalArgumentException("Invalid step annualRate: " + annualRate);
        }
    }
}
