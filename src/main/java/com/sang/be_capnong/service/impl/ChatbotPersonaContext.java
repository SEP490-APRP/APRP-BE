package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.enums.ChatbotPersona;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class ChatbotPersonaContext {
    ChatbotPersona persona;
    Integer userId;
    String fullName;
    String userStatus;
    String vehicleType;
    String vehicleLabel;
    boolean heavyVehicle;
    Integer managedHubId;
    String managedHubName;
    Integer managedCampaignId;
    String managedCampaignTitle;

    public static ChatbotPersonaContext guest() {
        return ChatbotPersonaContext.builder()
                .persona(ChatbotPersona.GUEST)
                .build();
    }

    public boolean isSubAdmin() {
        return persona == ChatbotPersona.HUB_ADMIN || persona == ChatbotPersona.CAMPAIGN_ADMIN;
    }
}
