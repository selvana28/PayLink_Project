package com.paylnk.paylink.repository;

import com.paylnk.paylink.domain.entity.AccountBlock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.List;

public interface AccountBlockRepository extends JpaRepository<AccountBlock, Long> {

    @Query("""
        SELECT b FROM AccountBlock b
        WHERE b.account.id = :accountId
          AND b.liftedAt IS NULL
          AND (b.expiresAt IS NULL OR b.expiresAt > :now)
        ORDER BY b.createdAt DESC
    """)
    List<AccountBlock> findActiveBlocks(@Param("accountId") Long accountId, @Param("now") Instant now);

    default boolean hasActiveBlock(Long accountId, Instant now) {
        return !findActiveBlocks(accountId, now).isEmpty();
    }
}