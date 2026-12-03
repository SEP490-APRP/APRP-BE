package com.sang.be_capnong.enums;

import java.math.BigDecimal;

/**
 * Thùng chuẩn của chiến dịch: 50 / 20 / 10 / 5 kg (bội số của 5), xem {@link #BUYER_SIZES}.
 * Size thùng to nhất là 50 kg, hệ thống tự chia kết hợp nhiều cỡ thùng để ít thùng nhất.
 * 3 / 15 kg giữ lại để đọc đơn cũ.
 */
public enum CrateSize {
    KG_3(3),
    KG_5(5),
    KG_10(10),
    KG_15(15),
    KG_20(20),
    KG_50(50);

    /** Loại thùng người mua được dùng khi đặt trước (50 / 20 / 10 / 5 kg) */
    public static final java.util.Set<CrateSize> BUYER_SIZES = java.util.EnumSet.of(KG_50, KG_20, KG_10, KG_5);

    private final int kg;

    CrateSize(int kg) {
        this.kg = kg;
    }

    public int getKg() {
        return kg;
    }

    public boolean buyerSelectable() {
        return BUYER_SIZES.contains(this);
    }

    public BigDecimal kgDecimal() {
        return BigDecimal.valueOf(kg);
    }
}
