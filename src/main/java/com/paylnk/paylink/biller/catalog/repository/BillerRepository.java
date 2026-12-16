package com.paylnk.paylink.biller.catalog.repository;

import com.paylnk.paylink.biller.catalog.domain.Biller;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface BillerRepository extends JpaRepository<Biller, Long> {

    Optional<Biller> findByCode(String code);

    boolean existsByCode(String code);

    List<Biller> findAllByOrderByNameAsc();

    @Query("""
        SELECT b FROM Biller b
        WHERE b.id <> :excludedId
          AND b.promoFeeZero = true
          AND b.promoEndAt > :now
    """)
    List<Biller> findOtherPromotionsNotEnded(@Param("excludedId") Long excludedId, @Param("now") Instant now);
}