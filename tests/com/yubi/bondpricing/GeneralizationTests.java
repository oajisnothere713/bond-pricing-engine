package com.yubi.bondpricing;

import com.yubi.bondpricing.calendar.BusinessDayConvention;
import com.yubi.bondpricing.calendar.HolidayCalendar;
import com.yubi.bondpricing.calendar.SerialDate;
import com.yubi.bondpricing.cli.SampleDataGenerator;
import com.yubi.bondpricing.conventions.DayCountConvention;
import com.yubi.bondpricing.curve.InterpolationMethod;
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
import com.yubi.bondpricing.pricing.BondPricer;
import com.yubi.bondpricing.pricing.PricingResult;
import com.yubi.bondpricing.schedule.ScheduleGenerator;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static com.yubi.bondpricing.TestFramework.*;

/**
 * Dynamic & adversarial generalization tests across unseen curve shapes (inverted, humped,
 * +/-300bp shocked), all 3 interpolation methods, out-of-sample global CSVs, and all 4 stub types.
 */
public final class GeneralizationTests {
    private GeneralizationTests() {}

    public static void runAll() {
        System.out.println("\n[Suite 4] Multi-Regime Curve & Out-of-Sample Generalization Tests");

        test("Multi-regime curve sweep (inverted, humped, +300bp, -250bp) x 3 interpolators over 500 unseen bonds", () -> {
            int valDay = SerialDate.parse("2027-06-15");
            double[] tenors = {0.25, 0.5, 1.0, 2.0, 3.0, 5.0, 7.0, 10.0, 15.0, 30.0};

            YieldCurve inverted = YieldCurve.fromZeroRates("INVERTED", tenors,
                    new double[]{0.0540, 0.0530, 0.0510, 0.0475, 0.0450, 0.0425, 0.0418, 0.0415, 0.0422, 0.0432},
                    InterpolationMethod.LOG_LINEAR_DF);

            YieldCurve humped = YieldCurve.fromZeroRates("HUMPED", tenors,
                    new double[]{0.0480, 0.0530, 0.0610, 0.0685, 0.0720, 0.0715, 0.0680, 0.0635, 0.0595, 0.0570},
                    InterpolationMethod.MONOTONE_CUBIC_ZERO);

            YieldCurve shockedUp = YieldCurve.fromZeroRates("SHOCK_UP_300", tenors,
                    new double[]{0.0780, 0.0830, 0.0910, 0.0985, 0.1020, 0.1015, 0.0980, 0.0935, 0.0895, 0.0870},
                    InterpolationMethod.LINEAR_ZERO);

            YieldCurve shockedDown = YieldCurve.fromZeroRates("SHOCK_DN_250", tenors,
                    new double[]{0.0230, 0.0280, 0.0360, 0.0435, 0.0470, 0.0465, 0.0430, 0.0385, 0.0345, 0.0320},
                    InterpolationMethod.LOG_LINEAR_DF);

            MarketSnapshot mInv = new MarketSnapshot(valDay, inverted, Map.of(), 10.0, 10L);
            MarketSnapshot mHump = new MarketSnapshot(valDay, humped, Map.of(), 10.0, 11L);
            MarketSnapshot mUp = new MarketSnapshot(valDay, shockedUp, Map.of(), 10.0, 12L);
            MarketSnapshot mDn = new MarketSnapshot(valDay, shockedDown, Map.of(), 10.0, 13L);

            MarketSnapshot[] regimes = {mInv, mHump, mUp, mDn};
            List<BondSpec> unseen = SampleDataGenerator.generateSyntheticPortfolio(500, valDay, 777777L);

            for (int i = 0; i < unseen.size(); i++) {
                BondSpec b = unseen.get(i);
                for (MarketSnapshot m : regimes) {
                    PricingResult r = BondPricer.price(b, m, false);
                    assertTrue(r.converged(), "Converged " + b.bondId() + " under " + m.riskFreeCurve().name());
                    assertTrue(Double.isFinite(r.dirtyPricePer100()) && r.dirtyPricePer100() > 0.0,
                            "Positive finite dirty price on " + b.bondId());
                    assertClose(r.dirtyPricePer100(), r.cleanPricePer100() + r.accruedInterestPer100(), 1e-10,
                            "Clean+Accrued=Dirty under " + m.riskFreeCurve().name());
                    if (i % 10 == 0) {
                        double rt = BondPricer.priceFromYield(b, valDay, m.riskFreeCurve(), r.ytm());
                        assertClose(r.dirtyPricePer100(), rt, 1e-8, "Price-yield bijection under regime");
                    }
                }

                // Shock ordering invariant for fixed-cashflow bonds: P(+300bp) < P(base) < P(-250bp)
                if (b.bondType() != BondType.FLOATING_RATE) {
                    PricingResult rUp = BondPricer.price(b, mUp, false);
                    PricingResult rBase = BondPricer.price(b, mHump, false);
                    PricingResult rDn = BondPricer.price(b, mDn, false);
                    assertTrue(rUp.dirtyPricePer100() < rBase.dirtyPricePer100()
                                    && rBase.dirtyPricePer100() < rDn.dirtyPricePer100(),
                            "Parallel shock ordering violated on " + b.bondId());
                }

                // KRD sum consistency with Effective Duration on fixed-bullet subset
                if (i < 25 && b.bondType() == BondType.FIXED_BULLET) {
                    PricingResult full = BondPricer.price(b, mHump, true);
                    double krdSum = 0.0;
                    for (double krd : full.keyRateDurations()) {
                        krdSum += krd;
                    }
                    assertClose(full.effectiveDuration(), krdSum, 0.15,
                            "Sum of KRDs tracks Effective Duration on " + b.bondId());
                }
            }
        });

        test("Out-of-sample global CSV portfolio & inverted curve end-to-end pipeline", () -> {
            int valDay = SerialDate.parse("2027-03-18");
            YieldCurve oosCurve;
            List<BondSpec> oosBonds;
            try {
                oosCurve = SampleDataGenerator.loadCurveCsv(Path.of("data/oos_inverted_curve.csv"));
                oosBonds = SampleDataGenerator.loadPortfolioCsv(Path.of("data/oos_global_bonds.csv"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            assertEquals(8, oosBonds.size(), "Loaded 8 out-of-sample global bonds");

            MarketSnapshot base = MarketSnapshot.defaultIndianMarket(valDay);
            MarketSnapshot oosMarket = base.withBumpedRiskFree(oosCurve);

            for (BondSpec b : oosBonds) {
                List<CashFlow> cfs = ScheduleGenerator.generate(b, valDay, oosCurve);
                BigDecimal principalSum = BigDecimal.ZERO;
                for (CashFlow cf : cfs) {
                    principalSum = principalSum.add(cf.principalAmount());
                }
                assertEquals(0, principalSum.compareTo(b.faceValue()), "Principal conservation on " + b.bondId());

                PricingResult r = BondPricer.priceWithSchedule(b, cfs, oosMarket, true);
                assertTrue(r.converged(), "Converged OOS bond " + b.bondId());
                assertClose(r.dirtyPricePer100(), r.cleanPricePer100() + r.accruedInterestPer100(), 1e-10,
                        "Clean+Accrued=Dirty on OOS " + b.bondId());
                double rt = BondPricer.priceFromYield(b, valDay, oosCurve, r.ytm());
                assertClose(r.dirtyPricePer100(), rt, 1e-8, "P(YTM)==Dirty on OOS " + b.bondId());

                if (b.creditRating().rank() <= CreditRating.BBB.rank()) {
                    DemandModel dm = DemandModel.defaultInstitutionalAndWealth(r.ytm());
                    double target = dm.maxEligibleCapacity(b.creditRating()) * 0.55;
                    MarketClearingResult clr = MarketClearingSolver.solve(b, oosMarket, dm, target);
                    assertEquals(MarketClearingResult.Status.CLEARED.name(), clr.status().name(),
                            "OOS MarketClearing cleared " + b.bondId());
                    assertTrue(clr.clearingPriceElasticity() <= 0.0, "Non-positive elasticity on OOS " + b.bondId());
                }
            }
        });

        test("All 4 StubTypes across leap-year boundaries (2024-2028) & 4 day-count conventions", () -> {
            int valDay = SerialDate.parse("2025-05-10");
            MarketSnapshot mkt = MarketSnapshot.defaultIndianMarket(valDay);
            DayCountConvention[] dcs = {
                    DayCountConvention.ACT_ACT_ICMA,
                    DayCountConvention.ACT_ACT_ISDA,
                    DayCountConvention.THIRTY_360_US,
                    DayCountConvention.THIRTY_E_360
            };

            for (StubType stub : StubType.values()) {
                for (DayCountConvention dc : dcs) {
                    BondSpec b = BondSpec.builder("STUB_" + stub.name() + "_" + dc.name())
                            .creditRating(CreditRating.AA)
                            .faceValue(1000.0)
                            .couponRate(0.0725)
                            .frequency(2)
                            .issueDate("2024-02-29")
                            .maturityDate("2028-11-15")
                            .dayCount(dc)
                            .businessDayConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                            .calendar(HolidayCalendar.TARGET)
                            .stubType(stub)
                            .build();

                    PricingResult r = BondPricer.price(b, mkt, false);
                    assertTrue(r.converged(), "Converged stub=" + stub + ", dc=" + dc);
                    assertClose(r.dirtyPricePer100(), r.cleanPricePer100() + r.accruedInterestPer100(), 1e-10,
                            "Clean+Accrued=Dirty on stub=" + stub);
                    double rt = BondPricer.priceFromYield(b, valDay, mkt.riskFreeCurve(), r.ytm());
                    assertClose(r.dirtyPricePer100(), rt, 1e-8, "P-Y bijection on stub=" + stub + ", dc=" + dc);
                }
            }
        });
    }
}
