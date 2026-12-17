package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.entity.Order;
import com.sang.be_capnong.entity.OrderDetail;
import com.sang.be_capnong.entity.ReferralAttribution;
import com.sang.be_capnong.entity.ReferralCommission;
import com.sang.be_capnong.entity.ReturnRequest;
import com.sang.be_capnong.enums.AttributionStatus;
import com.sang.be_capnong.enums.CommissionStatus;
import com.sang.be_capnong.enums.OrderStatus;
import com.sang.be_capnong.enums.ReturnStatus;
import com.sang.be_capnong.repository.OrderRepository;
import com.sang.be_capnong.repository.ReferralAttributionRepository;
import com.sang.be_capnong.repository.ReferralCommissionRepository;
import com.sang.be_capnong.repository.ReturnRequestRepository;
import com.sang.be_capnong.service.ReferralSettlementService;
import com.sang.be_capnong.service.WalletService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.NonFinal;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
@Slf4j
public class ReferralSettlementServiceImpl implements ReferralSettlementService {

    ReferralCommissionRepository referralCommissionRepository;
    ReferralAttributionRepository referralAttributionRepository;
    ReturnRequestRepository returnRequestRepository;
    OrderRepository orderRepository;
    WalletService walletService;

    @NonFinal
    @Value("${capnong.order.auto-complete-hours:24}")
    int returnWindowHours = 24;

    @NonFinal
    @Autowired
    @Lazy
    ReferralSettlementService self;

    @Override
    public void settleOrderCommissions(int orderId) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (!isOrderEligibleForCommissionSettlement(order)) {
            return;
        }

        List<ReferralCommission> commissions = referralCommissionRepository.findByOrder_OrderId(orderId);
        if (commissions.isEmpty()) {
            return;
        }

        log.info("[ReferralSettlement] Processing {} referral commissions for settled order #{}",
                commissions.size(), orderId);

        for (ReferralCommission comm : commissions) {
            if (comm.getStatus() == CommissionStatus.PENDING) {
                try {
                    if (self != null) {
                        self.settleSingleCommission(comm.getId());
                    } else {
                        settleSingleCommission(comm.getId());
                    }
                } catch (Exception e) {
                    log.error("[ReferralSettlement] Failed settling commission #{} for order #{}: {}",
                            comm.getId(), orderId, e.getMessage(), e);
                }
            }
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void settleSingleCommission(Long commissionId) {
        ReferralCommission comm = referralCommissionRepository.findById(commissionId).orElse(null);
        if (comm == null || comm.getStatus() != CommissionStatus.PENDING) {
            return;
        }
        if (!isOrderEligibleForCommissionSettlement(comm.getOrder())) {
            return;
        }
        settleSingleCommissionInternal(comm);
    }

    /**
     * Bảo vệ tài chính Phương án A:
     * Hoa hồng luôn giữ PENDING ít nhất đủ 24h kể từ lúc giao (hết cửa sổ ReturnRequest)
     * và không còn khiếu nại hoàn trả nào đang mở.
     */
    private boolean isOrderEligibleForCommissionSettlement(Order order) {
        if (order == null || order.getSettledAt() == null) {
            return false;
        }
        if (order.getStatus() != OrderStatus.COMPLETED && order.getStatus() != OrderStatus.REFUNDED) {
            return false;
        }
        if (order.getDeliveredAt() != null && returnWindowHours > 0) {
            LocalDateTime unlockAt = order.getDeliveredAt().plusHours(returnWindowHours);
            if (LocalDateTime.now().isBefore(unlockAt)) {
                log.debug("[ReferralSettlement] Order #{} still inside {}h return window until {}, deferring commission",
                        order.getOrderId(), returnWindowHours, unlockAt);
                return false;
            }
        }
        boolean hasActiveReturn = returnRequestRepository.findByOrderDetail_Order_OrderId(order.getOrderId()).stream()
                .anyMatch(r -> r.getStatus() != ReturnStatus.COMPLETED
                        && r.getStatus() != ReturnStatus.REJECTED
                        && r.getStatus() != ReturnStatus.CANCELLED
                        && r.getStatus() != ReturnStatus.RETURN_FAILED);
        if (hasActiveReturn) {
            log.info("[ReferralSettlement] Order #{} has active return request, deferring commission", order.getOrderId());
            return false;
        }
        return true;
    }

    private void settleSingleCommissionInternal(ReferralCommission comm) {
        BigDecimal finalBase = comm.getBaseAmount();
        BigDecimal finalCommission = comm.getCommissionAmount();

        // Kiểm tra tất cả khiếu nại hoàn tiền / trả hàng đã hoàn tất (COMPLETED) của dòng hàng này
        if (comm.getOrderDetail() != null) {
            List<ReturnRequest> returnRequests = returnRequestRepository
                    .findByOrderDetail_OrderDetailId(comm.getOrderDetail().getOrderDetailId());

            if (returnRequests != null && !returnRequests.isEmpty()) {
                BigDecimal totalRefundAmount = BigDecimal.ZERO;
                for (ReturnRequest req : returnRequests) {
                    if (req.getStatus() == ReturnStatus.COMPLETED && req.getRefundAmount() != null) {
                        totalRefundAmount = totalRefundAmount.add(req.getRefundAmount());
                    }
                }
                if (totalRefundAmount.signum() > 0) {
                    BigDecimal itemGross = comm.getOrderDetail().getUnitPrice()
                            .multiply(BigDecimal.valueOf(comm.getOrderDetail().getQuantity()));
                    if (itemGross.signum() > 0) {
                        BigDecimal refundRatio = totalRefundAmount.divide(itemGross, 4, RoundingMode.HALF_UP);
                        BigDecimal remainingFactor = BigDecimal.ONE.subtract(refundRatio).max(BigDecimal.ZERO);

                        finalBase = finalBase.multiply(remainingFactor).setScale(2, RoundingMode.HALF_UP);
                        finalCommission = finalCommission.multiply(remainingFactor).setScale(0, RoundingMode.HALF_UP);
                    }
                }
            }
        }

        LocalDateTime now = LocalDateTime.now();

        // Nếu hoàn trả toàn bộ hoặc hoa hồng còn lại <= 0: huỷ hoa hồng (không cộng 0đ và hoàn bộ đếm nếu cả đơn đều huỷ)
        if (finalCommission.compareTo(BigDecimal.ZERO) <= 0) {
            comm.setStatus(CommissionStatus.CANCELLED);
            comm.setUpdatedAt(now);
            referralCommissionRepository.save(comm);

            ReferralAttribution attr = comm.getReferralAttribution();
            Order order = comm.getOrder();
            if (attr != null && order != null
                    && !referralCommissionRepository.existsByOrder_OrderIdAndReferralAttribution_IdAndStatusNot(
                    order.getOrderId(), attr.getId(), CommissionStatus.CANCELLED)) {
                ReferralAttribution lockedAttr = referralAttributionRepository.findByIdForUpdate(attr.getId()).orElse(attr);
                if (lockedAttr.getConvertedOrderCount() > 0) {
                    lockedAttr.setConvertedOrderCount(lockedAttr.getConvertedOrderCount() - 1);
                    if (lockedAttr.getStatus() == AttributionStatus.EXHAUSTED
                            && lockedAttr.getExpiresAt().isAfter(now)) {
                        lockedAttr.setStatus(AttributionStatus.ACTIVE);
                    }
                    referralAttributionRepository.save(lockedAttr);
                }
            }
            log.info("[ReferralSettlement] Commission #{} marked CANCELLED due to full refund or zero amount", comm.getId());
            return;
        }

        // Tầng Idempotency 2: Cập nhật atomic có điều kiện WHERE status = 'PENDING'
        int updated = referralCommissionRepository.markCompletedAtomic(
                comm.getId(), finalBase, finalCommission, now, now);

        if (updated == 0) {
            log.warn("[ReferralSettlement] Commission #{} already processed or not in PENDING status, skipping",
                    comm.getId());
            return;
        }

        // Tầng Idempotency 3: Cộng tiền vào ví TYPE_BUYER của người giới thiệu (chống cộng trùng bằng referral_commission_id UNIQUE)
        Order order = comm.getOrder();
        String productName = "Nông sản";
        if (comm.getOrderDetail() != null) {
            OrderDetail od = comm.getOrderDetail();
            if (od.getProduct() != null) {
                productName = od.getProduct().getProductName();
            } else if (od.getBuildCombo() != null) {
                productName = od.getBuildCombo().getComboName();
            } else if (od.getMysteryBox() != null) {
                productName = od.getMysteryBox().getBoxType() != null ? od.getMysteryBox().getBoxType() : "Túi mù";
            }
        }

        String desc = "Hoa hồng tiếp thị liên kết đơn #" + order.getOrderId() + " (" + productName + "): +" + finalCommission + "đ";

        walletService.creditReferralCommission(
                comm.getReferrer(),
                order,
                comm.getId(),
                finalCommission,
                desc
        );

        log.info("[ReferralSettlement] Successfully settled commission #{} (+{}đ) to referrer #{}, order #{}",
                comm.getId(), finalCommission, comm.getReferrer().getId(), order.getOrderId());
    }
}

