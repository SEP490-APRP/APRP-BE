package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.config.ReferralProperties;
import com.sang.be_capnong.dto.response.ChatbotMessageResponse;
import com.sang.be_capnong.entity.Campaign;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.entity.PreOrderDamageClaim;
import com.sang.be_capnong.entity.ReferralLink;
import com.sang.be_capnong.enums.AiResponseType;
import com.sang.be_capnong.enums.CampaignStatus;
import com.sang.be_capnong.enums.PreOrderStatus;
import com.sang.be_capnong.repository.CampaignRepository;
import com.sang.be_capnong.repository.PreOrderDamageClaimRepository;
import com.sang.be_capnong.repository.PreOrderRepository;
import com.sang.be_capnong.repository.ReferralCommissionRepository;
import com.sang.be_capnong.repository.ReferralLinkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class BuyerCampaignChatHandler {

    private final CampaignRepository campaignRepository;
    private final PreOrderRepository preOrderRepository;
    private final PreOrderDamageClaimRepository damageClaimRepository;
    private final ReferralLinkRepository referralLinkRepository;
    private final ReferralCommissionRepository referralCommissionRepository;
    private final ReferralProperties referralProperties;

    @Transactional(readOnly = true)
    public ChatbotMessageResponse handleCampaignOverview(ChatbotPersonaContext ctx) {
        List<Campaign> open = campaignRepository.findByStatusInOrderByCreatedAtDesc(
                List.of(CampaignStatus.ACTIVE, CampaignStatus.THRESHOLD_MET, CampaignStatus.FULFILLING),
                PageRequest.of(0, 5)
        ).getContent();

        List<Campaign> upcoming = campaignRepository.findByStatusAndCallPostedAtIsNotNullOrderByCreatedAtDesc(
                CampaignStatus.DRAFT,
                PageRequest.of(0, 3)
        ).getContent();

        List<ChatbotMessageResponse.CampaignSummaryDto> items = new ArrayList<>();
        open.forEach(c -> items.add(toCampaignSummary(c)));
        upcoming.stream().filter(u -> items.size() < 6).forEach(c -> items.add(toCampaignSummary(c)));

        String msg;
        if (items.isEmpty()) {
            msg = "Hiện chưa có chiến dịch giải cứu nào đang mở đặt trước. "
                    + "Khi có chiến dịch mới, bạn có thể đặt theo thùng chuẩn **5kg / 10kg / 20kg / 50kg**, cọc giữ chỗ 15 phút (ký quỹ tạm giữ an toàn) và quét tem QR truy xuất nguồn gốc.";
        } else {
            msg = "Hiện có **" + open.size() + "** chiến dịch đang mở/triển khai"
                    + (upcoming.isEmpty() ? "" : " và **" + upcoming.size() + "** chiến dịch sắp mở")
                    + ".\n• Quy cách đặt: thùng chuẩn **5 / 10 / 20 / 50kg**, cọc giữ chỗ trong **15 phút** (ký quỹ tạm giữ an toàn).\n"
                    + "• Phí giao: Tự lấy tại điểm tập kết **0đ**; giao tận nơi **>=50kg miễn phí**, `30–<50kg` **25.000đ**, `<30kg` **35.000đ**.\n"
                    + "• Nếu thiếu hụt sản lượng hoặc chiến dịch không đạt ngưỡng, tiền cọc được **hoàn tự động vào Ví**.";
        }

        ChatbotMessageResponse.CampaignListDto dto = ChatbotMessageResponse.CampaignListDto.builder()
                .title("Chiến dịch giải cứu nông sản CapNong")
                .subtitle(items.isEmpty() ? "Chưa có chiến dịch mở đặt trước" : "Bấm vào chiến dịch để xem chi tiết & đặt trước")
                .campaigns(items)
                .navigationUrl("/chien-dich")
                .navigationLabel("Xem tất cả Chiến dịch")
                .routeKey("CAMPAIGNS")
                .build();

        return ChatbotMessageResponse.builder()
                .type(AiResponseType.CAMPAIGN_LIST)
                .persona(ctx.getPersona().name())
                .message(msg)
                .campaignList(dto)
                .quickReplies(List.of(
                        "Kiểm tra đơn đặt trước chiến dịch của tôi",
                        "Quy định thùng kg và phí ship chiến dịch thế nào?",
                        "Nếu chiến dịch thiếu hàng (shortfall) thì xử lý sao?"
                ))
                .timestamp(LocalDateTime.now())
                .build();
    }

    @Transactional(readOnly = true)
    public ChatbotMessageResponse handleTrackPreOrder(Integer preOrderId, ChatbotPersonaContext ctx) {
        if (ctx.getUserId() == null) {
            return ChatbotMessageResponse.builder()
                    .type(AiResponseType.NAVIGATION)
                    .persona(ctx.getPersona().name())
                    .message("Bạn cần đăng nhập tài khoản Khách hàng để tra cứu đơn đặt trước chiến dịch và khiếu nại hư hỏng nhé!")
                    .navigation(ChatbotMessageResponse.NavigationDto.builder()
                            .url("/dang-nhap")
                            .label("Đăng nhập ngay")
                            .routeKey("LOGIN")
                            .build())
                    .timestamp(LocalDateTime.now())
                    .build();
        }

        List<PreOrder> mine = new ArrayList<>();
        if (preOrderId != null) {
            preOrderRepository.findById(preOrderId)
                    .filter(p -> p.getBuyer() != null && p.getBuyer().getId() == ctx.getUserId())
                    .ifPresent(mine::add);
        } else {
            mine.addAll(preOrderRepository.findByBuyer_IdOrderByCreatedAtDesc(ctx.getUserId(), PageRequest.of(0, 4)).getContent());
        }

        if (mine.isEmpty()) {
            return ChatbotMessageResponse.builder()
                    .type(AiResponseType.NAVIGATION)
                    .persona(ctx.getPersona().name())
                    .message(preOrderId != null
                            ? "Không tìm thấy đơn đặt trước #" + preOrderId + " trong tài khoản của bạn."
                            : "Bạn chưa có đơn đặt trước chiến dịch nào. Hãy khám phá các chiến dịch giải cứu đang mở nhé!")
                    .navigation(ChatbotMessageResponse.NavigationDto.builder()
                            .url(preOrderId != null ? "/orders?tab=CAMPAIGN" : "/chien-dich")
                            .label(preOrderId != null ? "Xem đơn chiến dịch" : "Khám phá Chiến dịch")
                            .routeKey(preOrderId != null ? "PRE_ORDERS" : "CAMPAIGNS")
                            .build())
                    .timestamp(LocalDateTime.now())
                    .build();
        }

        List<ChatbotMessageResponse.PreOrderItemDto> items = mine.stream().map(po -> {
            List<PreOrderDamageClaim> claims = damageClaimRepository.findByPreOrder_PreOrderIdOrderByCreatedAtDesc(po.getPreOrderId());
            PreOrderDamageClaim latestClaim = claims.isEmpty() ? null : claims.get(0);
            return ChatbotMessageResponse.PreOrderItemDto.builder()
                    .preOrderId(po.getPreOrderId())
                    .campaignId(po.getCampaign() != null ? po.getCampaign().getCampaignId() : null)
                    .campaignTitle(po.getCampaign() != null ? po.getCampaign().getTitle() : "Chiến dịch giải cứu")
                    .status(po.getStatus().name())
                    .statusLabel(preOrderStatusLabel(po.getStatus()))
                    .totalKg(po.getTotalKg())
                    .crateSummary(po.getCrateQuantity() + " thùng (" + po.getTotalKg() + " kg)")
                    .fulfillmentMethod(po.getFulfillmentMethod())
                    .depositAmount(po.getDepositAmount())
                    .remainingAmount(po.getRemainingAmount())
                    .totalAmount(po.getTotalAmount())
                    .hubName(po.getHub() != null ? po.getHub().getName() : null)
                    .qrCode(po.getQrCode())
                    .hasDamageClaim(latestClaim != null)
                    .damageClaimStatus(latestClaim != null && latestClaim.getStatus() != null ? latestClaim.getStatus().name() : null)
                    .createdAt(po.getCreatedAt())
                    .url("/orders?tab=CAMPAIGN")
                    .routeKey("PRE_ORDERS")
                    .build();
        }).toList();

        ChatbotMessageResponse.PreOrderStatusDto dto = ChatbotMessageResponse.PreOrderStatusDto.builder()
                .title("Đơn đặt trước chiến dịch của bạn")
                .preOrders(items)
                .navigationUrl("/orders?tab=CAMPAIGN")
                .navigationLabel("Quản lý Đơn chiến dịch")
                .routeKey("PRE_ORDERS")
                .build();

        return ChatbotMessageResponse.builder()
                .type(AiResponseType.PRE_ORDER_STATUS)
                .persona(ctx.getPersona().name())
                .message("Mình gửi bạn thông tin **" + items.size() + "** đơn đặt trước chiến dịch gần nhất (nếu nhận hàng bị hư hỏng, bạn có thể tự cân và gửi **Khiếu nại hư hỏng** để được hoàn tiền trực tiếp vào ví mà không cần trả hàng):")
                .preOrderStatus(dto)
                .quickReplies(List.of(
                        "Chiến dịch giải cứu nào đang mở?",
                        "Kiểm tra số dư ví CapNong của tôi",
                        "Cách gửi khiếu nại hư hỏng đơn chiến dịch"
                ))
                .timestamp(LocalDateTime.now())
                .build();
    }

    @Transactional(readOnly = true)
    public ChatbotMessageResponse handleReferralInfo(ChatbotPersonaContext ctx) {
        BigDecimal rate = referralProperties.getDefaultCommissionRate();
        int days = referralProperties.getWindowDays();

        if (ctx.getUserId() == null) {
            return ChatbotMessageResponse.builder()
                    .type(AiResponseType.NAVIGATION)
                    .persona(ctx.getPersona().name())
                    .message("Chương trình **Tiếp thị liên kết (Affiliate)** cho phép bạn tạo link giới thiệu sản phẩm, combo, túi mù hoặc nhà vườn — nhận hoa hồng mặc định **"
                            + rate + "%** (ghi nhận đơn trong vòng **" + days + " ngày**), cộng vào Ví CapNong khi đơn hoàn tất và hết thời hạn đối soát. Đăng nhập để lấy link ngay nhé!")
                    .navigation(ChatbotMessageResponse.NavigationDto.builder()
                            .url("/dang-nhap")
                            .label("Đăng nhập để tham gia Affiliate")
                            .routeKey("LOGIN")
                            .build())
                    .timestamp(LocalDateTime.now())
                    .build();
        }

        var linksPage = referralLinkRepository.findByReferrer_Id(ctx.getUserId(), PageRequest.of(0, 5));
        BigDecimal earned = referralCommissionRepository.sumEarnedByReferrer(ctx.getUserId());
        BigDecimal pending = referralCommissionRepository.sumPendingByReferrer(ctx.getUserId());
        long orders = referralCommissionRepository.countOrdersByReferrer(ctx.getUserId());

        List<ChatbotMessageResponse.ReferralLinkItemDto> topLinks = linksPage.getContent().stream()
                .map(l -> toLinkItem(l))
                .toList();

        ChatbotMessageResponse.ReferralSummaryDto dto = ChatbotMessageResponse.ReferralSummaryDto.builder()
                .totalLinks((int) linksPage.getTotalElements())
                .successfulOrders(orders)
                .earnedAmount(earned != null ? earned : BigDecimal.ZERO)
                .pendingAmount(pending != null ? pending : BigDecimal.ZERO)
                .commissionRatePercent(rate)
                .attributionDays(days)
                .topLinks(topLinks)
                .navigationUrl("/my-wallet?tab=affiliate")
                .navigationLabel("Mở Ví & Bảng điều khiển Affiliate")
                .routeKey("WALLET")
                .build();

        return ChatbotMessageResponse.builder()
                .type(AiResponseType.REFERRAL_SUMMARY)
                .persona(ctx.getPersona().name())
                .message("Thống kê **Tiếp thị liên kết (Affiliate)** của bạn (tỷ lệ hoa hồng mặc định **" + rate + "%**, ghi nhận **" + days + " ngày**):")
                .referralSummary(dto)
                .quickReplies(List.of(
                        "Kiểm tra số dư ví CapNong của tôi",
                        "Làm sao tạo link giới thiệu sản phẩm?",
                        "Chiến dịch giải cứu nào đang mở?"
                ))
                .timestamp(LocalDateTime.now())
                .build();
    }

    private ChatbotMessageResponse.ReferralLinkItemDto toLinkItem(ReferralLink l) {
        String rawType = l.getTargetType() != null ? l.getTargetType().name() : null;
        String typeLabel = ChatbotVietnameseLabels.referralTargetLabel(rawType);
        return ChatbotMessageResponse.ReferralLinkItemDto.builder()
                .code(l.getReferralCode())
                .targetType(rawType)
                .targetName(typeLabel + " #" + l.getTargetId())
                .clicks(l.getClicksCount())
                .build();
    }

    private ChatbotMessageResponse.CampaignSummaryDto toCampaignSummary(Campaign c) {
        BigDecimal target = c.getTargetVolumeKg() != null ? c.getTargetVolumeKg() : BigDecimal.ZERO;
        BigDecimal booked = c.getBookedVolumeKg() != null ? c.getBookedVolumeKg() : BigDecimal.ZERO;
        int pct = target.signum() > 0
                ? booked.multiply(BigDecimal.valueOf(100)).divide(target, 0, RoundingMode.HALF_UP).min(BigDecimal.valueOf(100)).intValue()
                : 0;
        return ChatbotMessageResponse.CampaignSummaryDto.builder()
                .campaignId(c.getCampaignId())
                .title(c.getTitle())
                .status(c.getStatus().name())
                .statusLabel(campaignStatusLabel(c.getStatus()))
                .produceName(c.getProductName())
                .collectionAddress(c.getCollectionSiteName() != null ? c.getCollectionSiteName() : c.getCollectionSiteAddress())
                .targetKg(target)
                .bookedKg(booked)
                .progressPercent(pct)
                .pricePerKg(c.getRescuePricePerKg())
                .cutoffAt(c.getCutoffAt())
                .farmCutoffAt(c.getFarmCutoffAt())
                .imageUrl(c.getCoverImageUrl())
                .url("/chien-dich/" + c.getCampaignId())
                .routeKey("CAMPAIGN_DETAIL")
                .build();
    }

    static String campaignStatusLabel(CampaignStatus status) {
        if (status == null) return "";
        return switch (status) {
            case DRAFT -> "Sắp mở (đang gom nhà vườn)";
            case ACTIVE -> "Đang mở đặt trước";
            case THRESHOLD_MET -> "Đã đạt ngưỡng, chờ tập kết";
            case FULFILLING -> "Đang gom hàng & vận chuyển";
            case COMPLETED -> "Đã hoàn thành";
            case CANCELLED -> "Đã hủy";
        };
    }

    static String preOrderStatusLabel(PreOrderStatus status) {
        if (status == null) return "";
        return switch (status) {
            case PENDING -> "Chờ đặt cọc (hạn 15 phút)";
            case DEPOSIT_PAID -> "Đã đặt cọc (Escrow)";
            case PROCESSING -> "Đã đóng gói & dán tem QR";
            case READY -> "Đã tới Hub / Sẵn sàng giao";
            case SHIPPING -> "Tài xế đang giao hàng";
            case DELIVERED -> "Đã giao thành công";
            case CANCELLED -> "Đã hủy";
            case FAILED -> "Giao thất bại (hoàn về Hub)";
        };
    }
}
