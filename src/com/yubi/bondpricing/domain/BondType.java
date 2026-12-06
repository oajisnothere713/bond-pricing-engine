package com.yubi.bondpricing.domain;

public enum BondType {
    FIXED_BULLET,
    ZERO_COUPON,
    STEP_UP,
    AMORTIZING,
    FLOATING_RATE,
    CALLABLE,
    PUTTABLE;

    public static BondType fromString(String raw) {
        if (raw == null) {
            return FIXED_BULLET;
        }
        return valueOf(raw.trim().toUpperCase().replace('-', '_').replace(' ', '_'));
    }
}
