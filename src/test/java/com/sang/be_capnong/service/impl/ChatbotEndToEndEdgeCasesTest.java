package com.sang.be_capnong.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sang.be_capnong.dto.request.AiDetectedIntent;
import com.sang.be_capnong.entity.Campaign;
import com.sang.be_capnong.entity.DeliveryHub;
import com.sang.be_capnong.entity.Role;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.AiIntentType;
import com.sang.be_capnong.enums.UserStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Kiểm thử ma trận định tuyến theo 7 persona & các tình huống ngoại lệ khi fallback regex hoạt động
 * (tình huống mất kết nối LLM / hết quota).
 */
class ChatbotEndToEndEdgeCasesTest {

    private final GeminiChatbotAiClient aiClient = new GeminiChatbotAiClient(
            "", "gemini-flash-lite-latest", new ObjectMapper(), new MockEnvironment());
    private final ChatbotPersonaResolver resolver = new ChatbotPersonaResolver();

    private static User userWithRole(String role) {
        Role r = new Role();
        r.setName(role);
        return User.builder().id(99).fullName("Tester").status(UserStatus.ACTIVE).role(r).build();
    }

    @Test
    @DisplayName("Fallback regex theo vai trò: cùng hỏi 'đơn hàng' nhưng Shop/Shipper/Hub/Campaign Admin đi đúng luồng")
    void roleAwareFallbackRouting() {
        ChatbotPersonaContext buyerCtx = resolver.resolve(userWithRole("BUYER"));
        ChatbotPersonaContext shopCtx = resolver.resolve(userWithRole("SHOP"));
        ChatbotPersonaContext shipperCtx = resolver.resolve(userWithRole("SHIPPER"));

        User hubAdmin = userWithRole("ADMIN");
        DeliveryHub hub = new DeliveryHub();
        hub.setHubId(2);
        hub.setName("Hub Bình Thạnh");
        hubAdmin.setManagedHub(hub);
        ChatbotPersonaContext hubCtx = resolver.resolve(hubAdmin);

        User campAdmin = userWithRole("ADMIN");
        Campaign camp = new Campaign();
        camp.setCampaignId(7);
        camp.setTitle("Giải cứu bưởi");
        campAdmin.setManagedCampaign(camp);
        ChatbotPersonaContext campCtx = resolver.resolve(campAdmin);

        ChatbotPersonaContext sysCtx = resolver.resolve(userWithRole("ADMIN"));

        AiDetectedIntent buyerCamp = aiClient.detectIntent("Chiến dịch giải cứu nào đang mở?", buyerCtx, List.of(), "/");
        assertEquals(AiIntentType.CAMPAIGN_OVERVIEW, buyerCamp.getIntent());

        AiDetectedIntent buyerPreOrder = aiClient.detectIntent("Kiểm tra đơn đặt trước chiến dịch của tôi", buyerCtx, List.of(), "/");
        assertEquals(AiIntentType.TRACK_PRE_ORDER, buyerPreOrder.getIntent());

        AiDetectedIntent shopOrder = aiClient.detectIntent("Kiểm tra đơn hàng của shop hôm nay", shopCtx, List.of(), "/shop");
        assertEquals(AiIntentType.SHOP_OPERATIONS, shopOrder.getIntent());

        AiDetectedIntent shopCamp = aiClient.detectIntent("Kiểm tra các lô chiến dịch đang kêu gọi", shopCtx, List.of(), "/shop?tab=campaigns");
        assertEquals(AiIntentType.SHOP_CAMPAIGN_OPS, shopCamp.getIntent());

        AiDetectedIntent shipperGuard = aiClient.detectIntent("Tại sao tôi bị khóa nhận đơn?", shipperCtx, List.of(), "/shipper");
        assertEquals(AiIntentType.SHIPPER_OPERATIONS, shipperGuard.getIntent());

        AiDetectedIntent shipperHubTrip = aiClient.detectIntent("Kiểm tra chuyến xe HubTrip đang mở", shipperCtx, List.of(), "/shipper/campaign-orders");
        assertEquals(AiIntentType.SHIPPER_CAMPAIGN_OPS, shipperHubTrip.getIntent());

        AiDetectedIntent sysQueue = aiClient.detectIntent("Tổng hợp hàng chờ duyệt hôm nay", sysCtx, List.of(), "/admin/overview");
        assertEquals(AiIntentType.ADMIN_OPERATIONS, sysQueue.getIntent());

        AiDetectedIntent hubTrips = aiClient.detectIntent("Có chuyến xe nào đang tới Hub không?", hubCtx, List.of(), "/admin/hubs");
        assertEquals(AiIntentType.HUB_OPERATIONS, hubTrips.getIntent());

        AiDetectedIntent campShortfall = aiClient.detectIntent("Hướng dẫn xử lý hụt sản lượng shortfall", campCtx, List.of(), "/admin/campaigns");
        assertEquals(AiIntentType.CAMPAIGN_ADMIN_OPS, campShortfall.getIntent());

        AiDetectedIntent offTopic = aiClient.detectIntent("Giải phương trình bậc 2 giúp tôi", buyerCtx, List.of(), "/");
        assertEquals(AiIntentType.OUT_OF_SCOPE, offTopic.getIntent());
    }
}
