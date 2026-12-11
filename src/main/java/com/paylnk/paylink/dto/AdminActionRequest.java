package com.paylnk.paylink.dto;

public record AdminActionRequest(
        Long actorAccountId,
        String reason
) {}