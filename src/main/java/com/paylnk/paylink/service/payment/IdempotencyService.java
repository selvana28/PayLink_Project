package com.paylnk.paylink.service.payment;

import com.paylnk.paylink.domain.entity.Payment;
import com.paylnk.paylink.exception.PaylinkException;
import com.paylnk.paylink.repository.PaymentRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Same (payer wallet, idempotency key):
 *   same payload hash       -> the stored original payment is returned (no second charge)
 *   different payload hash  -> 409 Conflict
 * The expiry stored on the payment is not enforced here: UNIQUE(customer_wallet_id, idempotency_key)
 * has no expiry, so an expired key can never create a second row. Returning the stored result is the
 * only safe behaviour with this schema.
 */
@Service
public class IdempotencyService {

    private final PaymentRepository paymentRepository;

    public IdempotencyService(PaymentRepository paymentRepository) {
        this.paymentRepository = paymentRepository;
    }

    public Optional<Payment> findReplay(Long customerWalletId, String idempotencyKey, String payloadHash) {
        Optional<Payment> existing =
                paymentRepository.findByCustomerWalletIdAndIdempotencyKey(customerWalletId, idempotencyKey);
        existing.ifPresent(p -> assertSamePayload(p, payloadHash));
        return existing;
    }

    private void assertSamePayload(Payment existing, String payloadHash) {
        if (!existing.getPayloadHash().equals(payloadHash)) {
            throw new PaylinkException("IDEMPOTENCY_PAYLOAD_MISMATCH",
                    "This idempotency key was already used with a different payment request",
                    HttpStatus.CONFLICT);
        }
    }
}
