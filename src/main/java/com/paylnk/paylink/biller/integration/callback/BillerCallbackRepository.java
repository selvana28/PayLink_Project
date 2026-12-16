package com.paylnk.paylink.biller.integration.callback;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface BillerCallbackRepository extends JpaRepository<BillerCallbackRecord, Long> {

    /**
     * Atomically records the callback if it is the first for this (biller, reference).
     * Returns 1 for the first callback and 0 for a duplicate. Two simultaneous callbacks cannot
     * both return 1: the unique constraint makes the second statement wait and then do nothing.
     */
    @Modifying
    @Query(value = """
        INSERT INTO biller_callbacks (biller_code, payment_reference, status, biller_transaction_id, raw_payload)
        VALUES (:billerCode, :paymentReference, :status, :billerTransactionId, :rawPayload)
        ON CONFLICT (biller_code, payment_reference) DO NOTHING
    """, nativeQuery = true)
    int insertIfFirst(@Param("billerCode") String billerCode,
                      @Param("paymentReference") String paymentReference,
                      @Param("status") String status,
                      @Param("billerTransactionId") String billerTransactionId,
                      @Param("rawPayload") String rawPayload);

    Optional<BillerCallbackRecord> findByBillerCodeAndPaymentReference(String billerCode, String paymentReference);
}