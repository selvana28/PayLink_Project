package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.AuditLog;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.repository.AuditLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    public AuditService(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void log(
            Account actorAccount,
            ActorType actorType,
            String action,
            String entityType,
            String entityId,
            String reason,
            String oldValue,
            String newValue,
            String detailsJson
    ) {
        AuditLog log = new AuditLog();
        log.setActorAccount(actorAccount);
        log.setActorType(actorType != null ? actorType : ActorType.SYSTEM);
        log.setAction(action);
        log.setEntityType(entityType);
        log.setEntityId(entityId);
        log.setReason(reason);
        log.setOldValue(oldValue);
        log.setNewValue(newValue);
        log.setDetailsJson(detailsJson);
        auditLogRepository.save(log);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logIndependent(
            Account actorAccount,
            ActorType actorType,
            String action,
            String entityType,
            String entityId,
            String reason,
            String detailsJson
    ) {
        log(actorAccount, actorType, action, entityType, entityId, reason, null, null, detailsJson);
    }
}