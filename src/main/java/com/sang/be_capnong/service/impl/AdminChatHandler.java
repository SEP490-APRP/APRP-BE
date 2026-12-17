package com.sang.be_capnong.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sang.be_capnong.dto.response.ChatbotMessageResponse;
import com.sang.be_capnong.entity.Campaign;
import com.sang.be_capnong.entity.CampaignFarmRegistration;
import com.sang.be_capnong.entity.DeliveryHub;
import com.sang.be_capnong.entity.HubTrip;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.entity.PreOrderDamageClaim;
import com.sang.be_capnong.entity.Wallet;
import com.sang.be_capnong.enums.AiResponseType;
import com.sang.be_capnong.enums.CampaignProposalStatus;
import com.sang.be_capnong.enums.CampaignStatus;
import com.sang.be_capnong.enums.ChatbotPersona;
import com.sang.be_capnong.enums.DamageClaimStatus;
import com.sang.be_capnong.enums.FarmRegistrationStatus;
import com.sang.be_capnong.enums.HubTripStatus;
import com.sang.be_capnong.enums.PreOrderStatus;
import com.sang.be_capnong.enums.ReturnStatus;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.enums.WithdrawStatus;
import com.sang.be_capnong.repository.CampaignFarmRegistrationRepository;
import com.sang.be_capnong.repository.CampaignProposalRepository;
import com.sang.be_capnong.repository.CampaignRepository;
import com.sang.be_capnong.repository.DeliveryHubRepository;
import com.sang.be_capnong.repository.HubTripRepository;
import com.sang.be_capnong.repository.OrderRepository;
import com.sang.be_capnong.repository.PreOrderDamageClaimRepository;
import com.sang.be_capnong.repository.PreOrderRepository;
import com.sang.be_capnong.repository.ProductRepository;
import com.sang.be_capnong.repository.ReturnRequestRepository;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.repository.WalletRepository;
import com.sang.be_capnong.repository.WithdrawRequestRepository;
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
public class AdminChatHandler {

    private static final ObjectMapper STOPS_MAPPER = new ObjectMapper();

    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final CampaignProposalRepository proposalRepository;
    private final CampaignRepository campaignRepository;
    private final CampaignFarmRegistrationRepository registrationRepository;
    private final PreOrderRepository preOrderRepository;
    private final PreOrderDamageClaimRepository damageClaimRepository;
    private final ReturnRequestRepository returnRequestRepository;
    private final WithdrawRequestRepository withdrawRequestRepository;
    private final OrderRepository orderRepository;
    private final WalletRepository walletRepository;
    private final DeliveryHubRepository deliveryHubRepository;
    private final HubTripRepository hubTripRepository;

    @Transactional(readOnly = true)
    public ChatbotMessageResponse handleSystemAdminOps(ChatbotPersonaContext ctx, String subTopic) {
        if (ctx.getPersona() != ChatbotPersona.SYSTEM_ADMIN) {
            return ChatbotMessageResponse.text("Tổng hợp vận hành toàn sàn chỉ dành cho Quản trị viên tổng.");
        }

        long pendingShops = userRepository.countByRole_NameAndStatus("SHOP", UserStatus.PENDING);
        long pendingShippers = userRepository.countByRole_NameAndStatus("SHIPPER", UserStatus.PENDING);
        long pendingKyc = pendingShops + pendingShippers;

        long pendingProducts = productRepository.findAll(
                ProductSpecification.filterProducts("PENDING", null, null, null),
                PageRequest.of(0, 1)
        ).getTotalElements();

        long pendingProposals = proposalRepository.findByStatusInOrderBySubmittedAtAsc(
                List.of(CampaignProposalStatus.SUBMITTED)).size();

        long activeCampaigns = campaignRepository.findByStatusInOrderByCreatedAtDesc(
                List.of(CampaignStatus.DRAFT, CampaignStatus.ACTIVE, CampaignStatus.THRESHOLD_MET, CampaignStatus.FULFILLING),
                PageRequest.of(0, 1)
        ).getTotalElements();

        long disputedReturns = returnRequestRepository.countByStatus(ReturnStatus.DISPUTED);
        long pendingDamageClaims = damageClaimRepository.countByStatus(DamageClaimStatus.PENDING);
        long pendingWithdrawals = withdrawRequestRepository.findByStatusOrderByCreatedAtAsc(WithdrawStatus.PENDING).size();
        long unsettledCod = orderRepository.findByCodCashConfirmedAtIsNotNullAndCodSettledFalseOrderByCodCashConfirmedAtAsc().size();

        Wallet platformWallet = walletRepository.findFirstByType("PLATFORM").orElse(null);
        BigDecimal platformBalance = platformWallet != null && platformWallet.getTotalBalance() != null
                ? platformWallet.getTotalBalance() : BigDecimal.ZERO;

        List<ChatbotMessageResponse.DashboardMetricDto> metrics = List.of(
                metric("KYC chờ duyệt", pendingKyc + " (" + pendingShops + " shop, " + pendingShippers + " tài xế)", pendingKyc > 0 ? "warn" : "normal", "/admin/kyc", "ADMIN_KYC"),
                metric("Sản phẩm chờ duyệt", String.valueOf(pendingProducts), pendingProducts > 0 ? "warn" : "normal", "/admin/products", "ADMIN_PRODUCTS"),
                metric("Đề xuất chiến dịch mới", String.valueOf(pendingProposals), pendingProposals > 0 ? "warn" : "normal", "/admin/campaigns?view=proposals", "ADMIN_PROPOSALS"),
                metric("Tranh chấp & Hư hỏng", disputedReturns + " tranh chấp / " + pendingDamageClaims + " hư hỏng", (disputedReturns + pendingDamageClaims) > 0 ? "danger" : "normal", "/admin/disputes", "ADMIN_DISPUTES"),
                metric("Rút tiền & Thu hộ chờ duyệt", pendingWithdrawals + " rút / " + unsettledCod + " thu hộ", (pendingWithdrawals + unsettledCod) > 0 ? "warn" : "normal", "/admin/wallet", "ADMIN_WALLET"),
                metric("Chiến dịch / Ví Sàn", activeCampaigns + " chiến dịch · " + formatCurrency(platformBalance), "success", "/admin/campaigns", "ADMIN_CAMPAIGNS")
        );

        List<String> alerts = new ArrayList<>();
        if (pendingKyc > 0) alerts.add("Có " + pendingKyc + " hồ sơ KYC (Nhà vườn / Tài xế) cần duyệt tại /admin/kyc.");
        if (disputedReturns > 0 || pendingDamageClaims > 0) {
            alerts.add("Có " + disputedReturns + " tranh chấp hoàn trả và " + pendingDamageClaims + " khiếu nại hư hỏng chiến dịch chờ phân xử.");
        }
        if (pendingProposals > 0) alerts.add("Có " + pendingProposals + " đề xuất chiến dịch từ nhà vườn đang chờ xem xét / gộp chiến dịch.");
        if (pendingWithdrawals > 0 || unsettledCod > 0) {
            alerts.add("Tài chính: " + pendingWithdrawals + " yêu cầu rút tiền chờ duyệt và " + unsettledCod + " đơn thu hộ (COD) chờ xác nhận đối soát.");
        }
        if (alerts.isEmpty()) {
            alerts.add("Tất cả hàng chờ duyệt của sàn hiện đã xử lý sạch. Bạn có thể theo dõi thêm tiến độ chiến dịch và mạng lưới Hub.");
        }

        ChatbotMessageResponse.RoleDashboardDto dashboard = ChatbotMessageResponse.RoleDashboardDto.builder()
                .persona(ctx.getPersona().name())
                .title("Tổng hợp Hàng chờ duyệt & Sàn CapNong")
                .subtitle("Số liệu trực tiếp toàn hệ thống (Chỉ xem & điều hướng)")
                .badge("Quản trị tổng")
                .highlights(metrics)
                .alerts(alerts)
                .actions(List.of(
                        nav("Duyệt KYC", "/admin/kyc", "ADMIN_KYC"),
                        nav("Duyệt Sản phẩm", "/admin/products", "ADMIN_PRODUCTS"),
                        nav("Quản lý Chiến dịch", "/admin/campaigns", "ADMIN_CAMPAIGNS"),
                        nav("Tranh chấp & Khiếu nại", "/admin/disputes", "ADMIN_DISPUTES"),
                        nav("Ví Sàn & Rút tiền", "/admin/wallet", "ADMIN_WALLET"),
                        nav("Đối soát COD", "/admin/cod", "ADMIN_COD")
                ))
                .build();

        return ChatbotMessageResponse.builder()
                .type(AiResponseType.ROLE_DASHBOARD)
                .persona(ctx.getPersona().name())
                .message("Mình đã tổng hợp nhanh các **hàng chờ cần xử lý** trên hệ thống (bạn bấm từng nút để vào thao tác duyệt trực tiếp):")
                .roleDashboard(dashboard)
                .quickReplies(List.of(
                        "Tình trạng các chiến dịch giải cứu đang hoạt động",
                        "Hướng dẫn phân quyền Quản lý Hub và Điều phối chiến dịch",
                        "Quy trình xử lý hụt sản lượng trong chiến dịch"
                ))
                .timestamp(LocalDateTime.now())
                .build();
    }

    @Transactional(readOnly = true)
    public ChatbotMessageResponse handleHubAdminOps(ChatbotPersonaContext ctx, String subTopic) {
        if (ctx.getPersona() == ChatbotPersona.SYSTEM_ADMIN) {
            List<DeliveryHub> hubs = deliveryHubRepository.findByActiveTrueOrderByNameAsc();
            List<ChatbotMessageResponse.DashboardMetricDto> metrics = hubs.stream()
                    .limit(6)
                    .map(h -> metric(h.getName(), preOrderRepository.countActiveOrdersAtHub(h.getHubId()) + " đơn chờ tại Hub", "normal", "/admin/hubs", "ADMIN_HUBS"))
                    .toList();
            return ChatbotMessageResponse.builder()
                    .type(AiResponseType.ROLE_DASHBOARD)
                    .persona(ctx.getPersona().name())
                    .message("Tổng quan các Điểm trung chuyển (Hub) đang hoạt động (" + hubs.size() + " Hub):")
                    .roleDashboard(ChatbotMessageResponse.RoleDashboardDto.builder()
                            .persona(ctx.getPersona().name())
                            .title("Mạng lưới Điểm Trung Chuyển (Hub)")
                            .subtitle("Chọn Điểm trung chuyển để điều phối hoặc gán Quản lý Hub")
                            .badge("Mạng lưới Hub")
                            .highlights(metrics)
                            .alerts(List.of("Quản trị tổng có thể tạo/sửa Hub và phân công Quản lý Hub tại mục Quản lý Điểm trung chuyển."))
                            .actions(List.of(
                                    nav("Quản lý Điểm trung chuyển", "/admin/hubs", "ADMIN_HUBS"),
                                    nav("Phân quyền Quản lý Hub", "/admin/hub-managers", "ADMIN_HUB_MANAGERS")
                            ))
                            .build())
                    .timestamp(LocalDateTime.now())
                    .build();
        }

        Integer hubId = ctx.getManagedHubId();
        if (hubId == null) {
            return ChatbotMessageResponse.text("Tài khoản chưa được gắn Điểm trung chuyển phụ trách. Vui lòng liên hệ Quản trị tổng.");
        }

        String hubName = ctx.getManagedHubName() != null ? ctx.getManagedHubName() : ("Hub #" + hubId);
        List<PreOrder> hubOrders = preOrderRepository.findByHub_HubIdAndStatusInOrderByReadyAtDescPreOrderIdAsc(
                hubId, List.of(PreOrderStatus.PROCESSING, PreOrderStatus.READY, PreOrderStatus.SHIPPING, PreOrderStatus.FAILED));

        long waitingAtHub = preOrderRepository.countActiveOrdersAtHub(hubId);
        long shippingFromHub = hubOrders.stream().filter(p -> p.getStatus() == PreOrderStatus.SHIPPING).count();
        long failedReturnWaiting = hubOrders.stream()
                .filter(p -> p.getStatus() == PreOrderStatus.FAILED
                        && Boolean.TRUE.equals(p.getReturnToHubRequired())
                        && p.getReturnedToHubAt() == null)
                .count();

        long incomingTrips = hubTripRepository.findIncomingTrackingCandidates().stream()
                .filter(t -> isIncomingTripForHub(t, hubId))
                .count();

        long pendingHubClaims = damageClaimRepository.countByPreOrder_Hub_HubIdAndStatus(hubId, DamageClaimStatus.PENDING);

        List<ChatbotMessageResponse.DashboardMetricDto> metrics = List.of(
                metric("Đơn chờ shipper tại Hub", String.valueOf(waitingAtHub), waitingAtHub > 0 ? "success" : "normal", "/admin/hubs", "ADMIN_HUBS"),
                metric("Chuyến xe đang tới Hub", String.valueOf(incomingTrips), incomingTrips > 0 ? "warn" : "normal", "/admin/hubs", "ADMIN_HUBS"),
                metric("Đang giao từ Hub", String.valueOf(shippingFromHub), "normal", "/admin/hubs", "ADMIN_HUBS"),
                metric("Hoàn hàng thất bại chờ duyệt", String.valueOf(failedReturnWaiting), failedReturnWaiting > 0 ? "danger" : "normal", "/admin/hubs", "ADMIN_HUBS"),
                metric("Khiếu nại hư hỏng tại Hub", String.valueOf(pendingHubClaims), pendingHubClaims > 0 ? "danger" : "normal", "/admin/hubs", "ADMIN_HUBS")
        );

        List<String> alerts = new ArrayList<>();
        if (incomingTrips > 0) alerts.add("Đang có " + incomingTrips + " chuyến xe giao Hub trên lộ trình tới " + hubName + ". Chuẩn bị quét QR khi xe cập bến.");
        if (failedReturnWaiting > 0) alerts.add("Có " + failedReturnWaiting + " thùng hàng giao thất bại tài xế báo hoàn về Hub cần xác nhận/từ chối.");
        if (pendingHubClaims > 0) alerts.add("Có " + pendingHubClaims + " khiếu nại hư hỏng thuộc " + hubName + " đang chờ duyệt.");
        if (alerts.isEmpty()) {
            alerts.add("Kho " + hubName + " hiện vận hành ổn định. Lưu ý: mọi thao tác nhận hàng, báo/gỡ sự cố và duyệt khiếu nại đều giới hạn trong phạm vi " + hubName + ".");
        }

        ChatbotMessageResponse.RoleDashboardDto dashboard = ChatbotMessageResponse.RoleDashboardDto.builder()
                .persona(ctx.getPersona().name())
                .title("Vận hành Kho " + hubName)
                .subtitle("Dữ liệu giới hạn nghiêm ngặt trong phạm vi Hub được phân công")
                .badge("Kho Hub #" + hubId)
                .highlights(metrics)
                .alerts(alerts)
                .actions(List.of(nav("Mở Không gian Hub " + hubName, "/admin/hubs", "ADMIN_HUBS")))
                .build();

        return ChatbotMessageResponse.builder()
                .type(AiResponseType.ROLE_DASHBOARD)
                .persona(ctx.getPersona().name())
                .message("Tình hình hàng hóa và sự cố hiện tại tại **" + hubName + "**:")
                .roleDashboard(dashboard)
                .quickReplies(List.of(
                        "Hướng dẫn quy trình quét QR nhận thùng từ xe tải và báo sự cố",
                        "Quy trình xác nhận hoặc từ chối hàng giao thất bại shipper trả về Hub",
                        "Kiểm tra khiếu nại hư hỏng và hàng hoàn chờ xử lý tại Hub"
                ))
                .timestamp(LocalDateTime.now())
                .build();
    }

    @Transactional(readOnly = true)
    public ChatbotMessageResponse handleCampaignAdminOps(ChatbotPersonaContext ctx, String subTopic) {
        if (ctx.getPersona() == ChatbotPersona.SYSTEM_ADMIN) {
            List<Campaign> active = campaignRepository.findByStatusInOrderByCreatedAtDesc(
                    List.of(CampaignStatus.DRAFT, CampaignStatus.ACTIVE, CampaignStatus.THRESHOLD_MET, CampaignStatus.FULFILLING),
                    PageRequest.of(0, 5)
            ).getContent();
            List<ChatbotMessageResponse.DashboardMetricDto> metrics = active.stream()
                    .map(c -> metric(c.getTitle(), BuyerCampaignChatHandler.campaignStatusLabel(c.getStatus())
                            + " (" + safeKg(c.getBookedVolumeKg()) + "/" + safeKg(c.getTargetVolumeKg()) + "kg)", "normal", "/admin/campaigns?id=" + c.getCampaignId(), "ADMIN_CAMPAIGNS"))
                    .toList();
            return ChatbotMessageResponse.builder()
                    .type(AiResponseType.ROLE_DASHBOARD)
                    .persona(ctx.getPersona().name())
                    .message("Tổng quan **" + active.size() + "** chiến dịch đang triển khai trên sàn:")
                    .roleDashboard(ChatbotMessageResponse.RoleDashboardDto.builder()
                            .persona(ctx.getPersona().name())
                            .title("Điều hành Chiến dịch Toàn sàn")
                            .subtitle("Quản trị tổng có toàn quyền tạo, hủy, duyệt khiếu nại & banner")
                            .badge("Chiến dịch")
                            .highlights(metrics)
                            .alerts(List.of("Bấm vào chiến dịch hoặc mở màn Quản lý Chiến dịch để cân đo, xử lý hụt sản lượng, gọi xe giao Hub và hoàn tất."))
                            .actions(List.of(nav("Mở Quản lý Chiến dịch", "/admin/campaigns", "ADMIN_CAMPAIGNS")))
                            .build())
                    .timestamp(LocalDateTime.now())
                    .build();
        }

        Integer campaignId = ctx.getManagedCampaignId();
        if (campaignId == null) {
            return ChatbotMessageResponse.text("Tài khoản chưa được gắn Chiến dịch phụ trách. Vui lòng liên hệ Quản trị tổng.");
        }

        Campaign c = campaignRepository.findById(campaignId).orElse(null);
        if (c == null) {
            return ChatbotMessageResponse.text("Không tìm thấy dữ liệu chiến dịch được phân công (#" + campaignId + ").");
        }

        List<CampaignFarmRegistration> regs = registrationRepository.findByCampaign_CampaignIdOrderByCreatedAtAsc(campaignId);
        long pendingRegs = regs.stream().filter(r -> r.getStatus() == FarmRegistrationStatus.PENDING).count();
        long awaitingSignRegs = regs.stream().filter(r -> r.getStatus() == FarmRegistrationStatus.AWAITING_SIGNATURE).count();
        long approvedRegs = regs.stream().filter(r -> r.getStatus() == FarmRegistrationStatus.APPROVED).count();

        List<PreOrder> preOrders = preOrderRepository.findByCampaign_CampaignIdOrderByCreatedAtAsc(campaignId);
        long depositPaid = preOrders.stream().filter(p -> p.getStatus() == PreOrderStatus.DEPOSIT_PAID).count();
        long processing = preOrders.stream().filter(p -> p.getStatus() == PreOrderStatus.PROCESSING).count();
        long readyOrShipping = preOrders.stream().filter(p -> p.getStatus() == PreOrderStatus.READY || p.getStatus() == PreOrderStatus.SHIPPING).count();
        long delivered = preOrders.stream().filter(p -> p.getStatus() == PreOrderStatus.DELIVERED).count();

        List<HubTrip> trips = hubTripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED);

        List<ChatbotMessageResponse.DashboardMetricDto> metrics = List.of(
                metric("Trạng thái chiến dịch", BuyerCampaignChatHandler.campaignStatusLabel(c.getStatus()), "success", "/admin/campaigns?id=" + campaignId, "ADMIN_CAMPAIGNS"),
                metric("Sản lượng đặt / mục tiêu", safeKg(c.getBookedVolumeKg()) + " / " + safeKg(c.getTargetVolumeKg()) + " kg", "normal", "/admin/campaigns?id=" + campaignId, "ADMIN_CAMPAIGNS"),
                metric("Lô nhà vườn", approvedRegs + " duyệt / " + awaitingSignRegs + " chờ ký / " + pendingRegs + " chờ duyệt", (pendingRegs + awaitingSignRegs) > 0 ? "warn" : "normal", "/admin/campaigns?id=" + campaignId, "ADMIN_CAMPAIGNS"),
                metric("Đơn đặt trước", depositPaid + " đã cọc / " + processing + " đóng gói / " + readyOrShipping + " giao / " + delivered + " xong", "normal", "/admin/campaigns?id=" + campaignId, "ADMIN_CAMPAIGNS"),
                metric("Chuyến xe giao Hub", String.valueOf(trips.size()) + " chuyến", "normal", "/admin/campaigns?id=" + campaignId, "ADMIN_CAMPAIGNS")
        );

        List<String> alerts = new ArrayList<>();
        if (pendingRegs > 0) alerts.add("Có " + pendingRegs + " lô nhà vườn đang chờ duyệt để ký Bên A.");
        if (c.getTopUpCallAt() != null && c.getTopUpClosedAt() == null) {
            alerts.add("Chiến dịch đang mở gọi bổ sung sản lượng cho phần " + safeKg(c.getTopUpKg()) + " kg.");
        }
        alerts.add("Lưu ý giới hạn quyền Điều phối chiến dịch: bạn điều hành toàn bộ quy trình lô, cân đo, bù hụt sản lượng FIFO, đóng gói tem QR và chuyến xe Hub cho chiến dịch này; các thao tác hủy chiến dịch, duyệt khiếu nại hư hỏng, banner trang chủ thuộc quyền Quản trị tổng.");

        ChatbotMessageResponse.RoleDashboardDto dashboard = ChatbotMessageResponse.RoleDashboardDto.builder()
                .persona(ctx.getPersona().name())
                .title("Điều phối: " + c.getTitle())
                .subtitle("Dữ liệu giới hạn nghiêm ngặt trong chiến dịch #" + campaignId)
                .badge("Chiến dịch #" + campaignId)
                .highlights(metrics)
                .alerts(alerts)
                .actions(List.of(nav("Mở Bảng điều phối Chiến dịch", "/admin/campaigns?id=" + campaignId, "ADMIN_CAMPAIGNS")))
                .build();

        return ChatbotMessageResponse.builder()
                .type(AiResponseType.ROLE_DASHBOARD)
                .persona(ctx.getPersona().name())
                .message("Tình hình vận hành chiến dịch **" + c.getTitle() + "** mà bạn phụ trách:")
                .roleDashboard(dashboard)
                .quickReplies(List.of(
                        "Hướng dẫn cân đo đầu vào và xử lý hụt sản lượng trong chiến dịch",
                        "Quy trình đóng thùng, in tem QR và phát đơn cho tài xế",
                        "Những thao tác nào tôi không được làm và cần báo Quản trị tổng?"
                ))
                .timestamp(LocalDateTime.now())
                .build();
    }

    private boolean isIncomingTripForHub(HubTrip trip, int hubId) {
        if (trip == null || trip.getStopsJson() == null || trip.getStopsJson().isBlank()) {
            return false;
        }
        if (trip.getStatus() == HubTripStatus.ACCEPTED && !trip.isConfirmed()) {
            return false;
        }
        try {
            JsonNode stops = STOPS_MAPPER.readTree(trip.getStopsJson());
            if (!stops.isArray()) {
                return false;
            }
            for (JsonNode stop : stops) {
                JsonNode hubIdNode = stop.get("hubId");
                if (hubIdNode == null || !hubIdNode.canConvertToInt() || hubIdNode.asInt() != hubId) {
                    continue;
                }
                if (trip.getStatus() == HubTripStatus.DELIVERED && isHubStopConfirmed(stop)) {
                    return false;
                }
                return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isHubStopConfirmed(JsonNode stop) {
        if (stop == null) return true;
        if (stop.path("confirmed").asBoolean(false)) return true;
        JsonNode orderIdsNode = stop.get("orderIds");
        if (orderIdsNode == null || !orderIdsNode.isArray() || orderIdsNode.isEmpty()) {
            return true;
        }
        List<Integer> orderIds = new ArrayList<>();
        for (JsonNode n : orderIdsNode) {
            if (n.canConvertToInt()) {
                orderIds.add(n.asInt());
            }
        }
        if (orderIds.isEmpty()) return true;
        return preOrderRepository.findAllById(orderIds).stream()
                .allMatch(p -> p.getHubReceivedAt() != null || p.getStatus() == PreOrderStatus.CANCELLED);
    }

    private static ChatbotMessageResponse.DashboardMetricDto metric(String label, String value, String tone, String url, String routeKey) {
        return ChatbotMessageResponse.DashboardMetricDto.builder()
                .label(label).value(value).tone(tone).url(url).routeKey(routeKey).build();
    }

    private static ChatbotMessageResponse.NavigationDto nav(String label, String url, String routeKey) {
        return ChatbotMessageResponse.NavigationDto.builder()
                .label(label).url(url).routeKey(routeKey).build();
    }

    private static String safeKg(BigDecimal kg) {
        return kg != null ? kg.stripTrailingZeros().toPlainString() : "0";
    }

    private static String formatCurrency(BigDecimal amount) {
        if (amount == null) return "0 đ";
        return String.format("%,d đ", amount.longValue()).replace(",", ".");
    }
}
