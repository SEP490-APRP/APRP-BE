package com.sang.be_capnong.dto.request.campaign;

import lombok.*;
import lombok.experimental.FieldDefaults;

/** Ghi chú / lý do khi Admin duyệt, từ chối, huỷ */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class CampaignNoteRequest {
    String note;
    /** Chữ ký điện tử Bên A (nếu Admin duyệt lô hàng) */
    String adminSignature;
}
