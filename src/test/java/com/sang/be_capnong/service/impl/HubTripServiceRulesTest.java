package com.sang.be_capnong.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sang.be_capnong.dto.request.hub.HubPhotoRequest;
import com.sang.be_capnong.dto.request.hub.HubTripBoxRequest;
import com.sang.be_capnong.dto.request.hub.HubTripLocationActionRequest;
import com.sang.be_capnong.dto.request.hub.HubTripStop;
import com.sang.be_capnong.dto.response.hub.HubTripResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.*;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.AdminScopeService;
import com.sang.be_capnong.service.NotificationService;
import com.sang.be_capnong.service.ShipperTaskGuard;
import com.sang.be_capnong.service.campaign.CampaignEscrowService;
import com.sang.be_capnong.service.campaign.CampaignShippingCalculator;
import com.sang.be_capnong.service.campaign.HubTripFeeCalculator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class HubTripServiceRulesTest {

    @Mock HubTripRepository tripRepository;
    @Mock CampaignRepository campaignRepository;
    @Mock UserRepository userRepository;
    @Mock NotificationService notificationService;
    @Mock HubTripFeeCalculator feeCalculator;
    @Mock CampaignEscrowService escrowService;
    @Mock CampaignShippingCalculator shippingCalculator;
    @Mock PreOrderRepository preOrderRepository;
    @Mock CampaignDepositRepository depositRepository;
    @Mock DeliveryHubRepository hubRepository;
    @Mock AdminScopeService adminScopeService;
    @Mock ShipperTaskGuard shipperTaskGuard;
    @Mock ShipperLocationRepository shipperLocationRepository;

    HubTripServiceImpl service;
    ObjectMapper objectMapper = new ObjectMapper();

    User driver;
    User hubAdmin;
    User campAdmin;
    User buyer;
    Campaign campaign;
    DeliveryHub hub1;
    PreOrder order1;
    HubTrip trip;

    @BeforeEach
    void setUp() throws Exception {
        service = new HubTripServiceImpl(
                tripRepository, campaignRepository, userRepository, notificationService,
                objectMapper, feeCalculator, escrowService, shippingCalculator,
                preOrderRepository, depositRepository, hubRepository, adminScopeService,
                shipperTaskGuard, shipperLocationRepository
        );

        Role shipperRole = Role.builder().id(1).name("SHIPPER").build();
        Role adminRole = Role.builder().id(2).name("ADMIN").build();
        driver = User.builder().id(7).fullName("Tài xế Minh").role(shipperRole).status(UserStatus.ACTIVE)
                .vehicleType("TRUCK_1T").build();
        hub1 = DeliveryHub.builder().hubId(10).name("Hub Thủ Đức").address("20 Võ Văn Ngân")
                .latitude(10.8505).longitude(106.7719).build();
        hubAdmin = User.builder().id(20).fullName("QL Hub TĐ").role(adminRole).status(UserStatus.ACTIVE)
                .managedHub(hub1).build();
        buyer = User.builder().id(30).fullName("Chị Lan").build();

        campaign = Campaign.builder()
                .campaignId(5).code("CD-05").title("Giải cứu xoài")
                .status(CampaignStatus.FULFILLING)
                .collectionSiteName("Điểm tập kết Thủ Đức")
                .collectionSiteAddress("Chợ Đầu Mối Thủ Đức")
                .collectionSiteLatitude(10.8670)
                .collectionSiteLongitude(106.7420)
                .build();
        campAdmin = User.builder().id(21).fullName("QL Chiến dịch").role(adminRole).status(UserStatus.ACTIVE)
                .managedCampaign(campaign).build();

        order1 = PreOrder.builder()
                .preOrderId(101).code("PO-101").campaign(campaign).buyer(buyer)
                .hub(hub1).crateSize(CrateSize.KG_10).crateQuantity(2)
                .totalKg(new BigDecimal("20")).status(PreOrderStatus.READY)
                .build();

        HubTripStop stop1 = HubTripStop.builder()
                .hubId(10).hubName("Hub Thủ Đức").hubAddress("20 Võ Văn Ngân")
                .hubLatitude(10.8505).hubLongitude(106.7719)
                .kg(20.0).orderCount(1).orderIds(List.of(101))
                .build();

        trip = HubTrip.builder()
                .tripId(50).campaign(campaign).tripNo(1)
                .pickupDate(LocalDate.now())
                .totalKg(new BigDecimal("20.00"))
                .stopsJson(objectMapper.writeValueAsString(List.of(stop1)))
                .status(HubTripStatus.ACCEPTED)
                .confirmed(true)
                .driver(driver)
                .build();

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("7", null, List.of()));

        when(tripRepository.findByIdForUpdate(50)).thenReturn(Optional.of(trip));
        when(tripRepository.save(any(HubTrip.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findById(7)).thenReturn(Optional.of(driver));
        when(preOrderRepository.findAllById(anyIterable())).thenReturn(List.of(order1));
        when(hubRepository.findById(10)).thenReturn(Optional.of(hub1));
        when(userRepository.findByRole_NameAndStatusAndManagedHubIsNull("ADMIN", UserStatus.ACTIVE)).thenReturn(List.of());
        when(userRepository.findByRole_NameAndStatusAndManagedCampaign_CampaignId("ADMIN", UserStatus.ACTIVE, 5))
                .thenReturn(List.of(campAdmin));
        when(userRepository.findByRole_NameAndStatusAndManagedHub_HubId("ADMIN", UserStatus.ACTIVE, 10))
                .thenReturn(List.of(hubAdmin));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void release_blockedWhenConfirmedAndPickupDateReached() {
        AppException ex = assertThrows(AppException.class, () -> service.release(50));
        assertEquals(ErrorCode.HUB_TRIP_RELEASE_LOCKED, ex.getErrorCode());
    }

    @Test
    void release_allowedBeforePickupDate_andResetsState() {
        trip.setPickupDate(LocalDate.now().plusDays(1));
        trip.setConfirmed(false);

        HubTripResponse res = service.release(50);

        assertEquals("OPEN", res.getStatus());
        assertNull(trip.getDriver());
        assertNull(trip.getLoadedBoxes());
        assertTrue(trip.getDeclinedDriverIds().contains("7"));
    }

    @Test
    void loadBoxes_blockedBeforeArriveSite() {
        AppException ex = assertThrows(AppException.class,
                () -> service.loadBoxes(50, HubTripBoxRequest.builder().orderId(101).loaded(List.of(1, 2)).build()));
        assertEquals(ErrorCode.HUB_TRIP_NOT_ARRIVED_SITE, ex.getErrorCode());
    }

    @Test
    void arriveSite_blockedWhenOutside500mGeofence() {
        // Cách điểm tập kết ~2.5km
        HubTripLocationActionRequest farReq = HubTripLocationActionRequest.builder()
                .latitude(10.8900).longitude(106.7420).build();

        AppException ex = assertThrows(AppException.class, () -> service.arriveSite(50, farReq));
        assertEquals(ErrorCode.DELIVERY_GEOFENCE_EXCEEDED, ex.getErrorCode());
    }

    @Test
    void arriveSite_blockedWhenOrdersNotDispatchedToReady() {
        order1.setStatus(PreOrderStatus.PROCESSING);
        HubTripLocationActionRequest nearReq = HubTripLocationActionRequest.builder()
                .latitude(10.8671).longitude(106.7421).build();

        AppException ex = assertThrows(AppException.class, () -> service.arriveSite(50, nearReq));
        assertEquals(ErrorCode.CAMPAIGN_ORDERS_NOT_PACKED, ex.getErrorCode());
    }

    @Test
    void fullFlow_arriveSite_loadBoxes_start_notifiesHubAdminAndBuyer() {
        HubTripLocationActionRequest nearSite = HubTripLocationActionRequest.builder()
                .latitude(10.8671).longitude(106.7421).build();

        HubTripResponse arrived = service.arriveSite(50, nearSite);
        assertEquals("ARRIVED_AT_SITE", arrived.getStatus());
        assertNotNull(arrived.getArrivedAtSiteAt());

        // Chưa đủ thùng -> không cho chạy
        AppException missingBoxes = assertThrows(AppException.class,
                () -> service.start(50, HubPhotoRequest.builder()
                        .photoUrl("https://img/load.jpg").latitude(10.8671).longitude(106.7421).build()));
        assertEquals(ErrorCode.HUB_TRIP_BOXES_MISSING, missingBoxes.getErrorCode());

        // Bốc đủ 2 thùng
        service.loadBoxes(50, HubTripBoxRequest.builder().orderId(101).loaded(List.of(1, 2)).build());

        // Báo thiếu đang treo -> không cho lách để chạy
        trip.setShortageReportedAt(LocalDateTime.now());
        AppException shortagePending = assertThrows(AppException.class,
                () -> service.start(50, HubPhotoRequest.builder()
                        .photoUrl("https://img/load.jpg").latitude(10.8671).longitude(106.7421).build()));
        assertEquals(ErrorCode.HUB_TRIP_SHORTAGE_PENDING, shortagePending.getErrorCode());
        trip.setShortageReportedAt(null);

        // Bắt đầu chạy ra hub
        HubTripResponse started = service.start(50, HubPhotoRequest.builder()
                .photoUrl("https://img/load.jpg").latitude(10.8671).longitude(106.7421).build());
        assertEquals("IN_TRANSIT", started.getStatus());

        // Verify HUB_ADMIN nhận thông báo HUB_TRIP_IN_TRANSIT với tripId = 50
        verify(notificationService).sendNotificationToUser(
                eq(hubAdmin), anyString(), anyString(), eq(HubTripServiceImpl.NOTI_IN_TRANSIT), eq(50));
        // Verify CAMPAIGN_ADMIN nhận thông báo HUB_TRIP_IN_TRANSIT với tripId = 50
        verify(notificationService).sendNotificationToUser(
                eq(campAdmin), anyString(), anyString(), eq(HubTripServiceImpl.NOTI_IN_TRANSIT), eq(50));
        // Verify Buyer nhận thông báo xe đang chở ra hub
        verify(notificationService).sendNotificationToUser(
                eq(buyer), contains("chở ra hub"), anyString(), eq("HUB_TRIP"), eq(5));
    }

    @Test
    void arriveStop_blockedWhenOutside500mGeofenceOfHub() {
        trip.setStatus(HubTripStatus.IN_TRANSIT);
        AppException ex = assertThrows(AppException.class,
                () -> service.arriveStop(50, 10, HubPhotoRequest.builder()
                        .photoUrl("https://img/hub.jpg").latitude(10.8670).longitude(106.7420).build()));
        assertEquals(ErrorCode.DELIVERY_GEOFENCE_EXCEEDED, ex.getErrorCode());
    }

    @Test
    void tryFinishTripOnHubReceived_ignoresUnstartedAcceptedTrip() {
        order1.setHubReceivedAt(LocalDateTime.now());
        trip.setStatus(HubTripStatus.ACCEPTED);
        when(tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(5, HubTripStatus.CANCELLED))
                .thenReturn(List.of(trip));

        service.tryFinishTripOnHubReceived(5, 10, List.of(101));

        assertEquals(HubTripStatus.ACCEPTED, trip.getStatus());
        assertNull(trip.getPaidAt());
        verify(escrowService, never()).payHubTrip(any(), anyString(), any(), any());
    }

    @Test
    void resolveShortageDepartPartial_cancelsTripWhenZeroBoxesLoaded() {
        trip.setStatus(HubTripStatus.ARRIVED_AT_SITE);
        trip.setShortageReportedAt(LocalDateTime.now());
        trip.setShortageNote("Hết sạch thùng");
        trip.setLoadedBoxes(null);
        when(campaignRepository.findByIdForUpdate(5)).thenReturn(Optional.of(campaign));
        when(preOrderRepository.findByIdForUpdate(101)).thenReturn(Optional.of(order1));
        when(depositRepository.findByPreOrderIdForUpdate(101)).thenReturn(Optional.empty());

        HubTripResponse res = service.resolveShortageDepartPartial(50);

        assertEquals("CANCELLED", res.getStatus());
        assertEquals("CANCELLED_EMPTY", res.getShortageResolution());
        assertEquals(PreOrderStatus.CANCELLED, order1.getStatus());
        verify(notificationService).sendNotificationToUser(eq(driver), anyString(), anyString(), eq("HUB_TRIP"), eq(5));
    }

    @Test
    void arriveStop_multiHubRequiresAdminConfirmBeforeStop2AndSendsNextLegNotificationOnConfirm() throws Exception {
        DeliveryHub hub2 = DeliveryHub.builder().hubId(11).name("Hub 2").address("456 Lê Lợi")
                .latitude(10.805).longitude(106.712).build();
        User hub2Admin = User.builder().id(22).fullName("QL Hub 2").role(hubAdmin.getRole()).status(UserStatus.ACTIVE)
                .managedHub(hub2).build();
        when(userRepository.findByRole_NameAndStatusAndManagedHub_HubId("ADMIN", UserStatus.ACTIVE, 11))
                .thenReturn(List.of(hub2Admin));

        HubTripStop s1 = HubTripStop.builder().hubId(10).hubName("Hub 1").hubLatitude(10.850).hubLongitude(106.772)
                .orderIds(List.of(101)).build();
        HubTripStop s2 = HubTripStop.builder().hubId(11).hubName("Hub 2").hubLatitude(10.805).hubLongitude(106.712)
                .orderIds(List.of(102)).build();
        PreOrder order2 = PreOrder.builder().preOrderId(102).campaign(campaign).hub(hub2).status(PreOrderStatus.READY).build();
        trip.setStatus(HubTripStatus.IN_TRANSIT);
        trip.setStopsJson(objectMapper.writeValueAsString(List.of(s1, s2)));
        when(tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(5, HubTripStatus.CANCELLED))
                .thenReturn(List.of(trip));
        when(preOrderRepository.findAllById(List.of(101))).thenReturn(List.of(order1));
        when(preOrderRepository.findAllById(List.of(102))).thenReturn(List.of(order2));
        when(preOrderRepository.findAllById(List.of(101, 102))).thenReturn(List.of(order1, order2));

        // Chưa giao Hub 1 -> chặn giao Hub 2
        AppException blockedBeforeStop1 = assertThrows(AppException.class, () -> service.arriveStop(50, 11,
                HubPhotoRequest.builder().photoUrl("https://img/h2.jpg").latitude(10.805).longitude(106.712).build()));
        assertEquals(ErrorCode.HUB_PREVIOUS_STOP_NOT_CONFIRMED, blockedBeforeStop1.getErrorCode());

        // Tài xế tới Hub 1 (Admin Hub 1 CHƯA xác nhận: order1.hubReceivedAt == null)
        service.arriveStop(50, 10, HubPhotoRequest.builder()
                .photoUrl("https://img/h1.jpg").latitude(10.850).longitude(106.772).build());

        // Vẫn chặn tài xế đi tiếp Hub 2 và KHÔNG bắn thông báo NOTI_NEXT_LEG sang Hub 2 sớm
        verify(notificationService, never()).sendNotificationToUser(
                any(), anyString(), anyString(), eq(HubTripServiceImpl.NOTI_NEXT_LEG), any());
        AppException blockedAwaitingAdmin1 = assertThrows(AppException.class, () -> service.arriveStop(50, 11,
                HubPhotoRequest.builder().photoUrl("https://img/h2.jpg").latitude(10.805).longitude(106.712).build()));
        assertEquals(ErrorCode.HUB_PREVIOUS_STOP_NOT_CONFIRMED, blockedAwaitingAdmin1.getErrorCode());

        // Admin Hub 1 kiểm hàng & xác nhận nhận hàng -> lúc này mới báo tài xế + bắn NOTI_NEXT_LEG sang Hub 2
        order1.setHubReceivedAt(LocalDateTime.now());
        service.tryFinishTripOnHubReceived(5, 10, List.of(101));

        verify(notificationService).sendNotificationToUser(
                eq(driver), contains("kiểm nhận xong"), anyString(), eq("HUB_TRIP"), eq(5));
        verify(notificationService).sendNotificationToUser(
                eq(hub2Admin), anyString(), anyString(), eq(HubTripServiceImpl.NOTI_NEXT_LEG), eq(50));
        verify(notificationService).sendNotificationToUser(
                eq(campAdmin), anyString(), anyString(), eq(HubTripServiceImpl.NOTI_NEXT_LEG), eq(50));

        // Tài xế bây giờ được phép giao tiếp Hub 2
        HubTripResponse res = service.arriveStop(50, 11, HubPhotoRequest.builder()
                .photoUrl("https://img/h2.jpg").latitude(10.805).longitude(106.712).build());
        assertEquals("DELIVERED", res.getStatus());
        assertNull(trip.getPaidAt());
        verify(notificationService).sendNotificationToUser(
                eq(driver), contains("hoàn tất giao chuyến Xe 1"), anyString(), eq("HUB_TRIP"), eq(5));
    }
}
