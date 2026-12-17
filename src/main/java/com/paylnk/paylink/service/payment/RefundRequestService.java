package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.domain.entity.RefundRequest;
import com.paylnk.paylink.domain.enums.AccountRole;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.domain.enums.RefundStatus;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.repository.RefundRequestRepository;
import com.paylnk.paylink.service.AccountService;
import com.paylnk.paylink.service.AuditService;
import com.paylnk.paylink.service.WalletLedgerService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Customer refund request for a COMPLETED payment (FR-27, priority "Could") and Support's decision.
 *
 * Scope on purpose: the request and its review are recorded and audited. APPROVED does NOT move any money
 * yet: no diagram defines the REFUND / REVERSAL ledger postings. When Person 1 defines them, call them
 * from review() where marked.
 * (A FAILED payment is NOT handled here: its HOLD is released automatically, see FailedPaymentRefundService.)
 */
@Service
public class RefundRequestService {

    private final RefundRequestRepository refundRequestRepository;
    private final PaymentRepository paymentRepository;
    private final AccountService accountService;
    private final WalletLedgerService walletLedgerService;
    private final AuditService auditService;

    public RefundRequestService(RefundRequestRepository refundRequestRepository,
                                PaymentRepository paymentRepository,
                                AccountService accountService,
                                WalletLedgerService walletLedgerService,
                                AuditService auditService) {
        this.refundRequestRepository = refundRequestRepository;
        this.paymentRepository = paymentRepository;
        this.accountService = accountService;
        this.walletLedgerService = walletLedgerService;
        this.auditService = auditService;
    }

    @Transactional
    public RefundRequest request(Long paymentId, Long requesterAccountId, BigDecimal amount, String reason) {
        Account requester = accountService.getAccount(requesterAccountId);
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentId));

        Long requesterWalletId = walletLedgerService.getWalletByAccountId(requesterAccountId).getId();
        if (!requesterWalletId.equals(payment.getCustomerWalletId())) {
            throw new PaylinkException("FORBIDDEN", "You can only request a refund for your own payment",
                    HttpStatus.FORBIDDEN);
        }
        if (payment.getStatus() != PaymentStatus.COMPLETED) {
            throw new PaylinkException("PAYMENT_NOT_COMPLETED",
                    "Only a COMPLETED payment can be refunded on request", HttpStatus.CONFLICT);
        }
        if (amount == null || amount.signum() <= 0 || amount.compareTo(payment.getTotalAmount()) > 0) {
            throw new PaylinkException("INVALID_AMOUNT",
                    "Refund amount must be positive and not above the paid total", HttpStatus.UNPROCESSABLE_CONTENT);
        }
        if (reason == null || reason.isBlank()) {
            throw new PaylinkException("REASON_REQUIRED", "A reason is required", HttpStatus.BAD_REQUEST);
        }
        if (refundRequestRepository.existsByPaymentIdAndStatus(paymentId, RefundStatus.PENDING)) {
            throw new PaylinkException("REFUND_ALREADY_PENDING",
                    "A refund request for this payment is already pending", HttpStatus.CONFLICT);
        }

        String safeReason = cut(reason);
        RefundRequest saved = refundRequestRepository.save(RefundRequest.open(paymentId, requesterAccountId,
                amount, safeReason, Instant.now()));
        auditService.log(requester, ActorType.USER, "REFUND_REQUESTED", "REFUND_REQUEST",
                saved.getId().toString(), safeReason, null, RefundStatus.PENDING.name(), null);
        return saved;
    }

    @Transactional
    public RefundRequest review(Long refundRequestId, Long reviewerAccountId, boolean approve, String note) {
        Account reviewer = accountService.getAccount(reviewerAccountId);
        if (reviewer.getRole() != AccountRole.SUPPORT && reviewer.getRole() != AccountRole.ADMIN) {
            throw new PaylinkException("FORBIDDEN", "Only Support or Admin can review a refund request",
                    HttpStatus.FORBIDDEN);
        }
        RefundRequest request = refundRequestRepository.findById(refundRequestId)
                .orElseThrow(() -> new ResourceNotFoundException("Refund request not found: " + refundRequestId));
        if (request.getStatus() != RefundStatus.PENDING) {
            throw new PaylinkException("REFUND_ALREADY_RESOLVED", "This refund request was already reviewed",
                    HttpStatus.CONFLICT);
        }

        RefundStatus decision = approve ? RefundStatus.APPROVED : RefundStatus.REJECTED;
        request.resolve(decision, reviewerAccountId, Instant.now());
        RefundRequest saved = refundRequestRepository.save(request);

        // TODO(Person 1): when REFUND / REVERSAL postings exist, post them here when approve == true.
        auditService.log(reviewer, ActorType.USER, "REFUND_" + decision.name(), "REFUND_REQUEST",
                refundRequestId.toString(), note == null ? null : cut(note), RefundStatus.PENDING.name(),
                decision.name(), null);
        return saved;
    }

    private static String cut(String s) {
        return s.length() <= 255 ? s : s.substring(0, 255);
    }
}
