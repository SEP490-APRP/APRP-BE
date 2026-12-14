package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.request.campaign.DamageClaimRequest;
import com.sang.be_capnong.dto.request.campaign.DamageClaimReviewRequest;
import com.sang.be_capnong.dto.response.campaign.DamageClaimResponse;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.entity.PreOrderDamageClaim;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.DamageClaimStatus;
import com.sang.be_capnong.enums.PreOrderStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.PreOrderDamageClaimRepository;
import com.sang.be_capnong.repository.PreOrderRepository;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.service.AdminScopeService;
import com.sang.be_capnong.service.NotificationService;
import com.sang.be_capnong.service.campaign.CampaignEscrowService;
import com.sang.be_capnong.service.campaign.DamageClaimService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Báo hàng hư cho đơn đặt trước chiến dịch (thay cho hoàn hàng).
 * <ol>
 *   <li>Đơn đã giao: trong {@value DamageClaimService#CLAIM_WINDOW_HOURS} giờ, người mua tự cân phần hư, chụp 1–5 ảnh (cân + hàng) và gửi.</li>
 *   <li>Admin xem ảnh, chốt số kg chấp nhận (≤ số kg khai), sàn trả tiền từ ví sàn vào ví người mua = kg x giá/kg.</li>
 *   <li>Không cần gửi hàng về; mỗi đơn chỉ có 1 yêu cầu chờ duyệt, tổng kg báo không vượt số kg của đơn.</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DamageClaimServiceImpl implements DamageClaimService {

    private static final List<DamageClaimStatus> COUNTED = List.of(DamageClaimStatus.PENDING, DamageClaimStatus.APPROVED);

    private final PreOrderDamageClaimRepository claimRepository;
    private final PreOrderRepository preOrderRepository;
    private final UserRepository userRepository;
    private final CampaignEscrowService escrowService;
    private final NotificationService notificationService;
    private final AdminScopeService adminScopeService;

    @Override
    @Transactional
    public DamageClaimResponse submit(int preOrderId, DamageClaimRequest request) {
        User buyer = currentUser();
        PreOrder p = preOrderRepository.findByIdForUpdate(preOrderId)
                .orElseThrow(() -> new AppException(ErrorCode.PRE_ORDER_NOT_FOUND));
        if (p.getBuyer().getId() != buyer.getId()) {
            throw new AppException(ErrorCode.PRE_ORDER_NOT_OWNER);
        }
        if (p.getStatus() != PreOrderStatus.DELIVERED || p.getDeliveredAt() == null) {
            throw new AppException(ErrorCode.PRE_ORDER_INVALID_STATUS);
        }
        if (LocalDateTime.now().isAfter(DamageClaimService.deadline(p))) {
            throw new AppException(ErrorCode.DAMAGE_CLAIM_EXPIRED);
        }
        if (claimRepository.existsByPreOrder_PreOrderIdAndStatus(preOrderId, DamageClaimStatus.PENDING)) {
            throw new AppException(ErrorCode.DAMAGE_CLAIM_PENDING_EXISTS);
        }
        List<String> photos = request == null || request.getPhotoUrls() == null ? List.of()
                : request.getPhotoUrls().stream().filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).toList();
        BigDecimal kg = request == null ? null : request.getClaimedKg();
        if (kg == null || kg.signum() <= 0 || photos.isEmpty() || photos.size() > 5) {
            throw new AppException(ErrorCode.DAMAGE_CLAIM_INVALID);
        }
        BigDecimal left = p.getTotalKg().subtract(nz(claimRepository.sumKg(preOrderId, COUNTED)));
        if (kg.compareTo(left) > 0) {
            throw new AppException(ErrorCode.DAMAGE_CLAIM_KG_EXCEEDED);
        }
        String rawVideoUrl = request.getVideoUrl() == null ? null : request.getVideoUrl().trim();
        final String videoUrl = (rawVideoUrl == null || rawVideoUrl.isEmpty())
                ? null
                : (rawVideoUrl.length() > 1000 ? rawVideoUrl.substring(0, 1000) : rawVideoUrl);
        String reason = request.getReason() == null ? null : request.getReason().trim();
        PreOrderDamageClaim c = claimRepository.save(PreOrderDamageClaim.builder()
                .preOrder(p)
                .buyer(buyer)
                .status(DamageClaimStatus.PENDING)
                .claimedKg(kg.setScale(2, RoundingMode.HALF_UP))
                .photoUrls(String.join(",", photos))
                .videoUrl(videoUrl)
                .reason(reason == null || reason.isEmpty() ? null : (reason.length() > 500 ? reason.substring(0, 500) : reason))
                .createdAt(LocalDateTime.now())
                .build());
        // Thông báo cho Admin tổng và Admin Hub phụ trách đơn hàng (Admin chiến dịch lẻ vẫn không có quyền xem đơn hoàn/báo hư)
        java.util.LinkedHashMap<Integer, User> adminRecipients = new java.util.LinkedHashMap<>();
        userRepository.findByRole_NameAndStatusAndManagedHubIsNull("ADMIN", com.sang.be_capnong.enums.UserStatus.ACTIVE)
                .stream()
                .filter(a -> a.getManagedCampaign() == null)
                .forEach(a -> adminRecipients.put(a.getId(), a));
        if (p.getHub() != null) {
            userRepository.findByRole_NameAndStatusAndManagedHub_HubId("ADMIN", com.sang.be_capnong.enums.UserStatus.ACTIVE, p.getHub().getHubId())
                    .forEach(a -> adminRecipients.put(a.getId(), a));
        }
        adminRecipients.values().forEach(a -> notify(a, "Báo hàng hư đơn chiến dịch",
                "Đơn " + p.getCode() + " báo hư " + plain(c.getClaimedKg()) + " kg, kèm " + photos.size() + " ảnh"
                        + (videoUrl != null ? " + 1 video" : "") + ". Vào quản trị khiếu nại"
                        + (a.getManagedHub() != null ? " tại Hub " + a.getManagedHub().getName() : " chiến dịch \"" + p.getCampaign().getTitle() + "\"")
                        + " để xem và xử lý."));
        return toResponse(c);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DamageClaimResponse> myClaims(int preOrderId) {
        PreOrder p = preOrderRepository.findById(preOrderId).orElseThrow(() -> new AppException(ErrorCode.PRE_ORDER_NOT_FOUND));
        if (p.getBuyer().getId() != currentUser().getId()) {
            throw new AppException(ErrorCode.PRE_ORDER_NOT_OWNER);
        }
        return claimRepository.findByPreOrder_PreOrderIdOrderByCreatedAtDesc(preOrderId).stream().map(this::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<DamageClaimResponse> campaignClaims(int campaignId) {
        adminScopeService.requireSystemAdmin();
        return claimRepository.findByPreOrder_Campaign_CampaignIdOrderByCreatedAtDesc(campaignId).stream().map(this::toResponse).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<DamageClaimResponse> allClaims() {
        AdminScopeService.AdminScopeType scope = adminScopeService.currentScope();
        if (scope == AdminScopeService.AdminScopeType.CAMPAIGN_ADMIN) {
            throw new AppException(ErrorCode.CAMPAIGN_ACTION_ADMIN_ONLY);
        }
        if (scope == AdminScopeService.AdminScopeType.HUB_ADMIN) {
            int hubId = adminScopeService.currentManagedHubId()
                    .orElseThrow(() -> new AppException(ErrorCode.HUB_ACCESS_DENIED));
            return claimRepository.findByPreOrder_Hub_HubIdOrderByCreatedAtDesc(hubId)
                    .stream().map(this::toResponse).toList();
        }
        return claimRepository.findAll(org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt"))
                .stream().map(this::toResponse).toList();
    }

    /** Admin tổng hoặc Admin Hub phụ trách đơn duyệt: sàn trả tiền phần hư từ ví sàn vào ví người mua */
    @Override
    @Transactional
    public DamageClaimResponse approve(int claimId, DamageClaimReviewRequest request) {
        PreOrderDamageClaim c = pending(claimId);
        PreOrder p = c.getPreOrder();
        requireCanReviewClaim(p);
        BigDecimal kg = request != null && request.getApprovedKg() != null ? request.getApprovedKg() : c.getClaimedKg();
        if (kg.signum() <= 0 || kg.compareTo(c.getClaimedKg()) > 0) {
            throw new AppException(ErrorCode.DAMAGE_CLAIM_INVALID);
        }
        BigDecimal pricePerKg = p.getUnitPrice() != null ? p.getUnitPrice() : p.getCampaign().getRescuePricePerKg();
        BigDecimal refund = kg.multiply(pricePerKg).setScale(0, RoundingMode.HALF_UP).setScale(2, RoundingMode.HALF_UP);
        escrowService.compensateDamage(p, refund, kg);
        c.setStatus(DamageClaimStatus.APPROVED);
        c.setApprovedKg(kg.setScale(2, RoundingMode.HALF_UP));
        c.setRefundAmount(refund);
        review(c, request);
        notify(p.getBuyer(), "Báo hàng hư đã được duyệt",
                "CapNong chấp nhận " + plain(c.getApprovedKg()) + " kg hư của đơn " + p.getCode() + ". " + plain(refund)
                        + "đ đã được hoàn vào ví CapNong của bạn. Bạn không cần gửi lại hàng.");
        return toResponse(c);
    }

    @Override
    @Transactional
    public DamageClaimResponse reject(int claimId, DamageClaimReviewRequest request) {
        if (request == null || request.getNote() == null || request.getNote().isBlank()) {
            throw new AppException(ErrorCode.DAMAGE_CLAIM_NOTE_REQUIRED);
        }
        PreOrderDamageClaim c = pending(claimId);
        requireCanReviewClaim(c.getPreOrder());
        c.setStatus(DamageClaimStatus.REJECTED);
        review(c, request);
        notify(c.getPreOrder().getBuyer(), "Báo hàng hư bị từ chối",
                "Yêu cầu báo hư đơn " + c.getPreOrder().getCode() + " bị từ chối: " + c.getAdminNote()
                        + ". Nếu còn trong hạn, bạn có thể gửi lại với ảnh rõ hơn.");
        return toResponse(c);
    }

    /** Cho phép Admin tổng và Admin Hub (đúng hub của đơn hàng) xử lý khiếu nại hàng hư; chặn Admin chiến dịch lẻ */
    private void requireCanReviewClaim(PreOrder p) {
        AdminScopeService.AdminScopeType scope = adminScopeService.currentScope();
        if (scope == AdminScopeService.AdminScopeType.CAMPAIGN_ADMIN) {
            throw new AppException(ErrorCode.CAMPAIGN_ACTION_ADMIN_ONLY);
        }
        if (scope == AdminScopeService.AdminScopeType.HUB_ADMIN) {
            int managedHubId = adminScopeService.currentManagedHubId()
                    .orElseThrow(() -> new AppException(ErrorCode.HUB_ACCESS_DENIED));
            if (p == null || p.getHub() == null || !Integer.valueOf(managedHubId).equals(p.getHub().getHubId())) {
                throw new AppException(ErrorCode.HUB_ACCESS_DENIED);
            }
        }
    }

    private PreOrderDamageClaim pending(int claimId) {
        PreOrderDamageClaim c = claimRepository.findByIdForUpdate(claimId)
                .orElseThrow(() -> new AppException(ErrorCode.DAMAGE_CLAIM_NOT_FOUND));
        if (c.getStatus() != DamageClaimStatus.PENDING) {
            throw new AppException(ErrorCode.DAMAGE_CLAIM_ALREADY_REVIEWED);
        }
        return c;
    }

    private void review(PreOrderDamageClaim c, DamageClaimReviewRequest request) {
        String note = request != null && request.getNote() != null ? request.getNote().trim() : null;
        c.setAdminNote(note == null || note.isEmpty() ? null : (note.length() > 500 ? note.substring(0, 500) : note));
        c.setReviewedBy(currentUser());
        c.setReviewedAt(LocalDateTime.now());
        claimRepository.save(c);
    }

    @Override
    public DamageClaimResponse toResponse(PreOrderDamageClaim c) {
        PreOrder p = c.getPreOrder();
        var lot = p.getSourceRegistration();
        return DamageClaimResponse.builder()
                .claimId(c.getClaimId())
                .preOrderId(p.getPreOrderId())
                .preOrderCode(p.getCode())
                .campaignId(p.getCampaign().getCampaignId())
                .campaignTitle(p.getCampaign().getTitle())
                .hubId(p.getHub() != null ? p.getHub().getHubId() : null)
                .hubName(p.getHub() != null ? p.getHub().getName() : null)
                .buyerName(p.getRecipientName() != null ? p.getRecipientName() : p.getBuyer().getFullName())
                .buyerPhone(p.getRecipientPhone())
                .orderKg(p.getTotalKg())
                .pricePerKg(p.getUnitPrice())
                .status(c.getStatus().name())
                .claimedKg(c.getClaimedKg())
                .photoUrls(c.getPhotoUrls() == null || c.getPhotoUrls().isBlank() ? List.of() : Arrays.asList(c.getPhotoUrls().split(",")))
                .videoUrl(c.getVideoUrl())
                .reason(c.getReason())
                .approvedKg(c.getApprovedKg())
                .refundAmount(c.getRefundAmount())
                .adminNote(c.getAdminNote())
                .sourceShopName(lot != null && lot.getShop() != null
                        ? (lot.getShop().getShopName() != null ? lot.getShop().getShopName() : lot.getShop().getFullName()) : null)
                .deliveredAt(p.getDeliveredAt())
                .createdAt(c.getCreatedAt())
                .reviewedAt(c.getReviewedAt())
                .build();
    }

    private void notify(User user, String title, String message) {
        if (user == null) return;
        try {
            notificationService.sendNotificationToUser(user, title, message, null);
        } catch (Exception e) {
            log.warn("[DamageClaim] Notify user #{} failed: {}", user.getId(), e.getMessage());
        }
    }

    private User currentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null || !auth.getName().matches("\\d+")) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }
        return userRepository.findById(Integer.parseInt(auth.getName()))
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static String plain(BigDecimal v) {
        return v == null ? "0" : v.stripTrailingZeros().toPlainString();
    }
}
