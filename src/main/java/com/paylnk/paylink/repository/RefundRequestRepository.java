package com.paylnk.paylink.repository;

import com.paylnk.paylink.domain.entity.RefundRequest;
import com.paylnk.paylink.domain.enums.RefundStatus;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefundRequestRepository extends JpaRepository<RefundRequest, Long> {
    boolean existsByPaymentIdAndStatus(Long paymentId, RefundStatus status);
}
