package com.paylnk.paylink.domain.entity;

import com.paylnk.paylink.domain.enums.RefundStatus;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

/** Customer request to refund a COMPLETED payment; reviewed by Support (FR-27). */
@Entity
@Table(name = "refund_requests")
public class RefundRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_id", nullable = false)
    private Long paymentId;

    @Column(name = "requested_by_account_id", nullable = false)
    private Long requestedByAccountId;

    @Column(name = "reviewed_by_account_id")
    private Long reviewedByAccountId;

    @Column(name = "amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal amount;

    @Column(name = "reason", nullable = false, length = 255)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private RefundStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    protected RefundRequest() {
    }

    public static RefundRequest open(Long paymentId, Long requestedByAccountId, BigDecimal amount,
                                     String reason, Instant now) {
        RefundRequest r = new RefundRequest();
        r.paymentId = paymentId;
        r.requestedByAccountId = requestedByAccountId;
        r.amount = amount;
        r.reason = reason;
        r.status = RefundStatus.PENDING;
        r.createdAt = now;
        return r;
    }

    /** Only the review decision changes a request after creation. */
    public void resolve(RefundStatus decision, Long reviewerAccountId, Instant now) {
        this.status = decision;
        this.reviewedByAccountId = reviewerAccountId;
        this.resolvedAt = now;
    }

    public Long getId() { return id; }
    public Long getPaymentId() { return paymentId; }
    public Long getRequestedByAccountId() { return requestedByAccountId; }
    public Long getReviewedByAccountId() { return reviewedByAccountId; }
    public BigDecimal getAmount() { return amount; }
    public String getReason() { return reason; }
    public RefundStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getResolvedAt() { return resolvedAt; }
}
