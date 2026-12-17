package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.enums.OrderStatus;

/**
 * Chuẩn hóa nhãn trạng thái và mã đối tượng BE sang tiếng Việt thuần cho phản hồi chatbot.
 */
final class ChatbotVietnameseLabels {

    private ChatbotVietnameseLabels() {}

    static String orderStatusLabel(OrderStatus status) {
        if (status == null) {
            return "Đang cập nhật";
        }
        return switch (status) {
            case AWAITING_PAYMENT -> "Chờ thanh toán";
            case PENDING -> "Chờ xác nhận";
            case PAID -> "Đã thanh toán";
            case CONFIRMED -> "Đã xác nhận";
            case READY -> "Sẵn sàng giao";
            case SHIPPING -> "Đang giao hàng";
            case PICKED_UP -> "Đã lấy hàng";
            case DELIVERED -> "Đã giao hàng";
            case COMPLETED -> "Hoàn tất";
            case CANCELLED -> "Đã hủy";
            case FAILED -> "Giao thất bại";
            case RETURNING_TO_SHOP -> "Đang hoàn về nhà vườn";
            case RETURNED_TO_SHOP -> "Đã hoàn về nhà vườn";
            case REFUND_REQUESTED -> "Chờ hoàn tiền";
            case REFUNDED -> "Đã hoàn tiền";
        };
    }

    static String userStatusLabel(String rawStatus) {
        if (rawStatus == null || rawStatus.isBlank()) {
            return "Chưa xác định";
        }
        return switch (rawStatus.trim().toUpperCase()) {
            case "ACTIVE" -> "Đang hoạt động";
            case "PENDING" -> "Chờ duyệt hồ sơ";
            case "LOCKED" -> "Đang bị khóa";
            case "INACTIVE" -> "Tạm ngưng hoạt động";
            case "REJECTED" -> "Đã từ chối hồ sơ";
            default -> rawStatus;
        };
    }

    static String referralTargetLabel(String targetType) {
        if (targetType == null || targetType.isBlank()) {
            return "Mục tiêu";
        }
        return switch (targetType.trim().toUpperCase()) {
            case "PRODUCT" -> "Sản phẩm";
            case "COMBO", "BUILD_COMBO" -> "Combo";
            case "MYSTERY_BOX" -> "Túi mù";
            case "SHOP" -> "Nhà vườn";
            case "CAMPAIGN" -> "Chiến dịch";
            default -> "Sản phẩm";
        };
    }
}
