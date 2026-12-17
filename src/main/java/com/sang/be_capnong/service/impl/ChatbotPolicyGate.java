package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.response.ChatbotMessageResponse;
import com.sang.be_capnong.enums.AiIntentType;
import com.sang.be_capnong.enums.AiResponseType;
import com.sang.be_capnong.enums.ChatbotPersona;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Cổng kiểm soát phân quyền theo 7 Persona:
 * Ngăn tuyệt đối việc user ở role này kích hoạt intent/dữ liệu của role khác.
 */
@Component
public class ChatbotPolicyGate {

    private static final Map<ChatbotPersona, Set<AiIntentType>> ALLOWED_INTENTS = new EnumMap<>(ChatbotPersona.class);

    static {
        // 1. GUEST: được xem danh mục, chiến dịch, chính sách, hỏi đăng ký đối tác;
        // Các intent cá nhân của Buyer (TRACK_ORDER, WALLET_INFO...) vẫn đi qua action để trả thẻ yêu cầu đăng nhập.
        EnumSet<AiIntentType> guestAllowed = EnumSet.of(
                AiIntentType.ASK_INFORMATION,
                AiIntentType.SEARCH_ITEM,
                AiIntentType.BUY_ITEM,
                AiIntentType.CHECKOUT,
                AiIntentType.ACCOUNT_ACTION,
                AiIntentType.UNKNOWN,
                AiIntentType.OUT_OF_SCOPE,
                AiIntentType.TRACK_ORDER,
                AiIntentType.RETURN_REQUEST,
                AiIntentType.CANCEL_ORDER,
                AiIntentType.BUDGET_COMBO,
                AiIntentType.RECIPE_SUGGESTION,
                AiIntentType.MYSTERY_BOX_QA,
                AiIntentType.VOUCHER_SUGGESTION,
                AiIntentType.SHIPPING_TIPS,
                AiIntentType.SAFETY_STANDARDS,
                AiIntentType.PRESERVATION_TIPS,
                AiIntentType.HUMAN_HANDOVER,
                AiIntentType.ROLE_GUIDANCE,
                AiIntentType.REORDER_RECENT,
                AiIntentType.FLASH_RESCUE,
                AiIntentType.MEAL_PLAN_BRIDGE,
                AiIntentType.SEASONAL_CALENDAR,
                AiIntentType.GREEN_IMPACT,
                AiIntentType.PAYMENT_ASSISTANCE,
                AiIntentType.WALLET_INFO,
                AiIntentType.UPDATE_SHIPPING_INFO,
                AiIntentType.CAMPAIGN_OVERVIEW,
                AiIntentType.TRACK_PRE_ORDER,
                AiIntentType.REFERRAL_INFO
        );
        ALLOWED_INTENTS.put(ChatbotPersona.GUEST, guestAllowed);

        // 2. BUYER: toàn bộ hành trình mua sắm, chiến dịch người mua, ví, affiliate, meal plan
        EnumSet<AiIntentType> buyerAllowed = EnumSet.copyOf(guestAllowed);
        buyerAllowed.add(AiIntentType.SELECT_OPTION);
        ALLOWED_INTENTS.put(ChatbotPersona.BUYER, buyerAllowed);

        // 3. SHOP: vận hành cửa hàng, chiến dịch nhà vườn, ví shop, hướng dẫn & hỏi đáp chung
        ALLOWED_INTENTS.put(ChatbotPersona.SHOP, EnumSet.of(
                AiIntentType.ASK_INFORMATION,
                AiIntentType.UNKNOWN,
                AiIntentType.OUT_OF_SCOPE,
                AiIntentType.SHOP_OPERATIONS,
                AiIntentType.SHOP_CAMPAIGN_OPS,
                AiIntentType.ROLE_GUIDANCE,
                AiIntentType.WALLET_INFO,
                AiIntentType.PAYMENT_ASSISTANCE,
                AiIntentType.HUMAN_HANDOVER,
                AiIntentType.SAFETY_STANDARDS,
                AiIntentType.PRESERVATION_TIPS,
                AiIntentType.SEASONAL_CALENDAR,
                AiIntentType.CAMPAIGN_OVERVIEW
        ));

        // 4. SHIPPER: điều phối giao nhận, HubTrip/PreOrder chiến dịch, TaskGuard, ví COD
        ALLOWED_INTENTS.put(ChatbotPersona.SHIPPER, EnumSet.of(
                AiIntentType.ASK_INFORMATION,
                AiIntentType.UNKNOWN,
                AiIntentType.OUT_OF_SCOPE,
                AiIntentType.SHIPPER_OPERATIONS,
                AiIntentType.SHIPPER_CAMPAIGN_OPS,
                AiIntentType.ROLE_GUIDANCE,
                AiIntentType.WALLET_INFO,
                AiIntentType.PAYMENT_ASSISTANCE,
                AiIntentType.HUMAN_HANDOVER
        ));

        // 5. SYSTEM_ADMIN: toàn quyền vận hành quản trị sàn
        ALLOWED_INTENTS.put(ChatbotPersona.SYSTEM_ADMIN, EnumSet.of(
                AiIntentType.ASK_INFORMATION,
                AiIntentType.UNKNOWN,
                AiIntentType.OUT_OF_SCOPE,
                AiIntentType.ADMIN_OPERATIONS,
                AiIntentType.HUB_OPERATIONS,
                AiIntentType.CAMPAIGN_ADMIN_OPS,
                AiIntentType.CAMPAIGN_OVERVIEW,
                AiIntentType.ROLE_GUIDANCE,
                AiIntentType.WALLET_INFO,
                AiIntentType.HUMAN_HANDOVER,
                AiIntentType.SAFETY_STANDARDS
        ));

        // 6. HUB_ADMIN: chỉ trong phạm vi Hub được phân công
        ALLOWED_INTENTS.put(ChatbotPersona.HUB_ADMIN, EnumSet.of(
                AiIntentType.ASK_INFORMATION,
                AiIntentType.UNKNOWN,
                AiIntentType.OUT_OF_SCOPE,
                AiIntentType.HUB_OPERATIONS,
                AiIntentType.ROLE_GUIDANCE,
                AiIntentType.HUMAN_HANDOVER
        ));

        // 7. CAMPAIGN_ADMIN: chỉ trong phạm vi Chiến dịch được phân công
        ALLOWED_INTENTS.put(ChatbotPersona.CAMPAIGN_ADMIN, EnumSet.of(
                AiIntentType.ASK_INFORMATION,
                AiIntentType.UNKNOWN,
                AiIntentType.OUT_OF_SCOPE,
                AiIntentType.CAMPAIGN_ADMIN_OPS,
                AiIntentType.ROLE_GUIDANCE,
                AiIntentType.HUMAN_HANDOVER
        ));
    }

    public boolean isAllowed(ChatbotPersona persona, AiIntentType intent) {
        if (persona == null || intent == null) {
            return false;
        }
        return ALLOWED_INTENTS.getOrDefault(persona, Set.of()).contains(intent);
    }

    public Optional<ChatbotMessageResponse> check(ChatbotPersonaContext ctx, AiIntentType intent, List<String> fallbackQuickReplies) {
        ChatbotPersona persona = ctx != null ? ctx.getPersona() : ChatbotPersona.GUEST;
        if (isAllowed(persona, intent)) {
            return Optional.empty();
        }
        return Optional.of(buildBoundaryRefusal(ctx, intent, fallbackQuickReplies));
    }

    public ChatbotMessageResponse buildOutOfScopeResponse(ChatbotPersonaContext ctx, List<String> quickReplies) {
        String scopeNote = switch (ctx.getPersona()) {
            case GUEST, BUYER -> "nông sản sạch, chiến dịch giải cứu, đơn hàng, ví và kế hoạch ăn uống trên CapNong";
            case SHOP -> "quản lý đơn hàng, kho sản phẩm, chiến dịch nhà vườn và ví doanh thu trên CapNong";
            case SHIPPER -> "đơn giao nhận, chuyến xe HubTrip, ví COD và quy trình vận chuyển trên CapNong";
            case SYSTEM_ADMIN -> "vận hành sàn, hàng chờ duyệt, chiến dịch, tranh chấp và tài chính trên CapNong";
            case HUB_ADMIN -> "vận hành điểm trung chuyển " + safe(ctx.getManagedHubName(), "được phân công") + " trên CapNong";
            case CAMPAIGN_ADMIN -> "điều phối chiến dịch " + safe(ctx.getManagedCampaignTitle(), "được phân công") + " trên CapNong";
        };

        return ChatbotMessageResponse.builder()
                .type(AiResponseType.TEXT)
                .persona(ctx.getPersona().name())
                .message("Mình là trợ lý chuyên biệt của CapNong nên không thể hỗ trợ câu hỏi ngoài phạm vi này. "
                        + "Mình có thể hỗ trợ bạn tốt nhất về " + scopeNote + " — bạn chọn thử một gợi ý bên dưới nhé!")
                .quickReplies(quickReplies)
                .timestamp(LocalDateTime.now())
                .build();
    }

    private ChatbotMessageResponse buildBoundaryRefusal(ChatbotPersonaContext ctx, AiIntentType intent, List<String> quickReplies) {
        ChatbotPersona persona = ctx.getPersona();
        String msg = switch (persona) {
            case GUEST -> "Chức năng hoặc dữ liệu này chỉ dành cho tài khoản đối tác/quản trị nội bộ đã được phân quyền, không khả dụng ở chế độ khách tham quan.";
            case BUYER -> "Tài khoản của bạn đang ở vai trò **Khách hàng**, nên không thể truy cập dữ liệu vận hành nội bộ của Nhà vườn, Tài xế hoặc Quản trị viên.";
            case SHOP -> "Bạn đang sử dụng **Trợ lý Nhà Vườn**. Để mua sắm hoặc sử dụng tính năng của Khách hàng / Tài xế / Quản trị viên, vui lòng đăng nhập đúng loại tài khoản tương ứng.";
            case SHIPPER -> "Bạn đang sử dụng **Trợ lý Tài Xế**. Trợ lý này chỉ hỗ trợ nghiệp vụ giao nhận, chuyến xe giao Hub và ví thu hộ (COD) của tài xế.";
            case SYSTEM_ADMIN -> "Bạn đang ở **Trợ lý Quản Trị Tổng**. Chức năng giỏ hàng/mua sắm cá nhân hoặc thao tác riêng của Nhà vườn/Tài xế không thuộc phạm vi quản trị viên.";
            case HUB_ADMIN -> {
                String hubName = safe(ctx.getManagedHubName(), "được phân công");
                if (intent == AiIntentType.ADMIN_OPERATIONS || intent == AiIntentType.CAMPAIGN_ADMIN_OPS || intent == AiIntentType.WALLET_INFO) {
                    yield "Tài khoản **Quản lý Hub** chỉ được phép xem và xử lý dữ liệu trong phạm vi **Điểm trung chuyển " + hubName + "**. "
                            + "Các nghiệp vụ duyệt hồ sơ đối tác, tài chính sàn, quản lý chiến dịch hoặc Hub khác thuộc thẩm quyền của **Quản trị tổng**.";
                }
                yield "Tài khoản **Quản lý Hub** chỉ hỗ trợ nghiệp vụ điều phối hàng hóa và sự cố tại **" + hubName + "**.";
            }
            case CAMPAIGN_ADMIN -> {
                String campTitle = safe(ctx.getManagedCampaignTitle(), "được phân công");
                if (intent == AiIntentType.ADMIN_OPERATIONS || intent == AiIntentType.HUB_OPERATIONS || intent == AiIntentType.WALLET_INFO) {
                    yield "Tài khoản **Điều phối chiến dịch** chỉ được phép vận hành trong phạm vi chiến dịch **" + campTitle + "**. "
                            + "Các thao tác hủy chiến dịch, duyệt khiếu nại hư hỏng, banner trang chủ, đề xuất hoặc tài chính sàn thuộc thẩm quyền **Quản trị tổng**.";
                }
                yield "Tài khoản **Điều phối chiến dịch** chỉ hỗ trợ điều phối chiến dịch **" + campTitle + "**.";
            }
        };

        return ChatbotMessageResponse.builder()
                .type(AiResponseType.TEXT)
                .persona(persona.name())
                .message(msg)
                .quickReplies(quickReplies)
                .timestamp(LocalDateTime.now())
                .build();
    }

    private static String safe(String v, String fallback) {
        return (v != null && !v.isBlank()) ? v.trim() : fallback;
    }
}
