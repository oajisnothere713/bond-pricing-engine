package com.yubi.bondpricing.curve;

import com.yubi.bondpricing.domain.CreditRating;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable valuation market snapshot shared lock-free across concurrent pricing workers.
 */
public final class MarketSnapshot {
    private final int valuationEpochDay;
    private final YieldCurve riskFreeCurve;
    private final EnumMap<CreditRating, YieldCurve> creditSpreadCurves;
    private final double liquiditySpreadBps;
    private final long versionId;

    public MarketSnapshot(
            int valuationEpochDay,
            YieldCurve riskFreeCurve,
            Map<CreditRating, YieldCurve> creditSpreadCurves,
            double liquiditySpreadBps,
            long versionId) {
        this.valuationEpochDay = valuationEpochDay;
        this.riskFreeCurve = Objects.requireNonNull(riskFreeCurve, "riskFreeCurve");
        this.creditSpreadCurves = new EnumMap<>(CreditRating.class);
        if (creditSpreadCurves != null) {
            this.creditSpreadCurves.putAll(creditSpreadCurves);
        }
        if (!Double.isFinite(liquiditySpreadBps) || liquiditySpreadBps < -100.0 || liquiditySpreadBps > 5000.0) {
            throw new IllegalArgumentException("Invalid liquiditySpreadBps: " + liquiditySpreadBps);
        }
        this.liquiditySpreadBps = liquiditySpreadBps;
        this.versionId = versionId;
    }

    public int valuationEpochDay() { return valuationEpochDay; }
    public YieldCurve riskFreeCurve() { return riskFreeCurve; }
    public double liquiditySpreadBps() { return liquiditySpreadBps; }
    public long versionId() { return versionId; }

    public double creditSpreadRate(CreditRating rating, double t) {
        YieldCurve spreadCurve = creditSpreadCurves.get(rating);
        if (spreadCurve != null) {
            return spreadCurve.zeroRate(Math.max(t, 1e-4));
        }
        return rating.defaultSpreadBps() * 1e-4;
    }

    public double compositeDiscountFactor(CreditRating rating, double t) {
        if (t <= 0.0) {
            return 1.0;
        }
        double rfDf = riskFreeCurve.discountFactor(t);
        double spread = creditSpreadRate(rating, t) + liquiditySpreadBps * 1e-4;
        return rfDf * Math.exp(-spread * t);
    }

    public MarketSnapshot withBumpedRiskFree(YieldCurve bumpedRiskFree) {
        return new MarketSnapshot(valuationEpochDay, bumpedRiskFree, creditSpreadCurves, liquiditySpreadBps, versionId);
    }

    public static MarketSnapshot defaultIndianMarket(int valuationEpochDay) {
        double[] tenors = {0.25, 0.5, 1.0, 2.0, 3.0, 5.0, 7.0, 10.0, 15.0, 30.0};
        double[] gsecZeros = {0.0645, 0.0655, 0.0668, 0.0678, 0.0685, 0.0695, 0.0702, 0.0708, 0.0715, 0.0722};
        YieldCurve rf = YieldCurve.fromZeroRates("IN_GSEC", tenors, gsecZeros, InterpolationMethod.MONOTONE_CUBIC_ZERO);

        EnumMap<CreditRating, YieldCurve> spreads = new EnumMap<>(CreditRating.class);
        for (CreditRating r : CreditRating.values()) {
            double base = r.defaultSpreadBps() * 1e-4;
            double[] rSpreads = new double[tenors.length];
            for (int i = 0; i < tenors.length; i++) {
                // Slight upward credit spread term structure
                rSpreads[i] = base * (0.90 + 0.20 * Math.min(tenors[i] / 10.0, 1.5));
            }
            spreads.put(r, YieldCurve.fromZeroRates("SPREAD_" + r.name(), tenors, rSpreads, InterpolationMethod.LINEAR_ZERO));
        }
        return new MarketSnapshot(valuationEpochDay, rf, spreads, 5.0, 1L);
    }
}
