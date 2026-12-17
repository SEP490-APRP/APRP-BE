package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.response.ChatbotConfigResponse;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.ChatbotPersona;
import com.sang.be_capnong.enums.VehicleType;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class ChatbotPersonaResolver {

    public ChatbotPersonaContext resolve(User user) {
        if (user == null) {
            return ChatbotPersonaContext.guest();
        }

        String roleName = user.getRole() != null && user.getRole().getName() != null
                ? user.getRole().getName().trim().toUpperCase()
                : "BUYER";

        String status = user.getStatus() != null ? user.getStatus().name() : "ACTIVE";
        ChatbotPersona persona;

        if ("ADMIN".equals(roleName)) {
            if (user.getManagedHub() != null) {
                persona = ChatbotPersona.HUB_ADMIN;
            } else if (user.getManagedCampaign() != null) {
                persona = ChatbotPersona.CAMPAIGN_ADMIN;
            } else if ("ACTIVE".equalsIgnoreCase(status)) {
                persona = ChatbotPersona.SYSTEM_ADMIN;
            } else {
                // Admin con tự do chưa được gán mục tiêu (LOCKED/INACTIVE) không được xếp là SYSTEM_ADMIN
                persona = ChatbotPersona.GUEST;
            }
        } else if ("SHOP".equals(roleName)) {
            persona = ChatbotPersona.SHOP;
        } else if ("SHIPPER".equals(roleName)) {
            persona = ChatbotPersona.SHIPPER;
        } else {
            persona = ChatbotPersona.BUYER;
        }

        VehicleType parsedVehicle = VehicleType.parse(user.getVehicleType());
        int capacityKg = VehicleType.capacityKgOf(user.getVehicleType());
        boolean heavyVehicle = persona == ChatbotPersona.SHIPPER && capacityKg >= 300;
        String vehicleLabel = parsedVehicle != null ? parsedVehicle.getLabel()
                : (persona == ChatbotPersona.SHIPPER ? VehicleType.MOTORBIKE.getLabel() : null);

        return ChatbotPersonaContext.builder()
                .persona(persona)
                .userId(user.getId())
                .fullName(user.getFullName())
                .userStatus(status)
                .vehicleType(parsedVehicle != null ? parsedVehicle.name() : (persona == ChatbotPersona.SHIPPER ? VehicleType.MOTORBIKE.name() : null))
                .vehicleLabel(vehicleLabel)
                .heavyVehicle(heavyVehicle)
                .managedHubId(user.getManagedHub() != null ? user.getManagedHub().getHubId() : null)
                .managedHubName(user.getManagedHub() != null ? user.getManagedHub().getName() : null)
                .managedCampaignId(user.getManagedCampaign() != null ? user.getManagedCampaign().getCampaignId() : null)
                .managedCampaignTitle(user.getManagedCampaign() != null ? user.getManagedCampaign().getTitle() : null)
                .build();
    }

    public ChatbotConfigResponse buildConfig(ChatbotPersonaContext ctx) {
        if (ctx == null) {
            ctx = ChatbotPersonaContext.guest();
        }
        return switch (ctx.getPersona()) {
            case GUEST -> ChatbotConfigResponse.builder()
                    .persona(ChatbotPersona.GUEST.name())
                    .assistantTitle("Trợ Lý CapNong")
                    .assistantSubtitle("Khám phá nông sản sạch & Chiến dịch giải cứu")
                    .roleBadge("Khách tham quan")
                    .welcomeMessage("Xin chào! Mình là **Trợ lý CapNong**. Mình có thể giúp bạn tìm nông sản tươi sạch, xem các **Chiến dịch giải cứu đang mở**, chính sách đổi trả 24h hoặc hướng dẫn đăng ký làm Nhà vườn / Tài xế.")
                    .inputPlaceholder("Hỏi về nông sản, chiến dịch giải cứu, hoặc đăng ký đối tác...")
                    .suggestions(guestSuggestions())
                    .build();
            case BUYER -> ChatbotConfigResponse.builder()
                    .persona(ChatbotPersona.BUYER.name())
                    .assistantTitle("Trợ Lý Đi Chợ CapNong")
                    .assistantSubtitle("Nông sản sạch, Chiến dịch & Đơn hàng 24/7")
                    .roleBadge("Khách hàng")
                    .welcomeMessage("Chào " + safeName(ctx.getFullName(), "bạn") + "! Mình sẵn sàng hỗ trợ bạn săn nông sản giải cứu, đặt trước **Chiến dịch**, tra cứu đơn hàng, ví CapNong, hoa hồng tiếp thị liên kết hay tư vấn thực đơn theo hồ sơ sức khỏe.")
                    .inputPlaceholder("Tìm nông sản, tra đơn #123, xem chiến dịch, ví hoặc thực đơn...")
                    .suggestions(buyerSuggestions())
                    .build();
            case SHOP -> ChatbotConfigResponse.builder()
                    .persona(ChatbotPersona.SHOP.name())
                    .assistantTitle("Trợ Lý Nhà Vườn CapNong")
                    .assistantSubtitle("Quản lý đơn, Kho hàng & Chiến dịch giải cứu")
                    .roleBadge("Nhà vườn")
                    .welcomeMessage("Chào nhà vườn " + safeName(ctx.getFullName(), "đối tác") + "! Mình giúp bạn kiểm tra việc cần xử lý hôm nay, theo dõi **lô đăng ký & hợp đồng chiến dịch**, khiếu nại hoàn trả, sản phẩm và ví doanh thu.")
                    .inputPlaceholder("Hỏi việc cần xử lý, chiến dịch kêu gọi, hợp đồng hoặc ví shop...")
                    .suggestions(shopSuggestions())
                    .build();
            case SHIPPER -> {
                String badge = ctx.getVehicleLabel() != null ? "Tài xế · " + ctx.getVehicleLabel() : "Tài xế";
                String subtitle = ctx.isHeavyVehicle()
                        ? "Chuyến xe giao Hub, Giao đơn & Thu nhập COD"
                        : "Nhận đơn, Giao hàng chiến dịch & Thu nhập COD";
                yield ChatbotConfigResponse.builder()
                        .persona(ChatbotPersona.SHIPPER.name())
                        .assistantTitle("Trợ Lý Tài Xế CapNong")
                        .assistantSubtitle(subtitle)
                        .roleBadge(badge)
                        .vehicleType(ctx.getVehicleType())
                        .welcomeMessage("Chào tài xế " + safeName(ctx.getFullName(), "bạn") + "! Mình giúp bạn kiểm tra nhiệm vụ hiện tại, lý do khóa nhận thêm đơn, đơn sẵn sàng, "
                                + (ctx.isHeavyVehicle() ? "**chuyến xe giao Hub** & biểu phí xe tải, " : "lô đơn chiến dịch tại Hub, ")
                                + "cọc COD và quy trình xử lý sự cố giao nhận.")
                        .inputPlaceholder("Hỏi đơn hiện tại, chuyến xe Hub, ví COD hoặc quy trình giao hàng...")
                        .suggestions(shipperSuggestions(ctx.isHeavyVehicle()))
                        .build();
            }
            case SYSTEM_ADMIN -> ChatbotConfigResponse.builder()
                    .persona(ChatbotPersona.SYSTEM_ADMIN.name())
                    .assistantTitle("Trợ Lý Vận Hành Admin")
                    .assistantSubtitle("Hàng chờ duyệt, Chiến dịch & Tài chính sàn")
                    .roleBadge("Quản trị tổng")
                    .welcomeMessage("Chào Admin! Mình giúp bạn tổng hợp nhanh **hàng chờ duyệt** (KYC, sản phẩm, đề xuất chiến dịch, tranh chấp, rút tiền, COD), tình trạng các chiến dịch và hướng dẫn quy trình vận hành sàn.")
                    .inputPlaceholder("Hỏi hàng chờ duyệt hôm nay, chiến dịch, tranh chấp hoặc đối soát...")
                    .suggestions(systemAdminSuggestions())
                    .build();
            case HUB_ADMIN -> {
                String hubName = safeName(ctx.getManagedHubName(), "Điểm trung chuyển");
                yield ChatbotConfigResponse.builder()
                        .persona(ChatbotPersona.HUB_ADMIN.name())
                        .assistantTitle("Trợ Lý Điểm Trung Chuyển")
                        .assistantSubtitle("Điều phối kho Hub: " + hubName)
                        .roleBadge("Quản lý Hub")
                        .scopedEntityName(hubName)
                        .welcomeMessage("Chào quản lý **" + hubName + "**! Mình chỉ truy xuất dữ liệu trong phạm vi Hub của bạn: chuyến xe sắp tới, thùng hàng chờ nhận, sự cố cần đối chất, hoàn hàng thất bại và khiếu nại hư hỏng tại Hub.")
                        .inputPlaceholder("Hỏi tình hình thùng hàng, xe sắp tới Hub hoặc quy trình quét QR...")
                        .suggestions(hubAdminSuggestions())
                        .build();
            }
            case CAMPAIGN_ADMIN -> {
                String campTitle = safeName(ctx.getManagedCampaignTitle(), "Chiến dịch được giao");
                yield ChatbotConfigResponse.builder()
                        .persona(ChatbotPersona.CAMPAIGN_ADMIN.name())
                        .assistantTitle("Trợ Lý Điều Phối Chiến Dịch")
                        .assistantSubtitle("Phạm vi: " + campTitle)
                        .roleBadge("Điều phối chiến dịch")
                        .scopedEntityName(campTitle)
                        .welcomeMessage("Chào điều phối viên chiến dịch **" + campTitle + "**! Mình hỗ trợ kiểm tra tiến độ kg, lô nhà vườn, cân đo đầu vào, xử lý hụt sản lượng, chuyến xe giao Hub và giao chặng cuối trong đúng chiến dịch này.")
                        .inputPlaceholder("Hỏi tiến độ chiến dịch, lô nhà vườn, hụt sản lượng hoặc chuyến xe Hub...")
                        .suggestions(campaignAdminSuggestions())
                        .build();
            }
        };
    }

    public List<String> defaultQuickReplies(ChatbotPersonaContext ctx) {
        return buildConfig(ctx).getSuggestions().stream()
                .map(ChatbotConfigResponse.SuggestionItem::getPrompt)
                .limit(3)
                .toList();
    }

    private static String safeName(String value, String fallback) {
        return (value != null && !value.isBlank()) ? value.trim() : fallback;
    }

    private static ChatbotConfigResponse.SuggestionItem item(String id, String label, String prompt, String category) {
        return ChatbotConfigResponse.SuggestionItem.builder()
                .id(id).label(label).prompt(prompt).category(category).build();
    }

    private static List<ChatbotConfigResponse.SuggestionItem> guestSuggestions() {
        return List.of(
                item("g_camp", "🔥 Chiến dịch giải cứu đang mở", "Chiến dịch giải cứu nào đang mở?", "campaign"),
                item("g_flash", "🥬 Nông sản giảm giá hôm nay", "Hôm nay có nông sản nào đang giảm giá giải cứu?", "shopping"),
                item("g_camp_rule", "📦 Cách đặt trước & Phí ship chiến dịch", "Quy định đặt cọc, thùng kg và phí ship chiến dịch thế nào?", "campaign"),
                item("g_combo", "🎁 Túi mù & Combo tiết kiệm", "Tìm hiểu về túi mù nông sản", "shopping"),
                item("g_partner", "🧑‍🌾 Đăng ký Nhà vườn / Tài xế", "Làm sao để đăng ký mở gian hàng hoặc làm tài xế CapNong?", "guide"),
                item("g_return", "🛡️ Chính sách đổi trả 24h", "Chính sách đổi trả hoàn tiền trong 24h như thế nào?", "policy")
        );
    }

    private static List<ChatbotConfigResponse.SuggestionItem> buyerSuggestions() {
        return List.of(
                item("b_camp", "🔥 Chiến dịch giải cứu đang mở", "Chiến dịch giải cứu nào đang mở?", "campaign"),
                item("b_pre", "📦 Đơn đặt trước chiến dịch", "Kiểm tra đơn đặt trước chiến dịch của tôi", "campaign"),
                item("b_order", "🛵 Tra cứu đơn hàng thường", "Kiểm tra đơn hàng của tôi", "order"),
                item("b_wallet", "💰 Ví & Tiếp thị liên kết", "Kiểm tra số dư ví CapNong và hoa hồng tiếp thị liên kết", "finance"),
                item("b_voucher", "🎟️ Săn mã giảm giá / Freeship", "Hôm nay có mã giảm giá hay freeship nào không?", "shopping"),
                item("b_meal", "🥗 Tư vấn theo hồ sơ sức khỏe", "Tư vấn thực đơn theo hồ sơ sức khỏe của tôi", "health"),
                item("b_flash", "⚡ Giải cứu giờ chót", "Có nông sản nào đang giảm giá sốc hôm nay không?", "shopping"),
                item("b_return", "🔄 Đổi trả & Khiếu nại", "Hướng dẫn đổi trả hàng bị dập hỏng", "policy")
        );
    }

    private static List<ChatbotConfigResponse.SuggestionItem> shopSuggestions() {
        return List.of(
                item("s_todo", "📋 Việc cần xử lý hôm nay", "Tóm tắt việc nhà vườn cần xử lý hôm nay", "ops"),
                item("s_camp", "🌾 Chiến dịch kêu gọi & Lô của tôi", "Kiểm tra chiến dịch đang kêu gọi và các lô của tôi", "campaign"),
                item("s_contract", "✍️ Hợp đồng chờ ký & Đề xuất", "Quy trình ký hợp đồng chiến dịch và đề xuất chiến dịch mới", "campaign"),
                item("s_wallet", "💰 Ví nhà vườn & Chiết khấu", "Kiểm tra ví nhà vườn và quy định chiết khấu sàn", "finance"),
                item("s_dispute", "⚖️ Khiếu nại hoàn trả", "Hướng dẫn xử lý khiếu nại hoàn trả từ khách", "ops"),
                item("s_ai", "📦 Tạo Combo, Túi Mù & Mô tả AI", "Hướng dẫn tạo combo, túi mù và dùng AI viết mô tả sản phẩm", "guide")
        );
    }

    private static List<ChatbotConfigResponse.SuggestionItem> shipperSuggestions(boolean heavyVehicle) {
        List<ChatbotConfigResponse.SuggestionItem> list = new ArrayList<>();
        list.add(item("d_todo", "🛵 Nhiệm vụ & Đơn sẵn sàng", "Kiểm tra nhiệm vụ hiện tại và đơn sẵn sàng nhận", "ops"));
        if (heavyVehicle) {
            list.add(item("d_hubtrip", "🚚 Chuyến xe Hub & Biểu phí", "Kiểm tra chuyến xe giao Hub đang mở và biểu phí xe tải", "campaign"));
        }
        list.add(item("d_camp", "📦 Giao đơn chiến dịch từ Hub", "Kiểm tra đơn đặt trước chiến dịch sẵn sàng giao từ Hub", "campaign"));
        list.add(item("d_guard", "🔒 Tại sao không nhận được đơn mới?", "Tại sao tài khoản shipper của tôi bị khóa hoặc chưa nhận được đơn mới?", "ops"));
        list.add(item("d_wallet", "💰 Ví tài xế, cọc COD & Phí 3%", "Kiểm tra ví shipper, tiền cọc COD và phí sàn 3%", "finance"));
        list.add(item("d_fail", "↩️ Giao thất bại & Hoàn hàng", "Quy trình xử lý khi giao thất bại hoặc hoàn hàng về shop/hub", "guide"));
        return list;
    }

    private static List<ChatbotConfigResponse.SuggestionItem> systemAdminSuggestions() {
        return List.of(
                item("a_queue", "📊 Hàng chờ duyệt hôm nay", "Tổng hợp hàng chờ duyệt hôm nay của toàn hệ thống", "ops"),
                item("a_camp", "🌾 Tình trạng các chiến dịch", "Tình trạng các chiến dịch giải cứu đang hoạt động", "campaign"),
                item("a_dispute", "⚖️ Tranh chấp & Khiếu nại", "Kiểm tra tranh chấp hoàn trả và khiếu nại hư hỏng chờ xử lý", "ops"),
                item("a_finance", "💳 Rút tiền & Đối soát COD", "Kiểm tra yêu cầu rút tiền và đơn COD chờ đối soát", "finance"),
                item("a_subadmin", "🏢 Phân quyền quản trị con", "Hướng dẫn phân quyền Quản lý Hub và Điều phối chiến dịch", "guide"),
                item("a_shortfall", "📉 Xử lý hụt sản lượng", "Quy trình xử lý hụt sản lượng trong chiến dịch", "campaign")
        );
    }

    private static List<ChatbotConfigResponse.SuggestionItem> hubAdminSuggestions() {
        return List.of(
                item("h_status", "📦 Tình hình đơn & thùng tại Hub", "Kiểm tra tình hình đơn hàng và sự cố tại Hub của tôi hôm nay", "ops"),
                item("h_trips", "🚚 Chuyến xe đang tới Hub", "Có chuyến xe giao Hub nào đang trên đường tới Hub không?", "ops"),
                item("h_claims", "⚠️ Sự cố & Khiếu nại tại Hub", "Kiểm tra khiếu nại hư hỏng và hàng hoàn chờ xử lý tại Hub", "ops"),
                item("h_qr", "📱 Quy trình quét QR nhận hàng", "Hướng dẫn quy trình quét QR nhận thùng từ xe tải và báo sự cố", "guide"),
                item("h_return", "↩️ Xử lý shipper hoàn hàng", "Quy trình xác nhận hoặc từ chối hàng giao thất bại shipper trả về Hub", "guide")
        );
    }

    private static List<ChatbotConfigResponse.SuggestionItem> campaignAdminSuggestions() {
        return List.of(
                item("c_status", "📈 Tiến độ chiến dịch phụ trách", "Kiểm tra tiến độ kg, lô nhà vườn và đơn đặt trước của chiến dịch", "campaign"),
                item("c_intake", "⚖️ Cân đo & Hụt sản lượng", "Hướng dẫn cân đo đầu vào và xử lý hụt sản lượng", "guide"),
                item("c_trips", "🚚 Chuyến xe giao Hub", "Kiểm tra các chuyến xe giao Hub của chiến dịch này", "campaign"),
                item("c_pack", "🏷️ Đóng gói, in tem QR & Phát đơn", "Quy trình đóng thùng, in tem QR và phát đơn cho tài xế", "guide"),
                item("c_scope", "❓ Giới hạn quyền hạn", "Những thao tác nào tôi không được làm và cần báo Quản trị tổng?", "guide")
        );
    }
}
