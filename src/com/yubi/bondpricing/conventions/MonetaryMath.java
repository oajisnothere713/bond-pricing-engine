package com.yubi.bondpricing.conventions;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Exact fixed-point BigDecimal accounting utilities and Neumaier compensated
 * summation for high-precision IEEE-754 discounting.
 */
public final class MonetaryMath {
    public static final MathContext MC = MathContext.DECIMAL128;
    public static final int INTERNAL_SCALE = 12;
    public static final int REPORT_SCALE = 6;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_EVEN;
    public static final BigDecimal HUNDRED = BigDecimal.valueOf(100L);

    private MonetaryMath() {}

    public static BigDecimal bd(double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Non-finite value: " + value);
        }
        return BigDecimal.valueOf(value);
    }

    public static BigDecimal scaleInternal(BigDecimal value) {
        return value.setScale(INTERNAL_SCALE, ROUNDING);
    }

    public static BigDecimal scaleReport(BigDecimal value) {
        return value.setScale(REPORT_SCALE, ROUNDING);
    }

    public static BigDecimal couponAmount(BigDecimal notional, double annualRate, double accrualFactor) {
        return notional
                .multiply(bd(annualRate), MC)
                .multiply(bd(accrualFactor), MC)
                .setScale(INTERNAL_SCALE, ROUNDING);
    }

    public static double toPer100(BigDecimal amount, BigDecimal faceValue) {
        return amount.multiply(HUNDRED, MC).divide(faceValue, MC).doubleValue();
    }

    /**
     * Neumaier's improved Kahan-Babuška compensated summation to eliminate
     * catastrophic cancellation and accumulation drift across long bond schedules.
     */
    public static final class NeumaierAccumulator {
        private double sum = 0.0;
        private double compensation = 0.0;

        public void add(double value) {
            double t = sum + value;
            if (Math.abs(sum) >= Math.abs(value)) {
                compensation += (sum - t) + value;
            } else {
                compensation += (value - t) + sum;
            }
            sum = t;
        }

        public double result() {
            return sum + compensation;
        }

        public void reset() {
            sum = 0.0;
            compensation = 0.0;
        }
    }
}
