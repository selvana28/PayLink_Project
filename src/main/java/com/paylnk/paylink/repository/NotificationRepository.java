package com.paylnk.paylink.repository;

import com.paylnk.paylink.domain.entity.Notification;
import com.paylnk.paylink.domain.enums.NotificationStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findByAccountIdOrderByCreatedAtDesc(Long accountId);

    List<Notification> findByStatusAndAttemptCountLessThan(NotificationStatus status, Integer maxAttempts);
}