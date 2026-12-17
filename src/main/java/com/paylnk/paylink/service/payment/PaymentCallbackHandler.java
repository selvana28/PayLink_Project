package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.exception.ResourceNotFoundException;
import com.paylnk.paylink.repository.PaymentRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Entry point for the biller callback (async result, or a late result for an UNKNOWN payment).
 * Person 3 receives and validates the HTTP callback (format, duplicate protection) and then calls
 * handle(...). The payment is locked and status-guarded here, so a callback racing the retry job
 * results in exactly one CHARGE. A duplicate or contradicting callback is ignored and audit-logged.
 * NOT transactional: the transactions are in PaymentSubmissionTx.
 */
@Service
public class PaymentCallbackHandler {

    private final PaymentRepository paymentRepository;
    private final PaymentSubmissionTx submissionTx;
    private final PaymentOutcomeHandler outcomeHandler;

    public PaymentCallbackHandler(PaymentRepository paymentRepository,
                                  PaymentSubmissionTx submissionTx,
                                  PaymentOutcomeHandler outcomeHandler) {
        this.paymentRepository = paymentRepository;
        this.submissionTx = submissionTx;
        this.outcomeHandler = outcomeHandler;
    }

    public TxResult handle(String paymentReference, boolean success, String receiptReference, String failureReason) {
        Payment p = paymentRepository.findByPaymentReference(paymentReference)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentReference));

        if (success) {
            if (receiptReference == null || receiptReference.isBlank()) {
                throw new PaylinkException("INVALID_CALLBACK", "A successful callback needs a receipt reference",
                        HttpStatus.BAD_REQUEST);
            }
            return submissionTx.complete(p.getId(), receiptReference, PaymentOutcomeHandler.IN_FLIGHT,
                    "BILLER_CALLBACK_SUCCESS");
        }
        return outcomeHandler.failAndRefund(p.getId(), failureReason, PaymentOutcomeHandler.IN_FLIGHT,
                "BILLER_CALLBACK_FAILURE");
    }
}
