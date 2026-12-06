package com.yubi.bondpricing.pricing;

public record PricingResult(
        String bondId,
        int valuationDay,
        double dirtyPricePer100,
        double cleanPricePer100,
        double accruedInterestPer100,
        double dirtyMarketValue,
        double cleanMarketValue,
        double ytm,
        double yieldToWorst,
        double zSpreadBps,
        double gSpreadBps,
        double macaulayDuration,
        double modifiedDuration,
        double effectiveDuration,
        double convexity,
        double dv01,
        double[] keyRateDurations,
        int cashFlowCount,
        int solverIterations,
        boolean converged
) {
    public static final double[] KRD_TENORS = {1.0, 2.0, 3.0, 5.0, 7.0, 10.0, 15.0, 30.0};
}
