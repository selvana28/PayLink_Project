package com.paylnk.paylink.biller.catalog.repository;

import com.paylnk.paylink.biller.catalog.domain.BillerService;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BillerServiceRepository extends JpaRepository<BillerService, Long> {

    @Query("SELECT s FROM BillerService s JOIN FETCH s.biller WHERE s.id = :id")
    Optional<BillerService> findWithBillerById(@Param("id") Long id);

    @Query("SELECT s FROM BillerService s JOIN FETCH s.biller b WHERE s.active = true AND b.active = true ORDER BY b.name, s.name")
    List<BillerService> findAllActiveWithActiveBiller();

    List<BillerService> findByBillerIdOrderByNameAsc(Long billerId);
}