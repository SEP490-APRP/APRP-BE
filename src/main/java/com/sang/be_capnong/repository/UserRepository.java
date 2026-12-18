package com.sang.be_capnong.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.UserStatus;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Integer> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") int id);

    Optional<User> findByEmail(String email);
    Optional<User> findByGoogleId(String googleId);
    boolean existsByEmail(String email);
    boolean existsByPhoneNumber(String phoneNumber);
    boolean existsByPhoneNumberAndIdNot(String phoneNumber, int id);
    boolean existsByCccd(String cccd);
    boolean existsByCccdAndIdNot(String cccd, int id);
    boolean existsByLicense(String license);
    boolean existsByLicenseAndIdNot(String license, int id);
    List<User> findByRole_NameAndVehicleNumberIsNotNull(String roleName);

    List<User> findByRole_NameInAndStatus(Collection<String> roleNames, UserStatus status);
    List<User> findByRole_NameIn(Collection<String> roleNames);
    Page<User> findByRole_NameInAndStatus(Collection<String> roleNames, UserStatus status, Pageable pageable);
    Page<User> findByRole_NameIn(Collection<String> roleNames, Pageable pageable);
    Page<User> findByStatus(UserStatus status, Pageable pageable);
    long countByRole_NameInAndStatus(Collection<String> roleNames, UserStatus status);
    long countByRole_Name(String roleName);
    long countByStatus(UserStatus status);
    long countByRole_NameAndStatus(String roleName, UserStatus status);
    long countByRole_NameAndShopActive(String roleName, Boolean shopActive);
    List<User> findByCreateAtBetween(java.time.LocalDateTime start, java.time.LocalDateTime end);
    List<User> findByLockedAtBetween(java.time.LocalDateTime start, java.time.LocalDateTime end);

    /** Shop có toạ độ nằm trong khung (lọc thô trước khi tính Haversine) */
    @Query("select u from User u where u.role.name = 'SHOP' and u.status = com.sang.be_capnong.enums.UserStatus.ACTIVE "
            + "and u.shopLatitude between :minLat and :maxLat and u.shopLongitude between :minLng and :maxLng")
    List<User> findShopsInBox(@Param("minLat") double minLat, @Param("maxLat") double maxLat,
                              @Param("minLng") double minLng, @Param("maxLng") double maxLng);

    List<User> findByStatusAndLockedAtBefore(UserStatus status, java.time.LocalDateTime time);

    /** Admin tìm shop đang hoạt động theo tên gian hàng, họ tên hoặc số điện thoại */
    @Query("select u from User u where u.role.name = 'SHOP' and u.status = com.sang.be_capnong.enums.UserStatus.ACTIVE "
            + "and (lower(u.shopName) like lower(concat('%', :q, '%')) or lower(u.fullName) like lower(concat('%', :q, '%')) "
            + "or u.phoneNumber like concat('%', :q, '%')) order by u.shopName")
    List<User> searchActiveShops(@Param("q") String q, org.springframework.data.domain.Pageable pageable);

    /** Admin tổng: không gắn managedHub và không gắn managedCampaign */
    @Query("select u from User u where u.role.name = :roleName and u.managedHub is null and u.managedCampaign is null")
    List<User> findByRole_NameAndManagedHubIsNull(@Param("roleName") String roleName);

    @Query("select u from User u where u.role.name = :roleName and u.status = :status and u.managedHub is null and u.managedCampaign is null")
    List<User> findByRole_NameAndStatusAndManagedHubIsNull(@Param("roleName") String roleName, @Param("status") UserStatus status);

    @Query("select u from User u where u.role.name = :roleName and u.status = :status and u.managedHub is null and u.managedCampaign is null order by u.id asc")
    Page<User> findByRole_NameAndStatusAndManagedHubIsNullOrderByIdAsc(@Param("roleName") String roleName, @Param("status") UserStatus status, Pageable pageable);

    @Query("select u from User u where u.role.name = :roleName and u.managedHub is null and u.managedCampaign is null and u.status = com.sang.be_capnong.enums.UserStatus.ACTIVE order by u.id asc")
    Page<User> findByRole_NameAndManagedHubIsNullOrderByIdAsc(@Param("roleName") String roleName, Pageable pageable);

    List<User> findByRole_NameAndStatusAndManagedHub_HubId(String roleName, UserStatus status, int hubId);
    long countByRole_NameAndStatusAndManagedHub_HubIdAndIdNot(String roleName, UserStatus status, int hubId, int id);
    List<User> findByRole_NameAndManagedHubIsNotNullOrderByCreateAtDesc(String roleName);
    List<User> findByRole_NameAndManagedHub_HubIdOrderByCreateAtDesc(String roleName, int hubId);

    List<User> findByRole_NameAndStatusAndManagedCampaign_CampaignId(String roleName, UserStatus status, int campaignId);
    long countByRole_NameAndStatusAndManagedCampaign_CampaignIdAndIdNot(String roleName, UserStatus status, int campaignId, int id);
    @Query("select u from User u where u.role.name = :roleName and u.managedHub is null and (u.managedCampaign is not null or u.status = com.sang.be_capnong.enums.UserStatus.LOCKED) order by u.createAt desc")
    List<User> findByRole_NameAndManagedCampaignIsNotNullOrderByCreateAtDesc(@Param("roleName") String roleName);
    List<User> findByRole_NameAndManagedCampaign_CampaignIdOrderByCreateAtDesc(String roleName, int campaignId);

    @Query("select u from User u where u.role.name = :roleName and (u.managedHub is not null or u.managedCampaign is not null or u.status = com.sang.be_capnong.enums.UserStatus.LOCKED) order by u.createAt desc")
    List<User> findAllSubAdmins(@Param("roleName") String roleName);
}
