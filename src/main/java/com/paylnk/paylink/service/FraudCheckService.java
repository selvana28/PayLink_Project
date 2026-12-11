package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.service.fraud.FraudCheckContext;
import com.paylnk.paylink.service.fraud.FraudRuleHandler;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

@Service
public class FraudCheckService {

    private final List<FraudRuleHandler> rules;

    public FraudCheckService(List<FraudRuleHandler> rules) {
        this.rules = rules;
    }

    public void validatePayment(
            Account payerAccount,
            Long walletId,
            BigDecimal billAmount,
            BigDecimal dailySpentToday,
            int attemptsInLast60Seconds
    ) {
        FraudCheckContext context = new FraudCheckContext(
                payerAccount,
                walletId,
                billAmount,
                dailySpentToday != null ? dailySpentToday : BigDecimal.ZERO,
                attemptsInLast60Seconds
        );

        for (FraudRuleHandler rule : rules) {
            rule.check(context);
        }
    }
}