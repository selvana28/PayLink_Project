package com.paylnk.paylink.service;

import com.paylnk.paylink.domain.entity.LedgerEntry;
import com.paylnk.paylink.domain.entity.Wallet;
import com.paylnk.paylink.domain.enums.*;
import com.paylnk.paylink.exception.InsufficientFundsException;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.repository.AccountBlockRepository;
import com.paylnk.paylink.repository.LedgerEntryRepository;
import com.paylnk.paylink.repository.WalletRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Service
public class WalletLedgerService {

    private final WalletRepository walletRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final AccountBlockRepository accountBlockRepository;
    private final AuditService auditService;

    public WalletLedgerService(
            WalletRepository walletRepository,
            LedgerEntryRepository ledgerEntryRepository,
            AccountBlockRepository accountBlockRepository,
            AuditService auditService
    ) {
        this.walletRepository = walletRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.accountBlockRepository = accountBlockRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public Wallet getWalletById(Long walletId) {
        return walletRepository.findById(walletId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + walletId));
    }

    @Transactional(readOnly = true)
    public Wallet getWalletByAccountId(Long accountId) {
        return walletRepository.findByAccountId(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found for account: " + accountId));
    }

    @Transactional(readOnly = true)
    public BigDecimal getAvailableBalance(Long walletId) {
        return ledgerEntryRepository.calculateBalance(walletId, BalanceBucket.AVAILABLE);
    }

    @Transactional(readOnly = true)
    public BigDecimal getHeldBalance(Long walletId) {
        return ledgerEntryRepository.calculateBalance(walletId, BalanceBucket.HELD);
    }

    @Transactional(readOnly = true)
    public Page<LedgerEntry> getWalletHistory(Long walletId, Pageable pageable) {
        getWalletById(walletId);
        return ledgerEntryRepository.findByWalletIdOrderByCreatedAtDesc(walletId, pageable);
    }

    /**
     * Top-up wallet (AVAILABLE +amount). Safe against duplicate posting via idempotencyKey.
     */
    @Transactional
    public List<LedgerEntry> topUp(Long walletId, BigDecimal amount, String idempotencyKey, String referenceCode) {
        validatePositiveAmount(amount);

        Wallet wallet = walletRepository.findByIdForUpdate(walletId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + walletId));

        validateWalletAndOwnerActive(wallet);

        String scopedKey = idempotencyKey + ":TOP_UP";
        if (ledgerEntryRepository.existsByWalletIdAndIdempotencyKeyAndBalanceBucket(
                walletId, scopedKey, BalanceBucket.AVAILABLE)) {
            return ledgerEntryRepository.findByReferenceCodeOrderByIdAsc(referenceCode);
        }

        LedgerEntry entry = buildEntry(
                wallet,
                null,
                scopedKey,
                LedgerEntryType.TOP_UP,
                BalanceBucket.AVAILABLE,
                amount,
                referenceCode
        );
        LedgerEntry saved = ledgerEntryRepository.save(entry);

        auditService.log(
                wallet.getAccount(),
                ActorType.USER,
                "WALLET_TOP_UP",
                "WALLET",
                wallet.getId().toString(),
                "Top-up of " + amount + " " + wallet.getCurrency(),
                null,
                amount.toPlainString(),
                null
        );

        return List.of(saved);
    }

    /**
     * TX2: Places HOLD under PESSIMISTIC_WRITE wallet row lock.
     * Creates 2 rows: AVAILABLE (-totalAmount) and HELD (+totalAmount).
     */
    @Transactional
    public List<LedgerEntry> placeHold(
            Long walletId,
            Long paymentId,
            BigDecimal totalAmount,
            String referenceCode
    ) {
        validatePositiveAmount(totalAmount);

        // Lock wallet row (SELECT ... FOR UPDATE) to serialize concurrent payments (Hard Case 4)
        Wallet wallet = walletRepository.findByIdForUpdate(walletId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + walletId));

        validateWalletAndOwnerActive(wallet);

        String scopedKey = referenceCode + ":HOLD";
        if (ledgerEntryRepository.existsByWalletIdAndIdempotencyKeyAndBalanceBucket(
                walletId, scopedKey, BalanceBucket.AVAILABLE)) {
            return ledgerEntryRepository.findByReferenceCodeOrderByIdAsc(referenceCode);
        }

        BigDecimal availableBalance = ledgerEntryRepository.calculateBalance(walletId, BalanceBucket.AVAILABLE);
        if (availableBalance.compareTo(totalAmount) < 0) {
            throw new InsufficientFundsException(
                    "Insufficient available balance. Required: " + totalAmount + ", Available: " + availableBalance
            );
        }

        LedgerEntry availableDebit = buildEntry(
                wallet,
                paymentId,
                scopedKey,
                LedgerEntryType.HOLD,
                BalanceBucket.AVAILABLE,
                totalAmount.negate(),
                referenceCode
        );

        LedgerEntry heldCredit = buildEntry(
                wallet,
                paymentId,
                scopedKey,
                LedgerEntryType.HOLD,
                BalanceBucket.HELD,
                totalAmount,
                referenceCode
        );

        List<LedgerEntry> saved = ledgerEntryRepository.saveAll(List.of(availableDebit, heldCredit));

        auditService.log(
                wallet.getAccount(),
                ActorType.SYSTEM,
                "FUNDS_HELD",
                "WALLET",
                wallet.getId().toString(),
                "Hold placed for payment " + referenceCode,
                null,
                totalAmount.toPlainString(),
                null
        );

        return saved;
    }

    /**
     * Diagram 05: Releases previously held funds on failed payment.
     * Creates 2 rows: AVAILABLE (+totalAmount) and HELD (-totalAmount).
     */
    @Transactional
    public List<LedgerEntry> releaseHold(
            Long walletId,
            Long paymentId,
            BigDecimal totalAmount,
            String referenceCode
    ) {
        validatePositiveAmount(totalAmount);

        Wallet wallet = walletRepository.findByIdForUpdate(walletId)
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + walletId));

        String scopedKey = referenceCode + ":RELEASE";
        if (ledgerEntryRepository.existsByWalletIdAndIdempotencyKeyAndBalanceBucket(
                walletId, scopedKey, BalanceBucket.AVAILABLE)) {
            return ledgerEntryRepository.findByReferenceCodeOrderByIdAsc(referenceCode);
        }

        BigDecimal heldBalance = ledgerEntryRepository.calculateBalance(walletId, BalanceBucket.HELD);
        if (heldBalance.compareTo(totalAmount) < 0) {
            throw new PaylinkException(
                    "INSUFFICIENT_HELD_FUNDS",
                    "Held balance is less than release amount. Held: " + heldBalance + ", Requested: " + totalAmount,
                    HttpStatus.CONFLICT
            );
        }

        LedgerEntry availableCredit = buildEntry(
                wallet,
                paymentId,
                scopedKey,
                LedgerEntryType.RELEASE,
                BalanceBucket.AVAILABLE,
                totalAmount,
                referenceCode
        );

        LedgerEntry heldDebit = buildEntry(
                wallet,
                paymentId,
                scopedKey,
                LedgerEntryType.RELEASE,
                BalanceBucket.HELD,
                totalAmount.negate(),
                referenceCode
        );

        List<LedgerEntry> saved = ledgerEntryRepository.saveAll(List.of(availableCredit, heldDebit));

        auditService.log(
                wallet.getAccount(),
                ActorType.SYSTEM,
                "HOLD_RELEASED",
                "WALLET",
                wallet.getId().toString(),
                "Hold released for failed payment " + referenceCode,
                null,
                totalAmount.toPlainString(),
                null
        );

        return saved;
    }

    /**
     * TX5: Settles confirmed payment:
     * 1) CHARGE: customer HELD -totalAmount
     * 2) FEE_INCOME: PAYLINK_REVENUE AVAILABLE +feeAmount
     * 3) COMMISSION (if agentAccountId != null and commissionAmount > 0):
     *    - PAYLINK_REVENUE AVAILABLE -commissionAmount (key ref:COMMISSION_DR)
     *    - Agent Wallet AVAILABLE +commissionAmount (key ref:COMMISSION_CR)
     */
    @Transactional
    public void settlePayment(
            Long customerWalletId,
            Long agentAccountId,
            Long paymentId,
            BigDecimal totalAmount,
            BigDecimal feeAmount,
            BigDecimal commissionAmount,
            String referenceCode
    ) {
        validatePositiveAmount(totalAmount);

        Wallet customerWallet = walletRepository.findByIdForUpdate(customerWalletId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer wallet not found: " + customerWalletId));

        Wallet revenueWallet = walletRepository.findByWalletTypeForUpdate(WalletType.PAYLINK_REVENUE)
                .orElseThrow(() -> new IllegalStateException("PAYLINK_REVENUE system wallet is missing"));

        String chargeKey = referenceCode + ":CHARGE";
        if (ledgerEntryRepository.existsByWalletIdAndIdempotencyKeyAndBalanceBucket(
                customerWalletId, chargeKey, BalanceBucket.HELD)) {
            return; // Already settled (idempotent)
        }

        BigDecimal heldBalance = ledgerEntryRepository.calculateBalance(customerWalletId, BalanceBucket.HELD);
        if (heldBalance.compareTo(totalAmount) < 0) {
            throw new PaylinkException(
                    "INSUFFICIENT_HELD_FUNDS",
                    "Cannot charge payment; held balance is insufficient",
                    HttpStatus.CONFLICT
            );
        }

        // 1. Charge customer's HELD bucket
        ledgerEntryRepository.save(buildEntry(
                customerWallet,
                paymentId,
                chargeKey,
                LedgerEntryType.CHARGE,
                BalanceBucket.HELD,
                totalAmount.negate(),
                referenceCode
        ));

        // 2. Credit fee income to PAYLINK_REVENUE wallet
        if (feeAmount != null && feeAmount.compareTo(BigDecimal.ZERO) > 0) {
            ledgerEntryRepository.save(buildEntry(
                    revenueWallet,
                    paymentId,
                    referenceCode + ":FEE_INCOME",
                    LedgerEntryType.FEE_INCOME,
                    BalanceBucket.AVAILABLE,
                    feeAmount,
                    referenceCode
            ));
        }

        // 3. Agent commission (if agent facilitated the payment)
        if (agentAccountId != null && commissionAmount != null && commissionAmount.compareTo(BigDecimal.ZERO) > 0) {
            Wallet agentWallet = walletRepository.findByAccountIdForUpdate(agentAccountId)
                    .orElseThrow(() -> new ResourceNotFoundException("Agent wallet not found for account: " + agentAccountId));

            ledgerEntryRepository.save(buildEntry(
                    revenueWallet,
                    paymentId,
                    referenceCode + ":COMMISSION_DR",
                    LedgerEntryType.COMMISSION,
                    BalanceBucket.AVAILABLE,
                    commissionAmount.negate(),
                    referenceCode
            ));

            ledgerEntryRepository.save(buildEntry(
                    agentWallet,
                    paymentId,
                    referenceCode + ":COMMISSION_CR",
                    LedgerEntryType.COMMISSION,
                    BalanceBucket.AVAILABLE,
                    commissionAmount,
                    referenceCode
            ));
        }

        auditService.log(
                customerWallet.getAccount(),
                ActorType.SYSTEM,
                "PAYMENT_SETTLED",
                "WALLET",
                customerWallet.getId().toString(),
                "Settled payment " + referenceCode,
                null,
                totalAmount.toPlainString(),
                null
        );
    }

    private void validateWalletAndOwnerActive(Wallet wallet) {
        if (wallet.getStatus() == WalletStatus.SUSPENDED) {
            throw new PaylinkException("WALLET_SUSPENDED", "Wallet is currently suspended", HttpStatus.FORBIDDEN);
        }
        if (wallet.getAccount() != null &&
                accountBlockRepository.hasActiveBlock(wallet.getAccount().getId(), Instant.now())) {
            throw new PaylinkException("ACCOUNT_BLOCKED", "Account is currently blocked", HttpStatus.FORBIDDEN);
        }
    }

    private void validatePositiveAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new PaylinkException("INVALID_AMOUNT", "Amount must be greater than zero", HttpStatus.BAD_REQUEST);
        }
    }

    private LedgerEntry buildEntry(
            Wallet wallet,
            Long paymentId,
            String idempotencyKey,
            LedgerEntryType entryType,
            BalanceBucket bucket,
            BigDecimal amount,
            String referenceCode
    ) {
        LedgerEntry entry = new LedgerEntry();
        entry.setWallet(wallet);
        entry.setPaymentId(paymentId);
        entry.setIdempotencyKey(idempotencyKey);
        entry.setEntryType(entryType);
        entry.setBalanceBucket(bucket);
        entry.setAmount(amount);
        entry.setReferenceCode(referenceCode);
        return entry;
    }
}