package com.paylnk.paylink.dto;

import com.paylnk.paylink.domain.enums.BalanceBucket;
import com.paylnk.paylink.domain.enums.LedgerEntryType;
import java.math.BigDecimal;
import java.time.Instant;

public record LedgerEntryResponse(
        Long id,
        Long walletId,
        Long paymentId,
        LedgerEntryType entryType,
        BalanceBucket balanceBucket,
        BigDecimal amount,
        String referenceCode,
        Instant createdAt
) {}