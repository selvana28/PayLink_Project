package com.paylnk.paylink.repository;

import com.paylnk.paylink.domain.entity.Account;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {
    Optional<Account> findByPhone(String phone);
    Optional<Account> findByEmail(String email);
    boolean existsByPhone(String phone);
    boolean existsByEmail(String email);
}