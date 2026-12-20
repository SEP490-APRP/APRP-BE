package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.config.ReferralProperties;
import com.sang.be_capnong.dto.response.ChatbotMessageResponse;
import com.sang.be_capnong.entity.Campaign;
import com.sang.be_capnong.entity.DeliveryHub;
import com.sang.be_capnong.entity.HubTrip;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.entity.PreOrderDamageClaim;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.entity.Wallet;
import com.sang.be_capnong.enums.AiResponseType;
import com.sang.be_capnong.enums.CampaignProposalStatus;
import com.sang.be_capnong.enums.CampaignStatus;
import com.sang.be_capnong.enums.ChatbotPersona;
import com.sang.be_capnong.enums.DamageClaimStatus;
import com.sang.be_capnong.enums.OrderStatus;
import com.sang.be_capnong.enums.PreOrderStatus;
import com.sang.be_capnong.enums.ReturnStatus;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.enums.WithdrawStatus;
import com.sang.be_capnong.repository.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChatbotRoleHandlersTest {

    @Mock CampaignRepository campaignRepository;
    @Mock PreOrderRepository preOrderRepository;
    @Mock PreOrderDamageClaimRepository damageClaimRepository;
    @Mock ReferralLinkRepository referralLinkRepository;
    @Mock ReferralCommissionRepository referralCommissionRepository;
    @Mock OrderRepository orderRepository;
    @Mock ReturnRequestRepository returnRequestRepository;
    @Mock ProductRepository productRepository;
    @Mock WalletRepository walletRepository;
    @Mock CampaignFarmRegistrationRepository registrationRepository;
    @Mock CampaignProposalRepository proposalRepository;
    @Mock HubTripRepository hubTripRepository;
    @Mock UserRepository userRepository;
    @Mock WithdrawRequestRepository withdrawRequestRepository;
    @Mock DeliveryHubRepository deliveryHubRepository;

    @Test
    @DisplayName("BuyerCampaignChatHandler: trả danh sách chiến dịch & tra cứu đơn đặt trước")
    void buyerCampaignAndPreOrder() {
        BuyerCampaignChatHandler handler = new BuyerCampaignChatHandler(
                campaignRepository, preOrderRepository, damageClaimRepository,
                referralLinkRepository, referralCommissionRepository, new ReferralProperties());

        Campaign camp = Campaign.builder()
                .campaignId(12).title("Giải cứu thanh long").productName("Thanh long ruột đỏ")
                .status(CampaignStatus.ACTIVE).targetVolumeKg(BigDecimal.valueOf(1000))
                .bookedVolumeKg(BigDecimal.valueOf(450)).rescuePricePerKg(BigDecimal.valueOf(18000))
                .cutoffAt(LocalDateTime.now().plusDays(2)).build();
        when(campaignRepository.findByStatusInOrderByCreatedAtDesc(any(), any()))
                .thenReturn(new PageImpl<>(List.of(camp)));
        when(campaignRepository.findByStatusAndCallPostedAtIsNotNullOrderByCreatedAtDesc(any(), any()))
                .thenReturn(Page.empty());

        ChatbotPersonaContext buyerCtx = ChatbotPersonaContext.builder()
                .persona(ChatbotPersona.BUYER).userId(7).build();

        ChatbotMessageResponse campRes = handler.handleCampaignOverview(buyerCtx);
        assertEquals(AiResponseType.CAMPAIGN_LIST, campRes.getType());
        assertEquals(1, campRes.getCampaignList().getCampaigns().size());
        assertEquals(45, campRes.getCampaignList().getCampaigns().get(0).getProgressPercent());

        PreOrder po = PreOrder.builder()
                .preOrderId(55).campaign(camp).buyer(User.builder().id(7).build())
                .crateQuantity(2).totalKg(BigDecimal.valueOf(20)).status(PreOrderStatus.READY)
                .depositAmount(BigDecimal.valueOf(108000)).remainingAmount(BigDecimal.valueOf(252000))
                .totalAmount(BigDecimal.valueOf(360000)).qrCode("QR-55").build();
        when(preOrderRepository.findByBuyer_IdOrderByCreatedAtDesc(eq(7), any()))
                .thenReturn(new PageImpl<>(List.of(po)));
        when(damageClaimRepository.findByPreOrder_PreOrderIdOrderByCreatedAtDesc(55))
                .thenReturn(List.of(PreOrderDamageClaim.builder().status(DamageClaimStatus.PENDING).build()));

        ChatbotMessageResponse poRes = handler.handleTrackPreOrder(null, buyerCtx);
        assertEquals(AiResponseType.PRE_ORDER_STATUS, poRes.getType());
        assertEquals(55, poRes.getPreOrderStatus().getPreOrders().get(0).getPreOrderId());
        assertTrue(poRes.getPreOrderStatus().getPreOrders().get(0).getHasDamageClaim());

        // Guest tra đơn đặt trước -> yêu cầu đăng nhập
        ChatbotMessageResponse guestPo = handler.handleTrackPreOrder(null, ChatbotPersonaContext.guest());
        assertEquals(AiResponseType.NAVIGATION, guestPo.getType());
    }

    @Test
    @DisplayName("ShipperChatHandler: phân biệt xe máy vs xe tải HubTrip & báo khóa TaskGuard khi chưa hoàn thùng")
    void shipperTaskGuardAndVehicleDifferentiation() {
        ShipperChatHandler handler = new ShipperChatHandler(
                orderRepository, returnRequestRepository, preOrderRepository, hubTripRepository, walletRepository);

        when(orderRepository.findByShipper_IdAndStatusIn(anyInt(), anyList(), any())).thenReturn(Page.empty());
        when(returnRequestRepository.findByShipper_IdAndStatusIn(anyInt(), anyList())).thenReturn(List.of());
        when(returnRequestRepository.findByStatusAndShipperIsNull(any(), any())).thenReturn(Page.empty());
        when(preOrderRepository.findByShipper_IdAndStatusAndReturnToHubRequiredTrueAndReturnedToHubAtIsNull(20, PreOrderStatus.FAILED))
                .thenReturn(List.of(PreOrder.builder().preOrderId(88).build()));
        when(walletRepository.findFirstByUser_IdAndType(20, "SHIPPER"))
                .thenReturn(Optional.of(Wallet.builder().totalBalance(BigDecimal.valueOf(-150000)).codReserved(BigDecimal.ZERO).build()));

        ChatbotPersonaContext bikeCtx = ChatbotPersonaContext.builder()
                .persona(ChatbotPersona.SHIPPER).userId(20).userStatus("ACTIVE")
                .vehicleType("MOTORBIKE").vehicleLabel("Xe máy").heavyVehicle(false).build();

        ChatbotMessageResponse ops = handler.handleShipperOperations(bikeCtx, "tại sao không nhận được đơn");
        assertEquals(AiResponseType.ROLE_DASHBOARD, ops.getType());
        assertTrue(ops.getRoleDashboard().getAlerts().stream().anyMatch(a -> a.contains("Khóa nhận thêm đơn") && a.contains("hoàn về Hub")));
        assertTrue(ops.getRoleDashboard().getAlerts().stream().anyMatch(a -> a.contains("Ví shipper đang âm")));

        ChatbotPersonaContext truckCtx = ChatbotPersonaContext.builder()
                .persona(ChatbotPersona.SHIPPER).userId(21).userStatus("ACTIVE")
                .vehicleType("TRUCK_2T").vehicleLabel("Xe tải 2 tấn").heavyVehicle(true).build();
        when(hubTripRepository.findByStatusAndCampaign_StatusInOrderByPickupDateAscTripNoAsc(any(), any()))
                .thenReturn(List.of(HubTrip.builder().tripId(3).build()));

        ChatbotMessageResponse truckCamp = handler.handleShipperCampaignOps(truckCtx, "hubtrip");
        assertTrue(truckCamp.getRoleDashboard().getHighlights().stream().anyMatch(m -> m.getLabel().contains("Chuyến xe giao Hub đang mở")));
        ChatbotMessageResponse bikeCamp = handler.handleShipperCampaignOps(bikeCtx, "hubtrip");
        assertTrue(bikeCamp.getRoleDashboard().getHighlights().stream().noneMatch(m -> m.getLabel().contains("Chuyến xe giao Hub đang mở")));
    }

    @Test
    @DisplayName("AdminChatHandler: cô lập chặt dữ liệu HUB_ADMIN theo hubId và CAMPAIGN_ADMIN theo campaignId")
    @SuppressWarnings("unchecked")
    void adminScopeIsolation() {
        AdminChatHandler handler = new AdminChatHandler(
                userRepository, productRepository, proposalRepository, campaignRepository,
                registrationRepository, preOrderRepository, damageClaimRepository, returnRequestRepository,
                withdrawRequestRepository, orderRepository, walletRepository, deliveryHubRepository, hubTripRepository);

        // 1. HUB_ADMIN chỉ truy vấn đúng hubId = 5
        ChatbotPersonaContext hubCtx = ChatbotPersonaContext.builder()
                .persona(ChatbotPersona.HUB_ADMIN).userId(30).managedHubId(5).managedHubName("Hub Thủ Đức").build();
        when(hubTripRepository.findIncomingTrackingCandidates()).thenReturn(List.of(
                HubTrip.builder().tripId(1).stopsJson("[{\"hubId\":5}]").build(),
                HubTrip.builder().tripId(2).stopsJson("[{\"hubId\":9}]").build()
        ));
        ChatbotMessageResponse hubRes = handler.handleHubAdminOps(hubCtx, "hub");
        assertEquals(AiResponseType.ROLE_DASHBOARD, hubRes.getType());
        assertEquals("Kho Hub #5", hubRes.getRoleDashboard().getBadge());
        verify(preOrderRepository).countActiveOrdersAtHub(5);
        verify(damageClaimRepository).countByPreOrder_Hub_HubIdAndStatus(5, DamageClaimStatus.PENDING);
        verify(userRepository, never()).countByRole_NameAndStatus(anyString(), any());

        // 2. CAMPAIGN_ADMIN chỉ truy vấn đúng campaignId = 9 và KHÔNG chạm damageClaimRepository/proposalRepository
        ChatbotPersonaContext campCtx = ChatbotPersonaContext.builder()
                .persona(ChatbotPersona.CAMPAIGN_ADMIN).userId(31).managedCampaignId(9).managedCampaignTitle("Vải thiều").build();
        when(campaignRepository.findById(9)).thenReturn(Optional.of(
                Campaign.builder().campaignId(9).title("Vải thiều").status(CampaignStatus.FULFILLING)
                        .targetVolumeKg(BigDecimal.valueOf(500)).bookedVolumeKg(BigDecimal.valueOf(500)).build()
        ));
        ChatbotMessageResponse campRes = handler.handleCampaignAdminOps(campCtx, "tiến độ");
        assertEquals("Chiến dịch #9", campRes.getRoleDashboard().getBadge());
        verify(registrationRepository).findByCampaign_CampaignIdOrderByCreatedAtAsc(9);
        verify(preOrderRepository).findByCampaign_CampaignIdOrderByCreatedAtAsc(9);
        verify(hubTripRepository).findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(eq(9), any());
        verifyNoInteractions(proposalRepository);
        verify(damageClaimRepository, never()).findByPreOrder_Campaign_CampaignIdOrderByCreatedAtDesc(anyInt());

        // 3. SYSTEM_ADMIN bị từ chối nếu giả mạo gọi từ non-admin
        ChatbotMessageResponse denied = handler.handleSystemAdminOps(hubCtx, "all");
        assertTrue(denied.getMessage().contains("Quản trị viên tổng"));

        // 4. SYSTEM_ADMIN gọi đúng thì tổng hợp đủ hàng chờ
        when(productRepository.findAll(any(Specification.class), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(Page.empty());
        when(campaignRepository.findByStatusInOrderByCreatedAtDesc(any(), any())).thenReturn(Page.empty());
        when(proposalRepository.findByStatusInOrderBySubmittedAtAsc(List.of(CampaignProposalStatus.SUBMITTED))).thenReturn(List.of());
        when(withdrawRequestRepository.findByStatusOrderByCreatedAtAsc(WithdrawStatus.PENDING)).thenReturn(List.of());
        ChatbotPersonaContext sysCtx = ChatbotPersonaContext.builder().persona(ChatbotPersona.SYSTEM_ADMIN).userId(1).build();
        ChatbotMessageResponse sysRes = handler.handleSystemAdminOps(sysCtx, "hàng chờ");
        assertEquals("Quản trị tổng", sysRes.getRoleDashboard().getBadge());
        assertEquals(6, sysRes.getRoleDashboard().getHighlights().size());
        verify(returnRequestRepository).countByStatus(ReturnStatus.DISPUTED);
        verify(orderRepository, never()).findByBuyer_Id(anyInt(), any());
        assertNotNull(OrderStatus.COMPLETED);
        assertNotNull(DeliveryHub.class);
        assertNotNull(UserStatus.ACTIVE);
    }

    @Test
    @DisplayName("HUB_ADMIN: hubId=1 không match nhầm hubId=10/11 và loại chuyến DELIVERED đã xác nhận")
    void hubAdminExactHubIdAndConfirmedTripFilter() {
        AdminChatHandler handler = new AdminChatHandler(
                userRepository, productRepository, proposalRepository, campaignRepository,
                registrationRepository, preOrderRepository, damageClaimRepository, returnRequestRepository,
                withdrawRequestRepository, orderRepository, walletRepository, deliveryHubRepository, hubTripRepository);

        ChatbotPersonaContext hub1 = ChatbotPersonaContext.builder()
                .persona(ChatbotPersona.HUB_ADMIN).userId(30).managedHubId(1).managedHubName("Hub 1").build();
        when(hubTripRepository.findIncomingTrackingCandidates()).thenReturn(List.of(
                HubTrip.builder().tripId(1).status(com.sang.be_capnong.enums.HubTripStatus.IN_TRANSIT)
                        .stopsJson("[{\"hubId\":10},{\"hubId\":11}]").build(),
                HubTrip.builder().tripId(2).status(com.sang.be_capnong.enums.HubTripStatus.ACCEPTED)
                        .confirmed(false).stopsJson("[{\"hubId\":1}]").build(),
                HubTrip.builder().tripId(3).status(com.sang.be_capnong.enums.HubTripStatus.DELIVERED)
                        .stopsJson("[{\"hubId\":1,\"confirmed\":true}]").build(),
                HubTrip.builder().tripId(4).status(com.sang.be_capnong.enums.HubTripStatus.IN_TRANSIT)
                        .stopsJson("[{\"hubId\":1,\"confirmed\":false}]").build()
        ));

        ChatbotMessageResponse res = handler.handleHubAdminOps(hub1, "hub");
        String incomingCount = res.getRoleDashboard().getHighlights().stream()
                .filter(m -> m.getLabel().contains("Chuyến xe đang tới Hub"))
                .findFirst().orElseThrow().getValue();
        assertEquals("1", incomingCount);
    }

    @Test
    @DisplayName("KYC PENDING: Shop và Shipper đang chờ duyệt không đọc hàng đợi đơn live")
    void pendingKycHidesLiveMarketplaceQueues() {
        ShopChatHandler shopHandler = new ShopChatHandler(
                orderRepository, returnRequestRepository, productRepository,
                walletRepository, campaignRepository, registrationRepository, proposalRepository);
        ChatbotPersonaContext pendingShop = ChatbotPersonaContext.builder()
                .persona(ChatbotPersona.SHOP).userId(50).userStatus("PENDING").build();
        ChatbotMessageResponse shopRes = shopHandler.handleShopOperations(pendingShop, "hôm nay");
        assertEquals("CHỜ DUYỆT KYC", shopRes.getRoleDashboard().getBadge());
        verifyNoInteractions(orderRepository);

        ShipperChatHandler shipperHandler = new ShipperChatHandler(
                orderRepository, returnRequestRepository, preOrderRepository, hubTripRepository, walletRepository);
        ChatbotPersonaContext pendingShipper = ChatbotPersonaContext.builder()
                .persona(ChatbotPersona.SHIPPER).userId(51).userStatus("PENDING").build();
        ChatbotMessageResponse shipperRes = shipperHandler.handleShipperCampaignOps(pendingShipper, "hubtrip");
        assertEquals("CHỜ DUYỆT KYC", shipperRes.getRoleDashboard().getBadge());
        verifyNoInteractions(hubTripRepository);
    }
}
