package com.yubi.bondpricing.engine;

import com.yubi.bondpricing.curve.MarketSnapshot;
import com.yubi.bondpricing.domain.BondSpec;
import com.yubi.bondpricing.domain.CashFlow;
import com.yubi.bondpricing.pricing.BondPricer;
import com.yubi.bondpricing.pricing.PricingResult;
import com.yubi.bondpricing.schedule.ScheduleGenerator;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * Unoptimized textbook baseline pricer (single-threaded, BigDecimal.pow discounting,
 * java.time.LocalDate lookups, pure bisection root-finding) used solely as a reference
 * baseline for empirical speedup benchmarking.
 */
public final class NaiveBaselinePricer {
    private static final MathContext MC = MathContext.DECIMAL128;

    private NaiveBaselinePricer() {}

    public static PricingResult[] priceBatch(List<BondSpec> bonds, MarketSnapshot market) {
        PricingResult[] out = new PricingResult[bonds.size()];
        for (int i = 0; i < bonds.size(); i++) {
            out[i] = priceSingle(bonds.get(i), market);
        }
        return out;
    }

    public static PricingResult priceSingle(BondSpec spec, MarketSnapshot market) {
        int valDay = market.valuationEpochDay();
        LocalDate valLocal = LocalDate.ofEpochDay(valDay);
        List<CashFlow> schedule = ScheduleGenerator.generate(spec, valDay, market.riskFreeCurve());
        if (valDay >= spec.maturityEpochDay()) {
            return new PricingResult(spec.bondId(), valDay, 0, 0, 0, 0, 0,
                    0, 0, 0, 0, 0, 0, 0, 0, 0, new double[8], schedule.size(), 0, true);
        }

        double accrued = BondPricer.computeAccruedInterestPer100(spec, schedule, valDay);
        BigDecimal dirtyBd = BigDecimal.ZERO;
        BigDecimal face = spec.faceValue();
        int freq = spec.effectiveYieldFrequency();

        for (CashFlow cf : schedule) {
            if (cf.paymentDay() <= valDay && cf.accrualEndDay() <= valDay) {
                continue;
            }
            LocalDate payLocal = LocalDate.ofEpochDay(cf.paymentDay());
            double tYears = Math.max(0.0, ChronoUnit.DAYS.between(valLocal, payLocal) / 365.0);
            double df = market.compositeDiscountFactor(spec.creditRating(), tYears);
            BigDecimal amt100 = cf.totalAmount().multiply(BigDecimal.valueOf(100), MC).divide(face, MC);
            dirtyBd = dirtyBd.add(amt100.multiply(BigDecimal.valueOf(df), MC), MC);
        }
        double dirty = dirtyBd.doubleValue();
        double clean = dirty - accrued;

        // Pure bisection YTM solver using BigDecimal arithmetic
        double lo = -0.25;
        double hi = 1.50;
        int iters = 0;
        for (int iter = 1; iter <= 60; iter++) {
            iters = iter;
            double mid = 0.5 * (lo + hi);
            double pv = priceFromYieldBigDecimal(schedule, valDay, face, freq, mid);
            if (Math.abs(pv - dirty) < 1e-10) {
                lo = hi = mid;
                break;
            }
            if (pv > dirty) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        double ytm = 0.5 * (lo + hi);
        double mvScale = face.doubleValue() / 100.0;
        return new PricingResult(
                spec.bondId(), valDay, dirty, clean, accrued,
                dirty * mvScale, clean * mvScale,
                ytm, ytm, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                new double[8], schedule.size(), iters, true);
    }

    private static double priceFromYieldBigDecimal(
            List<CashFlow> schedule, int valDay, BigDecimal face, int freq, double y) {
        BigDecimal sum = BigDecimal.ZERO;
        double runningW = 0.0;
        int count = 0;
        double base = 1.0 + y / freq;
        for (CashFlow cf : schedule) {
            if (cf.paymentDay() <= valDay && cf.accrualEndDay() <= valDay) {
                continue;
            }
            double w = (count == 0)
                    ? Math.max(1e-6, (cf.accrualEndDay() - Math.max(valDay, cf.accrualStartDay())) / 365.0) * freq
                    : runningW + 1.0;
            runningW = w;
            count++;
            BigDecimal amt100 = cf.totalAmount().multiply(BigDecimal.valueOf(100), MC).divide(face, MC);
            BigDecimal disc = BigDecimal.valueOf(Math.pow(base, -w));
            sum = sum.add(amt100.multiply(disc, MC), MC);
        }
        return sum.setScale(10, RoundingMode.HALF_EVEN).doubleValue();
    }
}
