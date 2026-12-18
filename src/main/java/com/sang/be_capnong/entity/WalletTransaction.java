package com.sang.be_capnong.entity;

import com.sang.be_capnong.enums.WalletTransactionType;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Sổ cái biến động ví. Mỗi (ví, đơn, loại) chỉ ghi đúng 1 lần nhờ unique constraint,
 * nên quyết toán chạy lại (retry, scheduler + buyer bấm cùng lúc) không cộng tiền 2 lần.
 */
@Entity
@Table(name = "wallet_transactions",
        indexes = {
                @Index(name = "idx_wallet_tx_wallet_created", columnList = "wallet_id, created_at"),
                @Index(name = "idx_wallet_tx_order", columnList = "order_id"),
                @Index(name = "idx_wallet_tx_ref_comm", columnList = "referral_commission_id")
        })
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WalletTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "wallet_id", nullable = false)
    Wallet wallet;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id")
    Order order;

    /** ID hoa hồng tiếp thị liên kết (1-1 với ReferralCommission để chống cộng trùng) */
    @Column(name = "referral_commission_id", unique = true)
    Long referralCommissionId;

    /** Khóa idempotency chống ghi trùng bút toán khi retry / concurrent webhook */
    @Column(name = "idempotency_key", unique = true, length = 120)
    String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "type", nullable = false, length = 40)
    WalletTransactionType type;

    /** Có dấu: dương = cộng, âm = trừ. Loại *_HOLD / HOLD_* tác động lên frozenBalance */
    @Column(nullable = false, precision = 15, scale = 2)
    BigDecimal amount;

    /** Số dư trước bút toán (null với dữ liệu cũ) */
    @Column(precision = 15, scale = 2)
    BigDecimal balanceBefore;

    /** Số dư rút được sau bút toán */
    @Column(nullable = false, precision = 15, scale = 2)
    BigDecimal balanceAfter;

    /** Số tiền tạm giữ sau bút toán (null với dữ liệu cũ) */
    @Column(precision = 15, scale = 2)
    BigDecimal frozenAfter;

    /** Số tiền đang ký quỹ COD sau bút toán (null với dữ liệu cũ) */
    @Column(name = "cod_reserved_after", precision = 15, scale = 2)
    BigDecimal codReservedAfter;

    @Column(length = 500)
    String description;

    @Column(name = "created_at", nullable = false)
    LocalDateTime createdAt;
}
