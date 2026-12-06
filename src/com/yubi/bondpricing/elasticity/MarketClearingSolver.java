package com.yubi.bondpricing.elasticity;

import com.yubi.bondpricing.curve.MarketSnapshot;
import com.yubi.bondpricing.domain.BondSpec;
import com.yubi.bondpricing.domain.CashFlow;
import com.yubi.bondpricing.pricing.BondPricer;
import com.yubi.bondpricing.pricing.FastBondKernel;
import com.yubi.bondpricing.pricing.PricingResult;
import com.yubi.bondpricing.pricing.RootFinder;
import com.yubi.bondpricing.schedule.ScheduleGenerator;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Dutch-auction / primary book-building market-clearing solver.
 * Finds clearing price P* and yield y* such that total investor demand Q(P*) = targetIssuanceSize.
 */
public final class MarketClearingSolver {
    private static final double MIN_YIELD = -0.05;
    private static final double MAX_YIELD = 0.60;

    private MarketClearingSolver() {}

    public static MarketClearingResult solve(
            BondSpec spec, MarketSnapshot market, DemandModel model, double targetIssuanceSize) {
        if (!Double.isFinite(targetIssuanceSize) || targetIssuanceSize <= 0.0) {
            throw new IllegalArgumentException("targetIssuanceSize must be positive");
        }

        PricingResult fair = BondPricer.price(spec, market, false);
        double maxCap = model.maxEligibleCapacity(spec.creditRating());

        if (maxCap <= 1e-12) {
            return new MarketClearingResult(
                    spec.bondId(), MarketClearingResult.Status.NO_ELIGIBLE_COHORTS,
                    targetIssuanceSize, 0.0, fair.dirtyPricePer100(), fair.ytm(),
                    Double.NaN, Double.NaN, Double.NaN, Double.NaN, 0.0,
                    DemandModel.ElasticityRegime.INELASTIC, 0.0, Map.of(), List.of());
        }

        double fairDemand = model.totalDemandAtYield(spec.creditRating(), fair.ytm());
        double subscriptionRatio = fairDemand / targetIssuanceSize;

        List<CashFlow> schedule = ScheduleGenerator.generate(spec, market.valuationEpochDay(), market.riskFreeCurve());
        BondPricer.PreparedFlows pf = BondPricer.prepareFlows(spec, schedule, market.valuationEpochDay(), market);
        int freq = spec.effectiveYieldFrequency();

        List<MarketClearingResult.DemandCurvePoint> curve = buildDemandCurve(spec, model, pf, freq, fair.ytm());

        double qMin = model.totalDemandAtYield(spec.creditRating(), MIN_YIELD);
        double qMax = model.totalDemandAtYield(spec.creditRating(), MAX_YIELD);
        if (targetIssuanceSize >= maxCap || targetIssuanceSize >= qMax || targetIssuanceSize <= qMin) {
            return new MarketClearingResult(
                    spec.bondId(), MarketClearingResult.Status.UNDERSUBSCRIBED,
                    targetIssuanceSize, maxCap, fair.dirtyPricePer100(), fair.ytm(),
                    Double.NaN, Double.NaN, Double.NaN, Double.NaN, 0.0,
                    DemandModel.ElasticityRegime.INELASTIC, subscriptionRatio, Map.of(), curve);
        }

        RootFinder.RootResult res = RootFinder.solveBrent(
                y -> model.totalDemandAtYield(spec.creditRating(), y) - targetIssuanceSize,
                MIN_YIELD, MAX_YIELD, 1e-10, 100);

        double clearingYield = res.root();
        double[] analytics = new double[5];
        FastBondKernel.analyticsFromYield(pf.amountsPer100(), pf.exponents(), pf.count(), freq, clearingYield, analytics);
        double clearingDirty = analytics[0];
        double clearingModDur = analytics[2];
        double clearingClean = clearingDirty - fair.accruedInterestPer100();

        RootFinder.RootResult zRes = RootFinder.solveWithDerivative(
                (s, out) -> FastBondKernel.zSpreadAndDerivative(
                        pf.amountsPer100(), pf.rfDfs(), pf.timeYears(), pf.count(), clearingDirty, s, out),
                -0.25, 1.50, market.creditSpreadRate(spec.creditRating(), 5.0), 1e-10, 64);

        DemandModel.ElasticitySnapshot snap = model.evaluate(
                spec.creditRating(), clearingDirty, clearingYield, clearingModDur);

        return new MarketClearingResult(
                spec.bondId(),
                MarketClearingResult.Status.CLEARED,
                targetIssuanceSize,
                maxCap,
                fair.dirtyPricePer100(),
                fair.ytm(),
                clearingDirty,
                clearingClean,
                clearingYield,
                zRes.converged() ? zRes.root() * 1e4 : Double.NaN,
                snap.priceElasticity(),
                snap.regime(),
                subscriptionRatio,
                snap.cohortAllocations(),
                curve);
    }

    private static List<MarketClearingResult.DemandCurvePoint> buildDemandCurve(
            BondSpec spec, DemandModel model, BondPricer.PreparedFlows pf, int freq, double centerYield) {
        int points = 25;
        List<MarketClearingResult.DemandCurvePoint> curve = new ArrayList<>(points);
        double minY = Math.max(0.01, centerYield - 0.015);
        double maxY = centerYield + 0.015;
        double[] analytics = new double[5];

        for (int i = 0; i < points; i++) {
            double y = minY + (maxY - minY) * i / (points - 1);
            FastBondKernel.analyticsFromYield(pf.amountsPer100(), pf.exponents(), pf.count(), freq, y, analytics);
            DemandModel.ElasticitySnapshot snap = model.evaluate(spec.creditRating(), analytics[0], y, analytics[2]);
            curve.add(new MarketClearingResult.DemandCurvePoint(
                    analytics[0], y, snap.totalDemand(), snap.priceElasticity()));
        }
        return List.copyOf(curve);
    }
}
