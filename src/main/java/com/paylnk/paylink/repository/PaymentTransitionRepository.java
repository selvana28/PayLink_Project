package com.paylnk.paylink.repository;

import com.paylnk.paylink.domain.entity.PaymentTransition;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface PaymentTransitionRepository extends JpaRepository<PaymentTransition, Long> {
    List<PaymentTransition> findByPaymentIdOrderByIdAsc(Long paymentId);
}
