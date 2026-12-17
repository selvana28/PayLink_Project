package com.paylnk.paylink.domain.entity;

import com.paylnk.paylink.domain.enums.PaymentStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * A bill payment. There is deliberately NO setStatus(): the status only changes through the
 * guarded UPDATE queries in PaymentRepository (called by PaymentStateService), so the
 * "SELECT ... FOR UPDATE, then UPDATE ... WHERE status = expected" rule cannot be bypassed.
 *
 * Foreign keys to wallets / accounts / biller services are plain Long fields on purpose:
 * no dependency on teammates' entities and no lazy-loading surprises.
 */
@Entity
@Table(name = "payments")
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_reference", nullable = false, unique = true, length = 100)
    private String paymentReference;

    @Column(name = "receipt_reference", unique = true, length = 100)
    private String receiptReference;

    @Column(name = "idempotency_key", nullable = false, length = 120)
    private String idempotencyKey;

    @Column(name = "payload_hash", nullable = false, length = 128)
    private String payloadHash;

    @Column(name = "idempotency_expires_at", nullable = false)
    private Instant idempotencyExpiresAt;

    @Column(name = "customer_wallet_id", nullable = false)
    private Long customerWalletId;

    @Column(name = "agent_account_id")
    private Long agentAccountId;

    @Column(name = "biller_service_id", nullable = false)
    private Long billerServiceId;

    @Column(name = "subscriber_identifier", nullable = false, length = 120)
    private String subscriberIdentifier;

    @Column(name = "bill_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal billAmount;

    @Column(name = "fee_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal feeAmount;

    @Column(name = "commission_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal commissionAmount;

    @Column(name = "total_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal totalAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PaymentStatus status;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "next_retry_at")
    private Instant nextRetryAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Payment() {
    }

    public static Payment initiate(String paymentReference, String idempotencyKey, String payloadHash,
                                   Instant idempotencyExpiresAt, Long customerWalletId, Long agentAccountId,
                                   Long billerServiceId, String subscriberIdentifier, BigDecimal billAmount,
                                   BigDecimal feeAmount, BigDecimal commissionAmount, BigDecimal totalAmount,
                                   Instant now) {
        Payment p = new Payment();
        p.paymentReference = paymentReference;
        p.idempotencyKey = idempotencyKey;
        p.payloadHash = payloadHash;
        p.idempotencyExpiresAt = idempotencyExpiresAt;
        p.customerWalletId = customerWalletId;
        p.agentAccountId = agentAccountId;
        p.billerServiceId = billerServiceId;
        p.subscriberIdentifier = subscriberIdentifier;
        p.billAmount = billAmount;
        p.feeAmount = feeAmount;
        p.commissionAmount = commissionAmount;
        p.totalAmount = totalAmount;
        p.status = PaymentStatus.INITIATED;
        p.retryCount = 0;
        p.createdAt = now;
        p.updatedAt = now;
        return p;
    }

    public Long getId() { return id; }
    public String getPaymentReference() { return paymentReference; }
    public String getReceiptReference() { return receiptReference; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getPayloadHash() { return payloadHash; }
    public Instant getIdempotencyExpiresAt() { return idempotencyExpiresAt; }
    public Long getCustomerWalletId() { return customerWalletId; }
    public Long getAgentAccountId() { return agentAccountId; }
    public Long getBillerServiceId() { return billerServiceId; }
    public String getSubscriberIdentifier() { return subscriberIdentifier; }
    public BigDecimal getBillAmount() { return billAmount; }
    public BigDecimal getFeeAmount() { return feeAmount; }
    public BigDecimal getCommissionAmount() { return commissionAmount; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public PaymentStatus getStatus() { return status; }
    public String getFailureReason() { return failureReason; }
    public int getRetryCount() { return retryCount; }
    public Instant getNextRetryAt() { return nextRetryAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}