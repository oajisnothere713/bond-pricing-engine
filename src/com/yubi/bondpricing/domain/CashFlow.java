package com.yubi.bondpricing.domain;

import java.math.BigDecimal;

public record CashFlow(
        int accrualStartDay,
        int accrualEndDay,
        int refStartDay,
        int refEndDay,
        int paymentDay,
        BigDecimal couponAmount,
        BigDecimal principalAmount,
        BigDecimal remainingNotional,
        double accrualFactor
) {
    public BigDecimal totalAmount() {
        return couponAmount.add(principalAmount);
    }
}
