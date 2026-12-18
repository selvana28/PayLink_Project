package com.paylnk.paylink.repository;

import com.paylnk.paylink.domain.entity.FeeTier;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

// Repository for ordered fee tiers
public interface FeeTierRepository extends JpaRepository<FeeTier, Long> {

    List<FeeTier> findByBillerServiceIdOrderByTierOrderAsc(Long billerServiceId);
}