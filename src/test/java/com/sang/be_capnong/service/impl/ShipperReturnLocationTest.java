package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.entity.Order;
import com.sang.be_capnong.entity.ReturnRequest;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.OrderStatus;
import com.sang.be_capnong.enums.ReturnStatus;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.repository.OrderRepository;
import com.sang.be_capnong.repository.ReturnRequestRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.security.Principal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/** Quyền phát vị trí GPS của shipper với đơn đang hoàn trả (Khách ➔ Nhà vườn). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ShipperReturnLocationTest {

    private static final int ORDER_ID = 11;
    private static final int DELIVERY_SHIPPER_ID = 5;
    private static final int RETURN_SHIPPER_ID = 7;

    @Mock OrderRepository orderRepository;
    @Mock ReturnRequestRepository returnRequestRepository;

    @InjectMocks ShipperServiceImpl shipperService;

    private static User shipper(int id, UserStatus status) {
        User u = new User();
        u.setId(id);
        u.setStatus(status);
        return u;
    }

    private static Principal principal(int userId) {
        return () -> String.valueOf(userId);
    }

    /** Đơn đã giao xong, người mua đã gửi yêu cầu hoàn (trạng thái đơn REFUND_REQUESTED). */
    private void givenRefundRequestedOrder() {
        Order order = new Order();
        order.setOrderId(ORDER_ID);
        order.setStatus(OrderStatus.REFUND_REQUESTED);
        order.setShipper(shipper(DELIVERY_SHIPPER_ID, UserStatus.ACTIVE));
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));
    }

    private void givenActiveReturns(ReturnRequest... returns) {
        when(returnRequestRepository.findByOrderDetail_Order_OrderIdAndStatusIn(eq(ORDER_ID), anyCollection()))
                .thenReturn(List.of(returns));
    }

    private static ReturnRequest returnOf(User returnShipper, ReturnStatus status) {
        ReturnRequest r = new ReturnRequest();
        r.setShipper(returnShipper);
        r.setStatus(status);
        return r;
    }

    @Test
    void donHoan_shipperNhanHoanDangDiLay_duocPhatViTri() {
        givenRefundRequestedOrder();
        givenActiveReturns(returnOf(shipper(RETURN_SHIPPER_ID, UserStatus.ACTIVE), ReturnStatus.RETURN_SHIPPING));

        assertThat(shipperService.canPublishLocation(ORDER_ID, principal(RETURN_SHIPPER_ID))).isTrue();
    }

    @Test
    void donHoan_shipperDangChoHangVeVuon_duocPhatViTri() {
        givenRefundRequestedOrder();
        givenActiveReturns(returnOf(shipper(RETURN_SHIPPER_ID, UserStatus.ACTIVE), ReturnStatus.RETURN_PICKED_UP));

        assertThat(shipperService.canPublishLocation(ORDER_ID, principal(RETURN_SHIPPER_ID))).isTrue();
    }

    @Test
    void donHoan_shipperKhacKhongNhanHoan_biTuChoi() {
        givenRefundRequestedOrder();
        givenActiveReturns(returnOf(shipper(RETURN_SHIPPER_ID, UserStatus.ACTIVE), ReturnStatus.RETURN_SHIPPING));

        assertThat(shipperService.canPublishLocation(ORDER_ID, principal(99))).isFalse();
    }

    @Test
    void donHoan_shipperGiaoBanDau_khongConDuocPhatViTri() {
        givenRefundRequestedOrder();
        givenActiveReturns(returnOf(shipper(RETURN_SHIPPER_ID, UserStatus.ACTIVE), ReturnStatus.RETURN_SHIPPING));

        assertThat(shipperService.canPublishLocation(ORDER_ID, principal(DELIVERY_SHIPPER_ID))).isFalse();
    }

    @Test
    void donHoan_taiKhoanShipperBiKhoa_biTuChoi() {
        givenRefundRequestedOrder();
        givenActiveReturns(returnOf(shipper(RETURN_SHIPPER_ID, UserStatus.LOCKED), ReturnStatus.RETURN_SHIPPING));

        assertThat(shipperService.canPublishLocation(ORDER_ID, principal(RETURN_SHIPPER_ID))).isFalse();
    }

    @Test
    void donHoan_khongConYeuCauHoanDangChay_biTuChoi() {
        givenRefundRequestedOrder();
        givenActiveReturns();

        assertThat(shipperService.canPublishLocation(ORDER_ID, principal(RETURN_SHIPPER_ID))).isFalse();
    }

    @Test
    void donGiaoThuong_shipperDuocGan_vanDuocPhatViTri() {
        Order order = new Order();
        order.setOrderId(ORDER_ID);
        order.setStatus(OrderStatus.SHIPPING);
        order.setShipper(shipper(DELIVERY_SHIPPER_ID, UserStatus.ACTIVE));
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order));
        when(returnRequestRepository.findByOrderDetail_Order_OrderIdAndStatusIn(anyInt(), anyCollection()))
                .thenReturn(List.of());

        assertThat(shipperService.canPublishLocation(ORDER_ID, principal(DELIVERY_SHIPPER_ID))).isTrue();
    }

    @Test
    void changHoan_theoTrangThaiYeuCauHoan() {
        assertThat(ShipperServiceImpl.returnPhaseOf(ReturnStatus.RETURN_SHIPPING)).isEqualTo("TO_SHOP");
        assertThat(ShipperServiceImpl.returnPhaseOf(ReturnStatus.RETURN_PICKED_UP)).isEqualTo("TO_BUYER");
    }
}
