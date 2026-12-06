package com.yubi.bondpricing.elasticity;

import java.util.List;
import java.util.Map;

public record MarketClearingResult(
        String bondId,
        Status status,
        double targetIssuanceSize,
        double maxEligibleCapacity,
        double fairDirtyPricePer100,
        double fairYield,
        double clearingDirtyPricePer100,
        double clearingCleanPricePer100,
        double clearingYield,
        double clearingZSpreadBps,
        double clearingPriceElasticity,
        DemandModel.ElasticityRegime elasticityRegime,
        double subscriptionRatioAtFairValue,
        Map<String, Double> cohortAllocations,
        List<DemandCurvePoint> demandCurve
) {
    public enum Status {
        CLEARED,
        UNDERSUBSCRIBED,
        NO_ELIGIBLE_COHORTS
    }

    public record DemandCurvePoint(
            double dirtyPricePer100,
            double yield,
            double totalDemand,
            double priceElasticity
    ) {}
}
