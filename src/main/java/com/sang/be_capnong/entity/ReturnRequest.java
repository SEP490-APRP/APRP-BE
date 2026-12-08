package com.sang.be_capnong.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.sang.be_capnong.enums.ReturnStatus;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Entity
@Table(name = "return_requests")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ReturnRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "return_id")
    int returnId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_detail_id", nullable = false)
    OrderDetail orderDetail;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "shop_id", nullable = false)
    User shop;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "buyer_id", nullable = false)
    User buyer;

    @Column(length = 255)
    String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 50)
    ReturnStatus status;

    BigDecimal refundAmount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "shipper_id")
    User shipper;

    @Column(name = "is_return_goods")
    @Builder.Default
    Boolean isReturnGoods = true;

    @Column(name = "return_shipping_fee")
    BigDecimal returnShippingFee;

    /** Hình thức thanh toán cước hoàn hàng do Shop chịu: "WALLET" (ví sàn) hoặc "COD" (tiền mặt cho shipper) */
    @Column(name = "shipping_payment_method", length = 32)
    @Builder.Default
    String shippingPaymentMethod = "WALLET";

    /** Đã thanh toán cước ship hoàn (trừ ví thành công) hay chưa */
    @Column(name = "is_shipping_fee_paid")
    @Builder.Default
    Boolean isShippingFeePaid = false;

    @Column(name = "picked_up_at")
    LocalDateTime pickedUpAt;

    @Column(name = "returned_at")
    LocalDateTime returnedAt;

    @Column(length = 1000)
    String shopResponse;

    @Column(length = 1000)
    String adminRemark;

    /** Cờ rủi ro đã được Admin gỡ/xử lý hay chưa (tránh ghi đè status gốc sang REJECTED) */
    Boolean riskFlagResolved;

    LocalDateTime riskFlagResolvedAt;

    @Column(length = 500)
    String riskFlagResolutionNote;

    LocalDateTime createdAt;
    LocalDateTime updatedAt;

    @OneToMany(mappedBy = "returnRequest", cascade = CascadeType.ALL, orphanRemoval = true)
    @JsonIgnore
    List<Image> images;

    @PrePersist
    public void prePersist() {
        if (this.createdAt == null) {
            this.createdAt = LocalDateTime.now();
        }
        this.updatedAt = LocalDateTime.now();
        if (this.isReturnGoods == null) {
            this.isReturnGoods = true;
        }
        if (this.shippingPaymentMethod == null) {
            this.shippingPaymentMethod = "WALLET";
        }
        if (this.isShippingFeePaid == null) {
            this.isShippingFeePaid = false;
        }
        if (this.riskFlagResolved == null) {
            this.riskFlagResolved = false;
        }
    }

    @PreUpdate
    public void preUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
