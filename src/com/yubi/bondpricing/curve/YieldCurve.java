package com.yubi.bondpricing.curve;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable, arbitrage-validated continuous zero/discount yield curve.
 * Enforces positive discount factors and non-pathological instantaneous forward rates.
 */
public final class YieldCurve {
    private static final double MIN_FORWARD_RATE = -0.05;
    private static final double EPS = 1e-12;

    private final String name;
    private final double[] tenors;
    private final double[] zeroRates;
    private final double[] logDfs;
    private final InterpolationMethod method;
    private final double[] cubicSlopes;

    private YieldCurve(String name, double[] tenors, double[] zeroRates, InterpolationMethod method) {
        this.name = Objects.requireNonNull(name, "name");
        this.tenors = tenors.clone();
        this.zeroRates = zeroRates.clone();
        this.method = Objects.requireNonNull(method, "method");
        this.logDfs = new double[tenors.length];
        for (int i = 0; i < tenors.length; i++) {
            this.logDfs[i] = -zeroRates[i] * tenors[i];
        }
        this.cubicSlopes = (method == InterpolationMethod.MONOTONE_CUBIC_ZERO && tenors.length >= 2)
                ? computeFritschCarlsonSlopes(this.tenors, this.zeroRates)
                : new double[0];
        validateArbitrageFree();
    }

    public static YieldCurve fromZeroRates(String name, double[] tenors, double[] zeroRates, InterpolationMethod method) {
        if (tenors == null || zeroRates == null || tenors.length == 0 || tenors.length != zeroRates.length) {
            throw new IllegalArgumentException("Tenors and zeroRates must be non-empty and equal length");
        }
        for (int i = 0; i < tenors.length; i++) {
            if (!Double.isFinite(tenors[i]) || tenors[i] <= 0.0) {
                throw new IllegalArgumentException("Tenors must be finite and strictly positive: " + tenors[i]);
            }
            if (!Double.isFinite(zeroRates[i])) {
                throw new IllegalArgumentException("Zero rate must be finite at index " + i);
            }
            if (i > 0 && tenors[i] <= tenors[i - 1]) {
                throw new IllegalArgumentException("Tenors must be strictly increasing");
            }
        }
        return new YieldCurve(name, tenors, zeroRates, method);
    }

    public static YieldCurve fromDiscountFactors(
            String name, double[] tenors, double[] discountFactors, InterpolationMethod method) {
        if (tenors == null || discountFactors == null || tenors.length == 0 || tenors.length != discountFactors.length) {
            throw new IllegalArgumentException("Tenors and discountFactors must be non-empty and equal length");
        }
        double[] zeros = new double[tenors.length];
        for (int i = 0; i < tenors.length; i++) {
            if (!Double.isFinite(discountFactors[i]) || discountFactors[i] <= 0.0) {
                throw new IllegalArgumentException("Discount factor must be finite and strictly positive");
            }
            zeros[i] = -Math.log(discountFactors[i]) / tenors[i];
        }
        return fromZeroRates(name, tenors, zeros, method);
    }

    public static YieldCurve flat(String name, double continuousRate) {
        return fromZeroRates(name, new double[]{1.0, 10.0, 30.0},
                new double[]{continuousRate, continuousRate, continuousRate}, InterpolationMethod.LOG_LINEAR_DF);
    }

    private void validateArbitrageFree() {
        for (int i = 0; i < tenors.length; i++) {
            double df = discountFactor(tenors[i]);
            double maxDf = Math.exp(-MIN_FORWARD_RATE * tenors[i]) * 1.001;
            if (!Double.isFinite(df) || df <= 0.0 || df > maxDf) {
                throw new IllegalArgumentException("Arbitrage check failed: invalid DF=" + df + " at t=" + tenors[i]);
            }
        }
        for (int i = 1; i < tenors.length; i++) {
            double fwd = forwardRate(tenors[i - 1], tenors[i]);
            if (!Double.isFinite(fwd) || fwd < MIN_FORWARD_RATE) {
                throw new IllegalArgumentException(
                        "Arbitrage check failed: forward rate " + fwd + " below floor " + MIN_FORWARD_RATE
                                + " on [" + tenors[i - 1] + ", " + tenors[i] + "]");
            }
        }
    }

    public String name() { return name; }
    public double[] tenors() { return tenors.clone(); }
    public double[] zeroRates() { return zeroRates.clone(); }
    public InterpolationMethod method() { return method; }

    public double discountFactor(double t) {
        if (t <= 0.0) {
            return 1.0;
        }
        if (method == InterpolationMethod.LOG_LINEAR_DF) {
            return Math.exp(interpolateLogDf(t));
        }
        return Math.exp(-zeroRate(t) * t);
    }

    public double zeroRate(double t) {
        if (t <= 0.0) {
            return zeroRates[0];
        }
        if (method == InterpolationMethod.LOG_LINEAR_DF) {
            return -interpolateLogDf(t) / t;
        }
        if (t <= tenors[0]) {
            return zeroRates[0];
        }
        int last = tenors.length - 1;
        if (t >= tenors[last]) {
            return zeroRates[last];
        }
        int idx = locateInterval(t);
        if (method == InterpolationMethod.LINEAR_ZERO) {
            double w = (t - tenors[idx]) / (tenors[idx + 1] - tenors[idx]);
            return zeroRates[idx] + w * (zeroRates[idx + 1] - zeroRates[idx]);
        }
        // Monotone Hermite cubic interpolation
        double h = tenors[idx + 1] - tenors[idx];
        double s = (t - tenors[idx]) / h;
        double s2 = s * s;
        double s3 = s2 * s;
        double h00 = 2.0 * s3 - 3.0 * s2 + 1.0;
        double h10 = s3 - 2.0 * s2 + s;
        double h01 = -2.0 * s3 + 3.0 * s2;
        double h11 = s3 - s2;
        return h00 * zeroRates[idx] + h10 * h * cubicSlopes[idx]
                + h01 * zeroRates[idx + 1] + h11 * h * cubicSlopes[idx + 1];
    }

    public double forwardRate(double t1, double t2) {
        if (t2 <= t1 + EPS) {
            return zeroRate(Math.max(t1, 1e-4));
        }
        double df1 = discountFactor(t1);
        double df2 = discountFactor(t2);
        return Math.log(df1 / df2) / (t2 - t1);
    }

    public YieldCurve bumpParallel(double bps) {
        double shift = bps * 1e-4;
        double[] bumped = new double[zeroRates.length];
        for (int i = 0; i < zeroRates.length; i++) {
            bumped[i] = zeroRates[i] + shift;
        }
        return new YieldCurve(name + "_bump_" + bps, tenors, bumped, method);
    }

    /**
     * Applies a triangular tent-function key-rate bump centered at keyTenors[keyIndex].
     */
    public YieldCurve bumpKeyRate(double[] keyTenors, int keyIndex, double bps) {
        double shift = bps * 1e-4;
        double center = keyTenors[keyIndex];
        double left = keyIndex > 0 ? keyTenors[keyIndex - 1] : Double.NEGATIVE_INFINITY;
        double right = keyIndex < keyTenors.length - 1 ? keyTenors[keyIndex + 1] : Double.POSITIVE_INFINITY;

        double[] bumped = new double[zeroRates.length];
        for (int i = 0; i < tenors.length; i++) {
            double t = tenors[i];
            double weight;
            if (t <= center) {
                weight = Double.isInfinite(left) ? 1.0 : Math.max(0.0, (t - left) / (center - left));
            } else {
                weight = Double.isInfinite(right) ? 1.0 : Math.max(0.0, (right - t) / (right - center));
            }
            bumped[i] = zeroRates[i] + shift * weight;
        }
        return new YieldCurve(name + "_krd_" + center, tenors, bumped, method);
    }

    private double interpolateLogDf(double t) {
        if (t <= tenors[0]) {
            return logDfs[0] * (t / tenors[0]);
        }
        int last = tenors.length - 1;
        if (t >= tenors[last]) {
            if (tenors.length == 1) {
                return -zeroRates[0] * t;
            }
            double tailSlope = (logDfs[last] - logDfs[last - 1]) / (tenors[last] - tenors[last - 1]);
            return logDfs[last] + tailSlope * (t - tenors[last]);
        }
        int idx = locateInterval(t);
        double w = (t - tenors[idx]) / (tenors[idx + 1] - tenors[idx]);
        return logDfs[idx] + w * (logDfs[idx + 1] - logDfs[idx]);
    }

    private int locateInterval(double t) {
        int pos = Arrays.binarySearch(tenors, t);
        if (pos >= 0) {
            return Math.min(pos, tenors.length - 2);
        }
        int ins = -pos - 1;
        return Math.max(0, Math.min(ins - 1, tenors.length - 2));
    }

    /**
     * Fritsch-Carlson monotone piecewise cubic Hermite slopes.
     */
    private static double[] computeFritschCarlsonSlopes(double[] x, double[] y) {
        int n = x.length;
        double[] d = new double[n];
        double[] secants = new double[n - 1];
        for (int i = 0; i < n - 1; i++) {
            secants[i] = (y[i + 1] - y[i]) / (x[i + 1] - x[i]);
        }
        d[0] = secants[0];
        d[n - 1] = secants[n - 2];
        for (int i = 1; i < n - 1; i++) {
            if (secants[i - 1] * secants[i] <= 0.0) {
                d[i] = 0.0;
            } else {
                double h0 = x[i] - x[i - 1];
                double h1 = x[i + 1] - x[i];
                double w1 = 2.0 * h1 + h0;
                double w2 = h1 + 2.0 * h0;
                d[i] = (w1 + w2) / (w1 / secants[i - 1] + w2 / secants[i]);
            }
        }
        for (int i = 0; i < n - 1; i++) {
            if (Math.abs(secants[i]) < EPS) {
                d[i] = 0.0;
                d[i + 1] = 0.0;
            } else {
                double a = d[i] / secants[i];
                double b = d[i + 1] / secants[i];
                double r2 = a * a + b * b;
                if (r2 > 9.0) {
                    double tau = 3.0 / Math.sqrt(r2);
                    d[i] = tau * a * secants[i];
                    d[i + 1] = tau * b * secants[i];
                }
            }
        }
        return d;
    }
}
