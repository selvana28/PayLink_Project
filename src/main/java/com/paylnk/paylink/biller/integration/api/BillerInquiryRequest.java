package com.paylnk.paylink.biller.integration.api;

import java.math.BigDecimal;

/**
 * @param subscriberIdentifier meter number, water account number or phone number
 * @param requestedAmount      only for services where the customer chooses the amount (mobile
 *                             top-up); {@code null} for real bills
 */
public record BillerInquiryRequest(String subscriberIdentifier, BigDecimal requestedAmount) {}
