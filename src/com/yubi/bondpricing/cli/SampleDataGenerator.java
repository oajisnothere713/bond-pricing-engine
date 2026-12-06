package com.yubi.bondpricing.cli;

import com.yubi.bondpricing.calendar.BusinessDayConvention;
import com.yubi.bondpricing.calendar.HolidayCalendar;
import com.yubi.bondpricing.calendar.SerialDate;
import com.yubi.bondpricing.conventions.DayCountConvention;
import com.yubi.bondpricing.curve.InterpolationMethod;
import com.yubi.bondpricing.curve.YieldCurve;
import com.yubi.bondpricing.domain.AmortizationStep;
import com.yubi.bondpricing.domain.BondSpec;
import com.yubi.bondpricing.domain.BondType;
import com.yubi.bondpricing.domain.CouponStep;
import com.yubi.bondpricing.domain.CreditRating;
import com.yubi.bondpricing.domain.OptionScheduleEntry;
import com.yubi.bondpricing.domain.StubType;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;

/**
 * Deterministic sample portfolio generator and CSV I/O for evaluation datasets.
 */
public final class SampleDataGenerator {
    private SampleDataGenerator() {}

    public static List<BondSpec> samplePortfolio(int valuationDay) {
        List<BondSpec> list = new ArrayList<>();

        // 1. Indian G-Sec 10Y Bullet (ACT/ACT ICMA)
        list.add(BondSpec.builder("IN_GSEC_2034_718")
                .bondType(BondType.FIXED_BULLET)
                .creditRating(CreditRating.SOVEREIGN)
                .faceValue(1000.0)
                .couponRate(0.0718)
                .frequency(2)
                .issueDate("2024-01-15")
                .maturityDate("2034-01-15")
                .dayCount(DayCountConvention.ACT_ACT_ICMA)
                .businessDayConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                .calendar(HolidayCalendar.IN_MUMBAI)
                .stubType(StubType.SHORT_FIRST)
                .build());

        // 2. Indian AAA Corporate NCD (ACT/365 Fixed)
        list.add(BondSpec.builder("YUBI_AAA_NCD_2029")
                .bondType(BondType.FIXED_BULLET)
                .creditRating(CreditRating.AAA)
                .faceValue(100000.0)
                .couponRate(0.0785)
                .frequency(2)
                .issueDate("2024-05-20")
                .maturityDate("2029-05-20")
                .dayCount(DayCountConvention.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                .calendar(HolidayCalendar.IN_MUMBAI)
                .build());

        // 3. Zero-Coupon Infrastructure Bond
        list.add(BondSpec.builder("INFRA_ZERO_2031")
                .bondType(BondType.ZERO_COUPON)
                .creditRating(CreditRating.AA_PLUS)
                .faceValue(1000.0)
                .couponRate(0.0)
                .frequency(2)
                .issueDate("2024-03-01")
                .maturityDate("2031-03-01")
                .dayCount(DayCountConvention.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConvention.FOLLOWING)
                .calendar(HolidayCalendar.IN_MUMBAI)
                .build());

        // 4. Step-Up NBFC Debenture
        list.add(BondSpec.builder("NBFC_STEPUP_2030")
                .bondType(BondType.STEP_UP)
                .creditRating(CreditRating.AA)
                .faceValue(1000.0)
                .couponRate(0.0825)
                .frequency(4)
                .issueDate("2024-07-01")
                .maturityDate("2030-07-01")
                .dayCount(DayCountConvention.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                .calendar(HolidayCalendar.IN_MUMBAI)
                .stepSchedule(List.of(
                        new CouponStep(SerialDate.parse("2026-07-01"), 0.0875),
                        new CouponStep(SerialDate.parse("2028-07-01"), 0.0940)))
                .build());

        // 5. Amortizing Sinking-Fund Bond
        list.add(BondSpec.builder("ABS_AMORT_2029")
                .bondType(BondType.AMORTIZING)
                .creditRating(CreditRating.AA_MINUS)
                .faceValue(10000.0)
                .couponRate(0.0890)
                .frequency(2)
                .issueDate("2024-06-15")
                .maturityDate("2029-06-15")
                .dayCount(DayCountConvention.ACT_365_FIXED)
                .calendar(HolidayCalendar.IN_MUMBAI)
                .amortizationSchedule(List.of(
                        new AmortizationStep(SerialDate.parse("2027-06-15"), 0.25),
                        new AmortizationStep(SerialDate.parse("2028-06-15"), 0.35),
                        new AmortizationStep(SerialDate.parse("2029-06-15"), 0.40)))
                .build());

        // 6. Floating Rate Note (MIBOR + 165 bps, collared)
        list.add(BondSpec.builder("FRN_FLOAT_2028")
                .bondType(BondType.FLOATING_RATE)
                .creditRating(CreditRating.AA)
                .faceValue(1000.0)
                .couponRate(0.0680)
                .frequency(4)
                .issueDate("2024-04-10")
                .maturityDate("2028-04-10")
                .dayCount(DayCountConvention.ACT_360)
                .calendar(HolidayCalendar.IN_MUMBAI)
                .floatingSpread(0.0165)
                .floatingFloor(0.0550)
                .floatingCap(0.1150)
                .build());

        // 7. Callable Tier-2 Bank Bond
        list.add(BondSpec.builder("BANK_CALLABLE_2034")
                .bondType(BondType.CALLABLE)
                .creditRating(CreditRating.AA_PLUS)
                .faceValue(1000.0)
                .couponRate(0.0860)
                .frequency(2)
                .issueDate("2024-02-01")
                .maturityDate("2034-02-01")
                .dayCount(DayCountConvention.ACT_ACT_ICMA)
                .calendar(HolidayCalendar.IN_MUMBAI)
                .optionSchedule(List.of(
                        new OptionScheduleEntry(SerialDate.parse("2029-02-01"), 100.0, true),
                        new OptionScheduleEntry(SerialDate.parse("2031-02-01"), 100.0, true)))
                .build());

        // 8. Puttable High-Yield Bond
        list.add(BondSpec.builder("CORP_PUTTABLE_2030")
                .bondType(BondType.PUTTABLE)
                .creditRating(CreditRating.A)
                .faceValue(1000.0)
                .couponRate(0.0920)
                .frequency(2)
                .issueDate("2024-03-15")
                .maturityDate("2030-03-15")
                .dayCount(DayCountConvention.ACT_365_FIXED)
                .calendar(HolidayCalendar.IN_MUMBAI)
                .optionSchedule(List.of(
                        new OptionScheduleEntry(SerialDate.parse("2027-09-15"), 100.0, false)))
                .build());

        // 9. Ex-Dividend Window Bond (valued inside 10-day ex-div window before next coupon)
        int nextCpn = SerialDate.addMonths(valuationDay, 0, false);
        int exDivIssue = SerialDate.toEpochDay(2024, 6, 15);
        int exDivMat = SerialDate.toEpochDay(2031, 12, 15);
        list.add(BondSpec.builder("EXDIV_GILT_2031")
                .bondType(BondType.FIXED_BULLET)
                .creditRating(CreditRating.AAA)
                .faceValue(1000.0)
                .couponRate(0.0750)
                .frequency(2)
                .issueDate(exDivIssue)
                .maturityDate(exDivMat)
                .dayCount(DayCountConvention.ACT_ACT_ICMA)
                .calendar(HolidayCalendar.IN_MUMBAI)
                .exDividendDays(10)
                .build());

        // 10. US Corporate Bond (30/360 US, US_NY calendar, Short-First stub)
        list.add(BondSpec.builder("GLOBAL_USD_30360_2032")
                .bondType(BondType.FIXED_BULLET)
                .creditRating(CreditRating.A_PLUS)
                .faceValue(1000.0)
                .couponRate(0.0625)
                .frequency(2)
                .issueDate("2024-08-12")
                .maturityDate("2032-11-30")
                .dayCount(DayCountConvention.THIRTY_360_US)
                .businessDayConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                .calendar(HolidayCalendar.US_NY)
                .stubType(StubType.SHORT_FIRST)
                .build());

        if (nextCpn < 0) {
            throw new IllegalStateException("Unreachable");
        }
        return List.copyOf(list);
    }

    public static List<BondSpec> generateSyntheticPortfolio(int count, int valuationDay, long seed) {
        SplittableRandom rng = new SplittableRandom(seed);
        DayCountConvention[] dcs = DayCountConvention.values();
        CreditRating[] ratings = CreditRating.values();
        HolidayCalendar[] cals = {HolidayCalendar.IN_MUMBAI, HolidayCalendar.US_NY, HolidayCalendar.TARGET};
        int[] freqs = {1, 2, 4};

        List<BondSpec> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int issueOffsetDays = -rng.nextInt(90, 1100);
            int tenorYears = rng.nextInt(2, 21);
            int issue = valuationDay + issueOffsetDays;
            int maturity = SerialDate.addMonths(issue, tenorYears * 12, true);
            if (maturity <= valuationDay + 60) {
                maturity = SerialDate.addMonths(valuationDay, 24, true);
            }
            CreditRating rating = ratings[rng.nextInt(ratings.length)];
            DayCountConvention dc = dcs[rng.nextInt(dcs.length)];
            HolidayCalendar cal = cals[rng.nextInt(cals.length)];
            int freq = freqs[rng.nextInt(freqs.length)];
            double coupon = 0.055 + rng.nextDouble() * 0.055;

            int kind = i % 10;
            BondSpec.Builder b = BondSpec.builder("SYNTH_" + String.format(Locale.ROOT, "%06d", i))
                    .creditRating(rating)
                    .faceValue(1000.0)
                    .couponRate(coupon)
                    .frequency(freq)
                    .issueDate(issue)
                    .maturityDate(maturity)
                    .dayCount(dc)
                    .businessDayConvention(BusinessDayConvention.MODIFIED_FOLLOWING)
                    .calendar(cal)
                    .stubType(StubType.SHORT_FIRST);

            if (kind == 0) {
                b.bondType(BondType.ZERO_COUPON).couponRate(0.0);
            } else if (kind == 1) {
                int step1 = SerialDate.addMonths(issue, Math.max(12, (tenorYears / 2) * 12), true);
                b.bondType(BondType.STEP_UP)
                        .stepSchedule(List.of(new CouponStep(step1, coupon + 0.0125)));
            } else if (kind == 2 && tenorYears >= 4) {
                int a1 = SerialDate.addMonths(maturity, -24, true);
                int a2 = SerialDate.addMonths(maturity, -12, true);
                b.bondType(BondType.AMORTIZING)
                        .amortizationSchedule(List.of(
                                new AmortizationStep(a1, 0.30),
                                new AmortizationStep(a2, 0.30),
                                new AmortizationStep(maturity, 0.40)));
            } else if (kind == 3) {
                b.bondType(BondType.FLOATING_RATE)
                        .floatingSpread(0.015)
                        .floatingFloor(0.04)
                        .floatingCap(0.14);
            } else if (kind == 4 && tenorYears >= 4) {
                int callDay = SerialDate.addMonths(maturity, -12, true);
                b.bondType(BondType.CALLABLE)
                        .optionSchedule(List.of(new OptionScheduleEntry(callDay, 100.0, true)));
            } else {
                b.bondType(BondType.FIXED_BULLET);
            }
            out.add(b.build());
        }
        return out;
    }

    public static void writePortfolioCsv(Path path, List<BondSpec> bonds) throws IOException {
        Files.createDirectories(path.getParent());
        StringBuilder sb = new StringBuilder();
        sb.append("bondId,bondType,creditRating,faceValue,couponRate,frequency,issueDate,maturityDate,dayCount,bdc,calendar,stubType,exDividendDays\n");
        for (BondSpec b : bonds) {
            // Export core tabular specs; complex schedules are built for sample/synthetic runs
            sb.append(b.bondId()).append(',')
                    .append(b.bondType()).append(',')
                    .append(b.creditRating()).append(',')
                    .append(b.faceValue().toPlainString()).append(',')
                    .append(String.format(Locale.ROOT, "%.6f", b.couponRate())).append(',')
                    .append(b.frequency()).append(',')
                    .append(SerialDate.format(b.issueEpochDay())).append(',')
                    .append(SerialDate.format(b.maturityEpochDay())).append(',')
                    .append(b.dayCount()).append(',')
                    .append(b.businessDayConvention()).append(',')
                    .append(b.calendar().name()).append(',')
                    .append(b.stubType()).append(',')
                    .append(b.exDividendDays()).append('\n');
        }
        Files.writeString(path, sb.toString(), StandardCharsets.UTF_8);
    }

    public static List<BondSpec> loadPortfolioCsv(Path path) throws IOException {
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        List<BondSpec> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || line.startsWith("#") || (i == 0 && line.startsWith("bondId"))) {
                continue;
            }
            String[] cols = line.split(",");
            if (cols.length < 13) {
                throw new IllegalArgumentException("Expected 13 columns at line " + (i + 1) + ": " + line);
            }
            BondType type = BondType.fromString(cols[1]);
            int issue = SerialDate.parse(cols[6]);
            int maturity = SerialDate.parse(cols[7]);
            BondSpec.Builder b = BondSpec.builder(cols[0].trim())
                    .bondType(type)
                    .creditRating(CreditRating.fromString(cols[2]))
                    .faceValue(new BigDecimal(cols[3].trim()))
                    .couponRate(Double.parseDouble(cols[4].trim()))
                    .frequency(Integer.parseInt(cols[5].trim()))
                    .issueDate(issue)
                    .maturityDate(maturity)
                    .dayCount(DayCountConvention.fromString(cols[8]))
                    .businessDayConvention(BusinessDayConvention.fromString(cols[9]))
                    .calendar(HolidayCalendar.fromName(cols[10]))
                    .stubType(StubType.fromString(cols[11]))
                    .exDividendDays(Integer.parseInt(cols[12].trim()));

            // Provide sensible default structured schedules if CSV specifies complex bond types
            if (type == BondType.STEP_UP) {
                int mid = issue + (maturity - issue) / 2;
                b.stepSchedule(List.of(new CouponStep(mid, Double.parseDouble(cols[4].trim()) + 0.01)));
            } else if (type == BondType.AMORTIZING) {
                int mid = issue + (maturity - issue) / 2;
                b.amortizationSchedule(List.of(
                        new AmortizationStep(mid, 0.40),
                        new AmortizationStep(maturity, 0.60)));
            } else if (type == BondType.CALLABLE || type == BondType.PUTTABLE) {
                int call = SerialDate.addMonths(maturity, -24, true);
                if (call <= issue) {
                    call = issue + (maturity - issue) / 2;
                }
                b.optionSchedule(List.of(new OptionScheduleEntry(call, 100.0, type == BondType.CALLABLE)));
            }
            out.add(b.build());
        }
        return out;
    }

    public static void writeCurveCsv(Path path, YieldCurve curve) throws IOException {
        Files.createDirectories(path.getParent());
        StringBuilder sb = new StringBuilder();
        sb.append("tenorYears,zeroRate\n");
        double[] tenors = curve.tenors();
        double[] rates = curve.zeroRates();
        for (int i = 0; i < tenors.length; i++) {
            sb.append(String.format(Locale.ROOT, "%.4f,%.6f%n", tenors[i], rates[i]));
        }
        Files.writeString(path, sb.toString(), StandardCharsets.UTF_8);
    }

    public static YieldCurve loadCurveCsv(Path path) throws IOException {
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        List<Double> tenors = new ArrayList<>();
        List<Double> rates = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || line.startsWith("#") || (i == 0 && line.startsWith("tenor"))) {
                continue;
            }
            String[] cols = line.split(",");
            tenors.add(Double.parseDouble(cols[0].trim()));
            rates.add(Double.parseDouble(cols[1].trim()));
        }
        double[] tArr = tenors.stream().mapToDouble(Double::doubleValue).toArray();
        double[] rArr = rates.stream().mapToDouble(Double::doubleValue).toArray();
        return YieldCurve.fromZeroRates("CSV_CURVE", tArr, rArr, InterpolationMethod.MONOTONE_CUBIC_ZERO);
    }
}
