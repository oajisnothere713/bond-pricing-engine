package com.yubi.bondpricing.domain;

public record OptionScheduleEntry(int exerciseEpochDay, double strikePricePer100, boolean isCall) {
    public OptionScheduleEntry {
        if (!Double.isFinite(strikePricePer100) || strikePricePer100 <= 0.0) {
            throw new IllegalArgumentException("Invalid strikePricePer100: " + strikePricePer100);
        }
    }
}
