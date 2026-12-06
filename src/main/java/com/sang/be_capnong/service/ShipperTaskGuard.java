package com.sang.be_capnong.service;

import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.enums.HubTripStatus;
import com.sang.be_capnong.enums.OrderStatus;
import com.sang.be_capnong.enums.PreOrderStatus;
import com.sang.be_capnong.enums.ReturnStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.HubTripRepository;
import com.sang.be_capnong.repository.OrderRepository;
import com.sang.be_capnong.repository.PreOrderRepository;
import com.sang.be_capnong.repository.ReturnRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/**
 * Ràng buộc mỗi tài xế chỉ thực hiện 1 loại nhiệm vụ giao nhận tại 1 thời điểm:
 * 1 đơn thường, 1 đơn hoàn trả, 1 đợt giao đơn chiến dịch từ cùng 1 Hub (cho phép gom nhiều PreOrder cùng Hub),
 * hoặc 1 chuyến xe tải chở hàng ra Hub.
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
            List.of(HubTripStatus.ACCEPTED, HubTripStatus.IN_TRANSIT);

    private final OrderRepository orderRepository;
    private final ReturnRequestRepository returnRequestRepository;
    private final PreOrderRepository preOrderRepository;
    private final HubTripRepository hubTripRepository;

    public void ensureCanAccept(int shipperId, TaskKind target) {
        ensureCanAccept(shipperId, target, null);
    }

    public void ensureCanAcceptPreOrder(int shipperId, Integer targetHubId) {
        ensureCanAccept(shipperId, TaskKind.CAMPAIGN_PRE_ORDER, targetHubId);
    }

    private void ensureCanAccept(int shipperId, TaskKind target, Integer targetHubId) {
        boolean hasOrder = orderRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_ORDER_STATUSES);
        boolean hasReturn = returnRequestRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_RETURN_STATUSES);
        boolean hasHubTrip = hubTripRepository.existsByDriver_IdAndStatusIn(shipperId, ACTIVE_HUB_TRIP_STATUSES);

        if (target != TaskKind.CAMPAIGN_PRE_ORDER) {
            boolean hasPreOrder = preOrderRepository.existsByShipper_IdAndStatusIn(shipperId, ACTIVE_PRE_ORDER_STATUSES);
            if (hasOrder || hasReturn || hasHubTrip || hasPreOrder) {
                throwBusy(shipperId, target, describeBusy(hasOrder, hasReturn, hasHubTrip, hasPreOrder));
            }
            return;
        }

        if (hasOrder || hasReturn || hasHubTrip) {
            throwBusy(shipperId, target, describeBusy(hasOrder, hasReturn, hasHubTrip, false));
        }

        List<PreOrder> held = preOrderRepository.findByShipper_IdAndStatusIn(shipperId, ACTIVE_PRE_ORDER_STATUSES);
        boolean alreadyDeparted = held.stream().anyMatch(p -> p.getStatus() == PreOrderStatus.SHIPPING || p.getPickedUpAt() != null);
        if (alreadyDeparted) {
            throwBusy(shipperId, target, "đơn chiến dịch đang đi giao");
        }
        if (targetHubId != null) {
            boolean differentHub = held.stream()
                    .map(p -> p.getHub() != null ? p.getHub().getHubId() : null)
                    .anyMatch(existingHubId -> existingHubId != null && !Objects.equals(existingHubId, targetHubId));
            if (differentHub) {
                throwBusy(shipperId, target, "đơn chiến dịch đang chờ lấy ở Hub khác");
            }
        }
    }

    private String describeBusy(boolean hasOrder, boolean hasReturn, boolean hasHubTrip, boolean hasPreOrder) {
        if (hasOrder) return "đơn hàng đang giao";
        if (hasReturn) return "đơn hoàn trả đang xử lý";
        if (hasHubTrip) return "chuyến xe chở hàng ra hub";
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
