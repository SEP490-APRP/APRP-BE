package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.request.DeliverOrderRequest;
import com.sang.be_capnong.dto.request.FailOrderRequest;
import com.sang.be_capnong.entity.Order;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.DeliveryFailReason;
import com.sang.be_capnong.enums.OrderStatus;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.OrderDetailRepository;
import com.sang.be_capnong.repository.OrderRepository;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.repository.VoucherUsageRepository;
import com.sang.be_capnong.service.DispatchService;
import com.sang.be_capnong.service.ShipperService;
import com.sang.be_capnong.service.ShipperTaskGuard;
import com.sang.be_capnong.service.WalletService;
import com.sang.be_capnong.util.GeoUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

/** Luật nhận đơn và xác nhận giao hàng của Shipper */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ShipperFlowRulesTest {

    @Mock OrderRepository orderRepository;
    @Mock OrderDetailRepository orderDetailRepository;
    @Mock VoucherUsageRepository voucherUsageRepository;
    @Mock UserRepository userRepository;
    @Mock WalletService walletService;
    @Mock DispatchService dispatchService;
    @Mock ShipperService shipperService;
    @Mock ShipperTaskGuard shipperTaskGuard;

    @InjectMocks OrderServiceImpl orderService;

    User me;
    Order order;

    @BeforeEach
    void setUp() {
        me = User.builder().id(7).status(UserStatus.ACTIVE).build();
        order = Order.builder().orderId(100).status(OrderStatus.READY).paymentMethod("COD")
                .totalAmount(new BigDecimal("215000")).build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("7", null, List.of()));
        when(userRepository.findById(7)).thenReturn(Optional.of(me));
        when(orderRepository.findByIdForUpdate(100)).thenReturn(Optional.of(order));
        when(orderRepository.findById(100)).thenReturn(Optional.of(order));
        when(shipperService.isOnline(7)).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void nhanDon_daCoShipperKhac_baoDaCoNguoiNhan() {
        order.setShipper(User.builder().id(8).build());
        order.setStatus(OrderStatus.SHIPPING);

        AppException ex = assertThrows(AppException.class, () -> orderService.markOrderAsShipping(100));
        assertEquals(ErrorCode.ORDER_ALREADY_TAKEN, ex.getErrorCode());
    }

    @Test
    void nhanDon_chuaTrucTuyen_biChan() {
        when(shipperService.isOnline(7)).thenReturn(false);

        AppException ex = assertThrows(AppException.class, () -> orderService.markOrderAsShipping(100));
        assertEquals(ErrorCode.SHIPPER_NOT_ONLINE, ex.getErrorCode());
    }

    @Test
    void nhanDon_taiKhoanChuaActive_biChan() {
        me.setStatus(UserStatus.PENDING);

        AppException ex = assertThrows(AppException.class, () -> orderService.markOrderAsShipping(100));
        assertEquals(ErrorCode.USER_NOT_ACTIVE, ex.getErrorCode());
        verify(walletService, never()).reserveForShipperAccept(anyInt());
    }

    @Test
    void nhanDon_dangCoDonKhac_biChan() {
        doThrow(new AppException(ErrorCode.SHIPPER_HAS_ACTIVE_ORDER))
                .when(shipperTaskGuard).ensureCanAccept(7, ShipperTaskGuard.TaskKind.ORDER);

        AppException ex = assertThrows(AppException.class, () -> orderService.markOrderAsShipping(100));
        assertEquals(ErrorCode.SHIPPER_HAS_ACTIVE_ORDER, ex.getErrorCode());
        verify(walletService, never()).reserveForShipperAccept(anyInt());
    }

    @Test
    void nhanDon_thieuTienKyQuy_loiTuViDuocNemRa() {
        when(orderRepository.saveAndFlush(order)).thenReturn(order);
        doThrow(new AppException(ErrorCode.SHIPPER_COD_BALANCE_INSUFFICIENT)).when(walletService).reserveForShipperAccept(100);

        AppException ex = assertThrows(AppException.class, () -> orderService.markOrderAsShipping(100));
        assertEquals(ErrorCode.SHIPPER_COD_BALANCE_INSUFFICIENT, ex.getErrorCode());
        verify(walletService, never()).holdShipperIncome(anyInt());
    }

    @Test
    void giaoThanhCong_khongCoAnh_biChan() {
        order.setShipper(me);
        order.setStatus(OrderStatus.PICKED_UP);

        AppException ex = assertThrows(AppException.class,
                () -> orderService.markOrderAsDelivered(100, DeliverOrderRequest.builder().proofImageUrls(List.of(" ", "abc")).build()));
        assertEquals(ErrorCode.DELIVERY_PROOF_REQUIRED, ex.getErrorCode());
    }

    @Test
    void giaoThanhCong_ngoaiBanKinhGeofence_biChan() {
        order.setShipper(me);
        order.setStatus(OrderStatus.PICKED_UP);
        order.setShippingLatitude(10.7725);
        order.setShippingLongitude(106.6578);

        // Shipper ở vị trí cách ~2.3km (> 500m)
        DeliverOrderRequest req = DeliverOrderRequest.builder()
                .proofImageUrls(List.of("https://img.com/pod.jpg"))
                .latitude(10.7900)
                .longitude(106.6578)
                .build();

        AppException ex = assertThrows(AppException.class, () -> orderService.markOrderAsDelivered(100, req));
        assertEquals(ErrorCode.DELIVERY_GEOFENCE_EXCEEDED, ex.getErrorCode());
        assertNotNull(ex.getData());
        assertTrue(ex.getData() instanceof java.util.Map);
        java.util.Map<?, ?> data = (java.util.Map<?, ?>) ex.getData();
        assertEquals(500L, ((Number) data.get("allowedRadiusMeters")).longValue());
        assertTrue(((Number) data.get("currentDistanceMeters")).longValue() > 500);
    }

    @Test
    void giaoThanhCong_khongXacDinhDuocViTri_biChan() {
        order.setShipper(me);
        order.setStatus(OrderStatus.PICKED_UP);
        order.setShippingLatitude(10.7725);
        order.setShippingLongitude(106.6578);

        when(shipperService.getLastPosition(7)).thenReturn(null);

        DeliverOrderRequest req = DeliverOrderRequest.builder()
                .proofImageUrls(List.of("https://img.com/pod.jpg"))
                .build();

        AppException ex = assertThrows(AppException.class, () -> orderService.markOrderAsDelivered(100, req));
        assertEquals(ErrorCode.DELIVERY_LOCATION_REQUIRED, ex.getErrorCode());
    }

    @Test
    void giaoThanhCong_trongBanKinhGeofence_choPhep() {
        order.setShipper(me);
        order.setStatus(OrderStatus.PICKED_UP);
        order.setShippingLatitude(10.7725);
        order.setShippingLongitude(106.6578);

        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> inv.getArgument(0));

        // Shipper cách ~15m (trong 500m)
        DeliverOrderRequest req = DeliverOrderRequest.builder()
                .proofImageUrls(List.of("https://img.com/pod.jpg"))
                .latitude(10.7726)
                .longitude(106.6579)
                .build();

        assertDoesNotThrow(() -> orderService.markOrderAsDelivered(100, req));
        assertEquals(OrderStatus.DELIVERED, order.getStatus());
        assertNotNull(order.getDeliveredAt());
    }

    @Test
    void giaoThatBai_khongLienLacDuoc_canItNhat3CuocGoi() {
        order.setShipper(me);
        order.setStatus(OrderStatus.PICKED_UP);
        FailOrderRequest req = FailOrderRequest.builder()
                .reason(DeliveryFailReason.KHONG_LIEN_LAC_DUOC).callAttempts(2)
                .proofImageUrls(List.of("https://img/1.jpg")).build();

        AppException ex = assertThrows(AppException.class, () -> orderService.markOrderAsFailed(100, req));
        assertEquals(ErrorCode.FAIL_CALL_ATTEMPTS_REQUIRED, ex.getErrorCode());
    }

    @Test
    void giaoThatBai_lyDoKhac_batBuocGhiChu() {
        order.setShipper(me);
        order.setStatus(OrderStatus.SHIPPING);
        FailOrderRequest req = FailOrderRequest.builder().reason(DeliveryFailReason.KHAC)
                .proofImageUrls(List.of("https://img/1.jpg")).build();

        AppException ex = assertThrows(AppException.class, () -> orderService.markOrderAsFailed(100, req));
        assertEquals(ErrorCode.FAIL_NOTE_REQUIRED, ex.getErrorCode());
    }

    @Test
    void chang_giao_dung_theo_trang_thai() {
        assertEquals("TO_SHOP", ShipperServiceImpl.phaseOf(OrderStatus.SHIPPING));
        assertEquals("TO_BUYER", ShipperServiceImpl.phaseOf(OrderStatus.PICKED_UP));
        assertEquals("DELIVERED", ShipperServiceImpl.phaseOf(OrderStatus.DELIVERED));
    }

    @Test
    void eta_tinh_theo_toc_do_trung_binh() {
        assertEquals(0, GeoUtils.etaMinutes(0));
        assertEquals(1, GeoUtils.etaMinutes(0.1));
        assertEquals(12, GeoUtils.etaMinutes(5.0));
        // 1 độ vĩ ~ 111 km đường chim bay
        assertEquals(111, Math.round(GeoUtils.haversineKm(10, 106, 11, 106)));
    }
}
