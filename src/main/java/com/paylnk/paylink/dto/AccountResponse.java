package com.paylnk.paylink.dto;

import com.paylnk.paylink.domain.enums.AccountRole;
import com.paylnk.paylink.domain.enums.VerificationLevel;
import java.time.Instant;

public record AccountResponse(
        Long id,
        String fullName,
        String phone,
        String email,
        AccountRole role,
        VerificationLevel verificationLevel,
        boolean blocked,
        Long walletId,
        Instant createdAt
) {}