package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.request.campaign.*;
import com.sang.be_capnong.dto.response.PageResponse;
import com.sang.be_capnong.dto.response.campaign.CampaignResponse;
import com.sang.be_capnong.dto.response.campaign.FarmRegistrationResponse;
import com.sang.be_capnong.dto.response.campaign.PackageTraceResponse;
import com.sang.be_capnong.dto.response.campaign.PreOrderResponse;
import com.sang.be_capnong.entity.*;
import com.sang.be_capnong.enums.*;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.*;
import com.sang.be_capnong.service.CampaignService;
import com.sang.be_capnong.service.NotificationService;
import com.sang.be_capnong.service.campaign.CampaignEscrowService;
import com.sang.be_capnong.service.campaign.CampaignShippingCalculator;
import com.sang.be_capnong.dto.response.campaign.CampaignShippingQuoteResponse;
import com.sang.be_capnong.service.GoogleMapService;
import com.sang.be_capnong.service.ShipperService;
import com.sang.be_capnong.util.GeoUtils;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.payos.PayOS;
import vn.payos.model.v2.paymentRequests.CreatePaymentLinkRequest;
import vn.payos.model.v2.paymentRequests.CreatePaymentLinkResponse;
import vn.payos.model.v2.paymentRequests.PaymentLink;
import vn.payos.model.v2.paymentRequests.PaymentLinkStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Chiến dịch giải cứu nhiều nhà vườn (Review 2 - F-01 / WF-01, GAP-01..04).
 * <p>
 * Admin tạo chiến dịch -> đăng lời kêu gọi -> nhà vườn đăng ký lô (kg dư + ngày thu hoạch) -> Admin duyệt, mở bán
 * -> người mua đặt thùng 10/20/50 kg và cọc PayOS -> hết hạn chốt: đủ ngưỡng thì phân bổ cho nhà vườn, thiếu thì huỷ + hoàn cọc
 * -> gom hàng tại điểm tập kết (cân, kiểm, QR) -> hub -> shipper giao -> hoàn tất: giải ngân cọc, chi trả nhà vườn.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CampaignServiceImpl implements CampaignService {

    private static final List<PreOrderStatus> PAID_STATUSES = List.of(
            PreOrderStatus.DEPOSIT_PAID, PreOrderStatus.PROCESSING, PreOrderStatus.READY, PreOrderStatus.SHIPPING,
            PreOrderStatus.DELIVERED, PreOrderStatus.FAILED);
    private static final List<PreOrderStatus> IN_PROGRESS_STATUSES = List.of(
            PreOrderStatus.DEPOSIT_PAID, PreOrderStatus.PROCESSING, PreOrderStatus.READY, PreOrderStatus.SHIPPING);
    private static final List<PreOrderStatus> PACKED_STATUSES = List.of(
            PreOrderStatus.PROCESSING, PreOrderStatus.READY, PreOrderStatus.SHIPPING, PreOrderStatus.DELIVERED, PreOrderStatus.FAILED);
    private static final DateTimeFormatter CODE_TIME = DateTimeFormatter.ofPattern("yyMMddHHmmss");

    private final CampaignRepository campaignRepository;
    private final CampaignFarmRegistrationRepository registrationRepository;
    private final PreOrderRepository preOrderRepository;
    private final PreOrderDamageClaimRepository damageClaimRepository;
    private final CampaignDepositRepository depositRepository;
    private final PaymentRepository paymentRepository;
    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final com.sang.be_capnong.repository.CampaignProposalRepository proposalRepository;
    private final com.sang.be_capnong.repository.CampaignProposalMemberRepository proposalMemberRepository;
    private final NotificationService notificationService;
    private final CampaignEscrowService escrowService;
    private final CampaignShippingCalculator shippingCalculator;
    private final com.sang.be_capnong.repository.ShipperLocationRepository shipperLocationRepository;
    private final PayOS payOS;
    private final com.sang.be_capnong.service.campaign.DeliveryHubService hubService;
    private final com.sang.be_capnong.service.campaign.HubTripService hubTripService;
    private final com.sang.be_capnong.service.AdminScopeService adminScopeService;
    private final com.sang.be_capnong.service.ShipperTaskGuard shipperTaskGuard;
    private final RoleRepository roleRepository;
    private final org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    private final GoogleMapService googleMapService;
    private final ShipperService shipperService;
    private final SimpMessagingTemplate messagingTemplate;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TransactionTemplate transactionTemplate;

    @Value("${capnong.campaign.preorder-expire-minutes:15}")
    private int preOrderExpireMinutes;

    /** Phí dịch vụ nông dân của chiến dịch (đơn thường dùng capnong.wallet.farmer-fee-rate) */
    @Value("${capnong.campaign.farmer-fee-rate:0.30}")
    private BigDecimal farmerFeeRate;

    /** Phí dịch vụ shipper (% cước), giống đơn thường */
    @Value("${capnong.wallet.shipper-fee-rate:0.03}")
    private BigDecimal shipperFeeRate;

    /** Lượt giao thất bại: shipper vẫn được trả tỉ lệ này của cước gốc (đã đi tới nơi) */
    @Value("${capnong.campaign.ship.failed-trip-rate:0.5}")
    private BigDecimal failedTripRate;

    @Value("${capnong.order.geofence-radius-meters:500}")
    private double geofenceRadiusMeters = 500;

    @Value("${payos.return-url:http://localhost:3000/payment/result}")
    private String defaultReturnUrl;

    @Value("${payos.cancel-url:http://localhost:3000/payment/result}")
    private String defaultCancelUrl;

    // ═════════════════════════════ ADMIN ═════════════════════════════

    @Override
    @Transactional
    public CampaignResponse createCampaign(CampaignUpsertRequest request) {
        adminScopeService.requireSystemAdmin();
        validateUpsert(request);
        requirePublishNotPast(request.getPublishAt());
        LocalDateTime now = LocalDateTime.now();
        Campaign c = Campaign.builder()
                .code(nextCode("CD"))
                .status(CampaignStatus.DRAFT)
                // Banner trang chủ mặc định tắt, admin cấu hình xong mới bật
                .bannerOnHome(false)
                .createdBy(currentUser())
                .createdAt(now)
                .updatedAt(now)
                .build();
        applyUpsert(c, request);
        return toCampaignResponse(campaignRepository.save(c));
    }

    @Override
    @Transactional
    public CampaignResponse updateCampaign(int campaignId, CampaignUpsertRequest request) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = lockCampaign(campaignId);
        requireStatus(c, CampaignStatus.DRAFT);
        validateUpsert(request);
        // Đã đăng lời kêu gọi rồi thì giờ đăng bài cũ được giữ nguyên
        if (c.getCallPostedAt() == null) requirePublishNotPast(request.getPublishAt());
        BigDecimal oldPrice = c.getRescuePricePerKg();
        LocalDateTime oldCutoff = c.getCutoffAt();
        LocalDate oldDelivery = c.getDeliveryDate();
        String oldSite = nvl(c.getCollectionSiteName(), "") + "|" + nvl(c.getCollectionSiteAddress(), "");
        applyUpsert(c, request);
        c.setUpdatedAt(LocalDateTime.now());
        Campaign saved = campaignRepository.save(c);
        notifyFarmsOfChanges(saved, oldPrice, oldCutoff, oldDelivery, oldSite);
        return toCampaignResponse(saved);
    }

    private static final java.util.Set<String> BANNER_MODES = java.util.Set.of("AUTO", "IMAGE");
    private static final java.util.Set<String> BANNER_THEMES = java.util.Set.of("ORANGE", "GREEN", "RED", "CLEAN", "RIBBON");

    @Override
    @Transactional
    public CampaignResponse updateBanner(int campaignId, CampaignBannerRequest request) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = lockCampaign(campaignId);
        if (c.getStatus() == CampaignStatus.CANCELLED || c.getStatus() == CampaignStatus.COMPLETED) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
        if (request == null) throw new AppException(ErrorCode.CAMPAIGN_BANNER_INVALID);
        String mode = isBlank(request.getMode()) ? "AUTO" : request.getMode().trim().toUpperCase(Locale.ROOT);
        String theme = isBlank(request.getTheme()) ? "ORANGE" : request.getTheme().trim().toUpperCase(Locale.ROOT);
        String image = trimToNull(request.getImageUrl());
        if (!BANNER_MODES.contains(mode) || !BANNER_THEMES.contains(theme)
                || ("IMAGE".equals(mode) && image == null)
                || tooLong(request.getHeadline(), 200) || tooLong(request.getSubline(), 300)
                || tooLong(request.getBadge(), 60) || tooLong(request.getCtaText(), 60) || tooLong(image, 500)) {
            throw new AppException(ErrorCode.CAMPAIGN_BANNER_INVALID);
        }
        c.setBannerMode(mode);
        c.setBannerTheme(theme);
        c.setBannerHeadline(trimToNull(request.getHeadline()));
        c.setBannerSubline(trimToNull(request.getSubline()));
        c.setBannerBadge(trimToNull(request.getBadge()));
        c.setBannerCtaText(trimToNull(request.getCtaText()));
        c.setBannerImageUrl(image);
        boolean desiredHome = request.getShowOnHome() == null || request.getShowOnHome();
        boolean currentHome = c.getBannerOnHome() == null || c.getBannerOnHome();
        if (adminScopeService.isCampaignAdmin()) {
            // Quản lý Chiến dịch không được tự bật/tắt chiến dịch lên Banner trang chủ (chỉ Admin tổng)
            if (request.getShowOnHome() != null && request.getShowOnHome() != currentHome) {
                throw new AppException(ErrorCode.CAMPAIGN_ACTION_ADMIN_ONLY);
            }
        } else {
            c.setBannerOnHome(desiredHome);
        }
        c.setBannerUpdatedAt(LocalDateTime.now());
        c.setUpdatedAt(LocalDateTime.now());
        return toCampaignResponse(campaignRepository.save(c));
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static boolean tooLong(String s, int max) {
        return s != null && s.trim().length() > max;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CampaignResponse> getAdminCampaigns(String status, int page, int size) {
        var scope = adminScopeService.currentScope();
        if (scope == com.sang.be_capnong.service.AdminScopeService.AdminScopeType.HUB_ADMIN) {
            throw new AppException(ErrorCode.HUB_ACCESS_DENIED);
        }
        PageRequest pr = PageRequest.of(Math.max(page, 0), clampSize(size));
        if (scope == com.sang.be_capnong.service.AdminScopeService.AdminScopeType.CAMPAIGN_ADMIN) {
            Integer managedId = adminScopeService.currentManagedCampaignId().orElse(null);
            CampaignStatus filter = (status == null || status.isBlank()) ? null : parseStatus(status);
            List<Campaign> matched = managedId == null ? List.of() : campaignRepository.findById(managedId)
                    .filter(c -> filter == null || c.getStatus() == filter)
                    .map(List::of)
                    .orElse(List.of());
            List<Campaign> pageContent = Math.max(page, 0) == 0 ? matched : List.of();
            Page<Campaign> scopedPage = new org.springframework.data.domain.PageImpl<>(pageContent, pr, matched.size());
            return PageResponse.from(scopedPage, pageContent.stream().map(this::toCampaignResponse).toList());
        }
        Page<Campaign> result;
        if (status == null || status.isBlank()) {
            result = campaignRepository.findAllByOrderByCreatedAtDesc(pr);
        } else {
            result = campaignRepository.findByStatusInOrderByCreatedAtDesc(List.of(parseStatus(status)), pr);
        }
        return PageResponse.from(result, result.getContent().stream().map(this::toCampaignResponse).toList());
    }

    @Override
    @Transactional(readOnly = true)
    public CampaignResponse getAdminCampaign(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        return toCampaignResponse(findCampaign(campaignId));
    }

    @Override
    @Transactional
    public CampaignResponse postFarmCall(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = lockCampaign(campaignId);
        requireStatus(c, CampaignStatus.DRAFT);
        if (c.getCallPostedAt() == null) {
            c.setCallPostedAt(LocalDateTime.now());
            c.setUpdatedAt(LocalDateTime.now());
            campaignRepository.save(c);
            for (User shop : userRepository.findByRole_NameInAndStatus(List.of("SHOP"), UserStatus.ACTIVE)) {
                notify(shop, "Lời kêu gọi chiến dịch giải cứu mới",
                        "CapNong cần " + plain(c.getTargetVolumeKg()) + " kg cho chiến dịch \"" + c.getTitle()
                                + "\". Bấm tham gia và khai số kg dư cùng ngày thu hoạch trước "
                                + (c.getFarmCutoffAt() != null ? c.getFarmCutoffAt() : c.getCutoffAt()).toLocalDate() + ".");
            }
            notifyProposalMembers(c);
        }
        return toCampaignResponse(c);
    }

    @Override
    @Transactional(readOnly = true)
    public List<FarmRegistrationResponse> getRegistrations(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        findCampaign(campaignId);
        return registrationRepository.findByCampaign_CampaignIdOrderByCreatedAtAsc(campaignId).stream()
                .map(this::toRegistrationResponse).toList();
    }

    @Override
    @Transactional
    public FarmRegistrationResponse approveRegistration(int registrationId, CampaignNoteRequest request) {
        return reviewRegistration(registrationId, FarmRegistrationStatus.APPROVED, request);
    }

    @Override
    @Transactional
    public FarmRegistrationResponse rejectRegistration(int registrationId, CampaignNoteRequest request) {
        return reviewRegistration(registrationId, FarmRegistrationStatus.REJECTED, request);
    }

    private FarmRegistrationResponse reviewRegistration(int registrationId, FarmRegistrationStatus decision, CampaignNoteRequest request) {
        CampaignFarmRegistration r = findRegistration(registrationId);
        adminScopeService.requireCanAccessCampaign(r.getCampaign().getCampaignId());
        Campaign c = lockCampaign(r.getCampaign().getCampaignId());
        boolean topUp = topUpOpen(c);
        if (c.getStatus() != CampaignStatus.DRAFT && c.getStatus() != CampaignStatus.ACTIVE && !topUp) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
        if (r.getStatus() != FarmRegistrationStatus.PENDING) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
        r.setStatus(decision);
        r.setReviewNote(request != null ? request.getNote() : null);
        if (decision == FarmRegistrationStatus.APPROVED) {
            // Giá thu mua cố định theo giá admin đăng trong bài chiến dịch, không thương lượng
            r.setAgreedPricePerKg(c.getRescuePricePerKg().setScale(2, RoundingMode.HALF_UP));
            if (request != null && !isBlank(request.getAdminSignature())) {
                r.setAdminSignature(request.getAdminSignature().trim());
                r.setAdminSignedAt(LocalDateTime.now());
            }
            if (topUp) {
                // Lô bổ sung chỉ được chia đúng phần còn thiếu, không hơn
                BigDecimal need = topUpRemaining(c);
                if (need.signum() <= 0) throw new AppException(ErrorCode.CAMPAIGN_TOP_UP_EXCEEDED);
                r.setAllocatedVolumeKg(scale2(r.getSurplusVolumeKg().min(need)));
            }
        }
        r.setReviewedAt(LocalDateTime.now());
        r.setUpdatedAt(LocalDateTime.now());
        registrationRepository.save(r);
        boolean topUpApproved = topUp && decision == FarmRegistrationStatus.APPROVED;
        notify(r.getShop(), decision == FarmRegistrationStatus.APPROVED ? "Đăng ký chiến dịch được duyệt" : "Đăng ký chiến dịch bị từ chối",
                "Lô " + plain(r.getSurplusVolumeKg()) + " kg của bạn trong chiến dịch \"" + c.getTitle() + "\" "
                        + (topUpApproved ? "đã được duyệt bổ sung. Bạn được chia " + plain(r.getAllocatedVolumeKg())
                                + " kg, hãy mang đúng số này tới điểm tập kết."
                        : decision == FarmRegistrationStatus.APPROVED ? "đã được duyệt, giá thu mua " + plain(r.getAgreedPricePerKg()) + "đ/kg."
                        : "bị từ chối" + noteSuffix(r.getReviewNote())));
        // Đã chia đủ phần thiếu thì tự đóng kêu gọi bổ sung
        if (topUpApproved && topUpRemaining(c).signum() <= 0) {
            c.setTopUpClosedAt(LocalDateTime.now());
            c.setUpdatedAt(LocalDateTime.now());
            campaignRepository.save(c);
        }
        return toRegistrationResponse(r);
    }

    @Override
    @Transactional
    public CampaignResponse publishCampaign(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = lockCampaign(campaignId);
        requireStatus(c, CampaignStatus.DRAFT);
        if (!c.getCutoffAt().isAfter(LocalDateTime.now())) {
            throw new AppException(ErrorCode.CAMPAIGN_CUTOFF_PASSED);
        }
        if (registrationRepository.countByCampaign_CampaignIdAndStatus(campaignId, FarmRegistrationStatus.APPROVED) == 0) {
            throw new AppException(ErrorCode.CAMPAIGN_NO_APPROVED_FARM);
        }
        LocalDateTime now = LocalDateTime.now();
        if (c.getCallPostedAt() == null) c.setCallPostedAt(now);
        c.setStatus(CampaignStatus.ACTIVE);
        c.setPublishedAt(now);
        c.setUpdatedAt(now);
        return toCampaignResponse(campaignRepository.save(c));
    }

    @Override
    @Transactional
    public boolean autoPublishCampaign(int campaignId) {
        Campaign c = lockCampaign(campaignId);
        LocalDateTime now = LocalDateTime.now();
        if (c.getStatus() != CampaignStatus.DRAFT || c.getPublishAt() == null || c.getPublishAt().isAfter(now)
                || c.getAutoPublishFailedAt() != null || c.getCallPostedAt() != null) {
            return false;
        }
        try {
            // Ngày giờ đăng bài = lúc gửi lời kêu gọi nhà vườn góp hàng; mở bán đặt trước do admin bấm sau khi duyệt đủ hàng
            postFarmCall(campaignId);
            return true;
        } catch (AppException e) {
            // Không đăng được (vd chưa duyệt nhà vườn nào, đã qua hạn chốt): đánh dấu để không thử lại mỗi phút, báo admin
            c.setAutoPublishFailedAt(now);
            c.setUpdatedAt(now);
            campaignRepository.save(c);
            notifyAdmins("Chưa tự đăng được chiến dịch " + c.getCode(),
                    "Đến giờ đăng bài chiến dịch \"" + c.getTitle() + "\" nhưng chưa đăng được: "
                            + e.getErrorCode().getMessage() + ". Hãy xử lý rồi bấm đăng lời kêu gọi thủ công.",
                    campaignId);
            return false;
        }
    }

    @Override
    @Transactional
    public boolean evaluateFarmCutoff(int campaignId) {
        Campaign c = lockCampaign(campaignId);
        LocalDateTime now = LocalDateTime.now();
        if ((c.getStatus() != CampaignStatus.DRAFT && c.getStatus() != CampaignStatus.ACTIVE)
                || c.getFarmCutoffAt() == null || c.getFarmCutoffAt().isAfter(now) || c.getFarmCutoffCheckedAt() != null) {
            return false;
        }
        c.setFarmCutoffCheckedAt(now);
        c.setMinThresholdKg(threshold(c, registrationRepository.sumApprovedSurplus(campaignId)));
        BigDecimal contributed = nz(registrationRepository.sumActiveSurplus(campaignId));
        if (contributed.compareTo(c.getMinThresholdKg()) >= 0) {
            if (c.getStatus() == CampaignStatus.DRAFT) {
                if (c.getCallPostedAt() == null) c.setCallPostedAt(now);
                c.setStatus(CampaignStatus.ACTIVE);
                log.info("[Campaign] {} farm cutoff met ({} >= {}), auto-activated pre-order", c.getCode(), contributed, c.getMinThresholdKg());
            }
            c.setUpdatedAt(now);
            campaignRepository.save(c);
            return false;
        }
        String reason = "Nhà vườn chỉ góp " + plain(contributed) + " kg, chưa đủ ngưỡng tối thiểu "
                + plain(c.getMinThresholdKg()) + " kg lúc chốt góp hàng";
        log.info("[Campaign] {} farm cutoff unmet: contributed {} < min {}", c.getCode(), contributed, c.getMinThresholdKg());
        // Huỷ: lô nhà vườn chuyển "Huỷ theo chiến dịch" + báo từng shop; đơn đặt trước (nếu đã mở bán) được hoàn cọc
        cancelAndRefund(c, reason);
        notifyAdmins("Chiến dịch " + c.getCode() + " tự huỷ",
                "Chiến dịch \"" + c.getTitle() + "\" đã tự huỷ: " + reason + ".",
                campaignId);
        return true;
    }

    @Override
    @Transactional
    public CampaignResponse cancelCampaign(int campaignId, CampaignNoteRequest request) {
        adminScopeService.requireSystemAdmin();
        Campaign c = lockCampaign(campaignId);
        if (c.getStatus() != CampaignStatus.DRAFT && c.getStatus() != CampaignStatus.ACTIVE
                && c.getStatus() != CampaignStatus.THRESHOLD_MET) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
        String reason = request != null && request.getNote() != null && !request.getNote().isBlank()
                ? request.getNote() : "Admin huỷ chiến dịch";
        cancelAndRefund(c, reason);
        return toCampaignResponse(c);
    }

    @Override
    @Transactional
    public CampaignResponse startFulfilling(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = lockCampaign(campaignId);
        requireStatus(c, CampaignStatus.THRESHOLD_MET);
        // Chỉ gom hàng từ ngày bắt đầu chiến dịch (nhà vườn thu hoạch trước ngày này)
        if (c.getStartDate() != null && java.time.LocalDate.now(com.sang.be_capnong.BE_CapNong.VN_ZONE).isBefore(c.getStartDate())) {
            throw new AppException(ErrorCode.CAMPAIGN_NOT_STARTED, null,
                    java.util.Map.of("startDate", c.getStartDate().toString()));
        }
        // Phải có nhân sự phụ trách điểm tập kết (ACTIVE) trước khi bắt đầu gom hàng
        if (userRepository.findByRole_NameAndStatusAndManagedCampaign_CampaignId("ADMIN", UserStatus.ACTIVE, campaignId).isEmpty()) {
            throw new AppException(ErrorCode.CAMPAIGN_MANAGER_REQUIRED);
        }
        // Dự toán và gọi xe trước rồi mới gom hàng; xe chưa nhận đủ vẫn gom được (chỉ lấy tại điểm tập kết thì không cần xe)
        boolean needsTrucks = preOrderRepository.findByCampaign_CampaignIdAndStatusIn(campaignId, List.of(PreOrderStatus.DEPOSIT_PAID))
                .stream().anyMatch(p -> !isPickup(p));
        if (needsTrucks && !hubTripService.trucksCalled(campaignId)) {
            throw new AppException(ErrorCode.CAMPAIGN_TRUCKS_NOT_READY);
        }
        c.setStatus(CampaignStatus.FULFILLING);
        c.setUpdatedAt(LocalDateTime.now());
        campaignRepository.save(c);
        for (CampaignFarmRegistration r : registrationRepository
                .findByCampaign_CampaignIdAndStatusOrderByCreatedAtAsc(campaignId, FarmRegistrationStatus.APPROVED)) {
            if (r.getAllocatedVolumeKg() != null && r.getAllocatedVolumeKg().signum() > 0) {
                notify(r.getShop(), "Mang hàng tới điểm tập kết",
                        "Chiến dịch \"" + c.getTitle() + "\" bắt đầu gom hàng. Vui lòng mang " + plain(r.getAllocatedVolumeKg())
                                + " kg tới " + nvl(c.getCollectionSiteName(), "điểm tập kết") + " ("
                                + nvl(c.getCollectionSiteAddress(), "") + ")"
                                + (c.getDeliveryDate() != null ? " ngày " + c.getDeliveryDate() : "") + ".");
            }
        }
        for (PreOrder p : preOrderRepository.findByCampaign_CampaignIdAndStatusIn(campaignId, List.of(PreOrderStatus.DEPOSIT_PAID))) {
            if (isPickup(p)) {
                notify(p.getBuyer(), "Bắt đầu nhận hàng cho đơn của bạn",
                        "Chiến dịch \"" + c.getTitle() + "\" bắt đầu nhận nông sản từ nhà vườn tại "
                                + nvl(c.getCollectionSiteName(), "điểm tập kết") + ". CapNong sẽ báo ngay khi đơn " + p.getCode()
                                + " đóng gói xong để bạn tới lấy.");
            }
        }
        return toCampaignResponse(c);
    }

    @Override
    @Transactional
    public FarmRegistrationResponse recordIntake(int registrationId, CampaignIntakeRequest request) {
        CampaignFarmRegistration r = findRegistration(registrationId);
        Campaign c = r.getCampaign();
        adminScopeService.requireCanAccessCampaign(c.getCampaignId());
        requireStatus(c, CampaignStatus.FULFILLING);
        if (r.getStatus() != FarmRegistrationStatus.APPROVED) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
        if (r.getPaidOutAt() != null) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
        BigDecimal rejected = request == null || request.getRejectedWeightKg() == null ? BigDecimal.ZERO : request.getRejectedWeightKg();
        if (request == null || request.getReceivedWeightKg() == null || request.getReceivedWeightKg().signum() < 0
                || rejected.signum() < 0 || rejected.compareTo(request.getReceivedWeightKg()) > 0) {
            throw new AppException(ErrorCode.CAMPAIGN_INTAKE_INVALID);
        }
        // Nhà vườn chỉ được mang tối đa đúng phần được chia; thiếu thì kêu gọi bổ sung sau khi mọi nhà vườn đã giao
        // Sửa số cân của lô đã nhận bổ sung: số đã cân trước đó (gồm cả phần hư) vẫn hợp lệ
        if (r.getAllocatedVolumeKg() != null
                && request.getReceivedWeightKg().compareTo(r.getAllocatedVolumeKg().max(nz(r.getReceivedWeightKg()))) > 0) {
            throw new AppException(ErrorCode.CAMPAIGN_INTAKE_OVER_ALLOCATION);
        }
        // Vd: khai 100 kg, mang tới 100 kg nhưng 20 kg hư -> ghi nhận 80 kg đạt chuẩn vào chiến dịch
        boolean passed = request.getQualityPassed() == null || request.getQualityPassed();
        BigDecimal accepted = passed ? scale2(request.getReceivedWeightKg().subtract(rejected)) : BigDecimal.ZERO.setScale(2);
        r.setReceivedWeightKg(scale2(request.getReceivedWeightKg()));
        r.setRejectedWeightKg(passed ? scale2(rejected) : scale2(request.getReceivedWeightKg()));
        r.setAcceptedWeightKg(accepted);
        r.setQualityPassed(accepted.signum() > 0);
        // Sửa lại số cân sau khi đã đóng gói thì không được thấp hơn số kg đã đóng gói
        BigDecimal packed = nz(preOrderRepository.sumKgByStatuses(c.getCampaignId(), PACKED_STATUSES));
        if (packed.signum() > 0 && acceptedVolume(c.getCampaignId()).compareTo(packed) < 0) {
            throw new AppException(ErrorCode.CAMPAIGN_SHORTFALL);
        }
        if (request.getPhotoUrls() != null) {
            r.setIntakePhotoUrls(String.join(",", request.getPhotoUrls().stream()
                    .filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).toList()));
        }
        r.setIntakeNote(request.getNote());
        r.setIntakeAt(LocalDateTime.now());
        r.setUpdatedAt(LocalDateTime.now());
        CampaignFarmRegistration saved = registrationRepository.save(r);
        // Báo nhà vườn kết quả cân và tiền dự tính; tiền thật chỉ chuyển vào ví khi chiến dịch hoàn tất
        BigDecimal counted = countedKg(saved);
        BigDecimal estimate = effectivePrice(saved).multiply(counted).multiply(BigDecimal.ONE.subtract(farmerFeeRate))
                .setScale(0, RoundingMode.HALF_UP);
        notify(saved.getShop(), "Kết quả cân hàng chiến dịch",
                "Chiến dịch \"" + c.getTitle() + "\": cân được " + plain(saved.getReceivedWeightKg()) + " kg, loại "
                        + plain(saved.getRejectedWeightKg()) + " kg, đạt chuẩn " + plain(saved.getAcceptedWeightKg()) + " kg"
                        + (counted.compareTo(nz(saved.getAcceptedWeightKg())) < 0 ? " (tính tiền " + plain(counted) + " kg theo phần được chia)" : "")
                        + ". Tiền dự tính: " + plain(counted) + " kg × " + plain(effectivePrice(saved)) + "đ trừ phí dịch vụ "
                        + farmerFeeRate.multiply(BigDecimal.valueOf(100)).stripTrailingZeros().toPlainString() + "% = " + plain(estimate)
                        + "đ. Tiền sẽ vào ví khi chiến dịch hoàn tất."
                        + (isBlank(saved.getIntakeNote()) ? "" : " Ghi chú: " + saved.getIntakeNote()));
        return toRegistrationResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PreOrderResponse> getCampaignPreOrders(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = findCampaign(campaignId);
        Freshness f = freshness(c);
        return preOrderRepository.findByCampaign_CampaignIdOrderByCreatedAtAsc(campaignId).stream()
                .map(p -> withPriority(toPreOrderResponse(p), p, f)).toList();
    }

    @Override
    @Transactional
    public PreOrderResponse packPreOrder(int preOrderId, PreOrderPackRequest request) {
        PreOrder p = lockPreOrder(preOrderId);
        adminScopeService.requireCanAccessCampaign(p.getCampaign().getCampaignId());
        requirePackable(p);
        int campaignId = p.getCampaign().getCampaignId();
        p.setPackedCrates(null);
        LocalDateTime now = LocalDateTime.now();
        p.setSourceRegistration(pickSourceLot(campaignId, p.getTotalKg()));
        p.setStatus(PreOrderStatus.PROCESSING);
        p.setQrCode(newPackageToken());
        p.setDeliveryZone(request != null ? request.getDeliveryZone() : null);
        // Gán hub chặng cuối: ưu tiên admin chọn, kế tiếp hub đã xếp trong chuyến xe ra hub, không thì hub gần người mua nhất
        if (!isPickup(p)) {
            Integer plannedHubId = request != null && request.getHubId() != null
                    ? request.getHubId()
                    : (hubTripService != null ? hubTripService.plannedHubIdsByOrderId(campaignId).get(p.getPreOrderId()) : null);
            p.setHub(resolveHub(p, plannedHubId));
        }
        p.setPackedAt(now);
        p.setUpdatedAt(now);
        PreOrder saved = preOrderRepository.save(p);
        if (!isPickup(saved)) {
            notify(saved.getBuyer(), "Đơn đặt trước đã đóng gói",
                    "Đơn " + saved.getCode() + " (" + plain(saved.getTotalKg()) + " kg) đã đóng gói xong tại điểm tập kết và sắp được giao tới bạn."
                            + " Chuẩn bị " + plain(saved.getRemainingAmount()) + "đ trả khi nhận hàng.");
        }
        if (isPickup(saved)) {
            Campaign c = saved.getCampaign();
            notify(saved.getBuyer(), "Đơn đã đóng gói xong, mời bạn tới lấy",
                    "Đơn " + saved.getCode() + " (" + plain(saved.getTotalKg()) + " kg) đã đóng gói xong tại "
                            + nvl(c.getCollectionSiteName(), "điểm tập kết")
                            + (isBlank(c.getCollectionSiteAddress()) ? "" : " (" + c.getCollectionSiteAddress() + ")")
                            + ". Khi tới lấy, bạn đọc mã đơn " + saved.getCode() + " và trả " + plain(saved.getRemainingAmount()) + "đ còn lại.");
        }
        return toPreOrderResponse(saved);
    }

    @Override
    @Transactional
    public PreOrderResponse markPackedCrates(int preOrderId, com.sang.be_capnong.dto.request.campaign.PreOrderCrateRequest request) {
        PreOrder p = lockPreOrder(preOrderId);
        adminScopeService.requireCanAccessCampaign(p.getCampaign().getCampaignId());
        requirePackable(p);
        java.util.TreeSet<Integer> crates = new java.util.TreeSet<>();
        if (request != null && request.getCrates() != null) {
            request.getCrates().stream().filter(n -> n != null && n >= 1 && n <= p.getCrateQuantity()).forEach(crates::add);
        }
        // Đủ mọi thùng là đơn đóng gói xong
        if (crates.size() == p.getCrateQuantity()) return packPreOrder(preOrderId, null);
        p.setPackedCrates(crates.isEmpty() ? null
                : crates.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(",")));
        p.setUpdatedAt(LocalDateTime.now());
        return toPreOrderResponse(preOrderRepository.save(p));
    }

    /** Cân đủ lô và xử lý xong phần thiếu (bổ sung hoặc chốt bớt đơn) rồi mới đóng gói */
    private void requirePackable(PreOrder p) {
        requireStatus(p.getCampaign(), CampaignStatus.FULFILLING);
        if (p.getStatus() != PreOrderStatus.DEPOSIT_PAID) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        int campaignId = p.getCampaign().getCampaignId();
        if (intakePending(campaignId) > 0) {
            throw new AppException(ErrorCode.CAMPAIGN_INTAKE_PENDING);
        }
        if (nz(preOrderRepository.sumKgByStatuses(campaignId, PAID_STATUSES)).compareTo(acceptedVolume(campaignId)) > 0) {
            throw new AppException(ErrorCode.CAMPAIGN_SHORTFALL);
        }
    }

    // ───────────── Tem QR thùng hàng ─────────────

    private static final String PACKAGE_TOKEN_PREFIX = "CN";

    /** Mã trên tem: ngẫu nhiên, không đoán được vì ai có mã đều xem được thông tin thùng */
    private static String newPackageToken() {
        return PACKAGE_TOKEN_PREFIX + UUID.randomUUID().toString().replace("-", "");
    }

    private static boolean isPackageToken(String token) {
        return token != null && token.matches(PACKAGE_TOKEN_PREFIX + "[0-9a-f]{32}");
    }

    @Override
    @Transactional
    public List<PreOrderResponse> preparePackageLabels(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = findCampaign(campaignId);
        Freshness f = freshness(c);
        List<PreOrderResponse> labels = new ArrayList<>();
        // Chỉ in tem cho thùng chưa tới tay người nhận
        for (PreOrder p : preOrderRepository.findByCampaign_CampaignIdAndStatusIn(campaignId,
                List.of(PreOrderStatus.PROCESSING, PreOrderStatus.READY, PreOrderStatus.SHIPPING))) {
            if (!isPackageToken(p.getQrCode())) {
                p.setQrCode(newPackageToken());
                preOrderRepository.save(p);
            }
            labels.add(withPriority(toPreOrderResponse(p), p, f));
        }
        return labels;
    }

    @Override
    @Transactional
    public List<PreOrderResponse> getHubOrders(int hubId) {
        adminScopeService.requireCanAccessHub(hubId);
        hubService.find(hubId);
        java.util.Map<Integer, java.util.Set<Integer>> onTheWay = new java.util.HashMap<>();
        java.util.Map<Integer, java.util.Map<Integer, com.sang.be_capnong.entity.HubTrip>> tripsByCamp = new java.util.HashMap<>();
        java.util.Map<Integer, Freshness> fresh = new java.util.HashMap<>();
        List<PreOrderResponse> orders = new ArrayList<>();
        for (PreOrder p : preOrderRepository.findByHub_HubIdAndStatusInOrderByReadyAtDescPreOrderIdAsc(hubId,
                List.of(PreOrderStatus.PROCESSING, PreOrderStatus.READY, PreOrderStatus.SHIPPING, PreOrderStatus.DELIVERED, PreOrderStatus.FAILED))) {
            if (isPickup(p)) continue;
            // Đơn đóng gói trước đây chưa có mã tem thì cấp luôn để đối chiếu bằng QR
            if (!isPackageToken(p.getQrCode())) {
                p.setQrCode(newPackageToken());
                preOrderRepository.save(p);
            }
            int campaignId = p.getCampaign().getCampaignId();
            PreOrderResponse r = withPriority(toPreOrderResponse(p), p, fresh.computeIfAbsent(campaignId, k -> freshness(p.getCampaign())));
            r.setOnTheWay(p.getStatus() == PreOrderStatus.READY
                    && onTheWay.computeIfAbsent(campaignId, hubTripService::orderIdsOnTheWay).contains(p.getPreOrderId()));
            com.sang.be_capnong.entity.HubTrip trip = tripsByCamp
                    .computeIfAbsent(campaignId, hubTripService::tripsByOrderId)
                    .get(p.getPreOrderId());
            if (trip != null) {
                r.setTripNo(trip.getTripNo());
                r.setTripStatus(trip.getStatus().name());
                if (trip.getDriver() != null) {
                    r.setTripDriverName(trip.getDriver().getFullName());
                    r.setTripDriverPhone(trip.getDriver().getPhoneNumber());
                    r.setTripDriverVehicle(trip.getDriver().getVehicleNumber());
                }
            }
            orders.add(r);
        }
        return orders;
    }

    @Override
    @Transactional(readOnly = true)
    public PackageTraceResponse tracePackage(String token) {
        PreOrder p = (isPackageToken(token) ? preOrderRepository.findByQrCode(token) : Optional.<PreOrder>empty())
                .orElseThrow(() -> new AppException(ErrorCode.PRE_ORDER_NOT_FOUND));
        Campaign c = p.getCampaign();
        PreOrderResponse info = withPriority(toPreOrderResponse(p), p, freshness(c));
        CampaignFarmRegistration lot = p.getSourceRegistration();
        return PackageTraceResponse.builder()
                .orderCode(p.getCode())
                .campaignTitle(c.getTitle())
                .status(p.getStatus().name())
                .hubStage(info.getHubStage())
                .recipientName(p.getRecipientName())
                .totalKg(p.getTotalKg())
                .crateKg(p.getCrateSize().getKg())
                .crateQuantity(p.getCrateQuantity())
                .crateWeights(com.sang.be_capnong.util.CrateSplitter.decodeWeights(p.getCrateWeights(), p.getCrateSize(), p.getCrateQuantity()))
                .productName(info.getSourceProductName())
                .farmName(info.getSourceShopName())
                .harvestDate(info.getSourceHarvestDate())
                .collectionSiteName(c.getCollectionSiteName())
                .qualityPassed(lot != null && Boolean.TRUE.equals(lot.getQualityPassed()))
                .checkedAt(lot != null ? lot.getIntakeAt() : null)
                .shelfLifeTier(info.getShelfLifeTier())
                .bestBefore(info.getDeliverBy())
                .packedAt(p.getPackedAt())
                .deliveredAt(p.getDeliveredAt())
                .build();
    }

    @Override
    @Transactional
    public PreOrderResponse confirmPickup(int preOrderId) {
        PreOrder p = lockPreOrder(preOrderId);
        adminScopeService.requireCanAccessCampaign(p.getCampaign().getCampaignId());
        requireStatus(p.getCampaign(), CampaignStatus.FULFILLING);
        if (!isPickup(p) || p.getStatus() != PreOrderStatus.PROCESSING) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        LocalDateTime now = LocalDateTime.now();
        escrowService.recordRemainingCollected(p);
        p.setStatus(PreOrderStatus.DELIVERED);
        p.setDeliveredAt(now);
        p.setUpdatedAt(now);
        PreOrder saved = preOrderRepository.save(p);
        notify(saved.getBuyer(), "Đã nhận hàng", "Bạn đã nhận đơn " + saved.getCode() + " tại điểm tập kết. Cảm ơn bạn đã đồng hành cùng nhà vườn!");
        return toPreOrderResponse(saved);
    }

    @Override
    @Transactional
    public PreOrderResponse remindPickup(int preOrderId) {
        PreOrder p = lockPreOrder(preOrderId);
        adminScopeService.requireCanAccessCampaign(p.getCampaign().getCampaignId());
        requireStatus(p.getCampaign(), CampaignStatus.FULFILLING);
        if (!isPickup(p) || p.getStatus() != PreOrderStatus.PROCESSING) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        Campaign c = p.getCampaign();
        notify(p.getBuyer(), "Nhắc nhận hàng tại điểm tập kết",
                "Đơn " + p.getCode() + " (" + plain(p.getTotalKg()) + " kg) đã đóng gói và đang chờ bạn tại "
                        + nvl(c.getCollectionSiteName(), "điểm tập kết")
                        + (isBlank(c.getCollectionSiteAddress()) ? "" : " (" + c.getCollectionSiteAddress() + ")")
                        + ". Hàng tươi nên bạn vui lòng tới lấy sớm, đọc mã " + p.getCode() + " và trả " + plain(p.getRemainingAmount())
                        + "đ còn lại. Nếu không tới lấy, đơn sẽ bị huỷ và không hoàn tiền cọc.");
        p.setPickupRemindedAt(LocalDateTime.now());
        p.setPickupRemindCount((p.getPickupRemindCount() == null ? 0 : p.getPickupRemindCount()) + 1);
        p.setUpdatedAt(LocalDateTime.now());
        return toPreOrderResponse(preOrderRepository.save(p));
    }

    @Override
    @Transactional
    public PreOrderResponse markPickupNoShow(int preOrderId, CampaignNoteRequest request) {
        PreOrder p = lockPreOrder(preOrderId);
        adminScopeService.requireCanAccessCampaign(p.getCampaign().getCampaignId());
        requireStatus(p.getCampaign(), CampaignStatus.FULFILLING);
        if (!isPickup(p) || p.getStatus() != PreOrderStatus.PROCESSING) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        // Phải nhắc khách ít nhất 1 lần trước khi đánh dấu không đến
        if (p.getPickupRemindedAt() == null) {
            throw new AppException(ErrorCode.PRE_ORDER_PICKUP_NOT_REMINDED);
        }
        LocalDateTime now = LocalDateTime.now();
        p.setStatus(PreOrderStatus.FAILED);
        p.setFailReason(request != null && !isBlank(request.getNote()) ? request.getNote().trim() : "Khách không tới điểm tập kết nhận hàng");
        p.setUpdatedAt(now);
        PreOrder saved = preOrderRepository.save(p);
        notify(saved.getBuyer(), "Đơn đặt trước bị huỷ do không tới nhận",
                "Bạn không tới nhận đơn " + saved.getCode() + " tại điểm tập kết sau khi CapNong đã nhắc. Đơn được đóng lại, tiền cọc "
                        + plain(saved.getDepositAmount()) + "đ không được hoàn theo điều khoản đặt trước.");
        return toPreOrderResponse(saved);
    }

    /** Admin đổi giá / hạn chốt / ngày giao / điểm tập kết khi đã có nhà vườn đăng ký: cập nhật giá lô và báo từng shop */
    private void notifyFarmsOfChanges(Campaign c, BigDecimal oldPrice, LocalDateTime oldCutoff, LocalDate oldDelivery, String oldSite) {
        List<String> changes = new ArrayList<>();
        boolean priceChanged = oldPrice != null && c.getRescuePricePerKg() != null && oldPrice.compareTo(c.getRescuePricePerKg()) != 0;
        if (priceChanged) changes.add("giá giải cứu " + plain(oldPrice) + "đ → " + plain(c.getRescuePricePerKg()) + "đ/kg");
        if (!Objects.equals(oldCutoff, c.getCutoffAt())) changes.add("hạn chốt " + c.getCutoffAt().toLocalDate());
        if (!Objects.equals(oldDelivery, c.getDeliveryDate())) changes.add("ngày giao " + c.getDeliveryDate());
        String site = nvl(c.getCollectionSiteName(), "") + "|" + nvl(c.getCollectionSiteAddress(), "");
        if (!site.equals(oldSite)) changes.add("điểm tập kết " + nvl(c.getCollectionSiteName(), "") + " " + nvl(c.getCollectionSiteAddress(), ""));
        if (changes.isEmpty()) return;
        for (CampaignFarmRegistration r : registrationRepository.findByCampaign_CampaignIdOrderByCreatedAtAsc(c.getCampaignId())) {
            if (r.getStatus() != FarmRegistrationStatus.PENDING
                    && r.getStatus() != FarmRegistrationStatus.AWAITING_SIGNATURE
                    && r.getStatus() != FarmRegistrationStatus.APPROVED) continue;
            String priceNote = "";
            if (priceChanged) {
                BigDecimal price = c.getRescuePricePerKg().setScale(2, RoundingMode.HALF_UP);
                r.setProposedPricePerKg(price);
                if (r.getStatus() == FarmRegistrationStatus.APPROVED) r.setAgreedPricePerKg(price);
                r.setUpdatedAt(LocalDateTime.now());
                registrationRepository.save(r);
                priceNote = " Lô của bạn tính theo giá mới " + plain(price) + "đ/kg.";
            }
            notify(r.getShop(), "Chiến dịch có thay đổi",
                    "Chiến dịch \"" + c.getTitle() + "\" vừa đổi " + String.join(", ", changes) + "." + priceNote
                            + " Nếu có vướng mắc, hãy nhắn tin với CapNong.");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public CampaignShippingQuoteResponse quoteShipping(int campaignId, BigDecimal totalKg, String method, Double lat, Double lng, String address) {
        return shippingCalculator.quote(findCampaign(campaignId), totalKg, method, lat, lng, address);
    }

    private static boolean isPickup(PreOrder p) {
        return CampaignShippingCalculator.PICKUP.equalsIgnoreCase(p.getFulfillmentMethod());
    }

    @Override
    @Transactional
    public CampaignResponse completeCampaign(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = lockCampaign(campaignId);
        requireStatus(c, CampaignStatus.FULFILLING);
        if (preOrderRepository.countByCampaign_CampaignIdAndStatusIn(campaignId, IN_PROGRESS_STATUSES) > 0) {
            throw new AppException(ErrorCode.CAMPAIGN_NOT_ALL_DELIVERED);
        }
        // Chặn hoàn tất chiến dịch nếu còn đơn giao thất bại do hàng hỏng/có vấn đề đang chờ shipper hoàn về hub
        boolean hasPendingHubReturn = preOrderRepository
                .findByCampaign_CampaignIdAndStatusIn(campaignId, List.of(PreOrderStatus.FAILED))
                .stream()
                .anyMatch(p -> Boolean.TRUE.equals(p.getReturnToHubRequired()) && p.getReturnedToHubAt() == null);
        if (hasPendingHubReturn) {
            throw new AppException(ErrorCode.CAMPAIGN_NOT_ALL_DELIVERED);
        }
        LocalDateTime now = LocalDateTime.now();
        // Chỉ chi trả nhà vườn khi người mua đã hết hạn báo hàng hư và mọi báo hư đã xử lý
        if (damageClaimRepository.countByPreOrder_Campaign_CampaignIdAndStatus(campaignId, DamageClaimStatus.PENDING) > 0) {
            throw new AppException(ErrorCode.CAMPAIGN_CLAIMS_PENDING);
        }
        LocalDateTime lastDelivered = preOrderRepository.findByCampaign_CampaignIdAndStatusIn(campaignId, List.of(PreOrderStatus.DELIVERED))
                .stream().map(PreOrder::getDeliveredAt).filter(java.util.Objects::nonNull).max(LocalDateTime::compareTo).orElse(null);
        if (lastDelivered != null && lastDelivered.plusHours(com.sang.be_capnong.service.campaign.DamageClaimService.CLAIM_WINDOW_HOURS).isAfter(now)) {
            throw new AppException(ErrorCode.CAMPAIGN_CLAIM_WINDOW_OPEN, null,
                    java.util.Map.of("completableAt", lastDelivered.plusHours(com.sang.be_capnong.service.campaign.DamageClaimService.CLAIM_WINDOW_HOURS).toString()));
        }

        // 1. Giải ngân tiền cọc đang giữ (đơn đã giao, hoặc giao thất bại do người mua -> cọc không hoàn)
        for (PreOrder p : preOrderRepository.findByCampaign_CampaignIdAndStatusIn(campaignId,
                List.of(PreOrderStatus.DELIVERED, PreOrderStatus.FAILED))) {
            CampaignDeposit d = depositRepository.findByPreOrderIdForUpdate(p.getPreOrderId()).orElse(null);
            if (d != null && d.getStatus() == CampaignDepositStatus.HELD_IN_ESCROW) {
                escrowService.releaseDeposit(d);
                d.setStatus(CampaignDepositStatus.RELEASED_TO_FARMER);
                d.setReleasedAt(now);
                d.setUpdatedAt(now);
                depositRepository.save(d);
            }
        }

        // 2. Chi trả nhà vườn theo kg cân thực tế đạt chuẩn x giá thu mua cố định của chiến dịch, trừ phí dịch vụ nông dân
        BigDecimal keepRate = BigDecimal.ONE.subtract(farmerFeeRate);
        for (CampaignFarmRegistration r : registrationRepository
                .findByCampaign_CampaignIdAndStatusOrderByCreatedAtAsc(campaignId, FarmRegistrationStatus.APPROVED)) {
            if (r.getPaidOutAt() != null || !Boolean.TRUE.equals(r.getQualityPassed()) || r.getReceivedWeightKg() == null) {
                continue;
            }
            // Chỉ trả tiền cho kg đạt chuẩn (đã trừ hàng hư), tối đa bằng phần được phân bổ
            BigDecimal kg = countedKg(r);
            if (kg.signum() <= 0) continue;
            BigDecimal net = effectivePrice(r).multiply(kg).multiply(keepRate).setScale(0, RoundingMode.HALF_UP);
            escrowService.payoutFarm(r, net);
            r.setPayoutAmount(net);
            r.setPaidOutAt(now);
            r.setUpdatedAt(now);
            registrationRepository.save(r);
            notify(r.getShop(), "Đã nhận tiền chiến dịch",
                    "Chiến dịch \"" + c.getTitle() + "\" hoàn tất. Ví của bạn được cộng " + plain(net) + "đ cho "
                            + plain(kg) + " kg.");
        }

        c.setStatus(CampaignStatus.COMPLETED);
        c.setCompletedAt(now);
        c.setFinishDate(now.toLocalDate());
        c.setUpdatedAt(now);
        Campaign saved = campaignRepository.save(c);

        // 3. Thông báo chiến dịch thành công cho người mua đã nhận hàng & Admin
        java.util.Set<Integer> notifiedBuyers = new java.util.HashSet<>();
        for (PreOrder p : preOrderRepository.findByCampaign_CampaignIdAndStatusIn(campaignId, List.of(PreOrderStatus.DELIVERED))) {
            if (p.getBuyer() != null && notifiedBuyers.add(p.getBuyer().getId())) {
                notify(p.getBuyer(), "Chiến dịch giải cứu thành công",
                        "Chiến dịch \"" + c.getTitle() + "\" đã hoàn thành thành công. Cảm ơn bạn đã đồng hành!");
            }
        }
        notifyAdmins("Chiến dịch hoàn thành",
                "Chiến dịch \"" + c.getTitle() + "\" (" + c.getCode() + ") đã tự động hoàn tất & chi trả.",
                campaignId);
        return toCampaignResponse(saved);
    }

    @Override
    @Transactional
    public CampaignResponse resolveShortfall(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = lockCampaign(campaignId);
        requireStatus(c, CampaignStatus.FULFILLING);
        if (intakePending(campaignId) > 0) {
            throw new AppException(ErrorCode.CAMPAIGN_INTAKE_PENDING);
        }
        if (topUpOpen(c)) {
            c.setTopUpClosedAt(LocalDateTime.now());
        }
        List<PreOrder> unpacked = preOrderRepository.findByCampaign_CampaignIdAndStatusOrderByDepositPaidAtAscPreOrderIdAsc(
                campaignId, PreOrderStatus.DEPOSIT_PAID).stream().map(p -> lockPreOrder(p.getPreOrderId())).toList();
        Map<Integer, Integer> keep = planShortfall(campaignId, unpacked);
        BigDecimal removedKg = BigDecimal.ZERO;
        LocalDateTime now = LocalDateTime.now();
        for (PreOrder p : unpacked) {
            Integer canServe = keep.get(p.getPreOrderId());
            if (canServe == null) continue;
            List<Integer> weights = com.sang.be_capnong.util.CrateSplitter.decodeWeights(p.getCrateWeights(), p.getCrateSize(), p.getCrateQuantity());
            List<Integer> keptWeights = weights.subList(0, Math.min(canServe, weights.size()));
            BigDecimal newKg = com.sang.be_capnong.util.CrateSplitter.sumKg(keptWeights);
            BigDecimal oldKg = p.getTotalKg() != null ? p.getTotalKg() : com.sang.be_capnong.util.CrateSplitter.sumKg(weights);
            removedKg = removedKg.add(oldKg.subtract(newKg).max(BigDecimal.ZERO));
            CampaignDeposit d = depositRepository.findByPreOrderIdForUpdate(p.getPreOrderId()).orElse(null);
            if (canServe == 0) {
                // Không còn hàng cho đơn này: huỷ và hoàn toàn bộ cọc
                BigDecimal refund = d != null && d.getStatus() == CampaignDepositStatus.HELD_IN_ESCROW ? d.getAmount() : BigDecimal.ZERO;
                if (refund.signum() > 0) {
                    escrowService.refundDeposit(d);
                    d.setStatus(CampaignDepositStatus.REFUNDED);
                    d.setRefundedAt(now);
                    d.setUpdatedAt(now);
                    depositRepository.save(d);
                }
                p.setStatus(PreOrderStatus.CANCELLED);
                p.setCancelReason("Thiếu hàng tại điểm tập kết: nhà vườn giao không đủ kg đạt chuẩn");
                p.setCancelledAt(now);
                p.setShortfallRefundAmount(scale2(nz(p.getShortfallRefundAmount()).add(refund)));
                p.setUpdatedAt(now);
                preOrderRepository.save(p);
                notify(p.getBuyer(), "Đơn đặt trước bị huỷ do thiếu hàng",
                        "Nhà vườn giao thiếu nên chiến dịch \"" + c.getTitle() + "\" không đủ hàng cho đơn " + p.getCode()
                                + ". " + plain(refund) + "đ tiền cọc đã được hoàn vào ví CapNong của bạn. Xin lỗi bạn vì sự bất tiện này.");
                continue;
            }
            // Giao được một phần: giảm số thùng, tính lại tiền, hoàn phần cọc dư
            int oldQty = p.getCrateQuantity();
            BigDecimal newTotal = p.getUnitPrice().multiply(newKg).setScale(0, RoundingMode.HALF_UP);
            // Thiếu hàng không phải lỗi người mua: giữ nguyên phí giao dù số kg giảm xuống mốc phí cao hơn
            BigDecimal newDeposit = depositOf(newTotal, nz(p.getShippingFee()), c.getDepositPercent());
            BigDecimal refund = p.getDepositAmount().subtract(newDeposit).max(BigDecimal.ZERO);
            if (d != null && d.getStatus() == CampaignDepositStatus.HELD_IN_ESCROW && refund.signum() > 0) {
                escrowService.refundDepositPart(d, refund);
                d.setAmount(newDeposit);
                d.setUpdatedAt(now);
                depositRepository.save(d);
            }
            if (p.getOriginalCrateQuantity() == null) p.setOriginalCrateQuantity(oldQty);
            p.setCrateQuantity(keptWeights.size());
            p.setCrateWeights(com.sang.be_capnong.util.CrateSplitter.encodeWeights(keptWeights));
            p.setCrateSize(com.sang.be_capnong.util.CrateSplitter.primarySize(keptWeights));
            p.setTotalKg(scale2(newKg));
            p.setTotalAmount(newTotal);
            p.setDepositAmount(newDeposit);
            BigDecimal newRemaining = newTotal.subtract(newDeposit).add(nz(p.getShippingFee())).subtract(nz(p.getShippingDiscountAmount())).max(BigDecimal.ZERO);
        if (p.getShipper() != null && p.getCodReservedAmount() != null) {
            escrowService.adjustShipperCodReserve(p, newRemaining);
        }
        p.setRemainingAmount(newRemaining);
            p.setShortfallRefundAmount(scale2(nz(p.getShortfallRefundAmount()).add(refund)));
            p.setUpdatedAt(now);
            preOrderRepository.save(p);
            notify(p.getBuyer(), "Đơn đặt trước được giảm số thùng do thiếu hàng",
                    "Nhà vườn giao thiếu nên đơn " + p.getCode() + " còn " + canServe + "/" + oldQty + " thùng ("
                            + plain(newKg) + " kg). " + plain(refund) + "đ tiền cọc dư đã được hoàn vào ví CapNong. Khi nhận hàng bạn trả "
                            + plain(p.getRemainingAmount()) + "đ.");
        }
        // Số kg đã bán giảm theo phần bị bớt
        c.setBookedVolumeKg(scale2(nz(c.getBookedVolumeKg()).subtract(removedKg).max(BigDecimal.ZERO)));
        c.setUpdatedAt(now);
        return toCampaignResponse(campaignRepository.save(c));
    }

    @Override
    @Transactional(readOnly = true)
    public com.sang.be_capnong.dto.response.campaign.ShortfallPreviewResponse previewShortfall(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = findCampaign(campaignId);
        requireStatus(c, CampaignStatus.FULFILLING);
        if (intakePending(campaignId) > 0) {
            throw new AppException(ErrorCode.CAMPAIGN_INTAKE_PENDING);
        }
        List<PreOrder> unpacked = preOrderRepository.findByCampaign_CampaignIdAndStatusOrderByDepositPaidAtAscPreOrderIdAsc(
                campaignId, PreOrderStatus.DEPOSIT_PAID);
        Map<Integer, Integer> keep = planShortfall(campaignId, unpacked);
        List<com.sang.be_capnong.dto.response.campaign.ShortfallPreviewResponse.Item> items = new ArrayList<>();
        BigDecimal removed = BigDecimal.ZERO;
        BigDecimal refundTotal = BigDecimal.ZERO;
        for (PreOrder p : unpacked) {
            Integer crates = keep.get(p.getPreOrderId());
            if (crates == null) continue;
            BigDecimal crateKg = p.getCrateSize().kgDecimal();
            removed = removed.add(crateKg.multiply(BigDecimal.valueOf(p.getCrateQuantity() - crates)));
            CampaignDeposit d = depositRepository.findByPreOrder_PreOrderId(p.getPreOrderId()).orElse(null);
            boolean held = d != null && d.getStatus() == CampaignDepositStatus.HELD_IN_ESCROW;
            BigDecimal newTotal = p.getUnitPrice().multiply(crateKg.multiply(BigDecimal.valueOf(crates))).setScale(0, RoundingMode.HALF_UP);
            BigDecimal refund = !held ? BigDecimal.ZERO
                    : crates == 0 ? d.getAmount()
                    : p.getDepositAmount().subtract(depositOf(newTotal, nz(p.getShippingFee()), c.getDepositPercent())).max(BigDecimal.ZERO);
            refundTotal = refundTotal.add(refund);
            items.add(com.sang.be_capnong.dto.response.campaign.ShortfallPreviewResponse.Item.builder()
                    .preOrderId(p.getPreOrderId()).code(p.getCode()).recipientName(p.getRecipientName())
                    .crateKg(crateKg.intValue()).oldCrates(p.getCrateQuantity()).newCrates(crates).refund(refund).build());
        }
        BigDecimal shortfall = nz(preOrderRepository.sumKgByStatuses(campaignId, PAID_STATUSES)).subtract(acceptedVolume(campaignId));
        return com.sang.be_capnong.dto.response.campaign.ShortfallPreviewResponse.builder()
                .shortfallKg(shortfall.max(BigDecimal.ZERO)).removedKg(removed).refundTotal(refundTotal).items(items).build();
    }

    /** Hàng còn lại cho các đơn chưa đóng gói = đạt chuẩn - đã đóng gói / giao; mã đơn bị giảm -> số thùng còn giữ */
    private Map<Integer, Integer> planShortfall(int campaignId, List<PreOrder> unpacked) {
        BigDecimal available = acceptedVolume(campaignId).subtract(nz(preOrderRepository.sumKgByStatuses(campaignId, PACKED_STATUSES)));
        return com.sang.be_capnong.service.campaign.ShortfallPlanner.plan(unpacked.stream()
                .map(p -> new com.sang.be_capnong.service.campaign.ShortfallPlanner.Demand(
                        p.getPreOrderId(),
                        com.sang.be_capnong.util.CrateSplitter.decodeWeights(p.getCrateWeights(), p.getCrateSize(), p.getCrateQuantity()),
                        p.getCrateSize().kgDecimal(), p.getCrateQuantity(), p.getDepositPaidAt()))
                .toList(), available);
    }

    // ═════════════════════════ CÔNG KHAI / NGƯỜI MUA ═════════════════════════

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CampaignResponse> getActiveCampaigns(int page, int size) {
        Page<Campaign> result = campaignRepository.findByStatusInOrderByCreatedAtDesc(
                List.of(CampaignStatus.ACTIVE), PageRequest.of(Math.max(page, 0), clampSize(size)));
        return PageResponse.from(result, result.getContent().stream().map(this::toCampaignResponse).toList());
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<CampaignResponse> getPublicCampaigns(String phase, int page, int size) {
        PageRequest pr = PageRequest.of(Math.max(page, 0), clampSize(size));
        String p = phase == null ? "ONGOING" : phase.trim().toUpperCase(Locale.ROOT);
        Page<Campaign> result = switch (p) {
            case "UPCOMING" -> campaignRepository.findByStatusAndCallPostedAtIsNotNullOrderByCreatedAtDesc(CampaignStatus.DRAFT, pr);
            case "ONGOING" -> campaignRepository.findByStatusInOrderByCreatedAtDesc(List.of(CampaignStatus.ACTIVE), pr);
            case "DELIVERING" -> campaignRepository.findByStatusInOrderByCreatedAtDesc(
                    List.of(CampaignStatus.THRESHOLD_MET, CampaignStatus.FULFILLING), pr);
            case "DONE" -> campaignRepository.findByStatusInOrderByCreatedAtDesc(List.of(CampaignStatus.COMPLETED), pr);
            default -> throw new AppException(ErrorCode.INVALID_KEY);
        };
        return PageResponse.from(result, result.getContent().stream().map(this::toCampaignResponse).toList());
    }

    @Override
    @Transactional(readOnly = true)
    public CampaignResponse getPublicCampaign(int campaignId) {
        Campaign c = findCampaign(campaignId);
        if (c.getStatus() == CampaignStatus.DRAFT && c.getCallPostedAt() == null) {
            throw new AppException(ErrorCode.CAMPAIGN_NOT_FOUND);
        }
        return toCampaignResponse(c);
    }

    @Override
    @Transactional
    public PreOrderResponse createPreOrder(int campaignId, PreOrderCreateRequest request) {
        User buyer = currentUser();
        boolean pickup = request != null && CampaignShippingCalculator.PICKUP.equalsIgnoreCase(request.getFulfillmentMethod());
        List<Integer> crateWeights = null;
        if (request != null && request.getTotalKg() != null) {
            com.sang.be_capnong.util.CrateSplitter.Split split = com.sang.be_capnong.util.CrateSplitter.split(request.getTotalKg())
                    .orElseThrow(() -> new AppException(ErrorCode.PRE_ORDER_KG_INVALID));
            request.setCrateSize(split.size());
            request.setCrateQuantity(split.quantity());
            crateWeights = split.weights();
        }
        if (request == null || request.getCrateSize() == null || request.getCrateQuantity() == null
                || request.getCrateQuantity() < 1 || (!pickup && isBlank(request.getShippingAddress()))
                || isBlank(request.getRecipientName()) || isBlank(request.getRecipientPhone())) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID);
        }
        if (!request.getCrateSize().buyerSelectable()) {
            throw new AppException(ErrorCode.PRE_ORDER_CRATE_SIZE_NOT_ALLOWED);
        }
        if (crateWeights == null) {
            crateWeights = com.sang.be_capnong.util.CrateSplitter.decodeWeights(null, request.getCrateSize(), request.getCrateQuantity());
        }
        Campaign c = lockCampaign(campaignId);
        if (pickup && !CampaignShippingCalculator.pickupEnabled(c)) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID);
        }
        requireStatus(c, CampaignStatus.ACTIVE);
        LocalDateTime now = LocalDateTime.now();
        if (!c.getCutoffAt().isAfter(now)) {
            throw new AppException(ErrorCode.CAMPAIGN_CUTOFF_PASSED);
        }

        BigDecimal totalKg = com.sang.be_capnong.util.CrateSplitter.sumKg(crateWeights);
        if (totalKg.compareTo(remainingVolumeForBooking(c)) > 0) {
            throw new AppException(ErrorCode.CAMPAIGN_VOLUME_EXCEEDED);
        }

        BigDecimal total = c.getRescuePricePerKg().multiply(totalKg).setScale(0, RoundingMode.HALF_UP);
        // Phí giao theo tổng kg + phụ phí tuyến xa (> 300 km); baseFee theo khoảng cách chỉ để tính cước trả shipper
        Double km = pickup ? null : shippingCalculator.distanceKm(c, request.getShippingLatitude(),
                request.getShippingLongitude(), request.getShippingAddress());
        BigDecimal baseFee = km == null ? BigDecimal.ZERO : shippingCalculator.baseFee(km);
        BigDecimal shipFee = pickup ? BigDecimal.ZERO : shippingCalculator.fee(totalKg, km);
        // Cọc = % x (tiền hàng + phí giao); phần còn lại trả khi nhận hàng
        BigDecimal deposit = depositOf(total, shipFee, c.getDepositPercent());
        String address = pickup
                ? "Nhận tại " + nvl(c.getCollectionSiteName(), "điểm tập kết") + (isBlank(c.getCollectionSiteAddress()) ? "" : ": " + c.getCollectionSiteAddress())
                : request.getShippingAddress().trim();
        PreOrder p = preOrderRepository.save(PreOrder.builder()
                .code(nextCode("PO"))
                .campaign(c)
                .buyer(buyer)
                .crateSize(request.getCrateSize())
                .crateQuantity(request.getCrateQuantity())
                .crateWeights(com.sang.be_capnong.util.CrateSplitter.encodeWeights(crateWeights))
                .totalKg(scale2(totalKg))
                .unitPrice(c.getRescuePricePerKg())
                .totalAmount(total)
                .depositAmount(deposit)
                .remainingAmount(total.subtract(deposit).add(shipFee))
                .fulfillmentMethod(pickup ? CampaignShippingCalculator.PICKUP : CampaignShippingCalculator.DELIVERY)
                .deliveryWard(pickup ? null : request.getDeliveryWard())
                .shippingDistanceKm(km)
                .shippingBaseFee(baseFee)
                .shippingFee(shipFee)
                .shippingDiscountAmount(BigDecimal.ZERO)
                .recipientName(request.getRecipientName().trim())
                .recipientPhone(request.getRecipientPhone().trim())
                .shippingAddress(address)
                .shippingLatitude(pickup ? c.getCollectionSiteLatitude() : request.getShippingLatitude())
                .shippingLongitude(pickup ? c.getCollectionSiteLongitude() : request.getShippingLongitude())
                .note(request.getNote())
                .status(PreOrderStatus.PENDING)
                .createdAt(now)
                .updatedAt(now)
                .build());

        long orderCode = nextPayosOrderCode();
        // Trả cọc bằng ví trước (nếu chọn), phần còn lại qua PayOS
        BigDecimal walletPart = Boolean.TRUE.equals(request.getUseWallet())
                ? escrowService.buyerBalance(buyer).min(deposit).setScale(0, RoundingMode.DOWN)
                : BigDecimal.ZERO;
        BigDecimal payosPart = deposit.subtract(walletPart);
        CampaignDeposit d = CampaignDeposit.builder()
                .preOrder(p)
                .amount(deposit)
                .walletAmount(walletPart)
                .payosOrderCode(String.valueOf(orderCode))
                .status(CampaignDepositStatus.PENDING)
                .createdAt(now)
                .updatedAt(now)
                .build();
        if (walletPart.signum() > 0) {
            escrowService.payDepositFromWallet(p, walletPart);
        }
        if (payosPart.signum() <= 0) {
            // Ví trả đủ cọc: ghi nhận cọc ngay, không cần link PayOS
            depositRepository.save(d);
            p.setDeposit(d);
            settleDeposit(d.getPayosOrderCode());
            return toPreOrderResponse(preOrderRepository.findById(p.getPreOrderId()).orElseThrow());
        }
        try {
            CreatePaymentLinkRequest.CreatePaymentLinkRequestBuilder b = CreatePaymentLinkRequest.builder()
                    .orderCode(orderCode)
                    .amount(payosPart.longValueExact())
                    .description(truncate("COC " + p.getCode(), 25))
                    .returnUrl(withQuery(defaultReturnUrl, p.getPreOrderId()))
                    .cancelUrl(withQuery(defaultCancelUrl, p.getPreOrderId()));
            if (preOrderExpireMinutes > 0) {
                b.expiredAt(java.time.Instant.now().plusSeconds(preOrderExpireMinutes * 60L).getEpochSecond());
            }
            CreatePaymentLinkResponse res = payOS.paymentRequests().create(b.build());
            d.setCheckoutUrl(res.getCheckoutUrl());
            d.setQrCodeUrl(res.getQrCode());
        } catch (Exception e) {
            log.error("[Campaign] Cannot create PayOS deposit link for pre-order {}: {}", p.getCode(), e.getMessage(), e);
            throw new AppException(ErrorCode.PAYMENT_FAILED);
        }
        depositRepository.save(d);
        p.setDeposit(d);
        return toPreOrderResponse(p);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<PreOrderResponse> getMyPreOrders(int page, int size) {
        Page<PreOrder> result = preOrderRepository.findByBuyer_IdOrderByCreatedAtDesc(currentUser().getId(),
                PageRequest.of(Math.max(page, 0), clampSize(size)));
        java.util.Map<Integer, java.util.Map<Integer, com.sang.be_capnong.service.campaign.HubTripService.OrderTripTimeline>> tlCache = new java.util.HashMap<>();
        java.util.Map<Integer, java.util.Map<Integer, String>> stageCache = new java.util.HashMap<>();
        List<PreOrderResponse> items = result.getContent().stream().map(p -> {
            PreOrderResponse r = toPreOrderResponse(p, stageCache);
            enrichBuyerTimeline(r, tlCache);
            return sanitizeForBuyer(r);
        }).toList();
        return PageResponse.from(result, items);
    }

    @Override
    @Transactional(readOnly = true)
    public PreOrderResponse getPreOrder(int preOrderId) {
        PreOrder p = preOrderRepository.findById(preOrderId)
                .orElseThrow(() -> new AppException(ErrorCode.PRE_ORDER_NOT_FOUND));
        User me = currentUser();
        boolean isPrivileged = isAdmin(me) || isRole(me, "SHIPPER");
        boolean allowed = isAdmin(me) || p.getBuyer().getId() == me.getId()
                || (p.getShipper() != null && p.getShipper().getId() == me.getId())
                || (isRole(me, "SHIPPER") && p.getStatus() == PreOrderStatus.READY && p.getShipper() == null);
        if (!allowed) {
            throw new AppException(ErrorCode.PRE_ORDER_NOT_OWNER);
        }
        PreOrderResponse r = toPreOrderResponse(p);
        enrichBuyerTimeline(r, new java.util.HashMap<>());
        return isPrivileged ? r : sanitizeForBuyer(r);
    }

    @Override
    public PreOrderResponse confirmDepositPayment(int preOrderId) {
        PreOrder p = preOrderRepository.findById(preOrderId)
                .orElseThrow(() -> new AppException(ErrorCode.PRE_ORDER_NOT_FOUND));
        if (p.getBuyer().getId() != currentUser().getId()) {
            throw new AppException(ErrorCode.PRE_ORDER_NOT_OWNER);
        }
        CampaignDeposit d = depositRepository.findByPreOrder_PreOrderId(preOrderId).orElse(null);
        if (d != null && d.getStatus() == CampaignDepositStatus.PENDING && d.getPayosOrderCode() != null) {
            final String code = d.getPayosOrderCode();
            try {
                // Gọi HTTP PayOS ngoài transaction để không giữ L1 cache snapshot cũ
                PaymentLink link = payOS.paymentRequests().get(Long.parseLong(code));
                if (link != null && PaymentLinkStatus.PAID.equals(link.getStatus())) {
                    if (transactionTemplate != null) {
                        transactionTemplate.executeWithoutResult(s -> settleDeposit(code));
                    } else {
                        settleDeposit(code);
                    }
                }
            } catch (Exception e) {
                log.warn("[Campaign] Cannot check PayOS status for {}: {}", code, e.getMessage());
            }
        }
        return toPreOrderResponse(preOrderRepository.findById(preOrderId).orElseThrow());
    }

    @Override
    @Transactional
    public PreOrderResponse cancelPreOrder(int preOrderId) {
        PreOrder p = lockPreOrder(preOrderId);
        if (p.getBuyer().getId() != currentUser().getId()) {
            throw new AppException(ErrorCode.PRE_ORDER_NOT_OWNER);
        }
        if (p.getStatus() != PreOrderStatus.PENDING) {
            // Đã cọc thì không tự huỷ được: cọc chỉ hoàn khi chiến dịch bị huỷ
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        cancelUnpaidPreOrder(p, "Người mua huỷ trước khi cọc");
        return toPreOrderResponse(p);
    }

    // ═════════════════════════════ NHÀ VƯỜN ═════════════════════════════

    @Override
    @Transactional(readOnly = true)
    public List<CampaignResponse> getOpenFarmCalls() {
        LocalDateTime now = LocalDateTime.now();
        List<Campaign> calls = new ArrayList<>(campaignRepository.findOpenCalls().stream()
                .filter(c -> topUpOpen(c) || c.getCutoffAt().isAfter(now)).toList());
        // Shop được rủ vào đề xuất đã duyệt: thấy trước chiến dịch dù lời kêu gọi chưa tới giờ đăng (chưa đăng ký được)
        proposalMemberRepository.findByShop_IdAndRoleOrderByInvitedAtDesc(currentUser().getId(), ProposalMemberRole.INVITED).stream()
                .filter(m -> m.getStatus() != ProposalMemberStatus.DECLINED && m.getStatus() != ProposalMemberStatus.REMOVED)
                .map(m -> m.getProposal().getCampaign())
                .filter(c -> c != null && c.getStatus() == CampaignStatus.DRAFT && c.getCallPostedAt() == null && c.getCutoffAt().isAfter(now))
                .forEach(c -> {
                    if (calls.stream().noneMatch(x -> x.getCampaignId() == c.getCampaignId())) calls.add(c);
                });
        return calls.stream().map(this::toCampaignResponse).toList();
    }

    @Override
    @Transactional
    public FarmRegistrationResponse registerFarm(int campaignId, FarmRegistrationRequest request) {
        User shop = currentUser();
        // Chỉ shop đã được duyệt hồ sơ và đang hoạt động mới được góp hàng
        if (!isRole(shop, "SHOP") || shop.getStatus() != UserStatus.ACTIVE || Boolean.FALSE.equals(shop.getShopActive())) {
            throw new AppException(ErrorCode.CAMPAIGN_SHOP_NOT_VERIFIED);
        }
        if (request == null || request.getSurplusVolumeKg() == null || request.getSurplusVolumeKg().signum() <= 0) {
            throw new AppException(ErrorCode.CAMPAIGN_REGISTRATION_INVALID);
        }
        Campaign c = lockCampaign(campaignId);
        boolean topUp = topUpOpen(c);
        if (topUp) {
            if (request.getHarvestDate() == null) request.setHarvestDate(LocalDate.now());
            if (request.getShelfLifeTier() == null) request.setShelfLifeTier(ShelfLifeTier.DAYS_3_4);
        }
        if (request.getHarvestDate() == null) {
            throw new AppException(ErrorCode.CAMPAIGN_REGISTRATION_INVALID);
        }
        boolean open = (c.getStatus() == CampaignStatus.DRAFT && c.getCallPostedAt() != null)
                || c.getStatus() == CampaignStatus.ACTIVE || topUp;
        if (!open) {
            throw new AppException(ErrorCode.CAMPAIGN_CALL_NOT_OPEN);
        }
        if (topUp) {
            // Kêu gọi bổ sung: chỉ nhận tối đa phần còn thiếu
            if (request.getSurplusVolumeKg().compareTo(topUpRemaining(c)) > 0) {
                throw new AppException(ErrorCode.CAMPAIGN_TOP_UP_EXCEEDED);
            }
        } else if (!c.getCutoffAt().isAfter(LocalDateTime.now())) {
            throw new AppException(ErrorCode.CAMPAIGN_CUTOFF_PASSED);
        } else if (c.getFarmCutoffAt() != null && !c.getFarmCutoffAt().isAfter(LocalDateTime.now())) {
            // Nhà vườn chỉ góp hàng tới hạn chốt góp hàng (lô bổ sung không bị giới hạn này)
            throw new AppException(ErrorCode.CAMPAIGN_FARM_CUTOFF_PASSED);
        }
        // Ngày thu hoạch phải trước ngày bắt đầu chiến dịch (chiến dịch cũ chưa có ngày bắt đầu: không sau ngày chốt)
        // Lô bổ sung: không sau 2 ngày tới
        if (topUp) {
            if (request.getHarvestDate().isAfter(LocalDate.now().plusDays(2))) throw new AppException(ErrorCode.CAMPAIGN_HARVEST_AFTER_CUTOFF);
        } else if (c.getStartDate() != null) {
            if (!request.getHarvestDate().isBefore(c.getStartDate())) throw new AppException(ErrorCode.CAMPAIGN_HARVEST_NOT_BEFORE_START);
        } else if (request.getHarvestDate().isAfter(c.getCutoffAt().toLocalDate())) {
            throw new AppException(ErrorCode.CAMPAIGN_HARVEST_AFTER_CUTOFF);
        }
        // Nhà vườn được góp thêm lô mới cho cùng chiến dịch; mỗi lô là một đơn đăng ký riêng để duyệt / cân / chi trả
        // Tên nông sản và giá lấy theo chiến dịch, shop chỉ khai ảnh lô, thời gian bảo quản và cam kết
        List<String> images = request.getProductImageUrls() == null ? List.of()
                : request.getProductImageUrls().stream().filter(u -> u != null && !u.isBlank()).map(String::trim).toList();
        if (images.isEmpty() || images.size() > 5
                || request.getShelfLifeTier() == null || !Boolean.TRUE.equals(request.getPriceCommitted())) {
            throw new AppException(ErrorCode.CAMPAIGN_PRODUCT_INVALID);
        }
        // Hàng phải còn tươi tới ngày giao: thu hoạch không sau ngày giao và (ngày giao - ngày thu hoạch) <= số ngày bảo quản
        // Mức bảo quản tính từ ngày chốt: ngày giao phải nằm trong số ngày còn tươi sau ngày chốt
        // (lô bổ sung về sau ngày giao dự kiến nên tính từ ngày thu hoạch, giao sớm nhất ngày mai)
        LocalDate anchor = freshAnchor(freshBase(c), request.getHarvestDate());
        LocalDate deliverOn = c.getDeliveryDate();
        if (topUp && (deliverOn == null || deliverOn.isBefore(LocalDate.now().plusDays(1)))) {
            deliverOn = LocalDate.now().plusDays(1);
        }
        if (deliverOn != null && deliverOn.isAfter(anchor.plusDays(request.getShelfLifeTier().getMaxDays()))) {
            throw new AppException(ErrorCode.CAMPAIGN_SHELF_LIFE_TOO_SHORT);
        }
        LocalDateTime now = LocalDateTime.now();
        String shopSig = !isBlank(request.getShopSignature()) ? request.getShopSignature().trim() : null;
        CampaignFarmRegistration r = registrationRepository.save(CampaignFarmRegistration.builder()
                .campaign(c)
                .shop(shop)
                .surplusVolumeKg(scale2(request.getSurplusVolumeKg()))
                .harvestDate(request.getHarvestDate())
                .note(request.getNote())
                .productName(campaignProduct(c))
                .productImageUrls(String.join(",", images))
                .proposedPricePerKg(c.getRescuePricePerKg().setScale(2, RoundingMode.HALF_UP))
                .priceCommitted(true)
                .shelfLifeTier(request.getShelfLifeTier())
                .shopSignature(shopSig)
                .shopSignedAt(shopSig != null ? now : null)
                .status(FarmRegistrationStatus.PENDING)
                .createdAt(now)
                .updatedAt(now)
                .build());
        String shopLabel = shop.getShopName() != null && !shop.getShopName().isBlank()
                ? shop.getShopName() : nvl(shop.getFullName(), "Nhà vườn #" + shop.getId());
        notifyAdmins("Nhà vườn đăng ký chiến dịch " + c.getCode(),
                shopLabel + " vừa đăng ký góp " + plain(r.getSurplusVolumeKg()) + " kg vào chiến dịch \""
                        + c.getTitle() + "\". Vào tab Nhà vườn & nhận hàng để duyệt.",
                c.getCampaignId());
        return toRegistrationResponse(r);
    }

    @Override
    @Transactional
    public FarmRegistrationResponse adminAddRegistration(int campaignId, AdminFarmRegistrationRequest request) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        if (request == null || request.getShopId() == null || request.getSurplusVolumeKg() == null
                || request.getSurplusVolumeKg().signum() <= 0 || request.getHarvestDate() == null
                || request.getShelfLifeTier() == null) {
            throw new AppException(ErrorCode.CAMPAIGN_REGISTRATION_INVALID);
        }
        User shop = userRepository.findById(request.getShopId()).orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));
        if (!isRole(shop, "SHOP") || shop.getStatus() != UserStatus.ACTIVE || Boolean.FALSE.equals(shop.getShopActive())) {
            throw new AppException(ErrorCode.CAMPAIGN_SHOP_NOT_VERIFIED);
        }
        Campaign c = lockCampaign(campaignId);
        // Admin nhập hộ khi chiến dịch còn đang gom hàng (chưa đủ ngưỡng / chưa chốt); không bị chặn bởi hạn góp hàng
        if (c.getStatus() != CampaignStatus.DRAFT && c.getStatus() != CampaignStatus.ACTIVE) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
        // Cùng luật ngày thu hoạch như shop tự đăng ký
        if (c.getStartDate() != null) {
            if (!request.getHarvestDate().isBefore(c.getStartDate())) throw new AppException(ErrorCode.CAMPAIGN_HARVEST_NOT_BEFORE_START);
        } else if (request.getHarvestDate().isAfter(c.getCutoffAt().toLocalDate())) {
            throw new AppException(ErrorCode.CAMPAIGN_HARVEST_AFTER_CUTOFF);
        }
        BigDecimal price = c.getRescuePricePerKg();
        String productName = campaignProduct(c);
        LocalDateTime now = LocalDateTime.now();
        String note = isBlank(request.getNote()) ? "CapNong nhập hộ theo xác nhận của shop" : "CapNong nhập hộ: " + request.getNote().trim();
        if (note.length() > 500) note = note.substring(0, 500);
        CampaignFarmRegistration r = registrationRepository.save(CampaignFarmRegistration.builder()
                .campaign(c)
                .shop(shop)
                .surplusVolumeKg(scale2(request.getSurplusVolumeKg()))
                .harvestDate(request.getHarvestDate())
                .note(note)
                .productName(productName)
                .productImageUrls("")
                .proposedPricePerKg(price.setScale(2, RoundingMode.HALF_UP))
                .priceCommitted(true)
                .shelfLifeTier(request.getShelfLifeTier())
                .status(FarmRegistrationStatus.PENDING)
                .createdAt(now)
                .updatedAt(now)
                .build());
        notify(shop, "CapNong đã ghi nhận lô hàng của bạn",
                "CapNong đã nhập hộ lô " + plain(r.getSurplusVolumeKg()) + " kg " + productName + " (thu hoạch "
                        + request.getHarvestDate() + ") cho chiến dịch \"" + c.getTitle() + "\" theo xác nhận của bạn.");
        // Shop đã đồng ý góp nên duyệt luôn
        return reviewRegistration(r.getRegistrationId(), FarmRegistrationStatus.APPROVED,
                CampaignNoteRequest.builder().note(note).build());
    }

    @Override
    @Transactional
    public FarmRegistrationResponse supplementSupply(int campaignId, AdminSupplementRequest request) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        if (request == null || request.getWeightKg() == null || request.getWeightKg().signum() <= 0
                || (request.getShopId() == null) == (request.getNewShop() == null)) {
            throw new AppException(ErrorCode.CAMPAIGN_SUPPLEMENT_INVALID);
        }
        Campaign c = lockCampaign(campaignId);
        requireStatus(c, CampaignStatus.FULFILLING);
        BigDecimal kg = scale2(request.getWeightKg());
        // Sàn chỉ mua đúng phần người mua còn thiếu
        if (kg.compareTo(topUpRemaining(c)) > 0) {
            throw new AppException(ErrorCode.CAMPAIGN_TOP_UP_EXCEEDED);
        }
        User shop = request.getNewShop() != null ? createSupplierShop(request.getNewShop())
                : userRepository.findById(request.getShopId()).orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));
        List<CampaignFarmRegistration> lots = registrationRepository
                .findByCampaign_CampaignIdAndStatusOrderByCreatedAtAsc(campaignId, FarmRegistrationStatus.APPROVED).stream()
                .filter(x -> x.getShop() != null && x.getShop().getId() == shop.getId() && x.getPaidOutAt() == null)
                .toList();
        // Shop đã trong chiến dịch: cộng vào lô đã cân gần nhất, không thì lô chưa được chia kg
        CampaignFarmRegistration r = lots.stream().filter(x -> x.getIntakeAt() != null).reduce((a, b) -> b)
                .orElseGet(() -> lots.stream().filter(x -> nz(x.getAllocatedVolumeKg()).signum() == 0).reduce((a, b) -> b).orElse(null));
        if (r == null && !lots.isEmpty()) {
            throw new AppException(ErrorCode.CAMPAIGN_INTAKE_PENDING);
        }
        LocalDateTime now = LocalDateTime.now();
        if (r == null) {
            r = newSupplierLot(c, shop, now);
        }
        r.setSupplementKg(scale2((r.getSupplementKg() != null ? r.getSupplementKg()
                : com.sang.be_capnong.service.campaign.SupplySummaryCalculator.notedSupplement(r.getIntakeNote())).add(kg)));
        BigDecimal accepted = scale2(countedKg(r).add(kg));
        r.setAcceptedWeightKg(accepted);
        r.setReceivedWeightKg(scale2(nz(r.getReceivedWeightKg()).add(kg)));
        r.setRejectedWeightKg(scale2(nz(r.getRejectedWeightKg())));
        r.setQualityPassed(true);
        r.setAllocatedVolumeKg(scale2(nz(r.getAllocatedVolumeKg()).max(accepted)));
        r.setSurplusVolumeKg(scale2(nz(r.getSurplusVolumeKg()).max(r.getAllocatedVolumeKg())));
        String note = (isBlank(r.getIntakeNote()) ? "" : r.getIntakeNote() + " · ")
                + "Bổ sung " + plain(kg) + " kg ngày " + now.toLocalDate();
        r.setIntakeNote(note.length() > 500 ? note.substring(note.length() - 500) : note);
        r.setIntakeAt(now);
        r.setUpdatedAt(now);
        CampaignFarmRegistration saved = registrationRepository.save(r);
        // Đã đủ phần thiếu thì đóng kêu gọi bổ sung đang mở
        if (topUpOpen(c) && topUpRemaining(c).signum() <= 0) {
            c.setTopUpClosedAt(now);
            c.setUpdatedAt(now);
            campaignRepository.save(c);
        }
        notify(shop, "CapNong đã nhận hàng bổ sung",
                "CapNong đã nhận thêm " + plain(kg) + " kg cho chiến dịch \"" + c.getTitle() + "\", giá thu mua "
                        + plain(effectivePrice(saved)) + "đ/kg. Tiền sẽ vào ví khi chiến dịch hoàn tất.");
        return toRegistrationResponse(saved);
    }

    /** Lô cho shop chưa tham gia: đã thoả thuận trực tiếp nên duyệt luôn, kg được cộng khi cân nhận */
    private CampaignFarmRegistration newSupplierLot(Campaign c, User shop, LocalDateTime now) {
        if (!isRole(shop, "SHOP") || shop.getStatus() != UserStatus.ACTIVE || Boolean.FALSE.equals(shop.getShopActive())) {
            throw new AppException(ErrorCode.CAMPAIGN_SHOP_NOT_VERIFIED);
        }
        BigDecimal price = c.getRescuePricePerKg();
        return CampaignFarmRegistration.builder()
                .campaign(c)
                .shop(shop)
                .surplusVolumeKg(BigDecimal.ZERO)
                .harvestDate(now.toLocalDate())
                .note("CapNong nhận bổ sung tại điểm tập kết")
                .productName(campaignProduct(c))
                .productImageUrls("")
                .proposedPricePerKg(price.setScale(2, RoundingMode.HALF_UP))
                .agreedPricePerKg(price.setScale(2, RoundingMode.HALF_UP))
                .priceCommitted(true)
                .shelfLifeTier(ShelfLifeTier.DAYS_3_4)
                .status(FarmRegistrationStatus.APPROVED)
                .reviewedAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    /** Tạo tài khoản cho shop hoàn toàn mới để nhận tiền; mật khẩu ngẫu nhiên, shop đặt lại qua "Quên mật khẩu" */
    private User createSupplierShop(AdminSupplementRequest.NewShop s) {
        if (isBlank(s.getShopName()) || isBlank(s.getOwnerName()) || isBlank(s.getPhoneNumber())
                || isBlank(s.getEmail()) || isBlank(s.getAddress())) {
            throw new AppException(ErrorCode.CAMPAIGN_SUPPLEMENT_INVALID);
        }
        String phone = s.getPhoneNumber().trim();
        String email = s.getEmail().trim();
        if (!phone.matches("^(0|\\+84)[35789][0-9]{8}$")) throw new AppException(ErrorCode.PHONE_NUMBER_INVALID);
        if (email.length() > 100 || !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new AppException(ErrorCode.EMAIL_INVALID);
        if (userRepository.existsByEmail(email)) throw new AppException(ErrorCode.USER_EXISTED);
        if (userRepository.existsByPhoneNumber(phone)) throw new AppException(ErrorCode.PHONE_EXISTED);
        Role role = roleRepository.findByName("SHOP").orElseThrow(() -> new AppException(ErrorCode.ROLE_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now();
        return userRepository.save(User.builder()
                .email(email)
                .password(passwordEncoder.encode(UUID.randomUUID().toString()))
                .shopName(s.getShopName().trim())
                .fullName(s.getOwnerName().trim())
                .phoneNumber(phone)
                .address(s.getAddress().trim())
                .bankName(trimToNull(s.getBankName()))
                .bankAccount(trimToNull(s.getBankAccount()))
                .bankAccountHolder(trimToNull(s.getBankAccountHolder()))
                .status(UserStatus.ACTIVE)
                .shopActive(true)
                .ratingAverage(0.0)
                .role(role)
                .createAt(now)
                .updateAt(now)
                .build());
    }

    // ═══════════════════════ BANNER ĐẦU TRANG CHỦ ═══════════════════════

    private static final int HOME_BANNER_DEFAULT_SECONDS = 6;
    private static final int HOME_BANNER_MAX = 10;

    @Override
    @Transactional(readOnly = true)
    public com.sang.be_capnong.dto.response.campaign.HomeBannerConfigResponse getHomeBanners(boolean publicOnly) {
        if (!publicOnly) {
            adminScopeService.requireSystemAdmin();
        }
        List<Campaign> picked = campaignRepository.findByHomeSlideOrderIsNotNullOrderByHomeSlideOrderAsc();
        // Số giây lưu trên chính các chiến dịch đang gắn banner (không cần bảng cấu hình riêng)
        int seconds = picked.stream().map(Campaign::getHomeSlideSeconds).filter(Objects::nonNull)
                .findFirst().orElse(HOME_BANNER_DEFAULT_SECONDS);
        List<CampaignResponse> list = picked.stream()
                .filter(c -> !publicOnly || isPublicOnHome(c))
                .map(this::toCampaignResponse)
                .toList();
        return com.sang.be_capnong.dto.response.campaign.HomeBannerConfigResponse.builder()
                .intervalSeconds(seconds).campaigns(list).build();
    }

    @Override
    @Transactional
    public com.sang.be_capnong.dto.response.campaign.HomeBannerConfigResponse updateHomeBanners(HomeBannerConfigRequest request) {
        adminScopeService.requireSystemAdmin();
        if (request == null) throw new AppException(ErrorCode.CAMPAIGN_HOME_BANNER_INVALID);
        int seconds = request.getIntervalSeconds() == null ? HOME_BANNER_DEFAULT_SECONDS : request.getIntervalSeconds();
        List<Integer> ids = request.getCampaignIds() == null ? List.of()
                : new ArrayList<>(new LinkedHashSet<>(request.getCampaignIds().stream().filter(Objects::nonNull).toList()));
        if (seconds < 3 || seconds > 30 || ids.size() > HOME_BANNER_MAX) {
            throw new AppException(ErrorCode.CAMPAIGN_HOME_BANNER_INVALID);
        }
        // Bỏ gắn các chiến dịch không còn trong danh sách
        for (Campaign c : campaignRepository.findByHomeSlideOrderIsNotNullOrderByHomeSlideOrderAsc()) {
            if (!ids.contains(c.getCampaignId())) {
                c.setHomeSlideOrder(null);
                c.setHomeSlideSeconds(null);
                campaignRepository.save(c);
            }
        }
        for (int i = 0; i < ids.size(); i++) {
            Campaign c = findCampaign(ids.get(i));
            if (c.getStatus() == CampaignStatus.CANCELLED || c.getStatus() == CampaignStatus.COMPLETED) {
                throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
            }
            c.setHomeSlideOrder(i + 1);
            c.setHomeSlideSeconds(seconds);
            campaignRepository.save(c);
        }
        return getHomeBanners(false);
    }

    /** Người dùng thấy: đã đăng lời kêu gọi / đang mở bán / đủ ngưỡng / đang gom hàng */
    private static boolean isPublicOnHome(Campaign c) {
        return (c.getStatus() == CampaignStatus.DRAFT && c.getCallPostedAt() != null)
                || c.getStatus() == CampaignStatus.ACTIVE
                || c.getStatus() == CampaignStatus.THRESHOLD_MET
                || c.getStatus() == CampaignStatus.FULFILLING;
    }

    @Override
    @Transactional(readOnly = true)
    public List<FarmRegistrationResponse> getMyRegistrations() {
        return registrationRepository.findMineWithExistingCampaign(currentUser().getId()).stream()
                .map(this::toRegistrationResponse).toList();
    }

    @Override
    @Transactional
    public FarmRegistrationResponse signRegistrationContract(int registrationId, String signature) {
        if (isBlank(signature)) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        }
        User me = currentUser();
        CampaignFarmRegistration r = findRegistration(registrationId);
        if (r.getShop() == null || r.getShop().getId() != me.getId()) {
            throw new AppException(ErrorCode.CAMPAIGN_ACTION_ADMIN_ONLY);
        }
        if (r.getStatus() != FarmRegistrationStatus.AWAITING_SIGNATURE
                && !(r.getStatus() == FarmRegistrationStatus.APPROVED && isBlank(r.getShopSignature()))) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
        LocalDateTime now = LocalDateTime.now();
        r.setShopSignature(signature.trim());
        r.setShopSignedAt(now);
        r.setPriceCommitted(Boolean.TRUE);
        if (r.getStatus() == FarmRegistrationStatus.AWAITING_SIGNATURE) {
            r.setStatus(FarmRegistrationStatus.APPROVED);
        }
        if (r.getReviewedAt() == null) {
            r.setReviewedAt(now);
        }
        r.setUpdatedAt(now);
        registrationRepository.save(r);

        Campaign c = r.getCampaign();
        notifyAdmins("Nhà vườn đã ký hợp đồng điện tử",
                nvl(me.getShopName(), me.getFullName()) + " đã ký hợp đồng điện tử cho lô "
                        + plain(r.getSurplusVolumeKg()) + " kg (" + nvl(r.getProductName(), c.getTitle())
                        + ") trong chiến dịch \"" + c.getTitle() + "\".",
                c.getCampaignId());
        return toRegistrationResponse(r);
    }

    // ═════════════════════════════ CHIA ĐƠN GIAO ═════════════════════════════

    /** Độ tươi của chiến dịch: độ bền ngắn nhất của lô nhà vườn + mốc hàng về điểm tập kết */
    private record Freshness(com.sang.be_capnong.enums.ShelfLifeTier tier, LocalDateTime arrivedAt) {}

    private static final java.util.Map<String, Integer> PRIORITY_RANK = java.util.Map.of("URGENT", 0, "HIGH", 1, "NORMAL", 2);
    private static final java.util.Comparator<PreOrderResponse> PRIORITY_ORDER = java.util.Comparator
            .comparing((PreOrderResponse r) -> PRIORITY_RANK.getOrDefault(r.getPriorityLevel(), 3))
            .thenComparing(PreOrderResponse::getDeliverBy, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()));

    private Freshness freshness(Campaign c) {
        com.sang.be_capnong.enums.ShelfLifeTier tier = null;
        LocalDateTime arrived = null;
        for (CampaignFarmRegistration r : registrationRepository
                .findByCampaign_CampaignIdAndStatusOrderByCreatedAtAsc(c.getCampaignId(), FarmRegistrationStatus.APPROVED)) {
            if (r.getShelfLifeTier() != null && (tier == null || r.getShelfLifeTier().getMaxDays() < tier.getMaxDays())) {
                tier = r.getShelfLifeTier();
            }
            // Mốc tính tươi: ngày chốt chiến dịch (lô bổ sung thu hoạch sau ngày chốt thì tính từ ngày thu hoạch)
            LocalDateTime t = lotAnchor(c, r);
            if (t != null && (arrived == null || t.isBefore(arrived))) arrived = t;
        }
        return new Freshness(tier, arrived);
    }

    /**
     * Gấp: hàng chỉ giữ 1–2 ngày, hoặc còn dưới 24h tới hạn tươi.
     * Ưu tiên: còn dưới 48h, hoặc đơn giao lại sau khi thất bại.
     * Thường: còn lại.
     */
    /** Mốc tính độ tươi = mốc gốc; lô thu hoạch sau mốc đó (lô bổ sung) thì tính từ ngày thu hoạch */
    private static LocalDate freshAnchor(LocalDate base, LocalDate harvestDate) {
        return harvestDate != null && harvestDate.isAfter(base) ? harvestDate : base;
    }

    /** Mốc gốc tính độ bền = ngày kết thúc chiến dịch (chiến dịch cũ chưa có ngày kết thúc: ngày chốt) */
    private static LocalDate freshBase(Campaign c) {
        return c.getEndDate() != null ? c.getEndDate() : c.getCutoffAt().toLocalDate();
    }

    private static LocalDateTime lotAnchor(Campaign c, CampaignFarmRegistration r) {
        return freshAnchor(freshBase(c), r.getHarvestDate()).atStartOfDay();
    }

    private PreOrderResponse withPriority(PreOrderResponse r, PreOrder p, Freshness campaignFresh) {
        // Ưu tiên theo đúng lô hàng đóng cho đơn (shop đã phân loại thời gian bảo quản); chưa gán lô thì theo cả chiến dịch
        CampaignFarmRegistration lot = p.getSourceRegistration();
        Freshness f = lot != null && lot.getShelfLifeTier() != null
                ? new Freshness(lot.getShelfLifeTier(), lotAnchor(p.getCampaign(), lot))
                : campaignFresh;
        if (lot != null) {
            r.setSourceRegistrationId(lot.getRegistrationId());
            r.setSourceShopName(lot.getShop() != null ? nvl(lot.getShop().getShopName(), lot.getShop().getFullName()) : null);
            r.setSourceProductName(lot.getProductName());
            r.setSourceHarvestDate(lot.getHarvestDate());
        }
        LocalDateTime base = f.arrivedAt() != null ? f.arrivedAt() : (p.getPackedAt() != null ? p.getPackedAt() : LocalDateTime.now());
        int days = f.tier() != null ? f.tier().getMaxDays() : 4;
        LocalDateTime deliverBy = base.plusDays(days);
        long hoursLeft = java.time.Duration.between(LocalDateTime.now(), deliverBy).toHours();
        int retries = p.getRetryCount() == null ? 0 : p.getRetryCount();
        String level;
        String reason;
        if (f.tier() == com.sang.be_capnong.enums.ShelfLifeTier.DAYS_2_3) {
            level = "URGENT";
            reason = "Chỉ giữ tươi 2–3 ngày sau ngày kết thúc chiến dịch";
        } else if (hoursLeft <= 24) {
            level = "URGENT";
            reason = hoursLeft <= 0 ? "Đã quá hạn tươi, giao ngay" : "Còn " + Math.max(hoursLeft, 1) + "h tới hạn tươi";
        } else if (hoursLeft <= 48 || retries > 0) {
            level = "HIGH";
            reason = retries > 0 ? "Giao lại lần " + (retries + 1) : "Còn " + hoursLeft + "h tới hạn tươi";
        } else {
            level = "NORMAL";
            reason = "Còn " + (hoursLeft / 24) + " ngày tới hạn tươi";
        }
        r.setPriorityLevel(level);
        r.setPriorityReason(reason);
        r.setDeliverBy(deliverBy);
        r.setShelfLifeTier(f.tier() != null ? f.tier().name() : null);
        r.setRetryCount(retries);
        return r;
    }

    /**
     * Chọn lô nhà vườn để đóng thùng cho đơn: lô nhanh hỏng nhất (thời gian bảo quản ngắn, thu hoạch sớm) được dùng trước,
     * để hàng dễ hỏng ra khỏi kho sớm nhất. Chỉ lấy lô đã cân nhận đạt chuẩn và còn đủ kg.
     */
    private CampaignFarmRegistration pickSourceLot(int campaignId, BigDecimal kg) {
        List<CampaignFarmRegistration> lots = registrationRepository
                .findByCampaign_CampaignIdAndStatusOrderByCreatedAtAsc(campaignId, FarmRegistrationStatus.APPROVED).stream()
                .filter(r -> countedKg(r).signum() > 0)
                .sorted(java.util.Comparator
                        .comparingInt((CampaignFarmRegistration r) -> r.getShelfLifeTier() != null ? r.getShelfLifeTier().getMaxDays() : 99)
                        .thenComparing(CampaignFarmRegistration::getHarvestDate, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())))
                .toList();
        CampaignFarmRegistration fallback = null;
        for (CampaignFarmRegistration r : lots) {
            BigDecimal left = countedKg(r).subtract(nz(preOrderRepository.sumKgBySourceRegistration(r.getRegistrationId(), PACKED_STATUSES)));
            if (left.compareTo(kg) >= 0) return r;
            if (fallback == null && left.signum() > 0) fallback = r;
        }
        return fallback != null ? fallback : (lots.isEmpty() ? null : lots.get(0));
    }

    /** Hub giao chặng cuối: hub chỉ định > hub đã gán > hub gần người mua nhất > hub gần điểm tập kết nhất */
    private com.sang.be_capnong.entity.DeliveryHub resolveHub(PreOrder p, Integer hubId) {
        if (hubId != null) return hubService.find(hubId);
        if (p.getHub() != null && p.getHub().isActive()) return p.getHub();
        com.sang.be_capnong.entity.DeliveryHub near = hubService.nearest(p.getShippingLatitude(), p.getShippingLongitude());
        if (near != null) return near;
        Campaign c = p.getCampaign();
        return hubService.nearest(c.getCollectionSiteLatitude(), c.getCollectionSiteLongitude());
    }

    private static String hubLabel(PreOrder p) {
        return p.getHub() != null ? "hub " + p.getHub().getName() + " (" + p.getHub().getAddress() + ")" : "hub giao hàng";
    }

    /** Khu giao = phường người mua chọn lúc đặt; đơn cũ không có thì lấy cụm áp chót của địa chỉ */
    private static String zoneOf(PreOrder p) {
        if (!isBlank(p.getDeliveryWard())) return p.getDeliveryWard().trim();
        if (!isBlank(p.getDeliveryZone())) return p.getDeliveryZone().trim();
        String a = nvl(p.getShippingAddress(), "");
        String[] parts = a.split(",");
        return parts.length >= 2 ? parts[parts.length - 2].trim() : "Chưa rõ khu vực";
    }

    @Override
    @Transactional(readOnly = true)
    public com.sang.be_capnong.dto.response.campaign.DispatchBoardResponse getDispatchBoard(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = findCampaign(campaignId);
        Freshness f = freshness(c);
        List<PreOrder> orders = preOrderRepository.findByCampaign_CampaignIdAndStatusIn(campaignId,
                List.of(PreOrderStatus.PROCESSING, PreOrderStatus.READY, PreOrderStatus.SHIPPING, PreOrderStatus.FAILED)).stream()
                .filter(p -> !isPickup(p)).toList();
        java.util.Map<String, List<PreOrderResponse>> byZone = new java.util.LinkedHashMap<>();
        java.util.Map<Integer, java.util.Map<Integer, String>> stageCache = new java.util.HashMap<>();
        long waiting = 0, dispatched = 0, urgent = 0, high = 0, normal = 0;
        for (PreOrder p : orders) {
            PreOrderResponse r = withPriority(toPreOrderResponse(p, stageCache), p, f);
            byZone.computeIfAbsent(zoneOf(p), k -> new ArrayList<>()).add(r);
            if (p.getStatus() == PreOrderStatus.READY || p.getStatus() == PreOrderStatus.SHIPPING) dispatched++; else waiting++;
            switch (r.getPriorityLevel()) {
                case "URGENT" -> urgent++;
                case "HIGH" -> high++;
                default -> normal++;
            }
        }
        List<com.sang.be_capnong.dto.response.campaign.DispatchBoardResponse.Zone> zones = new ArrayList<>();
        byZone.forEach((zone, list) -> {
            List<PreOrderResponse> sorted = list.stream().sorted(PRIORITY_ORDER).toList();
            zones.add(com.sang.be_capnong.dto.response.campaign.DispatchBoardResponse.Zone.builder()
                    .zone(zone)
                    .orderCount(sorted.size())
                    .totalKg(sorted.stream().map(o -> nz(o.getTotalKg())).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .codTotal(sorted.stream().map(o -> nz(o.getRemainingAmount())).reduce(BigDecimal.ZERO, BigDecimal::add))
                    .topPriority(sorted.get(0).getPriorityLevel())
                    .orders(sorted)
                    .build());
        });
        zones.sort(java.util.Comparator
                .comparing((com.sang.be_capnong.dto.response.campaign.DispatchBoardResponse.Zone z) -> PRIORITY_RANK.getOrDefault(z.getTopPriority(), 3))
                .thenComparing(z -> -z.getOrderCount()));

        List<com.sang.be_capnong.dto.response.campaign.DispatchBoardResponse.ShipperOption> shippers = new ArrayList<>();
        for (User s : userRepository.findByRole_NameIn(List.of("SHIPPER"))) {
            if (s.getStatus() != null && s.getStatus() != com.sang.be_capnong.enums.UserStatus.ACTIVE) continue;
            com.sang.be_capnong.entity.ShipperLocation loc = shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(s).orElse(null);
            boolean online = loc != null && Boolean.TRUE.equals(loc.getOnline()) && loc.getLastSeenAt() != null
                    && loc.getLastSeenAt().isAfter(LocalDateTime.now().minusMinutes(10));
            long active = preOrderRepository.findByShipper_IdOrderByUpdatedAtDesc(s.getId()).stream()
                    .filter(p -> p.getStatus() == PreOrderStatus.READY || p.getStatus() == PreOrderStatus.SHIPPING).count();
            boolean hasActiveTask = shipperTaskGuard != null && shipperTaskGuard.hasActiveNonHubTripTask(s.getId());
            List<String> busyTripDates = shipperTaskGuard != null
                    ? shipperTaskGuard.busyHubTripDatesExcludingCampaign(s.getId(), campaignId)
                    : List.of();
            shippers.add(com.sang.be_capnong.dto.response.campaign.DispatchBoardResponse.ShipperOption.builder()
                    .id(s.getId()).name(nvl(s.getFullName(), "Shipper #" + s.getId())).phone(s.getPhoneNumber())
                    .vehicleNumber(s.getVehicleNumber()).vehicleType(s.getVehicleType())
                    .vehicleCapacityKg(com.sang.be_capnong.enums.VehicleType.capacityKgOf(s.getVehicleType())).online(online).activePreOrders(active)
                    .hasActiveDeliveryTask(hasActiveTask)
                    .busyHubTripDates(busyTripDates)
                    .latitude(loc != null ? loc.getLatitude() : null).longitude(loc != null ? loc.getLongitude() : null)
                    .locationUpdatedAt(loc != null ? loc.getUpdatedAt() : null).build());
        }
        shippers.sort(java.util.Comparator.comparing((com.sang.be_capnong.dto.response.campaign.DispatchBoardResponse.ShipperOption o) -> !o.isOnline())
                .thenComparingLong(com.sang.be_capnong.dto.response.campaign.DispatchBoardResponse.ShipperOption::getActivePreOrders));

        return com.sang.be_capnong.dto.response.campaign.DispatchBoardResponse.builder()
                .campaignId(campaignId)
                .campaignStatus(c.getStatus().name())
                .shelfLifeTier(f.tier() != null ? f.tier().name() : null)
                .urgentCount(urgent).highCount(high).normalCount(normal)
                .waitingCount(waiting).dispatchedCount(dispatched)
                .zones(zones).shippers(shippers)
                .build();
    }

    @Override
    @Transactional
    public com.sang.be_capnong.dto.response.campaign.DispatchBoardResponse dispatchPreOrders(int campaignId,
            com.sang.be_capnong.dto.request.campaign.PreOrderDispatchRequest request) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = lockCampaign(campaignId);
        requireStatus(c, CampaignStatus.FULFILLING);
        if (request == null || request.getPreOrderIds() == null || request.getPreOrderIds().isEmpty()) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID);
        }
        User shipper = null;
        if (request.getShipperId() != null) {
            shipper = userRepository.findById(request.getShipperId())
                    .filter(u -> u.getRole() != null && "SHIPPER".equalsIgnoreCase(u.getRole().getName()))
                    .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));
            com.sang.be_capnong.service.ShipperTaskGuard.requireActiveShipper(shipper);
        }
        com.sang.be_capnong.entity.DeliveryHub chosenHub = request.getHubId() != null ? hubService.find(request.getHubId()) : null;
        List<Integer> sortedIds = request.getPreOrderIds().stream().filter(Objects::nonNull).distinct().sorted().toList();
        if (sortedIds.isEmpty()) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID);
        }
        if (shipper != null) {
            Integer guardPickupKey = Boolean.TRUE.equals(request.getDirect()) ? -campaignId
                    : (chosenHub != null ? chosenHub.getHubId() : null);
            List<PreOrder> eligiblePreCheck = preOrderRepository.findAllById(sortedIds).stream()
                    .filter(p -> p.getCampaign().getCampaignId() == campaignId && !isPickup(p))
                    .filter(p -> p.getStatus() == PreOrderStatus.PROCESSING
                            || (p.getStatus() == PreOrderStatus.READY && p.getPickedUpAt() == null))
                    .toList();
            if (!Boolean.TRUE.equals(request.getDirect()) && chosenHub == null) {
                List<Integer> resolvedKeys = eligiblePreCheck.stream()
                        .map(p -> {
                            DeliveryHub h = resolveHub(p, null);
                            return h != null ? h.getHubId() : -campaignId;
                        })
                        .distinct()
                        .toList();
                if (resolvedKeys.size() > 1) {
                    throw new AppException(ErrorCode.PRE_ORDER_BATCH_INVALID);
                }
                if (resolvedKeys.size() == 1) {
                    guardPickupKey = resolvedKeys.get(0);
                }
            }
            shipperTaskGuard.ensureCanAcceptPreOrder(shipper.getId(), guardPickupKey);
            // Gắn đơn cho shipper cũng phải vừa sức chở của xe
            int shipperId = shipper.getId();
            requireCapacity(shipper, eligiblePreCheck.stream()
                    .filter(p -> p.getShipper() == null || p.getShipper().getId() != shipperId)
                    .map(p -> nz(p.getTotalKg())).reduce(BigDecimal.ZERO, BigDecimal::add));
        }
        LocalDateTime now = LocalDateTime.now();
        int count = 0;
        java.util.Set<String> hubNames = new java.util.LinkedHashSet<>();
        java.util.Set<Integer> arrived = hubTripService.orderIdsArrived(campaignId);
        java.util.Set<User> detachedShippers = new java.util.LinkedHashSet<>();
        for (Integer id : sortedIds) {
            PreOrder p = lockPreOrder(id);
            if (p.getCampaign().getCampaignId() != campaignId || isPickup(p)) continue;
            boolean waiting = p.getStatus() == PreOrderStatus.PROCESSING;
            boolean reassign = p.getStatus() == PreOrderStatus.READY && p.getPickedUpAt() == null;
            if (!waiting && !reassign) continue;
            p.setDeliveryZone(zoneOf(p));
            Integer oldHubId = p.getHub() != null ? p.getHub().getHubId() : null;
            DeliveryHub targetHub = Boolean.TRUE.equals(request.getDirect()) ? null
                    : chosenHub != null ? chosenHub : resolveHub(p, null);
            Integer newHubId = targetHub != null ? targetHub.getHubId() : null;
            if (!Objects.equals(oldHubId, newHubId)) {
                HubTrip activeTrip = hubTripService.tripOfOrder(campaignId, p.getPreOrderId());
                if (activeTrip != null
                        && activeTrip.getStatus() != HubTripStatus.CANCELLED
                        && (activeTrip.getStatus() != HubTripStatus.OPEN || activeTrip.getDriver() != null)) {
                    Integer plannedHubId = hubTripService.plannedHubIdOfOrder(campaignId, p.getPreOrderId());
                    boolean departed = activeTrip.getStatus() == HubTripStatus.IN_TRANSIT
                            || activeTrip.getStatus() == HubTripStatus.DELIVERED;
                    boolean allowed = oldHubId == null
                            || !departed
                            || (newHubId != null && Objects.equals(plannedHubId, newHubId));
                    if (!allowed) {
                        throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
                    }
                }
                p.setHubReceivedAt(null);
                p.setHubReceivedBy(null);
            }
            p.setHub(targetHub);
            if (shipper != null) requireReceived(p);
            if (p.getHub() != null) hubNames.add(p.getHub().getName());
            p.setStatus(PreOrderStatus.READY);
            if (p.getReadyAt() == null || waiting) p.setReadyAt(now);
            // Đổi shipper hoặc trả đơn về hub: gỡ ký quỹ của người đang giữ
            User oldShipper = p.getShipper();
            if (oldShipper != null && (shipper == null || oldShipper.getId() != shipper.getId())) {
                escrowService.releaseShipperCod(p, "đơn được chuyển khỏi shipper");
                p.setCodReservedAmount(null);
                detachedShippers.add(oldShipper);
            }
            p.setShipper(shipper);
            p.setUpdatedAt(now);
            preOrderRepository.save(p);
            broadcastPreOrderStateAfterCommit(p.getPreOrderId());
            count++;
            // Xe chưa chở tới thì chưa báo "đã tới hub": người mua được báo khi tài xế giao tới nơi
            boolean atHub = shipper != null || arrived.contains(p.getPreOrderId()) || Boolean.TRUE.equals(request.getDirect());
            notify(p.getBuyer(), atHub ? "Đơn đặt trước đã tới hub" : "Đơn đặt trước sắp được chở ra hub",
                    "Đơn " + p.getCode()
                            + (atHub ? " đã tới " + hubLabel(p) + (shipper != null ? ", shipper " + nvl(shipper.getFullName(), "") + " sẽ giao tới bạn" : " và đang chờ shipper nhận")
                            : " đã đóng gói, xe sẽ chở tới " + hubLabel(p) + (c.getEndDate() != null ? " từ ngày " + c.getEndDate().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM")) : ""))
                            + ". Chuẩn bị " + plain(p.getRemainingAmount()) + "đ trả khi nhận hàng.");
        }
        if (shipper != null && count > 0) {
            notify(shipper, "Bạn được giao đơn chiến dịch",
                    count + " đơn của chiến dịch \"" + c.getTitle() + "\" đang chờ bạn tại "
                            + (hubNames.isEmpty() ? nvl(c.getCollectionSiteName(), "điểm tập kết") : "hub " + String.join(", ", hubNames))
                            + ". Mở mục Đơn chiến dịch để nhận hàng và giao.");
        }
        detachedShippers.forEach(old -> syncRemainingPreOrderPhase(old, null, null));
        return getDispatchBoard(campaignId);
    }

    @Override
    @Transactional
    public PreOrderResponse retryPreOrder(int preOrderId) {
        PreOrder p = lockPreOrder(preOrderId);
        adminScopeService.requireCanAccessCampaign(p.getCampaign().getCampaignId());
        requireStatus(p.getCampaign(), CampaignStatus.FULFILLING);
        if (p.getStatus() != PreOrderStatus.FAILED
                || (Boolean.TRUE.equals(p.getReturnToHubRequired()) && p.getReturnedToHubAt() == null)) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        int currentRetry = p.getRetryCount() == null ? 0 : p.getRetryCount();
        if (currentRetry >= 3) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        LocalDateTime now = LocalDateTime.now();
        p.setStatus(PreOrderStatus.PROCESSING);
        p.setShipper(null);
        p.setPickedUpAt(null);
        p.setFailReason(null);
        p.setPodImageUrl(null);
        p.setReturnToHubRequired(false);
        p.setReturnedToHubAt(null);
        p.setReturnedToHubBy(null);
        p.setHubReceivedAt(null);
        p.setHubReceivedBy(null);
        p.setRetryCount((p.getRetryCount() == null ? 0 : p.getRetryCount()) + 1);
        p.setUpdatedAt(now);
        PreOrder saved = preOrderRepository.save(p);
        notify(saved.getBuyer(), "Giao lại đơn đặt trước",
                "CapNong sẽ giao lại đơn " + saved.getCode() + " cho bạn. Vui lòng để ý điện thoại để shipper liên hệ.");
        return withPriority(toPreOrderResponse(saved), saved, freshness(saved.getCampaign()));
    }

    // ═════════════════════════════ SHIPPER ═════════════════════════════

    @Override
    @Transactional(readOnly = true)
    public List<PreOrderResponse> getReadyForPickup() {
        java.util.Map<Integer, Freshness> cache = new java.util.HashMap<>();
        java.util.Map<Integer, java.util.Set<Integer>> onTheWay = new java.util.HashMap<>();
        User me = currentUser();
        // Chỉ đơn giao tận nơi mà hub đã xác nhận nhận hàng từ xe tải
        return preOrderRepository.findByStatusAndShipperIsNullOrderByReadyAtAsc(PreOrderStatus.READY).stream()
                .filter(p -> !isPickup(p) && (p.getHub() == null || p.getHubReceivedAt() != null)
                        && !onTheWay.computeIfAbsent(p.getCampaign().getCampaignId(), hubTripService::orderIdsOnTheWay).contains(p.getPreOrderId()))
                .map(p -> {
                    // Đơn chưa ai nhận: cước dự kiến tính theo xe của tài xế đang xem
                    PreOrderResponse r = shipperView(p, cache);
                    r.setShipperEarnEstimate(shipperNetEstimate(p, me));
                    return r;
                })
                .sorted(PRIORITY_ORDER).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<PreOrderResponse> getMyShipperPreOrders() {
        java.util.Map<Integer, Freshness> cache = new java.util.HashMap<>();
        return preOrderRepository.findByShipper_IdOrderByUpdatedAtDesc(currentUser().getId()).stream()
                .map(p -> shipperView(p, cache))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public com.sang.be_capnong.dto.response.campaign.ShipperCapacityResponse getShipperCapacity() {
        User shipper = currentUser();
        com.sang.be_capnong.enums.VehicleType type = com.sang.be_capnong.enums.VehicleType.parse(shipper.getVehicleType());
        if (type == null) type = com.sang.be_capnong.enums.VehicleType.MOTORBIKE;
        return com.sang.be_capnong.dto.response.campaign.ShipperCapacityResponse.builder()
                .vehicleType(type.name())
                .vehicleLabel(type.getLabel())
                .capacityKg(type.getCapacityKg())
                .carryingKg(carryingKg(shipper))
                .availableBalance(escrowService.shipperAvailable(shipper))
                .build();
    }

    @Override
    @Transactional
    public PreOrderResponse acceptPreOrder(int preOrderId) {
        User shipper = currentUser();
        com.sang.be_capnong.service.ShipperTaskGuard.requireActiveShipper(shipper);
        userRepository.findByIdForUpdate(shipper.getId());
        PreOrder p = lockPreOrder(preOrderId);
        requireClaimable(p, shipper);
        Integer pickupKey = p.getHub() != null ? p.getHub().getHubId()
                : (p.getCampaign() != null ? -p.getCampaign().getCampaignId() : null);
        shipperTaskGuard.ensureCanAcceptPreOrder(shipper.getId(), pickupKey);
        requireCapacity(shipper, nz(p.getTotalKg()));
        claim(p, shipper);
        broadcastPreOrderStateAfterCommit(p.getPreOrderId());
        notifyClaimed(p, shipper);
        return toPreOrderResponse(p);
    }

    @Override
    @Transactional
    public PreOrderResponse pickupPreOrder(int preOrderId, com.sang.be_capnong.dto.request.campaign.PreOrderCrateRequest request) {
        User shipper = currentUser();
        com.sang.be_capnong.service.ShipperTaskGuard.requireActiveShipper(shipper);
        shipperTaskGuard.ensureCanPickupPreOrder(shipper.getId());
        PreOrder p = lockPreOrder(preOrderId);
        requireHeld(p, shipper);
        requireReceived(p);
        long checked = request == null || request.getCrates() == null ? 0 : request.getCrates().stream()
                .filter(n -> n != null && n >= 1 && n <= p.getCrateQuantity()).distinct().count();
        if (checked != p.getCrateQuantity()) {
            throw new AppException(ErrorCode.HUB_PICKUP_BOXES_MISSING);
        }
        Double reqLat = request != null ? request.getLatitude() : null;
        Double reqLng = request != null ? request.getLongitude() : null;
        if (p.getHub() != null) {
            validatePreOrderGeofence(p, shipper, reqLat, reqLng,
                    p.getHub().getLatitude(), p.getHub().getLongitude(),
                    nvl(p.getHub().getAddress(), p.getHub().getName()), null);
        } else if (p.getCampaign() != null) {
            validatePreOrderGeofence(p, shipper, reqLat, reqLng,
                    p.getCampaign().getCollectionSiteLatitude(), p.getCampaign().getCollectionSiteLongitude(),
                    nvl(p.getCampaign().getCollectionSiteAddress(), p.getCampaign().getCollectionSiteName()), null);
        }
        // Đơn admin gắn cho shipper chưa ký quỹ: ký quỹ lúc lấy hàng
        if (p.getCodReservedAmount() == null) p.setCodReservedAmount(escrowService.reserveShipperCod(p, shipper));
        LocalDateTime now = LocalDateTime.now();
        p.setStatus(PreOrderStatus.SHIPPING);
        p.setPickedUpAt(now);
        p.setUpdatedAt(now);
        preOrderRepository.save(p);
        syncPreOrderShipperLocation(shipper, reqLat, reqLng, "TO_BUYER", false);
        broadcastPreOrderStateAfterCommit(p.getPreOrderId());
        notifyShipping(p, shipper);
        return toPreOrderResponse(p);
    }

    @Override
    @Transactional
    public PreOrderResponse releasePreOrder(int preOrderId) {
        User shipper = currentUser();
        com.sang.be_capnong.service.ShipperTaskGuard.requireActiveShipper(shipper);
        PreOrder p = lockPreOrder(preOrderId);
        requireHeld(p, shipper);
        escrowService.releaseShipperCod(p, "shipper bỏ nhận đơn");
        p.setCodReservedAmount(null);
        p.setShipper(null);
        p.setUpdatedAt(LocalDateTime.now());
        preOrderRepository.save(p);
        syncRemainingPreOrderPhase(shipper, null, null);
        broadcastPreOrderStateAfterCommit(p.getPreOrderId());
        if (p.getBuyer() != null) {
            notify(p.getBuyer(), "Đang điều phối shipper khác giao đơn",
                    "Đơn " + p.getCode() + " đang được hệ thống điều phối shipper khác tại " + hubLabel(p) + " để giao tới bạn.");
        }
        return toPreOrderResponse(p);
    }

    @Override
    @Transactional
    public PreOrderResponse rejectPreOrderAtHub(int preOrderId, com.sang.be_capnong.dto.request.campaign.ShipperHubRejectRequest request) {
        User shipper = currentUser();
        com.sang.be_capnong.service.ShipperTaskGuard.requireActiveShipper(shipper);
        PreOrder p = lockPreOrder(preOrderId);
        requireHeld(p, shipper);
        if (request == null || isBlank(request.getReason())) {
            throw new AppException(ErrorCode.FAIL_REASON_REQUIRED);
        }
        if (!GeoUtils.isValidHttpUrl(request.getPhotoUrl())) {
            throw new AppException(ErrorCode.PRE_ORDER_POD_REQUIRED);
        }
        Double reqLat = request.getLatitude();
        Double reqLng = request.getLongitude();
        if (p.getHub() != null) {
            validatePreOrderGeofence(p, shipper, reqLat, reqLng,
                    p.getHub().getLatitude(), p.getHub().getLongitude(),
                    nvl(p.getHub().getAddress(), p.getHub().getName()), null);
        } else if (p.getCampaign() != null) {
            validatePreOrderGeofence(p, shipper, reqLat, reqLng,
                    p.getCampaign().getCollectionSiteLatitude(), p.getCampaign().getCollectionSiteLongitude(),
                    nvl(p.getCampaign().getCollectionSiteAddress(), p.getCampaign().getCollectionSiteName()), null);
        }
        LocalDateTime now = LocalDateTime.now();
        escrowService.releaseShipperCod(p, "shipper từ chối nhận tại hub do hàng không hợp lệ");
        p.setCodReservedAmount(null);
        p.setShipper(null);
        p.setHubIssueNote(truncate500("Shipper " + nvl(shipper.getFullName(), "#" + shipper.getId()) + " báo hàng không hợp lệ: " + request.getReason().trim()));
        p.setPodImageUrl(request.getPhotoUrl().trim());
        p.setHubReceivedAt(null);
        p.setUpdatedAt(now);
        preOrderRepository.save(p);
        syncRemainingPreOrderPhase(shipper, reqLat, reqLng);
        broadcastPreOrderStateAfterCommit(p.getPreOrderId());
        notifyAdmins("Shipper báo hàng không hợp lệ tại hub",
                "Shipper " + nvl(shipper.getFullName(), "giao hàng") + " từ chối nhận đơn " + p.getCode() + " tại hub " + hubLabel(p)
                        + " do hàng không hợp lệ: " + request.getReason().trim() + ". Vui lòng kiểm tra lại đơn tại hub.",
                p.getCampaign().getCampaignId());
        if (p.getHub() != null) {
            for (User hubAdmin : userRepository.findByRole_NameAndStatusAndManagedHub_HubId("ADMIN", UserStatus.ACTIVE, p.getHub().getHubId())) {
                notify(hubAdmin, "Shipper báo hàng không hợp lệ tại hub",
                        "Shipper " + nvl(shipper.getFullName(), "giao hàng") + " từ chối nhận đơn " + p.getCode()
                                + " tại " + hubLabel(p) + ": " + request.getReason().trim() + ".");
            }
        }
        return toPreOrderResponse(p);
    }

    @Override
    @Transactional
    public int receiveAtHub(int hubId, com.sang.be_capnong.dto.request.campaign.PreOrderBatchRequest request) {
        adminScopeService.requireCanAccessHub(hubId);
        com.sang.be_capnong.entity.DeliveryHub hub = hubService.find(hubId);
        if (request == null || request.getPreOrderIds() == null || request.getPreOrderIds().isEmpty()) {
            throw new AppException(ErrorCode.PRE_ORDER_BATCH_INVALID);
        }
        User admin = currentUser();
        LocalDateTime now = LocalDateTime.now();
        int count = 0;
        java.util.Set<Integer> touchedCampaignIds = new java.util.LinkedHashSet<>();
        java.util.List<Integer> confirmedOrderIds = new java.util.ArrayList<>();
        for (Integer id : request.getPreOrderIds().stream().filter(java.util.Objects::nonNull).distinct().sorted().toList()) {
            PreOrder p = lockPreOrder(id);
            requireAtHub(p, hubId);
            if (p.getHubReceivedAt() != null) continue;
            p.setHubReceivedAt(now);
            p.setHubReceivedBy(hubActorLabel(admin));
            p.setHubIssueCrates(null);
            p.setHubIssueNote(null);
            p.setPodImageUrl(null);
            p.setUpdatedAt(now);
            preOrderRepository.save(p);
            count++;
            touchedCampaignIds.add(p.getCampaign().getCampaignId());
            confirmedOrderIds.add(p.getPreOrderId());
            if (p.getShipper() != null) {
                notify(p.getShipper(), "Hub đã nhận hàng, mời bạn tới lấy",
                        "Đơn " + p.getCode() + " đã được " + hubLabel(p) + " xác nhận. Bạn tới lấy và kiểm đủ thùng.");
            }
            if (p.getBuyer() != null && p.getStatus() == PreOrderStatus.READY) {
                notify(p.getBuyer(), "Đơn đặt trước đã sẵn sàng tại hub",
                        "Đơn " + p.getCode() + " đã được kiểm nhận tại " + hubLabel(p)
                                + (p.getShipper() != null ? ", shipper " + nvl(p.getShipper().getFullName(), "") + " sẽ giao tới bạn." : ", đang chờ shipper nhận giao tới bạn."));
            }
        }
        if (count > 0) {
            for (Integer cid : touchedCampaignIds) {
                hubTripService.tryFinishTripOnHubReceived(cid, hubId, confirmedOrderIds);
            }
        }
        return count;
    }

    @Override
    @Transactional
    public PreOrderResponse reportHubIssue(int hubId, int preOrderId, com.sang.be_capnong.dto.request.hub.HubIssueRequest request) {
        adminScopeService.requireCanAccessHub(hubId);
        com.sang.be_capnong.entity.DeliveryHub hub = hubService.find(hubId);
        PreOrder p = lockPreOrder(preOrderId);
        requireAtHub(p, hubId);
        if (p.getHubReceivedAt() != null) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        if (request == null || request.getCrates() == null || request.getCrates() < 1 || request.getCrates() > p.getCrateQuantity()
                || isBlank(request.getNote()) || request.getNote().trim().length() > 500) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        }
        p.setHubIssueCrates(request.getCrates());
        p.setHubIssueNote(request.getNote().trim());
        // Có vấn đề thì coi như chưa nhận đủ: shipper không lấy được tới khi hub xác nhận lại
        p.setHubReceivedAt(null);
        p.setHubReceivedBy(null);
        p.setUpdatedAt(LocalDateTime.now());
        preOrderRepository.save(p);
        String message = "Hub " + hub.getName() + " báo đơn " + p.getCode() + " thiếu / hư " + request.getCrates() + " thùng" + noteSuffix(p.getHubIssueNote());
        User driver = hubTripService.driverOf(p.getCampaign().getCampaignId(), preOrderId);
        if (driver != null) notify(driver, "Hub báo thiếu / hư hàng", message);
        if (p.getShipper() != null) notify(p.getShipper(), "Đơn tại hub tạm chưa lấy được", message);
        notifyAdmins("Hub báo thiếu / hư cần đối chất", message, p.getCampaign().getCampaignId());
        return toPreOrderResponse(p);
    }

    @Override
    @Transactional
    public PreOrderResponse confirmHubIssue(int hubId, int preOrderId) {
        return confirmHubIssue(hubId, preOrderId, "WALLET");
    }

    @Override
    @Transactional
    public PreOrderResponse confirmHubIssue(int hubId, int preOrderId, String settlementMethod) {
        String method = isBlank(settlementMethod) ? "WALLET" : settlementMethod.trim().toUpperCase();
        if (!"WALLET".equals(method) && !"QR_TRANSFER".equals(method)) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        }
        boolean qrSettlement = "QR_TRANSFER".equals(method);
        adminScopeService.requireCanAccessHub(hubId);
        com.sang.be_capnong.entity.DeliveryHub hub = hubService.find(hubId);
        // Khoá theo đúng thứ tự Campaign -> PreOrder -> Deposit tránh deadlock
        PreOrder preview = preOrderRepository.findById(preOrderId)
                .orElseThrow(() -> new AppException(ErrorCode.PRE_ORDER_NOT_FOUND));
        Campaign c = lockCampaign(preview.getCampaign().getCampaignId());
        PreOrder p = lockPreOrder(preOrderId);
        requireAtHub(p, hubId);
        if (p.getHubReceivedAt() != null) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        if (p.getHubIssueCrates() == null || p.getHubIssueCrates() < 1) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        }
        User admin = currentUser();
        LocalDateTime now = LocalDateTime.now();
        int issueCrates = p.getHubIssueCrates();
        int oldQty = p.getCrateQuantity();
        int canServe = Math.max(0, oldQty - issueCrates);
        CampaignDeposit d = depositRepository.findByPreOrderIdForUpdate(p.getPreOrderId()).orElse(null);
        List<Integer> weights = com.sang.be_capnong.util.CrateSplitter.decodeWeights(p.getCrateWeights(), p.getCrateSize(), oldQty);
        List<Integer> keptWeights = weights.subList(0, Math.min(canServe, weights.size()));
        BigDecimal newKg = com.sang.be_capnong.util.CrateSplitter.sumKg(keptWeights);
        BigDecimal oldKg = p.getTotalKg() != null ? p.getTotalKg() : com.sang.be_capnong.util.CrateSplitter.sumKg(weights);
        BigDecimal removedKg = oldKg.subtract(newKg).max(BigDecimal.ZERO);

        if (canServe == 0) {
            // Hư hỏng / thiếu toàn bộ: huỷ đơn và hoàn toàn bộ cọc
            BigDecimal refund = d != null && d.getStatus() == CampaignDepositStatus.HELD_IN_ESCROW ? d.getAmount() : BigDecimal.ZERO;
            if (refund.signum() > 0) {
                escrowService.refundDeposit(d);
                d.setStatus(CampaignDepositStatus.REFUNDED);
                d.setRefundedAt(now);
                d.setUpdatedAt(now);
                depositRepository.save(d);
            }
            if (p.getOriginalCrateQuantity() == null) p.setOriginalCrateQuantity(oldQty);
            p.setStatus(PreOrderStatus.CANCELLED);
            p.setCancelReason("Hư hỏng / thiếu hàng khi vận chuyển tới hub" + noteSuffix(p.getHubIssueNote()));
            p.setCancelledAt(now);
            p.setShortfallRefundAmount(scale2(nz(p.getShortfallRefundAmount()).add(refund)));
            p.setHubIssueCrates(null);
            p.setPodImageUrl(null);
            p.setHubReceivedAt(now);
            p.setHubReceivedBy(hubActorLabel(admin));
            p.setUpdatedAt(now);
            preOrderRepository.save(p);

            c.setBookedVolumeKg(scale2(nz(c.getBookedVolumeKg()).subtract(removedKg).max(BigDecimal.ZERO)));
            c.setUpdatedAt(now);
            campaignRepository.save(c);

            notify(p.getBuyer(), "Đơn đặt trước bị huỷ do hàng hư hỏng khi vận chuyển",
                    "Đơn " + p.getCode() + " bị hư hỏng / thiếu toàn bộ khi vận chuyển tới hub " + hub.getName()
                            + noteSuffix(p.getHubIssueNote()) + ". " + plain(refund) + "đ tiền cọc đã được hoàn vào ví CapNong của bạn.");
            BigDecimal deducted = settleDriverDamage(c, p, removedKg, qrSettlement);
            User driver = hubTripService.driverOf(c.getCampaignId(), preOrderId);
            if (driver != null) {
                String settleText = qrSettlement
                        ? ". Số tiền bồi thường: " + plain(deducted) + "đ. Admin đã xác nhận thu trực tiếp qua chuyển khoản QR."
                        : ". Số tiền bồi thường: " + plain(deducted) + "đ. Hệ thống đã khấu trừ trực tiếp từ ví tài xế.";
                notify(driver, "Bồi thường thiếu/hư hàng tại hub",
                        "Đơn " + p.getCode() + " tại hub " + hub.getName() + " đã huỷ do thiếu/hư toàn bộ " + issueCrates + " thùng ("
                                + plain(removedKg) + " kg × " + plain(p.getUnitPrice()) + "đ/kg)" + noteSuffix(p.getHubIssueNote())
                                + (deducted.signum() > 0 ? settleText : "."));
            }
            User oldShipper = p.getShipper();
            if (oldShipper != null) {
                if (p.getCodReservedAmount() != null) {
                    escrowService.releaseShipperCod(p, "huỷ đơn do hư hỏng toàn bộ tại hub");
                    p.setCodReservedAmount(null);
                }
                notify(oldShipper, "Đơn tại hub đã bị huỷ",
                        "Đơn " + p.getCode() + " tại hub " + hub.getName() + " đã bị huỷ do hư hỏng hàng.");
                p.setShipper(null);
                preOrderRepository.save(p);
                syncRemainingPreOrderPhase(oldShipper, null, null);
            }
            broadcastPreOrderStateAfterCommit(p.getPreOrderId());
            hubTripService.tryFinishTripOnHubReceived(c.getCampaignId(), hubId, List.of(preOrderId));
            return toPreOrderResponse(p);
        }

        // Nhận một phần: giảm số thùng, tính lại tiền, hoàn phần cọc dư vào ví
        BigDecimal newTotal = p.getUnitPrice().multiply(newKg).setScale(0, RoundingMode.HALF_UP);
        BigDecimal newDeposit = depositOf(newTotal, nz(p.getShippingFee()), c.getDepositPercent());
        BigDecimal refund = p.getDepositAmount().subtract(newDeposit).max(BigDecimal.ZERO);
        if (d != null && d.getStatus() == CampaignDepositStatus.HELD_IN_ESCROW && refund.signum() > 0) {
            escrowService.refundDepositPart(d, refund);
            d.setAmount(newDeposit);
            d.setUpdatedAt(now);
            depositRepository.save(d);
        }
        if (p.getOriginalCrateQuantity() == null) p.setOriginalCrateQuantity(oldQty);
        p.setCrateQuantity(keptWeights.size());
        p.setCrateWeights(com.sang.be_capnong.util.CrateSplitter.encodeWeights(keptWeights));
        p.setCrateSize(com.sang.be_capnong.util.CrateSplitter.primarySize(keptWeights));
        p.setTotalKg(scale2(newKg));
        p.setTotalAmount(newTotal);
        p.setDepositAmount(newDeposit);
        BigDecimal newRemaining = newTotal.subtract(newDeposit).add(nz(p.getShippingFee())).subtract(nz(p.getShippingDiscountAmount())).max(BigDecimal.ZERO);
        if (p.getShipper() != null && p.getCodReservedAmount() != null) {
            escrowService.adjustShipperCodReserve(p, newRemaining);
        }
        p.setRemainingAmount(newRemaining);
        p.setShortfallRefundAmount(scale2(nz(p.getShortfallRefundAmount()).add(refund)));
        p.setHubIssueCrates(null);
        p.setPodImageUrl(null);
        p.setHubReceivedAt(now);
        p.setHubReceivedBy(hubActorLabel(admin));
        p.setUpdatedAt(now);
        preOrderRepository.save(p);

        c.setBookedVolumeKg(scale2(nz(c.getBookedVolumeKg()).subtract(removedKg).max(BigDecimal.ZERO)));
        c.setUpdatedAt(now);
        campaignRepository.save(c);

        notify(p.getBuyer(), "Đơn đặt trước được điều chỉnh số thùng do hư/thiếu khi giao",
                "Đơn " + p.getCode() + " được điều chỉnh còn " + canServe + "/" + oldQty + " thùng ("
                        + plain(newKg) + " kg) do hư/thiếu " + issueCrates + " thùng tại hub " + hub.getName()
                        + noteSuffix(p.getHubIssueNote()) + ". " + plain(refund) + "đ tiền cọc dư đã hoàn vào ví CapNong. Khi nhận hàng bạn trả "
                        + plain(p.getRemainingAmount()) + "đ.");
        BigDecimal deducted = settleDriverDamage(c, p, removedKg, qrSettlement);
        User driver = hubTripService.driverOf(c.getCampaignId(), preOrderId);
        if (driver != null) {
            String settleText = qrSettlement
                    ? ". Số tiền bồi thường: " + plain(deducted) + "đ. Admin đã xác nhận thu trực tiếp qua chuyển khoản QR."
                    : ". Số tiền bồi thường: " + plain(deducted) + "đ. Hệ thống đã khấu trừ trực tiếp từ ví tài xế.";
            notify(driver, "Bồi thường thiếu/hư hàng tại hub",
                    "Đơn " + p.getCode() + " tại hub " + hub.getName() + " chốt nhận " + canServe + "/" + oldQty + " thùng (thiếu/hư "
                            + issueCrates + " thùng = " + plain(removedKg) + " kg × " + plain(p.getUnitPrice()) + "đ/kg)"
                            + noteSuffix(p.getHubIssueNote())
                            + (deducted.signum() > 0 ? settleText : "."));
        }
        if (p.getShipper() != null) {
            notify(p.getShipper(), "Hub đã nhận hàng, mời bạn tới lấy",
                    "Đơn " + p.getCode() + " đã được hub " + hub.getName() + " xác nhận thực nhận " + canServe + " thùng. Bạn tới lấy và kiểm hàng.");
        }
        broadcastPreOrderStateAfterCommit(p.getPreOrderId());
        hubTripService.tryFinishTripOnHubReceived(c.getCampaignId(), hubId, List.of(preOrderId));
        return toPreOrderResponse(p);
    }

    /** Ghi nhận rõ ai là người xác nhận tại hub; gắn hậu tố "(Admin tổng)" khi Admin tổng trực hộ / đối chất */
    static String hubActorLabel(User admin) {
        String base = nvl(admin != null ? admin.getFullName() : null, "Quản trị viên");
        if (admin != null && admin.getManagedHub() == null) {
            return base + " (Admin tổng)";
        }
        return base;
    }

    /** Thu bồi thường hàng thiếu/hư: trừ ví tài xế (WALLET) hoặc ghi nhận thu trực tiếp qua QR (QR_TRANSFER) */
    private BigDecimal settleDriverDamage(Campaign c, PreOrder p, BigDecimal removedKg, boolean qrSettlement) {
        if (removedKg == null || removedKg.signum() <= 0) return BigDecimal.ZERO;
        BigDecimal damageAmount = nz(p.getUnitPrice()).multiply(removedKg).setScale(0, RoundingMode.HALF_UP);
        if (damageAmount.signum() <= 0) return BigDecimal.ZERO;
        com.sang.be_capnong.entity.HubTrip trip = hubTripService.tripOfOrder(c.getCampaignId(), p.getPreOrderId());
        if (trip == null || trip.getDriver() == null || trip.getPaidAt() != null) return BigDecimal.ZERO;
        if (qrSettlement) {
            escrowService.recordDriverQrDamageCompensation(trip, p, damageAmount);
            hubTripService.recordDamagePenalty(trip.getTripId(), p.getPreOrderId(), damageAmount);
            return damageAmount;
        }
        escrowService.deductDriverTripDamage(trip, p, damageAmount);
        hubTripService.recordDamagePenalty(trip.getTripId(), p.getPreOrderId(), damageAmount);
        return damageAmount;
    }

    @Override
    @Transactional
    public PreOrderResponse clearHubIssue(int hubId, int preOrderId) {
        adminScopeService.requireCanAccessHub(hubId);
        com.sang.be_capnong.entity.DeliveryHub hub = hubService.find(hubId);
        PreOrder p = lockPreOrder(preOrderId);
        requireAtHub(p, hubId);
        if (p.getHubReceivedAt() != null) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        p.setHubIssueCrates(null);
        p.setHubIssueNote(null);
        p.setPodImageUrl(null);
        p.setUpdatedAt(LocalDateTime.now());
        preOrderRepository.save(p);
        return toPreOrderResponse(p);
    }

    @Override
    @Transactional
    public PreOrderResponse handoverFailedReturn(int preOrderId, PreOrderDeliveryRequest request) {
        User shipper = currentUser();
        com.sang.be_capnong.service.ShipperTaskGuard.requireActiveShipper(shipper);
        PreOrder p = lockPreOrder(preOrderId);
        if (p.getShipper() == null || p.getShipper().getId() != shipper.getId()) {
            throw new AppException(ErrorCode.PRE_ORDER_NOT_OWNER);
        }
        if (p.getStatus() != PreOrderStatus.FAILED
                || !Boolean.TRUE.equals(p.getReturnToHubRequired())
                || p.getReturnedToHubAt() != null) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        Double reqLat = request != null ? request.getLatitude() : null;
        Double reqLng = request != null ? request.getLongitude() : null;
        if (p.getHub() != null) {
            com.sang.be_capnong.entity.DeliveryHub hub = p.getHub();
            validatePreOrderGeofence(p, shipper, reqLat, reqLng,
                    hub.getLatitude(), hub.getLongitude(), hub.getAddress(), null);
        } else if (p.getCampaign() != null) {
            Campaign c = p.getCampaign();
            validatePreOrderGeofence(p, shipper, reqLat, reqLng,
                    c.getCollectionSiteLatitude(), c.getCollectionSiteLongitude(), c.getCollectionSiteAddress(), null);
        }
        LocalDateTime now = LocalDateTime.now();
        p.setReturnHandedOverAt(now);
        p.setReturnRejectedNote(null);
        p.setUpdatedAt(now);
        preOrderRepository.save(p);
        syncRemainingPreOrderPhase(shipper, reqLat, reqLng);
        broadcastPreOrderStateAfterCommit(p.getPreOrderId());
        String locationLabel = p.getHub() != null
                ? "Hub " + p.getHub().getName()
                : nvl(p.getCampaign().getCollectionSiteName(), "điểm tập kết");
        if (p.getHub() != null) {
            Integer hId = p.getHub().getHubId();
            userRepository.findByRole_NameAndStatusAndManagedHub_HubId("ADMIN", com.sang.be_capnong.enums.UserStatus.ACTIVE, hId)
                    .forEach(a -> notify(a, "Shipper đã hoàn hàng về " + locationLabel,
                            "Shipper " + nvl(shipper.getFullName(), "") + " vừa bấm đã hoàn đơn " + p.getCode()
                                    + " tại " + locationLabel + ". Vui lòng kiểm tra hàng và bấm Xác nhận hoặc Từ chối."));
        }
        notifyAdmins("Shipper đã hoàn hàng về " + locationLabel,
                "Shipper " + nvl(shipper.getFullName(), "") + " đã bàn giao hàng hoàn đơn " + p.getCode()
                        + " tại " + locationLabel + " — chờ Admin Hub xác nhận.",
                p.getCampaign().getCampaignId());
        return toPreOrderResponse(p);
    }

    @Override
    @Transactional
    public PreOrderResponse confirmFailedReturnAtHub(int hubId, int preOrderId) {
        adminScopeService.requireCanAccessHub(hubId);
        com.sang.be_capnong.entity.DeliveryHub hub = hubService.find(hubId);
        // Khoá theo đúng thứ tự Campaign -> PreOrder -> Deposit tránh deadlock
        PreOrder preview = preOrderRepository.findById(preOrderId)
                .orElseThrow(() -> new AppException(ErrorCode.PRE_ORDER_NOT_FOUND));
        Campaign c = lockCampaign(preview.getCampaign().getCampaignId());
        PreOrder p = lockPreOrder(preOrderId);
        if (p.getStatus() != PreOrderStatus.FAILED
                || !Boolean.TRUE.equals(p.getReturnToHubRequired())
                || p.getReturnHandedOverAt() == null
                || p.getReturnedToHubAt() != null
                || p.getHub() == null || p.getHub().getHubId() != hubId) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        return settleConfirmedDamagedReturn(c, p, "Hub " + hub.getName());
    }

    @Override
    @Transactional
    public PreOrderResponse rejectFailedReturnAtHub(int hubId, int preOrderId, String note) {
        adminScopeService.requireCanAccessHub(hubId);
        com.sang.be_capnong.entity.DeliveryHub hub = hubService.find(hubId);
        PreOrder p = lockPreOrder(preOrderId);
        if (p.getStatus() != PreOrderStatus.FAILED
                || !Boolean.TRUE.equals(p.getReturnToHubRequired())
                || p.getReturnHandedOverAt() == null
                || p.getReturnedToHubAt() != null
                || p.getHub() == null || p.getHub().getHubId() != hubId) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        String reason = !isBlank(note) ? truncate500(note.trim()) : "Admin Hub từ chối xác nhận nhận lại hàng hoàn.";
        LocalDateTime now = LocalDateTime.now();
        p.setReturnHandedOverAt(null);
        p.setReturnRejectedNote(reason);
        p.setUpdatedAt(now);
        preOrderRepository.save(p);
        broadcastPreOrderStateAfterCommit(p.getPreOrderId());
        if (p.getShipper() != null) {
            notify(p.getShipper(), "Hub từ chối xác nhận hàng hoàn",
                    "Hub " + hub.getName() + " từ chối xác nhận nhận lại đơn " + p.getCode()
                            + ". Lý do: " + reason + " Vui lòng kiểm tra và bàn giao lại tại Hub.");
        }
        return toPreOrderResponse(p);
    }

    @Override
    @Transactional
    public PreOrderResponse confirmFailedReturnAtSite(int campaignId, int preOrderId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = lockCampaign(campaignId);
        PreOrder p = lockPreOrder(preOrderId);
        if (p.getCampaign() == null || p.getCampaign().getCampaignId() != campaignId
                || p.getHub() != null
                || p.getStatus() != PreOrderStatus.FAILED
                || !Boolean.TRUE.equals(p.getReturnToHubRequired())
                || p.getReturnHandedOverAt() == null
                || p.getReturnedToHubAt() != null) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        String siteLabel = nvl(c.getCollectionSiteName(), "điểm tập kết");
        return settleConfirmedDamagedReturn(c, p, siteLabel, currentUser());
    }

    @Override
    @Transactional
    public void autoConfirmStaleFailedReturn(int preOrderId) {
        PreOrder preview = preOrderRepository.findById(preOrderId).orElse(null);
        if (preview == null || preview.getCampaign() == null) return;
        Campaign c = lockCampaign(preview.getCampaign().getCampaignId());
        PreOrder p = lockPreOrder(preOrderId);
        if (p.getStatus() != PreOrderStatus.FAILED
                || !Boolean.TRUE.equals(p.getReturnToHubRequired())
                || p.getReturnHandedOverAt() == null
                || p.getReturnedToHubAt() != null) {
            return;
        }
        String locationLabel = p.getHub() != null
                ? "Hub " + p.getHub().getName()
                : nvl(c.getCollectionSiteName(), "điểm tập kết");
        settleConfirmedDamagedReturn(c, p, locationLabel, null);
    }

    private PreOrderResponse settleConfirmedDamagedReturn(Campaign c, PreOrder p, String locationLabel) {
        return settleConfirmedDamagedReturn(c, p, locationLabel, currentUser());
    }

    private PreOrderResponse settleConfirmedDamagedReturn(Campaign c, PreOrder p, String locationLabel, User admin) {
        LocalDateTime now = LocalDateTime.now();
        CampaignDeposit d = depositRepository.findByPreOrderIdForUpdate(p.getPreOrderId()).orElse(null);

        // 1. Nhả ký quỹ COD & trả 100% cước chiều hoàn hàng cho shipper sau khi đã trả hàng về hub / điểm tập kết
        User shipper = p.getShipper();
        if (shipper != null) {
            if (p.getCodReservedAmount() != null) {
                escrowService.releaseShipperCod(p, "đã hoàn hàng hỏng về " + locationLabel);
                p.setCodReservedAmount(null);
            }
            BigDecimal returnFee = shipperGrossFee(p, shipper).setScale(0, RoundingMode.HALF_UP);
            BigDecimal earned = escrowService.payShipper(p, returnFee, shipperFeeRate, "chiều hoàn hàng về " + locationLabel);
            p.setShipperIncomeAmount(nz(p.getShipperIncomeAmount()).add(earned));
            notify(shipper, "Đã xác nhận nhận lại hàng hoàn",
                    locationLabel + " đã nhận lại đơn " + p.getCode()
                            + ". Ký quỹ COD đã được giải phóng và cước chiều hoàn hàng (" + plain(earned) + "đ) đã cộng vào ví của bạn.");
        }

        // 2. Hoàn 100% tiền cọc cho Buyer và huỷ đơn do hàng hỏng/có vấn đề
        BigDecimal refund = d != null && d.getStatus() == CampaignDepositStatus.HELD_IN_ESCROW ? d.getAmount() : BigDecimal.ZERO;
        if (refund.signum() > 0) {
            escrowService.refundDeposit(d);
            d.setStatus(CampaignDepositStatus.REFUNDED);
            d.setRefundedAt(now);
            d.setUpdatedAt(now);
            depositRepository.save(d);
        }
        p.setStatus(PreOrderStatus.CANCELLED);
        p.setCancelReason(truncate500("Hoàn hàng về " + locationLabel + " do hàng hỏng / có vấn đề" + noteSuffix(p.getFailReason())));
        p.setCancelledAt(now);
        p.setReturnedToHubAt(now);
        p.setReturnedToHubBy(admin != null ? hubActorLabel(admin) : "Hệ thống (tự động sau 24h)");
        p.setShortfallRefundAmount(scale2(nz(p.getShortfallRefundAmount()).add(refund)));
        p.setUpdatedAt(now);
        preOrderRepository.save(p);

        c.setBookedVolumeKg(scale2(nz(c.getBookedVolumeKg()).subtract(nz(p.getTotalKg())).max(BigDecimal.ZERO)));
        c.setUpdatedAt(now);
        campaignRepository.save(c);

        notify(p.getBuyer(), "Đã hoàn cọc do hàng hỏng khi giao",
                "Đơn " + p.getCode() + " đã được shipper hoàn về " + locationLabel
                        + noteSuffix(p.getFailReason()) + ". " + plain(refund) + "đ tiền cọc đã được hoàn vào ví CapNong của bạn.");
        return toPreOrderResponse(p);
    }

    /** Đơn giao tận nơi xe tải đã đưa tới đúng hub này, shipper chưa lấy đi */
    private void requireAtHub(PreOrder p, int hubId) {
        if (p.getStatus() != PreOrderStatus.READY || isPickup(p) || p.getPickedUpAt() != null
                || p.getHub() == null || p.getHub().getHubId() != hubId) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        if (hubTripService.orderIdsOnTheWay(p.getCampaign().getCampaignId()).contains(p.getPreOrderId())) {
            throw new AppException(ErrorCode.HUB_ORDER_NOT_ARRIVED);
        }
    }

    private void requireReceived(PreOrder p) {
        if (p.getHub() != null && p.getHubReceivedAt() == null) {
            throw new AppException(ErrorCode.HUB_ORDER_NOT_RECEIVED);
        }
    }

    /** Đơn shipper đang giữ (đã nhận hoặc admin gắn) mà chưa lấy khỏi hub */
    private void requireHeld(PreOrder p, User shipper) {
        if (p.getShipper() == null || p.getShipper().getId() != shipper.getId()) {
            throw new AppException(ErrorCode.PRE_ORDER_NOT_OWNER);
        }
        if (p.getStatus() != PreOrderStatus.READY || p.getPickedUpAt() != null) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
    }

    @Override
    @Transactional
    public List<PreOrderResponse> acceptPreOrderBatch(com.sang.be_capnong.dto.request.campaign.PreOrderBatchRequest request) {
        if (request == null || request.getPreOrderIds() == null || request.getPreOrderIds().isEmpty()) {
            throw new AppException(ErrorCode.PRE_ORDER_BATCH_INVALID);
        }
        User shipper = currentUser();
        com.sang.be_capnong.service.ShipperTaskGuard.requireActiveShipper(shipper);
        userRepository.findByIdForUpdate(shipper.getId());
        // Khoá theo thứ tự User -> mã đơn tăng dần để đồng bộ lock hierarchy với dispatchPreOrders
        List<PreOrder> orders = request.getPreOrderIds().stream().filter(java.util.Objects::nonNull).distinct().sorted()
                .map(this::lockPreOrder).toList();
        if (orders.isEmpty() || orders.stream()
                .map(p -> p.getHub() != null ? p.getHub().getHubId() : -p.getCampaign().getCampaignId())
                .distinct().count() > 1) {
            throw new AppException(ErrorCode.PRE_ORDER_BATCH_INVALID);
        }
        orders.forEach(p -> requireClaimable(p, shipper));
        PreOrder firstOrder = orders.get(0);
        Integer batchPickupKey = firstOrder.getHub() != null ? firstOrder.getHub().getHubId()
                : (firstOrder.getCampaign() != null ? -firstOrder.getCampaign().getCampaignId() : null);
        shipperTaskGuard.ensureCanAcceptPreOrder(shipper.getId(), batchPickupKey);
        requireCapacity(shipper, orders.stream().map(p -> nz(p.getTotalKg())).reduce(BigDecimal.ZERO, BigDecimal::add));
        // Ký quỹ đủ cho cả chuyến rồi mới báo người mua: thiếu tiền ở đơn nào thì huỷ cả chuyến
        orders.forEach(p -> claim(p, shipper));
        orders.forEach(p -> broadcastPreOrderStateAfterCommit(p.getPreOrderId()));
        orders.forEach(p -> notifyClaimed(p, shipper));
        return orders.stream().map(this::toPreOrderResponse).toList();
    }

    @Override
    @Transactional
    public int notifyHubShippers(int campaignId, com.sang.be_capnong.dto.request.campaign.HubNotifyRequest request) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = findCampaign(campaignId);
        if (c.getStatus() != CampaignStatus.FULFILLING && c.getStatus() != CampaignStatus.COMPLETED) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
        if (request == null || request.getHubId() == null || request.getShipperIds() == null) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        }
        List<Integer> shipperIds = request.getShipperIds().stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (shipperIds.isEmpty()) return 0;

        com.sang.be_capnong.entity.DeliveryHub hub = hubService.find(request.getHubId());
        java.util.Set<Integer> onTheWay = hubTripService.orderIdsOnTheWay(campaignId);
        // Chỉ nhắc đơn hub đã xác nhận, đơn chưa xác nhận shipper chưa nhận được
        List<PreOrder> waiting = preOrderRepository.findByStatusAndShipperIsNullOrderByReadyAtAsc(PreOrderStatus.READY).stream()
                .filter(p -> p.getCampaign().getCampaignId() == campaignId && !isPickup(p) && p.getHub() != null
                        && p.getHub().getHubId() == hub.getHubId() && p.getHubReceivedAt() != null && !onTheWay.contains(p.getPreOrderId()))
                .toList();
        if (waiting.isEmpty()) return 0;
        BigDecimal kg = waiting.stream().map(p -> nz(p.getTotalKg())).reduce(BigDecimal.ZERO, BigDecimal::add);
        String hubDesc = hub.getName() + (hub.getAddress() != null && !hub.getAddress().isBlank() ? " (" + hub.getAddress() + ")" : "");
        String message = "Hub " + hubDesc + " còn " + waiting.size() + " đơn, " + plain(kg)
                + " kg của chiến dịch \"" + (c.getTitle() != null ? c.getTitle() : "") + "\" đang chờ shipper. Mở mục Đơn chiến dịch để tạo chuyến giao.";
        int sent = 0;
        for (User s : userRepository.findAllById(shipperIds)) {
            if (s.getRole() == null || !"SHIPPER".equalsIgnoreCase(s.getRole().getName())) continue;
            try {
                notificationService.sendNotificationToUser(s, "Đơn tại hub đang chờ bạn nhận", message, "SHIPPER_HUB_READY", campaignId);
                sent++;
            } catch (Exception e) {
                log.warn("[Campaign] Notify shipper #{} failed: {}", s.getId(), e.getMessage());
            }
        }
        return sent;
    }

    private PreOrderResponse shipperView(PreOrder p, java.util.Map<Integer, Freshness> cache) {
        return withPriority(toPreOrderResponse(p), p,
                cache.computeIfAbsent(p.getCampaign().getCampaignId(), k -> freshness(p.getCampaign())));
    }

    /** Đơn hub đã xác nhận và chưa có ai nhận */
    private void requireClaimable(PreOrder p, User shipper) {
        if (p.getStatus() != PreOrderStatus.READY || isPickup(p) || p.getShipper() != null) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        if (hubTripService.orderIdsOnTheWay(p.getCampaign().getCampaignId()).contains(p.getPreOrderId())) {
            throw new AppException(ErrorCode.HUB_ORDER_NOT_ARRIVED);
        }
        requireReceived(p);
    }

    private BigDecimal carryingKg(User shipper) {
        return preOrderRepository.findByShipper_IdOrderByUpdatedAtDesc(shipper.getId()).stream()
                // Tính cả đơn đã nhận chưa lấy khỏi hub và đơn hỏng đang phải hoàn về hub
                .filter(p -> p.getStatus() == PreOrderStatus.SHIPPING
                        || p.getStatus() == PreOrderStatus.READY
                        || (p.getStatus() == PreOrderStatus.FAILED
                        && Boolean.TRUE.equals(p.getReturnToHubRequired())
                        && p.getReturnHandedOverAt() == null
                        && p.getReturnedToHubAt() == null))
                .map(p -> nz(p.getTotalKg())).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Tổng kg đang chở cộng thêm không được vượt sức chở của xe (chưa khai báo loại xe = xe máy) */
    private void requireCapacity(User shipper, BigDecimal addKg) {
        BigDecimal capacity = BigDecimal.valueOf(com.sang.be_capnong.enums.VehicleType.capacityKgOf(shipper.getVehicleType()));
        if (carryingKg(shipper).add(addKg).compareTo(capacity) > 0) {
            throw new AppException(ErrorCode.SHIPPER_OVER_CAPACITY);
        }
    }

    private void claim(PreOrder p, User shipper) {
        LocalDateTime now = LocalDateTime.now();
        // Ký quỹ tiền thu hộ trong ví shipper (giống đơn COD thường)
        p.setCodReservedAmount(escrowService.reserveShipperCod(p, shipper));
        p.setShipper(shipper);
        p.setUpdatedAt(now);
        preOrderRepository.save(p);
    }

    private void notifyClaimed(PreOrder p, User shipper) {
        notify(p.getBuyer(), "Shipper đã nhận đơn đặt trước",
                "Shipper " + nvl(shipper.getFullName(), "") + " đã nhận đơn " + p.getCode() + ", sẽ lấy hàng tại " + hubLabel(p) + " rồi giao tới bạn.");
    }

    private void notifyShipping(PreOrder p, User shipper) {
        notify(p.getBuyer(), "Shipper đang giao đơn đặt trước",
                "Đơn " + p.getCode() + " đã được shipper " + nvl(shipper.getFullName(), "") + " nhận tại " + hubLabel(p) + " và đang giao tới bạn.");
    }

    @Override
    @Transactional
    public PreOrderResponse deliverPreOrder(int preOrderId, PreOrderDeliveryRequest request) {
        PreOrder p = lockAssignedPreOrder(preOrderId);
        // Bắt buộc ảnh giao hàng hợp lệ (http/https) làm bằng chứng khi có tranh chấp
        if (request == null || !GeoUtils.isValidHttpUrl(request.getPodImageUrl())) {
            throw new AppException(ErrorCode.PRE_ORDER_POD_REQUIRED);
        }
        User shipper = p.getShipper();
        validatePreOrderGeofence(p, shipper, request.getLatitude(), request.getLongitude(),
                p.getShippingLatitude(), p.getShippingLongitude(), p.getShippingAddress(),
                (lat, lng) -> { p.setShippingLatitude(lat); p.setShippingLongitude(lng); });
        LocalDateTime now = LocalDateTime.now();
        p.setStatus(PreOrderStatus.DELIVERED);
        p.setPodImageUrl(request.getPodImageUrl().trim());
        p.setDeliveredAt(now);
        p.setUpdatedAt(now);
        escrowService.recordRemainingCollected(p);
        // Shipper: gỡ ký quỹ, trừ ví đúng số tiền mặt đang cầm, nhận cước gốc sau phí dịch vụ
        escrowService.releaseShipperCod(p, "giao thành công");
        p.setCodReservedAmount(null);
        escrowService.shipperCashCollected(p);
        BigDecimal earned = escrowService.payShipper(p, shipperGrossFee(p, shipper), shipperFeeRate, "giao");
        p.setShipperIncomeAmount(nz(p.getShipperIncomeAmount()).add(earned));
        preOrderRepository.save(p);
        syncRemainingPreOrderPhase(shipper, request.getLatitude(), request.getLongitude());
        broadcastPreOrderStateAfterCommit(p.getPreOrderId());
        notify(p.getBuyer(), "Đã giao đơn đặt trước", "Đơn " + p.getCode() + " đã giao thành công. Cảm ơn bạn đã cùng giải cứu nông sản!");
        return toPreOrderResponse(p);
    }

    @Override
    @Transactional
    public PreOrderResponse failPreOrder(int preOrderId, PreOrderDeliveryRequest request) {
        PreOrder p = lockAssignedPreOrder(preOrderId);
        if (request == null || isBlank(request.getReason())) {
            throw new AppException(ErrorCode.FAIL_REASON_REQUIRED);
        }
        // Bắt buộc ảnh bằng chứng (http/https) cho mọi trường hợp giao thất bại (cả hàng hỏng lẫn lỗi khách)
        if (!GeoUtils.isValidHttpUrl(request.getPodImageUrl())) {
            throw new AppException(ErrorCode.PRE_ORDER_POD_REQUIRED);
        }
        User shipper = p.getShipper();
        Double reqLat = request.getLatitude();
        Double reqLng = request.getLongitude();
        validatePreOrderGeofence(p, shipper, reqLat, reqLng,
                p.getShippingLatitude(), p.getShippingLongitude(), p.getShippingAddress(),
                (lat, lng) -> { p.setShippingLatitude(lat); p.setShippingLongitude(lng); });
        String reason = truncate500(request.getReason().trim());
        String pod = request.getPodImageUrl().trim();
        boolean damagedReturn = request.getDamagedReturn() != null
                ? Boolean.TRUE.equals(request.getDamagedReturn())
                : isDamagedFailReason(reason);
        LocalDateTime now = LocalDateTime.now();
        p.setStatus(PreOrderStatus.FAILED);
        p.setFailReason(reason);
        p.setPodImageUrl(pod);
        // Mọi ca giao thất bại sau khi đã lấy hàng rời Hub đều phải hoàn hàng về Hub mới được nhả ký quỹ COD
        p.setReturnToHubRequired(true);
        p.setReturnHandedOverAt(null);
        p.setReturnRejectedNote(null);
        p.setReturnedToHubAt(null);
        p.setReturnedToHubBy(null);
        p.setUpdatedAt(now);

        if (damagedReturn) {
            // Hàng hỏng / có vấn đề: trả 100% cước chiều giao đi ngay, giữ ký quỹ COD cho tới khi shipper hoàn hàng về hub/điểm tập kết và Admin xác nhận (lúc đó trả thêm 100% cước chiều về)
            BigDecimal outboundFee = shipperGrossFee(p, shipper).setScale(0, RoundingMode.HALF_UP);
            BigDecimal outboundEarned = escrowService.payShipper(p, outboundFee, shipperFeeRate, "chiều giao đi (giao thất bại do hàng hỏng)");
            p.setShipperIncomeAmount(nz(p.getShipperIncomeAmount()).add(outboundEarned));
            preOrderRepository.save(p);
            syncRemainingPreOrderPhase(shipper, reqLat, reqLng);
            broadcastPreOrderStateAfterCommit(p.getPreOrderId());
            String returnLocation = p.getHub() != null
                    ? p.getHub().getName()
                    : nvl(p.getCampaign().getCollectionSiteName(), "điểm tập kết");
            notify(p.getBuyer(), "Giao thất bại do hàng hỏng — đang hoàn về " + (p.getHub() != null ? "hub" : "điểm tập kết"),
                    "Shipper không giao được đơn " + p.getCode() + noteSuffix(p.getFailReason())
                            + " Hàng đang được hoàn về " + returnLocation + " để kiểm nhận và hoàn 100% tiền cọc ("
                            + plain(p.getDepositAmount()) + "đ) vào ví CapNong của bạn.");
            if (p.getHub() != null) {
                Integer hId = p.getHub().getHubId();
                userRepository.findByRole_NameAndStatusAndManagedHub_HubId("ADMIN", com.sang.be_capnong.enums.UserStatus.ACTIVE, hId)
                        .forEach(a -> notify(a, "Đơn chiến dịch hoàn về hub do hàng hỏng",
                                "Shipper đang hoàn đơn " + p.getCode() + " về " + returnLocation + noteSuffix(p.getFailReason())
                                        + " Vui lòng kiểm tra và xác nhận khi nhận lại hàng."));
            }
            notifyAdmins("Đơn chiến dịch giao thất bại do hàng hỏng",
                    "Đơn " + p.getCode() + " đang được shipper hoàn về " + returnLocation + noteSuffix(p.getFailReason()),
                    p.getCampaign().getCampaignId());
            return toPreOrderResponse(p);
        }

        // Lỗi khách: giữ ký quỹ COD tới khi shipper hoàn hàng về Hub và Admin xác nhận; áp dụng tỷ lệ cước thất bại (failedTripRate = 50%)
        BigDecimal rate = (failedTripRate != null && failedTripRate.signum() > 0) ? failedTripRate : BigDecimal.ONE;
        BigDecimal tripFee = shipperGrossFee(p, shipper).multiply(rate).setScale(0, RoundingMode.HALF_UP);
        BigDecimal earned = escrowService.payShipper(p, tripFee, shipperFeeRate, "chiều giao đi (giao thất bại)");
        p.setShipperIncomeAmount(nz(p.getShipperIncomeAmount()).add(earned));
        preOrderRepository.save(p);
        syncRemainingPreOrderPhase(shipper, reqLat, reqLng);
        broadcastPreOrderStateAfterCommit(p.getPreOrderId());
        String returnLocation = p.getHub() != null
                ? p.getHub().getName()
                : nvl(p.getCampaign().getCollectionSiteName(), "điểm tập kết");
        if (p.getHub() != null) {
            Integer hId = p.getHub().getHubId();
            userRepository.findByRole_NameAndStatusAndManagedHub_HubId("ADMIN", com.sang.be_capnong.enums.UserStatus.ACTIVE, hId)
                    .forEach(a -> notify(a, "Đơn chiến dịch giao thất bại — đang hoàn về hub",
                            "Shipper đang hoàn đơn " + p.getCode() + " về " + returnLocation + noteSuffix(p.getFailReason())
                                    + " Vui lòng kiểm tra và xác nhận khi nhận lại hàng."));
        }
        notify(p.getBuyer(), "Giao đơn đặt trước thất bại",
                "Shipper không giao được đơn " + p.getCode() + noteSuffix(p.getFailReason())
                        + " Hàng đang được hoàn về " + returnLocation + "."
                        + " Hãy nhắn tin với CapNong trong hôm nay để hẹn giao lại; nếu không nhận hàng, tiền cọc "
                        + plain(p.getDepositAmount()) + "đ sẽ không được hoàn.");
        return toPreOrderResponse(p);
    }

    private void validatePreOrderGeofence(PreOrder p, User shipper, Double reqLat, Double reqLng,
                                          Double targetLat, Double targetLng, String targetAddress,
                                          java.util.function.BiConsumer<Double, Double> onGeocoded) {
        if (geofenceRadiusMeters <= 0) {
            return;
        }
        Double destLat = targetLat;
        Double destLng = targetLng;
        if ((destLat == null || destLng == null) && !isBlank(targetAddress) && googleMapService != null) {
            try {
                double[] coords = googleMapService.geocodeAddress(targetAddress);
                if (coords != null && coords.length == 2 && isValidCoordinate(coords[0], coords[1])) {
                    destLat = coords[0];
                    destLng = coords[1];
                    if (onGeocoded != null) {
                        onGeocoded.accept(destLat, destLng);
                    }
                }
            } catch (Exception e) {
                log.warn("[Geofence] Geocode failed for PreOrder {} address '{}': {}", p.getCode(), targetAddress, e.getMessage());
            }
        }
        if (destLat == null || destLng == null) {
            return;
        }
        Double shipperLat = reqLat;
        Double shipperLng = reqLng;
        if ((shipperLat != null || shipperLng != null) && !isValidCoordinate(shipperLat, shipperLng)) {
            throw new AppException(ErrorCode.DELIVERY_LOCATION_REQUIRED);
        }
        if (shipperLat == null && shipper != null) {
            LocalDateTime freshCutoff = LocalDateTime.now().minusMinutes(2);
            ShipperLocation loc = shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(shipper)
                    .filter(l -> l.getOrder() == null && l.getHubTrip() == null)
                    .filter(l -> !Boolean.TRUE.equals(l.getGpsOff()))
                    .filter(l -> l.getUpdatedAt() != null && !l.getUpdatedAt().isBefore(freshCutoff))
                    .orElse(null);
            if (loc != null && isValidCoordinate(loc.getLatitude(), loc.getLongitude())) {
                shipperLat = loc.getLatitude();
                shipperLng = loc.getLongitude();
            }
        }
        if (shipperLat == null || shipperLng == null) {
            throw new AppException(ErrorCode.DELIVERY_LOCATION_REQUIRED);
        }
        double distanceMeters = GeoUtils.haversineMeters(shipperLat, shipperLng, destLat, destLng);
        if (distanceMeters > geofenceRadiusMeters) {
            log.warn("[Geofence] PreOrder {} (#{}) blocked for shipper #{}: {}m away from '{}' (allowed {}m)",
                    p.getCode(), p.getPreOrderId(), shipper != null ? shipper.getId() : null,
                    Math.round(distanceMeters), targetAddress, Math.round(geofenceRadiusMeters));
            throw new AppException(ErrorCode.DELIVERY_GEOFENCE_EXCEEDED,
                    ErrorCode.DELIVERY_GEOFENCE_EXCEEDED.getMessage(),
                    Map.of(
                            "currentDistanceMeters", Math.round(distanceMeters),
                            "allowedRadiusMeters", Math.round(geofenceRadiusMeters),
                            "destinationAddress", targetAddress != null ? targetAddress : ""
                    ));
        }
    }

    private static boolean isValidCoordinate(Double lat, Double lng) {
        return lat != null && lng != null
                && Double.isFinite(lat) && Double.isFinite(lng)
                && lat >= -90.0 && lat <= 90.0
                && lng >= -180.0 && lng <= 180.0
                && !(Math.abs(lat) < 1e-6 && Math.abs(lng) < 1e-6);
    }

    private void syncRemainingPreOrderPhase(User shipper, Double reqLat, Double reqLng) {
        if (shipper == null) return;
        List<PreOrder> remaining = preOrderRepository.findByShipper_IdAndStatusIn(
                shipper.getId(), List.of(PreOrderStatus.READY, PreOrderStatus.SHIPPING));
        String nextPhase = null;
        if (remaining.stream().anyMatch(p -> p.getStatus() == PreOrderStatus.SHIPPING || p.getPickedUpAt() != null)) {
            nextPhase = "TO_BUYER";
        } else if (!remaining.isEmpty()) {
            nextPhase = "TO_SHOP";
        }
        syncPreOrderShipperLocation(shipper, reqLat, reqLng, nextPhase, nextPhase == null);
    }

    private void syncPreOrderShipperLocation(User shipper, Double lat, Double lng, String phase, boolean clearPhaseOnly) {
        if (shipper == null) return;
        ShipperLocation loc = shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(shipper).orElse(null);
        boolean validCoords = isValidCoordinate(lat, lng);
        if (loc == null && (!validCoords || clearPhaseOnly)) {
            return;
        }
        if (loc == null) {
            loc = ShipperLocation.builder().shipper(shipper).online(false).build();
        }
        loc.setOrder(null);
        loc.setHubTrip(null);
        loc.setDeliveryPhase(phase);
        if (loc.getOnline() == null) {
            loc.setOnline(false);
        }
        if (validCoords) {
            LocalDateTime now = LocalDateTime.now();
            loc.setLatitude(lat);
            loc.setLongitude(lng);
            loc.setGpsOff(false);
            loc.setUpdatedAt(now);
            loc.setLastSeenAt(now);
        }
        shipperLocationRepository.save(loc);
    }

    private void broadcastPreOrderStateAfterCommit(int preOrderId) {
        if (messagingTemplate == null || shipperService == null) return;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    try {
                        var snapshot = shipperService.buildPreOrderTrackingSnapshot(preOrderId);
                        if (snapshot != null) {
                            messagingTemplate.convertAndSend(
                                    "/topic/pre-order/" + preOrderId + "/location",
                                    snapshot
                            );
                        }
                    } catch (Exception e) {
                        log.warn("[WS] Failed to broadcast pre-order {} lifecycle update: {}", preOrderId, e.getMessage());
                    }
                }
            });
        }
    }

    private static final java.util.regex.Pattern DAMAGED_REASON_PATTERN = java.util.regex.Pattern.compile(
            "(?<![\\p{L}])(hỏng|hong|hư|dập|thối|nát|mốc|vấn đề|van de|lỗi hàng)(?![\\p{L}])",
            java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);

    static boolean isDamagedFailReason(String reason) {
        if (isBlank(reason)) return false;
        return DAMAGED_REASON_PATTERN.matcher(reason.trim()).find();
    }

    private static String truncate500(String s) {
        if (s == null) return null;
        return s.length() <= 500 ? s : s.substring(0, 500);
    }

    // ═════════════════════════════ NỀN ═════════════════════════════

    @Override
    @Transactional
    public boolean handlePaidOrderCode(String orderCode) {
        if (orderCode == null || !depositRepository.existsByPayosOrderCode(orderCode)) {
            return false;
        }
        settleDeposit(orderCode);
        return true;
    }

    /** Cọc đã trả: giữ tiền vào escrow, PreOrder DEPOSIT_PAID, cộng kg đã đặt. Idempotent nhờ khoá dòng + kiểm tra trạng thái. */
    private void settleDeposit(String orderCode) {
        CampaignDeposit found = depositRepository.findByPayosOrderCode(orderCode).orElse(null);
        if (found == null) return;
        int preOrderId = found.getPreOrder().getPreOrderId();
        // Thứ tự khoá giống evaluateCampaign / cancelCampaign (chiến dịch -> đơn -> cọc) để tránh deadlock
        Campaign c = lockCampaign(found.getPreOrder().getCampaign().getCampaignId());
        PreOrder p = lockPreOrder(preOrderId);
        CampaignDeposit d = depositRepository.findByPreOrderIdForUpdate(preOrderId).orElseThrow();
        if (d.getStatus() != CampaignDepositStatus.PENDING && d.getStatus() != CampaignDepositStatus.CANCELLED) {
            log.info("[Campaign] Deposit {} already {}, skip", orderCode, d.getStatus());
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        if (d.getWalletRefundedAt() != null) {
            d.setAmount(d.getAmount().subtract(nz(d.getWalletAmount())));
            d.setWalletAmount(BigDecimal.ZERO);
        }
        escrowService.holdDeposit(d);
        d.setHeldAt(now);
        d.setUpdatedAt(now);

        boolean stillValid = p.getStatus() == PreOrderStatus.PENDING && c.getStatus() == CampaignStatus.ACTIVE;
        if (!stillValid) {
            // Người mua trả sau khi đơn đã huỷ / chiến dịch đã đóng: hoàn ngay vào ví
            escrowService.refundDeposit(d);
            d.setStatus(CampaignDepositStatus.REFUNDED);
            d.setRefundedAt(now);
            depositRepository.save(d);
            notify(p.getBuyer(), "Hoàn tiền cọc", "Đơn " + p.getCode() + " không còn hiệu lực nên " + plain(d.getAmount())
                    + "đ tiền cọc đã được hoàn vào ví CapNong của bạn.");
            log.warn("[Campaign] Late deposit {} for pre-order {} refunded to wallet", orderCode, p.getCode());
            return;
        }

        d.setStatus(CampaignDepositStatus.HELD_IN_ESCROW);
        depositRepository.save(d);
        p.setStatus(PreOrderStatus.DEPOSIT_PAID);
        p.setDepositPaidAt(now);
        p.setUpdatedAt(now);
        preOrderRepository.save(p);
        c.setBookedVolumeKg(scale2(nz(c.getBookedVolumeKg()).add(p.getTotalKg())));
        c.setUpdatedAt(now);
        campaignRepository.save(c);
        notify(p.getBuyer(), "Đặt cọc thành công", "Đơn " + p.getCode() + " đã cọc " + plain(d.getAmount())
                + "đ. Chiến dịch \"" + c.getTitle() + "\" chốt lúc " + c.getCutoffAt() + "; nếu không đủ ngưỡng bạn sẽ được hoàn cọc.");
        String buyerName = p.getBuyer() != null && p.getBuyer().getFullName() != null
                ? p.getBuyer().getFullName()
                : p.getRecipientName();
        notifyAdmins(
                "Đơn đặt trước mới " + p.getCode(),
                buyerName + " vừa đặt " + plain(p.getTotalKg()) + " kg (cọc " + plain(d.getAmount())
                        + "đ) cho chiến dịch \"" + c.getTitle() + "\" (" + c.getCode() + ").",
                c.getCampaignId()
        );
    }

    @Override
    @Transactional
    public void evaluateCampaign(int campaignId) {
        Campaign c = lockCampaign(campaignId);
        if (c.getStatus() != CampaignStatus.ACTIVE || c.getCutoffAt().isAfter(LocalDateTime.now())) {
            return;
        }
        // Đơn chưa cọc tới lúc chốt thì huỷ luôn
        for (PreOrder p : preOrderRepository.findByCampaign_CampaignIdAndStatusIn(campaignId, List.of(PreOrderStatus.PENDING))) {
            cancelUnpaidPreOrder(p, "Hết hạn chốt chiến dịch khi chưa cọc");
        }
        LocalDateTime now = LocalDateTime.now();
        c.setEvaluatedAt(now);
        // Lưu lại ngưỡng đúng lúc chốt để về sau hiển thị đúng con số đã xét
        c.setMinThresholdKg(threshold(c, registrationRepository.sumApprovedSurplus(campaignId)));
        if (nz(c.getBookedVolumeKg()).compareTo(c.getMinThresholdKg()) < 0) {
            log.info("[Campaign] {} unmet threshold: booked {} < min {}", c.getCode(), c.getBookedVolumeKg(), c.getMinThresholdKg());
            cancelAndRefund(c, "Không đạt ngưỡng " + plain(c.getMinThresholdKg()) + " kg lúc chốt (đã đặt "
                    + plain(c.getBookedVolumeKg()) + " kg)");
            return;
        }
        allocateToFarms(c);
        c.setStatus(CampaignStatus.THRESHOLD_MET);
        c.setUpdatedAt(now);
        campaignRepository.save(c);
        for (PreOrder p : preOrderRepository.findByCampaign_CampaignIdAndStatusIn(campaignId, List.of(PreOrderStatus.DEPOSIT_PAID))) {
            notify(p.getBuyer(), "Chiến dịch đủ ngưỡng", "Chiến dịch \"" + c.getTitle() + "\" đã đủ sản lượng. Đơn "
                    + p.getCode() + " sẽ được gom và giao tới bạn.");
        }
        notifyAdmins("Chiến dịch " + c.getCode() + " đã đủ ngưỡng",
                "Chiến dịch \"" + c.getTitle() + "\" đã đạt " + plain(c.getBookedVolumeKg()) + " / "
                        + plain(c.getMinThresholdKg()) + " kg ngưỡng tối thiểu.",
                campaignId);
        log.info("[Campaign] {} THRESHOLD_MET with {} kg", c.getCode(), c.getBookedVolumeKg());
    }

    @Override
    @Transactional
    public void expirePendingPreOrder(int preOrderId) {
        PreOrder p = lockPreOrder(preOrderId);
        if (p.getStatus() != PreOrderStatus.PENDING) return;
        if (p.getCreatedAt().isAfter(LocalDateTime.now().minusMinutes(Math.max(preOrderExpireMinutes, 1)))) return;
        cancelUnpaidPreOrder(p, "Quá hạn thanh toán cọc");
    }

    // ═════════════════════════════ HELPERS ═════════════════════════════

    /**
     * Chia số kg đã đặt cho các nhà vườn được duyệt theo tỷ lệ % kg dư đã khai (Pro-rata),
     * làm tròn theo bội số 5 kg (cỡ thùng nhỏ nhất) bằng phương pháp phần dư lớn nhất (Largest Remainder),
     * đảm bảo không vượt kg dư và tổng phân bổ khớp chính xác số kg đã đặt.
     */
    private void allocateToFarms(Campaign c) {
        List<CampaignFarmRegistration> regs = registrationRepository
                .findByCampaign_CampaignIdAndStatusOrderByCreatedAtAsc(c.getCampaignId(), FarmRegistrationStatus.APPROVED);
        BigDecimal totalSurplus = regs.stream().map(CampaignFarmRegistration::getSurplusVolumeKg)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalSurplus.signum() <= 0 || regs.isEmpty()) return;
        BigDecimal toAllocate = nz(c.getBookedVolumeKg()).min(totalSurplus);
        if (toAllocate.signum() <= 0) return;

        int n = regs.size();
        BigDecimal five = BigDecimal.valueOf(5);
        BigDecimal step = toAllocate.remainder(five).signum() == 0 ? five : BigDecimal.ONE;

        BigDecimal[] exact = new BigDecimal[n];
        BigDecimal[] shares = new BigDecimal[n];
        BigDecimal allocated = BigDecimal.ZERO;

        for (int i = 0; i < n; i++) {
            BigDecimal surplus = nz(regs.get(i).getSurplusVolumeKg());
            exact[i] = toAllocate.multiply(surplus).divide(totalSurplus, 6, RoundingMode.HALF_UP);
            BigDecimal units = exact[i].divide(step, 0, RoundingMode.DOWN);
            BigDecimal base = units.multiply(step).min(surplus).max(BigDecimal.ZERO);
            shares[i] = base;
            allocated = allocated.add(base);
        }

        BigDecimal remaining = toAllocate.subtract(allocated);
        if (remaining.signum() > 0) {
            List<Integer> order = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) order.add(i);
            order.sort((a, b) -> {
                BigDecimal remA = exact[a].subtract(shares[a]);
                BigDecimal remB = exact[b].subtract(shares[b]);
                int cmp = remB.compareTo(remA);
                return cmp != 0 ? cmp : Integer.compare(a, b);
            });
            boolean progressed = true;
            while (remaining.signum() > 0 && progressed) {
                progressed = false;
                for (int idx : order) {
                    if (remaining.signum() <= 0) break;
                    BigDecimal cap = nz(regs.get(idx).getSurplusVolumeKg()).subtract(shares[idx]);
                    if (cap.signum() <= 0) continue;
                    BigDecimal add = remaining.min(step).min(cap);
                    shares[idx] = shares[idx].add(add);
                    remaining = remaining.subtract(add);
                    progressed = true;
                }
            }
        }

        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < n; i++) {
            CampaignFarmRegistration r = regs.get(i);
            BigDecimal share = scale2(shares[i]);
            BigDecimal pct = nz(r.getSurplusVolumeKg())
                    .multiply(BigDecimal.valueOf(100))
                    .divide(totalSurplus, 1, RoundingMode.HALF_UP)
                    .stripTrailingZeros();
            r.setAllocatedVolumeKg(share);
            r.setUpdatedAt(now);
            registrationRepository.save(r);
            notify(r.getShop(), "Chiến dịch đủ ngưỡng - sản lượng của bạn",
                    "Chiến dịch \"" + c.getTitle() + "\" đã đủ ngưỡng (" + plain(toAllocate) + " kg). "
                            + "Với tỷ lệ đóng góp " + pct.toPlainString() + "% (" + plain(r.getSurplusVolumeKg()) + "/" + plain(totalSurplus) + " kg), "
                            + "bạn được phân bổ " + plain(share) + " kg. CapNong sẽ báo lịch mang hàng tới điểm tập kết.");
        }
    }

    /** Huỷ chiến dịch: huỷ đơn, hoàn mọi khoản cọc đang giữ vào ví người mua, báo cho các bên */
    private void cancelAndRefund(Campaign c, String reason) {
        LocalDateTime now = LocalDateTime.now();
        for (PreOrder p : preOrderRepository.findByCampaign_CampaignIdOrderByCreatedAtAsc(c.getCampaignId())) {
            if (p.getStatus() == PreOrderStatus.PENDING) {
                cancelUnpaidPreOrder(p, reason);
                continue;
            }
            if (p.getStatus() == PreOrderStatus.CANCELLED) continue;
            CampaignDeposit d = depositRepository.findByPreOrderIdForUpdate(p.getPreOrderId()).orElse(null);
            BigDecimal refunded = BigDecimal.ZERO;
            if (d != null && d.getStatus() == CampaignDepositStatus.HELD_IN_ESCROW) {
                refunded = nz(d.getAmount());
                escrowService.refundDeposit(d);
                d.setStatus(CampaignDepositStatus.REFUNDED);
                d.setRefundedAt(now);
                d.setUpdatedAt(now);
                depositRepository.save(d);
            }
            p.setStatus(PreOrderStatus.CANCELLED);
            p.setCancelReason(reason);
            p.setCancelledAt(now);
            p.setUpdatedAt(now);
            preOrderRepository.save(p);
            // Báo đúng số tiền thực hoàn (cọc có thể đã giảm khi xử lý thiếu hàng); không có cọc đang giữ thì không nói đã hoàn
            if (refunded.signum() > 0) {
                notify(p.getBuyer(), "Chiến dịch bị huỷ - đã hoàn cọc", "Chiến dịch \"" + c.getTitle() + "\" bị huỷ (" + reason
                        + "). Tiền cọc " + plain(refunded) + "đ của đơn " + p.getCode() + " đã được hoàn vào ví CapNong.");
            } else {
                notify(p.getBuyer(), "Chiến dịch bị huỷ", "Chiến dịch \"" + c.getTitle() + "\" bị huỷ (" + reason
                        + "). Đơn " + p.getCode() + " đã được huỷ.");
                log.warn("[Campaign] Cancel {}: pre-order {} had no held deposit (status {})", c.getCode(), p.getCode(),
                        d == null ? "none" : d.getStatus());
            }
        }
        // Mọi lô đang chờ duyệt / đã duyệt chuyển sang "Đã huỷ theo chiến dịch" và báo cho shop
        for (CampaignFarmRegistration r : registrationRepository.findByCampaign_CampaignIdOrderByCreatedAtAsc(c.getCampaignId())) {
            if (r.getStatus() != FarmRegistrationStatus.APPROVED
                    && r.getStatus() != FarmRegistrationStatus.PENDING
                    && r.getStatus() != FarmRegistrationStatus.AWAITING_SIGNATURE) continue;
            boolean wasApproved = r.getStatus() == FarmRegistrationStatus.APPROVED;
            r.setStatus(FarmRegistrationStatus.CANCELLED);
            r.setReviewNote("Chiến dịch bị huỷ: " + reason);
            r.setUpdatedAt(now);
            registrationRepository.save(r);
            notify(r.getShop(), "Chiến dịch bị huỷ",
                    "Chiến dịch \"" + c.getTitle() + "\" đã bị huỷ (" + reason + "). Lô "
                            + (r.getProductName() != null ? r.getProductName() + " " : "") + plain(r.getSurplusVolumeKg()) + " kg bạn "
                            + (wasApproved ? "đã được duyệt" : "đã đăng ký") + " cũng được huỷ, bạn không cần mang hàng tới điểm gom.");
        }
        hubTripService.cancelTripsForCampaign(c.getCampaignId(), reason);
        c.setStatus(CampaignStatus.CANCELLED);
        c.setCancelReason(reason);
        c.setCancelledAt(now);
        c.setUpdatedAt(now);
        campaignRepository.save(c);
    }

    /** Tiền cọc = % cọc x (tiền hàng + phí giao), làm tròn tới đồng */
    private static BigDecimal depositOf(BigDecimal goods, BigDecimal shipFee, BigDecimal percent) {
        return nz(goods).add(nz(shipFee)).multiply(percent).setScale(0, RoundingMode.HALF_UP);
    }

    private void cancelUnpaidPreOrder(PreOrder p, String reason) {
        LocalDateTime now = LocalDateTime.now();
        CampaignDeposit d = depositRepository.findByPreOrderIdForUpdate(p.getPreOrderId()).orElse(null);
        if (d != null && d.getStatus() == CampaignDepositStatus.PENDING) {
            d.setStatus(CampaignDepositStatus.CANCELLED);
            d.setUpdatedAt(now);
            if (nz(d.getWalletAmount()).signum() > 0 && d.getWalletRefundedAt() == null) {
                escrowService.refundDepositWalletPart(p, d.getWalletAmount());
                d.setWalletRefundedAt(now);
            }
            depositRepository.save(d);
            try {
                payOS.paymentRequests().cancel(Long.parseLong(d.getPayosOrderCode()), truncate(reason, 100));
            } catch (Exception e) {
                // Link có thể đã hết hạn; nếu khách vẫn trả, settleDeposit sẽ hoàn vào ví
                log.warn("[Campaign] Cancel PayOS link {} failed: {}", d.getPayosOrderCode(), e.getMessage());
            }
        }
        p.setStatus(PreOrderStatus.CANCELLED);
        p.setCancelReason(reason);
        p.setCancelledAt(now);
        p.setUpdatedAt(now);
        preOrderRepository.save(p);
    }

    /**
     * Tên nông sản của chiến dịch. Chiến dịch tạo trước khi có ô này thì lấy theo đơn đề xuất của shop, rồi lô đã đăng ký,
     * cuối cùng tách từ tiêu đề ("Giải cứu Thanh Long – Điểm tập kết ..."). Không dùng danh mục vì quá chung chung.
     */
    private String campaignProduct(Campaign c) {
        if (!isBlank(c.getProductName())) return c.getProductName();
        String name = proposalRepository.findByCampaign_CampaignId(c.getCampaignId()).stream()
                .map(com.sang.be_capnong.entity.CampaignProposal::getProductName).filter(x -> !isBlank(x)).findFirst()
                .or(() -> registrationRepository.findByCampaign_CampaignIdOrderByCreatedAtAsc(c.getCampaignId()).stream()
                        .map(CampaignFarmRegistration::getProductName).filter(x -> !isBlank(x)).findFirst())
                .orElseGet(() -> productFromTitle(c.getTitle()));
        return name != null && name.length() > 200 ? name.substring(0, 200) : name;
    }

    private static String productFromTitle(String title) {
        if (title == null) return null;
        String name = title.replaceFirst("^\\s*\\[[^\\]]*]\\s*", "").replaceFirst("(?iu)^giải cứu\\s+", "")
                .split("\\s+[–—-]\\s+", 2)[0].trim();
        return name.isEmpty() ? title : name;
    }

    /** Ngưỡng tối thiểu để chiến dịch được giao = tỉ lệ này của tổng hàng cần giải cứu */
    private static final BigDecimal THRESHOLD_RATE = new BigDecimal("0.5");

    /** Tổng hàng cần giải cứu: mục tiêu admin đặt, nhà vườn góp nhiều hơn thì lấy hết phần góp */
    private static BigDecimal goodsTarget(Campaign c, BigDecimal approved) {
        return nz(c.getTargetVolumeKg()).max(nz(approved));
    }

    /** Chưa chốt đơn: ngưỡng = 50% tổng hàng (tăng theo lô được duyệt thêm). Đã chốt: giữ số đã dùng lúc chốt */
    private static BigDecimal threshold(Campaign c, BigDecimal approved) {
        if (c.getStatus() != CampaignStatus.DRAFT && c.getStatus() != CampaignStatus.ACTIVE) return c.getMinThresholdKg();
        return scale2(goodsTarget(c, approved).multiply(THRESHOLD_RATE));
    }

    /** Kg còn nhận đặt = tổng kg dư được duyệt - đã cọc - đang chờ cọc (kể cả phần vượt mục tiêu) */
    private BigDecimal remainingVolume(Campaign c) {
        BigDecimal cap = nz(registrationRepository.sumApprovedSurplus(c.getCampaignId()));
        BigDecimal used = nz(c.getBookedVolumeKg()).add(nz(preOrderRepository.sumPendingKg(c.getCampaignId())));
        return cap.subtract(used).max(BigDecimal.ZERO);
    }

    /**
     * Giống remainingVolume nhưng đọc bằng locking read. MySQL REPEATABLE READ: SELECT thường đọc snapshot tạo từ lần đọc
     * đầu của giao dịch, nên dù đã khoá dòng chiến dịch vẫn có thể không thấy đơn PENDING người khác vừa commit -> bán vượt.
     */
    private BigDecimal remainingVolumeForBooking(Campaign c) {
        BigDecimal cap = nz(registrationRepository.sumApprovedSurplusForUpdate(c.getCampaignId()));
        BigDecimal used = nz(c.getBookedVolumeKg()).add(nz(preOrderRepository.sumPendingKgForUpdate(c.getCampaignId())));
        return cap.subtract(used).max(BigDecimal.ZERO);
    }

    /** Kg đạt chuẩn của một nhà vườn được tính vào chiến dịch: tối đa bằng phần phân bổ (phần dư không mua) */
    private static BigDecimal countedKg(CampaignFarmRegistration r) {
        if (!Boolean.TRUE.equals(r.getQualityPassed())) return BigDecimal.ZERO;
        BigDecimal kg = r.getAcceptedWeightKg() != null ? r.getAcceptedWeightKg() : nz(r.getReceivedWeightKg());
        if (r.getAllocatedVolumeKg() != null) kg = kg.min(r.getAllocatedVolumeKg());
        return kg.max(BigDecimal.ZERO);
    }

    private BigDecimal acceptedVolume(int campaignId) {
        return registrationRepository.findByCampaign_CampaignIdAndStatusOrderByCreatedAtAsc(campaignId, FarmRegistrationStatus.APPROVED)
                .stream().map(CampaignServiceImpl::countedKg).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static boolean topUpOpen(Campaign c) {
        return c.getStatus() == CampaignStatus.FULFILLING && c.getTopUpCallAt() != null && c.getTopUpClosedAt() == null;
    }

    /** Kg còn cần bổ sung = đã bán - đạt chuẩn - phần đã chia cho lô chưa giao */
    private BigDecimal topUpRemaining(Campaign c) {
        BigDecimal sold = nz(preOrderRepository.sumKgByStatuses(c.getCampaignId(), PAID_STATUSES));
        BigDecimal waiting = registrationRepository
                .findByCampaign_CampaignIdAndStatusOrderByCreatedAtAsc(c.getCampaignId(), FarmRegistrationStatus.APPROVED).stream()
                .filter(r -> r.getIntakeAt() == null && r.getAllocatedVolumeKg() != null)
                .map(CampaignFarmRegistration::getAllocatedVolumeKg).reduce(BigDecimal.ZERO, BigDecimal::add);
        return scale2(sold.subtract(acceptedVolume(c.getCampaignId())).subtract(waiting).max(BigDecimal.ZERO));
    }

    @Override
    @Transactional
    public CampaignResponse openTopUpCall(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = lockCampaign(campaignId);
        requireStatus(c, CampaignStatus.FULFILLING);
        if (topUpOpen(c) || intakePending(campaignId) > 0) {
            throw new AppException(ErrorCode.CAMPAIGN_TOP_UP_NOT_ALLOWED);
        }
        BigDecimal need = topUpRemaining(c);
        if (need.signum() <= 0) {
            throw new AppException(ErrorCode.CAMPAIGN_TOP_UP_NOT_ALLOWED);
        }
        LocalDateTime now = LocalDateTime.now();
        c.setTopUpCallAt(now);
        c.setTopUpClosedAt(null);
        c.setTopUpKg(need);
        c.setUpdatedAt(now);
        campaignRepository.save(c);
        // Chỉ gửi thông báo tới các shop đã đăng ký tham gia chiến dịch (đã duyệt lô hàng)
        registrationRepository.findByCampaign_CampaignIdAndStatusOrderByCreatedAtAsc(campaignId, FarmRegistrationStatus.APPROVED).stream()
                .map(CampaignFarmRegistration::getShop).filter(Objects::nonNull)
                .collect(java.util.stream.Collectors.toMap(User::getId, u -> u, (a, b) -> a, java.util.LinkedHashMap::new))
                .values().forEach(u -> notify(u, "Cần bổ sung hàng gấp trong ngày",
                        "Chiến dịch \"" + c.getTitle() + "\" đang thiếu " + plain(need)
                                + " kg đạt chuẩn tại " + nvl(c.getCollectionSiteName(), "điểm tập kết")
                                + ". Nếu bạn gom được hàng giao gấp trong hôm nay, hãy vào Kênh Nhà Vườn báo số kg để admin duyệt ngay."));
        return toCampaignResponse(c);
    }

    @Override
    @Transactional
    public CampaignResponse closeTopUpCall(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = lockCampaign(campaignId);
        if (!topUpOpen(c)) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
        c.setTopUpClosedAt(LocalDateTime.now());
        c.setUpdatedAt(LocalDateTime.now());
        return toCampaignResponse(campaignRepository.save(c));
    }

    private com.sang.be_capnong.dto.response.campaign.SupplySummaryResponse supplySummary(Campaign c) {
        List<CampaignFarmRegistration> lots = registrationRepository
                .findByCampaign_CampaignIdAndStatusOrderByCreatedAtAsc(c.getCampaignId(), FarmRegistrationStatus.APPROVED);
        if (lots.stream().noneMatch(r -> r.getIntakeAt() != null)) return null;
        List<PreOrderStatus> statuses = new ArrayList<>(PAID_STATUSES);
        statuses.add(PreOrderStatus.CANCELLED);
        return com.sang.be_capnong.service.campaign.SupplySummaryCalculator.summarize(lots,
                preOrderRepository.findByCampaign_CampaignIdAndStatusIn(c.getCampaignId(), statuses), c.getTopUpCallAt(), CampaignServiceImpl::countedKg);
    }

    private long intakePending(int campaignId) {
        return registrationRepository.findByCampaign_CampaignIdAndStatusOrderByCreatedAtAsc(campaignId, FarmRegistrationStatus.APPROVED)
                .stream().filter(r -> r.getAllocatedVolumeKg() != null && r.getAllocatedVolumeKg().signum() > 0 && r.getIntakeAt() == null)
                .count();
    }

    /** Ngày giờ đăng bài kêu gọi nhà vườn không được ở quá khứ (cho lệch 1 phút do thao tác) */
    private static void requirePublishNotPast(LocalDateTime publishAt) {
        if (publishAt != null && publishAt.isBefore(LocalDateTime.now().minusMinutes(1))) {
            throw new AppException(ErrorCode.CAMPAIGN_PUBLISH_IN_PAST);
        }
    }

    private void validateUpsert(CampaignUpsertRequest r) {
        if (r != null && (isBlank(r.getProductName()) || r.getProductName().trim().length() > 200)) {
            throw new AppException(ErrorCode.CAMPAIGN_PRODUCT_NAME_REQUIRED);
        }
        if (r == null || isBlank(r.getTitle()) || r.getTargetVolumeKg() == null || r.getTargetVolumeKg().signum() <= 0
                || r.getRescuePricePerKg() == null || r.getRescuePricePerKg().signum() <= 0
                || r.getDepositPercent() == null || r.getDepositPercent().signum() <= 0
                || r.getDepositPercent().compareTo(BigDecimal.ONE) > 0
                || r.getCutoffAt() == null || !r.getCutoffAt().isAfter(LocalDateTime.now())
                // Thứ tự: chốt đơn đặt trước < bắt đầu (ngày sau đó) <= kết thúc
                || (r.getStartDate() != null && !r.getStartDate().isAfter(r.getCutoffAt().toLocalDate()))
                || (r.getPublishAt() != null && !r.getPublishAt().isBefore(r.getCutoffAt()))
                // Đăng bài < chốt góp hàng nhà vườn < chốt đơn đặt trước
                || (r.getFarmCutoffAt() != null && !r.getFarmCutoffAt().isBefore(r.getCutoffAt()))
                || (r.getFarmCutoffAt() != null && r.getPublishAt() != null && !r.getFarmCutoffAt().isAfter(r.getPublishAt()))
                || (r.getEndDate() != null && !r.getEndDate().isAfter(r.getCutoffAt().toLocalDate()))
                || (r.getEndDate() != null && r.getStartDate() != null && r.getEndDate().isBefore(r.getStartDate()))
                || (r.getFinishDate() != null && !r.getFinishDate().isAfter(r.getCutoffAt().toLocalDate()))
                || (r.getDeliveryDate() != null && r.getDeliveryDate().isBefore(r.getCutoffAt().toLocalDate()))) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        }
        // Kết thúc chiến dịch (giao xong) không trước kết thúc mở điểm tập kết
        if (r.getFinishDate() != null && r.getEndDate() != null && r.getFinishDate().isBefore(r.getEndDate())) {
            throw new AppException(ErrorCode.CAMPAIGN_FINISH_BEFORE_END);
        }
    }

    private void applyUpsert(Campaign c, CampaignUpsertRequest r) {
        c.setTitle(r.getTitle().trim());
        c.setDescription(r.getDescription());
        c.setCategory(r.getCategoryId() == null ? null : categoryRepository.findById(r.getCategoryId())
                .orElseThrow(() -> new AppException(ErrorCode.CAMPAIGN_INVALID_DATA)));
        c.setSeason(r.getSeason());
        c.setCoverImageUrl(r.getCoverImageUrl());
        c.setProductName(r.getProductName().trim());
        c.setTargetVolumeKg(scale2(r.getTargetVolumeKg()));
        c.setMinThresholdKg(scale2(r.getTargetVolumeKg().multiply(THRESHOLD_RATE)));
        c.setRescuePricePerKg(r.getRescuePricePerKg().setScale(2, RoundingMode.HALF_UP));
        c.setDepositPercent(r.getDepositPercent().setScale(4, RoundingMode.HALF_UP));
        c.setCutoffAt(r.getCutoffAt());
        c.setStartDate(r.getStartDate());
        c.setEndDate(r.getEndDate());
        c.setFinishDate(r.getFinishDate());
        c.setPublishAt(r.getPublishAt());
        // Đổi hạn chốt góp hàng thì kiểm tra lại đủ ngưỡng vào mốc mới
        if (!java.util.Objects.equals(c.getFarmCutoffAt(), r.getFarmCutoffAt())) c.setFarmCutoffCheckedAt(null);
        c.setFarmCutoffAt(r.getFarmCutoffAt());
        c.setAutoPublishFailedAt(null);
        c.setDeliveryDate(r.getDeliveryDate());
        c.setCollectionSiteName(r.getCollectionSiteName());
        c.setCollectionSiteAddress(r.getCollectionSiteAddress());
        c.setCollectionSiteLatitude(r.getCollectionSiteLatitude());
        c.setCollectionSiteLongitude(r.getCollectionSiteLongitude());
        c.setPickupEnabled(r.getPickupEnabled());
    }

    private Campaign findCampaign(int id) {
        return campaignRepository.findById(id).orElseThrow(() -> new AppException(ErrorCode.CAMPAIGN_NOT_FOUND));
    }

    private Campaign lockCampaign(int id) {
        return campaignRepository.findByIdForUpdate(id).orElseThrow(() -> new AppException(ErrorCode.CAMPAIGN_NOT_FOUND));
    }

    private PreOrder lockPreOrder(int id) {
        return preOrderRepository.findByIdForUpdate(id).orElseThrow(() -> new AppException(ErrorCode.PRE_ORDER_NOT_FOUND));
    }

    private PreOrder lockAssignedPreOrder(int id) {
        User shipper = currentUser();
        com.sang.be_capnong.service.ShipperTaskGuard.requireActiveShipper(shipper);
        PreOrder p = lockPreOrder(id);
        if (p.getShipper() == null || p.getShipper().getId() != shipper.getId()) {
            throw new AppException(ErrorCode.PRE_ORDER_NOT_OWNER);
        }
        // SHIPPING: shipper đã lấy hàng khỏi hub. READY + pickedUpAt: đơn cũ nhận trước khi có trạng thái SHIPPING
        boolean shipping = p.getStatus() == PreOrderStatus.SHIPPING
                || (p.getStatus() == PreOrderStatus.READY && p.getPickedUpAt() != null);
        if (!shipping) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        return p;
    }

    private CampaignFarmRegistration findRegistration(int id) {
        return registrationRepository.findById(id).orElseThrow(() -> new AppException(ErrorCode.CAMPAIGN_REGISTRATION_NOT_FOUND));
    }

    private static void requireStatus(Campaign c, CampaignStatus expected) {
        if (c.getStatus() != expected) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
    }

    private static CampaignStatus parseStatus(String s) {
        try {
            return CampaignStatus.valueOf(s.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
    }

    private String nextCode(String prefix) {
        for (int i = 0; i < 5; i++) {
            // 4 chữ số ngẫu nhiên + kiểm tra trùng cho cả mã chiến dịch và mã đơn (trước đây mã PO không kiểm tra -> trùng UNIQUE khi 2 đơn cùng giây)
            String code = prefix + LocalDateTime.now().format(CODE_TIME) + ThreadLocalRandom.current().nextInt(1000, 10000);
            boolean taken = "CD".equals(prefix) ? campaignRepository.existsByCode(code) : preOrderRepository.existsByCode(code);
            if (!taken) return code;
        }
        return prefix + System.nanoTime();
    }

    /** Cùng cách sinh mã với PaymentServiceImpl, kiểm tra trùng ở cả payments và campaign_deposits */
    private long nextPayosOrderCode() {
        for (int i = 0; i < 5; i++) {
            long code = System.currentTimeMillis() * 1000L + ThreadLocalRandom.current().nextInt(1000);
            String c = String.valueOf(code);
            if (!depositRepository.existsByPayosOrderCode(c) && paymentRepository.findByPayosOrderCode(c).isEmpty()) {
                return code;
            }
        }
        throw new AppException(ErrorCode.PAYMENT_FAILED);
    }

    private User currentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null || !auth.getName().matches("\\d+")) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }
        return userRepository.findById(Integer.parseInt(auth.getName()))
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));
    }

    private static boolean isRole(User u, String role) {
        return u.getRole() != null && role.equalsIgnoreCase(u.getRole().getName());
    }

    private static boolean isAdmin(User u) {
        return isRole(u, "ADMIN") || isRole(u, "STAFF");
    }

    /** Thông báo không được làm hỏng nghiệp vụ chính */
    /** Shop trong các đơn đề xuất đã gộp vào chiến dịch: nhắc đăng ký đúng số kg đã khai. Không có ưu đãi riêng */
    private void notifyProposalMembers(Campaign c) {
        try {
            var proposals = proposalRepository.findByCampaign_CampaignId(c.getCampaignId());
            if (proposals.isEmpty()) return;
            var members = proposalMemberRepository.findByProposal_ProposalIdInAndStatusIn(
                    proposals.stream().map(com.sang.be_capnong.entity.CampaignProposal::getProposalId).toList(),
                    List.of(com.sang.be_capnong.enums.ProposalMemberStatus.ACCEPTED));
            for (var m : members) {
                notify(m.getShop(), "Chiến dịch bạn đề xuất đã mở đăng ký",
                        "Chiến dịch \"" + c.getTitle() + "\" đã đăng lời kêu gọi. Bạn đã khai khoảng " + plain(m.getEstimatedKg())
                                + " kg, hãy vào đăng ký trước " + c.getCutoffAt().toLocalDate() + ".");
            }
        } catch (Exception e) {
            log.warn("[Campaign] Notify proposal members of {} failed: {}", c.getCode(), e.getMessage());
        }
    }

    private void notify(User user, String title, String message) {
        if (user == null) return;
        sendNotificationAfterCommit(user, title, message, null, null);
    }

    private void notifyAdmins(String title, String message, Integer campaignId) {
        try {
            java.util.LinkedHashMap<Integer, User> recipients = new java.util.LinkedHashMap<>();
            for (User admin : userRepository.findByRole_NameAndStatusAndManagedHubIsNull("ADMIN", UserStatus.ACTIVE)) {
                recipients.put(admin.getId(), admin);
            }
            if (campaignId != null) {
                for (User campAdmin : userRepository.findByRole_NameAndStatusAndManagedCampaign_CampaignId("ADMIN", UserStatus.ACTIVE, campaignId)) {
                    recipients.put(campAdmin.getId(), campAdmin);
                }
            }
            for (User target : recipients.values()) {
                sendNotificationAfterCommit(target, title, message, "CAMPAIGN_ISSUE", campaignId);
            }
        } catch (Exception e) {
            log.warn("[Campaign] Notify admins failed: {}", e.getMessage());
        }
    }

    private void sendNotificationAfterCommit(User user, String title, String message, String type, Integer referenceId) {
        int userId = user.getId();
        Runnable send = () -> {
            try {
                // Defer REQUIRES_NEW notification until outer locks (e.g. ShipperTaskGuard FOR UPDATE) are released
                User target = userRepository.findById(userId).orElse(user);
                if (type != null) {
                    notificationService.sendNotificationToUser(target, title, message, type, referenceId);
                } else {
                    notificationService.sendNotificationToUser(target, title, message, null);
                }
            } catch (Exception e) {
                log.warn("[Campaign] Notify user #{} failed: {}", userId, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    private static String withQuery(String url, int preOrderId) {
        return url + (url.contains("?") ? "&" : "?") + "type=campaign&preOrderId=" + preOrderId;
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private static int clampSize(int size) {
        return size <= 0 ? 10 : Math.min(size, 100);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String nvl(String s, String def) {
        return s == null || s.isBlank() ? def : s;
    }

    private static String noteSuffix(String note) {
        return note == null || note.isBlank() ? "." : ": " + note + ".";
    }

    /** Cước gốc theo khoảng cách (trước mọi giảm giá cho người mua): sàn bù phần giảm, shipper luôn nhận đủ */
    /**
     * Cước gộp shipper nhận khi giao đơn: đơn đã gán hub thì tính theo khoảng cách hub -> người mua (chặng cuối, ngắn hơn),
     * không vượt cước gốc điểm tập kết -> người mua; chưa có hub thì như cũ.
     */
    private BigDecimal distanceShipperFee(PreOrder p) {
        // Đã lập kế hoạch xe ra hub: cước chặng cuối đã tính theo hub của chuyến
        if (!isPickup(p) && p.getHub() != null && p.getHubDeliveryPay() != null) return p.getHubDeliveryPay();
        BigDecimal base = shipperBaseFee(p);
        if (isPickup(p) || p.getHub() == null || p.getHub().getLatitude() == null || p.getHub().getLongitude() == null
                || p.getShippingLatitude() == null || p.getShippingLongitude() == null) {
            return base;
        }
        double km = com.sang.be_capnong.util.GeoUtils.haversineKm(p.getHub().getLatitude(), p.getHub().getLongitude(),
                p.getShippingLatitude(), p.getShippingLongitude()) * com.sang.be_capnong.util.GeoUtils.ROAD_FACTOR;
        BigDecimal hubFee = shippingCalculator.baseFee(km);
        return base.signum() > 0 ? hubFee.min(base) : hubFee;
    }

    /** Cước gộp theo quãng đường cộng phụ thu theo xe của shipper (xe trên 1 tấn); phí dịch vụ trừ trên tổng này */
    private BigDecimal shipperGrossFee(PreOrder p, User shipper) {
        BigDecimal fee = distanceShipperFee(p);
        if (isPickup(p) || shipper == null || fee.signum() <= 0) return fee;
        return fee.add(shippingCalculator.vehicleSurcharge(shipper.getVehicleType()));
    }

    /** Số shipper dự kiến nhận khi giao đơn (sau phí dịch vụ), để hiện trên thẻ đơn */
    private BigDecimal shipperNetEstimate(PreOrder p, User shipper) {
        BigDecimal gross = shipperGrossFee(p, shipper);
        return gross.subtract(gross.multiply(shipperFeeRate).setScale(0, RoundingMode.HALF_UP));
    }

    private static BigDecimal shipperBaseFee(PreOrder p) {
        if (isPickup(p)) return BigDecimal.ZERO;
        return p.getShippingBaseFee() != null ? p.getShippingBaseFee() : nz(p.getShippingFee());
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static BigDecimal scale2(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    private static String plain(BigDecimal v) {
        return v == null ? "0" : v.stripTrailingZeros().toPlainString();
    }

    // ═════════════════════════════ MAPPING ═════════════════════════════

    private CampaignResponse toCampaignResponse(Campaign c) {
        BigDecimal approved = nz(registrationRepository.sumApprovedSurplus(c.getCampaignId()));
        BigDecimal booked = nz(c.getBookedVolumeKg());
        BigDecimal total = goodsTarget(c, approved);
        BigDecimal progress = total.signum() > 0
                ? booked.multiply(BigDecimal.valueOf(100)).divide(total, 1, RoundingMode.HALF_UP).min(BigDecimal.valueOf(100))
                : BigDecimal.ZERO;
        // Số liệu cung - cầu chỉ có ý nghĩa khi đã chốt đủ ngưỡng
        boolean supply = c.getStatus() == CampaignStatus.FULFILLING || c.getStatus() == CampaignStatus.COMPLETED
                || c.getStatus() == CampaignStatus.THRESHOLD_MET;
        BigDecimal sold = supply ? nz(preOrderRepository.sumKgByStatuses(c.getCampaignId(), PAID_STATUSES)) : BigDecimal.ZERO;
        BigDecimal accepted = supply ? acceptedVolume(c.getCampaignId()) : BigDecimal.ZERO;
        boolean done = c.getStatus() == CampaignStatus.COMPLETED;
        List<PreOrderStatus> delivered = List.of(PreOrderStatus.DELIVERED);
        return CampaignResponse.builder()
                .deliveredKg(done ? nz(preOrderRepository.sumKgByStatuses(c.getCampaignId(), delivered)) : null)
                .deliveredOrderCount(done ? preOrderRepository.countByCampaign_CampaignIdAndStatusIn(c.getCampaignId(), delivered) : null)
                .totalOrderCount(preOrderRepository.countByCampaign_CampaignIdAndStatusIn(c.getCampaignId(), PAID_STATUSES))
                .buyerCount(done ? preOrderRepository.countBuyersByStatuses(c.getCampaignId(), delivered) : null)
                .campaignId(c.getCampaignId())
                .code(c.getCode())
                .title(c.getTitle())
                .description(c.getDescription())
                .categoryId(c.getCategory() != null ? c.getCategory().getCategoryId() : null)
                .categoryName(c.getCategory() != null ? c.getCategory().getName() : null)
                .season(c.getSeason())
                .coverImageUrl(c.getCoverImageUrl())
                .bannerMode(c.getBannerMode())
                .bannerTheme(c.getBannerTheme())
                .bannerHeadline(c.getBannerHeadline())
                .bannerSubline(c.getBannerSubline())
                .bannerBadge(c.getBannerBadge())
                .bannerCtaText(c.getBannerCtaText())
                .bannerImageUrl(c.getBannerImageUrl())
                .bannerOnHome(c.getBannerOnHome() == null || c.getBannerOnHome())
                .bannerUpdatedAt(c.getBannerUpdatedAt())
                .homeSlideOrder(c.getHomeSlideOrder())
                .targetVolumeKg(total)
                .plannedTargetKg(c.getTargetVolumeKg())
                .productName(campaignProduct(c))
                .minThresholdKg(threshold(c, approved))
                .rescuePricePerKg(c.getRescuePricePerKg())
                .depositPercent(c.getDepositPercent())
                .cutoffAt(c.getCutoffAt())
                .startDate(c.getStartDate())
                .endDate(c.getEndDate())
                .finishDate(c.getFinishDate())
                .publishAt(c.getPublishAt())
                .farmCutoffAt(c.getFarmCutoffAt())
                .deliveryDate(c.getDeliveryDate())
                .collectionSiteName(c.getCollectionSiteName())
                .collectionSiteAddress(c.getCollectionSiteAddress())
                .collectionSiteLatitude(c.getCollectionSiteLatitude())
                .collectionSiteLongitude(c.getCollectionSiteLongitude())
                .shipHalfKg(CampaignShippingCalculator.MID_KG)
                .shipFreeKg(CampaignShippingCalculator.FREE_KG)
                .shipMidFee(CampaignShippingCalculator.MID_FEE)
                .shipSmallFee(CampaignShippingCalculator.SMALL_FEE)
                .pickupEnabled(CampaignShippingCalculator.pickupEnabled(c))
                .status(c.getStatus().name())
                .bookedVolumeKg(booked)
                .remainingVolumeKg(c.getStatus() == CampaignStatus.ACTIVE ? remainingVolume(c) : BigDecimal.ZERO)
                .progressPercent(progress)
                .approvedSurplusKg(approved)
                .approvedFarmCount(registrationRepository.countDistinctShopsByCampaignAndStatus(c.getCampaignId(), FarmRegistrationStatus.APPROVED))
                .approvedLotCount(registrationRepository.countByCampaign_CampaignIdAndStatus(c.getCampaignId(), FarmRegistrationStatus.APPROVED))
                .pendingFarmCount(registrationRepository.countByCampaign_CampaignIdAndStatus(c.getCampaignId(), FarmRegistrationStatus.PENDING))
                .soldVolumeKg(supply ? sold : null)
                .acceptedVolumeKg(supply ? accepted : null)
                .packedVolumeKg(supply ? nz(preOrderRepository.sumKgByStatuses(c.getCampaignId(), PACKED_STATUSES)) : null)
                .shortfallVolumeKg(supply ? sold.subtract(accepted).max(BigDecimal.ZERO) : null)
                .intakePendingCount(supply ? intakePending(c.getCampaignId()) : 0)
                .topUpOpen(topUpOpen(c))
                .supply(supply ? supplySummary(c) : null)
                .topUpCallAt(c.getTopUpCallAt())
                .topUpClosedAt(c.getTopUpClosedAt())
                .topUpKg(c.getTopUpKg())
                .topUpRemainingKg(c.getStatus() == CampaignStatus.FULFILLING ? topUpRemaining(c) : null)
                .callPostedAt(c.getCallPostedAt())
                .shipperCalledAt(c.getShipperCalledAt())
                .shipperCallTrips(c.getShipperCallTrips())
                .publishedAt(c.getPublishedAt())
                .evaluatedAt(c.getEvaluatedAt())
                .completedAt(c.getCompletedAt())
                .cancelledAt(c.getCancelledAt())
                .cancelReason(c.getCancelReason())
                .createdAt(c.getCreatedAt())
                .build();
    }

    /** Giá chi trả cho nhà vườn: giá lưu trên lô (= giá chiến dịch; lô cũ có thể thấp hơn), không có thì giá chiến dịch */
    private static BigDecimal effectivePrice(CampaignFarmRegistration r) {
        BigDecimal rescue = r.getCampaign().getRescuePricePerKg();
        if (r.getAgreedPricePerKg() != null) return r.getAgreedPricePerKg().min(rescue);
        if (r.getProposedPricePerKg() != null) return r.getProposedPricePerKg().min(rescue);
        return rescue;
    }

    private FarmRegistrationResponse toRegistrationResponse(CampaignFarmRegistration r) {
        Campaign c = r.getCampaign();
        User s = r.getShop();
        return FarmRegistrationResponse.builder()
                .registrationId(r.getRegistrationId())
                .campaignId(c.getCampaignId())
                .campaignTitle(c.getTitle())
                .campaignStatus(c.getStatus().name())
                .campaignCutoffAt(c.getCutoffAt())
                .collectionSiteName(c.getCollectionSiteName())
                .collectionSiteAddress(c.getCollectionSiteAddress())
                .deliveryDate(c.getDeliveryDate() != null ? c.getDeliveryDate() : c.getStartDate())
                .shopId(s.getId())
                .shopName(nvl(s.getShopName(), s.getFullName()))
                .shopPhone(s.getPhoneNumber())
                .surplusVolumeKg(r.getSurplusVolumeKg())
                .harvestDate(r.getHarvestDate())
                .note(r.getNote())
                .productId(r.getProduct() != null ? r.getProduct().getProductId() : null)
                .productName(r.getProductName())
                .productImageUrls(r.getProductImageUrls() == null || r.getProductImageUrls().isBlank()
                        ? List.of() : Arrays.asList(r.getProductImageUrls().split(",")))
                .proposedPricePerKg(r.getProposedPricePerKg())
                .agreedPricePerKg(r.getAgreedPricePerKg())
                .effectivePricePerKg(effectivePrice(r))
                .campaignPricePerKg(c.getRescuePricePerKg())
                .priceCommitted(r.getPriceCommitted())
                .shelfLifeTier(r.getShelfLifeTier() != null ? r.getShelfLifeTier().name() : null)
                .status(r.getStatus().name())
                .reviewNote(r.getReviewNote())
                .reviewedAt(r.getReviewedAt())
                .adminSignature(r.getAdminSignature())
                .adminSignedAt(r.getAdminSignedAt())
                .shopSignature(r.getShopSignature())
                .shopSignedAt(r.getShopSignedAt())
                .allocatedVolumeKg(r.getAllocatedVolumeKg())
                .receivedWeightKg(r.getReceivedWeightKg())
                .rejectedWeightKg(r.getRejectedWeightKg())
                .acceptedWeightKg(r.getAcceptedWeightKg())
                .countedWeightKg(r.getIntakeAt() != null ? countedKg(r) : null)
                .shortfallKg(r.getIntakeAt() != null && r.getAllocatedVolumeKg() != null
                        ? r.getAllocatedVolumeKg().subtract(countedKg(r)).max(BigDecimal.ZERO) : null)
                .supplementKg(r.getSupplementKg())
                .qualityPassed(r.getQualityPassed())
                .intakePhotoUrls(r.getIntakePhotoUrls() == null || r.getIntakePhotoUrls().isBlank()
                        ? List.of() : Arrays.asList(r.getIntakePhotoUrls().split(",")))
                .intakeNote(r.getIntakeNote())
                .intakeAt(r.getIntakeAt())
                .estimatedPayoutAmount(r.getIntakeAt() != null && effectivePrice(r) != null
                        ? effectivePrice(r).multiply(countedKg(r)).multiply(BigDecimal.ONE.subtract(farmerFeeRate))
                                .setScale(0, java.math.RoundingMode.HALF_UP) : null)
                .payoutAmount(r.getPayoutAmount())
                .paidOutAt(r.getPaidOutAt())
                .createdAt(r.getCreatedAt())
                .build();
    }

    private PreOrderResponse toPreOrderResponse(PreOrder p) {
        return toPreOrderResponse(p, null);
    }

    private PreOrderResponse toPreOrderResponse(PreOrder p,
            java.util.Map<Integer, java.util.Map<Integer, String>> stageCache) {
        CampaignDeposit d = p.getDeposit() != null ? p.getDeposit()
                : depositRepository.findByPreOrder_PreOrderId(p.getPreOrderId()).orElse(null);
        boolean showLink = d != null && d.getStatus() == CampaignDepositStatus.PENDING;
        BigDecimal depositWallet = d != null ? nz(d.getWalletAmount()) : BigDecimal.ZERO;
        List<PreOrderDamageClaim> claims = p.getStatus() == PreOrderStatus.DELIVERED
                ? damageClaimRepository.findByPreOrder_PreOrderIdOrderByCreatedAtDesc(p.getPreOrderId()) : List.of();
        PreOrderDamageClaim lastClaim = claims.isEmpty() ? null : claims.get(0);
        BigDecimal damageRefund = claims.stream().filter(x -> x.getStatus() == DamageClaimStatus.APPROVED)
                .map(x -> nz(x.getRefundAmount())).reduce(BigDecimal.ZERO, BigDecimal::add);
        return PreOrderResponse.builder()
                .damageClaimDeadline(com.sang.be_capnong.service.campaign.DamageClaimService.deadline(p))
                .damageClaimStatus(lastClaim != null ? lastClaim.getStatus().name() : null)
                .damageClaimKg(lastClaim != null ? (lastClaim.getApprovedKg() != null ? lastClaim.getApprovedKg() : lastClaim.getClaimedKg()) : null)
                .damageRefundTotal(damageRefund.signum() > 0 ? damageRefund : null)
                .preOrderId(p.getPreOrderId())
                .code(p.getCode())
                .campaignId(p.getCampaign().getCampaignId())
                .campaignTitle(p.getCampaign().getTitle())
                .campaignStatus(p.getCampaign().getStatus().name())
                .buyerId(p.getBuyer().getId())
                .buyerName(p.getBuyer().getFullName())
                .crateSize(p.getCrateSize().name())
                .crateKg(p.getCrateSize().getKg())
                .crateQuantity(p.getCrateQuantity())
                .crateWeights(com.sang.be_capnong.util.CrateSplitter.decodeWeights(p.getCrateWeights(), p.getCrateSize(), p.getCrateQuantity()))
                .totalKg(p.getTotalKg())
                .unitPrice(p.getUnitPrice())
                .totalAmount(p.getTotalAmount())
                .depositAmount(p.getDepositAmount())
                .remainingAmount(p.getRemainingAmount())
                .depositWalletAmount(depositWallet)
                .depositPayosAmount(nz(p.getDepositAmount()).subtract(depositWallet).max(BigDecimal.ZERO))
                .recipientName(p.getRecipientName())
                .recipientPhone(p.getRecipientPhone())
                .shippingAddress(p.getShippingAddress())
                .shippingLatitude(p.getShippingLatitude())
                .shippingLongitude(p.getShippingLongitude())
                .note(p.getNote())
                .deliveryZone(p.getDeliveryZone())
                .hubId(p.getHub() != null ? p.getHub().getHubId() : null)
                .hubName(p.getHub() != null ? p.getHub().getName() : null)
                .hubAddress(p.getHub() != null ? p.getHub().getAddress() : null)
                .hubLatitude(p.getHub() != null ? p.getHub().getLatitude() : null)
                .hubLongitude(p.getHub() != null ? p.getHub().getLongitude() : null)
                .hubPhone(p.getHub() != null ? p.getHub().getPhone() : null)
                .hubOpenHours(p.getHub() != null ? p.getHub().getOpenHours() : null)
                .fulfillmentMethod(nvl(p.getFulfillmentMethod(), CampaignShippingCalculator.DELIVERY))
                .deliveryWard(p.getDeliveryWard())
                .shippingDistanceKm(p.getShippingDistanceKm())
                .shippingBaseFee(p.getShippingBaseFee())
                .shippingFee(p.getShippingFee())
                .codReservedAmount(p.getCodReservedAmount())
                .pickupRemindedAt(p.getPickupRemindedAt())
                .pickupRemindCount(p.getPickupRemindCount())
                .shipperIncomeAmount(p.getShipperIncomeAmount())
                .shipperEarnEstimate(isPickup(p) ? null : shipperNetEstimate(p, p.getShipper()))
                .shippingDiscountAmount(p.getShippingDiscountAmount())
                .collectionSiteName(p.getCampaign().getCollectionSiteName())
                .collectionSiteAddress(p.getCampaign().getCollectionSiteAddress())
                .qrCode(p.getQrCode())
                .status(p.getStatus().name())
                // Đã chốt ra hub chưa có nghĩa hàng đã tới: xem xe đang ở chặng nào
                .hubStage(resolvePreOrderHubStage(p, stageCache))
                .shipperId(p.getShipper() != null ? p.getShipper().getId() : null)
                .hubReceivedAt(p.getHubReceivedAt())
                .hubReceivedBy(p.getHubReceivedBy())
                .hubIssueCrates(p.getHubIssueCrates())
                .hubIssueNote(p.getHubIssueNote())
                .packedCrates(p.getStatus() != PreOrderStatus.DEPOSIT_PAID || isBlank(p.getPackedCrates()) ? List.of()
                        : java.util.Arrays.stream(p.getPackedCrates().split(",")).map(Integer::valueOf)
                                .filter(n -> n <= p.getCrateQuantity()).toList())
                .shipperName(p.getShipper() != null ? p.getShipper().getFullName() : null)
                .shipperPhone(p.getShipper() != null ? p.getShipper().getPhoneNumber() : null)
                .podImageUrl(p.getPodImageUrl())
                .failReason(p.getFailReason())
                .returnToHubRequired(p.getReturnToHubRequired())
                .returnHandedOverAt(p.getReturnHandedOverAt())
                .returnRejectedNote(p.getReturnRejectedNote())
                .returnedToHubAt(p.getReturnedToHubAt())
                .returnedToHubBy(p.getReturnedToHubBy())
                .cancelReason(p.getCancelReason())
                .originalCrateQuantity(p.getOriginalCrateQuantity())
                .shortfallRefundAmount(p.getShortfallRefundAmount())
                .depositStatus(d != null ? d.getStatus().name() : null)
                .payosOrderCode(d != null ? d.getPayosOrderCode() : null)
                .checkoutUrl(showLink ? d.getCheckoutUrl() : null)
                .qrCodeUrl(showLink ? d.getQrCodeUrl() : null)
                .depositPaidAt(p.getDepositPaidAt())
                .packedAt(p.getPackedAt())
                .readyAt(p.getReadyAt())
                .pickedUpAt(p.getPickedUpAt())
                .deliveredAt(p.getDeliveredAt())
                .cancelledAt(p.getCancelledAt())
                .createdAt(p.getCreatedAt())
                .build();
    }

    private String resolvePreOrderHubStage(PreOrder p, java.util.Map<Integer, java.util.Map<Integer, String>> stageCache) {
        if (p.getStatus() != PreOrderStatus.READY || p.getHub() == null || p.getPickedUpAt() != null) {
            return null;
        }
        if (p.getHubReceivedAt() != null) {
            return "AT_HUB";
        }
        int cid = p.getCampaign().getCampaignId();
        if (stageCache != null) {
            var map = stageCache.computeIfAbsent(cid, hubTripService::hubStagesByOrderId);
            String stage = map.get(p.getPreOrderId());
            if (stage != null) return stage;
            return map.isEmpty() ? "AT_HUB" : "AT_SITE";
        }
        return hubTripService.hubStageOf(cid, p.getPreOrderId());
    }

    private void enrichBuyerTimeline(PreOrderResponse r,
            java.util.Map<Integer, java.util.Map<Integer, com.sang.be_capnong.service.campaign.HubTripService.OrderTripTimeline>> cache) {
        if (r == null) return;
        var byOrder = cache.computeIfAbsent(r.getCampaignId(), hubTripService::timelinesByOrderId);
        var tl = byOrder.get(r.getPreOrderId());
        if (tl != null) {
            r.setTripStartedAt(tl.tripStartedAt());
            r.setHubArrivedAt(tl.hubArrivedAt());
        }
    }

    private static PreOrderResponse sanitizeForBuyer(PreOrderResponse r) {
        if (r == null) return null;
        r.setCodReservedAmount(null);
        r.setShipperIncomeAmount(null);
        r.setShipperEarnEstimate(null);
        r.setHubReceivedBy(null);
        return r;
    }
}
