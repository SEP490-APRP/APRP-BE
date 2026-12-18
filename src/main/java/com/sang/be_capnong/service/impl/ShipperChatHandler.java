package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.response.ChatbotMessageResponse;
import com.sang.be_capnong.entity.HubTrip;
import com.sang.be_capnong.entity.Order;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.entity.ReturnRequest;
import com.sang.be_capnong.entity.Wallet;
import com.sang.be_capnong.enums.AiResponseType;
import com.sang.be_capnong.enums.CampaignStatus;
import com.sang.be_capnong.enums.HubTripStatus;
import com.sang.be_capnong.enums.OrderStatus;
import com.sang.be_capnong.enums.PreOrderStatus;
import com.sang.be_capnong.enums.ReturnStatus;
import com.sang.be_capnong.repository.HubTripRepository;
import com.sang.be_capnong.repository.OrderRepository;
import com.sang.be_capnong.repository.PreOrderRepository;
import com.sang.be_capnong.repository.ReturnRequestRepository;
import com.sang.be_capnong.repository.WalletRepository;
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
public class ShipperChatHandler {

    private final OrderRepository orderRepository;
    private final ReturnRequestRepository returnRequestRepository;
    private final PreOrderRepository preOrderRepository;
    private final HubTripRepository hubTripRepository;
    private final WalletRepository walletRepository;

    @Transactional(readOnly = true)
    public ChatbotMessageResponse handleShipperOperations(ChatbotPersonaContext ctx, String subTopic) {
        if (ctx.getUserId() == null) {
            return ChatbotMessageResponse.text("Không xác định được tài khoản Tài xế.");
        }
        if ("PENDING".equalsIgnoreCase(ctx.getUserStatus())) {
            return buildPendingKycShipperResponse(ctx);
        }
        int shipperId = ctx.getUserId();

        List<Order> activeOrders = orderRepository.findByShipper_IdAndStatusIn(
                shipperId,
                List.of(OrderStatus.SHIPPING, OrderStatus.PICKED_UP, OrderStatus.RETURNING_TO_SHOP),
                PageRequest.of(0, 5)
        ).getContent();

        List<ReturnRequest> activeReturns = returnRequestRepository.findByShipper_IdAndStatusIn(
                shipperId, List.of(ReturnStatus.RETURN_SHIPPING, ReturnStatus.RETURN_PICKED_UP));

        List<PreOrder> activePreOrders = preOrderRepository.findByShipper_IdAndStatusIn(
                shipperId, List.of(PreOrderStatus.READY, PreOrderStatus.SHIPPING));

        List<PreOrder> unreturnedDamaged = preOrderRepository
                .findByShipper_IdAndStatusAndReturnToHubRequiredTrueAndReturnedToHubAtIsNull(shipperId, PreOrderStatus.FAILED);

        List<HubTrip> activeHubTrips = hubTripRepository.findByDriver_IdAndStatusIn(
                shipperId, List.of(HubTripStatus.ACCEPTED, HubTripStatus.ARRIVED_AT_SITE, HubTripStatus.IN_TRANSIT));

        int availableOrders = orderRepository.findByStatusAndShipperIsNull(OrderStatus.READY).size();
        long availableReturns = returnRequestRepository.findByStatusAndShipperIsNull(
                ReturnStatus.RETURN_SHIPPING, PageRequest.of(0, 1)).getTotalElements();

        Wallet wallet = walletRepository.findFirstByUser_IdAndType(shipperId, "SHIPPER").orElse(null);
        BigDecimal balance = wallet != null && wallet.getTotalBalance() != null ? wallet.getTotalBalance() : BigDecimal.ZERO;
        BigDecimal codReserved = wallet != null && wallet.getCodReserved() != null ? wallet.getCodReserved() : BigDecimal.ZERO;
        BigDecimal usableCod = balance.subtract(codReserved);

        List<String> alerts = new ArrayList<>();
        if (!"ACTIVE".equalsIgnoreCase(ctx.getUserStatus())) {
            alerts.add("Tài khoản của bạn hiện ở trạng thái: " + ChatbotVietnameseLabels.userStatusLabel(ctx.getUserStatus()) + " nên chưa thể nhận đơn.");
        }
        if (!unreturnedDamaged.isEmpty()) {
            alerts.add("Khóa nhận thêm đơn: Bạn đang còn " + unreturnedDamaged.size()
                    + " đơn chiến dịch giao thất bại do hàng hỏng chưa hoàn về Hub. Hãy mang thùng về Hub xác nhận hoàn hàng để mở khóa nhận đơn mới!");
        } else if (!activeOrders.isEmpty()) {
            alerts.add("Khóa nhận thêm đơn: Bạn đang chạy đơn thường #" + activeOrders.get(0).getOrderId() + ", cần hoàn tất trước khi nhận nhiệm vụ khác.");
        } else if (!activeReturns.isEmpty()) {
            alerts.add("Khóa nhận thêm đơn: Bạn đang thực hiện thu hồi đơn hoàn trả #" + activeReturns.get(0).getReturnId() + ".");
        } else if (!activePreOrders.isEmpty()) {
            alerts.add("Khóa nhận thêm đơn: Bạn đang giữ " + activePreOrders.size() + " đơn chiến dịch (chỉ được gom thêm đơn cùng Hub trước khi xuất phát).");
        } else if (!activeHubTrips.isEmpty()) {
            alerts.add("Bạn đang có " + activeHubTrips.size() + " chuyến xe giao Hub đang xử lý.");
        }

        if (balance.signum() < 0) {
            alerts.add("Ví shipper đang âm (" + formatCurrency(balance) + ") do còn tiền mặt COD chưa nộp về sàn — hãy nộp COD hoặc nạp PayOS để nhận thêm đơn COD.");
        }
        if (alerts.isEmpty()) {
            alerts.add("Tài khoản sẵn sàng nhận đơn! Hãy gạt trạng thái Trực tuyến trên App (heartbeat 300s) để nhận sóng điều phối 3km -> 6km -> 10km.");
        }

        List<ChatbotMessageResponse.DashboardMetricDto> metrics = List.of(
                metric("Đơn thường đang giữ", String.valueOf(activeOrders.size()), activeOrders.isEmpty() ? "normal" : "warn", "/shipper?tab=delivering", "SHIPPER_DELIVERING"),
                metric("Đơn hoàn đang giữ", String.valueOf(activeReturns.size()), activeReturns.isEmpty() ? "normal" : "warn", "/shipper?tab=delivering", "SHIPPER_DELIVERING"),
                metric("Đơn sẵn sàng nhận", availableOrders + " thường / " + availableReturns + " hoàn", "success", "/shipper?tab=new", "SHIPPER_NEW"),
                metric("Hạn mức nhận COD", formatCurrency(usableCod), usableCod.signum() < 0 ? "danger" : "success", "/shipper?tab=wallet", "WALLET")
        );

        ChatbotMessageResponse.RoleDashboardDto dashboard = ChatbotMessageResponse.RoleDashboardDto.builder()
                .persona(ctx.getPersona().name())
                .title("Trạng thái điều phối Tài xế")
                .subtitle("Phương tiện: " + safe(ctx.getVehicleLabel(), "Xe máy"))
                .badge(ctx.isHeavyVehicle() ? "Xe tải / Xe van" : "Xe máy")
                .highlights(metrics)
                .alerts(alerts)
                .actions(List.of(
                        nav("Danh sách Đơn mới", "/shipper?tab=new", "SHIPPER_NEW"),
                        nav("Đơn đang giao", "/shipper?tab=delivering", "SHIPPER_DELIVERING"),
                        nav("Đơn chiến dịch / Hub", "/shipper?tab=campaigns", "SHIPPER_CAMPAIGN_ORDERS"),
                        nav("Ví & Cọc COD", "/shipper?tab=wallet", "WALLET")
                ))
                .build();

        return ChatbotMessageResponse.builder()
                .type(AiResponseType.ROLE_DASHBOARD)
                .persona(ctx.getPersona().name())
                .message("Tình trạng nhiệm vụ hiện tại & **Khóa nhận thêm đơn** của bạn:")
                .roleDashboard(dashboard)
                .quickReplies(ctx.isHeavyVehicle()
                        ? List.of("Kiểm tra chuyến xe HubTrip đang mở và biểu phí xe tải", "Kiểm tra ví shipper, tiền cọc COD và phí sàn 3%", "Quy trình xử lý khi giao thất bại hoặc hoàn hàng")
                        : List.of("Kiểm tra đơn đặt trước chiến dịch sẵn sàng giao từ Hub", "Kiểm tra ví shipper, tiền cọc COD và phí sàn 3%", "Quy trình xử lý khi giao thất bại hoặc hoàn hàng"))
                .timestamp(LocalDateTime.now())
                .build();
    }

    @Transactional(readOnly = true)
    public ChatbotMessageResponse handleShipperCampaignOps(ChatbotPersonaContext ctx, String subTopic) {
        if (ctx.getUserId() == null) {
            return ChatbotMessageResponse.text("Không xác định được tài khoản Tài xế.");
        }
        if ("PENDING".equalsIgnoreCase(ctx.getUserStatus())) {
            return buildPendingKycShipperResponse(ctx);
        }
        int shipperId = ctx.getUserId();

        List<PreOrder> readyHubOrders = preOrderRepository.findByStatusAndShipperIsNullOrderByReadyAtAsc(PreOrderStatus.READY).stream()
                .filter(p -> p.getHubReceivedAt() != null
                        && (p.getFulfillmentMethod() == null || !"PICKUP".equalsIgnoreCase(p.getFulfillmentMethod())))
                .toList();
        List<PreOrder> myCampaignOrders = preOrderRepository.findByShipper_IdAndStatusIn(
                shipperId, List.of(PreOrderStatus.READY, PreOrderStatus.SHIPPING));

        List<HubTrip> openHubTrips = ctx.isHeavyVehicle()
                ? hubTripRepository.findByStatusAndCampaign_StatusInOrderByPickupDateAscTripNoAsc(
                        HubTripStatus.OPEN, List.of(CampaignStatus.THRESHOLD_MET, CampaignStatus.FULFILLING))
                : List.of();
        List<HubTrip> myHubTrips = hubTripRepository.findByDriver_IdAndStatusIn(
                shipperId, List.of(HubTripStatus.ACCEPTED, HubTripStatus.ARRIVED_AT_SITE, HubTripStatus.IN_TRANSIT));

        List<ChatbotMessageResponse.DashboardMetricDto> metrics = new ArrayList<>();
        metrics.add(metric("Đơn Hub chờ nhận giao", String.valueOf(readyHubOrders.size()), readyHubOrders.isEmpty() ? "normal" : "success", "/shipper?tab=campaigns", "SHIPPER_CAMPAIGN_ORDERS"));
        metrics.add(metric("Đơn chiến dịch đang giữ", String.valueOf(myCampaignOrders.size()), myCampaignOrders.isEmpty() ? "normal" : "warn", "/shipper?tab=campaigns", "SHIPPER_CAMPAIGN_ORDERS"));
        if (ctx.isHeavyVehicle()) {
            metrics.add(metric("Chuyến xe giao Hub đang mở", String.valueOf(openHubTrips.size()), openHubTrips.isEmpty() ? "normal" : "success", "/shipper?tab=campaigns", "SHIPPER_CAMPAIGN_ORDERS"));
            metrics.add(metric("Chuyến xe Hub đang nhận", String.valueOf(myHubTrips.size()), myHubTrips.isEmpty() ? "normal" : "warn", "/shipper?tab=campaign-map", "SHIPPER_CAMPAIGN_MAP"));
        }

        List<String> alerts = new ArrayList<>();
        if (ctx.isHeavyVehicle()) {
            alerts.add("Xe của bạn (" + ctx.getVehicleLabel() + ") đủ tải trọng >= 300kg để nhận **HubTrip** (từ điểm tập kết -> các Hub).");
            alerts.add("Biểu phí HubTrip 3 hạng: <=1T (250k mở 4km + 13k/11k), <=2.5T (350k + 15k/13k), <=5T (500k + 20k/17k). Cần check-in GPS 500m tại điểm tập kết & từng Hub (chưa yêu cầu ký quỹ đầu chuyến).");
        } else {
            alerts.add("Xe máy (< 300kg) chuyên giao **chặng cuối từ Hub -> Người mua** (có thể gom nhiều đơn cùng 1 Hub trước khi xuất phát). Chuyến xe HubTrip yêu cầu xe Van/Xe tải >= 300kg.");
        }
        alerts.add("Khi giao đơn chiến dịch: kiểm tra số thùng, thu hộ phần còn lại (COD), chụp ảnh POD trong bán kính 500m. Nếu hàng hỏng giao thất bại phải trả thùng về Hub.");

        ChatbotMessageResponse.RoleDashboardDto dashboard = ChatbotMessageResponse.RoleDashboardDto.builder()
                .persona(ctx.getPersona().name())
                .title("Vận chuyển Chiến dịch giải cứu")
                .subtitle(ctx.isHeavyVehicle() ? "Chuyến xe giao Hub & Giao chặng cuối" : "Giao đơn chiến dịch từ Hub")
                .badge(ctx.isHeavyVehicle() ? "Xe tải & Giao chặng cuối" : "Giao chặng cuối")
                .highlights(metrics)
                .alerts(alerts)
                .actions(List.of(
                        nav("Mở Đơn & Chuyến Chiến dịch", "/shipper?tab=campaigns", "SHIPPER_CAMPAIGN_ORDERS"),
                        nav("Bản đồ Chiến dịch", "/shipper?tab=campaign-map", "SHIPPER_CAMPAIGN_MAP")
                ))
                .build();

        return ChatbotMessageResponse.builder()
                .type(AiResponseType.ROLE_DASHBOARD)
                .persona(ctx.getPersona().name())
                .message("Thông tin **Chiến dịch giải cứu** phù hợp với loại xe của bạn:")
                .roleDashboard(dashboard)
                .quickReplies(List.of(
                        "Kiểm tra nhiệm vụ hiện tại và đơn sẵn sàng nhận",
                        "Kiểm tra ví shipper, tiền cọc COD và phí sàn 3%",
                        "Tại sao tài khoản shipper của tôi bị khóa hoặc chưa nhận được đơn mới?"
                ))
                .timestamp(LocalDateTime.now())
                .build();
    }

    private ChatbotMessageResponse buildPendingKycShipperResponse(ChatbotPersonaContext ctx) {
        ChatbotMessageResponse.RoleDashboardDto dashboard = ChatbotMessageResponse.RoleDashboardDto.builder()
                .persona(ctx.getPersona().name())
                .title("Hồ sơ Tài xế đang chờ duyệt KYC")
                .subtitle("Tài khoản chưa được phép nhận đơn hay chuyến HubTrip")
                .badge("CHỜ DUYỆT KYC")
                .highlights(List.of(
                        metric("Trạng thái hồ sơ", "Chờ duyệt hồ sơ", "warn", "/shipper?tab=profile", "SHIPPER_PROFILE")
                ))
                .alerts(List.of(
                        "Hồ sơ tài xế (CCCD, GPLX, giấy tờ xe) đang chờ Quản trị viên xét duyệt.",
                        "Khi tài khoản được kích hoạt hoạt động, bạn mới có thể xem đơn sẵn sàng và nhận chuyến."
                ))
                .actions(List.of(
                        nav("Xem Hồ sơ Tài xế", "/shipper?tab=profile", "SHIPPER_PROFILE")
                ))
                .build();
        return ChatbotMessageResponse.builder()
                .type(AiResponseType.ROLE_DASHBOARD)
                .persona(ctx.getPersona().name())
                .message("Tài khoản tài xế của bạn hiện đang **chờ Admin duyệt KYC**, nên danh sách đơn hàng và chuyến HubTrip chưa được mở.")
                .roleDashboard(dashboard)
                .quickReplies(List.of("Quy định cọc COD và phí sàn 3% tài xế", "Quy trình giao nhận và TaskGuard trên CapNong"))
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

    private static String safe(String v, String fallback) {
        return (v != null && !v.isBlank()) ? v : fallback;
    }

    private static String formatCurrency(BigDecimal amount) {
        if (amount == null) return "0 đ";
        return String.format("%,d đ", amount.longValue()).replace(",", ".");
    }
}
