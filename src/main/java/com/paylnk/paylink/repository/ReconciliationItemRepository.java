package com.paylnk.paylink.repository;

import com.paylnk.paylink.domain.entity.ReconciliationItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReconciliationItemRepository extends JpaRepository<ReconciliationItem, Long> {

    List<ReconciliationItem> findByRunId(Long runId);

    List<ReconciliationItem> findByRunIdAndResolved(Long runId, Boolean resolved);
}