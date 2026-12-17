package com.paylnk.paylink.repository;

import com.paylnk.paylink.domain.entity.ReconciliationRun;
import com.paylnk.paylink.domain.enums.RunStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface ReconciliationRunRepository extends JpaRepository<ReconciliationRun, Long> {

    List<ReconciliationRun> findByRunDate(LocalDate runDate);

    List<ReconciliationRun> findByBillerIdAndRunDate(Long billerId, LocalDate runDate);

    List<ReconciliationRun> findByStatus(RunStatus status);
}