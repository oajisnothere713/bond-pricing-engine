package com.yubi.bondpricing.schedule;

import com.yubi.bondpricing.calendar.SerialDate;
import com.yubi.bondpricing.conventions.MonetaryMath;
import com.yubi.bondpricing.curve.YieldCurve;
import com.yubi.bondpricing.domain.AmortizationStep;
import com.yubi.bondpricing.domain.BondSpec;
import com.yubi.bondpricing.domain.BondType;
import com.yubi.bondpricing.domain.CashFlow;
import com.yubi.bondpricing.domain.CouponStep;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Deterministic cash-flow schedule generator supporting backward/forward stubs,
 * EOM rules, holiday adjustments, step-up coupons, amortizing principal conservation,
 * and forward-projected floating-rate notes.
 */
public final class ScheduleGenerator {
    private ScheduleGenerator() {}

    public static List<CashFlow> generate(BondSpec spec, int valuationEpochDay, YieldCurve riskFreeCurve) {
        if (spec.bondType() == BondType.ZERO_COUPON) {
            int payDay = spec.calendar().adjust(spec.maturityEpochDay(), spec.businessDayConvention());
            int freq = spec.effectiveYieldFrequency();
            int refEnd = spec.maturityEpochDay();
            int refStart = SerialDate.addMonths(refEnd, -(12 / freq), spec.preserveEom());
            double factor = spec.dayCount().yearFraction(
                    spec.issueEpochDay(), spec.maturityEpochDay(),
                    refStart, refEnd, freq);
            BigDecimal face = MonetaryMath.scaleInternal(spec.faceValue());
            return List.of(new CashFlow(
                    spec.issueEpochDay(), spec.maturityEpochDay(),
                    refStart, refEnd,
                    payDay, BigDecimal.ZERO.setScale(MonetaryMath.INTERNAL_SCALE), face,
                    BigDecimal.ZERO.setScale(MonetaryMath.INTERNAL_SCALE), factor));
        }

        List<PeriodBoundary> periods = buildPeriods(spec);
        int n = periods.size();

        BigDecimal face = MonetaryMath.scaleInternal(spec.faceValue());
        BigDecimal[] principals = resolvePrincipals(spec, periods, face);
        BigDecimal remaining = face;

        List<CashFlow> flows = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            PeriodBoundary p = periods.get(i);
            double accrualFactor = spec.dayCount().yearFraction(
                    p.accrualStart, p.accrualEnd, p.refStart, p.refEnd, spec.frequency());
            double annualRate = resolveCouponRate(spec, p, valuationEpochDay, riskFreeCurve);
            BigDecimal coupon = MonetaryMath.couponAmount(remaining, annualRate, accrualFactor);
            BigDecimal principal = principals[i];
            remaining = MonetaryMath.scaleInternal(remaining.subtract(principal));
            int payDay = spec.calendar().adjust(p.accrualEnd, spec.businessDayConvention());
            flows.add(new CashFlow(
                    p.accrualStart, p.accrualEnd, p.refStart, p.refEnd,
                    payDay, coupon, principal, remaining, accrualFactor));
        }
        return List.copyOf(flows);
    }

    private record PeriodBoundary(int accrualStart, int accrualEnd, int refStart, int refEnd) {}

    private static List<PeriodBoundary> buildPeriods(BondSpec spec) {
        int issue = spec.issueEpochDay();
        int maturity = spec.maturityEpochDay();
        int months = 12 / spec.frequency();
        boolean eom = spec.preserveEom() && SerialDate.isEndOfMonth(
                spec.stubType().isBackward() ? maturity : issue);

        List<Integer> unadjDates = new ArrayList<>();
        if (spec.stubType().isBackward()) {
            unadjDates.add(maturity);
            int k = 1;
            while (true) {
                int prev = SerialDate.addMonths(maturity, -k * months, eom);
                if (prev <= issue) {
                    break;
                }
                unadjDates.add(prev);
                k++;
            }
            unadjDates.add(issue);
            // Reverse into chronological order
            List<Integer> rev = new ArrayList<>(unadjDates.size());
            for (int i = unadjDates.size() - 1; i >= 0; i--) {
                rev.add(unadjDates.get(i));
            }
            unadjDates = rev;

            if (spec.stubType().isLong() && unadjDates.size() >= 3) {
                int first = unadjDates.get(0);
                int second = unadjDates.get(1);
                int expectedPrev = SerialDate.addMonths(second, -months, eom);
                if (first > expectedPrev) {
                    unadjDates.remove(1);
                }
            }
        } else {
            unadjDates.add(issue);
            int k = 1;
            while (true) {
                int next = SerialDate.addMonths(issue, k * months, eom);
                if (next >= maturity) {
                    break;
                }
                unadjDates.add(next);
                k++;
            }
            unadjDates.add(maturity);

            if (spec.stubType().isLong() && unadjDates.size() >= 3) {
                int lastIdx = unadjDates.size() - 1;
                int prev = unadjDates.get(lastIdx - 1);
                int expectedNext = SerialDate.addMonths(prev, months, eom);
                if (unadjDates.get(lastIdx) < expectedNext) {
                    unadjDates.remove(lastIdx - 1);
                }
            }
        }

        int m = unadjDates.size() - 1;
        List<PeriodBoundary> periods = new ArrayList<>(m);
        for (int i = 0; i < m; i++) {
            int s = unadjDates.get(i);
            int e = unadjDates.get(i + 1);
            int refStart = s;
            int refEnd = e;
            boolean isFirst = (i == 0);
            boolean isLast = (i == m - 1);
            if (isFirst && spec.stubType().isBackward()) {
                refEnd = e;
                refStart = SerialDate.addMonths(e, -months, eom);
            } else if (isLast && !spec.stubType().isBackward()) {
                refStart = s;
                refEnd = SerialDate.addMonths(s, months, eom);
            }
            periods.add(new PeriodBoundary(s, e, refStart, refEnd));
        }
        return periods;
    }

    private static BigDecimal[] resolvePrincipals(BondSpec spec, List<PeriodBoundary> periods, BigDecimal face) {
        int n = periods.size();
        BigDecimal[] principals = new BigDecimal[n];
        BigDecimal zero = BigDecimal.ZERO.setScale(MonetaryMath.INTERNAL_SCALE);
        for (int i = 0; i < n; i++) {
            principals[i] = zero;
        }

        if (spec.bondType() != BondType.AMORTIZING) {
            principals[n - 1] = face;
            return principals;
        }

        List<AmortizationStep> amort = spec.amortizationSchedule();
        BigDecimal allocated = zero;
        for (int a = 0; a < amort.size(); a++) {
            AmortizationStep step = amort.get(a);
            int targetIdx = n - 1;
            for (int i = 0; i < n; i++) {
                if (periods.get(i).accrualEnd >= step.paymentEpochDay()) {
                    targetIdx = i;
                    break;
                }
            }
            BigDecimal amt;
            if (a == amort.size() - 1) {
                // Exact principal conservation: final payment absorbs rounding dust
                amt = MonetaryMath.scaleInternal(face.subtract(allocated));
            } else {
                amt = MonetaryMath.scaleInternal(face.multiply(MonetaryMath.bd(step.principalFraction()), MonetaryMath.MC));
                allocated = allocated.add(amt);
            }
            principals[targetIdx] = MonetaryMath.scaleInternal(principals[targetIdx].add(amt));
        }

        // Verify exact principal sum invariant
        BigDecimal total = zero;
        for (BigDecimal p : principals) {
            total = total.add(p);
        }
        BigDecimal diff = face.subtract(total);
        if (diff.compareTo(BigDecimal.ZERO) != 0) {
            principals[n - 1] = MonetaryMath.scaleInternal(principals[n - 1].add(diff));
        }
        return principals;
    }

    private static double resolveCouponRate(
            BondSpec spec, PeriodBoundary p, int valuationEpochDay, YieldCurve riskFreeCurve) {
        if (spec.bondType() == BondType.STEP_UP) {
            double active = spec.couponRate();
            for (CouponStep step : spec.stepSchedule()) {
                if (p.accrualStart >= step.effectiveEpochDay()) {
                    active = step.annualRate();
                } else {
                    break;
                }
            }
            return active;
        }
        if (spec.bondType() == BondType.FLOATING_RATE) {
            double benchmarkRate;
            if (riskFreeCurve == null || p.accrualEnd <= valuationEpochDay) {
                benchmarkRate = spec.couponRate();
            } else {
                double t1 = Math.max(0.0, (p.accrualStart - valuationEpochDay) / 365.0);
                double t2 = Math.max(t1 + 1e-6, (p.accrualEnd - valuationEpochDay) / 365.0);
                double contFwd = riskFreeCurve.forwardRate(t1, t2);
                double periodYears = Math.max(1e-6, t2 - t1);
                benchmarkRate = (Math.exp(contFwd * periodYears) - 1.0) / periodYears;
            }
            double total = benchmarkRate + spec.floatingSpread();
            return Math.max(spec.floatingFloor(), Math.min(spec.floatingCap(), total));
        }
        return spec.couponRate();
    }
}
