package com.sang.be_capnong.enums;

/**
 * 7 nhóm vai trò thực tế của người dùng khi tương tác với Chatbot CapNong.
 */
public enum ChatbotPersona {
    GUEST,
    BUYER,
    SHOP,
    SHIPPER,
    SYSTEM_ADMIN,
    HUB_ADMIN,
    CAMPAIGN_ADMIN;

    public boolean isAdminFamily() {
        return this == SYSTEM_ADMIN || this == HUB_ADMIN || this == CAMPAIGN_ADMIN;
    }

    public boolean isBuyerOrGuest() {
        return this == GUEST || this == BUYER;
    }
}
