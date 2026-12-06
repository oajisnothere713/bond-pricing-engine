package com.yubi.bondpricing.pricing;

import java.util.function.DoubleUnaryOperator;

/**
 * Safeguarded Hybrid Newton-Raphson + Brent's Method root-finding engine.
 * Guarantees bracketed convergence even for non-linear, steep, or near-flat objectives.
 */
public final class RootFinder {
    private static final double MACHINE_EPS = 2.220446049250313e-16;

    private RootFinder() {}

    public interface ObjectiveWithDerivative {
        /** Writes [f(x), f'(x)] into out[0], out[1]. */
        void evaluate(double x, double[] out);
    }

    public record RootResult(double root, int iterations, boolean converged, double residual) {}

    public static RootResult solveWithDerivative(
            ObjectiveWithDerivative fn,
            double lowerBound,
            double upperBound,
            double initialGuess,
            double tol,
            int maxIterations) {

        double[] buf = new double[2];
        double a = lowerBound;
        double b = upperBound;
        fn.evaluate(a, buf);
        double fa = buf[0];
        fn.evaluate(b, buf);
        double fb = buf[0];

        if (Math.abs(fa) <= tol) {
            return new RootResult(a, 0, true, fa);
        }
        if (Math.abs(fb) <= tol) {
            return new RootResult(b, 0, true, fb);
        }

        if (fa * fb > 0.0) {
            // Attempt automatic bracket expansion within reasonable domain
            double span = b - a;
            for (int k = 0; k < 6 && fa * fb > 0.0; k++) {
                double nextA = Math.max(-0.95, a - span);
                double nextB = b + span * 2.0;
                fn.evaluate(nextA, buf);
                double fna = buf[0];
                if (fna * fb <= 0.0) {
                    a = nextA;
                    fa = fna;
                    break;
                }
                fn.evaluate(nextB, buf);
                double fnb = buf[0];
                if (fa * fnb <= 0.0) {
                    b = nextB;
                    fb = fnb;
                    break;
                }
                a = nextA;
                fa = fna;
                b = nextB;
                fb = fnb;
                span *= 2.0;
            }
            if (fa * fb > 0.0) {
                return new RootResult(Double.NaN, 0, false, Math.min(Math.abs(fa), Math.abs(fb)));
            }
        }

        if (fa > 0.0) {
            // Ensure xLow corresponds to f <= 0, xHigh to f >= 0
            double tmp = a; a = b; b = tmp;
            double ftmp = fa; fa = fb; fb = ftmp;
        }

        double xLow = a;
        double xHigh = b;
        double rts = Math.max(Math.min(xLow, xHigh), Math.min(Math.max(xLow, xHigh), initialGuess));
        if (rts <= Math.min(xLow, xHigh) || rts >= Math.max(xLow, xHigh)) {
            rts = 0.5 * (xLow + xHigh);
        }

        double dxOld = Math.abs(xHigh - xLow);
        double dx = dxOld;
        fn.evaluate(rts, buf);
        double f = buf[0];
        double df = buf[1];

        for (int iter = 1; iter <= maxIterations; iter++) {
            if (Math.abs(f) <= tol) {
                return new RootResult(rts, iter, true, f);
            }
            boolean outOfRange = ((rts - xHigh) * df - f) * ((rts - xLow) * df - f) > 0.0;
            boolean slowStep = Math.abs(2.0 * f) > Math.abs(dxOld * df);

            if (outOfRange || slowStep || !Double.isFinite(df) || Math.abs(df) < 1e-18) {
                dxOld = dx;
                dx = 0.5 * (xHigh - xLow);
                rts = xLow + dx;
                if (xLow == rts) {
                    return new RootResult(rts, iter, true, f);
                }
            } else {
                dxOld = dx;
                dx = f / df;
                double temp = rts;
                rts -= dx;
                if (temp == rts) {
                    return new RootResult(rts, iter, true, f);
                }
            }

            if (Math.abs(dx) < tol) {
                fn.evaluate(rts, buf);
                return new RootResult(rts, iter, true, buf[0]);
            }

            fn.evaluate(rts, buf);
            f = buf[0];
            df = buf[1];

            if (f < 0.0) {
                xLow = rts;
            } else {
                xHigh = rts;
            }
        }
        return new RootResult(rts, maxIterations, Math.abs(f) <= 1e-7, f);
    }

    public static RootResult solveBrent(
            DoubleUnaryOperator fn,
            double lowerBound,
            double upperBound,
            double tol,
            int maxIterations) {

        double a = lowerBound;
        double b = upperBound;
        double fa = fn.applyAsDouble(a);
        double fb = fn.applyAsDouble(b);

        if (Math.abs(fa) <= tol) {
            return new RootResult(a, 0, true, fa);
        }
        if (Math.abs(fb) <= tol) {
            return new RootResult(b, 0, true, fb);
        }
        if (fa * fb > 0.0) {
            return new RootResult(Double.NaN, 0, false, Math.min(Math.abs(fa), Math.abs(fb)));
        }

        double c = a;
        double fc = fa;
        double d = b - a;
        double e = d;

        for (int iter = 1; iter <= maxIterations; iter++) {
            if ((fb > 0.0 && fc > 0.0) || (fb < 0.0 && fc < 0.0)) {
                c = a;
                fc = fa;
                e = d = b - a;
            }
            if (Math.abs(fc) < Math.abs(fb)) {
                a = b; b = c; c = a;
                fa = fb; fb = fc; fc = fa;
            }

            double tol1 = 2.0 * MACHINE_EPS * Math.abs(b) + 0.5 * tol;
            double xm = 0.5 * (c - b);
            if (Math.abs(xm) <= tol1 || Math.abs(fb) <= tol) {
                return new RootResult(b, iter, true, fb);
            }

            if (Math.abs(e) >= tol1 && Math.abs(fa) > Math.abs(fb)) {
                double s = fb / fa;
                double p, q;
                if (a == c) {
                    p = 2.0 * xm * s;
                    q = 1.0 - s;
                } else {
                    q = fa / fc;
                    double r = fb / fc;
                    p = s * (2.0 * xm * q * (q - r) - (b - a) * (r - 1.0));
                    q = (q - 1.0) * (r - 1.0) * (s - 1.0);
                }
                if (p > 0.0) {
                    q = -q;
                }
                p = Math.abs(p);
                double min1 = 3.0 * xm * q - Math.abs(tol1 * q);
                double min2 = Math.abs(e * q);
                if (2.0 * p < Math.min(min1, min2)) {
                    e = d;
                    d = p / q;
                } else {
                    d = xm;
                    e = d;
                }
            } else {
                d = xm;
                e = d;
            }

            a = b;
            fa = fb;
            if (Math.abs(d) > tol1) {
                b += d;
            } else {
                b += Math.copySign(tol1, xm);
            }
            fb = fn.applyAsDouble(b);
        }
        return new RootResult(b, maxIterations, Math.abs(fb) <= 1e-7, fb);
    }
}
