package com.paylnk.paylink.dto;

import com.paylnk.paylink.domain.enums.AccountRole;
import com.paylnk.paylink.domain.enums.VerificationLevel;

public record RegisterAccountRequest(
        String fullName,
        String phone,
        String email,
        String password,
        AccountRole role,
        VerificationLevel verificationLevel
) {}