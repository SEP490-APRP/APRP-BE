package com.sang.be_capnong.repository;

import com.sang.be_capnong.entity.ReturnRequest;
import com.sang.be_capnong.enums.ReturnStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface ReturnRequestRepository extends JpaRepository<ReturnRequest, Integer>, JpaSpecificationExecutor<ReturnRequest> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ReturnRequest r WHERE r.returnId = :id")
    Optional<ReturnRequest> findByIdForUpdate(@Param("id") int id);

    boolean existsByOrderDetail_OrderDetailIdAndStatusNotIn(int orderDetailId, Collection<ReturnStatus> closedStatuses);

    List<ReturnRequest> findByOrderDetail_OrderDetailId(int orderDetailId);

    List<ReturnRequest> findByOrderDetail_Order_OrderId(int orderId);

    List<ReturnRequest> findByOrderDetail_Order_OrderIdAndStatusIn(int orderId, Collection<ReturnStatus> statuses);

    Page<ReturnRequest> findByBuyer_Id(int buyerId, Pageable pageable);

    Page<ReturnRequest> findByBuyer_IdAndStatus(int buyerId, ReturnStatus status, Pageable pageable);

    Page<ReturnRequest> findByShop_Id(int shopId, Pageable pageable);

    Page<ReturnRequest> findByShop_IdAndStatus(int shopId, ReturnStatus status, Pageable pageable);

    Page<ReturnRequest> findByShipper_Id(int shipperId, Pageable pageable);

    List<ReturnRequest> findByShipper_IdAndStatusIn(int shipperId, Collection<ReturnStatus> statuses);

    Page<ReturnRequest> findByShipper_IdAndStatus(int shipperId, ReturnStatus status, Pageable pageable);

    Page<ReturnRequest> findByStatus(ReturnStatus status, Pageable pageable);

    Page<ReturnRequest> findByStatusIn(Collection<ReturnStatus> statuses, Pageable pageable);

    Page<ReturnRequest> findByStatusAndShipperIsNull(ReturnStatus status, Pageable pageable);

    List<ReturnRequest> findByStatusNot(ReturnStatus status, org.springframework.data.domain.Sort sort);

    boolean existsByShipper_IdAndStatusIn(int shipperId, Collection<ReturnStatus> statuses);

    boolean existsByShipper_IdAndStatusAndPickedUpAtIsNotNull(int shipperId, ReturnStatus status);

    long countByStatus(ReturnStatus status);

    long countByShop_IdAndStatus(int shopId, ReturnStatus status);

    /** Đếm số cờ rủi ro còn hiệu lực (khiếu nại hàng hỏng được Admin xác nhận và chưa gỡ cờ) của shop */
    @Query("SELECT COUNT(r) FROM ReturnRequest r WHERE r.shop.id = :shopId " +
            "AND r.status IN :statuses AND r.adminRemark IS NOT NULL " +
            "AND (r.riskFlagResolved IS NULL OR r.riskFlagResolved = false)")
    long countActiveRiskFlagsByShop(@Param("shopId") int shopId, @Param("statuses") Collection<ReturnStatus> statuses);

    /** Danh sách các khiếu nại được Admin duyệt cấu thành cờ rủi ro còn hiệu lực của shop */
    @Query("SELECT r FROM ReturnRequest r WHERE r.shop.id = :shopId " +
            "AND r.status IN :statuses AND r.adminRemark IS NOT NULL " +
            "AND (r.riskFlagResolved IS NULL OR r.riskFlagResolved = false) " +
            "ORDER BY r.updatedAt DESC")
    List<ReturnRequest> findActiveRiskFlagsByShop(@Param("shopId") int shopId, @Param("statuses") Collection<ReturnStatus> statuses);

    /** Đếm số cờ rủi ro (khiếu nại hàng hỏng được Admin xác nhận) của shop */
    long countByShop_IdAndStatusInAndAdminRemarkIsNotNull(int shopId, Collection<ReturnStatus> statuses);

    /** Danh sách các khiếu nại được Admin duyệt cấu thành cờ rủi ro của shop */
    List<ReturnRequest> findByShop_IdAndStatusInAndAdminRemarkIsNotNullOrderByUpdatedAtDesc(int shopId, Collection<ReturnStatus> statuses);
}
