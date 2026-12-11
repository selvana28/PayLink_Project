package com.paylnk.paylink.controller;

import com.paylnk.paylink.domain.entity.LedgerEntry;
import com.paylnk.paylink.domain.entity.Wallet;
import com.paylnk.paylink.dto.*;
import com.paylnk.paylink.service.AccountService;
import com.paylnk.paylink.service.WalletLedgerService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/wallets")
public class WalletController {

    private final WalletLedgerService walletLedgerService;
    private final AccountService accountService;

    public WalletController(WalletLedgerService walletLedgerService, AccountService accountService) {
        this.walletLedgerService = walletLedgerService;
        this.accountService = accountService;
    }

    @GetMapping("/{walletId}")
    public ResponseEntity<WalletBalanceResponse> getWallet(@PathVariable Long walletId) {
        Wallet wallet = walletLedgerService.getWalletById(walletId);
        return ResponseEntity.ok(toBalanceResponse(wallet));
    }

    @GetMapping("/account/{accountId}")
    public ResponseEntity<WalletBalanceResponse> getWalletByAccount(@PathVariable Long accountId) {
        Wallet wallet = walletLedgerService.getWalletByAccountId(accountId);
        return ResponseEntity.ok(toBalanceResponse(wallet));
    }

    @PostMapping("/{walletId}/top-up")
    public ResponseEntity<List<LedgerEntryResponse>> topUp(
            @PathVariable Long walletId,
            @RequestBody TopUpRequest request
    ) {
        String idempotencyKey = (request.idempotencyKey() != null && !request.idempotencyKey().isBlank())
                ? request.idempotencyKey()
                : UUID.randomUUID().toString();
        String referenceCode = (request.referenceCode() != null && !request.referenceCode().isBlank())
                ? request.referenceCode()
                : "TOPUP-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        List<LedgerEntry> entries = walletLedgerService.topUp(
                walletId,
                request.amount(),
                idempotencyKey,
                referenceCode
        );

        return ResponseEntity.ok(entries.stream().map(this::toEntryResponse).toList());
    }

    @GetMapping("/{walletId}/ledger")
    public ResponseEntity<Page<LedgerEntryResponse>> getLedgerHistory(
            @PathVariable Long walletId,
            Pageable pageable
    ) {
        Page<LedgerEntryResponse> page = walletLedgerService.getWalletHistory(walletId, pageable)
                .map(this::toEntryResponse);
        return ResponseEntity.ok(page);
    }

    @PostMapping("/{walletId}/suspend")
    public ResponseEntity<WalletBalanceResponse> suspendWallet(
            @PathVariable Long walletId,
            @RequestBody AdminActionRequest request
    ) {
        Wallet wallet = accountService.suspendWallet(walletId, request.actorAccountId(), request.reason());
        return ResponseEntity.ok(toBalanceResponse(wallet));
    }

    @PostMapping("/{walletId}/reactivate")
    public ResponseEntity<WalletBalanceResponse> reactivateWallet(
            @PathVariable Long walletId,
            @RequestBody AdminActionRequest request
    ) {
        Wallet wallet = accountService.reactivateWallet(walletId, request.actorAccountId(), request.reason());
        return ResponseEntity.ok(toBalanceResponse(wallet));
    }

    private WalletBalanceResponse toBalanceResponse(Wallet wallet) {
        BigDecimal available = walletLedgerService.getAvailableBalance(wallet.getId());
        BigDecimal held = walletLedgerService.getHeldBalance(wallet.getId());

        return new WalletBalanceResponse(
                wallet.getId(),
                wallet.getAccount() != null ? wallet.getAccount().getId() : null,
                wallet.getWalletType(),
                wallet.getCurrency(),
                wallet.getStatus(),
                available,
                held
        );
    }

    private LedgerEntryResponse toEntryResponse(LedgerEntry e) {
        return new LedgerEntryResponse(
                e.getId(),
                e.getWallet().getId(),
                e.getPaymentId(),
                e.getEntryType(),
                e.getBalanceBucket(),
                e.getAmount(),
                e.getReferenceCode(),
                e.getCreatedAt()
        );
    }
}