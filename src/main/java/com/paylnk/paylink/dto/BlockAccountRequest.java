package com.paylnk.paylink.dto;

import java.time.Instant;

public record BlockAccountRequest(
        Long actorAccountId,
        String reason,
        String note,
        Instant expiresAt
) {}