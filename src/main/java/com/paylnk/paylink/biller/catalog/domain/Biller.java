package com.paylnk.paylink.biller.catalog.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "billers")
public class Biller {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "code", nullable = false, unique = true, length = 50)
    private String code;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "protocol", nullable = false, length = 30)
    private BillerProtocol protocol;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "promo_fee_zero", nullable = false)
    private boolean promoFeeZero;

    @Column(name = "promo_start_at")
    private Instant promoStartAt;

    @Column(name = "promo_end_at")
    private Instant promoEndAt;

    public boolean isPromotionActive(Instant at) {
        return promoFeeZero && promoStartAt != null && promoEndAt != null
                && !at.isBefore(promoStartAt) && at.isBefore(promoEndAt);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public BillerProtocol getProtocol() { return protocol; }
    public void setProtocol(BillerProtocol protocol) { this.protocol = protocol; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public boolean isPromoFeeZero() { return promoFeeZero; }
    public void setPromoFeeZero(boolean promoFeeZero) { this.promoFeeZero = promoFeeZero; }

    public Instant getPromoStartAt() { return promoStartAt; }
    public void setPromoStartAt(Instant promoStartAt) { this.promoStartAt = promoStartAt; }

    public Instant getPromoEndAt() { return promoEndAt; }
    public void setPromoEndAt(Instant promoEndAt) { this.promoEndAt = promoEndAt; }
}