package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.SystemConfig;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.repository.SystemConfigRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
public class SystemConfigService {

    private final SystemConfigRepository systemConfigRepository;
    private final AuditService auditService;

    public SystemConfigService(SystemConfigRepository systemConfigRepository, AuditService auditService) {
        this.systemConfigRepository = systemConfigRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<SystemConfig> getAllConfigs() {
        return systemConfigRepository.findAll();
    }

    @Transactional(readOnly = true)
    public BigDecimal getDecimal(String key, BigDecimal defaultValue) {
        return systemConfigRepository.findById(key)
                .map(c -> new BigDecimal(c.getConfigValue()))
                .orElse(defaultValue);
    }

    @Transactional(readOnly = true)
    public int getInt(String key, int defaultValue) {
        return systemConfigRepository.findById(key)
                .map(c -> Integer.parseInt(c.getConfigValue()))
                .orElse(defaultValue);
    }

    @Transactional
    public SystemConfig updateConfig(String key, String newValue, Account actorAccount, String reason) {
        SystemConfig config = systemConfigRepository.findById(key)
                .orElseThrow(() -> new ResourceNotFoundException("Config key not found: " + key));

        String oldValue = config.getConfigValue();
        config.setConfigValue(newValue);
        config.setUpdatedByAccount(actorAccount);
        SystemConfig saved = systemConfigRepository.save(config);

        auditService.log(
                actorAccount,
                actorAccount != null ? ActorType.USER : ActorType.SYSTEM,
                "SYSTEM_CONFIG_UPDATED",
                "SYSTEM_CONFIG",
                key,
                reason,
                oldValue,
                newValue,
                null
        );

        return saved;
    }
}