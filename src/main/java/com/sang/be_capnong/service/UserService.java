package com.sang.be_capnong.service;

import com.sang.be_capnong.dto.request.BuyerCreationRequest;
import com.sang.be_capnong.dto.request.ChangePasswordRequest;
import com.sang.be_capnong.dto.request.ResendOtpRequest;
import com.sang.be_capnong.dto.request.ShipperCreationRequest;
import com.sang.be_capnong.dto.request.ShopCreationRequest;
import com.sang.be_capnong.dto.request.UserCreationRequest;
import com.sang.be_capnong.dto.request.UserUpdateRequest;
import com.sang.be_capnong.dto.request.VerifyOtpRequest;
import com.sang.be_capnong.dto.response.PageResponse;
import com.sang.be_capnong.dto.response.PublicShopResponse;
import com.sang.be_capnong.dto.response.UserResponse;

import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface UserService {

    UserResponse createUser(UserCreationRequest request);

    UserResponse createBuyer(BuyerCreationRequest request);

    UserResponse createShop(ShopCreationRequest request);

    UserResponse createShipper(ShipperCreationRequest request);

    UserResponse verifyAccount(VerifyOtpRequest request);

    void resendVerificationOtp(ResendOtpRequest request);

    UserResponse getMyInfo();

    UserResponse updateMyInfo(UserUpdateRequest request);

    void changePassword(ChangePasswordRequest request);

    UserResponse updateAvatar(MultipartFile file);

    UserResponse updateMyShopActive(boolean active);

    PublicShopResponse getPublicShopById(Integer shopId);

    UserResponse updateUser(Integer userId, UserUpdateRequest request);

    UserResponse getUserById(Integer userId);

    List<UserResponse> getAllUsers();

    void deleteUser(Integer userId);

    UserResponse approveShopOwner(Integer userId);

    UserResponse approveShipper(Integer userId);

    void activateUser(Integer userId);

    void deactivateUser(Integer userId);

    PageResponse<UserResponse> getUsersByRolePaged(List<String> roles, String status, int page, int size);

    com.sang.be_capnong.dto.response.AdminUserReportResponse getUserReport(String type, String from, String to);

    // ===== CUSTOMER PENALTY SYSTEM (CHỐNG BOM HÀNG) =====
    long countDeliveryFailures(int buyerId);

    boolean isCodBlocked(int buyerId);

    void handleDeliveryFailed(com.sang.be_capnong.entity.Order order, com.sang.be_capnong.enums.DeliveryFailReason reason);

    void checkCodAllowed(com.sang.be_capnong.entity.User buyer);

    void autoUnsuspendAccounts();

    void resetCustomerPenalties(int userId);

    // ===== SELLER RISK FLAGGING (CỜ RỦI RO SHOP) =====
    long countActiveRiskFlags(int shopId);

    void addRiskFlagForAdminApprovedReturn(com.sang.be_capnong.entity.ReturnRequest returnRequest, String adminRemark);

    List<com.sang.be_capnong.dto.response.ShopRiskFlagResponse> getMyRiskFlags();

    List<com.sang.be_capnong.dto.response.ShopRiskFlagResponse> getShopRiskFlags(int shopId);

    void resolveRiskFlag(int flagId, String resolutionNote);
}