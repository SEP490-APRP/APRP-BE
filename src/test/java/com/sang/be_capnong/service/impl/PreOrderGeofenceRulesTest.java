package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.request.campaign.PreOrderCrateRequest;
import com.sang.be_capnong.dto.request.campaign.PreOrderDeliveryRequest;
import com.sang.be_capnong.dto.request.campaign.ShipperHubRejectRequest;
import com.sang.be_capnong.dto.response.campaign.PreOrderResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.*;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.AdminScopeService;
import com.sang.be_capnong.service.GoogleMapService;
import com.sang.be_capnong.service.NotificationService;
import com.sang.be_capnong.service.ShipperService;
import com.sang.be_capnong.service.ShipperTaskGuard;
import com.sang.be_capnong.service.campaign.CampaignEscrowService;
import com.sang.be_capnong.service.campaign.CampaignShippingCalculator;
import com.sang.be_capnong.service.campaign.DeliveryHubService;
import com.sang.be_capnong.service.campaign.HubTripService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import vn.payos.PayOS;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PreOrderGeofenceRulesTest {

    @Mock CampaignRepository campaignRepository;
    @Mock CampaignFarmRegistrationRepository registrationRepository;
    @Mock PreOrderRepository preOrderRepository;
    @Mock PreOrderDamageClaimRepository damageClaimRepository;
    @Mock CampaignDepositRepository depositRepository;
    @Mock PaymentRepository paymentRepository;
    @Mock CategoryRepository categoryRepository;
    @Mock ProductRepository productRepository;
    @Mock UserRepository userRepository;
    @Mock CampaignProposalRepository proposalRepository;
    @Mock CampaignProposalMemberRepository proposalMemberRepository;
    @Mock NotificationService notificationService;
    @Mock CampaignEscrowService escrowService;
    @Mock CampaignShippingCalculator shippingCalculator;
    @Mock ShipperLocationRepository shipperLocationRepository;
    @Mock PayOS payOS;
    @Mock DeliveryHubService hubService;
    @Mock HubTripService hubTripService;
    @Mock AdminScopeService adminScopeService;
    @Mock ShipperTaskGuard shipperTaskGuard;
    @Mock RoleRepository roleRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock GoogleMapService googleMapService;
    @Mock ShipperService shipperService;
    @Mock SimpMessagingTemplate messagingTemplate;

    CampaignServiceImpl service;

    User shipper;
    User buyer;
    Campaign campaign;
    DeliveryHub hub;
    PreOrder order;

    @BeforeEach
    void setUp() {
        service = new CampaignServiceImpl(
                campaignRepository, registrationRepository, preOrderRepository, damageClaimRepository,
                depositRepository, paymentRepository, categoryRepository, productRepository, userRepository,
                proposalRepository, proposalMemberRepository, notificationService, escrowService,
                shippingCalculator, shipperLocationRepository, payOS, hubService, hubTripService,
                adminScopeService, shipperTaskGuard, roleRepository, passwordEncoder,
                googleMapService, shipperService, messagingTemplate
        );
        ReflectionTestUtils.setField(service, "shipperFeeRate", new BigDecimal("0.03"));
        ReflectionTestUtils.setField(service, "failedTripRate", new BigDecimal("0.5"));

        Role shipperRole = Role.builder().id(1).name("SHIPPER").build();
        shipper = User.builder().id(9).fullName("Shipper Test").role(shipperRole).status(UserStatus.ACTIVE).build();
        buyer = User.builder().id(30).fullName("Buyer Test").build();
        hub = DeliveryHub.builder().hubId(10).name("Hub Thủ Đức").address("20 Võ Văn Ngân")
                .latitude(10.8505).longitude(106.7719).build();
        campaign = Campaign.builder().campaignId(5).code("CD-05").title("Giải cứu cam")
                .status(CampaignStatus.FULFILLING).build();

        order = PreOrder.builder()
                .preOrderId(101).code("PO-101").campaign(campaign).buyer(buyer).hub(hub).shipper(shipper)
                .crateSize(CrateSize.KG_10).crateQuantity(2).totalKg(new BigDecimal("20"))
                .unitPrice(new BigDecimal("10000")).totalAmount(new BigDecimal("200000"))
                .depositAmount(new BigDecimal("60000")).remainingAmount(new BigDecimal("140000"))
                .shippingAddress("123 Lê Văn Việt, Thủ Đức")
                .shippingLatitude(10.8450).shippingLongitude(106.7900)
                .status(PreOrderStatus.READY)
                .hubReceivedAt(LocalDateTime.now().minusHours(1))
                .codReservedAmount(new BigDecimal("140000"))
                .build();

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("9", null, List.of()));

        when(userRepository.findById(9)).thenReturn(Optional.of(shipper));
        when(preOrderRepository.findByIdForUpdate(101)).thenReturn(Optional.of(order));
        when(preOrderRepository.save(any(PreOrder.class))).thenAnswer(inv -> inv.getArgument(0));
        when(depositRepository.findByPreOrder_PreOrderId(101)).thenReturn(Optional.empty());
        when(damageClaimRepository.findByPreOrder_PreOrderIdOrderByCreatedAtDesc(101)).thenReturn(List.of());
        when(escrowService.payShipper(any(), any(), any(), any())).thenReturn(new BigDecimal("20000"));
        when(shippingCalculator.baseFee(anyDouble())).thenReturn(new BigDecimal("15000"));
        when(shippingCalculator.vehicleSurcharge(any())).thenReturn(BigDecimal.ZERO);
        when(shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(shipper)).thenReturn(Optional.empty());
        when(preOrderRepository.existsByShipper_IdAndStatusIn(eq(9), anyCollection())).thenReturn(false);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void pickupPreOrder_blockedWhenNoGps() {
        PreOrderCrateRequest req = PreOrderCrateRequest.builder().crates(List.of(1, 2)).build();
        AppException ex = assertThrows(AppException.class, () -> service.pickupPreOrder(101, req));
        assertEquals(ErrorCode.DELIVERY_LOCATION_REQUIRED, ex.getErrorCode());
    }

    @Test
    void pickupPreOrder_blockedWhenOutside500mFromHub() {
        PreOrderCrateRequest req = PreOrderCrateRequest.builder()
                .crates(List.of(1, 2))
                .latitude(10.8700).longitude(106.7719) // > 2km
                .build();
        AppException ex = assertThrows(AppException.class, () -> service.pickupPreOrder(101, req));
        assertEquals(ErrorCode.DELIVERY_GEOFENCE_EXCEEDED, ex.getErrorCode());
    }

    @Test
    void pickupPreOrder_succeedsWithin500mFromHub() {
        PreOrderCrateRequest req = PreOrderCrateRequest.builder()
                .crates(List.of(1, 2))
                .latitude(10.8506).longitude(106.7720)
                .build();
        PreOrderResponse res = service.pickupPreOrder(101, req);
        assertEquals("SHIPPING", res.getStatus());
        assertNotNull(order.getPickedUpAt());
    }

    @Test
    void deliverPreOrder_blockedWhenOutside500mFromBuyer() {
        order.setStatus(PreOrderStatus.SHIPPING);
        PreOrderDeliveryRequest req = PreOrderDeliveryRequest.builder()
                .podImageUrl("https://img/pod.jpg")
                .latitude(10.8505).longitude(106.7719) // Hub location (~2km away)
                .build();
        AppException ex = assertThrows(AppException.class, () -> service.deliverPreOrder(101, req));
        assertEquals(ErrorCode.DELIVERY_GEOFENCE_EXCEEDED, ex.getErrorCode());
    }

    @Test
    void deliverPreOrder_usesFreshShipperLocationFallback_andClearsPhaseWhenBatchDone() {
        order.setStatus(PreOrderStatus.SHIPPING);
        ShipperLocation freshLoc = ShipperLocation.builder()
                .id(1).shipper(shipper).latitude(10.8451).longitude(106.7901)
                .gpsOff(false).deliveryPhase("TO_BUYER").updatedAt(LocalDateTime.now().minusSeconds(10))
                .build();
        when(shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(shipper))
                .thenReturn(Optional.of(freshLoc));

        PreOrderResponse res = service.deliverPreOrder(101, PreOrderDeliveryRequest.builder()
                .podImageUrl("https://img/pod.jpg").build());

        assertEquals("DELIVERED", res.getStatus());
        assertNull(freshLoc.getDeliveryPhase());
        verify(shipperLocationRepository).save(freshLoc);
    }

    @Test
    void deliverPreOrder_blockedWhenFallbackLocationHasGpsOff() {
        order.setStatus(PreOrderStatus.SHIPPING);
        ShipperLocation offLoc = ShipperLocation.builder()
                .id(1).shipper(shipper).latitude(10.8451).longitude(106.7901)
                .gpsOff(true).updatedAt(LocalDateTime.now().minusSeconds(10))
                .build();
        when(shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(shipper))
                .thenReturn(Optional.of(offLoc));

        AppException ex = assertThrows(AppException.class, () -> service.deliverPreOrder(101,
                PreOrderDeliveryRequest.builder().podImageUrl("https://img/pod.jpg").build()));
        assertEquals(ErrorCode.DELIVERY_LOCATION_REQUIRED, ex.getErrorCode());
    }

    @Test
    void failPreOrder_enforces500mGeofenceAtBuyer() {
        order.setStatus(PreOrderStatus.SHIPPING);
        PreOrderDeliveryRequest farReq = PreOrderDeliveryRequest.builder()
                .reason("Khách không nghe máy")
                .podImageUrl("https://img/fail-proof.jpg")
                .latitude(10.8505).longitude(106.7719)
                .build();
        AppException ex = assertThrows(AppException.class, () -> service.failPreOrder(101, farReq));
        assertEquals(ErrorCode.DELIVERY_GEOFENCE_EXCEEDED, ex.getErrorCode());

        PreOrderDeliveryRequest nearReq = PreOrderDeliveryRequest.builder()
                .reason("Khách không nghe máy")
                .podImageUrl("https://img/fail-proof.jpg")
                .latitude(10.8450).longitude(106.7900)
                .build();
        PreOrderResponse ok = service.failPreOrder(101, nearReq);
        assertEquals("FAILED", ok.getStatus());
        assertTrue(Boolean.TRUE.equals(order.getReturnToHubRequired()));
    }

    @Test
    void failPreOrder_blockedWhenProofPhotoMissingOrInvalid() {
        order.setStatus(PreOrderStatus.SHIPPING);
        PreOrderDeliveryRequest noPhoto = PreOrderDeliveryRequest.builder()
                .reason("Khách không nghe máy")
                .latitude(10.8450).longitude(106.7900)
                .build();
        AppException ex = assertThrows(AppException.class, () -> service.failPreOrder(101, noPhoto));
        assertEquals(ErrorCode.PRE_ORDER_POD_REQUIRED, ex.getErrorCode());
    }

    @Test
    void isDamagedFailReason_doesNotFalseMatchKhong() {
        assertFalse(CampaignServiceImpl.isDamagedFailReason("Khach khong nghe may"));
        assertFalse(CampaignServiceImpl.isDamagedFailReason("Khong lien lac duoc nguoi nhan"));
        assertFalse(CampaignServiceImpl.isDamagedFailReason("Giao o phong 202"));
        assertTrue(CampaignServiceImpl.isDamagedFailReason("Hàng bị hỏng khi vận chuyển"));
        assertTrue(CampaignServiceImpl.isDamagedFailReason("Hang bi hong dap nat"));
    }

    @Test
    void failPreOrder_damagedReturnHoldsCodReserve() {
        order.setStatus(PreOrderStatus.SHIPPING);
        PreOrderDeliveryRequest damagedReq = PreOrderDeliveryRequest.builder()
                .reason("Hàng hư hỏng khi vận chuyển")
                .podImageUrl("https://img/damaged.jpg")
                .damagedReturn(true)
                .latitude(10.8450).longitude(106.7900)
                .build();
        PreOrderResponse res = service.failPreOrder(101, damagedReq);
        assertEquals("FAILED", res.getStatus());
        assertTrue(Boolean.TRUE.equals(order.getReturnToHubRequired()));
        assertNotNull(order.getCodReservedAmount());
        verify(escrowService, never()).releaseShipperCod(any(), any());
    }

    @Test
    void rejectPreOrderAtHub_blockedWhenPhotoMissing() {
        ShipperHubRejectRequest noPhoto = ShipperHubRejectRequest.builder()
                .reason("Thùng rách")
                .latitude(10.8505).longitude(106.7719)
                .build();
        AppException ex = assertThrows(AppException.class, () -> service.rejectPreOrderAtHub(101, noPhoto));
        assertEquals(ErrorCode.PRE_ORDER_POD_REQUIRED, ex.getErrorCode());
    }

    @Test
    void failPreOrder_blockedWhenReasonBlank() {
        order.setStatus(PreOrderStatus.SHIPPING);
        PreOrderDeliveryRequest noReasonReq = PreOrderDeliveryRequest.builder()
                .reason("   ")
                .latitude(10.8450).longitude(106.7900)
                .build();
        AppException ex = assertThrows(AppException.class, () -> service.failPreOrder(101, noReasonReq));
        assertEquals(ErrorCode.FAIL_REASON_REQUIRED, ex.getErrorCode());
    }

    @Test
    void rejectPreOrderAtHub_enforces500mGeofenceAtHub() {
        ShipperHubRejectRequest farReject = ShipperHubRejectRequest.builder()
                .reason("Thùng dập nát")
                .photoUrl("https://img/reject.jpg")
                .latitude(10.8700).longitude(106.7719)
                .build();
        AppException ex = assertThrows(AppException.class, () -> service.rejectPreOrderAtHub(101, farReject));
        assertEquals(ErrorCode.DELIVERY_GEOFENCE_EXCEEDED, ex.getErrorCode());

        ShipperHubRejectRequest nearReject = ShipperHubRejectRequest.builder()
                .reason("Thùng dập nát")
                .photoUrl("https://img/reject.jpg")
                .latitude(10.8505).longitude(106.7719)
                .build();
        PreOrderResponse res = service.rejectPreOrderAtHub(101, nearReject);
        assertNull(res.getShipperId());
        assertNull(res.getHubReceivedAt());
    }

    @Test
    void validatePreOrderGeofence_rejectsPartialCoordinatePair() {
        order.setStatus(PreOrderStatus.SHIPPING);
        PreOrderDeliveryRequest partial = PreOrderDeliveryRequest.builder()
                .podImageUrl("https://img/pod.jpg")
                .latitude(10.8450)
                .build();
        AppException ex = assertThrows(AppException.class, () -> service.deliverPreOrder(101, partial));
        assertEquals(ErrorCode.DELIVERY_LOCATION_REQUIRED, ex.getErrorCode());
    }
}
