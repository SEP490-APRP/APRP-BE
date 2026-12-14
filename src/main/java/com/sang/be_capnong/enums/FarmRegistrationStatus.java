package com.sang.be_capnong.enums;

public enum FarmRegistrationStatus {
    PENDING,
    /** Admin đã duyệt đề xuất & ký Bên A, chờ Nhà vườn ký hợp đồng điện tử Bên B */
    AWAITING_SIGNATURE,
    APPROVED,
    REJECTED,
    /** Chiến dịch bị huỷ (admin huỷ hoặc không đủ ngưỡng) nên lô đăng ký cũng huỷ theo */
    CANCELLED
}
