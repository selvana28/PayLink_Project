package com.paylnk.paylink.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public interface ReconciliationPaymentLookup {

    record PaymentSnapshot(
            Long paymentId,
            String billerReference,
            BigDecimal amount,
            String status) {
    }

    List<PaymentSnapshot> findPaymentsForReconciliation(Long billerId, LocalDate runDate);
}