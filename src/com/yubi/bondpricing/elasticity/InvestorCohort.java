package com.yubi.bondpricing.elasticity;

import com.yubi.bondpricing.domain.CreditRating;

import java.util.Objects;

/**
 * Represents an investor cohort in the primary/secondary debt order book.
 * Demand follows Q_k(y) = maxCapacity / (1 + exp(-sensitivityBeta * (y - reservationYield))).
 */
public record InvestorCohort(
        String name,
        double maxCapacity,
        double reservationYield,
        double sensitivityBeta,
        CreditRating minRating
) {
    public InvestorCohort {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(minRating, "minRating");
        if (!Double.isFinite(maxCapacity) || maxCapacity <= 0.0) {
            throw new IllegalArgumentException("maxCapacity must be positive");
        }
        if (!Double.isFinite(reservationYield)) {
            throw new IllegalArgumentException("reservationYield must be finite");
        }
        if (!Double.isFinite(sensitivityBeta) || sensitivityBeta <= 0.0) {
            throw new IllegalArgumentException("sensitivityBeta must be positive");
        }
    }

    public boolean isEligible(CreditRating bondRating) {
        return bondRating.isAtLeast(minRating);
    }

    public double demandAtYield(double yield) {
        double arg = -sensitivityBeta * (yield - reservationYield);
        if (arg > 60.0) {
            return maxCapacity * Math.exp(-arg);
        }
        if (arg < -60.0) {
            return maxCapacity;
        }
        return maxCapacity / (1.0 + Math.exp(arg));
    }

    public double demandDerivativeWrtYield(double yield) {
        double q = demandAtYield(yield);
        return sensitivityBeta * q * (1.0 - q / maxCapacity);
    }
}
