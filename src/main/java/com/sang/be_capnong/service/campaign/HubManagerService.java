package com.sang.be_capnong.service.campaign;

import com.sang.be_capnong.dto.request.hub.HubManagerCreateRequest;
import com.sang.be_capnong.dto.request.hub.HubManagerUpdateRequest;
import com.sang.be_capnong.dto.response.hub.HubManagerResponse;
import com.sang.be_capnong.entity.DeliveryHub;
import com.sang.be_capnong.entity.Role;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.RoleRepository;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.service.AdminScopeService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Admin tổng tạo và quản lý các tài khoản Admin khu vực / trực Hub (dùng chung role ADMIN nhưng gắn managedHub).
 */
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class HubManagerService {

    UserRepository userRepository;
    RoleRepository roleRepository;
    DeliveryHubService hubService;
    AdminScopeService adminScopeService;
    PasswordEncoder passwordEncoder;

    @Transactional(readOnly = true)
    public List<HubManagerResponse> list(Integer hubId) {
        adminScopeService.requireSystemAdmin();
        List<User> users = hubId != null
                ? userRepository.findByRole_NameAndManagedHub_HubIdOrderByCreateAtDesc("ADMIN", hubId)
                : userRepository.findByRole_NameAndManagedHubIsNotNullOrderByCreateAtDesc("ADMIN");
        return users.stream().map(this::toResponse).toList();
    }

    @Transactional
    public HubManagerResponse create(HubManagerCreateRequest request) {
        adminScopeService.requireSystemAdmin();
        String email = request.getEmail().trim().toLowerCase();
        if (userRepository.existsByEmail(email)) {
            throw new AppException(ErrorCode.USER_EXISTED);
        }
        String phone = trimOrNull(request.getPhoneNumber());
        if (phone != null && userRepository.existsByPhoneNumber(phone)) {
            throw new AppException(ErrorCode.PHONE_EXISTED);
        }
        DeliveryHub hub = hubService.find(request.getHubId());
        if (!hub.isActive()) {
            throw new AppException(ErrorCode.HUB_INACTIVE);
        }
        Role adminRole = roleRepository.findByName("ADMIN")
                .orElseThrow(() -> new AppException(ErrorCode.ROLE_NOT_FOUND));

        LocalDateTime now = LocalDateTime.now();
        User manager = User.builder()
                .email(email)
                .password(passwordEncoder.encode(request.getPassword()))
                .fullName(request.getFullName().trim())
                .phoneNumber(phone)
                .role(adminRole)
                .managedHub(hub)
                .status(UserStatus.ACTIVE)
                .createAt(now)
                .updateAt(now)
                .build();
        return toResponse(userRepository.save(manager));
    }

    @Transactional
    public HubManagerResponse update(int userId, HubManagerUpdateRequest request) {
        adminScopeService.requireSystemAdmin();
        User manager = userRepository.findById(userId)
                .filter(u -> u.getRole() != null && "ADMIN".equalsIgnoreCase(u.getRole().getName()) && u.getManagedHub() != null)
                .orElseThrow(() -> new AppException(ErrorCode.HUB_MANAGER_NOT_FOUND));

        if (request.getFullName() != null && !request.getFullName().isBlank()) {
            manager.setFullName(request.getFullName().trim());
        }
        if (request.getPhoneNumber() != null) {
            String phone = trimOrNull(request.getPhoneNumber());
            if (phone != null && userRepository.existsByPhoneNumberAndIdNot(phone, manager.getId())) {
                throw new AppException(ErrorCode.PHONE_EXISTED);
            }
            manager.setPhoneNumber(phone);
        }
        if (request.getHubId() != null) {
            DeliveryHub hub = hubService.find(request.getHubId());
            manager.setManagedHub(hub);
        }
        if (request.getStatus() != null) {
            if (request.getStatus() != UserStatus.ACTIVE && request.getStatus() != UserStatus.LOCKED) {
                throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
            }
            manager.setStatus(request.getStatus());
            manager.setLockedAt(request.getStatus() == UserStatus.LOCKED ? LocalDateTime.now() : null);
        }
        manager.setUpdateAt(LocalDateTime.now());
        return toResponse(userRepository.save(manager));
    }

    private HubManagerResponse toResponse(User u) {
        DeliveryHub hub = u.getManagedHub();
        return HubManagerResponse.builder()
                .userId(u.getId())
                .email(u.getEmail())
                .fullName(u.getFullName())
                .phoneNumber(u.getPhoneNumber())
                .status(u.getStatus())
                .hubId(hub != null ? hub.getHubId() : null)
                .hubName(hub != null ? hub.getName() : null)
                .createdAt(u.getCreateAt())
                .build();
    }

    private static String trimOrNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}
