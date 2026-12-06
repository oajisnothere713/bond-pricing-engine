package com.yubi.bondpricing.calendar;

/**
 * Standard ISDA / FIMMDA business-day adjustment conventions.
 */
public enum BusinessDayConvention {
    UNADJUSTED,
    FOLLOWING,
    MODIFIED_FOLLOWING,
    PRECEDING,
    MODIFIED_PRECEDING;

    public static BusinessDayConvention fromString(String raw) {
        if (raw == null) {
            return MODIFIED_FOLLOWING;
        }
        String norm = raw.trim().toUpperCase().replace('-', '_').replace(' ', '_');
        return switch (norm) {
            case "UNADJUSTED", "NONE" -> UNADJUSTED;
            case "FOLLOWING", "F" -> FOLLOWING;
            case "MODIFIED_FOLLOWING", "MODFOLLOWING", "MF" -> MODIFIED_FOLLOWING;
            case "PRECEDING", "P" -> PRECEDING;
            case "MODIFIED_PRECEDING", "MODPRECEDING", "MP" -> MODIFIED_PRECEDING;
            default -> throw new IllegalArgumentException("Unknown BusinessDayConvention: " + raw);
        };
    }
}
