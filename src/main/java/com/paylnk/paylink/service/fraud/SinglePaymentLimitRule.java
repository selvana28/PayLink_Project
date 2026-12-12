package com.paylnk.paylink.service.fraud;

import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.service.SystemConfigService;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
@Order(1)
public class SinglePaymentLimitRule implements FraudRuleHandler {

    private final SystemConfigService configService;

    public SinglePaymentLimitRule(SystemConfigService configService) {
        this.configService = configService;
    }

    @Override
    public void check(FraudCheckContext context) {
        BigDecimal min = configService.getDecimal("SINGLE_PAYMENT_MIN", new BigDecimal("5.00"));
        BigDecimal max = configService.getDecimal("SINGLE_PAYMENT_MAX", new BigDecimal("10000.00"));
        BigDecimal amount = context.billAmount();

        if (amount == null || amount.compareTo(min) < 0 || amount.compareTo(max) > 0) {
            throw new PaylinkException(
                    "SINGLE_PAYMENT_LIMIT_EXCEEDED",
                    "Bill amount " + amount + " is outside allowed range [" + min + " - " + max + "] EGP",
                    HttpStatus.UNPROCESSABLE_CONTENT
            );
        }
    }
}