package com.sang.be_capnong.enums;

public enum AiIntentType {
    ASK_INFORMATION,
    SEARCH_ITEM,
    BUY_ITEM,
    SELECT_OPTION,
    CHECKOUT,
    ACCOUNT_ACTION,
    UNKNOWN,

    // ===== 12 ENHANCED CASES =====
    TRACK_ORDER,        // Case 1.1: Tra cứu đơn hàng thời gian thực
    RETURN_REQUEST,     // Case 1.2: Hướng dẫn & khiếu nại đổi trả dập úng
    CANCEL_ORDER,       // Case 1.3: Hủy đơn hàng trước khi đóng gói
    BUDGET_COMBO,       // Case 2.1: Mua combo theo ngân sách cố định
    RECIPE_SUGGESTION,  // Case 2.2: Gợi ý món ăn từ rau củ sẵn có
    MYSTERY_BOX_QA,     // Case 2.3: Hộp bí ẩn & cảnh báo dị ứng
    VOUCHER_SUGGESTION, // Case 3.1: Tìm mã giảm giá / freeship
    SHIPPING_TIPS,      // Case 3.2: Mẹo gom đơn cùng shop để tiết kiệm ship
    SAFETY_STANDARDS,   // Case 4.1: Tiêu chuẩn an toàn nông sản xấu mã
    PRESERVATION_TIPS,  // Case 4.2: Mẹo bảo quản rau củ tươi lâu
    HUMAN_HANDOVER,     // Case 5.1: Chuyển tiếp CSKH / gặp người thật
    ROLE_GUIDANCE,      // Case 5.2: Hỗ trợ Nhà vườn (Shop) & Tài xế (Shipper)

    // ===== 8 EXTENDED CASES =====
    REORDER_RECENT,        // Case 6.1: Mua lại đơn hàng cũ 1 cú chạm
    FLASH_RESCUE,          // Case 6.2: Nông sản xả gấp / flash sale cứu trợ
    MEAL_PLAN_BRIDGE,      // Case 7.1: Thực đơn bệnh lý & AI Meal Plan
    SEASONAL_CALENDAR,     // Case 7.2: Lịch mùa vụ nông sản Việt Nam
    GREEN_IMPACT,          // Case 8.1: Tra cứu Dấu chân xanh & kg giải cứu
    PAYMENT_ASSISTANCE,    // Case 9.1: Hỗ trợ thanh toán PayOS / Webhook
    WALLET_INFO,           // Case 9.2: Tra cứu ví CapNong an toàn
    UPDATE_SHIPPING_INFO,  // Case 10.1: Đổi thông tin nhận hàng khẩn cấp

    // ===== FULL-SYSTEM MULTI-ROLE & CAMPAIGN CASES =====
    OUT_OF_SCOPE,          // Câu hỏi ngoài phạm vi sàn CapNong
    CAMPAIGN_OVERVIEW,     // Chiến dịch giải cứu (Guest/Buyer xem chiến dịch, quy định thùng, ship, QR trace)
    TRACK_PRE_ORDER,       // Tra cứu đơn đặt trước chiến dịch & khiếu nại hư hỏng (Buyer)
    REFERRAL_INFO,         // Tiếp thị liên kết Affiliate (Buyer)
    SHOP_OPERATIONS,       // Vận hành cửa hàng Shop/Nhà vườn (đơn chờ, tồn kho, khiếu nại, doanh thu)
    SHOP_CAMPAIGN_OPS,     // Chiến dịch giải cứu phía Nhà vườn (kêu gọi, lô đã đăng ký, hợp đồng, đề xuất)
    SHIPPER_OPERATIONS,    // Vận hành Tài xế (nhiệm vụ hiện tại, TaskGuard, đơn sẵn sàng, hoàn trả, COD)
    SHIPPER_CAMPAIGN_OPS,  // Chiến dịch phía Tài xế (HubTrip >=300kg, nhận batch đơn Hub, POD, hoàn Hub)
    ADMIN_OPERATIONS,      // Quản trị viên tổng (hàng chờ KYC, sản phẩm, đề xuất, tranh chấp, rút tiền, COD)
    HUB_OPERATIONS,        // Admin Hub (chỉ scoped theo managedHubId)
    CAMPAIGN_ADMIN_OPS     // Admin Chiến dịch (chỉ scoped theo managedCampaignId)
}
