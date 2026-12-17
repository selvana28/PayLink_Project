package com.paylnk.paylink.repository;

import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

    Optional<Payment> findByCustomerWalletIdAndIdempotencyKey(Long customerWalletId, String idempotencyKey);

    Optional<Payment> findByPaymentReference(String paymentReference);

    // ---------------------------------------------------------------- locking

    /**
     * SELECT ... FOR UPDATE. Call this FIRST in a transaction: if the same row was already loaded
     * earlier in that transaction, Hibernate returns the cached (possibly stale) object.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id = :id")
    Optional<Payment> lockById(@Param("id") Long id);

    /** Retry job (diagram 04): UNKNOWN payments that are due, skipping rows another worker holds. */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = """
            SELECT * FROM payments
            WHERE status = 'UNKNOWN' AND next_retry_at <= :now AND retry_count < :maxRetries
            ORDER BY next_retry_at
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<Payment> lockDueForRetry(@Param("now") Instant now, @Param("maxRetries") int maxRetries,
                                  @Param("batchSize") int batchSize);

    /** Recovery sweeper (diagram 04): stale payments in one of the four "stuck" states. */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(value = """
            SELECT * FROM payments
            WHERE status IN ('INITIATED', 'FUNDS_HELD', 'SENT_TO_BILLER', 'FAILED')
              AND updated_at < :cutoff
            ORDER BY updated_at
            LIMIT :batchSize
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<Payment> lockStale(@Param("cutoff") Instant cutoff, @Param("batchSize") int batchSize);

    // ------------------------------------------------- fraud-check inputs (diagram 04, TX2)

    /** Daily limit: SUM(bill_amount) of today's payments in the given statuses, excluding the current row. */
    @Query("""
            SELECT COALESCE(SUM(p.billAmount), 0)
            FROM Payment p
            WHERE p.customerWalletId = :walletId
              AND p.id <> :excludeId
              AND p.createdAt >= :from AND p.createdAt < :to
              AND p.status IN :statuses
            """)
    BigDecimal sumBillAmount(@Param("walletId") Long walletId, @Param("excludeId") Long excludeId,
                             @Param("from") Instant from, @Param("to") Instant to,
                             @Param("statuses") Collection<PaymentStatus> statuses);

    /** Velocity: ALL earlier attempts of the wallet since :since (any status), excluding the current row. */
    @Query("""
            SELECT COUNT(p)
            FROM Payment p
            WHERE p.customerWalletId = :walletId
              AND p.id <> :excludeId
              AND p.createdAt >= :since
            """)
    long countAttemptsSince(@Param("walletId") Long walletId, @Param("excludeId") Long excludeId,
                            @Param("since") Instant since);

    // --------------------------------------------- guarded status updates (rule 1)
    // Each returns the number of rows updated. 0 means another thread moved the payment first.
    // clearAutomatically: the persistence context must not keep a stale status after a bulk update.

    @Transactional(propagation = Propagation.MANDATORY)
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE Payment p SET p.status = :to, p.updatedAt = :now
            WHERE p.id = :id AND p.status = :from
            """)
    int transition(@Param("id") Long id, @Param("from") PaymentStatus from,
                   @Param("to") PaymentStatus to, @Param("now") Instant now);

    /** REJECTED (TX3) and FAILED (TX6): also stores the reason and ends any retry schedule. */
    @Transactional(propagation = Propagation.MANDATORY)
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE Payment p SET p.status = :to, p.failureReason = :reason,
                   p.nextRetryAt = null, p.updatedAt = :now
            WHERE p.id = :id AND p.status = :from
            """)
    int transitionWithReason(@Param("id") Long id, @Param("from") PaymentStatus from,
                             @Param("to") PaymentStatus to, @Param("reason") String reason,
                             @Param("now") Instant now);

    /** COMPLETED (TX5): stores the biller receipt. */
    @Transactional(propagation = Propagation.MANDATORY)
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE Payment p SET p.status = :to, p.receiptReference = :receipt,
                   p.nextRetryAt = null, p.updatedAt = :now
            WHERE p.id = :id AND p.status = :from
            """)
    int transitionToCompleted(@Param("id") Long id, @Param("from") PaymentStatus from,
                              @Param("to") PaymentStatus to, @Param("receipt") String receipt,
                              @Param("now") Instant now);

    /** UNKNOWN (TX7): resets the retry counter and schedules the first retry. */
    @Transactional(propagation = Propagation.MANDATORY)
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE Payment p SET p.status = :to, p.retryCount = 0,
                   p.nextRetryAt = :nextRetryAt, p.updatedAt = :now
            WHERE p.id = :id AND p.status = :from
            """)
    int transitionToUnknown(@Param("id") Long id, @Param("from") PaymentStatus from,
                            @Param("to") PaymentStatus to, @Param("nextRetryAt") Instant nextRetryAt,
                            @Param("now") Instant now);

    /** Retry bookkeeping while the payment stays UNKNOWN. The expected count makes it race-safe. */
    @Transactional(propagation = Propagation.MANDATORY)
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE Payment p SET p.retryCount = :newCount, p.nextRetryAt = :nextRetryAt, p.updatedAt = :now
            WHERE p.id = :id AND p.status = com.paylnk.paylink.domain.enums.PaymentStatus.UNKNOWN
              AND p.retryCount = :expectedCount
            """)
    int bumpRetry(@Param("id") Long id, @Param("expectedCount") int expectedCount,
                  @Param("newCount") int newCount, @Param("nextRetryAt") Instant nextRetryAt,
                  @Param("now") Instant now);
}
