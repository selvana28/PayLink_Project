package com.paylnk.paylink.repository;

import com.paylnk.paylink.domain.entity.SystemConfig;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SystemConfigRepository extends JpaRepository<SystemConfig, String> {
}