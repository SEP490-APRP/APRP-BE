package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.config.ReferralProperties;
import com.sang.be_capnong.dto.request.referral.ReferralClaimRequest;
import com.sang.be_capnong.dto.request.referral.ReferralLinkCreateRequest;
import com.sang.be_capnong.dto.response.referral.ReferralLinkResponse;
import com.sang.be_capnong.dto.response.referral.ReferralResolveResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.*;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.mapper.ReferralMapper;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.WalletService;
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
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ReferralFlowHardeningTest {

    @Mock ReferralLinkRepository referralLinkRepository;
    @Mock ReferralClickRepository referralClickRepository;
    @Mock ReferralAttributionRepository referralAttributionRepository;
    @Mock ReferralCommissionRepository referralCommissionRepository;
    @Mock ProductRepository productRepository;
    @Mock BuildComboRepository buildComboRepository;
    @Mock MysteryBoxRepository mysteryBoxRepository;
    @Mock UserRepository userRepository;
    @Mock ReferralMapper referralMapper;
    @Mock ReturnRequestRepository returnRequestRepository;
    @Mock OrderRepository orderRepository;
    @Mock WalletService walletService;

    ReferralProperties referralProperties;
    ReferralServiceImpl referralService;
    ReferralSettlementServiceImpl settlementService;

    Role buyerRole;
    Role shopRole;
    User referrer;
    User buyer;
    User shop;
    Product product1;
    Product product2;
    BuildCombo combo1;
    MysteryBox box1;

    @BeforeEach
    void setUp() {
        referralProperties = new ReferralProperties();
        referralProperties.setBaseUrl("https://capnong.com/ref/");
        referralProperties.setDefaultCommissionRate(new BigDecimal("2.0"));
        referralProperties.setMaxConversionsPerAttribution(0);
        referralProperties.setWindowDays(7);
        referralProperties.setPayosFeeRate(new BigDecimal("0.02"));

        referralService = new ReferralServiceImpl(
                referralLinkRepository,
                referralClickRepository,
                referralAttributionRepository,
                referralCommissionRepository,
                productRepository,
                buildComboRepository,
                mysteryBoxRepository,
                userRepository,
                referralMapper,
                referralProperties
        );

        settlementService = new ReferralSettlementServiceImpl(
                referralCommissionRepository,
                referralAttributionRepository,
                returnRequestRepository,
                orderRepository,
                walletService
        );

        buyerRole = Role.builder().id(1).name("BUYER").build();
        shopRole = Role.builder().id(2).name("SHOP").build();

        referrer = User.builder().id(10).fullName("Referrer A").phoneNumber("0901111111").role(buyerRole).status(UserStatus.ACTIVE).build();
        buyer = User.builder().id(20).fullName("Buyer B").phoneNumber("0902222222").role(buyerRole).status(UserStatus.ACTIVE).build();
        shop = User.builder().id(30).shopName("Nha Vuon Xanh").phoneNumber("0903333333").role(shopRole).shopActive(true).status(UserStatus.ACTIVE).build();

        product1 = Product.builder().productId(101).productName("Ca chua").sellingPrice(new BigDecimal("100000")).status("ACTIVE").shop(shop).build();
        product2 = Product.builder().productId(102).productName("Cai thao").sellingPrice(new BigDecimal("50000")).status("ACTIVE").shop(shop).build();
        combo1 = BuildCombo.builder().comboId(201).comboName("Combo Lau").price(new BigDecimal("200000")).status("ACTIVE").shop(shop).build();
        box1 = MysteryBox.builder().mysteryId(301).boxType("Tui mu rau").price(new BigDecimal("150000")).isActive(true).shop(shop).build();

        when(userRepository.findById(10)).thenReturn(Optional.of(referrer));
        when(userRepository.findById(20)).thenReturn(Optional.of(buyer));
        when(userRepository.findById(30)).thenReturn(Optional.of(shop));
        when(productRepository.findById(101)).thenReturn(Optional.of(product1));
        when(productRepository.findById(102)).thenReturn(Optional.of(product2));
        when(buildComboRepository.findById(201)).thenReturn(Optional.of(combo1));
        when(mysteryBoxRepository.findById(301)).thenReturn(Optional.of(box1));
        when(referralCommissionRepository.save(any(ReferralCommission.class))).thenAnswer(inv -> {
            ReferralCommission c = inv.getArgument(0);
            if (c.getId() == null) c.setId(999L);
            return c;
        });
        when(referralAttributionRepository.save(any(ReferralAttribution.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void mockAuthUser(int userId) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(String.valueOf(userId), "N/A", List.of())
        );
    }

    @Test
    void resolveLink_shouldReturnCuaHangRouteForShopTarget() {
        ReferralLink shopLink = ReferralLink.builder()
                .id(1L).referralCode("SHOP1234").referrer(referrer)
                .targetType(ReferralTargetType.SHOP).targetId(30).isActive(true).build();
        when(referralLinkRepository.findByReferralCode("SHOP1234")).thenReturn(Optional.of(shopLink));

        ReferralResolveResponse res = referralService.resolveLink("SHOP1234");
        assertEquals("/cua-hang/30", res.getTargetUrl());
        assertEquals("Nha Vuon Xanh", res.getTargetName());
    }

    @Test
    void getOrCreateLink_shouldRejectNonShopUserForShopTarget() {
        mockAuthUser(10);
        AppException ex = assertThrows(AppException.class, () ->
                referralService.getOrCreateLink(ReferralLinkCreateRequest.builder()
                        .targetType(ReferralTargetType.SHOP)
                        .targetId(20) // Buyer role, not SHOP
                        .build()));
        assertEquals(ErrorCode.REFERRAL_INVALID_TARGET, ex.getErrorCode());
    }

    @Test
    void getOrCreateLink_shouldRejectCollusionBySameNormalizedPhone() {
        mockAuthUser(10);
        shop.setPhoneNumber("+84901111111"); // Matches referrer 0901111111
        AppException ex = assertThrows(AppException.class, () ->
                referralService.getOrCreateLink(ReferralLinkCreateRequest.builder()
                        .targetType(ReferralTargetType.SHOP)
                        .targetId(30)
                        .build()));
        assertEquals(ErrorCode.SELF_REFERRAL_NOT_ALLOWED, ex.getErrorCode());
    }

    @Test
    void processOrderReferral_productLinkOnlyMatchesSharedProductNotOtherShopProducts() {
        ReferralLink p1Link = ReferralLink.builder()
                .id(1L).referralCode("PROD101").referrer(referrer)
                .targetType(ReferralTargetType.PRODUCT).targetId(101).isActive(true).build();
        ReferralAttribution attr = ReferralAttribution.builder()
                .id(50L).buyer(buyer).referralLink(p1Link).referrer(referrer)
                .targetType(ReferralTargetType.PRODUCT).targetId(101)
                .attributedAt(LocalDateTime.now().minusHours(1))
                .expiresAt(LocalDateTime.now().plusDays(6))
                .convertedOrderCount(0).maxConversions(0).status(AttributionStatus.ACTIVE).build();

        when(referralAttributionRepository.findActiveAttributionsForBuyer(eq(20), any())).thenReturn(List.of(attr));
        when(referralAttributionRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(attr));

        Order order = Order.builder().orderId(500).buyer(buyer).shop(shop).paymentMethod("COD").build();
        OrderDetail od1 = OrderDetail.builder().orderDetailId(1).order(order).product(product1).itemType("PRODUCT")
                .unitPrice(new BigDecimal("100000")).quantity(1).build();
        OrderDetail od2 = OrderDetail.builder().orderDetailId(2).order(order).product(product2).itemType("PRODUCT")
                .unitPrice(new BigDecimal("50000")).quantity(1).build();

        List<ReferralCommission> saved = new ArrayList<>();
        when(referralCommissionRepository.save(any())).thenAnswer(inv -> {
            ReferralCommission c = inv.getArgument(0);
            saved.add(c);
            return c;
        });

        referralService.processOrderReferral(order, List.of(od1, od2), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

        assertEquals(1, saved.size(), "Only product1 should earn commission, not product2 from same shop");
        assertEquals(1, saved.get(0).getOrderDetail().getOrderDetailId());
        assertEquals(new BigDecimal("2000"), saved.get(0).getCommissionAmount());
        assertEquals(1, attr.getConvertedOrderCount());
    }

    @Test
    void processOrderReferral_shopLinkMatchesProductComboAndMysteryBoxAndCountsOncePerOrder() {
        ReferralLink shopLink = ReferralLink.builder()
                .id(2L).referralCode("SHOP30").referrer(referrer)
                .targetType(ReferralTargetType.SHOP).targetId(30).isActive(true).build();
        ReferralAttribution attr = ReferralAttribution.builder()
                .id(60L).buyer(buyer).referralLink(shopLink).referrer(referrer)
                .targetType(ReferralTargetType.SHOP).targetId(30)
                .attributedAt(LocalDateTime.now().minusHours(1))
                .expiresAt(LocalDateTime.now().plusDays(6))
                .convertedOrderCount(0).maxConversions(0).status(AttributionStatus.ACTIVE).build();

        when(referralAttributionRepository.findActiveAttributionsForBuyer(eq(20), any())).thenReturn(List.of(attr));
        when(referralAttributionRepository.findByIdForUpdate(60L)).thenReturn(Optional.of(attr));

        Order order = Order.builder().orderId(501).buyer(buyer).shop(shop).paymentMethod("COD").build();
        OrderDetail odProd = OrderDetail.builder().orderDetailId(11).order(order).product(product1).itemType("PRODUCT")
                .unitPrice(new BigDecimal("100000")).quantity(1).build();
        OrderDetail odCombo = OrderDetail.builder().orderDetailId(12).order(order).buildCombo(combo1).itemType("BUILD_COMBO")
                .unitPrice(new BigDecimal("200000")).quantity(1).build();
        OrderDetail odBox = OrderDetail.builder().orderDetailId(13).order(order).mysteryBox(box1).itemType("MYSTERY_BOX")
                .unitPrice(new BigDecimal("150000")).quantity(1).build();
        OrderDetail odPlan = OrderDetail.builder().orderDetailId(14).order(order).product(product2).itemType("BUILD_PLAN")
                .unitPrice(new BigDecimal("50000")).quantity(1).build();

        List<ReferralCommission> saved = new ArrayList<>();
        when(referralCommissionRepository.save(any())).thenAnswer(inv -> {
            ReferralCommission c = inv.getArgument(0);
            saved.add(c);
            return c;
        });

        referralService.processOrderReferral(order, List.of(odProd, odCombo, odBox, odPlan), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

        assertEquals(3, saved.size(), "PRODUCT, BUILD_COMBO, MYSTERY_BOX earn commission; BUILD_PLAN excluded");
        assertEquals(1, attr.getConvertedOrderCount(), "3 items in 1 order must count as +1 order");
    }

    @Test
    void processOrderReferral_freeshipDoesNotShrinkBaseAndSafetyCapProtectsPlatformLoss() {
        ReferralLink p1Link = ReferralLink.builder()
                .id(1L).referralCode("PROD101").referrer(referrer)
                .targetType(ReferralTargetType.PRODUCT).targetId(101).isActive(true).build();
        ReferralAttribution attr = ReferralAttribution.builder()
                .id(50L).buyer(buyer).referralLink(p1Link).referrer(referrer)
                .targetType(ReferralTargetType.PRODUCT).targetId(101)
                .attributedAt(LocalDateTime.now().minusHours(1))
                .expiresAt(LocalDateTime.now().plusDays(6))
                .convertedOrderCount(0).maxConversions(0).status(AttributionStatus.ACTIVE).build();

        when(referralAttributionRepository.findActiveAttributionsForBuyer(eq(20), any())).thenReturn(List.of(attr));
        when(referralAttributionRepository.findByIdForUpdate(50L)).thenReturn(Optional.of(attr));

        // Case A: 100k item, 0 shop voucher, 15k freeship -> base = 100k, grossFee = 10k, netRetained = 10k - 15k = 0 -> skipped
        Order orderLoss = Order.builder().orderId(502).buyer(buyer).shop(shop).paymentMethod("COD").build();
        OrderDetail od1 = OrderDetail.builder().orderDetailId(21).order(orderLoss).product(product1).itemType("PRODUCT")
                .unitPrice(new BigDecimal("100000")).quantity(1).build();

        referralService.processOrderReferral(orderLoss, List.of(od1), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("15000"));
        verify(referralCommissionRepository, never()).save(any());

        // Case B: 100k item, 0 shop voucher, 7k platform voucher, PAYOS 2% (2k) -> netRetained = 10k - 7k - 2k = 1000đ (< 2000đ raw)
        Order orderCapped = Order.builder().orderId(503).buyer(buyer).shop(shop).paymentMethod("PAYOS").build();
        OrderDetail od2 = OrderDetail.builder().orderDetailId(22).order(orderCapped).product(product1).itemType("PRODUCT")
                .unitPrice(new BigDecimal("100000")).quantity(1).build();

        List<ReferralCommission> saved = new ArrayList<>();
        when(referralCommissionRepository.save(any())).thenAnswer(inv -> {
            ReferralCommission c = inv.getArgument(0);
            saved.add(c);
            return c;
        });

        referralService.processOrderReferral(orderCapped, List.of(od2), BigDecimal.ZERO, new BigDecimal("7000"), BigDecimal.ZERO);

        assertEquals(1, saved.size());
        assertEquals(0, new BigDecimal("100000").compareTo(saved.get(0).getBaseAmount()));
        assertEquals(new BigDecimal("1000"), saved.get(0).getCommissionAmount(), "Capped at net retained platform fee 1000đ");
    }

    @Test
    void claimReferral_reclaimInsideActiveWindowPreservesConversionCount() {
        mockAuthUser(20);
        ReferralLink link = ReferralLink.builder()
                .id(1L).referralCode("CODE88").referrer(referrer)
                .targetType(ReferralTargetType.PRODUCT).targetId(101).isActive(true).build();
        ReferralAttribution existing = ReferralAttribution.builder()
                .id(77L).buyer(buyer).referralLink(link).referrer(referrer)
                .targetType(ReferralTargetType.PRODUCT).targetId(101)
                .attributedAt(LocalDateTime.now().minusDays(2))
                .expiresAt(LocalDateTime.now().plusDays(5))
                .convertedOrderCount(2).maxConversions(3).status(AttributionStatus.ACTIVE).build();

        when(referralLinkRepository.findByReferralCode("CODE88")).thenReturn(Optional.of(link));
        when(referralAttributionRepository.findFirstByBuyer_IdAndReferralLink_IdOrderByAttributedAtDesc(20, 1L))
                .thenReturn(Optional.of(existing));

        referralService.claimReferral(ReferralClaimRequest.builder().referralCode("CODE88").build());

        assertEquals(2, existing.getConvertedOrderCount(), "Re-claiming within active window must NOT reset conversion count");
    }

    @Test
    void settleSingleCommission_defersDuring24hReturnWindowAndSettlesAfter() {
        Order earlyOrder = Order.builder()
                .orderId(700).buyer(buyer).shop(shop)
                .status(OrderStatus.COMPLETED)
                .deliveredAt(LocalDateTime.now().minusHours(2)) // Within 24h window
                .completedAt(LocalDateTime.now().minusHours(1))
                .settledAt(LocalDateTime.now().minusHours(1))
                .build();
        OrderDetail od = OrderDetail.builder().orderDetailId(701).order(earlyOrder).product(product1).quantity(1).unitPrice(new BigDecimal("100000")).build();
        ReferralCommission comm = ReferralCommission.builder()
                .id(800L).order(earlyOrder).orderDetail(od).referrer(referrer).buyer(buyer)
                .baseAmount(new BigDecimal("100000")).commissionAmount(new BigDecimal("2000"))
                .status(CommissionStatus.PENDING).build();

        when(referralCommissionRepository.findById(800L)).thenReturn(Optional.of(comm));
        when(returnRequestRepository.findByOrderDetail_Order_OrderId(700)).thenReturn(List.of());

        settlementService.settleSingleCommission(800L);
        verify(walletService, never()).creditReferralCommission(any(), any(), any(), any(), any());

        // Now simulate 25h after delivery -> should settle
        earlyOrder.setDeliveredAt(LocalDateTime.now().minusHours(25));
        when(returnRequestRepository.findByOrderDetail_OrderDetailId(701)).thenReturn(List.of());
        when(referralCommissionRepository.markCompletedAtomic(eq(800L), any(), any(), any(), any())).thenReturn(1);

        settlementService.settleSingleCommission(800L);
        verify(walletService, times(1)).creditReferralCommission(
                eq(referrer), eq(earlyOrder), eq(800L), eq(new BigDecimal("2000")), anyString());
    }
}
