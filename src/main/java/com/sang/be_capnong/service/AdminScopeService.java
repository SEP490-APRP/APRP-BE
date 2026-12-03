package com.sang.be_capnong.service;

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
 * - managedHub == null -> Admin tổng (toàn quyền hệ thống).
 * - managedHub != null -> Admin khu vực / trực hub (chỉ thao tác trên đúng hub được phân công).
 * Đồng thời xác minh trạng thái ACTIVE trực tiếp từ DB để việc khoá tài khoản có hiệu lực tức thì.
 */
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AdminScopeService {

    UserRepository userRepository;

    @Transactional(readOnly = true)
    public Optional<Integer> currentManagedHubId() {
        User admin = loadActiveAdminOrNull();
        if (admin == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(admin.getManagedHub()).map(DeliveryHub::getHubId);
    }

    @Transactional(readOnly = true)
    public boolean isHubAdmin() {
        return currentManagedHubId().isPresent();
    }

    /** Đảm bảo nếu request mang quyền ADMIN thì tài khoản vẫn đang ACTIVE (không bị LOCKED/INACTIVE) */
    @Transactional(readOnly = true)
    public void requireActiveIfAdmin() {
        loadActiveAdminOrNull();
    }

    /** Chặn Admin Hub gọi các thao tác chỉ dành cho Admin tổng (tạo/sửa/ngưng hub, tạo admin hub, ...) */
    @Transactional(readOnly = true)
    public void requireSystemAdmin() {
        if (currentManagedHubId().isPresent()) {
            throw new AppException(ErrorCode.HUB_ACCESS_DENIED);
        }
    }

    /** Đảm bảo Admin Hub chỉ thao tác trên đúng hubId được phân công; Admin tổng được phép mọi hub */
    @Transactional(readOnly = true)
    public void requireCanAccessHub(int hubId) {
        currentManagedHubId().ifPresent(managedId -> {
            if (managedId != hubId) {
                throw new AppException(ErrorCode.HUB_ACCESS_DENIED);
            }
        });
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
