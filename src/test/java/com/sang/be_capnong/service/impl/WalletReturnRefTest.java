package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.enums.WalletTransactionType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Gắn mã yêu cầu hoàn trả cho bút toán ví để client phân biệt cước giao gốc và cước giao hoàn. */
class WalletReturnRefTest {

    @Test
    void cuocGiaoHoan_layMaHoanTuIdempotencyKey() {
        assertThat(WalletServiceImpl.returnIdOf(WalletTransactionType.SHIPPER_INCOME, "RET_SHIP_INC:1",
                "Cước giao hàng hoàn trả yêu cầu #1 (Đơn #11): +20.000đ")).isEqualTo(1);
    }

    @Test
    void phiCuocHoanCod_layMaHoanTuIdempotencyKey() {
        assertThat(WalletServiceImpl.returnIdOf(WalletTransactionType.RETURN_SHIPPER_SERVICE_FEE, "RET_SHIP_COD_FEE:42", null))
                .isEqualTo(42);
    }

    @Test
    void cuocGiaoDonGoc_khongCoMaHoan() {
        assertThat(WalletServiceImpl.returnIdOf(WalletTransactionType.SHIPPER_INCOME, "ORDER_SHIP_INC:11",
                "Cước giao đơn #11")).isNull();
        assertThat(WalletServiceImpl.returnIdOf(WalletTransactionType.SHIPPER_INCOME, null, "Cước giao đơn #11")).isNull();
    }

    @Test
    void cuocShipHoanCuaShop_khongCoKey_docTuMoTa() {
        assertThat(WalletServiceImpl.returnIdOf(WalletTransactionType.SHOP_RETURN_SHIPPING_DEDUCT, null,
                "Yêu cầu hoàn #7 (Đơn #11): Shop thanh toán cước ship hoàn -20.000đ")).isEqualTo(7);
        assertThat(WalletServiceImpl.returnIdOf(WalletTransactionType.SHOP_RETURN_SHIPPING_REFUND, null,
                "Hoàn lại cước ship hoàn cho Shop do yêu cầu #7 bị huỷ/từ chối: +20.000đ")).isEqualTo(7);
    }

    @Test
    void loaiKhac_khongDocMoTa() {
        assertThat(WalletServiceImpl.returnIdOf(WalletTransactionType.SHOP_INCOME, null, "Yêu cầu hoàn #7")).isNull();
    }
}
