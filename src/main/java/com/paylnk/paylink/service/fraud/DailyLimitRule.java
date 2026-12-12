package com.paylnk.paylink.service.fraud;

import com.paylnk.paylink.domain.enums.VerificationLevel;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.service.SystemConfigService;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
@Order(2)
public class DailyLimitRule implements FraudRuleHandler {

    private final SystemConfigService configService;

    public DailyLimitRule(SystemConfigService configService) {
        this.configService = configService;
    }

    @Override
    public void check(FraudCheckContext context) {
        VerificationLevel level = context.payerAccount().getVerificationLevel();
        String key = (level == VerificationLevel.VERIFIED) ? "DAILY_LIMIT_VERIFIED" : "DAILY_LIMIT_BASIC";
        BigDecimal fallback = (level == VerificationLevel.VERIFIED)
                ? new BigDecimal("50000.00")
                : new BigDecimal("5000.00");

        BigDecimal dailyLimit = configService.getDecimal(key, fallback);
        BigDecimal projectedTotal = context.dailySpentToday().add(context.billAmount());

        if (projectedTotal.compareTo(dailyLimit) > 0) {
            throw new PaylinkException(
                    "DAILY_LIMIT_EXCEEDED",
                    "Daily limit of " + dailyLimit + " EGP exceeded for " + level + " account",
                    HttpStatus.UNPROCESSABLE_CONTENT
            );
        }
    }
}