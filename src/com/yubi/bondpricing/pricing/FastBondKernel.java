package com.yubi.bondpricing.pricing;

import com.yubi.bondpricing.conventions.MonetaryMath;

/**
 * Allocation-free primitive pricing kernel operating on contiguous double arrays.
 * Uses Neumaier compensated summation for numerical stability across long tenors.
 */
public final class FastBondKernel {
    private FastBondKernel() {}

    /**
     * Computes dirty price per 100 face using precomputed market discount factors.
     */
    public static double dirtyPriceFromDiscountFactors(double[] amountsPer100, double[] discountFactors, int count) {
        double sum = 0.0;
        double comp = 0.0;
        for (int i = 0; i < count; i++) {
            double term = amountsPer100[i] * discountFactors[i];
            double t = sum + term;
            if (Math.abs(sum) >= Math.abs(term)) {
                comp += (sum - t) + term;
            } else {
                comp += (term - t) + sum;
            }
            sum = t;
        }
        return sum + comp;
    }

    /**
     * Computes P(y) = sum_j CF_j * (1 + y/m)^(-w_j) with Neumaier summation.
     */
    public static double priceFromYield(double[] amountsPer100, double[] periodExponents, int count, int freq, double yield) {
        double base = 1.0 + yield / freq;
        if (base <= 1e-12) {
            return Double.POSITIVE_INFINITY;
        }
        double logBase = Math.log(base);
        double sum = 0.0;
        double comp = 0.0;
        for (int i = 0; i < count; i++) {
            double term = amountsPer100[i] * Math.exp(-periodExponents[i] * logBase);
            double t = sum + term;
            if (Math.abs(sum) >= Math.abs(term)) {
                comp += (sum - t) + term;
            } else {
                comp += (term - t) + sum;
            }
            sum = t;
        }
        return sum + comp;
    }

    /**
     * Evaluates P(y) and dP/dy in a single pass for Newton-Raphson root finding.
     */
    public static void priceAndDerivative(
            double[] amountsPer100,
            double[] periodExponents,
            int count,
            int freq,
            double yield,
            double[] out) {

        double base = 1.0 + yield / freq;
        if (base <= 1e-12) {
            out[0] = Double.POSITIVE_INFINITY;
            out[1] = Double.NEGATIVE_INFINITY;
            return;
        }
        double invBase = 1.0 / base;
        double invFreqBase = invBase / freq;
        double logBase = Math.log(base);

        double pSum = 0.0, pComp = 0.0;
        double dSum = 0.0, dComp = 0.0;

        for (int i = 0; i < count; i++) {
            double w = periodExponents[i];
            double pv = amountsPer100[i] * Math.exp(-w * logBase);
            double dp = -w * pv * invFreqBase;

            double pt = pSum + pv;
            pComp += (Math.abs(pSum) >= Math.abs(pv)) ? (pSum - pt) + pv : (pv - pt) + pSum;
            pSum = pt;

            double dt = dSum + dp;
            dComp += (Math.abs(dSum) >= Math.abs(dp)) ? (dSum - dt) + dp : (dp - dt) + dSum;
            dSum = dt;
        }
        out[0] = pSum + pComp;
        out[1] = dSum + dComp;
    }

    /**
     * Evaluates [P(y), MacaulayDuration, ModifiedDuration, Convexity, DV01] in one pass.
     */
    public static void analyticsFromYield(
            double[] amountsPer100,
            double[] periodExponents,
            int count,
            int freq,
            double yield,
            double[] out5) {

        double base = 1.0 + yield / freq;
        double invBase = 1.0 / base;
        double invFreq = 1.0 / freq;
        double logBase = Math.log(base);

        MonetaryMath.NeumaierAccumulator pAcc = new MonetaryMath.NeumaierAccumulator();
        MonetaryMath.NeumaierAccumulator d1Acc = new MonetaryMath.NeumaierAccumulator();
        MonetaryMath.NeumaierAccumulator d2Acc = new MonetaryMath.NeumaierAccumulator();

        for (int i = 0; i < count; i++) {
            double w = periodExponents[i];
            double pv = amountsPer100[i] * Math.exp(-w * logBase);
            pAcc.add(pv);
            d1Acc.add(w * pv);
            d2Acc.add(w * (w + 1.0) * pv);
        }

        double price = pAcc.result();
        double s1 = d1Acc.result();
        double s2 = d2Acc.result();

        if (price <= 1e-15) {
            out5[0] = price;
            out5[1] = 0.0;
            out5[2] = 0.0;
            out5[3] = 0.0;
            out5[4] = 0.0;
            return;
        }

        double dPdy = -s1 * invFreq * invBase;
        double d2Pdy2 = s2 * invFreq * invFreq * invBase * invBase;

        double modDur = -dPdy / price;
        double macDur = modDur * base;
        double convexity = d2Pdy2 / price;
        double dv01 = -dPdy * 1e-4;

        out5[0] = price;
        out5[1] = macDur;
        out5[2] = modDur;
        out5[3] = convexity;
        out5[4] = dv01;
    }

    /**
     * Evaluates Z-spread objective f(s) = sum_j CF_j * DF_rf(t_j) * exp(-s * t_j) - P_dirty
     * and derivative f'(s) = -sum_j t_j * CF_j * DF_rf(t_j) * exp(-s * t_j).
     */
    public static void zSpreadAndDerivative(
            double[] amountsPer100,
            double[] rfDfs,
            double[] timeYears,
            int count,
            double targetDirtyPrice,
            double spread,
            double[] out) {

        double pSum = 0.0, pComp = 0.0;
        double dSum = 0.0, dComp = 0.0;

        for (int i = 0; i < count; i++) {
            double t = timeYears[i];
            double pv = amountsPer100[i] * rfDfs[i] * Math.exp(-spread * t);
            double dp = -t * pv;

            double pt = pSum + pv;
            pComp += (Math.abs(pSum) >= Math.abs(pv)) ? (pSum - pt) + pv : (pv - pt) + pSum;
            pSum = pt;

            double dt = dSum + dp;
            dComp += (Math.abs(dSum) >= Math.abs(dp)) ? (dSum - dt) + dp : (dp - dt) + dSum;
            dSum = dt;
        }
        out[0] = (pSum + pComp) - targetDirtyPrice;
        out[1] = dSum + dComp;
    }
}
