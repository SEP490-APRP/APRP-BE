package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.request.AiDetectedIntent;
import com.sang.be_capnong.dto.response.ChatbotMessageResponse;
import com.sang.be_capnong.enums.AiIntentType;
import com.sang.be_capnong.service.ChatbotRoleOpsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ChatbotRoleOpsServiceImpl implements ChatbotRoleOpsService {

    private final BuyerCampaignChatHandler buyerCampaignChatHandler;
    private final ShopChatHandler shopChatHandler;
    private final ShipperChatHandler shipperChatHandler;
    private final AdminChatHandler adminChatHandler;

    @Override
    public ChatbotMessageResponse dispatch(AiDetectedIntent detected, ChatbotPersonaContext ctx, String rawMessage) {
        AiIntentType intent = detected.getIntent();
        String subTopic = detected.getSubTopic() != null ? detected.getSubTopic() : rawMessage;

        return switch (intent) {
            case CAMPAIGN_OVERVIEW -> buyerCampaignChatHandler.handleCampaignOverview(ctx);
            case TRACK_PRE_ORDER -> buyerCampaignChatHandler.handleTrackPreOrder(detected.getOrderId(), ctx);
            case REFERRAL_INFO -> buyerCampaignChatHandler.handleReferralInfo(ctx);
            case SHOP_OPERATIONS -> shopChatHandler.handleShopOperations(ctx, subTopic);
            case SHOP_CAMPAIGN_OPS -> shopChatHandler.handleShopCampaignOps(ctx, subTopic);
            case SHIPPER_OPERATIONS -> shipperChatHandler.handleShipperOperations(ctx, subTopic);
            case SHIPPER_CAMPAIGN_OPS -> shipperChatHandler.handleShipperCampaignOps(ctx, subTopic);
            case ADMIN_OPERATIONS -> adminChatHandler.handleSystemAdminOps(ctx, subTopic);
            case HUB_OPERATIONS -> adminChatHandler.handleHubAdminOps(ctx, subTopic);
            case CAMPAIGN_ADMIN_OPS -> adminChatHandler.handleCampaignAdminOps(ctx, subTopic);
            default -> null;
        };
    }
}
