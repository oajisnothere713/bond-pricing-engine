package com.yubi.bondpricing.pricing;

import com.yubi.bondpricing.conventions.MonetaryMath;
import com.yubi.bondpricing.curve.MarketSnapshot;
import com.yubi.bondpricing.curve.YieldCurve;
import com.yubi.bondpricing.domain.BondSpec;
import com.yubi.bondpricing.domain.BondType;
import com.yubi.bondpricing.domain.CashFlow;
import com.yubi.bondpricing.domain.OptionScheduleEntry;
import com.yubi.bondpricing.schedule.ScheduleGenerator;

import java.math.BigDecimal;
import java.util.List;

/**
 * Institutional bond pricer computing clean/dirty/accrued prices, YTM, YTW,
 * Z-spread, G-spread, Macaulay/Modified/Effective Duration, Convexity, DV01,
 * and 8-point Key Rate Durations.
 */
public final class BondPricer {
    private static final double YTM_LOWER = -0.50;
    private static final double YTM_UPPER = 5.00;
    private static final double SOLVER_TOL = 1e-11;
    private static final int MAX_SOLVER_ITER = 64;

    private BondPricer() {}

    public record PreparedFlows(
            int count,
            double[] amountsPer100,
            double[] exponents,
            double[] timeYears,
            double[] rfDfs,
            double[] compDfs
    ) {}

    public static PreparedFlows prepareFlows(
            BondSpec spec, List<CashFlow> schedule, int valDay, MarketSnapshot marketOrNull) {

        int freq = spec.effectiveYieldFrequency();
        BigDecimal face = spec.faceValue();
        boolean inExDiv = isInExDividendWindow(spec, schedule, valDay);

        int maxFlows = schedule.size();
        double[] amounts = new double[maxFlows];
        double[] exponents = new double[maxFlows];
        double[] timeYears = new double[maxFlows];
        double[] rfDfs = new double[maxFlows];
        double[] compDfs = new double[maxFlows];

        int count = 0;
        double runningW = 0.0;

        for (int i = 0; i < maxFlows; i++) {
            CashFlow cf = schedule.get(i);
            if (cf.paymentDay() <= valDay && cf.accrualEndDay() <= valDay) {
                continue;
            }
            boolean excludeCoupon = inExDiv && valDay >= cf.accrualStartDay() && valDay < cf.accrualEndDay();
            BigDecimal cfAmt = excludeCoupon ? cf.principalAmount() : cf.totalAmount();
            double amt100 = MonetaryMath.toPer100(cfAmt, face);

            double w;
            if (spec.bondType() == BondType.ZERO_COUPON || count == 0) {
                int effStart = Math.max(valDay, cf.accrualStartDay());
                w = spec.dayCount().yearFraction(
                        effStart, cf.accrualEndDay(), cf.refStartDay(), cf.refEndDay(), freq) * freq;
            } else {
                double diff = Math.abs(cf.accrualFactor() - (1.0 / freq));
                w = runningW + (diff < 1e-6 ? 1.0 : cf.accrualFactor() * freq);
            }
            runningW = w;

            if (amt100 == 0.0 && i < maxFlows - 1) {
                continue;
            }

            double tPay = Math.max(0.0, (cf.paymentDay() - valDay) / 365.0);
            amounts[count] = amt100;
            exponents[count] = w;
            timeYears[count] = tPay;
            if (marketOrNull != null) {
                rfDfs[count] = marketOrNull.riskFreeCurve().discountFactor(tPay);
                compDfs[count] = marketOrNull.compositeDiscountFactor(spec.creditRating(), tPay);
            }
            count++;
        }
        return new PreparedFlows(count, amounts, exponents, timeYears, rfDfs, compDfs);
    }

    public static PricingResult price(BondSpec spec, MarketSnapshot market) {
        return price(spec, market, true);
    }

    public static PricingResult price(BondSpec spec, MarketSnapshot market, boolean computeRiskMeasures) {
        int valDay = market.valuationEpochDay();
        List<CashFlow> schedule = ScheduleGenerator.generate(spec, valDay, market.riskFreeCurve());
        return priceWithSchedule(spec, schedule, market, computeRiskMeasures);
    }

    public static PricingResult priceWithSchedule(
            BondSpec spec, List<CashFlow> schedule, MarketSnapshot market, boolean computeRiskMeasures) {

        int valDay = market.valuationEpochDay();
        int freq = spec.effectiveYieldFrequency();
        BigDecimal face = spec.faceValue();

        if (valDay >= spec.maturityEpochDay()) {
            return emptyResult(spec.bondId(), valDay, schedule.size());
        }

        double accruedPer100 = computeAccruedInterestPer100(spec, schedule, valDay);
        PreparedFlows pf = prepareFlows(spec, schedule, valDay, market);
        int flowCount = pf.count();
        if (flowCount == 0) {
            return emptyResult(spec.bondId(), valDay, schedule.size());
        }

        double dirtyPer100 = FastBondKernel.dirtyPriceFromDiscountFactors(pf.amountsPer100(), pf.compDfs(), flowCount);
        double cleanPer100 = dirtyPer100 - accruedPer100;

        double matYears = Math.max(1e-4, (spec.maturityEpochDay() - valDay) / 365.0);
        double rfAtMat = market.riskFreeCurve().zeroRate(matYears);
        double guessYtm = Math.max(-0.20, Math.min(0.60,
                rfAtMat + market.creditSpreadRate(spec.creditRating(), matYears) + market.liquiditySpreadBps() * 1e-4));

        RootFinder.RootResult ytmRes = RootFinder.solveWithDerivative(
                (y, out) -> {
                    FastBondKernel.priceAndDerivative(pf.amountsPer100(), pf.exponents(), flowCount, freq, y, out);
                    out[0] -= dirtyPer100;
                },
                YTM_LOWER, YTM_UPPER, guessYtm, SOLVER_TOL, MAX_SOLVER_ITER);

        double ytm = ytmRes.converged() ? ytmRes.root() : guessYtm;

        double[] analytics = new double[5];
        FastBondKernel.analyticsFromYield(pf.amountsPer100(), pf.exponents(), flowCount, freq, ytm, analytics);

        RootFinder.RootResult zRes = RootFinder.solveWithDerivative(
                (s, out) -> FastBondKernel.zSpreadAndDerivative(
                        pf.amountsPer100(), pf.rfDfs(), pf.timeYears(), flowCount, dirtyPer100, s, out),
                -0.25, 1.50,
                market.creditSpreadRate(spec.creditRating(), matYears),
                SOLVER_TOL, MAX_SOLVER_ITER);
        double zSpreadBps = zRes.converged() ? zRes.root() * 1e4 : 0.0;

        double gSpreadBps = (ytm - rfAtMat) * 1e4;
        double ytw = computeYieldToWorst(spec, schedule, valDay, dirtyPer100, ytm);

        double effDuration = analytics[2];
        double[] krds = new double[PricingResult.KRD_TENORS.length];
        if (computeRiskMeasures) {
            effDuration = computeEffectiveDuration(spec, schedule, market, dirtyPer100);
            krds = computeKeyRateDurations(spec, schedule, market, dirtyPer100);
        }

        double scaleToMv = face.doubleValue() / 100.0;
        return new PricingResult(
                spec.bondId(),
                valDay,
                dirtyPer100,
                cleanPer100,
                accruedPer100,
                dirtyPer100 * scaleToMv,
                cleanPer100 * scaleToMv,
                ytm,
                ytw,
                zSpreadBps,
                gSpreadBps,
                analytics[1],
                analytics[2],
                effDuration,
                analytics[3],
                analytics[4],
                krds,
                schedule.size(),
                ytmRes.iterations(),
                ytmRes.converged() && zRes.converged());
    }

    public static double priceFromYield(BondSpec spec, int valDay, YieldCurve rfCurve, double yield) {
        List<CashFlow> schedule = ScheduleGenerator.generate(spec, valDay, rfCurve);
        PreparedFlows pf = prepareFlows(spec, schedule, valDay, null);
        return FastBondKernel.priceFromYield(
                pf.amountsPer100(), pf.exponents(), pf.count(), spec.effectiveYieldFrequency(), yield);
    }

    public static double computeAccruedInterestPer100(BondSpec spec, List<CashFlow> schedule, int valDay) {
        if (spec.bondType() == BondType.ZERO_COUPON || valDay <= spec.issueEpochDay() || valDay >= spec.maturityEpochDay()) {
            return 0.0;
        }
        int freq = spec.effectiveYieldFrequency();
        for (CashFlow cf : schedule) {
            if (valDay >= cf.accrualStartDay() && valDay < cf.accrualEndDay()) {
                if (cf.accrualFactor() <= 0.0 || cf.couponAmount().compareTo(BigDecimal.ZERO) == 0) {
                    return 0.0;
                }
                double fullCoupon100 = MonetaryMath.toPer100(cf.couponAmount(), spec.faceValue());
                if (isInExDividendWindow(spec, cf, valDay)) {
                    double remFrac = spec.dayCount().yearFraction(
                            valDay, cf.accrualEndDay(), cf.refStartDay(), cf.refEndDay(), freq);
                    return -fullCoupon100 * (remFrac / cf.accrualFactor());
                } else {
                    double accFrac = spec.dayCount().yearFraction(
                            cf.accrualStartDay(), valDay, cf.refStartDay(), cf.refEndDay(), freq);
                    return fullCoupon100 * (accFrac / cf.accrualFactor());
                }
            }
        }
        return 0.0;
    }

    private static boolean isInExDividendWindow(BondSpec spec, List<CashFlow> schedule, int valDay) {
        if (spec.exDividendDays() <= 0) {
            return false;
        }
        for (CashFlow cf : schedule) {
            if (valDay >= cf.accrualStartDay() && valDay < cf.accrualEndDay()) {
                return isInExDividendWindow(spec, cf, valDay);
            }
        }
        return false;
    }

    private static boolean isInExDividendWindow(BondSpec spec, CashFlow cf, int valDay) {
        if (spec.exDividendDays() <= 0) {
            return false;
        }
        int exDivStart = spec.calendar().addBusinessDays(cf.paymentDay(), -spec.exDividendDays());
        return valDay >= exDivStart && valDay < cf.accrualEndDay();
    }

    private static double computeYieldToWorst(
            BondSpec spec, List<CashFlow> schedule, int valDay, double dirtyPer100, double ytm) {
        if (spec.optionSchedule().isEmpty()) {
            return ytm;
        }
        double worst = ytm;
        int freq = spec.effectiveYieldFrequency();
        BigDecimal face = spec.faceValue();

        for (OptionScheduleEntry opt : spec.optionSchedule()) {
            if (opt.exerciseEpochDay() <= valDay || opt.exerciseEpochDay() >= spec.maturityEpochDay()) {
                continue;
            }
            double[] exAmounts = new double[schedule.size() + 1];
            double[] exExponents = new double[schedule.size() + 1];
            int count = 0;
            double runningW = 0.0;

            for (CashFlow cf : schedule) {
                if (cf.paymentDay() <= valDay) {
                    continue;
                }
                if (cf.accrualEndDay() <= opt.exerciseEpochDay()) {
                    double amt = MonetaryMath.toPer100(cf.couponAmount(), face);
                    if (cf.accrualEndDay() == opt.exerciseEpochDay()) {
                        amt += opt.strikePricePer100();
                    }
                    double w = (count == 0)
                            ? spec.dayCount().yearFraction(
                                    Math.max(valDay, cf.accrualStartDay()), cf.accrualEndDay(),
                                    cf.refStartDay(), cf.refEndDay(), freq) * freq
                            : runningW + (Math.abs(cf.accrualFactor() - 1.0 / freq) < 1e-6 ? 1.0 : cf.accrualFactor() * freq);
                    runningW = w;
                    exAmounts[count] = amt;
                    exExponents[count] = w;
                    count++;
                    if (cf.accrualEndDay() == opt.exerciseEpochDay()) {
                        break;
                    }
                } else {
                    double frac = spec.dayCount().yearFraction(
                            cf.accrualStartDay(), opt.exerciseEpochDay(), cf.refStartDay(), cf.refEndDay(), freq);
                    double couponAtCall = cf.accrualFactor() > 0.0
                            ? MonetaryMath.toPer100(cf.couponAmount(), face) * (frac / cf.accrualFactor())
                            : 0.0;
                    double w = count == 0
                            ? spec.dayCount().yearFraction(
                                    Math.max(valDay, cf.accrualStartDay()), opt.exerciseEpochDay(),
                                    cf.refStartDay(), cf.refEndDay(), freq) * freq
                            : runningW + spec.dayCount().yearFraction(
                                    cf.accrualStartDay(), opt.exerciseEpochDay(),
                                    cf.refStartDay(), cf.refEndDay(), freq) * freq;
                    exAmounts[count] = couponAtCall + opt.strikePricePer100();
                    exExponents[count] = w;
                    count++;
                    break;
                }
            }
            if (count > 0) {
                final int n = count;
                RootFinder.RootResult res = RootFinder.solveWithDerivative(
                        (y, out) -> {
                            FastBondKernel.priceAndDerivative(exAmounts, exExponents, n, freq, y, out);
                            out[0] -= dirtyPer100;
                        },
                        YTM_LOWER, YTM_UPPER, ytm, 1e-9, MAX_SOLVER_ITER);
                if (res.converged()) {
                    worst = opt.isCall() ? Math.min(worst, res.root()) : Math.max(worst, res.root());
                }
            }
        }
        return worst;
    }

    private static double computeEffectiveDuration(
            BondSpec spec, List<CashFlow> baseSchedule, MarketSnapshot market, double baseDirty) {
        if (baseDirty <= 1e-12) {
            return 0.0;
        }
        double bumpBps = 1.0;
        double dy = bumpBps * 1e-4;
        MarketSnapshot up = market.withBumpedRiskFree(market.riskFreeCurve().bumpParallel(bumpBps));
        MarketSnapshot dn = market.withBumpedRiskFree(market.riskFreeCurve().bumpParallel(-bumpBps));

        double pUp = quickDirtyPrice(spec, spec.bondType() == BondType.FLOATING_RATE
                ? ScheduleGenerator.generate(spec, up.valuationEpochDay(), up.riskFreeCurve())
                : baseSchedule, up);
        double pDn = quickDirtyPrice(spec, spec.bondType() == BondType.FLOATING_RATE
                ? ScheduleGenerator.generate(spec, dn.valuationEpochDay(), dn.riskFreeCurve())
                : baseSchedule, dn);
        return (pDn - pUp) / (2.0 * baseDirty * dy);
    }

    private static double[] computeKeyRateDurations(
            BondSpec spec, List<CashFlow> baseSchedule, MarketSnapshot market, double baseDirty) {
        double[] tenors = PricingResult.KRD_TENORS;
        double[] krds = new double[tenors.length];
        if (baseDirty <= 1e-12) {
            return krds;
        }
        double bumpBps = 1.0;
        double dy = bumpBps * 1e-4;
        for (int k = 0; k < tenors.length; k++) {
            MarketSnapshot up = market.withBumpedRiskFree(market.riskFreeCurve().bumpKeyRate(tenors, k, bumpBps));
            MarketSnapshot dn = market.withBumpedRiskFree(market.riskFreeCurve().bumpKeyRate(tenors, k, -bumpBps));
            double pUp = quickDirtyPrice(spec, baseSchedule, up);
            double pDn = quickDirtyPrice(spec, baseSchedule, dn);
            krds[k] = (pDn - pUp) / (2.0 * baseDirty * dy);
        }
        return krds;
    }

    private static double quickDirtyPrice(BondSpec spec, List<CashFlow> schedule, MarketSnapshot market) {
        int valDay = market.valuationEpochDay();
        boolean inExDiv = isInExDividendWindow(spec, schedule, valDay);
        BigDecimal face = spec.faceValue();
        MonetaryMath.NeumaierAccumulator acc = new MonetaryMath.NeumaierAccumulator();

        for (CashFlow cf : schedule) {
            if (cf.paymentDay() <= valDay && cf.accrualEndDay() <= valDay) {
                continue;
            }
            boolean excludeCoupon = inExDiv && valDay >= cf.accrualStartDay() && valDay < cf.accrualEndDay();
            BigDecimal amt = excludeCoupon ? cf.principalAmount() : cf.totalAmount();
            double tPay = Math.max(0.0, (cf.paymentDay() - valDay) / 365.0);
            acc.add(MonetaryMath.toPer100(amt, face) * market.compositeDiscountFactor(spec.creditRating(), tPay));
        }
        return acc.result();
    }

    private static PricingResult emptyResult(String bondId, int valDay, int scheduleSize) {
        return new PricingResult(
                bondId, valDay, 0.0, 0.0, 0.0, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                new double[PricingResult.KRD_TENORS.length], scheduleSize, 0, true);
    }
}
