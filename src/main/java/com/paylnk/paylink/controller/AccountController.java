package com.paylnk.paylink.controller;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.Wallet;
import com.paylnk.paylink.domain.enums.BlockReasonType;
import com.paylnk.paylink.dto.*;
import com.paylnk.paylink.repository.WalletRepository;
import com.paylnk.paylink.service.AccountService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private final AccountService accountService;
    private final WalletRepository walletRepository;

    public AccountController(AccountService accountService, WalletRepository walletRepository) {
        this.accountService = accountService;
        this.walletRepository = walletRepository;
    }

    @PostMapping("/register")
    public ResponseEntity<AccountResponse> register(@RequestBody RegisterAccountRequest request) {
        Account account = accountService.registerAccount(
                request.fullName(),
                request.phone(),
                request.email(),
                request.password(),
                request.role(),
                request.verificationLevel()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(account));
    }

    @GetMapping("/{accountId}")
    public ResponseEntity<AccountResponse> getAccount(@PathVariable Long accountId) {
        Account account = accountService.getAccount(accountId);
        return ResponseEntity.ok(toResponse(account));
    }

    @PostMapping("/{accountId}/block")
    public ResponseEntity<Void> blockAccount(
            @PathVariable Long accountId,
            @RequestBody BlockAccountRequest request
    ) {
        accountService.blockAccount(
                accountId,
                request.actorAccountId(),
                BlockReasonType.MANUAL,
                request.reason(),
                request.note(),
                request.expiresAt()
        );
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{accountId}/unblock")
    public ResponseEntity<Void> unblockAccount(
            @PathVariable Long accountId,
            @RequestBody AdminActionRequest request
    ) {
        accountService.unblockAccount(accountId, request.actorAccountId(), request.reason());
        return ResponseEntity.ok().build();
    }

    private AccountResponse toResponse(Account account) {
        Long walletId = walletRepository.findByAccountId(account.getId())
                .map(Wallet::getId)
                .orElse(null);
        boolean blocked = accountService.isAccountBlocked(account.getId());

        return new AccountResponse(
                account.getId(),
                account.getFullName(),
                account.getPhone(),
                account.getEmail(),
                account.getRole(),
                account.getVerificationLevel(),
                blocked,
                walletId,
                account.getCreatedAt()
        );
    }
}