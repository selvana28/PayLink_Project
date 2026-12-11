package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.AccountBlock;
import com.paylnk.paylink.domain.entity.Wallet;
import com.paylnk.paylink.domain.enums.*;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.repository.AccountBlockRepository;
import com.paylnk.paylink.repository.AccountRepository;
import com.paylnk.paylink.repository.WalletRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;

@Service
public class AccountService {

    private final AccountRepository accountRepository;
    private final AccountBlockRepository accountBlockRepository;
    private final WalletRepository walletRepository;
    private final AuditService auditService;

    public AccountService(
            AccountRepository accountRepository,
            AccountBlockRepository accountBlockRepository,
            WalletRepository walletRepository,
            AuditService auditService
    ) {
        this.accountRepository = accountRepository;
        this.accountBlockRepository = accountBlockRepository;
        this.walletRepository = walletRepository;
        this.auditService = auditService;
    }

    @Transactional
    public Account registerAccount(
            String fullName,
            String phone,
            String email,
            String rawPassword,
            AccountRole role,
            VerificationLevel verificationLevel
    ) {
        if (accountRepository.existsByPhone(phone)) {
            throw new PaylinkException("DUPLICATE_PHONE", "Phone number already registered", HttpStatus.CONFLICT);
        }
        if (email != null && !email.isBlank() && accountRepository.existsByEmail(email)) {
            throw new PaylinkException("DUPLICATE_EMAIL", "Email already registered", HttpStatus.CONFLICT);
        }

        Account account = new Account();
        account.setFullName(fullName);
        account.setPhone(phone);
        account.setEmail(email != null && !email.isBlank() ? email : null);
        account.setPasswordHash(hashPassword(rawPassword));
        account.setRole(role);
        account.setVerificationLevel(verificationLevel != null ? verificationLevel : VerificationLevel.BASIC);

        Account savedAccount = accountRepository.save(account);

        // Rule: CUSTOMER and AGENT own exactly one Wallet; ADMIN and SUPPORT own none.
        if (role == AccountRole.CUSTOMER || role == AccountRole.AGENT) {
            Wallet wallet = new Wallet();
            wallet.setAccount(savedAccount);
            wallet.setWalletType(role == AccountRole.CUSTOMER ? WalletType.CUSTOMER : WalletType.AGENT);
            wallet.setCurrency("EGP");
            wallet.setStatus(WalletStatus.ACTIVE);
            Wallet savedWallet = walletRepository.save(wallet);

            auditService.log(
                    savedAccount,
                    ActorType.USER,
                    "WALLET_CREATED",
                    "WALLET",
                    savedWallet.getId().toString(),
                    "Initial wallet creation on registration",
                    null,
                    WalletStatus.ACTIVE.name(),
                    null
            );
        }

        auditService.log(
                savedAccount,
                ActorType.USER,
                "ACCOUNT_REGISTERED",
                "ACCOUNT",
                savedAccount.getId().toString(),
                "New account registered with role " + role.name(),
                null,
                savedAccount.getVerificationLevel().name(),
                null
        );

        return savedAccount;
    }

    @Transactional(readOnly = true)
    public Account getAccount(Long accountId) {
        return accountRepository.findById(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Account not found: " + accountId));
    }

    @Transactional(readOnly = true)
    public boolean isAccountBlocked(Long accountId) {
        return accountBlockRepository.hasActiveBlock(accountId, Instant.now());
    }

    @Transactional
    public AccountBlock blockAccount(
            Long targetAccountId,
            Long actorAccountId,
            BlockReasonType reasonType,
            String reason,
            String note,
            Instant expiresAt
    ) {
        Account target = getAccount(targetAccountId);
        Account actor = actorAccountId != null ? getAccount(actorAccountId) : null;

        if (reasonType == BlockReasonType.VELOCITY && actor != null) {
            throw new PaylinkException("INVALID_BLOCK_ACTOR", "VELOCITY blocks must have null actor", HttpStatus.BAD_REQUEST);
        }

        AccountBlock block = new AccountBlock();
        block.setAccount(target);
        block.setBlockedByAccount(actor);
        block.setReasonType(reasonType);
        block.setReason(reason);
        block.setNote(note);
        block.setExpiresAt(expiresAt);

        AccountBlock saved = accountBlockRepository.save(block);

        auditService.log(
                actor,
                actor != null ? ActorType.USER : ActorType.SYSTEM,
                "ACCOUNT_BLOCKED",
                "ACCOUNT",
                target.getId().toString(),
                reason,
                "UNBLOCKED",
                "BLOCKED (" + reasonType.name() + ")",
                null
        );

        return saved;
    }

    @Transactional
    public void unblockAccount(Long targetAccountId, Long actorAccountId, String reason) {
        Account target = getAccount(targetAccountId);
        Account actor = getAccount(actorAccountId);
        Instant now = Instant.now();

        List<AccountBlock> activeBlocks = accountBlockRepository.findActiveBlocks(targetAccountId, now);
        if (activeBlocks.isEmpty()) {
            throw new PaylinkException("NO_ACTIVE_BLOCK", "Account has no active blocks to lift", HttpStatus.BAD_REQUEST);
        }

        for (AccountBlock block : activeBlocks) {
            block.setLiftedAt(now);
            accountBlockRepository.save(block);
        }

        auditService.log(
                actor,
                ActorType.USER,
                "ACCOUNT_UNBLOCKED",
                "ACCOUNT",
                target.getId().toString(),
                reason,
                "BLOCKED",
                "UNBLOCKED",
                null
        );
    }

    @Transactional
    public Wallet suspendWallet(Long walletId, Long actorAccountId, String reason) {
        Wallet wallet = walletRepository.findByIdForUpdate(walletId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + walletId));
        Account actor = getAccount(actorAccountId);

        if (wallet.getStatus() == WalletStatus.SUSPENDED) {
            return wallet;
        }

        String oldStatus = wallet.getStatus().name();
        wallet.setStatus(WalletStatus.SUSPENDED);
        Wallet saved = walletRepository.save(wallet);

        auditService.log(
                actor,
                ActorType.USER,
                "WALLET_SUSPENDED",
                "WALLET",
                wallet.getId().toString(),
                reason,
                oldStatus,
                WalletStatus.SUSPENDED.name(),
                null
        );

        return saved;
    }

    @Transactional
    public Wallet reactivateWallet(Long walletId, Long actorAccountId, String reason) {
        Wallet wallet = walletRepository.findByIdForUpdate(walletId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + walletId));
        Account actor = getAccount(actorAccountId);

        if (wallet.getStatus() == WalletStatus.ACTIVE) {
            return wallet;
        }

        String oldStatus = wallet.getStatus().name();
        wallet.setStatus(WalletStatus.ACTIVE);
        Wallet saved = walletRepository.save(wallet);

        auditService.log(
                actor,
                ActorType.USER,
                "WALLET_REACTIVATED",
                "WALLET",
                wallet.getId().toString(),
                reason,
                oldStatus,
                WalletStatus.ACTIVE.name(),
                null
        );

        return saved;
    }

    private String hashPassword(String rawPassword) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawPassword.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm not available", e);
        }
    }
}