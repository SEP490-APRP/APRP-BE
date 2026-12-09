package com.sang.be_capnong.dto.request.hub;

import lombok.Data;

@Data
public class ConfirmHubIssueRequest {
    /** WALLET (trừ thẳng ví tài xế, mặc định) hoặc QR_TRANSFER (tài xế chuyển khoản QR vào ví Admin) */
    private String settlementMethod;
}
