package com.paylnk.paylink.service;

import java.math.BigDecimal;

public record SettlementRecord(
        String billerReference,
        BigDecimal amount,
        String status) {
}