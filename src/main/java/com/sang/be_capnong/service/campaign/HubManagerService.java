package com.sang.be_capnong.service.campaign;

import com.sang.be_capnong.dto.request.hub.HubManagerCreateRequest;
import com.sang.be_capnong.dto.request.hub.HubManagerUpdateRequest;
import com.sang.be_capnong.dto.response.hub.HubManagerResponse;
import com.sang.be_capnong.entity.Campaign;
import com.sang.be_capnong.entity.DeliveryHub;
import com.sang.be_capnong.entity.Role;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.CampaignStatus;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.CampaignRepository;
import com.sang.be_capnong.repository.RoleRepository;
import com.sang.be_capnong.repository.UserDeviceTokenRepository;
import com.sang.be_capnong.repository.UserNotificationRepository;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.service.AdminScopeService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Admin tổng tạo và quản lý các tài khoản Admin con (dùng chung role ADMIN nhưng gắn phạm vi phụ trách):
 * - HUB: gắn managedHub (Admin khu vực / trực Hub)
 * - CAMPAIGN: gắn managedCampaign (Admin vận hành 1 chiến dịch cụ thể)
 */
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class HubManagerService {

    static final String SCOPE_HUB = "HUB";
    static final String SCOPE_CAMPAIGN = "CAMPAIGN";

    UserRepository userRepository;
    RoleRepository roleRepository;
    DeliveryHubService hubService;
    CampaignRepository campaignRepository;
    UserNotificationRepository userNotificationRepository;
    UserDeviceTokenRepository userDeviceTokenRepository;
    AdminScopeService adminScopeService;
    PasswordEncoder passwordEncoder;

    @Transactional(readOnly = true)
    public List<HubManagerResponse> list(Integer hubId, Integer campaignId, String scopeType) {
        adminScopeService.requireSystemAdmin();
        List<User> users;
        if (hubId != null) {
            users = userRepository.findByRole_NameAndManagedHub_HubIdOrderByCreateAtDesc("ADMIN", hubId);
        } else if (campaignId != null) {
            users = userRepository.findByRole_NameAndManagedCampaign_CampaignIdOrderByCreateAtDesc("ADMIN", campaignId);
        } else if (SCOPE_HUB.equalsIgnoreCase(scopeType)) {
            users = userRepository.findByRole_NameAndManagedHubIsNotNullOrderByCreateAtDesc("ADMIN");
        } else if (SCOPE_CAMPAIGN.equalsIgnoreCase(scopeType)) {
            users = userRepository.findByRole_NameAndManagedCampaignIsNotNullOrderByCreateAtDesc("ADMIN");
        } else {
            users = userRepository.findAllSubAdmins("ADMIN");
        }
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

        String scope = resolveCreateScope(request);
        DeliveryHub hub = null;
        Campaign campaign = null;
        if (SCOPE_HUB.equals(scope)) {
            if (request.getHubId() == null) {
                throw new AppException(ErrorCode.HUB_INVALID);
            }
            hub = hubService.find(request.getHubId());
            if (!hub.isActive()) {
                throw new AppException(ErrorCode.HUB_INACTIVE);
            }
        } else {
            if (request.getCampaignId() == null) {
                throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
            }
            campaign = findAssignableCampaign(request.getCampaignId());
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
                .managedCampaign(campaign)
                .status(UserStatus.ACTIVE)
                .createAt(now)
                .updateAt(now)
                .build();
        return toResponse(userRepository.save(manager));
    }

    @Transactional
    public HubManagerResponse update(int userId, HubManagerUpdateRequest request) {
        adminScopeService.requireSystemAdmin();
        User manager = findSubAdminOrThrow(userId);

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

        String targetScope = resolveUpdateScope(request);
        if (SCOPE_HUB.equals(targetScope)) {
            if (request.getHubId() == null && manager.getManagedHub() == null) {
                throw new AppException(ErrorCode.HUB_INVALID);
            }
            if (request.getHubId() != null) {
                DeliveryHub hub = hubService.find(request.getHubId());
                if (!hub.isActive()) {
                    throw new AppException(ErrorCode.HUB_INACTIVE);
                }
                manager.setManagedHub(hub);
            }
            manager.setManagedCampaign(null);
        } else if (SCOPE_CAMPAIGN.equals(targetScope)) {
            if (request.getCampaignId() == null && manager.getManagedCampaign() == null) {
                throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
            }
            if (request.getCampaignId() != null) {
                Campaign campaign = findAssignableCampaign(request.getCampaignId());
                manager.setManagedCampaign(campaign);
            }
            manager.setManagedHub(null);
        }

        if (request.getStatus() != null) {
            if (request.getStatus() != UserStatus.ACTIVE && request.getStatus() != UserStatus.LOCKED) {
                throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
            }
            manager.setStatus(request.getStatus());
            // Khoá nhân sự vận hành là khoá hành chính vô thời hạn, không dùng lockedAt (cơ chế phạt 7 ngày của Buyer)
            manager.setLockedAt(null);
        }
        manager.setUpdateAt(LocalDateTime.now());
        return toResponse(userRepository.save(manager));
    }

    /**
     * Xoá hẳn tài khoản nhân sự vận hành (Admin con).
     * Chỉ cho phép khi tài khoản đã bị khoá, hoặc chiến dịch đã kết thúc, hoặc Hub đã ngưng hoạt động.
     */
    @Transactional
    public void delete(int userId) {
        adminScopeService.requireSystemAdmin();
        User manager = findSubAdminOrThrow(userId);
        if (!canDelete(manager)) {
            throw new AppException(ErrorCode.SUB_ADMIN_DELETE_NOT_ALLOWED);
        }
        userNotificationRepository.deleteAllByUserId(userId);
        userDeviceTokenRepository.deleteAllByUserId(userId);
        try {
            userRepository.delete(manager);
            userRepository.flush();
        } catch (DataIntegrityViolationException ex) {
            throw new AppException(ErrorCode.SUB_ADMIN_HAS_LINKED_DATA);
        }
    }

    private User findSubAdminOrThrow(int userId) {
        return userRepository.findById(userId)
                .filter(u -> u.getRole() != null
                        && "ADMIN".equalsIgnoreCase(u.getRole().getName())
                        && (u.getManagedHub() != null || u.getManagedCampaign() != null))
                .orElseThrow(() -> new AppException(ErrorCode.HUB_MANAGER_NOT_FOUND));
    }

    private static boolean canDelete(User manager) {
        if (manager.getStatus() == UserStatus.LOCKED) {
            return true;
        }
        Campaign campaign = manager.getManagedCampaign();
        if (campaign != null
                && (campaign.getStatus() == CampaignStatus.COMPLETED || campaign.getStatus() == CampaignStatus.CANCELLED)) {
            return true;
        }
        DeliveryHub hub = manager.getManagedHub();
        return hub != null && !hub.isActive();
    }

    private Campaign findAssignableCampaign(int campaignId) {
        Campaign campaign = campaignRepository.findById(campaignId)
                .orElseThrow(() -> new AppException(ErrorCode.CAMPAIGN_NOT_FOUND));
        if (campaign.getStatus() == CampaignStatus.COMPLETED || campaign.getStatus() == CampaignStatus.CANCELLED) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
        return campaign;
    }

    private static String resolveCreateScope(HubManagerCreateRequest request) {
        String raw = trimOrNull(request.getScopeType());
        if (raw != null) {
            if (SCOPE_HUB.equalsIgnoreCase(raw)) return SCOPE_HUB;
            if (SCOPE_CAMPAIGN.equalsIgnoreCase(raw)) return SCOPE_CAMPAIGN;
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        }
        if (request.getCampaignId() != null && request.getHubId() == null) {
            return SCOPE_CAMPAIGN;
        }
        return SCOPE_HUB;
    }

    private static String resolveUpdateScope(HubManagerUpdateRequest request) {
        String raw = trimOrNull(request.getScopeType());
        if (raw != null) {
            if (SCOPE_HUB.equalsIgnoreCase(raw)) return SCOPE_HUB;
            if (SCOPE_CAMPAIGN.equalsIgnoreCase(raw)) return SCOPE_CAMPAIGN;
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        }
        if (request.getCampaignId() != null && request.getHubId() == null) {
            return SCOPE_CAMPAIGN;
        }
        if (request.getHubId() != null && request.getCampaignId() == null) {
            return SCOPE_HUB;
        }
        return null;
    }

    private HubManagerResponse toResponse(User u) {
        DeliveryHub hub = u.getManagedHub();
        Campaign campaign = u.getManagedCampaign();
        return HubManagerResponse.builder()
                .userId(u.getId())
                .email(u.getEmail())
                .fullName(u.getFullName())
                .phoneNumber(u.getPhoneNumber())
                .status(u.getStatus())
                .scopeType(hub != null ? SCOPE_HUB : SCOPE_CAMPAIGN)
                .hubId(hub != null ? hub.getHubId() : null)
                .hubName(hub != null ? hub.getName() : null)
                .campaignId(campaign != null ? campaign.getCampaignId() : null)
                .campaignCode(campaign != null ? campaign.getCode() : null)
                .campaignTitle(campaign != null ? campaign.getTitle() : null)
                .createdAt(u.getCreateAt())
                .build();
    }

    private static String trimOrNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }
}
