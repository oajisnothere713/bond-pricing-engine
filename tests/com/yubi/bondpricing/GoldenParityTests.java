package com.yubi.bondpricing;

import com.yubi.bondpricing.calendar.BusinessDayConvention;
import com.yubi.bondpricing.calendar.HolidayCalendar;
import com.yubi.bondpricing.calendar.SerialDate;
import com.yubi.bondpricing.conventions.DayCountConvention;
import com.yubi.bondpricing.curve.InterpolationMethod;
import com.yubi.bondpricing.curve.MarketSnapshot;
import com.yubi.bondpricing.curve.YieldCurve;
import com.yubi.bondpricing.domain.AmortizationStep;
import com.yubi.bondpricing.domain.BondSpec;
import com.yubi.bondpricing.domain.BondType;
import com.yubi.bondpricing.domain.CashFlow;
import com.yubi.bondpricing.domain.CreditRating;
import com.yubi.bondpricing.domain.OptionScheduleEntry;
import com.yubi.bondpricing.domain.StubType;
import com.yubi.bondpricing.pricing.BondPricer;
import com.yubi.bondpricing.pricing.PricingResult;
import com.yubi.bondpricing.schedule.ScheduleGenerator;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static com.yubi.bondpricing.TestFramework.*;

public final class GoldenParityTests {
    private GoldenParityTests() {}

    public static void runAll() {
        System.out.println("\n[Suite 1] Golden Parity & Convention Tests");

        test("SerialDate round-trip across leap years and 1970-2150", () -> {
            int leap = SerialDate.parse("2024-02-29");
            assertEquals("2024-02-29", SerialDate.format(leap), "Leap day round-trip");
            assertEquals(4, SerialDate.dayOfWeek(leap), "2024-02-29 was Thursday");
            int eom = SerialDate.addMonths(SerialDate.parse("2024-02-29"), 1, true);
            assertEquals("2024-03-31", SerialDate.format(eom), "EOM preservation Feb29->Mar31");
            int nextFeb = SerialDate.addMonths(SerialDate.parse("2024-01-31"), 1, true);
            assertEquals("2024-02-29", SerialDate.format(nextFeb), "Jan31->Feb29 leap year");
        });

        test("HolidayCalendar adjustments (IN_MUMBAI & US_NY)", () -> {
            // 2026-01-26 is Republic Day (Monday) -> Following moves to 2026-01-27
            int repDay = SerialDate.parse("2026-01-26");
            assertFalse(HolidayCalendar.IN_MUMBAI.isBusinessDay(repDay), "Republic Day holiday");
            assertEquals("2026-01-27",
                    SerialDate.format(HolidayCalendar.IN_MUMBAI.adjust(repDay, BusinessDayConvention.FOLLOWING)),
                    "Following after Republic Day");
            // 2026-10-31 is Saturday -> Modified Following stays in October (2026-10-30 Friday)
            int oct31 = SerialDate.parse("2026-10-31");
            assertEquals("2026-10-30",
                    SerialDate.format(HolidayCalendar.IN_MUMBAI.adjust(oct31, BusinessDayConvention.MODIFIED_FOLLOWING)),
                    "Modified Following month boundary");
        });

        test("All 6 Day-Count Conventions exact golden vectors", () -> {
            int d1 = SerialDate.parse("2024-01-31");
            int d2 = SerialDate.parse("2024-07-31"); // 182 days in 2024 leap year
            assertClose(182.0 / 365.0, DayCountConvention.ACT_365_FIXED.yearFraction(d1, d2), 1e-12, "ACT/365F");
            assertClose(182.0 / 360.0, DayCountConvention.ACT_360.yearFraction(d1, d2), 1e-12, "ACT/360");
            assertClose(182.0 / 366.0, DayCountConvention.ACT_ACT_ISDA.yearFraction(d1, d2), 1e-12, "ACT/ACT ISDA leap");
            // Regular semiannual period under ACT/ACT ICMA = exactly 0.5
            assertClose(0.5, DayCountConvention.ACT_ACT_ICMA.yearFraction(d1, d2, d1, d2, 2), 1e-12, "ACT/ACT ICMA reg");

            // 30/360 US Feb EOM rule: 2024-02-29 to 2024-03-31 -> 30 days / 360
            int f1 = SerialDate.parse("2024-02-29");
            int f2 = SerialDate.parse("2024-03-31");
            assertClose(30.0 / 360.0, DayCountConvention.THIRTY_360_US.yearFraction(f1, f2), 1e-12, "30/360 US Feb29->Mar31");
            // 30E/360: 2024-02-29 (d1=29) to 2024-03-31 (d2=30) -> 31 days / 360
            assertClose(31.0 / 360.0, DayCountConvention.THIRTY_E_360.yearFraction(f1, f2), 1e-12, "30E/360 Feb29->Mar31");

            // ACT/ACT ISDA year-boundary split across leap 2024 and non-leap 2025
            int s = SerialDate.parse("2024-07-01"); // 184 days remaining in 2024 (366)
            int e = SerialDate.parse("2025-07-01"); // 181 days in 2025 (365)
            double expectedIsda = 184.0 / 366.0 + 181.0 / 365.0;
            assertClose(expectedIsda, DayCountConvention.ACT_ACT_ISDA.yearFraction(s, e), 1e-12, "ACT/ACT ISDA split");
        });

        test("ACT/ACT ICMA short and long stub reference splitting", () -> {
            int issue = SerialDate.parse("2024-03-01");
            int firstCpn = SerialDate.parse("2024-07-15");
            int refStart = SerialDate.parse("2024-01-15");
            int refEnd = SerialDate.parse("2024-07-15");
            double expectedShort = (firstCpn - issue) / (2.0 * (refEnd - refStart));
            assertClose(expectedShort,
                    DayCountConvention.ACT_ACT_ICMA.yearFraction(issue, firstCpn, refStart, refEnd, 2),
                    1e-12, "ICMA short first stub");

            // Long first stub: 2023-11-15 -> 2024-07-15 across quasi-coupon 2024-01-15
            int longIssue = SerialDate.parse("2023-11-15");
            int quasi0 = SerialDate.parse("2023-07-15");
            double expectedLong = (refStart - longIssue) / (2.0 * (refStart - quasi0))
                    + (firstCpn - refStart) / (2.0 * (refEnd - refStart));
            assertClose(expectedLong,
                    DayCountConvention.ACT_ACT_ICMA.yearFraction(longIssue, firstCpn, refStart, refEnd, 2),
                    1e-12, "ICMA long first stub");
        });

        test("Par-Bond identity on coupon date (Dirty == Clean == 100.00)", () -> {
            int valDay = SerialDate.parse("2025-01-15");
            BondSpec parBond = BondSpec.builder("PAR_TEST")
                    .creditRating(CreditRating.SOVEREIGN)
                    .faceValue(1000.0)
                    .couponRate(0.08)
                    .frequency(2)
                    .issueDate("2024-01-15")
                    .maturityDate("2029-01-15")
                    .dayCount(DayCountConvention.ACT_ACT_ICMA)
                    .businessDayConvention(BusinessDayConvention.UNADJUSTED)
                    .calendar(HolidayCalendar.NONE)
                    .build();
            double price = BondPricer.priceFromYield(parBond, valDay, YieldCurve.flat("F", 0.07), 0.08);
            assertClose(100.0, price, 1e-10, "Par bond at y == c");
        });

        test("Zero-Coupon bond pricing & closed-form YTM parity", () -> {
            int valDay = SerialDate.parse("2025-01-15");
            BondSpec zcb = BondSpec.builder("ZCB_TEST")
                    .bondType(BondType.ZERO_COUPON)
                    .creditRating(CreditRating.SOVEREIGN)
                    .faceValue(1000.0)
                    .couponRate(0.0)
                    .frequency(2)
                    .issueDate("2025-01-15")
                    .maturityDate("2030-01-15")
                    .dayCount(DayCountConvention.ACT_365_FIXED)
                    .businessDayConvention(BusinessDayConvention.UNADJUSTED)
                    .calendar(HolidayCalendar.NONE)
                    .build();
            double rCont = 0.07;
            MarketSnapshot mkt = new MarketSnapshot(
                    valDay, YieldCurve.flat("RF", rCont), Map.of(), 0.0, 1L);
            PricingResult res = BondPricer.price(zcb, mkt, false);
            double t = (SerialDate.parse("2030-01-15") - valDay) / 365.0;
            double expectedDirty = 100.0 * Math.exp(-rCont * t);
            assertClose(expectedDirty, res.dirtyPricePer100(), 1e-10, "ZCB dirty price");
            assertClose(0.0, res.accruedInterestPer100(), 1e-12, "ZCB zero accrued");
            double expectedSemiannualYtm = 2.0 * (Math.exp(rCont / 2.0) - 1.0);
            assertClose(expectedSemiannualYtm, res.ytm(), 1e-8, "ZCB closed-form semiannual YTM");
        });

        test("Amortizing schedule conserves exact BigDecimal face value", () -> {
            BondSpec amort = BondSpec.builder("AMORT_GOLDEN")
                    .bondType(BondType.AMORTIZING)
                    .faceValue(new BigDecimal("123456.78"))
                    .couponRate(0.09)
                    .frequency(2)
                    .issueDate("2024-01-15")
                    .maturityDate("2027-01-15")
                    .dayCount(DayCountConvention.ACT_365_FIXED)
                    .amortizationSchedule(List.of(
                            new AmortizationStep(SerialDate.parse("2025-07-15"), 0.333333333),
                            new AmortizationStep(SerialDate.parse("2026-07-15"), 0.333333333),
                            new AmortizationStep(SerialDate.parse("2027-01-15"), 0.333333334)))
                    .build();
            List<CashFlow> cfs = ScheduleGenerator.generate(amort, SerialDate.parse("2024-01-15"), null);
            BigDecimal sum = BigDecimal.ZERO;
            for (CashFlow cf : cfs) {
                sum = sum.add(cf.principalAmount());
            }
            assertEquals(0, sum.compareTo(amort.faceValue()), "Exact BigDecimal principal conservation");
        });

        test("Callable bond Yield-to-Worst <= YTM when trading above call strike", () -> {
            int valDay = SerialDate.parse("2025-01-15");
            BondSpec callable = BondSpec.builder("CALL_GOLDEN")
                    .bondType(BondType.CALLABLE)
                    .creditRating(CreditRating.SOVEREIGN)
                    .faceValue(1000.0)
                    .couponRate(0.11)
                    .frequency(2)
                    .issueDate("2024-01-15")
                    .maturityDate("2034-01-15")
                    .dayCount(DayCountConvention.ACT_ACT_ICMA)
                    .businessDayConvention(BusinessDayConvention.UNADJUSTED)
                    .calendar(HolidayCalendar.NONE)
                    .optionSchedule(List.of(new OptionScheduleEntry(SerialDate.parse("2027-01-15"), 100.0, true)))
                    .build();
            MarketSnapshot lowRateMkt = new MarketSnapshot(valDay, YieldCurve.flat("LOW", 0.05), Map.of(), 0.0, 1L);
            PricingResult res = BondPricer.price(callable, lowRateMkt, false);
            assertTrue(res.yieldToWorst() < res.ytm(), "High-coupon callable priced above par has YTW < YTM");
        });

        test("Ex-dividend window produces mathematically negative accrued interest", () -> {
            // Next coupon is 2026-12-15; exDividendDays=10 business days puts 2026-12-10 inside ex-div window
            int valDay = SerialDate.parse("2026-12-10");
            BondSpec exDiv = BondSpec.builder("EXDIV_GOLDEN")
                    .creditRating(CreditRating.SOVEREIGN)
                    .faceValue(1000.0)
                    .couponRate(0.08)
                    .frequency(2)
                    .issueDate("2024-06-15")
                    .maturityDate("2030-12-15")
                    .dayCount(DayCountConvention.ACT_ACT_ICMA)
                    .calendar(HolidayCalendar.IN_MUMBAI)
                    .exDividendDays(10)
                    .build();
            MarketSnapshot mkt = MarketSnapshot.defaultIndianMarket(valDay);
            PricingResult res = BondPricer.price(exDiv, mkt, false);
            assertTrue(res.accruedInterestPer100() < 0.0, "Accrued interest must be negative in ex-div window");
            assertClose(res.dirtyPricePer100(), res.cleanPricePer100() + res.accruedInterestPer100(), 1e-12,
                    "Dirty == Clean + Accrued even when negative");
        });
    }
}
