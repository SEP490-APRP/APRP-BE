package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.entity.Order;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.entity.Wallet;
import com.sang.be_capnong.entity.WalletTransaction;
import com.sang.be_capnong.enums.CodPaymentStatus;
import com.sang.be_capnong.enums.WalletTransactionType;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.OrderRepository;
import com.sang.be_capnong.repository.WalletRepository;
import com.sang.be_capnong.repository.WalletTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Ký quỹ COD: shipper chỉ nhận được đơn COD khi số dư khả dụng đủ, giao xong thì trừ ví đúng số tiền mặt đã thu */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class WalletCodReserveTest {

    @Mock WalletRepository walletRepository;
    @Mock WalletTransactionRepository walletTransactionRepository;
    @Mock OrderRepository orderRepository;

    @InjectMocks WalletServiceImpl walletService;

    User shipper;
    Wallet wallet;
    Order order;
    /** Bút toán đã ghi, để giả lập kiểm tra trùng (existsBy...) */
    List<WalletTransaction> ledger;

    @BeforeEach
    void setUp() {
        shipper = User.builder().id(7).build();
        wallet = Wallet.builder().walletId(70).user(shipper).type("SHIPPER").totalBalance(new BigDecimal("500000")).build();
        order = Order.builder().orderId(100).shipper(shipper).paymentMethod("COD").totalAmount(new BigDecimal("215000")).build();
        ledger = new ArrayList<>();

        when(orderRepository.findByIdForUpdate(100)).thenReturn(Optional.of(order));
        when(walletRepository.findFirstByUser_IdAndType(7, "SHIPPER")).thenReturn(Optional.of(wallet));
        when(walletRepository.findByIdForUpdate(70)).thenReturn(Optional.of(wallet));
        when(walletTransactionRepository.save(any())).thenAnswer(inv -> {
            ledger.add(inv.getArgument(0));
            return inv.getArgument(0);
        });
        when(walletTransactionRepository.existsByWallet_WalletIdAndOrder_OrderIdAndType(eq(70), eq(100), any()))
                .thenAnswer(inv -> ledger.stream().anyMatch(t -> t.getType() == inv.getArgument(2)));
    }

    @Test
    void nhanDonCod_duSoDu_giuChoDungTongTien() {
        walletService.reserveForShipperAccept(100);

        assertEquals(0, new BigDecimal("215000").compareTo(wallet.getCodReserved()));
        assertEquals(0, new BigDecimal("500000").compareTo(wallet.getTotalBalance()), "giữ chỗ không đổi số dư");
        assertEquals(0, new BigDecimal("215000").compareTo(order.getCodReservedAmount()));
        assertEquals(WalletTransactionType.COD_RESERVED, ledger.get(0).getType());
        assertEquals(0, new BigDecimal("-215000").compareTo(ledger.get(0).getAmount()));
    }

    @Test
    void nhanDonCod_thieuSoDu_baoLoiKemSoTienThieu() {
        wallet.setTotalBalance(new BigDecimal("200000"));

        AppException ex = assertThrows(AppException.class, () -> walletService.reserveForShipperAccept(100));

        assertEquals(ErrorCode.SHIPPER_COD_BALANCE_INSUFFICIENT, ex.getErrorCode());
        Map<?, ?> data = (Map<?, ?>) ex.getData();
        assertEquals(0, new BigDecimal("15000").compareTo((BigDecimal) data.get("missing")));
        assertTrue(ledger.isEmpty());
    }

    @Test
    void viAm_khongDuocNhanCaDonOnline() {
        wallet.setTotalBalance(new BigDecimal("-50000"));
        order.setPaymentMethod("PAYOS");

        AppException ex = assertThrows(AppException.class, () -> walletService.reserveForShipperAccept(100));
        assertEquals(ErrorCode.WALLET_HAS_DEBT, ex.getErrorCode());
    }

    @Test
    void donOnline_khongGiuCho() {
        order.setPaymentMethod("PAYOS");
        wallet.setTotalBalance(BigDecimal.ZERO);

        walletService.reserveForShipperAccept(100);

        assertEquals(0, BigDecimal.ZERO.compareTo(wallet.getCodReserved()));
        assertNull(order.getCodReservedAmount());
    }

    @Test
    void giaoThanhCong_goGiuChoVaTruViDungTienMat_khongConNo() {
        walletService.reserveForShipperAccept(100);

        walletService.recordCodCashCollected(100);

        assertEquals(0, BigDecimal.ZERO.compareTo(wallet.getCodReserved()));
        assertEquals(0, new BigDecimal("285000").compareTo(wallet.getTotalBalance()));
        assertTrue(order.getCodSettled(), "đã ký quỹ thì không cần Admin xác nhận nộp tiền");
        assertEquals(CodPaymentStatus.SETTLED, order.getCodPaymentStatus());
    }

    @Test
    void giaoThatBai_traLaiKyQuy_chiMotLan() {
        walletService.reserveForShipperAccept(100);

        walletService.releaseCodReserve(100, "giao hàng thất bại");
        walletService.releaseCodReserve(100, "giao hàng thất bại");

        assertEquals(0, BigDecimal.ZERO.compareTo(wallet.getCodReserved()));
        assertEquals(0, new BigDecimal("500000").compareTo(wallet.getTotalBalance()));
        assertEquals(2, ledger.size(), "1 bút toán giữ chỗ + 1 bút toán gỡ");
    }

    @Test
    void donLuongCu_chuaKyQuy_vanGhiNo() {
        walletService.recordCodCashCollected(100);

        assertEquals(0, new BigDecimal("285000").compareTo(wallet.getTotalBalance()));
        assertFalse(order.getCodSettled());
        assertEquals(CodPaymentStatus.CONFIRMED, order.getCodPaymentStatus());
    }

    @Test
    void donCodTraViToanPhan_khongCanThuTienMat_tinhThanhSettledNgay() {
        order.setWalletPaidAmount(new BigDecimal("215000"));
        walletService.reserveForShipperAccept(100);
        assertEquals(0, BigDecimal.ZERO.compareTo(wallet.getCodReserved()));

        walletService.recordCodCashCollected(100);

        assertEquals(0, new BigDecimal("500000").compareTo(wallet.getTotalBalance()));
        assertTrue(order.getCodSettled(), "cash = 0 sau trừ ví phải settled ngay");
        assertEquals(CodPaymentStatus.SETTLED, order.getCodPaymentStatus());
    }
}
