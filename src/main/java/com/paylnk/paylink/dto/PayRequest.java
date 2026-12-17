package com.paylnk.paylink.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Pay a bill. payerAccountId = the CUSTOMER whose wallet is debited.
 * agentAccountId = the Agent paying on behalf of that customer (null for self-service);
 * the agent funds nothing and only earns the commission.
 * fields = extra subscriber fields the biller service requires (requiredFieldsJson).
 */
public record PayRequest(
        @NotNull Long billerServiceId,
        @NotBlank String subscriberIdentifier,
        @NotNull @Positive BigDecimal amount,
        @NotBlank String idempotencyKey,
        @NotNull Long payerAccountId,
        Long agentAccountId,
        Map<String, String> fields
) {
}
