package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.domain.entity.PaymentTransition;
import com.paylnk.paylink.domain.entity.Wallet;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.domain.enums.BlockReasonType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.domain.enums.WalletStatus;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.repository.PaymentTransitionRepository;
import com.paylnk.paylink.repository.WalletRepository;
import com.paylnk.paylink.service.AccountService;
import com.paylnk.paylink.service.AuditService;
import com.paylnk.paylink.service.FraudCheckService;
import com.paylnk.paylink.service.SystemConfigService;
import com.paylnk.paylink.service.WalletLedgerService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.Set;

/**
 * TX1, TX2 and TX3 of diagram 04. Each public method is its OWN database transaction, so
 * PaymentService (which has no @Transactional) must call them from outside this bean.
 */
@Service
public class PaymentIntakeTx {

    static final String VELOCITY_CODE = "VELOCITY_LIMIT_EXCEEDED";
    private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");
    /** Only these statuses count towards the daily limit (diagram 04). */
    private static final Set<PaymentStatus> DAILY_LIMIT_STATUSES = EnumSet.of(
            PaymentStatus.FUNDS_HELD, PaymentStatus.SENT_TO_BILLER,
            PaymentStatus.COMPLETED, PaymentStatus.UNKNOWN);

    private final PaymentRepository paymentRepository;
    private final PaymentTransitionRepository transitionRepository;
    private final PaymentStateService stateService;
    private final WalletRepository walletRepository;
    private final WalletLedgerService walletLedgerService;
    private final AccountService accountService;
    private final FraudCheckService fraudCheckService;
    private final SystemConfigService configService;
    private final AuditService auditService;
    private final long idempotencyTtlHours;

    public PaymentIntakeTx(PaymentRepository paymentRepository,
                           PaymentTransitionRepository transitionRepository,
                           PaymentStateService stateService,
                           WalletRepository walletRepository,
                           WalletLedgerService walletLedgerService,
                           AccountService accountService,
                           FraudCheckService fraudCheckService,
                           SystemConfigService configService,
                           AuditService auditService,
                           @Value("${paylink.payment.idempotency-ttl-hours:24}") long idempotencyTtlHours) {
        this.paymentRepository = paymentRepository;
        this.transitionRepository = transitionRepository;
        this.stateService = stateService;
        this.walletRepository = walletRepository;
        this.walletLedgerService = walletLedgerService;
        this.accountService = accountService;
        this.fraudCheckService = fraudCheckService;
        this.configService = configService;
        this.auditService = auditService;
        this.idempotencyTtlHours = idempotencyTtlHours;
    }

    /**
     * TX1: record the request as INITIATED (+ first transition + audit), committed immediately.
     * Two identical concurrent requests both reach this point; UNIQUE(customer_wallet_id,
     * idempotency_key) lets only one INSERT win. The loser gets a DataIntegrityViolationException,
     * which PaymentService turns into "return the stored original result".
     */
    @Transactional
    public Payment createPayment(PaymentDraft d) {
        Instant now = Instant.now();
        Payment payment = Payment.initiate(d.paymentReference(), d.idempotencyKey(), d.payloadHash(),
                now.plus(Duration.ofHours(idempotencyTtlHours)), d.customerWalletId(), d.agentAccountId(),
                d.billerServiceId(), d.subscriberIdentifier(), d.billAmount(),
                d.feeAmount(), d.commissionAmount(), d.totalAmount(), now);

        // saveAndFlush: the INSERT (and a possible duplicate-key error) happens here, not at commit.
        Payment saved = paymentRepository.saveAndFlush(payment);

        transitionRepository.save(new PaymentTransition(saved.getId(), null, PaymentStatus.INITIATED,
                "PAYMENT_CREATED", now));
        auditService.log(null, ActorType.SYSTEM, "PAYMENT_CREATED", "PAYMENT", saved.getId().toString(),
                d.paymentReference(), null, PaymentStatus.INITIATED.name(), null);
        return saved;
    }

    /**
     * TX2: re-checks, fraud limits and HOLD under the payer wallet lock, then INITIATED -> FUNDS_HELD.
     * Any business refusal throws PaymentRejectedException, which rolls the whole transaction back
     * (HOLD rows included). The caller then records REJECTED in a NEW transaction (rejectPayment).
     */
    @Transactional
    public void holdFunds(Long paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentId));

        // 1) LOCK FIRST. Everything below (re-checks, daily limit, velocity) must run under this lock,
        //    otherwise two parallel payments could both pass the daily limit.
        Wallet wallet = walletRepository.findByIdForUpdate(payment.getCustomerWalletId())
                .orElseThrow(() -> new ResourceNotFoundException("Wallet not found: " + payment.getCustomerWalletId()));

        // 2) Re-read, under the lock, what Support may have changed since the pre-checks.
        if (wallet.getStatus() == WalletStatus.SUSPENDED) {
            throw new PaymentRejectedException("WALLET_SUSPENDED", "Wallet is suspended");
        }
        Account payer = wallet.getAccount();
        if (accountService.isAccountBlocked(payer.getId())) {
            throw new PaymentRejectedException("ACCOUNT_BLOCKED", "Payer account is blocked");
        }
        if (payment.getAgentAccountId() != null && accountService.isAccountBlocked(payment.getAgentAccountId())) {
            throw new PaymentRejectedException("ACCOUNT_BLOCKED", "Agent account is blocked");
        }

        // 3) Fraud checks. Person 1's rules need two numbers that only the payments table can give.
        Instant now = Instant.now();
        ZonedDateTime startOfDay = LocalDate.now(CAIRO).atStartOfDay(CAIRO);
        BigDecimal dailySpent = paymentRepository.sumBillAmount(wallet.getId(), payment.getId(),
                startOfDay.toInstant(), startOfDay.plusDays(1).toInstant(), DAILY_LIMIT_STATUSES);
        int windowSeconds = configService.getInt("VELOCITY_WINDOW_SECONDS", 60);
        long attempts = paymentRepository.countAttemptsSince(wallet.getId(), payment.getId(),
                now.minus(windowSeconds, ChronoUnit.SECONDS));

        try {
            fraudCheckService.validatePayment(payer, wallet.getId(), payment.getBillAmount(),
                    dailySpent, (int) attempts);

            // 4) HOLD (also throws when the available balance is too low).
            walletLedgerService.placeHold(wallet.getId(), payment.getId(), payment.getTotalAmount(),
                    payment.getPaymentReference());
        } catch (PaylinkException e) {
            // InsufficientFundsException and the fraud rules all extend PaylinkException.
            throw new PaymentRejectedException(e.getErrorCode(), e.getMessage());
        }

        // 5) Status and HOLD rows commit together.
        stateService.move(payment.getId(), PaymentStatus.INITIATED, PaymentStatus.FUNDS_HELD, "FUNDS_HELD");
    }

    /**
     * TX3: runs in a NEW transaction after TX2 rolled back. INITIATED -> REJECTED with the reason.
     * For a velocity breach it also writes the VELOCITY account block: the block created inside the
     * fraud rule was rolled back together with TX2, so it is recreated here (only if it is missing).
     */
    @Transactional
    public void rejectPayment(Long paymentId, String code, String message) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentId));
        Long walletId = payment.getCustomerWalletId();

        String reason = truncate(code + ": " + message);
        stateService.reject(paymentId, reason, truncate("REJECTED_" + code, 100));

        if (VELOCITY_CODE.equals(code)) {
            Long payerAccountId = walletLedgerService.getWalletById(walletId).getAccount().getId();
            if (!accountService.isAccountBlocked(payerAccountId)) {
                accountService.blockAccount(payerAccountId, null, BlockReasonType.VELOCITY, message,
                        "Automatic security block triggered by Fraud Engine",
                        Instant.now().plus(15, ChronoUnit.MINUTES));
            }
        }
    }

    private static String truncate(String s) {
        return truncate(s, 255);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
