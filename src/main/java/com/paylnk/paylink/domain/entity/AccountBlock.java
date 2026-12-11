package com.paylnk.paylink.domain.entity;

import com.paylnk.paylink.domain.enums.BlockReasonType;
import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "account_blocks")
public class AccountBlock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason_type", nullable = false, length = 20)
    private BlockReasonType reasonType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "blocked_by_account_id")
    private Account blockedByAccount;

    @Column(name = "reason", nullable = false, length = 255)
    private String reason;

    @Column(name = "note", columnDefinition = "TEXT")
    private String note;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "lifted_at")
    private Instant liftedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    protected void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public boolean isActive(Instant at) {
        if (this.liftedAt != null) {
            return false;
        }
        return this.expiresAt == null || this.expiresAt.isAfter(at);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Account getAccount() { return account; }
    public void setAccount(Account account) { this.account = account; }

    public BlockReasonType getReasonType() { return reasonType; }
    public void setReasonType(BlockReasonType reasonType) { this.reasonType = reasonType; }

    public Account getBlockedByAccount() { return blockedByAccount; }
    public void setBlockedByAccount(Account blockedByAccount) { this.blockedByAccount = blockedByAccount; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }

    public Instant getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Instant expiresAt) { this.expiresAt = expiresAt; }

    public Instant getLiftedAt() { return liftedAt; }
    public void setLiftedAt(Instant liftedAt) { this.liftedAt = liftedAt; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}