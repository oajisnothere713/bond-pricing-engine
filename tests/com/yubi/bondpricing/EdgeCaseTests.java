package com.yubi.bondpricing;

import com.yubi.bondpricing.calendar.HolidayCalendar;
import com.yubi.bondpricing.calendar.SerialDate;
import com.yubi.bondpricing.conventions.DayCountConvention;
import com.yubi.bondpricing.curve.InterpolationMethod;
import com.yubi.bondpricing.curve.MarketSnapshot;
import com.yubi.bondpricing.curve.YieldCurve;
import com.yubi.bondpricing.domain.AmortizationStep;
import com.yubi.bondpricing.domain.BondSpec;
import com.yubi.bondpricing.domain.BondType;
import com.yubi.bondpricing.domain.CreditRating;
import com.yubi.bondpricing.elasticity.DemandModel;
import com.yubi.bondpricing.elasticity.MarketClearingResult;
import com.yubi.bondpricing.elasticity.MarketClearingSolver;
import com.yubi.bondpricing.pricing.BondPricer;
import com.yubi.bondpricing.pricing.PricingResult;

import java.util.List;
import java.util.Map;

import static com.yubi.bondpricing.TestFramework.*;

public final class EdgeCaseTests {
    private EdgeCaseTests() {}

    public static void runAll() {
        System.out.println("\n[Suite 2] Adversarial & Edge-Condition Tests");

        test("Valuation at maturity returns clean zeroed matured result", () -> {
            int mat = SerialDate.parse("2028-05-15");
            BondSpec b = BondSpec.builder("MATURED")
                    .issueDate("2024-05-15")
                    .maturityDate("2028-05-15")
                    .build();
            MarketSnapshot mkt = MarketSnapshot.defaultIndianMarket(mat);
            PricingResult r = BondPricer.price(b, mkt, true);
            assertEquals(0.0 + "", r.dirtyPricePer100() + "", "Zero price at maturity");
            assertTrue(r.converged(), "Converged flag true at maturity");
        });

        test("Negative yield regime (-4.5%) converges and preserves Clean/Dirty parity", () -> {
            int valDay = SerialDate.parse("2025-01-15");
            BondSpec b = BondSpec.builder("NEG_YIELD")
                    .creditRating(CreditRating.SOVEREIGN)
                    .couponRate(0.01)
                    .frequency(2)
                    .issueDate("2024-01-15")
                    .maturityDate("2030-01-15")
                    .dayCount(DayCountConvention.ACT_ACT_ICMA)
                    .calendar(HolidayCalendar.NONE)
                    .build();
            MarketSnapshot negMkt = new MarketSnapshot(valDay, YieldCurve.flat("NEG", -0.045), Map.of(), 0.0, 1L);
            PricingResult r = BondPricer.price(b, negMkt, true);
            assertTrue(r.converged(), "Negative yield solver converged");
            assertTrue(r.ytm() < 0.0, "Solved YTM is negative");
            assertTrue(r.dirtyPricePer100() > 120.0, "Negative yield pulls bond well above par");
            double roundTrip = BondPricer.priceFromYield(b, valDay, negMkt.riskFreeCurve(), r.ytm());
            assertClose(r.dirtyPricePer100(), roundTrip, 1e-8, "Negative yield round-trip parity");
        });

        test("Distressed high-yield regime (+55%) converges without NaN/Inf", () -> {
            int valDay = SerialDate.parse("2025-01-15");
            BondSpec b = BondSpec.builder("DISTRESSED")
                    .creditRating(CreditRating.BB)
                    .couponRate(0.12)
                    .frequency(2)
                    .issueDate("2024-01-15")
                    .maturityDate("2032-01-15")
                    .build();
            MarketSnapshot stressed = new MarketSnapshot(valDay, YieldCurve.flat("STRESS", 0.50), Map.of(), 500.0, 1L);
            PricingResult r = BondPricer.price(b, stressed, true);
            assertTrue(r.converged(), "Distressed bond converged");
            assertTrue(Double.isFinite(r.ytm()) && r.ytm() > 0.45, "Distressed YTM finite and > 45%");
            assertTrue(r.dirtyPricePer100() > 0.0 && r.dirtyPricePer100() < 40.0, "Deep discount price");
        });

        test("100-year ultra-long bond maintains Neumaier stability & converges", () -> {
            int valDay = SerialDate.parse("2025-01-15");
            BondSpec century = BondSpec.builder("CENTURY_100Y")
                    .creditRating(CreditRating.AAA)
                    .couponRate(0.075)
                    .frequency(2)
                    .issueDate("2025-01-15")
                    .maturityDate("2125-01-15")
                    .dayCount(DayCountConvention.ACT_ACT_ICMA)
                    .build();
            MarketSnapshot mkt = MarketSnapshot.defaultIndianMarket(valDay);
            PricingResult r = BondPricer.price(century, mkt, false);
            assertTrue(r.converged(), "100Y bond converged");
            assertEquals(200, r.cashFlowCount(), "200 semiannual cash flows");
            double rt = BondPricer.priceFromYield(century, valDay, mkt.riskFreeCurve(), r.ytm());
            assertClose(r.dirtyPricePer100(), rt, 1e-8, "100Y price-yield round-trip");
        });

        test("Arbitrage-violating YieldCurve is rejected deterministically", () -> {
            // Sharp drop producing forward rate below -5% floor
            assertThrows(IllegalArgumentException.class, () -> YieldCurve.fromDiscountFactors(
                    "ARB_BAD",
                    new double[]{1.0, 2.0},
                    new double[]{0.90, 1.35}, // DF(2) > DF(1) heavily => large negative forward
                    InterpolationMethod.LOG_LINEAR_DF),
                    "Reject arbitrage-violating discount curve");

            assertThrows(IllegalArgumentException.class, () -> YieldCurve.fromZeroRates(
                    "NON_INC",
                    new double[]{2.0, 1.0},
                    new double[]{0.06, 0.07},
                    InterpolationMethod.LINEAR_ZERO),
                    "Reject non-increasing tenors");
        });

        test("Malformed BondSpec inputs are rejected deterministically", () -> {
            assertThrows(IllegalArgumentException.class, () -> BondSpec.builder("BAD_DATES")
                    .issueDate("2026-01-01")
                    .maturityDate("2025-01-01")
                    .build(),
                    "Reject maturity <= issue");

            assertThrows(IllegalArgumentException.class, () -> BondSpec.builder("BAD_AMORT")
                    .bondType(BondType.AMORTIZING)
                    .amortizationSchedule(List.of(new AmortizationStep(SerialDate.parse("2026-01-01"), 0.5)))
                    .build(),
                    "Reject amortization sum != 1.0");
        });

        test("Undersubscribed MarketClearingSolver target returns clean UNDERSUBSCRIBED status", () -> {
            int valDay = SerialDate.parse("2026-01-15");
            BondSpec b = BondSpec.builder("CLEAR_TEST")
                    .creditRating(CreditRating.AAA)
                    .build();
            MarketSnapshot mkt = MarketSnapshot.defaultIndianMarket(valDay);
            DemandModel dm = DemandModel.defaultInstitutionalAndWealth(0.075);
            double hugeTarget = dm.maxEligibleCapacity(CreditRating.AAA) * 1.5;
            MarketClearingResult res = MarketClearingSolver.solve(b, mkt, dm, hugeTarget);
            assertEquals(MarketClearingResult.Status.UNDERSUBSCRIBED.name(), res.status().name(), "Undersubscribed status");
            assertTrue(Double.isNaN(res.clearingYield()), "No clearing yield when undersubscribed");
        });
    }
}
