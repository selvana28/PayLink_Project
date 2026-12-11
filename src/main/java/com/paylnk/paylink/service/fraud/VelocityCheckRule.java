package com.paylnk.paylink.service.fraud;

import com.paylnk.paylink.domain.enums.BlockReasonType;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.service.AccountService;
import com.paylnk.paylink.service.SystemConfigService;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Component
@Order(3)
public class VelocityCheckRule implements FraudRuleHandler {

    private final SystemConfigService configService;
    private final AccountService accountService;

    public VelocityCheckRule(SystemConfigService configService, AccountService accountService) {
        this.configService = configService;
        this.accountService = accountService;
    }

    @Override
    public void check(FraudCheckContext context) {
        int maxAttempts = configService.getInt("VELOCITY_MAX_ATTEMPTS", 5);
        int windowSeconds = configService.getInt("VELOCITY_WINDOW_SECONDS", 60);

        if (context.attemptsInWindow() >= maxAttempts) {
            // Auto-block account with VELOCITY reason (blockedByAccount = null, expires in 15 mins)
            accountService.blockAccount(
                    context.payerAccount().getId(),
                    null,
                    BlockReasonType.VELOCITY,
                    "Velocity limit breached: more than " + maxAttempts + " attempts in " + windowSeconds + "s",
                    "Automatic security block triggered by Fraud Engine",
                    Instant.now().plus(15, ChronoUnit.MINUTES)
            );

            throw new PaylinkException(
                    "VELOCITY_LIMIT_EXCEEDED",
                    "Too many payment attempts in " + windowSeconds + " seconds. Account temporarily blocked.",
                    HttpStatus.TOO_MANY_REQUESTS
            );
        }
    }
}