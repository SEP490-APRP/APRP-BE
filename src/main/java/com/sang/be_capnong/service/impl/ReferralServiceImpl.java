package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.config.ReferralProperties;
import com.sang.be_capnong.dto.request.referral.ReferralClaimRequest;
import com.sang.be_capnong.dto.request.referral.ReferralClickTrackRequest;
import com.sang.be_capnong.dto.request.referral.ReferralLinkCreateRequest;
import com.sang.be_capnong.dto.response.PageResponse;
import com.sang.be_capnong.dto.response.referral.ReferralCommissionResponse;
import com.sang.be_capnong.dto.response.referral.ReferralLinkResponse;
import com.sang.be_capnong.dto.response.referral.ReferralResolveResponse;
import com.sang.be_capnong.dto.response.referral.ReferralStatsResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.AttributionStatus;
import com.sang.be_capnong.enums.CommissionStatus;
import com.sang.be_capnong.enums.ReferralTargetType;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.mapper.ReferralMapper;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.ReferralService;
import com.sang.be_capnong.util.SecurityUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.NonFinal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class ReferralServiceImpl implements ReferralService {

    static final String ALPHANUMERIC = "23456789abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ";
    static final SecureRandom RANDOM = new SecureRandom();

    ReferralLinkRepository referralLinkRepository;
    ReferralClickRepository referralClickRepository;
    ReferralAttributionRepository referralAttributionRepository;
    ReferralCommissionRepository referralCommissionRepository;
    ProductRepository productRepository;
    BuildComboRepository buildComboRepository;
    MysteryBoxRepository mysteryBoxRepository;
    UserRepository userRepository;
    ReferralMapper referralMapper;
    ReferralProperties referralProperties;

    @NonFinal
    @Value("${capnong.wallet.farmer-fee-rate:0.10}")
    BigDecimal farmerFeeRate = new BigDecimal("0.10");

    @Override
    @Transactional
    public ReferralLinkResponse getOrCreateLink(ReferralLinkCreateRequest request) {
        Integer userId = SecurityUtils.getCurrentUserId();
        User referrer = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));

        User targetShop = null;

        // Kiểm tra thực thể đích hợp lệ và chặn tự giới thiệu (Self-referral)
        if (request.getTargetType() == ReferralTargetType.PRODUCT) {
            Product product = productRepository.findById(request.getTargetId())
                    .orElseThrow(() -> new AppException(ErrorCode.PRODUCT_NOT_FOUND));
            if (!"ACTIVE".equalsIgnoreCase(product.getStatus())) {
                throw new AppException(ErrorCode.REFERRAL_INVALID_TARGET);
            }
            targetShop = product.getShop();
        } else if (request.getTargetType() == ReferralTargetType.SHOP) {
            User shop = userRepository.findById(request.getTargetId())
                    .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));
            String shopRole = shop.getRole() != null ? shop.getRole().getName() : null;
            if (!"SHOP".equalsIgnoreCase(shopRole)
                    || !Boolean.TRUE.equals(shop.getShopActive())
                    || (shop.getStatus() != null && shop.getStatus() != UserStatus.ACTIVE)) {
                throw new AppException(ErrorCode.REFERRAL_INVALID_TARGET);
            }
            targetShop = shop;
        } else if (request.getTargetType() == ReferralTargetType.BUILD_COMBO) {
            BuildCombo combo = buildComboRepository.findById(request.getTargetId())
                    .orElseThrow(() -> new AppException(ErrorCode.COMBO_NOT_FOUND));
            if (!"ACTIVE".equalsIgnoreCase(combo.getStatus())) {
                throw new AppException(ErrorCode.REFERRAL_INVALID_TARGET);
            }
            targetShop = combo.getShop();
        } else if (request.getTargetType() == ReferralTargetType.MYSTERY_BOX) {
            MysteryBox box = mysteryBoxRepository.findById(request.getTargetId())
                    .orElseThrow(() -> new AppException(ErrorCode.MYSTERY_BOX_NOT_FOUND));
            if (!Boolean.TRUE.equals(box.getIsActive())) {
                throw new AppException(ErrorCode.REFERRAL_INVALID_TARGET);
            }
            targetShop = box.getShop();
        }

        if (targetShop != null) {
            if (Objects.equals(targetShop.getId(), userId)
                    || isSamePhone(referrer.getPhoneNumber(), targetShop.getPhoneNumber())) {
                throw new AppException(ErrorCode.SELF_REFERRAL_NOT_ALLOWED);
            }
        }

        // Tái sử dụng link cũ nếu đã tạo trước đó (xử lý an toàn khi concurrent insert)
        Optional<ReferralLink> existingLink = referralLinkRepository
                .findByReferrer_IdAndTargetTypeAndTargetId(userId, request.getTargetType(), request.getTargetId());

        ReferralLink link;
        if (existingLink.isPresent()) {
            link = existingLink.get();
            if (!Boolean.TRUE.equals(link.getIsActive())) {
                throw new AppException(ErrorCode.REFERRAL_LINK_INACTIVE);
            }
        } else {
            String code = generateUniqueReferralCode();
            ReferralLink newLink = ReferralLink.builder()
                    .referralCode(code)
                    .referrer(referrer)
                    .targetType(request.getTargetType())
                    .targetId(request.getTargetId())
                    .commissionRate(null) // Dùng mặc định hệ thống (2.0%)
                    .clicksCount(0)
                    .isActive(true)
                    .createdAt(LocalDateTime.now())
                    .updatedAt(LocalDateTime.now())
                    .build();
            try {
                link = referralLinkRepository.save(newLink);
            } catch (DataIntegrityViolationException ex) {
                link = referralLinkRepository
                        .findByReferrer_IdAndTargetTypeAndTargetId(userId, request.getTargetType(), request.getTargetId())
                        .orElseThrow(() -> ex);
                if (!Boolean.TRUE.equals(link.getIsActive())) {
                    throw new AppException(ErrorCode.REFERRAL_LINK_INACTIVE);
                }
            }
        }

        ReferralLinkResponse response = referralMapper.toReferralLinkResponse(link);
        enrichLinkResponse(response, link);
        return response;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ReferralLinkResponse> getMyLinks(Pageable pageable) {
        Integer userId = SecurityUtils.getCurrentUserId();
        Page<ReferralLink> page = referralLinkRepository.findByReferrer_Id(userId, pageable);

        List<ReferralLinkResponse> content = page.getContent().stream()
                .map(link -> {
                    ReferralLinkResponse resp = referralMapper.toReferralLinkResponse(link);
                    enrichLinkResponse(resp, link);
                    return resp;
                })
                .toList();

        return PageResponse.from(page, content);
    }

    @Override
    @Transactional(readOnly = true)
    public ReferralResolveResponse resolveLink(String referralCode) {
        ReferralLink link = referralLinkRepository.findByReferralCode(referralCode)
                .orElseThrow(() -> new AppException(ErrorCode.REFERRAL_LINK_NOT_FOUND));

        if (!Boolean.TRUE.equals(link.getIsActive())) {
            throw new AppException(ErrorCode.REFERRAL_LINK_INACTIVE);
        }

        ReferralResolveResponse.ReferralResolveResponseBuilder builder = ReferralResolveResponse.builder()
                .referralCode(link.getReferralCode())
                .targetType(link.getTargetType())
                .targetId(link.getTargetId())
                .referrerName("Thành viên CapNong"); // Bảo mật danh tính người giới thiệu

        if (link.getTargetType() == ReferralTargetType.PRODUCT) {
            Product product = productRepository.findById(link.getTargetId()).orElse(null);
            if (product != null) {
                builder.targetName(product.getProductName())
                        .targetUrl("/san-pham/" + product.getProductId())
                        .price(product.getSellingPrice())
                        .shopName(product.getShop() != null ? product.getShop().getShopName() : null);

                if (product.getImages() != null && !product.getImages().isEmpty()) {
                    builder.imageUrl(product.getImages().get(0).getImageUrl());
                }
            }
        } else if (link.getTargetType() == ReferralTargetType.SHOP) {
            User shop = userRepository.findById(link.getTargetId()).orElse(null);
            if (shop != null) {
                builder.targetName(shop.getShopName())
                        .targetUrl("/cua-hang/" + shop.getId())
                        .shopName(shop.getShopName())
                        .imageUrl(shop.getLogoUrl());
            }
        } else if (link.getTargetType() == ReferralTargetType.BUILD_COMBO) {
            BuildCombo combo = buildComboRepository.findById(link.getTargetId()).orElse(null);
            if (combo != null) {
                builder.targetName(combo.getComboName())
                        .targetUrl("/combo/" + combo.getComboId())
                        .price(combo.getPrice())
                        .shopName(combo.getShop() != null ? combo.getShop().getShopName() : null)
                        .imageUrl(combo.getImageUrl());
            }
        } else if (link.getTargetType() == ReferralTargetType.MYSTERY_BOX) {
            MysteryBox box = mysteryBoxRepository.findById(link.getTargetId()).orElse(null);
            if (box != null) {
                builder.targetName(box.getBoxType() != null ? box.getBoxType() : "Túi mù nông sản")
                        .targetUrl("/mystery-box/" + box.getMysteryId())
                        .price(box.getPrice())
                        .shopName(box.getShop() != null ? box.getShop().getShopName() : null)
                        .imageUrl(box.getImageUrl());
            }
        }

        return builder.build();
    }

    @Override
    @Transactional
    public void trackClick(ReferralClickTrackRequest request, String ipAddress, String userAgent) {
        String safeIp = truncate(ipAddress, 45);
        String safeUserAgent = truncate(userAgent, 500);

        // Rate-limiting: Tối đa số click / IP / phút
        if (safeIp != null && !safeIp.isBlank()) {
            long recentClicks = referralClickRepository.countByIpAddressAndCreatedAtAfter(
                    safeIp, LocalDateTime.now().minusMinutes(1));
            if (recentClicks >= referralProperties.getClickRateLimitPerIp()) {
                throw new AppException(ErrorCode.REFERRAL_RATE_LIMIT_EXCEEDED);
            }
        }

        ReferralLink link = referralLinkRepository.findByReferralCode(request.getReferralCode())
                .orElseThrow(() -> new AppException(ErrorCode.REFERRAL_LINK_NOT_FOUND));

        if (!Boolean.TRUE.equals(link.getIsActive())) {
            return;
        }

        Integer buyerId = SecurityUtils.getCurrentUserIdOrNull();
        User buyer = buyerId != null ? userRepository.findById(buyerId).orElse(null) : null;

        // Nếu người tự click là chính người giới thiệu thì không tăng lượt thống kê
        if (buyer != null && Objects.equals(buyer.getId(), link.getReferrer().getId())) {
            return;
        }

        // Cập nhật lượt click trước để tránh deadlock giữa khóa ngoại (FK S-lock) và câu lệnh UPDATE (X-lock)
        referralLinkRepository.incrementClicksCount(link.getId());

        ReferralClick click = ReferralClick.builder()
                .referralLink(link)
                .ipAddress(safeIp)
                .userAgent(safeUserAgent)
                .buyer(buyer)
                .createdAt(LocalDateTime.now())
                .build();

        referralClickRepository.save(click);
    }

    @Override
    @Transactional
    public void claimReferral(ReferralClaimRequest request) {
        Integer buyerId = SecurityUtils.getCurrentUserId();
        ReferralLink link = referralLinkRepository.findByReferralCode(request.getReferralCode())
                .orElseThrow(() -> new AppException(ErrorCode.REFERRAL_LINK_NOT_FOUND));

        if (!Boolean.TRUE.equals(link.getIsActive())) {
            throw new AppException(ErrorCode.REFERRAL_LINK_INACTIVE);
        }

        User buyer = userRepository.findById(buyerId)
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));
        String buyerRole = buyer.getRole() != null ? buyer.getRole().getName() : null;
        if (buyerRole != null && !"BUYER".equalsIgnoreCase(buyerRole) && !"USER".equalsIgnoreCase(buyerRole)) {
            throw new AppException(ErrorCode.UNAUTHORIZED);
        }

        // Chặn tự mua qua link của chính mình hoặc trùng SĐT với người giới thiệu
        if (Objects.equals(buyerId, link.getReferrer().getId())
                || isSamePhone(buyer.getPhoneNumber(), link.getReferrer().getPhoneNumber())) {
            throw new AppException(ErrorCode.SELF_REFERRAL_NOT_ALLOWED);
        }

        // Chặn chủ shop (hoặc tài khoản trùng SĐT chủ shop) claim link của chính sản phẩm/shop mình
        User targetShop = resolveTargetShop(link.getTargetType(), link.getTargetId());
        if (targetShop != null) {
            if (Objects.equals(buyerId, targetShop.getId())
                    || isSamePhone(buyer.getPhoneNumber(), targetShop.getPhoneNumber())
                    || isSamePhone(link.getReferrer().getPhoneNumber(), targetShop.getPhoneNumber())) {
                throw new AppException(ErrorCode.SELF_REFERRAL_NOT_ALLOWED);
            }
        }

        // Tìm hoặc tạo mới Attribution (xử lý an toàn concurrency & giữ nguyên bộ đếm trong cửa sổ đang hoạt động)
        Optional<ReferralAttribution> existingOpt = referralAttributionRepository
                .findFirstByBuyer_IdAndReferralLink_IdOrderByAttributedAtDesc(buyerId, link.getId());

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiresAt = now.plusDays(referralProperties.getWindowDays());

        ReferralAttribution attribution;
        if (existingOpt.isPresent()) {
            attribution = existingOpt.get();
            boolean stillInWindow = attribution.getExpiresAt() != null && attribution.getExpiresAt().isAfter(now);
            if (!stillInWindow) {
                attribution.setConvertedOrderCount(0);
                attribution.setStatus(AttributionStatus.ACTIVE);
            } else if (attribution.getStatus() != AttributionStatus.EXHAUSTED) {
                attribution.setStatus(AttributionStatus.ACTIVE);
            }
            attribution.setMaxConversions(referralProperties.getMaxConversionsPerAttribution());
            attribution.setAttributedAt(now);
            attribution.setExpiresAt(expiresAt);
        } else {
            attribution = ReferralAttribution.builder()
                    .buyer(buyer)
                    .referralLink(link)
                    .referrer(link.getReferrer())
                    .targetType(link.getTargetType())
                    .targetId(link.getTargetId())
                    .attributedAt(now)
                    .expiresAt(expiresAt)
                    .convertedOrderCount(0)
                    .maxConversions(referralProperties.getMaxConversionsPerAttribution())
                    .status(AttributionStatus.ACTIVE)
                    .build();
        }

        try {
            referralAttributionRepository.save(attribution);
        } catch (DataIntegrityViolationException ex) {
            ReferralAttribution concurrent = referralAttributionRepository
                    .findFirstByBuyer_IdAndReferralLink_IdOrderByAttributedAtDesc(buyerId, link.getId())
                    .orElseThrow(() -> ex);
            concurrent.setAttributedAt(now);
            concurrent.setExpiresAt(expiresAt);
            if (concurrent.getStatus() != AttributionStatus.EXHAUSTED) {
                concurrent.setStatus(AttributionStatus.ACTIVE);
            }
            referralAttributionRepository.save(concurrent);
        }
        log.info("Claimed referral attribution: buyerId={}, linkCode={}, expiresAt={}",
                buyerId, link.getReferralCode(), expiresAt);
    }

    @Override
    @Transactional(readOnly = true)
    public ReferralStatsResponse getDashboard() {
        Integer userId = SecurityUtils.getCurrentUserId();

        BigDecimal totalEarned = referralCommissionRepository.sumEarnedByReferrer(userId);
        BigDecimal pendingCommission = referralCommissionRepository.sumPendingByReferrer(userId);
        long totalOrders = referralCommissionRepository.countOrdersByReferrer(userId);
        long totalClicks = referralLinkRepository.sumClicksByReferrer(userId);

        return ReferralStatsResponse.builder()
                .totalEarned(totalEarned)
                .pendingCommission(pendingCommission)
                .totalClicks(totalClicks)
                .totalOrders(totalOrders)
                .defaultCommissionRate(referralProperties.getDefaultCommissionRate())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ReferralCommissionResponse> getMyCommissions(Pageable pageable) {
        Integer userId = SecurityUtils.getCurrentUserId();
        Page<ReferralCommission> page = referralCommissionRepository.findByReferrer_Id(userId, pageable);

        List<ReferralCommissionResponse> content = page.getContent().stream()
                .map(comm -> {
                    ReferralCommissionResponse resp = referralMapper.toReferralCommissionResponse(comm);
                    if (comm.getOrderDetail() != null) {
                        OrderDetail od = comm.getOrderDetail();
                        if (od.getProduct() != null) {
                            Product p = od.getProduct();
                            resp.setProductName(p.getProductName());
                            if (p.getImages() != null && !p.getImages().isEmpty()) {
                                resp.setProductImageUrl(p.getImages().get(0).getImageUrl());
                            }
                        } else if (od.getBuildCombo() != null) {
                            BuildCombo c = od.getBuildCombo();
                            resp.setProductName(c.getComboName());
                            resp.setProductImageUrl(c.getImageUrl());
                        } else if (od.getMysteryBox() != null) {
                            MysteryBox m = od.getMysteryBox();
                            resp.setProductName(m.getBoxType() != null ? m.getBoxType() : "Túi mù");
                            resp.setProductImageUrl(m.getImageUrl());
                        }
                    }
                    return resp;
                })
                .toList();

        return PageResponse.from(page, content);
    }

    /**
     * Kiểm tra dòng hàng có hợp lệ để tính hoa hồng tiếp thị liên kết:
     * - Nông sản đơn lẻ (PRODUCT)
     * - Combo rau củ (BUILD_COMBO)
     * - Túi mù nông sản (MYSTERY_BOX)
     * Loại trừ tuyệt đối: Thực đơn bữa ăn / kế hoạch AI (BUILD_PLAN / PLAN).
     */
    private boolean isEligibleAffiliateItem(OrderDetail detail) {
        if (detail == null || detail.getUnitPrice() == null) {
            return false;
        }
        String type = detail.getItemType();
        if ("BUILD_PLAN".equalsIgnoreCase(type) || "PLAN".equalsIgnoreCase(type) || "MEAL_PLAN".equalsIgnoreCase(type)) {
            return false;
        }
        if ("PRODUCT".equalsIgnoreCase(type) && detail.getProduct() != null) {
            return true;
        }
        if ("BUILD_COMBO".equalsIgnoreCase(type) && detail.getBuildCombo() != null) {
            return true;
        }
        if ("MYSTERY_BOX".equalsIgnoreCase(type) && detail.getMysteryBox() != null) {
            return true;
        }
        if (type == null || type.isBlank()) {
            return detail.getProduct() != null || detail.getBuildCombo() != null || detail.getMysteryBox() != null;
        }
        return false;
    }

    @Override
    @Transactional
    public void processOrderReferral(Order order, List<OrderDetail> details, BigDecimal shopVoucherTotal) {
        processOrderReferral(order, details, shopVoucherTotal, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    @Override
    @Transactional
    public void processOrderReferral(
            Order order,
            List<OrderDetail> details,
            BigDecimal shopGoodsVoucherTotal,
            BigDecimal platformGoodsVoucherTotal,
            BigDecimal platformShippingVoucherTotal) {
        if (order == null || details == null || details.isEmpty() || order.getBuyer() == null) {
            return;
        }

        User buyer = order.getBuyer();
        Integer buyerId = buyer.getId();
        LocalDateTime now = LocalDateTime.now();

        // 1. Quét các attribution còn hiệu lực của Buyer (sắp xếp theo attributedAt DESC)
        List<ReferralAttribution> activeAttrs = referralAttributionRepository
                .findActiveAttributionsForBuyer(buyerId, now);

        if (activeAttrs.isEmpty()) {
            return;
        }

        // Tính tổng tiền hàng của các OrderDetail hợp lệ trong đơn này (để phân bổ voucher/phí theo tỷ lệ)
        BigDecimal sumItemGross = BigDecimal.ZERO;
        for (OrderDetail d : details) {
            if (isEligibleAffiliateItem(d)) {
                sumItemGross = sumItemGross.add(d.getUnitPrice().multiply(BigDecimal.valueOf(d.getQuantity())));
            }
        }
        if (sumItemGross.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        BigDecimal shopVoucher = shopGoodsVoucherTotal != null ? shopGoodsVoucherTotal.max(BigDecimal.ZERO) : BigDecimal.ZERO;
        BigDecimal platformGoodsVoucher = platformGoodsVoucherTotal != null ? platformGoodsVoucherTotal.max(BigDecimal.ZERO) : BigDecimal.ZERO;
        BigDecimal platformFreeship = platformShippingVoucherTotal != null ? platformShippingVoucherTotal.max(BigDecimal.ZERO) : BigDecimal.ZERO;
        BigDecimal effectiveFarmerFeeRate = farmerFeeRate != null ? farmerFeeRate : new BigDecimal("0.10");
        BigDecimal payosFeeRate = referralProperties.getPayosFeeRate() != null
                ? referralProperties.getPayosFeeRate()
                : BigDecimal.ZERO;
        boolean isOnlinePayment = "PAYOS".equalsIgnoreCase(order.getPaymentMethod())
                || "TRANSFER".equalsIgnoreCase(order.getPaymentMethod());

        Set<Long> creditedAttributionIds = new HashSet<>();

        for (OrderDetail detail : details) {
            // Chỉ áp dụng cho PRODUCT, BUILD_COMBO, MYSTERY_BOX (loại trừ BUILD_PLAN)
            if (!isEligibleAffiliateItem(detail)) {
                continue;
            }

            Integer productId = detail.getProduct() != null ? detail.getProduct().getProductId() : null;
            Integer comboId = detail.getBuildCombo() != null ? detail.getBuildCombo().getComboId() : null;
            Integer mysteryBoxId = detail.getMysteryBox() != null ? detail.getMysteryBox().getMysteryId() : null;

            User itemShop = resolveOrderDetailShop(detail, order);
            Integer itemShopId = itemShop != null ? itemShop.getId() : null;
            String itemShopPhone = itemShop != null ? itemShop.getPhoneNumber() : null;

            // 2. Tìm attribution khớp theo Strict Last-Touch với Specificity Tie-Breaker (cùng thời điểm mới ưu tiên PRODUCT/COMBO/BOX hơn SHOP)
            // Chỉ khớp chính xác món được chia sẻ hoặc link SHOP của chính nhà vườn đó (không lan sang món khác khi chỉ chia sẻ 1 sản phẩm)
            ReferralAttribution winningAttr = null;

            for (ReferralAttribution attr : activeAttrs) {
                if (attr.getStatus() != AttributionStatus.ACTIVE) {
                    continue;
                }
                if (attr.getMaxConversions() != null && attr.getMaxConversions() > 0
                        && attr.getConvertedOrderCount() >= attr.getMaxConversions()
                        && !creditedAttributionIds.contains(attr.getId())) {
                    continue;
                }

                boolean matchDirect = isDirectMatch(attr, productId, comboId, mysteryBoxId);
                boolean matchShopLink = attr.getTargetType() == ReferralTargetType.SHOP
                        && itemShopId != null && Objects.equals(attr.getTargetId(), itemShopId);

                if (matchDirect || matchShopLink) {
                    User referrer = attr.getReferrer();
                    // Chặn tự mua / gian lận cùng userId hoặc cùng SĐT
                    if (Objects.equals(referrer.getId(), buyerId)
                            || (itemShopId != null && Objects.equals(referrer.getId(), itemShopId))
                            || isSamePhone(referrer.getPhoneNumber(), buyer.getPhoneNumber())
                            || isSamePhone(referrer.getPhoneNumber(), order.getRecipientPhone())
                            || isSamePhone(referrer.getPhoneNumber(), itemShopPhone)) {
                        continue;
                    }

                    if (winningAttr == null) {
                        winningAttr = attr;
                    } else {
                        // Chỉ áp dụng Specificity Tie-Breaker khi cùng attributedAt; ngược lại Strictly Last-Touch (attributedAt mới nhất thắng)
                        boolean winningIsDirect = isDirectMatch(winningAttr, productId, comboId, mysteryBoxId);
                        if (!winningIsDirect && matchDirect
                                && Objects.equals(attr.getAttributedAt(), winningAttr.getAttributedAt())) {
                            winningAttr = attr;
                        }
                    }
                }
            }

            if (winningAttr == null) {
                continue;
            }

            // 3. Phân bổ voucher & tính toán cơ sở hoa hồng + Safety Cap theo phí sàn thực thu
            BigDecimal itemGross = detail.getUnitPrice().multiply(BigDecimal.valueOf(detail.getQuantity()));
            BigDecimal ratio = itemGross.divide(sumItemGross, 8, RoundingMode.HALF_UP);

            BigDecimal itemShopVoucherShare = shopVoucher.multiply(ratio).setScale(2, RoundingMode.HALF_UP);
            BigDecimal itemPlatformVoucherShare = platformGoodsVoucher.multiply(ratio).setScale(2, RoundingMode.HALF_UP);
            BigDecimal itemPlatformFreeshipShare = platformFreeship.multiply(ratio).setScale(2, RoundingMode.HALF_UP);
            BigDecimal itemPayosFeeShare = isOnlinePayment
                    ? itemGross.multiply(payosFeeRate).setScale(2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO;

            BigDecimal commissionBase = itemGross.subtract(itemShopVoucherShare).max(BigDecimal.ZERO);

            // Tỷ lệ hoa hồng snapshot
            BigDecimal commissionRate = winningAttr.getReferralLink().getCommissionRate() != null
                    ? winningAttr.getReferralLink().getCommissionRate()
                    : referralProperties.getDefaultCommissionRate();

            // Tính hoa hồng thô
            BigDecimal rawCommission = commissionBase.multiply(commissionRate)
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

            // Safety Cap: Phí sàn thực thu = (commissionBase * farmerFeeRate) - voucher sàn - freeship sàn - phí PayOS
            BigDecimal grossPlatformFee = commissionBase.multiply(effectiveFarmerFeeRate);
            BigDecimal platformNetRetained = grossPlatformFee
                    .subtract(itemPlatformVoucherShare)
                    .subtract(itemPlatformFreeshipShare)
                    .subtract(itemPayosFeeShare)
                    .max(BigDecimal.ZERO);

            BigDecimal finalCommission = rawCommission.min(platformNetRetained).setScale(0, RoundingMode.HALF_UP);
            if (finalCommission.compareTo(BigDecimal.ZERO) <= 0) {
                log.info("[ReferralOrder] Skipped 0đ commission for orderDetail #{} (safetyCap={}, base={})",
                        detail.getOrderDetailId(), platformNetRetained, commissionBase);
                continue;
            }

            // 4. Tạo bản ghi ReferralCommission (PENDING)
            ReferralCommission commission = ReferralCommission.builder()
                    .order(order)
                    .orderDetail(detail)
                    .referralLink(winningAttr.getReferralLink())
                    .referralAttribution(winningAttr)
                    .referrer(winningAttr.getReferrer())
                    .buyer(buyer)
                    .commissionRate(commissionRate)
                    .baseAmount(commissionBase)
                    .commissionAmount(finalCommission)
                    .status(CommissionStatus.PENDING)
                    .createdAt(now)
                    .updatedAt(now)
                    .build();

            referralCommissionRepository.save(commission);
            creditedAttributionIds.add(winningAttr.getId());

            log.info("[ReferralOrder] Created pending commission #{} for orderDetail #{}: rate={}%, base={}, amount={}đ, cap={}đ, referrer=#{}",
                    commission.getId(), detail.getOrderDetailId(), commissionRate, commissionBase, finalCommission, platformNetRetained, winningAttr.getReferrer().getId());
        }

        // 5. Tăng bộ đếm đơn chuyển đổi mỗi attribution tối đa +1 cho cả đơn hàng
        for (Long attrId : creditedAttributionIds) {
            ReferralAttribution attr = referralAttributionRepository.findByIdForUpdate(attrId)
                    .orElseGet(() -> referralAttributionRepository.findById(attrId).orElse(null));
            if (attr == null) continue;
            attr.setConvertedOrderCount(attr.getConvertedOrderCount() + 1);
            if (attr.getMaxConversions() != null && attr.getMaxConversions() > 0
                    && attr.getConvertedOrderCount() >= attr.getMaxConversions()) {
                attr.setStatus(AttributionStatus.EXHAUSTED);
            }
            referralAttributionRepository.save(attr);
        }
    }

    @Override
    @Transactional
    public void handleOrderCancelled(int orderId) {
        List<ReferralCommission> commissions = referralCommissionRepository.findByOrder_OrderId(orderId);
        Set<Long> decrementedAttributionIds = new HashSet<>();
        LocalDateTime now = LocalDateTime.now();

        for (ReferralCommission comm : commissions) {
            if (comm.getStatus() == CommissionStatus.PENDING) {
                comm.setStatus(CommissionStatus.CANCELLED);
                comm.setUpdatedAt(now);
                referralCommissionRepository.save(comm);

                // Hoàn trả bộ đếm đơn chuyển đổi cho attribution (mỗi đơn tối đa -1)
                ReferralAttribution attr = comm.getReferralAttribution();
                if (attr != null && decrementedAttributionIds.add(attr.getId())) {
                    ReferralAttribution lockedAttr = referralAttributionRepository.findByIdForUpdate(attr.getId()).orElse(attr);
                    if (lockedAttr.getConvertedOrderCount() > 0) {
                        lockedAttr.setConvertedOrderCount(lockedAttr.getConvertedOrderCount() - 1);
                        if (lockedAttr.getStatus() == AttributionStatus.EXHAUSTED
                                && lockedAttr.getExpiresAt().isAfter(now)) {
                            lockedAttr.setStatus(AttributionStatus.ACTIVE);
                        }
                        referralAttributionRepository.save(lockedAttr);
                        log.info("Decremented convertedOrderCount for attribution #{} due to order #{} cancellation",
                                lockedAttr.getId(), orderId);
                    }
                }
            }
        }
    }

    private User resolveTargetShop(ReferralTargetType targetType, Integer targetId) {
        if (targetType == ReferralTargetType.PRODUCT) {
            return productRepository.findById(targetId).map(Product::getShop).orElse(null);
        } else if (targetType == ReferralTargetType.SHOP) {
            return userRepository.findById(targetId).orElse(null);
        } else if (targetType == ReferralTargetType.BUILD_COMBO) {
            return buildComboRepository.findById(targetId).map(BuildCombo::getShop).orElse(null);
        } else if (targetType == ReferralTargetType.MYSTERY_BOX) {
            return mysteryBoxRepository.findById(targetId).map(MysteryBox::getShop).orElse(null);
        }
        return null;
    }

    private User resolveOrderDetailShop(OrderDetail detail, Order order) {
        if (detail.getProduct() != null && detail.getProduct().getShop() != null) {
            return detail.getProduct().getShop();
        }
        if (detail.getBuildCombo() != null && detail.getBuildCombo().getShop() != null) {
            return detail.getBuildCombo().getShop();
        }
        if (detail.getMysteryBox() != null && detail.getMysteryBox().getShop() != null) {
            return detail.getMysteryBox().getShop();
        }
        return order.getShop();
    }

    private String normalizePhone(String phone) {
        if (phone == null) return null;
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.isBlank()) return null;
        if (digits.startsWith("84") && digits.length() >= 10) {
            digits = "0" + digits.substring(2);
        }
        return digits;
    }

    private boolean isSamePhone(String phoneA, String phoneB) {
        String a = normalizePhone(phoneA);
        String b = normalizePhone(phoneB);
        return a != null && b != null && a.equals(b);
    }

    private String truncate(String value, int maxLength) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
    }

    private boolean isDirectMatch(ReferralAttribution attr, Integer productId, Integer comboId, Integer mysteryBoxId) {
        if (attr == null) return false;
        if (attr.getTargetType() == ReferralTargetType.PRODUCT && productId != null) {
            return Objects.equals(attr.getTargetId(), productId);
        }
        if (attr.getTargetType() == ReferralTargetType.BUILD_COMBO && comboId != null) {
            return Objects.equals(attr.getTargetId(), comboId);
        }
        if (attr.getTargetType() == ReferralTargetType.MYSTERY_BOX && mysteryBoxId != null) {
            return Objects.equals(attr.getTargetId(), mysteryBoxId);
        }
        return false;
    }

    private void enrichLinkResponse(ReferralLinkResponse response, ReferralLink link) {
        String base = referralProperties.getBaseUrl();
        if (base == null || base.isBlank()) {
            base = "http://localhost:3000/ref/";
        }
        if (!base.endsWith("/")) {
            base += "/";
        }
        response.setShareUrl(base + link.getReferralCode());
        if (response.getCommissionRate() == null) {
            response.setCommissionRate(referralProperties.getDefaultCommissionRate());
        }

        if (link.getTargetType() == ReferralTargetType.PRODUCT) {
            productRepository.findById(link.getTargetId()).ifPresent(product -> {
                response.setTargetName(product.getProductName());
                if (product.getImages() != null && !product.getImages().isEmpty()) {
                    response.setTargetImageUrl(product.getImages().get(0).getImageUrl());
                }
            });
        } else if (link.getTargetType() == ReferralTargetType.SHOP) {
            userRepository.findById(link.getTargetId()).ifPresent(shop -> {
                response.setTargetName(shop.getShopName());
                response.setTargetImageUrl(shop.getLogoUrl());
            });
        } else if (link.getTargetType() == ReferralTargetType.BUILD_COMBO) {
            buildComboRepository.findById(link.getTargetId()).ifPresent(combo -> {
                response.setTargetName(combo.getComboName());
                response.setTargetImageUrl(combo.getImageUrl());
            });
        } else if (link.getTargetType() == ReferralTargetType.MYSTERY_BOX) {
            mysteryBoxRepository.findById(link.getTargetId()).ifPresent(box -> {
                response.setTargetName(box.getBoxType() != null ? box.getBoxType() : "Túi mù nông sản");
                response.setTargetImageUrl(box.getImageUrl());
            });
        }
    }

    private String generateUniqueReferralCode() {
        String code;
        do {
            StringBuilder sb = new StringBuilder(8);
            for (int i = 0; i < 8; i++) {
                sb.append(ALPHANUMERIC.charAt(RANDOM.nextInt(ALPHANUMERIC.length())));
            }
            code = sb.toString();
        } while (referralLinkRepository.existsByReferralCode(code));
        return code;
    }
}
