package com.yubi.bondpricing.domain;

public enum StubType {
    SHORT_FIRST,
    LONG_FIRST,
    SHORT_LAST,
    LONG_LAST;

    public boolean isBackward() {
        return this == SHORT_FIRST || this == LONG_FIRST;
    }

    public boolean isLong() {
        return this == LONG_FIRST || this == LONG_LAST;
    }

    public static StubType fromString(String raw) {
        if (raw == null) {
            return SHORT_FIRST;
        }
        return valueOf(raw.trim().toUpperCase().replace('-', '_').replace(' ', '_'));
    }
}
