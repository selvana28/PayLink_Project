package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.domain.entity.Account;
import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.domain.enums.AccountRole;
import com.paylnk.paylink.domain.enums.ActorType;
import com.paylnk.paylink.domain.enums.PaymentStatus;
import com.paylnk.paylink.dto.PaymentResponse;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.repository.PaymentRepository;
import com.paylnk.paylink.service.AccountService;
import com.paylnk.paylink.service.AuditService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.EnumSet;
import java.util.Set;

/**
 * Support "Review & Resolve" for a payment that is still UNKNOWN after all retries
 * (UNKNOWN -> COMPLETED or UNKNOWN -> FAILED, manual and audited).
 * Reuses TX5 / TX6, so the ledger and the status change together exactly as in the automatic flows.
 * Person 4's reconciliation can call resolve(...) too once a settlement file settles the question.
 */
@Service
public class PaymentResolutionService {

    private static final Set<PaymentStatus> ONLY_UNKNOWN = EnumSet.of(PaymentStatus.UNKNOWN);

    private final AccountService accountService;
    private final PaymentRepository paymentRepository;
    private final PaymentSubmissionTx submissionTx;
    private final PaymentOutcomeHandler outcomeHandler;
    private final AuditService auditService;

    public PaymentResolutionService(AccountService accountService,
                                    PaymentRepository paymentRepository,
                                    PaymentSubmissionTx submissionTx,
                                    PaymentOutcomeHandler outcomeHandler,
                                    AuditService auditService) {
        this.accountService = accountService;
        this.paymentRepository = paymentRepository;
        this.submissionTx = submissionTx;
        this.outcomeHandler = outcomeHandler;
        this.auditService = auditService;
    }

    /**
     * @param outcome        COMPLETED (the biller did process it) or FAILED (it did not)
     * @param receiptReference biller receipt, needed when resolving as COMPLETED (a manual reference is generated if blank)
     */
    public PaymentResponse resolve(Long paymentId, Long actorAccountId, PaymentStatus outcome,
                                   String reason, String receiptReference) {
        Account actor = accountService.getAccount(actorAccountId);
        if (actor.getRole() != AccountRole.SUPPORT && actor.getRole() != AccountRole.ADMIN) {
            throw new PaylinkException("FORBIDDEN", "Only Support or Admin can resolve a payment", HttpStatus.FORBIDDEN);
        }
        if (outcome != PaymentStatus.COMPLETED && outcome != PaymentStatus.FAILED) {
            throw new PaylinkException("INVALID_RESOLUTION", "A payment can only be resolved as COMPLETED or FAILED",
                    HttpStatus.BAD_REQUEST);
        }
        if (reason == null || reason.isBlank()) {
            throw new PaylinkException("REASON_REQUIRED", "A reason is required for a manual resolution",
                    HttpStatus.BAD_REQUEST);
        }
        Payment p = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentId));

        TxResult result;
        if (outcome == PaymentStatus.COMPLETED) {
            String receipt = (receiptReference == null || receiptReference.isBlank())
                    ? "MANUAL-" + p.getPaymentReference() : receiptReference;
            result = submissionTx.complete(paymentId, receipt, ONLY_UNKNOWN, "SUPPORT_RESOLVED_COMPLETED");
        } else {
            result = outcomeHandler.failAndRefund(paymentId, "Resolved by Support: " + reason, ONLY_UNKNOWN,
                    "SUPPORT_RESOLVED_FAILED");
        }
        if (result == TxResult.IGNORED) {
            throw new PaylinkException("PAYMENT_NOT_UNKNOWN",
                    "Only an UNKNOWN payment can be resolved manually", HttpStatus.CONFLICT);
        }
        auditService.logIndependent(actor, ActorType.USER, "PAYMENT_MANUALLY_RESOLVED", "PAYMENT",
                paymentId.toString(), cut(outcome + ": " + reason), null);
        return PaymentResponse.from(paymentRepository.findById(paymentId).orElseThrow());
    }

    private static String cut(String s) {
        return s.length() <= 255 ? s : s.substring(0, 255);
    }
}
