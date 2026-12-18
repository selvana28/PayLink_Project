package com.paylnk.paylink.dto;

import com.paylnk.paylink.service.SettlementRecord;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.util.List;

public record ReconciliationRunRequest(
        @NotNull Long billerId,
        LocalDate runDate,
        String fileName,
        List<SettlementRecord> records,
        String csvContent
) {}
