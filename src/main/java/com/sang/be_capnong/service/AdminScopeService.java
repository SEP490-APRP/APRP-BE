package com.sang.be_capnong.service;

import com.sang.be_capnong.entity.Campaign;
import com.sang.be_capnong.entity.DeliveryHub;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.util.SecurityUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * Kiểm soát phạm vi quyền của tài khoản ADMIN:
 * - managedHub == null && managedCampaign == null -> Admin tổng (toàn quyền hệ thống).
 * - managedHub != null -> Admin khu vực / trực hub (chỉ thao tác trên đúng hub được phân công).
 * - managedCampaign != null -> Admin chiến dịch (chỉ vận hành trên đúng chiến dịch được phân công).
 * Đồng thời xác minh trạng thái ACTIVE trực tiếp từ DB để việc khoá tài khoản có hiệu lực tức thì.
 */
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AdminScopeService {

    public enum AdminScopeType {
        NON_ADMIN,
        SYSTEM_ADMIN,
        HUB_ADMIN,
        CAMPAIGN_ADMIN
    }

    UserRepository userRepository;

    @Transactional(readOnly = true)
    public AdminScopeType currentScope() {
        User admin = loadActiveAdminOrNull();
        if (admin == null) {
            return AdminScopeType.NON_ADMIN;
        }
        if (admin.getManagedHub() != null) {
            return AdminScopeType.HUB_ADMIN;
        }
        if (admin.getManagedCampaign() != null) {
            return AdminScopeType.CAMPAIGN_ADMIN;
        }
        return AdminScopeType.SYSTEM_ADMIN;
    }

    @Transactional(readOnly = true)
    public Optional<Integer> currentManagedHubId() {
        User admin = loadActiveAdminOrNull();
        if (admin == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(admin.getManagedHub()).map(DeliveryHub::getHubId);
    }

    @Transactional(readOnly = true)
    public Optional<Integer> currentManagedCampaignId() {
        User admin = loadActiveAdminOrNull();
        if (admin == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(admin.getManagedCampaign()).map(Campaign::getCampaignId);
    }

    @Transactional(readOnly = true)
    public boolean isHubAdmin() {
        return currentManagedHubId().isPresent();
    }

    @Transactional(readOnly = true)
    public boolean isCampaignAdmin() {
        return currentManagedCampaignId().isPresent();
    }

    @Transactional(readOnly = true)
    public boolean isSubAdmin() {
        AdminScopeType scope = currentScope();
        return scope == AdminScopeType.HUB_ADMIN || scope == AdminScopeType.CAMPAIGN_ADMIN;
    }

    /** Đảm bảo nếu request mang quyền ADMIN thì tài khoản vẫn đang ACTIVE (không bị LOCKED/INACTIVE) */
    @Transactional(readOnly = true)
    public void requireActiveIfAdmin() {
        loadActiveAdminOrNull();
    }

    /** Chặn Admin con (Hub / Chiến dịch) gọi các thao tác chỉ dành cho Admin tổng */
    @Transactional(readOnly = true)
    public void requireSystemAdmin() {
        AdminScopeType scope = currentScope();
        if (scope == AdminScopeType.HUB_ADMIN) {
            throw new AppException(ErrorCode.HUB_ACCESS_DENIED);
        }
        if (scope == AdminScopeType.CAMPAIGN_ADMIN) {
            throw new AppException(ErrorCode.CAMPAIGN_ACTION_ADMIN_ONLY);
        }
    }

    /** Đảm bảo Admin Hub chỉ thao tác trên đúng hubId được phân công; chặn Admin Chiến dịch; Admin tổng được phép mọi hub */
    @Transactional(readOnly = true)
    public void requireCanAccessHub(int hubId) {
        User admin = loadActiveAdminOrNull();
        if (admin == null) {
            return;
        }
        if (admin.getManagedCampaign() != null) {
            throw new AppException(ErrorCode.CAMPAIGN_ACCESS_DENIED);
        }
        if (admin.getManagedHub() != null && admin.getManagedHub().getHubId() != hubId) {
            throw new AppException(ErrorCode.HUB_ACCESS_DENIED);
        }
    }

    /** Đảm bảo Admin Chiến dịch chỉ thao tác trên đúng campaignId được phân công; chặn Admin Hub; Admin tổng được phép mọi chiến dịch */
    @Transactional(readOnly = true)
    public void requireCanAccessCampaign(int campaignId) {
        User admin = loadActiveAdminOrNull();
        if (admin == null) {
            return;
        }
        if (admin.getManagedHub() != null) {
            throw new AppException(ErrorCode.HUB_ACCESS_DENIED);
        }
        if (admin.getManagedCampaign() != null && admin.getManagedCampaign().getCampaignId() != campaignId) {
            throw new AppException(ErrorCode.CAMPAIGN_ACCESS_DENIED);
        }
    }

    private User loadActiveAdminOrNull() {
        if (!SecurityUtils.isAdmin()) {
            return null;
        }
        Integer userId = SecurityUtils.getCurrentUserIdOrNull();
        if (userId == null) {
            return null;
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new AppException(ErrorCode.UNAUTHENTICATED));
        if (user.getStatus() == UserStatus.LOCKED) {
            throw new AppException(ErrorCode.USER_LOCKED);
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new AppException(ErrorCode.USER_NOT_ACTIVE);
        }
        return user;
    }
}
