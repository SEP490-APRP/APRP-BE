package com.sang.be_capnong.service.campaign;

import com.sang.be_capnong.dto.request.hub.HubManagerCreateRequest;
import com.sang.be_capnong.dto.request.hub.HubManagerUpdateRequest;
import com.sang.be_capnong.dto.response.hub.HubManagerResponse;

import java.util.List;

/**
 * Admin tổng tạo và quản lý các tài khoản Admin con (dùng chung role ADMIN nhưng gắn phạm vi phụ trách):
 * - HUB: gắn managedHub (Admin khu vực / trực Hub)
 * - CAMPAIGN: gắn managedCampaign (Admin vận hành 1 chiến dịch cụ thể)
 */
public interface HubManagerService {

    List<HubManagerResponse> list(Integer hubId, Integer campaignId, String scopeType);

    HubManagerResponse create(HubManagerCreateRequest request);

    HubManagerResponse update(int userId, HubManagerUpdateRequest request);

    /**
     * Xoá hẳn tài khoản nhân sự vận hành (Admin con).
     * Chỉ cho phép khi tài khoản đã bị khoá, hoặc chiến dịch đã kết thúc, hoặc Hub đã ngưng hoạt động.
     */
    void delete(int userId);
}
