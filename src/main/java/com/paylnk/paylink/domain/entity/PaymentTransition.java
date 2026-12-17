package com.paylnk.paylink.domain.entity;

import com.paylnk.paylink.domain.enums.PaymentStatus;
import jakarta.persistence.*;
import java.time.Instant;

/** One row per status change of a payment (audit trail of the state machine). */
@Entity
@Table(name = "payment_transitions")
public class PaymentTransition {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_id", nullable = false)
    private Long paymentId;

    /** null for the very first row (null -> INITIATED). */
    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20)
    private PaymentStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20)
    private PaymentStatus toStatus;

    @Column(name = "event_trigger", nullable = false, length = 100)
    private String eventTrigger;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected PaymentTransition() {
    }

    public PaymentTransition(Long paymentId, PaymentStatus fromStatus, PaymentStatus toStatus,
                             String eventTrigger, Instant occurredAt) {
        this.paymentId = paymentId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.eventTrigger = eventTrigger;
        this.occurredAt = occurredAt;
    }

    public Long getId() { return id; }
    public Long getPaymentId() { return paymentId; }
    public PaymentStatus getFromStatus() { return fromStatus; }
    public PaymentStatus getToStatus() { return toStatus; }
    public String getEventTrigger() { return eventTrigger; }
    public Instant getOccurredAt() { return occurredAt; }
}
