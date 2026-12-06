package com.yubi.bondpricing.calendar;

/**
 * Allocation-free O(1) civil-date arithmetic using epoch days (1970-01-01 = 0)
 * based on Howard Hinnant's civil-from-days / days-from-civil algorithms.
 */
public final class SerialDate {
    private static final int[] DAYS_IN_MONTH = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};

    public static final int MIN_YEAR = 1970;
    public static final int MAX_YEAR = 2150;
    public static final int MIN_EPOCH_DAY = toEpochDay(MIN_YEAR, 1, 1);
    public static final int MAX_EPOCH_DAY = toEpochDay(MAX_YEAR, 12, 31);

    private SerialDate() {}

    public record DateParts(int year, int month, int day) {
        @Override
        public String toString() {
            return format(toEpochDay(year, month, day));
        }
    }

    public static boolean isLeapYear(int year) {
        return (year & 3) == 0 && (year % 100 != 0 || year % 400 == 0);
    }

    public static int daysInMonth(int year, int month) {
        if (month < 1 || month > 12) {
            throw new IllegalArgumentException("Invalid month: " + month);
        }
        if (month == 2 && isLeapYear(year)) {
            return 29;
        }
        return DAYS_IN_MONTH[month - 1];
    }

    public static int daysInYear(int year) {
        return isLeapYear(year) ? 366 : 365;
    }

    public static int toEpochDay(int year, int month, int day) {
        if (month < 1 || month > 12) {
            throw new IllegalArgumentException("Invalid month: " + month);
        }
        int dim = daysInMonth(year, month);
        if (day < 1 || day > dim) {
            throw new IllegalArgumentException("Invalid date: " + year + "-" + month + "-" + day);
        }
        int y = year - (month <= 2 ? 1 : 0);
        int era = (y >= 0 ? y : y - 399) / 400;
        int yoe = y - era * 400;
        int doy = (153 * (month + (month > 2 ? -3 : 9)) + 2) / 5 + day - 1;
        int doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
        return era * 146097 + doe - 719468;
    }

    public static DateParts fromEpochDay(int epochDay) {
        long z = (long) epochDay + 719468L;
        long era = (z >= 0 ? z : z - 146096L) / 146097L;
        long doe = z - era * 146097L;
        long yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L;
        long y = yoe + era * 400L;
        long doy = doe - (365L * yoe + yoe / 4L - yoe / 100L);
        long mp = (5L * doy + 2L) / 153L;
        int d = (int) (doy - (153L * mp + 2L) / 5L + 1L);
        int m = (int) (mp + (mp < 10L ? 3L : -9L));
        int yr = (int) (y + (m <= 2 ? 1L : 0L));
        return new DateParts(yr, m, d);
    }

    public static int yearOf(int epochDay) {
        return fromEpochDay(epochDay).year();
    }

    public static int monthOf(int epochDay) {
        return fromEpochDay(epochDay).month();
    }

    public static int dayOf(int epochDay) {
        return fromEpochDay(epochDay).day();
    }

    /**
     * ISO-8601 day of week: Monday = 1 .. Sunday = 7. (1970-01-01 was Thursday = 4).
     */
    public static int dayOfWeek(int epochDay) {
        int mod = Math.floorMod(epochDay + 3, 7);
        return mod + 1;
    }

    public static boolean isWeekend(int epochDay) {
        int dow = dayOfWeek(epochDay);
        return dow == 6 || dow == 7;
    }

    public static boolean isEndOfMonth(int epochDay) {
        DateParts p = fromEpochDay(epochDay);
        return p.day() == daysInMonth(p.year(), p.month());
    }

    /**
     * Adds signed months, clamping day to month length and optionally preserving EOM.
     */
    public static int addMonths(int epochDay, int months, boolean preserveEom) {
        DateParts p = fromEpochDay(epochDay);
        boolean wasEom = p.day() == daysInMonth(p.year(), p.month());
        int totalMonths = p.year() * 12 + (p.month() - 1) + months;
        int newYear = Math.floorDiv(totalMonths, 12);
        int newMonth = Math.floorMod(totalMonths, 12) + 1;
        int maxDay = daysInMonth(newYear, newMonth);
        int newDay = (preserveEom && wasEom) ? maxDay : Math.min(p.day(), maxDay);
        return toEpochDay(newYear, newMonth, newDay);
    }

    public static int parse(String isoDate) {
        if (isoDate == null) {
            throw new IllegalArgumentException("Date string must not be null");
        }
        String s = isoDate.trim();
        if (s.length() != 10 || s.charAt(4) != '-' || s.charAt(7) != '-') {
            throw new IllegalArgumentException("Expected YYYY-MM-DD date, got: " + isoDate);
        }
        int y = parseDigits(s, 0, 4);
        int m = parseDigits(s, 5, 7);
        int d = parseDigits(s, 8, 10);
        return toEpochDay(y, m, d);
    }

    private static int parseDigits(String s, int start, int end) {
        int val = 0;
        for (int i = start; i < end; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                throw new IllegalArgumentException("Invalid ISO date: " + s);
            }
            val = val * 10 + (c - '0');
        }
        return val;
    }

    public static String format(int epochDay) {
        DateParts p = fromEpochDay(epochDay);
        char[] buf = new char[10];
        int y = p.year();
        buf[0] = (char) ('0' + (y / 1000) % 10);
        buf[1] = (char) ('0' + (y / 100) % 10);
        buf[2] = (char) ('0' + (y / 10) % 10);
        buf[3] = (char) ('0' + y % 10);
        buf[4] = '-';
        buf[5] = (char) ('0' + (p.month() / 10));
        buf[6] = (char) ('0' + (p.month() % 10));
        buf[7] = '-';
        buf[8] = (char) ('0' + (p.day() / 10));
        buf[9] = (char) ('0' + (p.day() % 10));
        return new String(buf);
    }
}
