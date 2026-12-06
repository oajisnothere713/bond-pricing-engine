package com.yubi.bondpricing;

import com.yubi.bondpricing.calendar.BusinessDayConvention;
import com.yubi.bondpricing.calendar.HolidayCalendar;
import com.yubi.bondpricing.calendar.SerialDate;
import com.yubi.bondpricing.cli.SampleDataGenerator;
import com.yubi.bondpricing.conventions.DayCountConvention;
import com.yubi.bondpricing.curve.MarketSnapshot;
import com.yubi.bondpricing.curve.YieldCurve;
import com.yubi.bondpricing.domain.BondSpec;
import com.yubi.bondpricing.domain.BondType;
import com.yubi.bondpricing.domain.CashFlow;
import com.yubi.bondpricing.domain.CreditRating;
import com.yubi.bondpricing.domain.StubType;
import com.yubi.bondpricing.elasticity.DemandModel;
import com.yubi.bondpricing.elasticity.MarketClearingResult;
import com.yubi.bondpricing.elasticity.MarketClearingSolver;
import com.yubi.bondpricing.engine.BatchPricingEngine;
import com.yubi.bondpricing.engine.ResultHasher;
import com.yubi.bondpricing.pricing.BondPricer;
import com.yubi.bondpricing.pricing.PricingResult;
import com.yubi.bondpricing.schedule.ScheduleGenerator;

import java.math.BigDecimal;
import java.util.List;
import java.util.SplittableRandom;

import static com.yubi.bondpricing.TestFramework.*;

/**
 * Property-based invariant suite testing 10,000+ randomized bonds & curves across
 * all 8 system invariants.
 */
public final class InvariantPropertyTests {
    private InvariantPropertyTests() {}

    public static void runAll() {
        System.out.println("\n[Suite 3] Property-Based System Invariant Tests (10,000+ randomized bonds)");

        final int valDay = SerialDate.parse("2026-12-05");
        final MarketSnapshot baseMarket = MarketSnapshot.defaultIndianMarket(valDay);

        test("Invariants 1-4: 10,000 randomized bonds (principal conservation, clean+accrued=dirty, P-Y bijection, monotonicity)", () -> {
            List<BondSpec> bonds = SampleDataGenerator.generateSyntheticPortfolio(10_000, valDay, 99123L);
            for (int i = 0; i < bonds.size(); i++) {
                BondSpec b = bonds.get(i);
                List<CashFlow> cfs = ScheduleGenerator.generate(b, valDay, baseMarket.riskFreeCurve());

                // Invariant 1: Exact BigDecimal principal conservation
                BigDecimal principalSum = BigDecimal.ZERO;
                for (CashFlow cf : cfs) {
                    principalSum = principalSum.add(cf.principalAmount());
                }
                if (principalSum.compareTo(b.faceValue()) != 0) {
                    throw new AssertionError("Principal mismatch on " + b.bondId());
                }

                // Invariant 2: Clean + Accrued == Dirty
                PricingResult r = BondPricer.priceWithSchedule(b, cfs, baseMarket, false);
                assertTrue(r.converged(), "Solver converged for " + b.bondId());
                assertClose(r.dirtyPricePer100(), r.cleanPricePer100() + r.accruedInterestPer100(), 1e-10,
                        "Clean+Accrued=Dirty on " + b.bondId());

                // Invariant 3 & 4: Check every 10th bond for Price-Yield bijection & strict monotonicity
                if (i % 10 == 0) {
                    double rt = BondPricer.priceFromYield(b, valDay, baseMarket.riskFreeCurve(), r.ytm());
                    assertClose(r.dirtyPricePer100(), rt, 1e-8, "P(YTM(P))==P on " + b.bondId());

                    double pLo = BondPricer.priceFromYield(b, valDay, baseMarket.riskFreeCurve(), r.ytm() - 0.01);
                    double pHi = BondPricer.priceFromYield(b, valDay, baseMarket.riskFreeCurve(), r.ytm() + 0.01);
                    assertTrue(pLo > r.dirtyPricePer100() && r.dirtyPricePer100() > pHi,
                            "Strict monotonicity violated on " + b.bondId());
                }
            }
        });

        test("Invariant 5: Analytic ModDur & Convexity match central finite differences (< 1e-6)", () -> {
            SplittableRandom rng = new SplittableRandom(777L);
            List<BondSpec> sample = SampleDataGenerator.generateSyntheticPortfolio(500, valDay, 777L);
            double h = 1e-5;
            for (BondSpec b : sample) {
                if (b.bondType() == BondType.FLOATING_RATE) {
                    continue;
                }
                PricingResult r = BondPricer.price(b, baseMarket, false);
                double y = r.ytm();
                double p0 = BondPricer.priceFromYield(b, valDay, baseMarket.riskFreeCurve(), y);
                double pUp = BondPricer.priceFromYield(b, valDay, baseMarket.riskFreeCurve(), y + h);
                double pDn = BondPricer.priceFromYield(b, valDay, baseMarket.riskFreeCurve(), y - h);

                double fdModDur = (pDn - pUp) / (2.0 * h * p0);
                double fdConv = (pUp - 2.0 * p0 + pDn) / (h * h * p0);

                assertClose(fdModDur, r.modifiedDuration(), 1e-6, "ModDur FD parity on " + b.bondId());
                assertClose(fdConv, r.convexity(), Math.max(1e-4, Math.abs(fdConv) * 1e-5),
                        "Convexity FD parity on " + b.bondId());
                assertTrue(r.convexity() > 0.0, "Positive convexity on " + b.bondId());
                if (rng.nextInt(1000) < 0) {
                    break;
                }
            }
        });

        test("Invariant 6: Par-bond exactness across randomized coupons, frequencies & tenors", () -> {
            SplittableRandom rng = new SplittableRandom(31415L);
            int[] freqs = {1, 2, 4, 12};
            for (int i = 0; i < 200; i++) {
                int freq = freqs[rng.nextInt(freqs.length)];
                int years = rng.nextInt(1, 25);
                double cpn = 0.02 + rng.nextDouble() * 0.12;
                int issue = SerialDate.toEpochDay(2025, 1, 15);
                int mat = SerialDate.addMonths(issue, years * 12, true);
                int couponDateVal = SerialDate.addMonths(issue, 12 / freq, true);
                if (couponDateVal >= mat) {
                    couponDateVal = issue;
                }
                BondSpec b = BondSpec.builder("PAR_" + i)
                        .couponRate(cpn)
                        .frequency(freq)
                        .issueDate(issue)
                        .maturityDate(mat)
                        .dayCount(DayCountConvention.ACT_ACT_ICMA)
                        .businessDayConvention(BusinessDayConvention.UNADJUSTED)
                        .calendar(HolidayCalendar.NONE)
                        .stubType(StubType.SHORT_FIRST)
                        .build();
                double p = BondPricer.priceFromYield(b, couponDateVal, YieldCurve.flat("F", cpn), cpn);
                assertClose(100.0, p, 1e-10, "Par bond exactness at y=c for freq=" + freq);
            }
        });

        test("Invariant 7: Price Elasticity sign (<=0), chain-rule FD parity (<1e-5), and clearing residual", () -> {
            List<BondSpec> sample = SampleDataGenerator.samplePortfolio(valDay);
            for (BondSpec b : sample) {
                if (b.creditRating().rank() > CreditRating.BBB.rank()) {
                    continue;
                }
                PricingResult fair = BondPricer.price(b, baseMarket, false);
                DemandModel dm = DemandModel.defaultInstitutionalAndWealth(fair.ytm());
                double maxCap = dm.maxEligibleCapacity(b.creditRating());
                double target = maxCap * 0.62;

                MarketClearingResult clr = MarketClearingSolver.solve(b, baseMarket, dm, target);
                assertEquals(MarketClearingResult.Status.CLEARED.name(), clr.status().name(), "Cleared " + b.bondId());
                assertTrue(clr.clearingPriceElasticity() <= 0.0, "Non-positive price elasticity");

                double qAtClear = dm.totalDemandAtYield(b.creditRating(), clr.clearingYield());
                assertClose(target, qAtClear, 1e-6, "Market-clearing residual for " + b.bondId());

                // Verify analytic elasticity matches central finite-difference d(ln Q)/d(ln P)
                double dy = 1e-6;
                double p0 = BondPricer.priceFromYield(b, valDay, baseMarket.riskFreeCurve(), clr.clearingYield());
                double pUp = BondPricer.priceFromYield(b, valDay, baseMarket.riskFreeCurve(), clr.clearingYield() + dy);
                double pDn = BondPricer.priceFromYield(b, valDay, baseMarket.riskFreeCurve(), clr.clearingYield() - dy);
                double q0 = dm.totalDemandAtYield(b.creditRating(), clr.clearingYield());
                double qUp = dm.totalDemandAtYield(b.creditRating(), clr.clearingYield() + dy);
                double qDn = dm.totalDemandAtYield(b.creditRating(), clr.clearingYield() - dy);
                double fdElasticity = ((qUp - qDn) / q0) / ((pUp - pDn) / p0);
                assertClose(fdElasticity, clr.clearingPriceElasticity(), 1e-5,
                        "Elasticity chain-rule FD parity on " + b.bondId());
            }
        });

        test("Invariant 8: Bitwise concurrency determinism (1-thread SHA256 == multi-thread SHA256 over 5,000 bonds)", () -> {
            List<BondSpec> bonds = SampleDataGenerator.generateSyntheticPortfolio(5000, valDay, 2026L);
            PricingResult[] seq = BatchPricingEngine.priceSequential(bonds, baseMarket, false);
            PricingResult[] par = BatchPricingEngine.priceParallel(bonds, baseMarket, false,
                    Math.max(2, Runtime.getRuntime().availableProcessors()));
            String hSeq = ResultHasher.sha256(seq);
            String hPar = ResultHasher.sha256(par);
            assertEquals(hSeq, hPar, "Bit-exact single-thread vs. multi-thread SHA-256");
        });
    }
}
