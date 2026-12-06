package com.yubi.bondpricing.calendar;

import java.util.BitSet;
import java.util.Objects;

/**
 * Immutable O(1) BitSet-backed holiday calendar covering [1970-01-01, 2150-12-31].
 * Thread-safe for lock-free concurrent pricing.
 */
public final class HolidayCalendar {
    private static final int ORIGIN = SerialDate.MIN_EPOCH_DAY;
    private static final int SPAN = SerialDate.MAX_EPOCH_DAY - ORIGIN + 1;

    public static final HolidayCalendar NONE = buildNone();
    public static final HolidayCalendar WEEKENDS_ONLY = buildWeekendsOnly();
    public static final HolidayCalendar IN_MUMBAI = buildInMumbai();
    public static final HolidayCalendar US_NY = buildUsNy();
    public static final HolidayCalendar TARGET = buildTarget();

    private final String name;
    private final boolean weekendsAreHolidays;
    private final BitSet nonBusinessDays;

    private HolidayCalendar(String name, boolean weekendsAreHolidays, BitSet nonBusinessDays) {
        this.name = Objects.requireNonNull(name);
        this.weekendsAreHolidays = weekendsAreHolidays;
        this.nonBusinessDays = nonBusinessDays;
    }

    public String name() {
        return name;
    }

    public boolean isBusinessDay(int epochDay) {
        int idx = epochDay - ORIGIN;
        if (idx >= 0 && idx < SPAN) {
            return !nonBusinessDays.get(idx);
        }
        return !weekendsAreHolidays || !SerialDate.isWeekend(epochDay);
    }

    public int adjust(int epochDay, BusinessDayConvention bdc) {
        if (bdc == BusinessDayConvention.UNADJUSTED || isBusinessDay(epochDay)) {
            return epochDay;
        }
        return switch (bdc) {
            case UNADJUSTED -> epochDay;
            case FOLLOWING -> stepUntilBusinessDay(epochDay, 1);
            case PRECEDING -> stepUntilBusinessDay(epochDay, -1);
            case MODIFIED_FOLLOWING -> {
                int origMonth = SerialDate.monthOf(epochDay);
                int adj = stepUntilBusinessDay(epochDay, 1);
                yield SerialDate.monthOf(adj) == origMonth ? adj : stepUntilBusinessDay(epochDay, -1);
            }
            case MODIFIED_PRECEDING -> {
                int origMonth = SerialDate.monthOf(epochDay);
                int adj = stepUntilBusinessDay(epochDay, -1);
                yield SerialDate.monthOf(adj) == origMonth ? adj : stepUntilBusinessDay(epochDay, 1);
            }
        };
    }

    public int addBusinessDays(int epochDay, int n) {
        if (n == 0) {
            return epochDay;
        }
        int step = n > 0 ? 1 : -1;
        int remaining = Math.abs(n);
        int cur = epochDay;
        while (remaining > 0) {
            cur += step;
            if (isBusinessDay(cur)) {
                remaining--;
            }
        }
        return cur;
    }

    private int stepUntilBusinessDay(int epochDay, int direction) {
        int cur = epochDay + direction;
        int guard = 0;
        while (!isBusinessDay(cur)) {
            cur += direction;
            if (++guard > 366) {
                throw new IllegalStateException("No business day found within 366 days of " + SerialDate.format(epochDay));
            }
        }
        return cur;
    }

    public static HolidayCalendar custom(String name, int[] holidayEpochDays) {
        BitSet bs = createWeekendBitSet();
        if (holidayEpochDays != null) {
            for (int day : holidayEpochDays) {
                markHoliday(bs, day);
            }
        }
        return new HolidayCalendar(name, true, bs);
    }

    public static HolidayCalendar fromName(String name) {
        if (name == null) {
            return IN_MUMBAI;
        }
        return switch (name.trim().toUpperCase().replace('-', '_')) {
            case "NONE" -> NONE;
            case "WEEKENDS_ONLY", "WEEKEND" -> WEEKENDS_ONLY;
            case "IN_MUMBAI", "MUMBAI", "IN", "FIMMDA" -> IN_MUMBAI;
            case "US_NY", "NY", "US", "SIFMA" -> US_NY;
            case "TARGET", "EU", "ECB" -> TARGET;
            default -> throw new IllegalArgumentException("Unknown HolidayCalendar: " + name);
        };
    }

    private static BitSet createWeekendBitSet() {
        BitSet bs = new BitSet(SPAN);
        for (int i = 0; i < SPAN; i++) {
            int day = ORIGIN + i;
            if (SerialDate.isWeekend(day)) {
                bs.set(i);
            }
        }
        return bs;
    }

    private static void markHoliday(BitSet bs, int epochDay) {
        int idx = epochDay - ORIGIN;
        if (idx >= 0 && idx < SPAN) {
            bs.set(idx);
        }
    }

    private static void markObservedUsHoliday(BitSet bs, int year, int month, int day) {
        int d = SerialDate.toEpochDay(year, month, day);
        int dow = SerialDate.dayOfWeek(d);
        if (dow == 6) {
            markHoliday(bs, d - 1);
        } else if (dow == 7) {
            markHoliday(bs, d + 1);
        } else {
            markHoliday(bs, d);
        }
    }

    private static int nthWeekdayOfMonth(int year, int month, int targetDow, int nth) {
        int first = SerialDate.toEpochDay(year, month, 1);
        int firstDow = SerialDate.dayOfWeek(first);
        int offset = Math.floorMod(targetDow - firstDow, 7);
        return first + offset + (nth - 1) * 7;
    }

    private static int lastWeekdayOfMonth(int year, int month, int targetDow) {
        int last = SerialDate.toEpochDay(year, month, SerialDate.daysInMonth(year, month));
        int lastDow = SerialDate.dayOfWeek(last);
        int offset = Math.floorMod(lastDow - targetDow, 7);
        return last - offset;
    }

    /**
     * Anonymous Gregorian Computus for Western Easter Sunday (valid 1970-2150).
     */
    private static int easterSunday(int year) {
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = ((h + l - 7 * m + 114) % 31) + 1;
        return SerialDate.toEpochDay(year, month, day);
    }

    private static HolidayCalendar buildNone() {
        return new HolidayCalendar("NONE", false, new BitSet(SPAN));
    }

    private static HolidayCalendar buildWeekendsOnly() {
        return new HolidayCalendar("WEEKENDS_ONLY", true, createWeekendBitSet());
    }

    private static HolidayCalendar buildInMumbai() {
        BitSet bs = createWeekendBitSet();
        for (int y = SerialDate.MIN_YEAR; y <= SerialDate.MAX_YEAR; y++) {
            // Fixed Indian national & FIMMDA settlement holidays
            markHoliday(bs, SerialDate.toEpochDay(y, 1, 26));  // Republic Day
            markHoliday(bs, SerialDate.toEpochDay(y, 4, 1));   // Annual Bank Closing
            markHoliday(bs, SerialDate.toEpochDay(y, 4, 14));  // Dr. Ambedkar Jayanti
            markHoliday(bs, SerialDate.toEpochDay(y, 5, 1));   // Maharashtra Day
            markHoliday(bs, SerialDate.toEpochDay(y, 8, 15));  // Independence Day
            markHoliday(bs, SerialDate.toEpochDay(y, 10, 2));  // Gandhi Jayanti
            markHoliday(bs, SerialDate.toEpochDay(y, 12, 25)); // Christmas Day
            int easter = easterSunday(y);
            markHoliday(bs, easter - 2); // Good Friday
        }
        // Selected lunar/solar Mumbai debt-market holidays across 2024-2028
        String[] extraMumbai = {
            "2024-03-25", "2024-04-11", "2024-05-23", "2024-06-17", "2024-07-17", "2024-11-01", "2024-11-15",
            "2025-02-26", "2025-03-14", "2025-03-31", "2025-08-27", "2025-10-21", "2025-11-05",
            "2026-03-04", "2026-03-20", "2026-05-27", "2026-06-26", "2026-09-14", "2026-10-20", "2026-11-09", "2026-11-24",
            "2027-03-10", "2027-03-22", "2027-05-20", "2027-09-04", "2027-10-29", "2027-11-14",
            "2028-02-28", "2028-03-11", "2028-05-08", "2028-10-17", "2028-11-02"
        };
        for (String iso : extraMumbai) {
            markHoliday(bs, SerialDate.parse(iso));
        }
        return new HolidayCalendar("IN_MUMBAI", true, bs);
    }

    private static HolidayCalendar buildUsNy() {
        BitSet bs = createWeekendBitSet();
        for (int y = SerialDate.MIN_YEAR; y <= SerialDate.MAX_YEAR; y++) {
            markObservedUsHoliday(bs, y, 1, 1);   // New Year's Day
            markHoliday(bs, nthWeekdayOfMonth(y, 1, 1, 3)); // MLK Jr. Day
            markHoliday(bs, nthWeekdayOfMonth(y, 2, 1, 3)); // Presidents' Day
            markHoliday(bs, easterSunday(y) - 2);           // Good Friday (SIFMA)
            markHoliday(bs, lastWeekdayOfMonth(y, 5, 1));   // Memorial Day
            if (y >= 2021) {
                markObservedUsHoliday(bs, y, 6, 19);        // Juneteenth
            }
            markObservedUsHoliday(bs, y, 7, 4);             // Independence Day
            markHoliday(bs, nthWeekdayOfMonth(y, 9, 1, 1)); // Labor Day
            markHoliday(bs, nthWeekdayOfMonth(y, 10, 1, 2));// Columbus Day
            markObservedUsHoliday(bs, y, 11, 11);           // Veterans Day
            markHoliday(bs, nthWeekdayOfMonth(y, 11, 4, 4));// Thanksgiving
            markObservedUsHoliday(bs, y, 12, 25);           // Christmas Day
        }
        return new HolidayCalendar("US_NY", true, bs);
    }

    private static HolidayCalendar buildTarget() {
        BitSet bs = createWeekendBitSet();
        for (int y = SerialDate.MIN_YEAR; y <= SerialDate.MAX_YEAR; y++) {
            markHoliday(bs, SerialDate.toEpochDay(y, 1, 1));  // New Year's Day
            int easter = easterSunday(y);
            markHoliday(bs, easter - 2);                      // Good Friday
            markHoliday(bs, easter + 1);                      // Easter Monday
            markHoliday(bs, SerialDate.toEpochDay(y, 5, 1));  // Labour Day
            markHoliday(bs, SerialDate.toEpochDay(y, 12, 25)); // Christmas Day
            markHoliday(bs, SerialDate.toEpochDay(y, 12, 26)); // Boxing Day
        }
        return new HolidayCalendar("TARGET", true, bs);
    }
}
