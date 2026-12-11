package com.paylnk.paylink.repository;

import com.paylnk.paylink.domain.entity.LedgerEntry;
import com.paylnk.paylink.domain.enums.BalanceBucket;
import com.paylnk.paylink.domain.enums.LedgerEntryType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.util.List;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    @Query("""
        SELECT COALESCE(SUM(l.amount), 0)
        FROM LedgerEntry l
        WHERE l.wallet.id = :walletId
          AND l.balanceBucket = :bucket
    """)
    BigDecimal calculateBalance(@Param("walletId") Long walletId, @Param("bucket") BalanceBucket bucket);

    boolean existsByWalletIdAndIdempotencyKeyAndBalanceBucket(
            Long walletId,
            String idempotencyKey,
            BalanceBucket balanceBucket
    );

    boolean existsByPaymentIdAndEntryType(Long paymentId, LedgerEntryType entryType);

    List<LedgerEntry> findByReferenceCodeOrderByIdAsc(String referenceCode);

    List<LedgerEntry> findByPaymentIdOrderByIdAsc(Long paymentId);

    Page<LedgerEntry> findByWalletIdOrderByCreatedAtDesc(Long walletId, Pageable pageable);
}