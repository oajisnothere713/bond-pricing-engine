package com.yubi.bondpricing.domain;

import com.yubi.bondpricing.calendar.BusinessDayConvention;
import com.yubi.bondpricing.calendar.HolidayCalendar;
import com.yubi.bondpricing.calendar.SerialDate;
import com.yubi.bondpricing.conventions.DayCountConvention;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Immutable bond term sheet with strict domain validation.
 */
public final class BondSpec {
    private final String bondId;
    private final BondType bondType;
    private final CreditRating creditRating;
    private final BigDecimal faceValue;
    private final double couponRate;
    private final int frequency;
    private final int issueEpochDay;
    private final int maturityEpochDay;
    private final DayCountConvention dayCount;
    private final BusinessDayConvention businessDayConvention;
    private final HolidayCalendar calendar;
    private final StubType stubType;
    private final boolean preserveEom;
    private final int exDividendDays;
    private final double floatingSpread;
    private final double floatingFloor;
    private final double floatingCap;
    private final List<CouponStep> stepSchedule;
    private final List<AmortizationStep> amortizationSchedule;
    private final List<OptionScheduleEntry> optionSchedule;

    private BondSpec(Builder b) {
        this.bondId = Objects.requireNonNull(b.bondId, "bondId").trim();
        if (this.bondId.isEmpty()) {
            throw new IllegalArgumentException("bondId must not be blank");
        }
        this.bondType = Objects.requireNonNull(b.bondType, "bondType");
        this.creditRating = Objects.requireNonNull(b.creditRating, "creditRating");
        this.faceValue = Objects.requireNonNull(b.faceValue, "faceValue");
        if (this.faceValue.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("faceValue must be positive: " + this.faceValue);
        }
        this.couponRate = b.couponRate;
        if (!Double.isFinite(this.couponRate) || this.couponRate < -0.10 || this.couponRate > 1.0) {
            throw new IllegalArgumentException("Invalid couponRate: " + this.couponRate);
        }
        this.frequency = b.frequency;
        if (this.bondType == BondType.ZERO_COUPON) {
            if (this.frequency != 0 && this.frequency != 1 && this.frequency != 2
                    && this.frequency != 4 && this.frequency != 12) {
                throw new IllegalArgumentException("Invalid frequency for zero-coupon bond: " + this.frequency);
            }
        } else if (this.frequency != 1 && this.frequency != 2 && this.frequency != 4 && this.frequency != 12) {
            throw new IllegalArgumentException("Coupon frequency must be 1, 2, 4, or 12, got: " + this.frequency);
        }
        this.issueEpochDay = b.issueEpochDay;
        this.maturityEpochDay = b.maturityEpochDay;
        if (this.maturityEpochDay <= this.issueEpochDay) {
            throw new IllegalArgumentException("maturityDate must be strictly after issueDate");
        }
        this.dayCount = Objects.requireNonNull(b.dayCount, "dayCount");
        this.businessDayConvention = Objects.requireNonNull(b.businessDayConvention, "businessDayConvention");
        this.calendar = Objects.requireNonNull(b.calendar, "calendar");
        this.stubType = Objects.requireNonNull(b.stubType, "stubType");
        this.preserveEom = b.preserveEom;
        this.exDividendDays = b.exDividendDays;
        if (this.exDividendDays < 0 || this.exDividendDays > 90) {
            throw new IllegalArgumentException("exDividendDays must be in [0, 90]: " + this.exDividendDays);
        }
        this.floatingSpread = b.floatingSpread;
        this.floatingFloor = b.floatingFloor;
        this.floatingCap = b.floatingCap;
        if (!Double.isFinite(this.floatingSpread) || !Double.isFinite(this.floatingFloor)
                || !Double.isFinite(this.floatingCap) || this.floatingFloor > this.floatingCap) {
            throw new IllegalArgumentException("Invalid floating rate bounds");
        }

        this.stepSchedule = List.copyOf(b.stepSchedule);
        for (int i = 1; i < this.stepSchedule.size(); i++) {
            if (this.stepSchedule.get(i).effectiveEpochDay() <= this.stepSchedule.get(i - 1).effectiveEpochDay()) {
                throw new IllegalArgumentException("stepSchedule must be strictly increasing");
            }
        }
        if (this.bondType == BondType.STEP_UP && this.stepSchedule.isEmpty()) {
            throw new IllegalArgumentException("STEP_UP bond requires a non-empty stepSchedule");
        }

        this.amortizationSchedule = List.copyOf(b.amortizationSchedule);
        if (!this.amortizationSchedule.isEmpty()) {
            double sum = 0.0;
            for (int i = 0; i < this.amortizationSchedule.size(); i++) {
                AmortizationStep step = this.amortizationSchedule.get(i);
                if (i > 0 && step.paymentEpochDay() <= this.amortizationSchedule.get(i - 1).paymentEpochDay()) {
                    throw new IllegalArgumentException("amortizationSchedule must be strictly increasing");
                }
                sum += step.principalFraction();
            }
            if (Math.abs(sum - 1.0) > 1e-9) {
                throw new IllegalArgumentException("amortizationSchedule fractions must sum to 1.0, got: " + sum);
            }
        } else if (this.bondType == BondType.AMORTIZING) {
            throw new IllegalArgumentException("AMORTIZING bond requires non-empty amortizationSchedule");
        }

        this.optionSchedule = List.copyOf(b.optionSchedule);
        for (int i = 1; i < this.optionSchedule.size(); i++) {
            if (this.optionSchedule.get(i).exerciseEpochDay() <= this.optionSchedule.get(i - 1).exerciseEpochDay()) {
                throw new IllegalArgumentException("optionSchedule must be strictly increasing");
            }
        }
        if ((this.bondType == BondType.CALLABLE || this.bondType == BondType.PUTTABLE)
                && this.optionSchedule.isEmpty()) {
            throw new IllegalArgumentException(this.bondType + " bond requires non-empty optionSchedule");
        }
    }

    public static Builder builder(String bondId) {
        return new Builder(bondId);
    }

    public String bondId() { return bondId; }
    public BondType bondType() { return bondType; }
    public CreditRating creditRating() { return creditRating; }
    public BigDecimal faceValue() { return faceValue; }
    public double couponRate() { return couponRate; }
    public int frequency() { return frequency; }
    public int effectiveYieldFrequency() { return frequency > 0 ? frequency : 2; }
    public int issueEpochDay() { return issueEpochDay; }
    public int maturityEpochDay() { return maturityEpochDay; }
    public DayCountConvention dayCount() { return dayCount; }
    public BusinessDayConvention businessDayConvention() { return businessDayConvention; }
    public HolidayCalendar calendar() { return calendar; }
    public StubType stubType() { return stubType; }
    public boolean preserveEom() { return preserveEom; }
    public int exDividendDays() { return exDividendDays; }
    public double floatingSpread() { return floatingSpread; }
    public double floatingFloor() { return floatingFloor; }
    public double floatingCap() { return floatingCap; }
    public List<CouponStep> stepSchedule() { return stepSchedule; }
    public List<AmortizationStep> amortizationSchedule() { return amortizationSchedule; }
    public List<OptionScheduleEntry> optionSchedule() { return optionSchedule; }

    public static final class Builder {
        private final String bondId;
        private BondType bondType = BondType.FIXED_BULLET;
        private CreditRating creditRating = CreditRating.AAA;
        private BigDecimal faceValue = BigDecimal.valueOf(1000L);
        private double couponRate = 0.08;
        private int frequency = 2;
        private int issueEpochDay = SerialDate.toEpochDay(2024, 1, 15);
        private int maturityEpochDay = SerialDate.toEpochDay(2029, 1, 15);
        private DayCountConvention dayCount = DayCountConvention.ACT_ACT_ICMA;
        private BusinessDayConvention businessDayConvention = BusinessDayConvention.MODIFIED_FOLLOWING;
        private HolidayCalendar calendar = HolidayCalendar.IN_MUMBAI;
        private StubType stubType = StubType.SHORT_FIRST;
        private boolean preserveEom = true;
        private int exDividendDays = 0;
        private double floatingSpread = 0.0;
        private double floatingFloor = 0.0;
        private double floatingCap = 0.25;
        private List<CouponStep> stepSchedule = List.of();
        private List<AmortizationStep> amortizationSchedule = List.of();
        private List<OptionScheduleEntry> optionSchedule = List.of();

        private Builder(String bondId) {
            this.bondId = bondId;
        }

        public Builder bondType(BondType v) { this.bondType = v; return this; }
        public Builder creditRating(CreditRating v) { this.creditRating = v; return this; }
        public Builder faceValue(BigDecimal v) { this.faceValue = v; return this; }
        public Builder faceValue(double v) { this.faceValue = BigDecimal.valueOf(v); return this; }
        public Builder couponRate(double v) { this.couponRate = v; return this; }
        public Builder frequency(int v) { this.frequency = v; return this; }
        public Builder issueDate(int epochDay) { this.issueEpochDay = epochDay; return this; }
        public Builder issueDate(String iso) { this.issueEpochDay = SerialDate.parse(iso); return this; }
        public Builder maturityDate(int epochDay) { this.maturityEpochDay = epochDay; return this; }
        public Builder maturityDate(String iso) { this.maturityEpochDay = SerialDate.parse(iso); return this; }
        public Builder dayCount(DayCountConvention v) { this.dayCount = v; return this; }
        public Builder businessDayConvention(BusinessDayConvention v) { this.businessDayConvention = v; return this; }
        public Builder calendar(HolidayCalendar v) { this.calendar = v; return this; }
        public Builder stubType(StubType v) { this.stubType = v; return this; }
        public Builder preserveEom(boolean v) { this.preserveEom = v; return this; }
        public Builder exDividendDays(int v) { this.exDividendDays = v; return this; }
        public Builder floatingSpread(double v) { this.floatingSpread = v; return this; }
        public Builder floatingFloor(double v) { this.floatingFloor = v; return this; }
        public Builder floatingCap(double v) { this.floatingCap = v; return this; }
        public Builder stepSchedule(List<CouponStep> v) { this.stepSchedule = v; return this; }
        public Builder amortizationSchedule(List<AmortizationStep> v) { this.amortizationSchedule = v; return this; }
        public Builder optionSchedule(List<OptionScheduleEntry> v) { this.optionSchedule = v; return this; }

        public BondSpec build() {
            return new BondSpec(this);
        }
    }
}
