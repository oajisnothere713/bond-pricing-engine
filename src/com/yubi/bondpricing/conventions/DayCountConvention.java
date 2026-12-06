package com.yubi.bondpricing.conventions;

import com.yubi.bondpricing.calendar.SerialDate;

/**
 * Six standard fixed-income day-count conventions implemented with exact ISDA/ICMA semantics.
 */
public enum DayCountConvention {
    ACT_ACT_ICMA,
    ACT_ACT_ISDA,
    ACT_365_FIXED,
    ACT_360,
    THIRTY_360_US,
    THIRTY_E_360;

    public double yearFraction(int startDay, int endDay) {
        return yearFraction(startDay, endDay, startDay, endDay, 2);
    }

    public double yearFraction(int startDay, int endDay, int refStartDay, int refEndDay, int frequency) {
        if (endDay == startDay) {
            return 0.0;
        }
        if (endDay < startDay) {
            return -yearFraction(endDay, startDay, refStartDay, refEndDay, frequency);
        }
        return switch (this) {
            case ACT_365_FIXED -> (endDay - startDay) / 365.0;
            case ACT_360 -> (endDay - startDay) / 360.0;
            case ACT_ACT_ISDA -> computeActActIsda(startDay, endDay);
            case ACT_ACT_ICMA -> computeActActIcma(startDay, endDay, refStartDay, refEndDay, frequency);
            case THIRTY_360_US -> computeThirty360Us(startDay, endDay);
            case THIRTY_E_360 -> computeThirtyE360(startDay, endDay);
        };
    }

    private static double computeActActIsda(int startDay, int endDay) {
        int y1 = SerialDate.yearOf(startDay);
        int y2 = SerialDate.yearOf(endDay);
        if (y1 == y2) {
            return (endDay - startDay) / (double) SerialDate.daysInYear(y1);
        }
        double total = 0.0;
        int jan1Next = SerialDate.toEpochDay(y1 + 1, 1, 1);
        total += (jan1Next - startDay) / (double) SerialDate.daysInYear(y1);
        for (int y = y1 + 1; y < y2; y++) {
            total += 1.0;
        }
        int jan1End = SerialDate.toEpochDay(y2, 1, 1);
        total += (endDay - jan1End) / (double) SerialDate.daysInYear(y2);
        return total;
    }

    /**
     * ICMA Rule 251: handles regular periods, short stubs (refPeriod > [start, end]),
     * and long stubs (splitting [start, end] across quasi-coupon reference periods).
     */
    private static double computeActActIcma(
            int startDay, int endDay, int refStartDay, int refEndDay, int frequency) {
        int freq = frequency > 0 ? frequency : 2;
        if (refEndDay <= refStartDay) {
            return (endDay - startDay) / 365.0;
        }
        // Regular period or short stub: [startDay, endDay] fits inside [refStartDay, refEndDay]
        if (startDay >= refStartDay && endDay <= refEndDay) {
            return (double) (endDay - startDay) / (freq * (double) (refEndDay - refStartDay));
        }

        // General multi-period / long-stub ICMA splitting along quasi-coupon step
        int monthsPerPeriod = 12 / freq;
        if (12 % freq != 0) {
            return (double) (endDay - startDay) / (freq * (double) (refEndDay - refStartDay));
        }

        boolean preserveEom = SerialDate.isEndOfMonth(refEndDay);
        double sum = 0.0;
        int curStart = startDay;
        int newRefStart = refStartDay;
        int newRefEnd = refEndDay;

        // If startDay precedes initial refStartDay, step backward to locate containing quasi-period
        while (curStart < newRefStart) {
            newRefEnd = newRefStart;
            newRefStart = SerialDate.addMonths(newRefStart, -monthsPerPeriod, preserveEom);
        }

        while (curStart < endDay) {
            while (curStart >= newRefEnd) {
                newRefStart = newRefEnd;
                newRefEnd = SerialDate.addMonths(newRefStart, monthsPerPeriod, preserveEom);
            }
            int curEnd = Math.min(endDay, newRefEnd);
            if (curEnd > curStart && newRefEnd > newRefStart) {
                sum += (double) (curEnd - curStart) / (freq * (double) (newRefEnd - newRefStart));
            }
            curStart = curEnd;
        }
        return sum;
    }

    /**
     * ISDA 2006 / NASD 30/360 US Bond Basis (including Feb EOM conventions).
     */
    private static double computeThirty360Us(int startDay, int endDay) {
        SerialDate.DateParts p1 = SerialDate.fromEpochDay(startDay);
        SerialDate.DateParts p2 = SerialDate.fromEpochDay(endDay);
        int y1 = p1.year(), m1 = p1.month(), d1 = p1.day();
        int y2 = p2.year(), m2 = p2.month(), d2 = p2.day();

        boolean eomFeb1 = (m1 == 2) && (d1 == SerialDate.daysInMonth(y1, 2));
        boolean eomFeb2 = (m2 == 2) && (d2 == SerialDate.daysInMonth(y2, 2));

        if (eomFeb1 && eomFeb2) {
            d2 = 30;
        }
        if (eomFeb1 || d1 == 31) {
            d1 = 30;
        }
        if (d2 == 31 && (d1 == 30 || d1 == 31)) {
            d2 = 30;
        }

        int days360 = 360 * (y2 - y1) + 30 * (m2 - m1) + (d2 - d1);
        return days360 / 360.0;
    }

    /**
     * Eurobond 30E/360: both d1=31 and d2=31 clamp independently to 30.
     */
    private static double computeThirtyE360(int startDay, int endDay) {
        SerialDate.DateParts p1 = SerialDate.fromEpochDay(startDay);
        SerialDate.DateParts p2 = SerialDate.fromEpochDay(endDay);
        int d1 = Math.min(p1.day(), 30);
        int d2 = Math.min(p2.day(), 30);
        int days360 = 360 * (p2.year() - p1.year()) + 30 * (p2.month() - p1.month()) + (d2 - d1);
        return days360 / 360.0;
    }

    public static DayCountConvention fromString(String raw) {
        if (raw == null) {
            return ACT_ACT_ICMA;
        }
        String norm = raw.trim().toUpperCase().replace('/', '_').replace('-', '_').replace(' ', '_');
        return switch (norm) {
            case "ACT_ACT_ICMA", "ACT_ACT", "ICMA" -> ACT_ACT_ICMA;
            case "ACT_ACT_ISDA", "ISDA" -> ACT_ACT_ISDA;
            case "ACT_365_FIXED", "ACT_365F", "ACT_365" -> ACT_365_FIXED;
            case "ACT_360" -> ACT_360;
            case "THIRTY_360_US", "30_360_US", "30_360", "30U_360" -> THIRTY_360_US;
            case "THIRTY_E_360", "30E_360", "30_360_EU" -> THIRTY_E_360;
            default -> throw new IllegalArgumentException("Unknown DayCountConvention: " + raw);
        };
    }
}
