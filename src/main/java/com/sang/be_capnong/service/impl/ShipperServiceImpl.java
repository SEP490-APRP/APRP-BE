package com.sang.be_capnong.service.impl;

import com.sang.be_capnong.dto.request.ShipperLocationRequest;
import com.sang.be_capnong.dto.request.ShipperStatusRequest;
import com.sang.be_capnong.dto.response.ShipperLocationResponse;
import com.sang.be_capnong.dto.response.ShipperStatusResponse;
import com.sang.be_capnong.entity.Order;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.entity.ReturnRequest;
import com.sang.be_capnong.entity.ShipperLocation;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.OrderStatus;
import com.sang.be_capnong.enums.PreOrderStatus;
import com.sang.be_capnong.enums.ReturnStatus;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.OrderRepository;
import com.sang.be_capnong.repository.PreOrderRepository;
import com.sang.be_capnong.repository.ReturnRequestRepository;
import com.sang.be_capnong.repository.ShipperLocationRepository;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.service.AdminScopeService;
import com.sang.be_capnong.service.GoogleMapService;
import com.sang.be_capnong.service.ShipperService;
import com.sang.be_capnong.util.GeoUtils;
import com.sang.be_capnong.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.Principal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class ShipperServiceImpl implements ShipperService {

    private final ShipperLocationRepository shipperLocationRepository;
    private final UserRepository userRepository;
    private final OrderRepository orderRepository;
    private final PreOrderRepository preOrderRepository;
    private final ReturnRequestRepository returnRequestRepository;
    private final GoogleMapService googleMapService;
    private final AdminScopeService adminScopeService;

    /** Quá số giây này không có heartbeat thì coi như offline */
    @Value("${capnong.dispatch.heartbeat-timeout-seconds:300}")
    private int heartbeatTimeoutSeconds;

    private User getCurrentUser() {
        return userRepository.findById(SecurityUtils.getCurrentUserId())
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));
    }

    /** Mỗi shipper dùng 1 dòng; dữ liệu cũ có thể có nhiều dòng nên luôn lấy dòng mới nhất */
    private ShipperLocation findOrNew(User shipper) {
        return shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(shipper)
                .orElse(ShipperLocation.builder().shipper(shipper).build());
    }

    // ───────────────────────────── Trực tuyến ─────────────────────────────

    @Override
    @Transactional
    public void goOnlineCurrentShipper(ShipperStatusRequest request) {
        User shipper = getCurrentUser();
        com.sang.be_capnong.service.ShipperTaskGuard.requireActiveShipper(shipper);
        if (request == null || !com.sang.be_capnong.util.GeoUtils.isValidCoordinate(request.getLatitude(), request.getLongitude())) {
            throw new AppException(ErrorCode.DELIVERY_LOCATION_REQUIRED);
        }
        ShipperLocation location = findOrNew(shipper);
        boolean wasOnline = Boolean.TRUE.equals(location.getOnline());
        LocalDateTime now = LocalDateTime.now();
        location.setLatitude(request.getLatitude());
        location.setLongitude(request.getLongitude());
        location.setUpdatedAt(now);
        location.setLastSeenAt(now);
        location.setOnline(true);
        location.setGpsOff(false);
        shipperLocationRepository.save(location);
        if (!wasOnline) {
            log.info("Shipper {} went online at {}, {}", shipper.getId(), request.getLatitude(), request.getLongitude());
        }
    }

    @Override
    @Transactional
    public void goOfflineCurrentShipper() {
        User shipper = getCurrentUser();
        List<ShipperLocation> locs = shipperLocationRepository.findByShipperOrderByUpdatedAtDesc(shipper);
        for (ShipperLocation location : locs) {
            if (Boolean.TRUE.equals(location.getOnline())) {
                // Không xoá dòng: đơn đang giao vẫn cần vị trí cuối để theo dõi
                location.setOnline(false);
                shipperLocationRepository.save(location);
            }
        }
        log.info("Shipper {} went offline", shipper.getId());
    }

    @Override
    @Transactional(readOnly = true)
    public ShipperStatusResponse getCurrentShipperStatus() {
        User shipper = getCurrentUser();
        return shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(shipper)
                .filter(this::isFresh)
                .map(loc -> ShipperStatusResponse.builder()
                        .isOnline(true)
                        .latitude(loc.getLatitude())
                        .longitude(loc.getLongitude())
                        .updatedAt(loc.getUpdatedAt())
                        .build())
                .orElse(ShipperStatusResponse.builder().isOnline(false).build());
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isOnline(int shipperId) {
        return userRepository.findById(shipperId)
                .flatMap(shipperLocationRepository::findFirstByShipperOrderByUpdatedAtDesc)
                .map(this::isFresh)
                .orElse(false);
    }

    @Override
    @Transactional(readOnly = true)
    public double[] getLastPosition(int shipperId) {
        return userRepository.findById(shipperId)
                .flatMap(shipperLocationRepository::findFirstByShipperOrderByUpdatedAtDesc)
                .filter(l -> com.sang.be_capnong.util.GeoUtils.isValidCoordinate(l.getLatitude(), l.getLongitude()))
                .map(l -> new double[]{l.getLatitude(), l.getLongitude()})
                .orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public double[] getFreshPosition(int shipperId) {
        LocalDateTime freshCutoff = LocalDateTime.now().minusMinutes(2);
        return userRepository.findById(shipperId)
                .flatMap(shipperLocationRepository::findFirstByShipperOrderByUpdatedAtDesc)
                .filter(l -> !Boolean.TRUE.equals(l.getGpsOff()))
                .filter(l -> l.getUpdatedAt() != null && !l.getUpdatedAt().isBefore(freshCutoff))
                .filter(l -> com.sang.be_capnong.util.GeoUtils.isValidCoordinate(l.getLatitude(), l.getLongitude()))
                .map(l -> new double[]{l.getLatitude(), l.getLongitude()})
                .orElse(null);
    }

    @Override
    @Transactional
    public int markStaleShippersOffline() {
        List<ShipperLocation> stale = shipperLocationRepository.findByOnlineTrueAndLastSeenAtBefore(
                LocalDateTime.now().minusSeconds(heartbeatTimeoutSeconds));
        stale.forEach(l -> l.setOnline(false));
        shipperLocationRepository.saveAll(stale);
        return stale.size();
    }

    private boolean isFresh(ShipperLocation l) {
        return Boolean.TRUE.equals(l.getOnline()) && l.getLastSeenAt() != null
                && l.getLastSeenAt().isAfter(LocalDateTime.now().minusSeconds(heartbeatTimeoutSeconds));
    }

    // ───────────────────────────── Vị trí realtime ─────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public boolean canPublishLocation(Integer orderId, Principal principal) {
        if (orderId == null || principal == null) {
            return false;
        }
        Integer userId;
        try {
            userId = Integer.parseInt(principal.getName());
        } catch (NumberFormatException e) {
            return false;
        }
        java.util.Optional<Order> orderOpt = orderRepository.findById(orderId);
        if (orderOpt.isPresent()) {
            boolean deliveryShipper = orderOpt
                    .filter(o -> o.getShipper() != null
                            && o.getShipper().getId() == userId
                            && o.getShipper().getStatus() == UserStatus.ACTIVE)
                    .filter(o -> o.getStatus() == OrderStatus.SHIPPING
                            || o.getStatus() == OrderStatus.PICKED_UP
                            || o.getStatus() == OrderStatus.RETURNING_TO_SHOP)
                    .isPresent();
            // Đơn hoàn trả: shipper nhận yêu cầu hoàn đang đi lấy/chở hàng hoàn cũng được phát vị trí
            return deliveryShipper || activeReturnOf(orderId, userId).isPresent();
        }
        return canPublishPreOrderLocation(orderId, principal);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean canPublishPreOrderLocation(Integer preOrderId, Principal principal) {
        if (preOrderId == null || principal == null) {
            return false;
        }
        int userId;
        try {
            userId = Integer.parseInt(principal.getName());
        } catch (NumberFormatException e) {
            return false;
        }
        return preOrderRepository.findById(preOrderId)
                .filter(p -> p.getShipper() != null
                        && p.getShipper().getId() == userId
                        && p.getShipper().getStatus() == UserStatus.ACTIVE)
                .filter(p -> p.getStatus() == PreOrderStatus.SHIPPING
                        || p.getStatus() == PreOrderStatus.READY)
                .isPresent();
    }

    @Override
    @Transactional
    public ShipperLocationResponse updatePreOrderLocation(ShipperLocationRequest request, Principal principal) {
        if (request == null) return null;
        Integer targetId = request.getPreOrderId() != null ? request.getPreOrderId() : request.getOrderId();
        if (!canPublishPreOrderLocation(targetId, principal)) {
            return null;
        }
        User shipper = userRepository.findById(Integer.parseInt(principal.getName())).orElse(null);
        if (shipper == null || shipper.getStatus() != UserStatus.ACTIVE) {
            return null;
        }
        PreOrder preOrder = targetId != null ? preOrderRepository.findById(targetId).orElse(null) : null;
        if (preOrder == null) return null;

        boolean gpsOffReq = Boolean.TRUE.equals(request.getGpsOff());
        if (!gpsOffReq && !isValidCoordinate(request.getLatitude(), request.getLongitude())) {
            log.warn("[ShipperService] Rejected invalid pre-order coords ({}, {}) for #{}",
                    request.getLatitude(), request.getLongitude(), targetId);
            return null;
        }

        ShipperLocation location = findOrNew(shipper);
        LocalDateTime now = LocalDateTime.now();
        String derivedPhase = preOrderPhase(preOrder);
        location.setOrder(null);
        location.setHubTrip(null);
        location.setDeliveryPhase(derivedPhase);
        location.setUpdatedAt(now);
        location.setLastSeenAt(now);
        if (location.getOnline() == null) {
            location.setOnline(false);
        }
        if (gpsOffReq) {
            location.setGpsOff(true);
            shipperLocationRepository.save(location);
            return buildPreOrderLocationResponse(preOrder, shipper, null, request.getIsFake(), true, derivedPhase, false);
        }

        location.setLatitude(request.getLatitude());
        location.setLongitude(request.getLongitude());
        location.setGpsOff(false);
        shipperLocationRepository.save(location);
        return buildPreOrderLocationResponse(preOrder, shipper, location, request.getIsFake(), false, derivedPhase, true);
    }

    @Override
    @Transactional
    public ShipperLocationResponse updateLocation(ShipperLocationRequest request, Principal principal) {
        if (!canPublishLocation(request.getOrderId(), principal)) {
            log.warn("[ShipperService] Rejected location update for order {} from principal {}",
                    request.getOrderId(), principal != null ? principal.getName() : null);
            return null;
        }
        User shipper = userRepository.findById(Integer.parseInt(principal.getName())).orElse(null);
        return shipper == null ? null : updateLocationByShipper(shipper, request);
    }

    @Override
    @Transactional
    public ShipperLocationResponse updateLocationByShipper(User shipper, ShipperLocationRequest request) {
        Order order = request.getOrderId() != null ? orderRepository.findById(request.getOrderId()).orElse(null) : null;
        PreOrder preOrder = (order == null && request.getOrderId() != null)
                ? preOrderRepository.findById(request.getOrderId()).orElse(null) : null;

        ShipperLocation location = findOrNew(shipper);
        LocalDateTime now = LocalDateTime.now();
        location.setOrder(order);
        location.setHubTrip(null);
        boolean gpsOffReq = Boolean.TRUE.equals(request.getGpsOff());
        boolean hasValidCoords = !gpsOffReq && isValidCoordinate(request.getLatitude(), request.getLongitude());
        if (hasValidCoords) {
            location.setLatitude(request.getLatitude());
            location.setLongitude(request.getLongitude());
            location.setUpdatedAt(now);
        } else if (gpsOffReq) {
            location.setUpdatedAt(now);
        }
        // Suy diễn deliveryPhase từ trạng thái đơn trên server thay vì tin giá trị client gửi (tránh giả mạo phase)
        if (order != null) {
            ReturnRequest activeReturn = activeReturnOf(order.getOrderId(), shipper.getId()).orElse(null);
            location.setDeliveryPhase(activeReturn != null
                    ? returnPhaseOf(activeReturn.getStatus())
                    : phaseOf(order.getStatus()));
        } else if (preOrder != null) {
            location.setDeliveryPhase(preOrderPhase(preOrder));
        } else if (request.getDeliveryPhase() != null && !request.getDeliveryPhase().isBlank()) {
            location.setDeliveryPhase(request.getDeliveryPhase());
        }
        // Gửi vị trí cũng là heartbeat, nhưng không tự bật online
        location.setLastSeenAt(now);
        location.setGpsOff(gpsOffReq);
        if (location.getOnline() == null) {
            location.setOnline(false);
        }
        shipperLocationRepository.save(location);

        if (preOrder != null) {
            return buildPreOrderLocationResponse(preOrder, shipper, location, request.getIsFake(), request.getGpsOff(), preOrderPhase(preOrder), true);
        }

        return buildLocationResponse(order, shipper, location, request.getIsFake(), request.getGpsOff(), location.getDeliveryPhase());
    }

    @Override
    @Transactional
    public ShipperLocationResponse getShipperLocationByOrder(Integer orderId) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            return getShipperLocationByPreOrder(orderId);
        }

        // Phân quyền: chỉ Buyer của đơn, Shop của đơn, Shipper của đơn hoặc Admin mới được xem toạ độ
        Integer currentUserId = SecurityUtils.getCurrentUserIdOrNull();
        if (currentUserId != null && !SecurityUtils.isAdmin()) {
            boolean isBuyer = order.getBuyer() != null && order.getBuyer().getId() == currentUserId;
            boolean isShop = order.getShop() != null && order.getShop().getId() == currentUserId;
            boolean isShipper = order.getShipper() != null && order.getShipper().getId() == currentUserId;
            if (!isBuyer && !isShop && !isShipper) {
                throw new AppException(ErrorCode.UNAUTHORIZED);
            }
        }

        OrderStatus status = order.getStatus();
        boolean isFinished = status == OrderStatus.DELIVERED
                || status == OrderStatus.COMPLETED
                || status == OrderStatus.RETURNED_TO_SHOP
                || status == OrderStatus.CANCELLED
                || status == OrderStatus.FAILED;

        if (isFinished) {
            // Đơn đã giao xong/kết thúc: Ngắt tracking realtime, chỉ trả toạ độ điểm nhận hàng tĩnh và ảnh PoD
            return buildFinishedLocationResponse(order);
        }

        User shipper = order.getShipper();
        ShipperLocation location = null;
        if (shipper != null) {
            // Chỉ lấy toạ độ nếu nó thuộc đúng đơn hàng này; không fallback sang vị trí đơn khác
            location = shipperLocationRepository.findByShipperAndOrder_OrderId(shipper, orderId).orElse(null);
            if (location == null) {
                // Kiểm tra xem vị trí mới nhất của shipper có đang không gắn với đơn nào khác không
                ShipperLocation latest = shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(shipper).orElse(null);
                if (latest != null && (latest.getOrder() == null || latest.getOrder().getOrderId() == orderId)) {
                    location = latest;
                }
            }
        }
        if (location == null) {
            location = shipperLocationRepository.findTopByOrder_OrderIdOrderByUpdatedAtDesc(orderId).orElse(null);
        }

        String phase = location != null ? location.getDeliveryPhase() : null;
        if (phase == null || phase.isBlank()) {
            phase = phaseOf(order.getStatus());
        }
        return buildLocationResponse(order, shipper, location, false, false, phase);
    }

    @Override
    @Transactional
    public ShipperLocationResponse getShipperLocationByPreOrder(Integer preOrderId) {
        PreOrder preOrder = preOrderRepository.findById(preOrderId)
                .orElseThrow(() -> new AppException(ErrorCode.ORDER_NOT_FOUND));

        Integer currentUserId = SecurityUtils.getCurrentUserIdOrNull();
        if (currentUserId == null) {
            throw new AppException(ErrorCode.UNAUTHENTICATED);
        }
        if (SecurityUtils.isAdmin()) {
            AdminScopeService.AdminScopeType scope = adminScopeService.currentScope();
            if (scope == AdminScopeService.AdminScopeType.CAMPAIGN_ADMIN) {
                adminScopeService.requireCanAccessCampaign(preOrder.getCampaign().getCampaignId());
            } else if (scope == AdminScopeService.AdminScopeType.HUB_ADMIN) {
                if (preOrder.getHub() == null) {
                    throw new AppException(ErrorCode.HUB_ACCESS_DENIED);
                }
                adminScopeService.requireCanAccessHub(preOrder.getHub().getHubId());
            }
        } else {
            boolean isBuyer = preOrder.getBuyer() != null && preOrder.getBuyer().getId() == currentUserId;
            boolean isShipper = preOrder.getShipper() != null && preOrder.getShipper().getId() == currentUserId;
            if (!isBuyer && !isShipper) {
                throw new AppException(ErrorCode.UNAUTHORIZED);
            }
        }

        return buildPreOrderSnapshotFromEntity(preOrder, true);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public ShipperLocationResponse buildPreOrderTrackingSnapshot(Integer preOrderId) {
        if (preOrderId == null) return null;
        PreOrder preOrder = preOrderRepository.findById(preOrderId).orElse(null);
        if (preOrder == null) return null;
        return buildPreOrderSnapshotFromEntity(preOrder, false);
    }

    private ShipperLocationResponse buildPreOrderSnapshotFromEntity(PreOrder preOrder, boolean persistGeocode) {
        PreOrderStatus status = preOrder.getStatus();
        User shipper = preOrder.getShipper();
        boolean trackable = shipper != null && (status == PreOrderStatus.READY || status == PreOrderStatus.SHIPPING);

        ShipperLocation location = null;
        if (trackable) {
            location = shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(shipper)
                    .filter(l -> l.getOrder() == null && l.getHubTrip() == null)
                    .orElse(null);
        }

        boolean isGpsOff = false;
        if (trackable && location != null) {
            LocalDateTime cutoff = LocalDateTime.now().minusMinutes(10);
            boolean stale = location.getUpdatedAt() == null || location.getUpdatedAt().isBefore(cutoff);
            isGpsOff = Boolean.TRUE.equals(location.getGpsOff()) || stale;
        }

        String phase = preOrderPhase(preOrder);
        return buildPreOrderLocationResponse(preOrder, shipper, isGpsOff ? null : location, false, isGpsOff, phase, persistGeocode);
    }

    private static String preOrderPhase(PreOrder preOrder) {
        if (preOrder == null || preOrder.getStatus() == null) return "AT_SHOP";
        return switch (preOrder.getStatus()) {
            case READY -> {
                if (preOrder.getShipper() == null) yield "AT_SHOP";
                yield preOrder.getPickedUpAt() != null ? "TO_BUYER" : "TO_SHOP";
            }
            case SHIPPING -> "TO_BUYER";
            case DELIVERED -> "DELIVERED";
            case FAILED, CANCELLED -> "FAILED";
            default -> "AT_SHOP";
        };
    }

    private static boolean isValidCoordinate(Double lat, Double lng) {
        return lat != null && lng != null
                && Double.isFinite(lat) && Double.isFinite(lng)
                && lat >= -90.0 && lat <= 90.0
                && lng >= -180.0 && lng <= 180.0
                && !(Math.abs(lat) < 1e-6 && Math.abs(lng) < 1e-6);
    }

    private ShipperLocationResponse buildPreOrderLocationResponse(PreOrder preOrder, User shipper,
                                                                  ShipperLocation location, Boolean isFake,
                                                                  Boolean gpsOff, String deliveryPhase,
                                                                  boolean persistGeocode) {
        PreOrderStatus status = preOrder.getStatus();
        boolean isFinished = status == PreOrderStatus.DELIVERED
                || status == PreOrderStatus.CANCELLED
                || status == PreOrderStatus.FAILED;

        // Origin: Hub (nếu có) hoặc Collection Site của Campaign
        Double shopLat = null;
        Double shopLng = null;
        String shopName = null;
        String shopAddress = null;

        if (preOrder.getHub() != null) {
            shopName = "Hub " + preOrder.getHub().getName();
            shopAddress = preOrder.getHub().getAddress();
            shopLat = preOrder.getHub().getLatitude();
            shopLng = preOrder.getHub().getLongitude();
        } else if (preOrder.getCampaign() != null) {
            shopName = preOrder.getCampaign().getCollectionSiteName();
            shopAddress = preOrder.getCampaign().getCollectionSiteAddress();
            shopLat = preOrder.getCampaign().getCollectionSiteLatitude();
            shopLng = preOrder.getCampaign().getCollectionSiteLongitude();
        }

        if ((shopLat == null || shopLng == null) && shopAddress != null && !shopAddress.isBlank()) {
            double[] coords = geocode(shopAddress);
            if (coords != null) {
                shopLat = coords[0];
                shopLng = coords[1];
            }
        }
        if (shopLat == null || shopLng == null) {
            shopLat = 10.8500;
            shopLng = 106.7720;
        }

        // Destination: Buyer address
        Double destLat = preOrder.getShippingLatitude();
        Double destLng = preOrder.getShippingLongitude();
        String destAddress = preOrder.getShippingAddress();
        if ((destLat == null || destLng == null) && destAddress != null && !destAddress.isBlank()) {
            double[] coords = geocode(destAddress);
            if (coords != null) {
                destLat = coords[0];
                destLng = coords[1];
                preOrder.setShippingLatitude(destLat);
                preOrder.setShippingLongitude(destLng);
                if (persistGeocode) {
                    preOrderRepository.save(preOrder);
                }
            }
        }
        if (destLat == null || destLng == null) {
            destLat = 10.7725;
            destLng = 106.6578;
        }

        String shipperName = "Tài xế";
        String shipperPhone = "";
        String vehicleNumber = "";
        Integer shipperId = null;
        if (shipper != null) {
            shipperId = shipper.getId();
            shipperName = shipper.getFullName() != null ? shipper.getFullName() : "Tài xế";
            shipperPhone = shipper.getPhoneNumber() != null ? shipper.getPhoneNumber() : "";
            vehicleNumber = shipper.getVehicleNumber() != null ? shipper.getVehicleNumber() : "";
        }

        boolean trackable = !isFinished && shipper != null && (status == PreOrderStatus.READY || status == PreOrderStatus.SHIPPING);
        boolean isGpsOff = Boolean.TRUE.equals(gpsOff);

        Double lat = location != null ? location.getLatitude() : null;
        Double lng = location != null ? location.getLongitude() : null;
        LocalDateTime updatedAt = isFinished
                ? (status == PreOrderStatus.DELIVERED && preOrder.getDeliveredAt() != null
                    ? preOrder.getDeliveredAt()
                    : (status == PreOrderStatus.CANCELLED && preOrder.getCancelledAt() != null
                        ? preOrder.getCancelledAt()
                        : preOrder.getUpdatedAt()))
                : (location != null ? location.getUpdatedAt() : LocalDateTime.now());

        Double curLat;
        Double curLng;
        if (isFinished) {
            curLat = status == PreOrderStatus.CANCELLED ? null : destLat;
            curLng = status == PreOrderStatus.CANCELLED ? null : destLng;
        } else if (!trackable) {
            curLat = shopLat;
            curLng = shopLng;
        } else if (isGpsOff) {
            curLat = null;
            curLng = null;
        } else {
            curLat = lat != null ? lat : shopLat;
            curLng = lng != null ? lng : shopLng;
        }

        Double remainingKm;
        Integer etaMinutes;
        if ("DELIVERED".equals(deliveryPhase) || isFinished) {
            remainingKm = 0.0;
            etaMinutes = 0;
        } else if (!trackable || curLat == null || curLng == null) {
            remainingKm = null;
            etaMinutes = null;
        } else {
            boolean toShop = !"TO_BUYER".equals(deliveryPhase);
            double targetLat = toShop ? shopLat : destLat;
            double targetLng = toShop ? shopLng : destLng;
            remainingKm = GeoUtils.roadKm(curLat, curLng, targetLat, targetLng);
            etaMinutes = GeoUtils.etaMinutes(remainingKm);
        }

        boolean allowProof = status == PreOrderStatus.DELIVERED || status == PreOrderStatus.FAILED;
        List<String> proofUrls = allowProof && preOrder.getPodImageUrl() != null && !preOrder.getPodImageUrl().isBlank()
                ? List.of(preOrder.getPodImageUrl()) : List.of();
        String payMethod = preOrder.getRemainingAmount() != null && preOrder.getRemainingAmount().signum() > 0 ? "COD" : "PAYOS";

        return ShipperLocationResponse.builder()
                .orderId(preOrder.getPreOrderId())
                .shipperId(shipperId)
                .shipperName(shipperName)
                .shipperPhone(shipperPhone)
                .vehicleNumber(vehicleNumber)
                .latitude(curLat)
                .longitude(curLng)
                .updatedAt(updatedAt)
                .shopLatitude(shopLat)
                .shopLongitude(shopLng)
                .shopAddress(shopAddress)
                .shopName(shopName)
                .destinationLatitude(destLat)
                .destinationLongitude(destLng)
                .destinationAddress(destAddress)
                .recipientName(preOrder.getRecipientName() != null ? preOrder.getRecipientName() : (preOrder.getBuyer() != null ? preOrder.getBuyer().getFullName() : null))
                .recipientPhone(preOrder.getRecipientPhone() != null ? preOrder.getRecipientPhone() : (preOrder.getBuyer() != null ? preOrder.getBuyer().getPhoneNumber() : null))
                .orderStatus(status != null ? status.name() : "")
                .isFake(isFake)
                .gpsOff(isGpsOff)
                .deliveryPhase(deliveryPhase)
                .distanceKm(remainingKm)
                .estimatedMinutes(etaMinutes)
                .trackingActive(trackable)
                .proofImageUrls(proofUrls)
                .paymentMethod(payMethod)
                .codAmount(preOrder.getRemainingAmount())
                .totalAmount(preOrder.getTotalAmount())
                .build();
    }

    private ShipperLocationResponse buildFinishedLocationResponse(Order order) {
        Double shopLat = order.getShopLatitude() != null ? order.getShopLatitude() : 10.8500;
        Double shopLng = order.getShopLongitude() != null ? order.getShopLongitude() : 106.7720;
        Double destLat = order.getShippingLatitude() != null ? order.getShippingLatitude() : 10.7725;
        Double destLng = order.getShippingLongitude() != null ? order.getShippingLongitude() : 106.6578;

        User shipper = order.getShipper();
        String shipperName = shipper != null && shipper.getFullName() != null ? shipper.getFullName() : "Tài xế";
        String shipperPhone = shipper != null && shipper.getPhoneNumber() != null ? shipper.getPhoneNumber() : "";
        String vehicleNumber = shipper != null && shipper.getVehicleNumber() != null ? shipper.getVehicleNumber() : "";
        Integer shipperId = shipper != null ? shipper.getId() : null;

        String shopName = order.getShop() != null ? order.getShop().getShopName() : null;
        String shopAddress = order.getShop() != null ? order.getShop().getAddress() : null;

        LocalDateTime updatedAt = order.getDeliveredAt() != null
                ? order.getDeliveredAt()
                : (order.getFailedAt() != null
                        ? order.getFailedAt()
                        : (order.getCompletedAt() != null
                                ? order.getCompletedAt()
                                : (order.getCreatedAt() != null ? order.getCreatedAt() : LocalDateTime.now())));

        String phase = order.getStatus() == OrderStatus.FAILED || order.getStatus() == OrderStatus.CANCELLED
                ? "FAILED"
                : "DELIVERED";

        List<String> proofs = parseProofUrls(order.getDeliveryProofUrls());
        if (proofs.isEmpty() && (order.getStatus() == OrderStatus.FAILED || order.getStatus() == OrderStatus.RETURNED_TO_SHOP)) {
            proofs = parseProofUrls(order.getReturnToShopProofUrls());
            if (proofs.isEmpty()) {
                proofs = parseProofUrls(order.getFailProofUrls());
            }
        }
        BigDecimal codToCollect = "COD".equalsIgnoreCase(order.getPaymentMethod())
                ? (order.getTotalAmount() != null ? order.getTotalAmount() : BigDecimal.ZERO)
                        .subtract(order.getWalletPaidAmount() != null ? order.getWalletPaidAmount() : BigDecimal.ZERO)
                        .max(BigDecimal.ZERO)
                : BigDecimal.ZERO;

        return ShipperLocationResponse.builder()
                .orderId(order.getOrderId())
                .shipperId(shipperId)
                .shipperName(shipperName)
                .shipperPhone(shipperPhone)
                .vehicleNumber(vehicleNumber)
                .latitude(destLat)
                .longitude(destLng)
                .updatedAt(updatedAt)
                .shopLatitude(shopLat)
                .shopLongitude(shopLng)
                .shopAddress(shopAddress)
                .shopName(shopName)
                .destinationLatitude(destLat)
                .destinationLongitude(destLng)
                .destinationAddress(order.getShippingAddress())
                .recipientName(order.getRecipientName())
                .recipientPhone(order.getRecipientPhone())
                .orderStatus(order.getStatus() != null ? order.getStatus().name() : "")
                .isFake(false)
                .gpsOff(false)
                .deliveryPhase(phase)
                .distanceKm(0.0)
                .estimatedMinutes(0)
                .trackingActive(false)
                .proofImageUrls(proofs)
                .paymentMethod(order.getPaymentMethod())
                .codAmount(codToCollect)
                .totalAmount(order.getTotalAmount())
                .build();
    }

    @Override
    @Transactional
    public void detachOrderFromShipperLocation(int orderId) {
        List<ShipperLocation> locations = shipperLocationRepository.findByOrder_OrderId(orderId);
        for (ShipperLocation loc : locations) {
            loc.setOrder(null);
            loc.setDeliveryPhase("DELIVERED");
            shipperLocationRepository.save(loc);
        }
    }

    private List<String> parseProofUrls(String joined) {
        if (joined == null || joined.isBlank()) return Collections.emptyList();
        return Arrays.stream(joined.split("\n"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    /** Yêu cầu hoàn trả đang chờ shipper này lấy (RETURN_SHIPPING) hoặc đang chở về vườn (RETURN_PICKED_UP). */
    private java.util.Optional<ReturnRequest> activeReturnOf(int orderId, int shipperId) {
        return returnRequestRepository
                .findByOrderDetail_Order_OrderIdAndStatusIn(orderId,
                        List.of(ReturnStatus.RETURN_SHIPPING, ReturnStatus.RETURN_PICKED_UP))
                .stream()
                .filter(r -> r.getShipper() != null
                        && r.getShipper().getId() == shipperId
                        && r.getShipper().getStatus() == UserStatus.ACTIVE)
                .findFirst();
    }

    /** Hoàn trả: RETURN_SHIPPING = đang tới chỗ khách lấy hàng, RETURN_PICKED_UP = đang chở hàng về vườn */
    static String returnPhaseOf(ReturnStatus status) {
        return status == ReturnStatus.RETURN_PICKED_UP ? "TO_BUYER" : "TO_SHOP";
    }

    /** SHIPPING = đang tới nhà vườn lấy hàng, PICKED_UP = đang giao cho khách */
    static String phaseOf(OrderStatus status) {
        if (status == null) return "TO_SHOP";
        return switch (status) {
            case PICKED_UP -> "TO_BUYER";
            case RETURNING_TO_SHOP -> "RETURN_TO_SHOP";
            case DELIVERED, COMPLETED -> "DELIVERED";
            default -> "TO_SHOP";
        };
    }

    private ShipperLocationResponse buildLocationResponse(Order order, User shipper, ShipperLocation location,
                                                          Boolean isFake, Boolean gpsOff, String deliveryPhase) {
        Double lat = location != null ? location.getLatitude() : null;
        Double lng = location != null ? location.getLongitude() : null;
        LocalDateTime updatedAt = location != null ? location.getUpdatedAt() : LocalDateTime.now();

        String shipperName = "Tài xế";
        String shipperPhone = "";
        String vehicleNumber = "";
        Integer shipperId = null;
        if (shipper != null) {
            shipperId = shipper.getId();
            shipperName = shipper.getFullName() != null ? shipper.getFullName() : "Tài xế";
            shipperPhone = shipper.getPhoneNumber() != null ? shipper.getPhoneNumber() : "";
            vehicleNumber = shipper.getVehicleNumber() != null ? shipper.getVehicleNumber() : "";
        }

        Double shopLat = order != null ? order.getShopLatitude() : null;
        Double shopLng = order != null ? order.getShopLongitude() : null;
        String shopAddress = null;
        String shopName = null;
        if (order != null && order.getShop() != null) {
            shopAddress = order.getShop().getAddress();
            shopName = order.getShop().getShopName();
        }
        if ((shopLat == null || shopLng == null) && shopAddress != null && !shopAddress.isBlank()) {
            double[] coords = geocode(shopAddress);
            if (coords != null) {
                shopLat = coords[0];
                shopLng = coords[1];
                order.setShopLatitude(shopLat);
                order.setShopLongitude(shopLng);
                orderRepository.save(order);
            }
        }
        if (shopLat == null || shopLng == null) {
            shopLat = 10.8500; // Linh Chiểu, TP. Thủ Đức
            shopLng = 106.7720;
        }

        Double destLat = order != null ? order.getShippingLatitude() : null;
        Double destLng = order != null ? order.getShippingLongitude() : null;
        String destAddress = order != null ? order.getShippingAddress() : null;
        if ((destLat == null || destLng == null) && destAddress != null && !destAddress.isBlank()) {
            double[] coords = geocode(destAddress);
            if (coords != null) {
                destLat = coords[0];
                destLng = coords[1];
                order.setShippingLatitude(destLat);
                order.setShippingLongitude(destLng);
                orderRepository.save(order);
            }
        }
        if (destLat == null || destLng == null) {
            destLat = 10.7725; // 268 Lý Thường Kiệt, Q10
            destLng = 106.6578;
        }

        double curLat = lat != null ? lat : shopLat;
        double curLng = lng != null ? lng : shopLng;

        // Quãng đường còn lại và ETA của chặng hiện tại
        Double remainingKm;
        Integer etaMinutes;
        if ("DELIVERED".equals(deliveryPhase)) {
            remainingKm = 0.0;
            etaMinutes = 0;
        } else {
            boolean toShop = !"TO_BUYER".equals(deliveryPhase);
            double targetLat = toShop ? shopLat : destLat;
            double targetLng = toShop ? shopLng : destLng;
            remainingKm = GeoUtils.roadKm(curLat, curLng, targetLat, targetLng);
            etaMinutes = GeoUtils.etaMinutes(remainingKm);
        }

        boolean isFinished = order != null && (order.getStatus() == OrderStatus.DELIVERED
                || order.getStatus() == OrderStatus.COMPLETED
                || order.getStatus() == OrderStatus.FAILED
                || order.getStatus() == OrderStatus.RETURNED_TO_SHOP
                || order.getStatus() == OrderStatus.CANCELLED);

        BigDecimal orderCodToCollect = order != null && "COD".equalsIgnoreCase(order.getPaymentMethod())
                ? (order.getTotalAmount() != null ? order.getTotalAmount() : BigDecimal.ZERO)
                        .subtract(order.getWalletPaidAmount() != null ? order.getWalletPaidAmount() : BigDecimal.ZERO)
                        .max(BigDecimal.ZERO)
                : BigDecimal.ZERO;

        return ShipperLocationResponse.builder()
                .orderId(order != null ? order.getOrderId() : null)
                .shipperId(shipperId)
                .shipperName(shipperName)
                .shipperPhone(shipperPhone)
                .vehicleNumber(vehicleNumber)
                .latitude(curLat)
                .longitude(curLng)
                .updatedAt(updatedAt)
                .shopLatitude(shopLat)
                .shopLongitude(shopLng)
                .shopAddress(shopAddress)
                .shopName(shopName)
                .destinationLatitude(destLat)
                .destinationLongitude(destLng)
                .destinationAddress(destAddress)
                .recipientName(order != null ? order.getRecipientName() : null)
                .recipientPhone(order != null ? order.getRecipientPhone() : null)
                .orderStatus(order != null && order.getStatus() != null ? order.getStatus().name() : "")
                .isFake(isFake)
                .gpsOff(gpsOff)
                .deliveryPhase(deliveryPhase)
                .distanceKm(remainingKm)
                .estimatedMinutes(etaMinutes)
                .trackingActive(!isFinished)
                .proofImageUrls(parseProofUrls(order != null ? order.getDeliveryProofUrls() : null))
                .paymentMethod(order != null ? order.getPaymentMethod() : null)
                .codAmount(orderCodToCollect)
                .totalAmount(order != null ? order.getTotalAmount() : null)
                .build();
    }

    private double[] geocode(String address) {
        try {
            double[] coords = googleMapService.geocodeAddress(address);
            return coords != null && coords.length == 2 ? coords : null;
        } catch (Exception e) {
            log.warn("Geocode address error: {}", e.getMessage());
            return null;
        }
    }
}
