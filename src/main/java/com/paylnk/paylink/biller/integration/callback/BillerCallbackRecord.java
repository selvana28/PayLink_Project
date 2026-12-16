package com.paylnk.paylink.biller.integration.callback;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "biller_callbacks")
public class BillerCallbackRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "biller_code", nullable = false, length = 50)
    private String billerCode;

    @Column(name = "payment_reference", nullable = false, length = 100)
    private String paymentReference;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "biller_transaction_id", length = 120)
    private String billerTransactionId;

    @Column(name = "raw_payload", nullable = false, columnDefinition = "TEXT")
    private String rawPayload;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    public Long getId() { return id; }
    public String getBillerCode() { return billerCode; }
    public String getPaymentReference() { return paymentReference; }
    public String getStatus() { return status; }
    public String getBillerTransactionId() { return billerTransactionId; }
    public String getRawPayload() { return rawPayload; }
    public Instant getReceivedAt() { return receivedAt; }
}