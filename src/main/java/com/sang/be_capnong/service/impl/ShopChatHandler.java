package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.response.ChatbotMessageResponse;
import com.sang.be_capnong.entity.Campaign;
import com.sang.be_capnong.entity.CampaignFarmRegistration;
import com.sang.be_capnong.entity.CampaignProposal;
import com.sang.be_capnong.entity.Wallet;
import com.sang.be_capnong.enums.AiResponseType;
import com.sang.be_capnong.enums.CampaignProposalStatus;
import com.sang.be_capnong.enums.FarmRegistrationStatus;
import com.sang.be_capnong.enums.OrderStatus;
import com.sang.be_capnong.enums.ReturnStatus;
import com.sang.be_capnong.repository.CampaignFarmRegistrationRepository;
import com.sang.be_capnong.repository.CampaignProposalRepository;
import com.sang.be_capnong.repository.CampaignRepository;
import com.sang.be_capnong.repository.OrderRepository;
import com.sang.be_capnong.repository.ProductRepository;
import com.sang.be_capnong.repository.ReturnRequestRepository;
import com.sang.be_capnong.repository.WalletRepository;
import com.sang.be_capnong.repository.specification.ProductSpecification;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ShopChatHandler {

    private final OrderRepository orderRepository;
    private final ReturnRequestRepository returnRequestRepository;
    private final ProductRepository productRepository;
    private final WalletRepository walletRepository;
    private final CampaignRepository campaignRepository;
    private final CampaignFarmRegistrationRepository registrationRepository;
    private final CampaignProposalRepository proposalRepository;

    @Transactional(readOnly = true)
    public ChatbotMessageResponse handleShopOperations(ChatbotPersonaContext ctx, String subTopic) {
        if (ctx.getUserId() == null) {
            return ChatbotMessageResponse.text("Không xác định được tài khoản Nhà vườn.");
        }
        if ("PENDING".equalsIgnoreCase(ctx.getUserStatus())) {
            return buildPendingKycShopResponse(ctx);
        }
        int shopId = ctx.getUserId();

        long pendingOrders = orderRepository.countByShop_IdAndStatus(shopId, OrderStatus.PENDING)
                + orderRepository.countByShop_IdAndStatus(shopId, OrderStatus.PAID);
        long confirmedOrders = orderRepository.countByShop_IdAndStatus(shopId, OrderStatus.CONFIRMED);
        long readyOrders = orderRepository.countByShop_IdAndStatus(shopId, OrderStatus.READY);
        long pendingReturns = returnRequestRepository.countByShop_IdAndStatus(shopId, ReturnStatus.PENDING);
        long activeRiskFlags = returnRequestRepository.countActiveRiskFlagsByShop(
                shopId, List.of(ReturnStatus.ADMIN_APPROVED, ReturnStatus.COMPLETED, ReturnStatus.APPROVED));
        long pendingProducts = productRepository.findAll(
                ProductSpecification.filterProducts("PENDING", null, null, shopId),
                PageRequest.of(0, 1)
        ).getTotalElements();

        Wallet wallet = walletRepository.findFirstByUser_IdAndType(shopId, "SHOP").orElse(null);
        BigDecimal balance = wallet != null && wallet.getTotalBalance() != null ? wallet.getTotalBalance() : BigDecimal.ZERO;

        List<ChatbotMessageResponse.DashboardMetricDto> metrics = List.of(
                metric("Đơn chờ xác nhận", String.valueOf(pendingOrders), pendingOrders > 0 ? "warn" : "normal", "/shop?tab=orders", "SHOP_ORDERS"),
                metric("Đơn cần đóng gói", String.valueOf(confirmedOrders), confirmedOrders > 0 ? "warn" : "normal", "/shop?tab=orders", "SHOP_ORDERS"),
                metric("Chờ shipper lấy", String.valueOf(readyOrders), "normal", "/shop?tab=orders", "SHOP_ORDERS"),
                metric("Khiếu nại chờ phản hồi", String.valueOf(pendingReturns), pendingReturns > 0 ? "danger" : "normal", "/shop?tab=disputes", "SHOP_DISPUTES"),
                metric("Sản phẩm chờ duyệt", String.valueOf(pendingProducts), "normal", "/shop?tab=products", "SHOP_PRODUCTS"),
                metric("Ví khả dụng", formatCurrency(balance), "success", "/shop?tab=wallet", "WALLET")
        );

        List<String> alerts = new ArrayList<>();
        if (!"ACTIVE".equalsIgnoreCase(ctx.getUserStatus())) {
            alerts.add("Tài khoản nhà vườn hiện ở trạng thái: " + ChatbotVietnameseLabels.userStatusLabel(ctx.getUserStatus()) + " (cần Quản trị viên duyệt hồ sơ hoặc mở khóa mới bán hàng được).");
        }
        if (pendingOrders > 0) {
            alerts.add("Có " + pendingOrders + " đơn mới đang chờ bạn xác nhận sớm để giữ uy tín giao nhanh.");
        }
        if (pendingReturns > 0) {
            alerts.add("Có " + pendingReturns + " yêu cầu hoàn trả chờ phản hồi. Hãy xem ảnh/video bằng chứng và phản hồi sớm (khi Quản trị viên đã duyệt khiếu nại mà quá 24h chưa chọn phương án, hệ thống sẽ tự hoàn tiền ngay cho khách).");
        }
        if (activeRiskFlags > 0) {
            alerts.add("Shop đang có " + activeRiskFlags + " cờ rủi ro chất lượng chưa gỡ. Hãy kiểm tra kỹ khâu đóng gói và liên hệ Admin khi cần.");
        }
        if (alerts.isEmpty()) {
            alerts.add("Mọi chỉ số vận hành hôm nay đều ổn định. Bạn có thể xem thêm chiến dịch kêu gọi hoặc tạo Combo/Túi Mù để tăng đơn.");
        }

        List<ChatbotMessageResponse.NavigationDto> actions = List.of(
                nav("Xử lý Đơn hàng", "/shop?tab=orders", "SHOP_ORDERS"),
                nav("Quản lý Sản phẩm", "/shop?tab=products", "SHOP_PRODUCTS"),
                nav("Khiếu nại hoàn trả", "/shop?tab=disputes", "SHOP_DISPUTES"),
                nav("Ví Nhà vườn", "/shop?tab=wallet", "WALLET")
        );

        ChatbotMessageResponse.RoleDashboardDto dashboard = ChatbotMessageResponse.RoleDashboardDto.builder()
                .persona(ctx.getPersona().name())
                .title("Tổng quan vận hành Nhà vườn")
                .subtitle("Dữ liệu trực tiếp từ gian hàng của bạn")
                .badge("Nhà vườn")
                .highlights(metrics)
                .alerts(alerts)
                .actions(actions)
                .build();

        return ChatbotMessageResponse.builder()
                .type(AiResponseType.ROLE_DASHBOARD)
                .persona(ctx.getPersona().name())
                .message("Mình đã kiểm tra nhanh tình hình gian hàng hôm nay cho bạn:")
                .roleDashboard(dashboard)
                .quickReplies(List.of(
                        "Kiểm tra chiến dịch đang kêu gọi và các lô của tôi",
                        "Kiểm tra ví nhà vườn và quy định chiết khấu sàn",
                        "Hướng dẫn tạo combo, túi mù và dùng AI viết mô tả sản phẩm"
                ))
                .timestamp(LocalDateTime.now())
                .build();
    }

    @Transactional(readOnly = true)
    public ChatbotMessageResponse handleShopCampaignOps(ChatbotPersonaContext ctx, String subTopic) {
        if (ctx.getUserId() == null) {
            return ChatbotMessageResponse.text("Không xác định được tài khoản Nhà vườn.");
        }
        if ("PENDING".equalsIgnoreCase(ctx.getUserStatus())) {
            return buildPendingKycShopResponse(ctx);
        }
        int shopId = ctx.getUserId();

        List<Campaign> openCalls = campaignRepository.findOpenCalls();
        List<CampaignFarmRegistration> myRegs = registrationRepository.findMineWithExistingCampaign(shopId);
        List<CampaignProposal> myProposals = proposalRepository.findByInitiator_IdOrderByCreatedAtDesc(shopId);

        long awaitingSign = myRegs.stream().filter(r -> r.getStatus() == FarmRegistrationStatus.AWAITING_SIGNATURE).count();
        long approvedRegs = myRegs.stream().filter(r -> r.getStatus() == FarmRegistrationStatus.APPROVED).count();
        long pendingRegs = myRegs.stream().filter(r -> r.getStatus() == FarmRegistrationStatus.PENDING).count();
        long needsChanges = myProposals.stream().filter(p -> p.getStatus() == CampaignProposalStatus.NEEDS_CHANGES).count();

        List<ChatbotMessageResponse.DashboardMetricDto> metrics = List.of(
                metric("Đợt đang kêu gọi", String.valueOf(openCalls.size()), openCalls.isEmpty() ? "normal" : "success", "/shop?tab=campaigns", "SHOP_CAMPAIGNS"),
                metric("Hợp đồng chờ ký Bên B", String.valueOf(awaitingSign), awaitingSign > 0 ? "danger" : "normal", "/shop?tab=campaigns", "SHOP_CAMPAIGNS"),
                metric("Lô đã duyệt", String.valueOf(approvedRegs), "success", "/shop?tab=campaigns", "SHOP_CAMPAIGNS"),
                metric("Lô chờ duyệt", String.valueOf(pendingRegs), pendingRegs > 0 ? "warn" : "normal", "/shop?tab=campaigns", "SHOP_CAMPAIGNS"),
                metric("Đề xuất đã gửi", String.valueOf(myProposals.size()), needsChanges > 0 ? "warn" : "normal", "/shop?tab=campaigns", "SHOP_CAMPAIGNS")
        );

        List<String> alerts = new ArrayList<>();
        if (awaitingSign > 0) {
            alerts.add("Quan trọng: Bạn có " + awaitingSign + " lô đã được Quản trị viên ký Bên A (chờ ký Bên B). Hãy vào mục Chiến dịch ký hợp đồng điện tử để chính thức tham gia!");
        }
        if (needsChanges > 0) {
            alerts.add("Có " + needsChanges + " đề xuất chiến dịch được yêu cầu chỉnh sửa lại thông tin.");
        }
        if (!openCalls.isEmpty()) {
            alerts.add("Đang có " + openCalls.size() + " chiến dịch mở kêu gọi nguồn cung (kể cả đợt gọi bổ sung).");
        }
        alerts.add("Lưu ý chiết khấu: Chiến dịch áp dụng phí sàn 30% (nhà vườn nhận 70% sản lượng đạt chuẩn sau khi cân đo & hoàn tất chiến dịch).");

        ChatbotMessageResponse.RoleDashboardDto dashboard = ChatbotMessageResponse.RoleDashboardDto.builder()
                .persona(ctx.getPersona().name())
                .title("Chiến dịch giải cứu — Góc Nhà vườn")
                .subtitle("Theo dõi đợt kêu gọi, hợp đồng điện tử & đề xuất")
                .badge("Chiến dịch nhà vườn")
                .highlights(metrics)
                .alerts(alerts)
                .actions(List.of(
                        nav("Mở Chiến dịch Nhà vườn", "/shop?tab=campaigns", "SHOP_CAMPAIGNS"),
                        nav("Ví Nhà vườn", "/shop?tab=wallet", "WALLET")
                ))
                .build();

        return ChatbotMessageResponse.builder()
                .type(AiResponseType.ROLE_DASHBOARD)
                .persona(ctx.getPersona().name())
                .message("Tình hình tham gia **Chiến dịch giải cứu** của nhà vườn:")
                .roleDashboard(dashboard)
                .quickReplies(List.of(
                        "Tóm tắt việc nhà vườn cần xử lý hôm nay",
                        "Kiểm tra ví nhà vườn và quy định chiết khấu sàn",
                        "Hướng dẫn xử lý khiếu nại hoàn trả từ khách"
                ))
                .timestamp(LocalDateTime.now())
                .build();
    }

    private ChatbotMessageResponse buildPendingKycShopResponse(ChatbotPersonaContext ctx) {
        ChatbotMessageResponse.RoleDashboardDto dashboard = ChatbotMessageResponse.RoleDashboardDto.builder()
                .persona(ctx.getPersona().name())
                .title("Hồ sơ Nhà vườn đang chờ duyệt KYC")
                .subtitle("Tài khoản chưa kích hoạt quyền bán hàng & tham gia chiến dịch")
                .badge("CHỜ DUYỆT KYC")
                .highlights(List.of(
                        metric("Trạng thái hồ sơ", "Chờ duyệt hồ sơ", "warn", "/shop?tab=profile", "SHOP_PROFILE")
                ))
                .alerts(List.of(
                        "Tài khoản nhà vườn của bạn đang chờ Quản trị viên xét duyệt hồ sơ.",
                        "Sau khi được duyệt hoạt động, bạn sẽ xem được đơn hàng, lời mời chiến dịch và doanh thu tại đây."
                ))
                .actions(List.of(
                        nav("Cập nhật Hồ sơ Nhà vườn", "/shop?tab=profile", "SHOP_PROFILE")
                ))
                .build();
        return ChatbotMessageResponse.builder()
                .type(AiResponseType.ROLE_DASHBOARD)
                .persona(ctx.getPersona().name())
                .message("Tài khoản nhà vườn của bạn hiện đang chờ **Admin duyệt KYC**, nên các số liệu vận hành và đơn hàng đang được tạm ẩn.")
                .roleDashboard(dashboard)
                .quickReplies(List.of("Quy định hợp đồng và chiết khấu chiến dịch 30%", "Cách cập nhật hồ sơ nhà vườn chờ duyệt"))
                .timestamp(LocalDateTime.now())
                .build();
    }

    private static ChatbotMessageResponse.DashboardMetricDto metric(String label, String value, String tone, String url, String routeKey) {
        return ChatbotMessageResponse.DashboardMetricDto.builder()
                .label(label).value(value).tone(tone).url(url).routeKey(routeKey).build();
    }

    private static ChatbotMessageResponse.NavigationDto nav(String label, String url, String routeKey) {
        return ChatbotMessageResponse.NavigationDto.builder()
                .label(label).url(url).routeKey(routeKey).build();
    }

    private static String formatCurrency(BigDecimal amount) {
        if (amount == null) return "0 đ";
        return String.format("%,d đ", amount.longValue()).replace(",", ".");
    }
}
