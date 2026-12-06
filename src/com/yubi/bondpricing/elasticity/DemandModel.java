package com.yubi.bondpricing.elasticity;

import com.yubi.bondpricing.domain.CreditRating;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Multi-cohort smooth logistic-yield demand model linking fixed-income duration
 * to Price Elasticity of Demand (eps_P) and Yield Elasticity of Demand (eps_y).
 */
public final class DemandModel {
    public enum ElasticityRegime {
        INELASTIC,
        UNIT_ELASTIC,
        ELASTIC
    }

    public record ElasticitySnapshot(
            double dirtyPricePer100,
            double yield,
            double totalDemand,
            double maxEligibleCapacity,
            double priceElasticity,
            double yieldElasticity,
            double demandPerBpYield,
            ElasticityRegime regime,
            Map<String, Double> cohortAllocations
    ) {}

    private final List<InvestorCohort> cohorts;

    public DemandModel(List<InvestorCohort> cohorts) {
        if (cohorts == null || cohorts.isEmpty()) {
            throw new IllegalArgumentException("DemandModel requires at least one InvestorCohort");
        }
        this.cohorts = List.copyOf(cohorts);
    }

    public List<InvestorCohort> cohorts() {
        return cohorts;
    }

    public double maxEligibleCapacity(CreditRating rating) {
        double sum = 0.0;
        for (InvestorCohort c : cohorts) {
            if (c.isEligible(rating)) {
                sum += c.maxCapacity();
            }
        }
        return sum;
    }

    public double totalDemandAtYield(CreditRating rating, double yield) {
        double sum = 0.0;
        for (InvestorCohort c : cohorts) {
            if (c.isEligible(rating)) {
                sum += c.demandAtYield(yield);
            }
        }
        return sum;
    }

    public ElasticitySnapshot evaluate(
            CreditRating rating, double dirtyPricePer100, double yield, double modifiedDuration) {
        double totalQ = 0.0;
        double dQdy = 0.0;
        Map<String, Double> alloc = new LinkedHashMap<>();

        for (InvestorCohort c : cohorts) {
            if (c.isEligible(rating)) {
                double q = c.demandAtYield(yield);
                totalQ += q;
                dQdy += c.demandDerivativeWrtYield(yield);
                alloc.put(c.name(), q);
            } else {
                alloc.put(c.name(), 0.0);
            }
        }

        double maxCap = maxEligibleCapacity(rating);
        double priceElasticity = 0.0;
        double yieldElasticity = 0.0;
        if (totalQ > 1e-15 && modifiedDuration > 1e-12) {
            priceElasticity = -(1.0 / modifiedDuration) * (dQdy / totalQ);
            yieldElasticity = (yield / totalQ) * dQdy;
        }
        double demandPerBp = dQdy * 1e-4;

        double absEps = Math.abs(priceElasticity);
        ElasticityRegime regime;
        if (Math.abs(absEps - 1.0) <= 0.05) {
            regime = ElasticityRegime.UNIT_ELASTIC;
        } else if (absEps < 1.0) {
            regime = ElasticityRegime.INELASTIC;
        } else {
            regime = ElasticityRegime.ELASTIC;
        }

        return new ElasticitySnapshot(
                dirtyPricePer100,
                yield,
                totalQ,
                maxCap,
                priceElasticity,
                yieldElasticity,
                demandPerBp,
                regime,
                Map.copyOf(alloc));
    }

    /**
     * Realistic Indian institutional + wealth debt-book demand cohorts anchored around a benchmark yield.
     */
    public static DemandModel defaultInstitutionalAndWealth(double anchorYield) {
        return new DemandModel(List.of(
                new InvestorCohort("Banks & Primary Dealers", 350.0, anchorYield - 0.0025, 220.0, CreditRating.AA_PLUS),
                new InvestorCohort("Debt Mutual Funds", 300.0, anchorYield + 0.0010, 310.0, CreditRating.AA_MINUS),
                new InvestorCohort("Insurance & Pension Funds", 250.0, anchorYield + 0.0035, 190.0, CreditRating.AA),
                new InvestorCohort("HNI & Retail Wealth", 150.0, anchorYield + 0.0065, 260.0, CreditRating.BBB)
        ));
    }
}
