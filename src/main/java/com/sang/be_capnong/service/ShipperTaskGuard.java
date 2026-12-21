package com.sang.be_capnong.service;

import com.sang.be_capnong.entity.HubTrip;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.HubTripStatus;
import com.sang.be_capnong.enums.OrderStatus;
import com.sang.be_capnong.enums.PreOrderStatus;
import com.sang.be_capnong.enums.ReturnStatus;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.HubTripRepository;
import com.sang.be_capnong.repository.OrderRepository;
import com.sang.be_capnong.repository.PreOrderRepository;
import com.sang.be_capnong.repository.ReturnRequestRepository;
import com.sang.be_capnong.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Ràng buộc mỗi tài xế chỉ thực hiện 1 loại nhiệm vụ giao nhận tại 1 thời điểm:
 * 1 đơn thường, 1 đơn hoàn trả, 1 đợt giao đơn chiến dịch từ cùng 1 Hub (cho phép gom nhiều PreOrder cùng Hub),
 * hoặc 1 chuyến xe tải chở hàng ra Hub.
 * Riêng chuyến xe tải đặt lịch trước (ACCEPTED nhưng chưa chốt hoặc chưa tới ngày chạy): tài xế vẫn chạy đơn thường bình thường,
 * chỉ không nhận 2 chuyến xe tải trùng ngày.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ShipperTaskGuard {

    public enum TaskKind { ORDER, RETURN, CAMPAIGN_PRE_ORDER, HUB_TRIP }

    private static final List<OrderStatus> ACTIVE_ORDER_STATUSES =
            List.of(OrderStatus.SHIPPING, OrderStatus.PICKED_UP, OrderStatus.RETURNING_TO_SHOP);
    private static final List<ReturnStatus> ACTIVE_RETURN_STATUSES =
            List.of(ReturnStatus.RETURN_SHIPPING, ReturnStatus.RETURN_PICKED_UP);
    private static final List<PreOrderStatus> ACTIVE_PRE_ORDER_STATUSES =
            List.of(PreOrderStatus.READY, PreOrderStatus.SHIPPING);
    private static final List<HubTripStatus> ACTIVE_HUB_TRIP_STATUSES =
            List.of(HubTripStatus.ACCEPTED, HubTripStatus.ARRIVED_AT_SITE, HubTripStatus.IN_TRANSIT);

    private final OrderRepository orderRepository;
    private final ReturnRequestRepository returnRequestRepository;
    private final PreOrderRepository preOrderRepository;
    private final HubTripRepository hubTripRepository;
    private final UserRepository userRepository;

    public static void requireActiveShipper(User user) {
        if (user == null) {
            throw new AppException(ErrorCode.USER_NOT_EXISTED);
        }
        if (user.getStatus() == UserStatus.LOCKED) {
            throw new AppException(ErrorCode.USER_LOCKED);
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new AppException(ErrorCode.USER_NOT_ACTIVE);
        }
    }

    public static boolean isExecutingHubTrip(HubTrip trip, LocalDate today) {
        if (trip == null || trip.getStatus() == null) {
            return false;
        }
        if (trip.getStatus() == HubTripStatus.ARRIVED_AT_SITE || trip.getStatus() == HubTripStatus.IN_TRANSIT) {
            return true;
        }
        if (trip.getStatus() == HubTripStatus.ACCEPTED) {
            LocalDate refDate = today != null ? today : LocalDate.now(com.sang.be_capnong.BE_CapNong.VN_ZONE);
            return trip.isConfirmed() && (trip.getPickupDate() == null || !refDate.isBefore(trip.getPickupDate()));
        }
        return false;
    }

    public void ensureCanAcceptHubTrip(int shipperId, LocalDate targetPickupDate) {
        ensureCanAccept(shipperId, TaskKind.HUB_TRIP, null, targetPickupDate, null);
    }

    public void ensureCanAcceptHubTrip(int shipperId, LocalDate targetPickupDate, Integer excludeTripId) {
        ensureCanAccept(shipperId, TaskKind.HUB_TRIP, null, targetPickupDate, excludeTripId);
    }

    /** Kiểm tra trước khi bắt đầu check-in / xuất phát chuyến xe tải: không đang giữ nhiệm vụ khác chưa xong */
    public void ensureCanExecuteHubTrip(int shipperId) {
        ensureCanExecuteHubTrip(shipperId, null);
    }

    public void ensureCanExecuteHubTrip(int shipperId, Integer currentTripId) {
        if (userRepository != null) {
            userRepository.findByIdForUpdate(shipperId).ifPresent(ShipperTaskGuard::requireActiveShipper);
        }
        boolean hasOrder = orderRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_ORDER_STATUSES);
        boolean hasReturn = returnRequestRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_RETURN_STATUSES)
                || hasPendingReturnDispute(shipperId);
        boolean hasPreOrder = preOrderRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_PRE_ORDER_STATUSES);
        boolean hasUnreturnedPreOrder = hasPendingDamagedReturn(shipperId);
        boolean hasOtherExecutingTrip = hubTripRepository
                .findByDriver_IdAndStatusIn(shipperId, List.of(HubTripStatus.ARRIVED_AT_SITE, HubTripStatus.IN_TRANSIT))
                .stream()
                .anyMatch(t -> currentTripId == null || t.getTripId() != currentTripId);
        if (hasOrder || hasReturn || hasPreOrder || hasUnreturnedPreOrder || hasOtherExecutingTrip) {
            throwBusy(shipperId, TaskKind.HUB_TRIP, describeBusy(hasOrder, hasReturn, hasOtherExecutingTrip, hasPreOrder, hasUnreturnedPreOrder));
        }
    }

    /** Kiểm tra trước khi lấy hàng chiến dịch tại Hub: không bị trùng chuyến xe tải đến ngày chạy hôm nay hoặc đơn thường/hoàn trả */
    public void ensureCanPickupPreOrder(int shipperId) {
        if (userRepository != null) {
            userRepository.findByIdForUpdate(shipperId).ifPresent(ShipperTaskGuard::requireActiveShipper);
        }
        LocalDate today = LocalDate.now(com.sang.be_capnong.BE_CapNong.VN_ZONE);
        boolean hasOrder = orderRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_ORDER_STATUSES);
        boolean hasReturn = returnRequestRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_RETURN_STATUSES)
                || hasPendingReturnDispute(shipperId);
        boolean hasUnreturnedPreOrder = hasPendingDamagedReturn(shipperId);
        boolean hasExecutingHubTrip = hubTripRepository.findByDriver_IdAndStatusIn(shipperId, ACTIVE_HUB_TRIP_STATUSES)
                .stream()
                .anyMatch(t -> isExecutingHubTrip(t, today));
        if (hasOrder || hasReturn || hasExecutingHubTrip || hasUnreturnedPreOrder) {
            throwBusy(shipperId, TaskKind.CAMPAIGN_PRE_ORDER, describeBusy(hasOrder, hasReturn, hasExecutingHubTrip, false, hasUnreturnedPreOrder));
        }
    }

    private boolean hasPendingDamagedReturn(int shipperId) {
        return preOrderRepository.existsByShipper_IdAndStatusAndReturnToHubRequiredTrueAndReturnedToHubAtIsNull(
                shipperId, PreOrderStatus.FAILED);
    }

    private boolean hasPendingReturnDispute(int shipperId) {
        return returnRequestRepository.existsByShipper_IdAndStatusAndPickedUpAtIsNotNull(
                shipperId, ReturnStatus.DISPUTED);
    }

    public boolean hasActiveNonHubTripTask(int shipperId) {
        boolean hasOrder = orderRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_ORDER_STATUSES);
        boolean hasReturn = returnRequestRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_RETURN_STATUSES)
                || hasPendingReturnDispute(shipperId);
        boolean hasPreOrder = preOrderRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_PRE_ORDER_STATUSES);
        return hasOrder || hasReturn || hasPreOrder || hasPendingDamagedReturn(shipperId);
    }

    public List<String> busyHubTripDatesExcludingCampaign(int shipperId, int excludeCampaignId) {
        LocalDate today = LocalDate.now(com.sang.be_capnong.BE_CapNong.VN_ZONE);
        return hubTripRepository.findByDriver_IdAndStatusIn(shipperId, ACTIVE_HUB_TRIP_STATUSES).stream()
                .filter(t -> t.getCampaign() == null || t.getCampaign().getCampaignId() != excludeCampaignId)
                .map(t -> isExecutingHubTrip(t, today) ? "EXECUTING"
                        : (t.getPickupDate() != null ? t.getPickupDate().toString() : "ANY"))
                .distinct()
                .toList();
    }

    public void ensureCanAccept(int shipperId, TaskKind target) {
        ensureCanAccept(shipperId, target, null, null, null);
    }

    public void ensureCanAcceptPreOrder(int shipperId, Integer targetHubId) {
        ensureCanAccept(shipperId, TaskKind.CAMPAIGN_PRE_ORDER, targetHubId, null, null);
    }

    private void ensureCanAccept(int shipperId, TaskKind target, Integer targetHubId, LocalDate targetPickupDate, Integer excludeTripId) {
        if (userRepository != null) {
            userRepository.findByIdForUpdate(shipperId).ifPresent(ShipperTaskGuard::requireActiveShipper);
        }
        LocalDate today = LocalDate.now(com.sang.be_capnong.BE_CapNong.VN_ZONE);
        boolean hasOrder = orderRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_ORDER_STATUSES);
        boolean hasReturn = returnRequestRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_RETURN_STATUSES)
                || hasPendingReturnDispute(shipperId);
        boolean hasUnreturnedPreOrder = hasPendingDamagedReturn(shipperId);
        List<HubTrip> heldTrips = hubTripRepository.findByDriver_IdAndStatusIn(shipperId, ACTIVE_HUB_TRIP_STATUSES).stream()
                .filter(t -> excludeTripId == null || t.getTripId() != excludeTripId)
                .toList();
        boolean hasExecutingHubTrip = heldTrips.stream().anyMatch(t -> isExecutingHubTrip(t, today));

        if (target == TaskKind.HUB_TRIP) {
            if (hasExecutingHubTrip) {
                throwBusy(shipperId, target, "chuyến xe chở hàng ra hub đang thực hiện");
            }
            boolean sameDayConflict = heldTrips.stream().anyMatch(t ->
                    t.getPickupDate() == null || targetPickupDate == null || Objects.equals(t.getPickupDate(), targetPickupDate)
            );
            if (sameDayConflict) {
                throwBusy(shipperId, target, "chuyến xe chở hàng ra hub trùng ngày lấy hàng");
            }
            boolean isFutureScheduled = targetPickupDate != null && targetPickupDate.isAfter(today);
            if (!isFutureScheduled) {
                boolean hasPreOrder = preOrderRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_PRE_ORDER_STATUSES);
                if (hasOrder || hasReturn || hasPreOrder || hasUnreturnedPreOrder) {
                    throwBusy(shipperId, target, describeBusy(hasOrder, hasReturn, false, hasPreOrder, hasUnreturnedPreOrder));
                }
            }
            return;
        }

        if (target != TaskKind.CAMPAIGN_PRE_ORDER) {
            boolean hasPreOrder = preOrderRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_PRE_ORDER_STATUSES);
            if (hasOrder || hasReturn || hasExecutingHubTrip || hasPreOrder || hasUnreturnedPreOrder) {
                throwBusy(shipperId, target, describeBusy(hasOrder, hasReturn, hasExecutingHubTrip, hasPreOrder, hasUnreturnedPreOrder));
            }
            return;
        }

        if (hasOrder || hasReturn || hasExecutingHubTrip || hasUnreturnedPreOrder) {
            throwBusy(shipperId, target, describeBusy(hasOrder, hasReturn, hasExecutingHubTrip, false, hasUnreturnedPreOrder));
        }

        List<PreOrder> held = preOrderRepository.findByShipper_IdAndStatusIn(shipperId, ACTIVE_PRE_ORDER_STATUSES);
        boolean alreadyDeparted = held.stream().anyMatch(p -> p.getStatus() == PreOrderStatus.SHIPPING || p.getPickedUpAt() != null);
        if (alreadyDeparted) {
            throwBusy(shipperId, target, "đơn chiến dịch đang đi giao");
        }
        if (!held.isEmpty()) {
            boolean differentHub = held.stream()
                    .map(p -> p.getHub() != null ? p.getHub().getHubId()
                            : (p.getCampaign() != null ? -p.getCampaign().getCampaignId() : null))
                    .anyMatch(existingKey -> !Objects.equals(existingKey, targetHubId));
            if (differentHub) {
                throwBusy(shipperId, target, "đơn chiến dịch đang chờ lấy ở Hub khác");
            }
        }
    }

    private String describeBusy(boolean hasOrder, boolean hasReturn, boolean hasHubTrip, boolean hasPreOrder, boolean hasUnreturnedPreOrder) {
        if (hasOrder) return "đơn hàng đang giao";
        if (hasReturn) return "đơn hoàn trả đang xử lý";
        if (hasHubTrip) return "chuyến xe chở hàng ra hub";
        if (hasUnreturnedPreOrder) return "đơn chiến dịch hỏng cần hoàn về Hub";
        if (hasPreOrder) return "đơn chiến dịch tại hub";
        return "nhiệm vụ khác";
    }

    private void throwBusy(int shipperId, TaskKind target, String currentTask) {
        log.warn("[ShipperTaskGuard] Shipper #{} blocked accepting {}: currently holding {}", shipperId, target, currentTask);
        throw new AppException(
                ErrorCode.SHIPPER_HAS_ACTIVE_ORDER,
                "Bạn đang thực hiện " + currentTask + ". Vui lòng hoàn tất trước khi nhận nhiệm vụ mới."
        );
    }
}
