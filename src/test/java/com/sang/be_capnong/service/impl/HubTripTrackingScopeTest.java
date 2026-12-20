package com.sang.be_capnong.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sang.be_capnong.config.AdminHubScopeInterceptor;
import com.sang.be_capnong.config.CustomJwtDecoder;
import com.sang.be_capnong.config.WebSocketAuthChannelInterceptor;
import com.sang.be_capnong.dto.request.hub.HubTripLocationRequest;
import com.sang.be_capnong.dto.request.hub.HubTripStop;
import com.sang.be_capnong.dto.response.hub.HubTripLocationResponse;
import com.sang.be_capnong.dto.response.hub.HubTripTrackingResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.*;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.AdminScopeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class HubTripTrackingScopeTest {

    @Mock HubTripRepository tripRepository;
    @Mock PreOrderRepository preOrderRepository;
    @Mock UserRepository userRepository;
    @Mock ShipperLocationRepository shipperLocationRepository;
    @Mock AdminScopeService adminScopeService;
    @Mock org.springframework.beans.factory.ObjectProvider<AdminScopeService> adminScopeProvider;
    @Mock SimpMessagingTemplate messagingTemplate;
    @Mock CustomJwtDecoder customJwtDecoder;
    @Mock OrderRepository orderRepository;

    ObjectMapper objectMapper = new ObjectMapper();
    HubTripTrackingServiceImpl trackingService;
    WebSocketAuthChannelInterceptor wsInterceptor;

    Campaign campaign;
    DeliveryHub hub1;
    DeliveryHub hub2;
    PreOrder po1;
    PreOrder po2;
    User driver;
    User sysAdmin;
    User campAdmin;
    User hub1Admin;
    User hub2Admin;
    HubTrip multiHubTrip;

    @BeforeEach
    void setUp() throws Exception {
        trackingService = new HubTripTrackingServiceImpl(
                tripRepository, preOrderRepository, userRepository,
                shipperLocationRepository, adminScopeService, objectMapper, messagingTemplate);
        wsInterceptor = new WebSocketAuthChannelInterceptor(
                customJwtDecoder, userRepository, tripRepository, orderRepository, preOrderRepository, objectMapper);

        Role adminRole = Role.builder().id(1).name("ADMIN").build();
        Role shipperRole = Role.builder().id(2).name("SHIPPER").build();
        campaign = Campaign.builder().campaignId(5).title("Xoài Thủ Đức")
                .collectionSiteName("Điểm tập kết").collectionSiteLatitude(10.867).collectionSiteLongitude(106.742).build();
        hub1 = DeliveryHub.builder().hubId(10).name("Hub Thủ Đức").address("20 VVN")
                .latitude(10.850).longitude(106.772).build();
        hub2 = DeliveryHub.builder().hubId(11).name("Hub Bình Thạnh").address("120 Xô Viết")
                .latitude(10.805).longitude(106.712).build();

        driver = User.builder().id(7).fullName("Tài xế A").role(shipperRole).status(UserStatus.ACTIVE).build();
        sysAdmin = User.builder().id(1).role(adminRole).status(UserStatus.ACTIVE).build();
        campAdmin = User.builder().id(2).role(adminRole).status(UserStatus.ACTIVE).managedCampaign(campaign).build();
        hub1Admin = User.builder().id(3).role(adminRole).status(UserStatus.ACTIVE).managedHub(hub1).build();
        hub2Admin = User.builder().id(4).role(adminRole).status(UserStatus.ACTIVE).managedHub(hub2).build();

        po1 = PreOrder.builder().preOrderId(101).crateQuantity(3).status(PreOrderStatus.READY).hub(hub1).build();
        po2 = PreOrder.builder().preOrderId(102).crateQuantity(4).status(PreOrderStatus.READY).hub(hub2).build();

        HubTripStop s1 = HubTripStop.builder().hubId(10).hubName("Hub Thủ Đức").hubAddress("20 VVN")
                .hubLatitude(10.850).hubLongitude(106.772).kg(30.0).orderCount(1).orderIds(List.of(101)).build();
        HubTripStop s2 = HubTripStop.builder().hubId(11).hubName("Hub Bình Thạnh").hubAddress("120 Xô Viết")
                .hubLatitude(10.805).hubLongitude(106.712).kg(40.0).orderCount(1).orderIds(List.of(102)).build();

        multiHubTrip = HubTrip.builder()
                .tripId(50).campaign(campaign).tripNo(1).pickupDate(LocalDate.now())
                .totalKg(new BigDecimal("70.00")).status(HubTripStatus.IN_TRANSIT).confirmed(true)
                .driver(driver).stopsJson(objectMapper.writeValueAsString(List.of(s1, s2))).build();

        when(tripRepository.findById(50)).thenReturn(Optional.of(multiHubTrip));
        when(preOrderRepository.findAllById(List.of(101))).thenReturn(List.of(po1));
        when(preOrderRepository.findAllById(List.of(102))).thenReturn(List.of(po2));
        when(preOrderRepository.findAllById(List.of(101, 102))).thenReturn(List.of(po1, po2));
        when(shipperLocationRepository.findTopByHubTrip_TripIdOrderByUpdatedAtDesc(50))
                .thenReturn(Optional.of(ShipperLocation.builder().latitude(10.860).longitude(106.750).updatedAt(LocalDateTime.now()).build()));
        when(userRepository.findById(1)).thenReturn(Optional.of(sysAdmin));
        when(userRepository.findById(2)).thenReturn(Optional.of(campAdmin));
        when(userRepository.findById(3)).thenReturn(Optional.of(hub1Admin));
        when(userRepository.findById(4)).thenReturn(Optional.of(hub2Admin));
        when(userRepository.findById(7)).thenReturn(Optional.of(driver));
    }

    @Test
    void systemAdmin_isForbiddenFromAdminTracking() {
        when(adminScopeService.currentScope()).thenReturn(AdminScopeService.AdminScopeType.SYSTEM_ADMIN);

        AppException ex = assertThrows(AppException.class, () -> trackingService.getAdminTracking(50));
        assertEquals(ErrorCode.HUB_TRIP_TRACKING_FORBIDDEN, ex.getErrorCode());
    }

    @Test
    void campaignAdmin_seesFullMultiHubRoute() {
        when(adminScopeService.currentScope()).thenReturn(AdminScopeService.AdminScopeType.CAMPAIGN_ADMIN);
        when(adminScopeService.currentManagedCampaignId()).thenReturn(Optional.of(5));

        HubTripTrackingResponse res = trackingService.getAdminTracking(50);

        assertEquals("CAMPAIGN_ADMIN", res.getViewerScope());
        assertEquals("/topic/hub-trip/50/location", res.getWsTopic());
        assertEquals(2, res.getStops().size());
        assertFalse(res.getStops().get(0).isMasked());
        assertFalse(res.getStops().get(1).isMasked());
        assertTrue(res.isTrackingActive());
    }

    @Test
    void hub2Admin_seesHub1Masked_andOwnHubUnmasked() {
        when(adminScopeService.currentScope()).thenReturn(AdminScopeService.AdminScopeType.HUB_ADMIN);
        when(adminScopeService.currentManagedHubId()).thenReturn(Optional.of(11));

        HubTripTrackingResponse res = trackingService.getAdminTracking(50);

        assertEquals("HUB_ADMIN", res.getViewerScope());
        assertEquals("/topic/hub-trip/50/hub/11/location", res.getWsTopic());
        assertEquals(2, res.getStops().size());
        assertTrue(res.getStops().get(0).isMasked());
        assertEquals("Điểm dừng trung gian #1", res.getStops().get(0).getHubName());
        assertNull(res.getStops().get(0).getKg());
        assertFalse(res.getStops().get(1).isMasked());
        assertTrue(res.getStops().get(1).isOwnHub());
        assertEquals("Hub Bình Thạnh", res.getStops().get(1).getHubName());
        assertTrue(res.isTrackingActive());
    }

    @Test
    void hub1Admin_stopsTrackingOnceHub1Confirmed() throws Exception {
        HubTripStop s1Done = HubTripStop.builder().hubId(10).hubName("Hub Thủ Đức")
                .hubLatitude(10.850).hubLongitude(106.772).arrivedAt("2026-12-08T10:00:00")
                .orderIds(List.of(101)).build();
        HubTripStop s2 = HubTripStop.builder().hubId(11).hubName("Hub Bình Thạnh")
                .hubLatitude(10.805).hubLongitude(106.712).orderIds(List.of(102)).build();
        multiHubTrip.setStopsJson(objectMapper.writeValueAsString(List.of(s1Done, s2)));
        po1.setHubReceivedAt(LocalDateTime.now());

        when(adminScopeService.currentScope()).thenReturn(AdminScopeService.AdminScopeType.HUB_ADMIN);
        when(adminScopeService.currentManagedHubId()).thenReturn(Optional.of(10));

        HubTripTrackingResponse res = trackingService.getAdminTracking(50);

        assertEquals(1, res.getStops().size());
        assertFalse(res.isTrackingActive());
        assertNull(res.getLatitude());

        // Broadcast GPS mới: chỉ gửi cho campaign và hub 2, KHÔNG gửi cho hub 1 đã xong
        when(shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(driver)).thenReturn(Optional.empty());
        when(shipperLocationRepository.save(any(ShipperLocation.class))).thenAnswer(inv -> inv.getArgument(0));
        trackingService.updateAndBroadcastLocation(
                HubTripLocationRequest.builder().tripId(50).latitude(10.82).longitude(106.73).build(),
                new UsernamePasswordAuthenticationToken("7", null));

        verify(messagingTemplate).convertAndSend(eq("/topic/hub-trip/50/location"), any(HubTripLocationResponse.class));
        verify(messagingTemplate).convertAndSend(eq("/topic/hub-trip/50/hub/11/location"), any(HubTripLocationResponse.class));
        verify(messagingTemplate, never()).convertAndSend(eq("/topic/hub-trip/50/hub/10/location"), any(HubTripLocationResponse.class));
    }

    @Test
    void interceptorAndWebSocketAuth_enforceSubAdminScopes() {
        // HTTP Interceptor check
        when(adminScopeProvider.getIfAvailable()).thenReturn(adminScopeService);
        when(adminScopeService.currentScope()).thenReturn(AdminScopeService.AdminScopeType.HUB_ADMIN);
        AdminHubScopeInterceptor httpInterceptor = new AdminHubScopeInterceptor(adminScopeProvider);
        assertTrue(httpInterceptor.preHandle(new MockHttpServletRequest("GET", "/admin/hubs/10/incoming-trips"), new MockHttpServletResponse(), new Object()));
        assertTrue(httpInterceptor.preHandle(new MockHttpServletRequest("GET", "/admin/hub-trips/50/tracking"), new MockHttpServletResponse(), new Object()));

        // WebSocket SUBSCRIBE checks
        assertThrows(MessageDeliveryException.class, () -> wsInterceptor.preSend(subscribeMsg(1, "/topic/hub-trip/50/location", false), null));
        // Chặn wildcard & thiếu session
        assertThrows(MessageDeliveryException.class, () -> wsInterceptor.preSend(subscribeMsg(1, "/topic/hub-trip/**", false), null));
        assertThrows(MessageDeliveryException.class, () -> wsInterceptor.preSend(subscribeMsg(1, "/topic/hub-trip/*/location", false), null));
        assertThrows(MessageDeliveryException.class, () -> wsInterceptor.preSend(subscribeMsgNoSession("/topic/hub-trip/50/location"), null));
        assertDoesNotThrow(() -> wsInterceptor.preSend(subscribeMsg(2, "/topic/hub-trip/50/location", true), null));
        assertThrows(MessageDeliveryException.class, () -> wsInterceptor.preSend(subscribeMsg(3, "/topic/hub-trip/50/location", true), null));
        assertDoesNotThrow(() -> wsInterceptor.preSend(subscribeMsg(4, "/topic/hub-trip/50/hub/11/location", true), null));
        assertThrows(MessageDeliveryException.class, () -> wsInterceptor.preSend(subscribeMsg(4, "/topic/hub-trip/50/hub/10/location", true), null));

        // Đợt 2: Shipper được subscribe /user/queue/shipper-offers; Chat & queue notifications cho sub-admin hoạt động
        assertDoesNotThrow(() -> wsInterceptor.preSend(subscribeMsg(7, "/user/queue/shipper-offers", false), null));
        assertDoesNotThrow(() -> wsInterceptor.preSend(subscribeMsg(7, "/user/queue/messages", false), null));
        assertDoesNotThrow(() -> wsInterceptor.preSend(subscribeMsg(7, "/user/queue/typing", false), null));
        assertDoesNotThrow(() -> wsInterceptor.preSend(subscribeMsg(3, "/queue/notifications.3", true), null));
        // Non-shipper không được subscribe /user/queue/shipper-offers; sub-admin không nghe lén user khác
        assertThrows(MessageDeliveryException.class, () -> wsInterceptor.preSend(subscribeMsg(1, "/user/queue/shipper-offers", false), null));
        assertThrows(MessageDeliveryException.class, () -> wsInterceptor.preSend(subscribeMsg(3, "/queue/notifications.4", true), null));
    }

    @Test
    void hub2Admin_receivesOwnHubEta_notHub1Eta() throws Exception {
        // Xe vừa đứng ngay sát Hub 1 (10.850, 106.772), cách Hub 2 (~8 km)
        when(shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(driver)).thenReturn(Optional.empty());
        when(shipperLocationRepository.save(any(ShipperLocation.class))).thenAnswer(inv -> inv.getArgument(0));
        trackingService.updateAndBroadcastLocation(
                HubTripLocationRequest.builder().tripId(50).latitude(10.850).longitude(106.772).build(),
                new UsernamePasswordAuthenticationToken("7", null));

        org.mockito.ArgumentCaptor<HubTripLocationResponse> capHub1 = org.mockito.ArgumentCaptor.forClass(HubTripLocationResponse.class);
        org.mockito.ArgumentCaptor<HubTripLocationResponse> capHub2 = org.mockito.ArgumentCaptor.forClass(HubTripLocationResponse.class);
        verify(messagingTemplate).convertAndSend(eq("/topic/hub-trip/50/hub/10/location"), capHub1.capture());
        verify(messagingTemplate).convertAndSend(eq("/topic/hub-trip/50/hub/11/location"), capHub2.capture());
        assertTrue(capHub1.getValue().getDistanceKm() < 0.5);
        assertTrue(capHub2.getValue().getDistanceKm() > 5.0);
    }

    private Message<?> subscribeMsg(int userId, String dest, boolean isSubAdmin) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(dest);
        Map<String, Object> attrs = new HashMap<>();
        attrs.put("wsUserId", String.valueOf(userId));
        attrs.put("isHubAdmin", isSubAdmin);
        accessor.setSessionAttributes(attrs);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }

    private Message<?> subscribeMsgNoSession(String dest) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(dest);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
