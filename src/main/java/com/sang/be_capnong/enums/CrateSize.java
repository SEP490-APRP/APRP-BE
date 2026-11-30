package com.sang.be_capnong.enums;

import java.math.BigDecimal;

/**
 * Thùng chuẩn của chiến dịch. Người mua được đặt thùng 5 / 10 / 15 / 20 kg (bội số của 5), xem {@link #BUYER_SIZES}.
 * Size thùng to nhất cho người mua là 20 kg (ví dụ 100 kg chia thành 5 thùng 20 kg).
 * 3 / 50 kg giữ lại để đọc đơn cũ hoặc phục vụ phân bổ toàn lô.
 */
public enum CrateSize {
    KG_3(3),
    KG_5(5),
    KG_10(10),
    KG_15(15),
    KG_20(20),
    KG_50(50);

    /** Loại thùng người mua được chọn khi đặt trước (tối đa 20 kg) */
    public static final java.util.Set<CrateSize> BUYER_SIZES = java.util.EnumSet.of(KG_5, KG_10, KG_15, KG_20);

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
