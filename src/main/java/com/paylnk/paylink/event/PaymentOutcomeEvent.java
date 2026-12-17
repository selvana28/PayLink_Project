package com.paylnk.paylink.event;

import java.math.BigDecimal;
import java.time.Instant;

public class PaymentOutcomeEvent {

    private Long paymentId;
    private Long accountId;
    private String status;
    private BigDecimal amount;
    private String failureReason;
    private Instant occurredAt;

    public PaymentOutcomeEvent() {
    }

    public PaymentOutcomeEvent(Long paymentId,
            Long accountId,
            String status,
            BigDecimal amount,
            String failureReason,
            Instant occurredAt) {
        this.paymentId = paymentId;
        this.accountId = accountId;
        this.status = status;
        this.amount = amount;
        this.failureReason = failureReason;
        this.occurredAt = occurredAt;
    }

    public Long getPaymentId() {
        return paymentId;
    }

    public void setPaymentId(Long paymentId) {
        this.paymentId = paymentId;
    }

    public Long getAccountId() {
        return accountId;
    }

    public void setAccountId(Long accountId) {
        this.accountId = accountId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }
}