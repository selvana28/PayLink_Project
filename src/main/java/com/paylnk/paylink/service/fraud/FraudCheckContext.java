package com.paylnk.paylink.service.fraud;

import com.paylnk.paylink.domain.entity.Account;
import java.math.BigDecimal;

public record FraudCheckContext(
        Account payerAccount,
        Long walletId,
        BigDecimal billAmount,
        BigDecimal dailySpentToday,
        int attemptsInWindow
) {}