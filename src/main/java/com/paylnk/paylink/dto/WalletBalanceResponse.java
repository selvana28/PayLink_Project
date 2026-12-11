package com.paylnk.paylink.dto;

import com.paylnk.paylink.domain.enums.WalletStatus;
import com.paylnk.paylink.domain.enums.WalletType;
import java.math.BigDecimal;

public record WalletBalanceResponse(
        Long walletId,
        Long accountId,
        WalletType walletType,
        String currency,
        WalletStatus status,
        BigDecimal availableBalance,
        BigDecimal heldBalance
) {}