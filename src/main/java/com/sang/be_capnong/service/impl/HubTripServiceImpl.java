package com.sang.be_capnong.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashSet;
import com.sang.be_capnong.dto.request.hub.HubPhotoRequest;
import com.sang.be_capnong.dto.request.hub.HubTripBoxRequest;
import com.sang.be_capnong.dto.request.hub.HubTripLocationActionRequest;
import com.sang.be_capnong.dto.request.hub.HubTripShortageRequest;
import com.sang.be_capnong.dto.request.hub.HubTripStop;
import com.sang.be_capnong.dto.request.hub.HubTripSyncRequest;
import com.sang.be_capnong.dto.response.hub.HubTripBox;
import com.sang.be_capnong.dto.response.hub.HubTripResponse;
import com.sang.be_capnong.entity.Campaign;
import com.sang.be_capnong.entity.CampaignDeposit;
import com.sang.be_capnong.entity.HubTrip;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.entity.ShipperLocation;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.CampaignDepositStatus;
import com.sang.be_capnong.enums.CampaignStatus;
import com.sang.be_capnong.enums.HubTripStatus;
import com.sang.be_capnong.enums.PreOrderStatus;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.enums.VehicleType;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.CampaignDepositRepository;
import com.sang.be_capnong.repository.CampaignRepository;
import com.sang.be_capnong.repository.HubTripRepository;
import com.sang.be_capnong.repository.PreOrderRepository;
import com.sang.be_capnong.repository.ShipperLocationRepository;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.util.GeoUtils;
import java.util.LinkedHashMap;
import com.sang.be_capnong.service.AdminScopeService;
import com.sang.be_capnong.service.NotificationService;
import com.sang.be_capnong.service.campaign.CampaignEscrowService;
import com.sang.be_capnong.service.campaign.CampaignShippingCalculator;
import com.sang.be_capnong.service.campaign.HubTripFeeCalculator;
import com.sang.be_capnong.service.campaign.HubTripService;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Chuyến xe chở hàng từ điểm tập kết ra hub:
 * admin lập kế hoạch (kêu gọi trước, chốt sau khi cân), tài xế nhận chuyến / lấy hàng / giao tới hub.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class HubTripServiceImpl implements HubTripService {

    /** Cột notifications.title dài tối đa 50 ký tự */
    private static final int TITLE_MAX = 50;
    private static final String NOTI_TYPE = "HUB_TRIP";
    public static final String NOTI_ARRIVED_SITE = "HUB_TRIP_ARRIVED_SITE";
    public static final String NOTI_IN_TRANSIT = "HUB_TRIP_IN_TRANSIT";
    public static final String NOTI_NEXT_LEG = "HUB_TRIP_NEXT_LEG";
    public static final String NOTI_ARRIVED_HUB = "HUB_TRIP_ARRIVED_HUB";

    HubTripRepository tripRepository;
    CampaignRepository campaignRepository;
    UserRepository userRepository;
    NotificationService notificationService;
    ObjectMapper objectMapper;
    HubTripFeeCalculator feeCalculator;
    CampaignEscrowService escrowService;
    CampaignShippingCalculator shippingCalculator;
    PreOrderRepository preOrderRepository;
    CampaignDepositRepository depositRepository;
    com.sang.be_capnong.repository.DeliveryHubRepository hubRepository;
    AdminScopeService adminScopeService;
    com.sang.be_capnong.service.ShipperTaskGuard shipperTaskGuard;
    ShipperLocationRepository shipperLocationRepository;

    @org.springframework.beans.factory.annotation.Autowired
    @lombok.experimental.NonFinal
    com.sang.be_capnong.service.campaign.HubTripTrackingService hubTripTrackingService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @lombok.experimental.NonFinal
    com.sang.be_capnong.repository.WalletRepository walletRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @lombok.experimental.NonFinal
    com.sang.be_capnong.service.GoogleMapService googleMapService;

    /** Phí dịch vụ trên cước xe ra hub: mặc định 0, tài xế nhận đủ cước theo bảng giá xe tải */
    @Value("${capnong.campaign.hubtrip.fee-rate:0}")
    @lombok.experimental.NonFinal
    BigDecimal serviceFeeRate = BigDecimal.ZERO;

    @Value("${capnong.order.geofence-radius-meters:500}")
    @lombok.experimental.NonFinal
    double geofenceRadiusMeters = 500;

    // ═════════════════════════════ ADMIN ═════════════════════════════

    @Override
    @Transactional(readOnly = true)
    public List<HubTripResponse> listForCampaign(int campaignId) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        return tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED).stream()
                .map(this::toResponse).toList();
    }

    /**
     * Đồng bộ kế hoạch xe với các chuyến đã lưu theo số thứ tự xe. Chuyến đã lấy hàng / đã giao không bị đổi.
     * Chuyến không còn trong kế hoạch bị huỷ (báo tài xế nếu đã nhận).
     */
    @Override
    @Transactional
    public List<HubTripResponse> sync(int campaignId, HubTripSyncRequest request) {
        adminScopeService.requireCanAccessCampaign(campaignId);
        Campaign c = campaignRepository.findByIdForUpdate(campaignId)
                .orElseThrow(() -> new AppException(ErrorCode.CAMPAIGN_NOT_FOUND));
        if (request == null) throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        boolean confirm = Boolean.TRUE.equals(request.getConfirmed());
        // Đóng gói và phân phối hết đơn trên các chuyến đang chốt rồi mới chốt xe: tài xế tới là có thùng để nhận
        if (request.getTrips() != null) {
            List<Integer> ids = request.getTrips().stream()
                    .filter(pt -> confirm || Boolean.TRUE.equals(pt.getConfirmed()))
                    .filter(t -> t.getStops() != null).flatMap(t -> t.getStops().stream())
                    .filter(s -> s.getOrderIds() != null).flatMap(s -> s.getOrderIds().stream()).toList();
            if (!ids.isEmpty() && preOrderRepository.findAllById(ids).stream()
                    .anyMatch(p -> p.getStatus() == PreOrderStatus.DEPOSIT_PAID || p.getStatus() == PreOrderStatus.PROCESSING)) {
                throw new AppException(ErrorCode.CAMPAIGN_ORDERS_NOT_PACKED);
            }
        }
        LocalDate pickup = parseDate(request.getPickupDate());
        LocalDateTime now = LocalDateTime.now();
        List<HubTrip> existingRaw = tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED);
        List<HubTrip> existing = new ArrayList<>();
        Map<Integer, HubTrip> byNo = new LinkedHashMap<>();
        Set<Integer> seenOrderIds = new HashSet<>();
        for (HubTrip raw : existingRaw) {
            HubTrip locked = lock(raw.getTripId());
            existing.add(locked);
            byNo.put(locked.getTripNo(), locked);
            if (isTripLockedForSync(locked) && locked.getStopsJson() != null) {
                for (HubTripStop existingStop : readStops(locked.getStopsJson())) {
                    if (existingStop.getOrderIds() != null) {
                        seenOrderIds.addAll(existingStop.getOrderIds());
                    }
                }
            }
        }

        // Chuẩn bị kiểm tra đơn hợp lệ thuộc chiến dịch trước khi lưu
        List<Integer> requestedOrderIds = (request.getTrips() == null ? List.<HubTripSyncRequest.Trip>of() : request.getTrips()).stream()
                .filter(pt -> pt.getTripNo() != null && pt.getTripNo() >= 1)
                .filter(pt -> pt.getStops() != null)
                .flatMap(pt -> pt.getStops().stream())
                .filter(s -> s.getOrderIds() != null)
                .flatMap(s -> s.getOrderIds().stream())
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Integer, PreOrder> validOrders = requestedOrderIds.isEmpty() ? Map.of()
                : preOrderRepository.findAllById(requestedOrderIds).stream()
                        .collect(Collectors.toMap(PreOrder::getPreOrderId, o -> o, (a, b) -> a));

        Set<Integer> planned = new HashSet<>();
        List<HubTripSyncRequest.Trip> unlockedForLastMilePay = new ArrayList<>();
        for (HubTripSyncRequest.Trip pt : request.getTrips() == null ? List.<HubTripSyncRequest.Trip>of() : request.getTrips()) {
            if (pt.getTripNo() == null || pt.getTripNo() < 1) continue;
            planned.add(pt.getTripNo());
            HubTrip t = byNo.get(pt.getTripNo());
            User chosen = pt.getDriverId() == null ? null : findDriver(pt.getDriverId());
            if (t == null) {
                t = HubTrip.builder().campaign(c).tripNo(pt.getTripNo()).status(HubTripStatus.OPEN).createdAt(now).build();
            } else if (isTripLockedForSync(t)) {
                continue; // đã có mặt tại điểm tập kết / đang chạy / đã giao: giữ nguyên
            }
            List<HubTripStop> cleanStops = new ArrayList<>();
            if (pt.getStops() != null) {
                for (HubTripStop s : pt.getStops()) {
                    if (s == null) continue;
                    List<Integer> cleanOrderIds = new ArrayList<>();
                    if (s.getOrderIds() != null) {
                        for (Integer oid : s.getOrderIds()) {
                            if (oid == null) continue;
                            if (!seenOrderIds.add(oid)) {
                                throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
                            }
                            PreOrder po = validOrders.get(oid);
                            if (po == null || po.getCampaign() == null || po.getCampaign().getCampaignId() != campaignId) {
                                throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
                            }
                            if (s.getHubId() != null && (po.getHub() == null || !Objects.equals(s.getHubId(), po.getHub().getHubId()))) {
                                if (po.getHub() != null
                                        && po.getStatus() != PreOrderStatus.DEPOSIT_PAID
                                        && po.getStatus() != PreOrderStatus.PROCESSING) {
                                    throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
                                }
                                com.sang.be_capnong.entity.DeliveryHub targetHub = hubRepository.findById(s.getHubId())
                                        .orElseThrow(() -> new AppException(ErrorCode.CAMPAIGN_INVALID_DATA));
                                po.setHub(targetHub);
                                po.setUpdatedAt(now);
                                preOrderRepository.save(po);
                            }
                            cleanOrderIds.add(oid);
                        }
                    }
                    HubTripStop clean = HubTripStop.builder()
                            .hubId(s.getHubId())
                            .hubName(s.getHubName())
                            .hubAddress(s.getHubAddress())
                            .hubLatitude(s.getHubLatitude())
                            .hubLongitude(s.getHubLongitude())
                            .kg(s.getKg())
                            .orderCount(s.getOrderCount() != null ? s.getOrderCount() : cleanOrderIds.size())
                            .orderIds(cleanOrderIds)
                            .build();
                    if (clean.getHubId() != null && (clean.getHubLatitude() == null || clean.getHubLongitude() == null
                            || clean.getHubName() == null || clean.getHubName().isBlank())) {
                        hubRepository.findById(clean.getHubId()).ifPresent(hub -> {
                            if (clean.getHubLatitude() == null) clean.setHubLatitude(hub.getLatitude());
                            if (clean.getHubLongitude() == null) clean.setHubLongitude(hub.getLongitude());
                            if (clean.getHubAddress() == null || clean.getHubAddress().isBlank()) clean.setHubAddress(hub.getAddress());
                            if (clean.getHubName() == null || clean.getHubName().isBlank()) clean.setHubName(hub.getName());
                        });
                    }
                    cleanStops.add(clean);
                }
            }
            // Cho phép cập nhật/chốt lại chuyến kể cả khi tài xế đã tới điểm tập kết (ARRIVED_AT_SITE) nhưng chưa xuất phát;
            // chỉ chặn mở rộng lộ trình nếu chuyến đã xác nhận chốt và đang ở trạng thái ACCEPTED hoặc ARRIVED_AT_SITE
            if (t.getDriver() != null && t.isConfirmed()
                    && (t.getStatus() == HubTripStatus.ACCEPTED || t.getStatus() == HubTripStatus.ARRIVED_AT_SITE)
                    && !hubIds(readStops(t.getStopsJson())).containsAll(hubIds(cleanStops))) {
                throw new AppException(ErrorCode.HUB_TRIP_TAKEN);
            }
            if (!hubIds(readStops(t.getStopsJson())).equals(hubIds(cleanStops))) t.setDeclinedDriverIds(null);
            if (chosen != null) setDeclined(t, chosen.getId(), false);
            if (pt.getVehicleKg() != null) t.setVehicleKg(pt.getVehicleKg());
            BigDecimal oldKg = t.getTotalKg();
            LocalDate tripPickup = pt.getPickupDate() != null && !pt.getPickupDate().isBlank() ? parseDate(pt.getPickupDate()) : pickup;
            LocalDate effectivePickup = tripPickup != null ? tripPickup : t.getPickupDate();
            t.setPickupDate(effectivePickup);
            t.setTotalKg(BigDecimal.valueOf(pt.getTotalKg() == null ? 0 : pt.getTotalKg()).setScale(2, RoundingMode.HALF_UP));
            t.setStopsJson(writeStops(cleanStops));
            Double km = feeCalculator.routeKm(c.getCollectionSiteLatitude(), c.getCollectionSiteLongitude(), cleanStops);
            t.setRouteKm(km);
            Integer vehKg = pt.getVehicleKg() != null ? pt.getVehicleKg() : t.getVehicleKg();
            t.setFeeAmount(feeCalculator.fee(km, pt.getTotalKg() == null ? 0 : pt.getTotalKg(), vehKg));

            User effectiveDriver = chosen != null ? chosen : t.getDriver();
            if (effectiveDriver != null) {
                com.sang.be_capnong.service.ShipperTaskGuard.requireActiveShipper(effectiveDriver);
                requireCapacity(effectiveDriver, t.getTotalKg(), vehKg);
                shipperTaskGuard.ensureCanAcceptHubTrip(effectiveDriver.getId(), effectivePickup, t.getTripId() > 0 ? t.getTripId() : null);
            }

            boolean wasConfirmed = t.isConfirmed();
            boolean tripConfirm = confirm || Boolean.TRUE.equals(pt.getConfirmed());
            if (tripConfirm) t.setConfirmed(true);
            t.setUpdatedAt(now);
            boolean driverChanged = chosen != null && (t.getDriver() == null || t.getDriver().getId() != chosen.getId());
            if (driverChanged) {
                User old = t.getDriver();
                t.setDriver(chosen);
                if (t.getStatus() == HubTripStatus.ARRIVED_AT_SITE) {
                    // Đổi tài xế khi chuyến đã check-in tại điểm tập kết: đặt lại ACCEPTED & xoá trạng thái kiểm thùng cũ
                    t.setStatus(HubTripStatus.ACCEPTED);
                    t.setArrivedAtSiteAt(null);
                    t.setLoadedBoxes(null);
                    t.setShortageNote(null);
                    t.setShortagePhotoUrl(null);
                    t.setShortageReportedAt(null);
                    t.setShortageResolution(null);
                } else {
                    t.setStatus(HubTripStatus.ACCEPTED);
                }
                t.setAcceptedAt(now);
                tripRepository.save(t);
                if (old != null) {
                    detachTripFromShipperLocation(t.getTripId());
                    broadcastState(t);
                    notify(old, "Xe chở hàng ra hub đã đổi tài xế", "Chuyến Xe " + t.getTripNo() + " của chiến dịch \"" + c.getTitle() + "\" đã được giao cho tài xế khác.", c.getCampaignId());
                }
                notify(chosen, "Bạn được giao xe chở hàng ra hub",
                        tripText(c, t) + (t.isConfirmed() ? " Bạn có thể tới điểm tập kết lấy hàng." : " Kế hoạch dự kiến, CapNong xác nhận sau khi cân hàng."), c.getCampaignId());
            } else {
                tripRepository.save(t);
                if (t.getDriver() != null && tripConfirm && (!wasConfirmed || t.getStatus() == HubTripStatus.ARRIVED_AT_SITE)) {
                    notify(t.getDriver(), "Chốt xe chở hàng ra hub",
                            tripText(c, t) + (t.getStatus() == HubTripStatus.ARRIVED_AT_SITE
                                    ? " Hàng đã chốt xong tại điểm tập kết, bạn có thể bốc hàng và xuất phát ra hub."
                                    : " Kế hoạch đã chốt, bạn có thể tới điểm tập kết lấy hàng."),
                            c.getCampaignId());
                } else if (t.getDriver() != null && oldKg != null && oldKg.compareTo(t.getTotalKg()) != 0) {
                    notify(t.getDriver(), "Xe ra hub đổi khối lượng", tripText(c, t) + " Trước đó " + Math.round(oldKg.doubleValue())
                            + " kg; cước mới " + t.getFeeAmount().setScale(0, RoundingMode.HALF_UP).toPlainString() + "đ.", c.getCampaignId());
                }
            }
            HubTripSyncRequest.Trip payTrip = new HubTripSyncRequest.Trip();
            payTrip.setTripNo(pt.getTripNo());
            payTrip.setStops(cleanStops);
            unlockedForLastMilePay.add(payTrip);
        }
        setLastMilePay(c, unlockedForLastMilePay);
        // Chuyến không còn trong kế hoạch: huỷ
        for (HubTrip t : existing) {
            if (planned.contains(t.getTripNo()) || isTripLockedForSync(t)) continue;
            if (t.getDriver() != null) {
                notify(t.getDriver(), "Chuyến xe chở hàng ra hub đã huỷ", "Kế hoạch xe của chiến dịch \"" + c.getTitle() + "\" đã thay đổi, chuyến Xe " + t.getTripNo() + " không còn.", c.getCampaignId());
            }
            t.setStatus(HubTripStatus.CANCELLED);
            t.setUpdatedAt(now);
            tripRepository.save(t);
            detachTripFromShipperLocation(t.getTripId());
            broadcastState(t);
        }
        return listForCampaign(campaignId);
    }

    /** Đã lập chuyến xe ra hub và gọi tài xế (chưa cần tài xế nhận) */
    @Override
    @Transactional(readOnly = true)
    public boolean trucksCalled(int campaignId) {
        return !tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED).isEmpty();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Integer, String> hubStagesByOrderId(int campaignId) {
        Map<Integer, String> map = new java.util.HashMap<>();
        for (HubTrip t : tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED)) {
            for (HubTripStop s : readStops(t.getStopsJson())) {
                if (s.getOrderIds() == null) continue;
                String stage = arrived(t, s) ? "AT_HUB" : (t.getStatus() == HubTripStatus.IN_TRANSIT ? "ON_THE_WAY" : "AT_SITE");
                for (Integer oid : s.getOrderIds()) {
                    if (oid == null) continue;
                    String existing = map.get(oid);
                    if (!"AT_HUB".equals(existing)) {
                        map.put(oid, stage);
                    }
                }
            }
        }
        return map;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Integer, Integer> plannedHubIdsByOrderId(int campaignId) {
        Map<Integer, Integer> map = new java.util.HashMap<>();
        for (HubTrip t : tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED)) {
            for (HubTripStop s : readStops(t.getStopsJson())) {
                if (s.getHubId() == null || s.getOrderIds() == null) continue;
                for (Integer oid : s.getOrderIds()) {
                    if (oid != null) map.putIfAbsent(oid, s.getHubId());
                }
            }
        }
        return map;
    }

    /** Đơn đã đóng gói đang ở đâu theo chuyến xe ra hub */
    @Override
    @Transactional(readOnly = true)
    public String hubStageOf(int campaignId, int orderId) {
        List<HubTrip> trips = tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED);
        String stage = trips.isEmpty() ? "AT_HUB" : "AT_SITE";
        for (HubTrip t : trips) {
            HubTripStop stop = readStops(t.getStopsJson()).stream()
                    .filter(s -> s.getOrderIds() != null && s.getOrderIds().contains(orderId)).findFirst().orElse(null);
            if (stop == null) continue;
            if (arrived(t, stop)) return "AT_HUB";
            stage = t.getStatus() == HubTripStatus.IN_TRANSIT ? "ON_THE_WAY" : "AT_SITE";
        }
        return stage;
    }

    /** Chuyến xong hoặc tài xế đã báo giao tới hub này */
    private static boolean arrived(HubTrip t, HubTripStop s) {
        return t.getStatus() == HubTripStatus.DELIVERED || s.getArrivedAt() != null;
    }

    /** Đơn đã được xe tải giao tới hub */
    @Override
    @Transactional(readOnly = true)
    public Set<Integer> orderIdsArrived(int campaignId) {
        Set<Integer> arrived = new HashSet<>();
        for (HubTrip t : tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED)) {
            for (HubTripStop s : readStops(t.getStopsJson())) {
                if (arrived(t, s) && s.getOrderIds() != null) arrived.addAll(s.getOrderIds());
            }
        }
        return arrived;
    }

    /** Đơn nằm trên chuyến xe ra hub chưa tới nơi: shipper chặng cuối chưa nhận được. Đơn không đi theo chuyến nào thì không tính */
    @Override
    @Transactional(readOnly = true)
    public Set<Integer> orderIdsOnTheWay(int campaignId) {
        Set<Integer> waiting = new HashSet<>();
        Set<Integer> arrived = new HashSet<>();
        for (HubTrip t : tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED)) {
            for (HubTripStop s : readStops(t.getStopsJson())) {
                if (s.getOrderIds() != null) (arrived(t, s) ? arrived : waiting).addAll(s.getOrderIds());
            }
        }
        waiting.removeAll(arrived);
        return waiting;
    }

    // ═════════════════════════════ TÀI XẾ ═════════════════════════════

    /** Chuyến chưa có tài xế của các chiến dịch đang chuẩn bị hoặc đang gom hàng; chuyến mình đã từ chối có cờ declined */
    @Override
    @Transactional(readOnly = true)
    public List<HubTripResponse> openTrips() {
        int me = currentUserId();
        int capacity = VehicleType.capacityKgOf(userRepository.findById(me).map(User::getVehicleType).orElse(null));
        // Chỉ hiện chuyến đúng phân khúc hạng xe của tài xế (tránh xe 5 tấn thấy/nhận chuyến tính giá xe 1 tấn)
        return tripRepository.findByStatusAndCampaign_StatusInOrderByPickupDateAscTripNoAsc(HubTripStatus.OPEN,
                List.of(CampaignStatus.THRESHOLD_MET, CampaignStatus.FULFILLING)).stream()
                .filter(t -> matchesTier(capacity, t.getTotalKg(), t.getVehicleKg()))
                .map(t -> {
                    HubTripResponse r = toResponse(t);
                    r.setDeclined(declinedIds(t).contains(me));
                    return r;
                }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<HubTripResponse> myTrips() {
        return tripRepository.findByDriver_IdAndStatusNotOrderByPickupDateDescTripNoAsc(currentUserId(), HubTripStatus.CANCELLED).stream()
                .map(this::toResponse).toList();
    }

    @Override
    @Transactional
    public HubTripResponse accept(int tripId) {
        User me = findDriver(currentUserId());
        HubTrip t = lock(tripId);
        if (t.getStatus() != HubTripStatus.OPEN) throw new AppException(ErrorCode.HUB_TRIP_TAKEN);
        CampaignStatus cs = t.getCampaign().getStatus();
        if (cs != CampaignStatus.THRESHOLD_MET && cs != CampaignStatus.FULFILLING) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        }
        shipperTaskGuard.ensureCanAcceptHubTrip(me.getId(), t.getPickupDate());
        requireCapacity(me, t.getTotalKg(), t.getVehicleKg());
        if (walletRepository != null) {
            walletRepository.findFirstByUser_IdAndType(me.getId(), "SHIPPER")
                    .filter(w -> w.getTotalBalance() != null && w.getTotalBalance().signum() < 0)
                    .ifPresent(w -> { throw new AppException(ErrorCode.WALLET_HAS_DEBT); });
        }
        LocalDateTime now = LocalDateTime.now();
        t.setDriver(me);
        t.setStatus(HubTripStatus.ACCEPTED);
        t.setAcceptedAt(now);
        t.setUpdatedAt(now);
        setDeclined(t, me.getId(), false);
        tripRepository.save(t);
        notifyAdmins("Tài xế nhận xe chở hàng ra hub", nameOf(me) + " nhận Xe " + t.getTripNo() + " của chiến dịch \"" + t.getCampaign().getTitle() + "\".", t.getCampaign().getCampaignId());
        return toResponse(t);
    }

    /** Không nhận chuyến đang chờ: ẩn khỏi danh sách chính của tài xế này, vẫn nhận lại được nếu chưa ai nhận */
    @Override
    @Transactional
    public HubTripResponse decline(int tripId) {
        User me = findDriver(currentUserId());
        HubTrip t = lock(tripId);
        if (t.getStatus() != HubTripStatus.OPEN) throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        if (!declinedIds(t).contains(me.getId())) {
            setDeclined(t, me.getId(), true);
            t.setUpdatedAt(LocalDateTime.now());
            tripRepository.save(t);
            notifyAdmins("Tài xế không nhận chuyến ra hub", nameOf(me) + " không nhận Xe " + t.getTripNo() + " của chiến dịch \"" + t.getCampaign().getTitle() + "\".", t.getCampaign().getCampaignId());
        }
        HubTripResponse r = toResponse(t);
        r.setDeclined(true);
        return r;
    }

    /** Trả lịch chuyến lại để người khác nhận: chỉ được phép khi chưa chốt hoặc chưa tới ngày lấy hàng */
    @Override
    @Transactional
    public HubTripResponse release(int tripId) {
        HubTrip t = lockMine(tripId);
        findDriver(currentUserId());
        if (t.getStatus() != HubTripStatus.ACCEPTED) throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        if (t.getArrivedAtSiteAt() != null || !loadedKeys(t).isEmpty() || t.getShortageReportedAt() != null) {
            throw new AppException(ErrorCode.HUB_TRIP_RELEASE_LOCKED);
        }
        boolean lockedBySchedule = t.isConfirmed() && (t.getPickupDate() == null
                || !LocalDate.now(com.sang.be_capnong.BE_CapNong.VN_ZONE).isBefore(t.getPickupDate()));
        if (lockedBySchedule) {
            throw new AppException(ErrorCode.HUB_TRIP_RELEASE_LOCKED);
        }
        User me = t.getDriver();
        t.setDriver(null);
        t.setStatus(HubTripStatus.OPEN);
        t.setAcceptedAt(null);
        t.setArrivedAtSiteAt(null);
        t.setLoadedBoxes(null);
        t.setShortageNote(null);
        t.setShortagePhotoUrl(null);
        t.setShortageReportedAt(null);
        t.setShortageResolution(null);
        setDeclined(t, me.getId(), true);
        t.setUpdatedAt(LocalDateTime.now());
        tripRepository.save(t);
        detachTripFromShipperLocation(t.getTripId());
        broadcastState(t);
        notifyAdmins("Tài xế trả lịch chuyến ra hub", nameOf(me) + " trả lịch Xe " + t.getTripNo() + " của chiến dịch \"" + t.getCampaign().getTitle() + "\", chuyến đang chờ tài xế khác.", t.getCampaign().getCampaignId());
        return toResponse(t);
    }

    /** Tài xế xác nhận đã có mặt tại điểm tập kết (trong phạm vi geofence 500m) để mở khóa kiểm & bốc hàng */
    @Override
    @Transactional
    public HubTripResponse arriveSite(int tripId, HubTripLocationActionRequest request) {
        HubTrip t = lockMine(tripId);
        User me = findDriver(currentUserId());
        if (t.getStatus() != HubTripStatus.ACCEPTED) throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        if (!t.isConfirmed()) throw new AppException(ErrorCode.HUB_TRIP_NOT_CONFIRMED);
        Campaign c = t.getCampaign();
        if (c.getStatus() != CampaignStatus.FULFILLING) throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        if (t.getPickupDate() != null && LocalDate.now(com.sang.be_capnong.BE_CapNong.VN_ZONE).isBefore(t.getPickupDate())) {
            throw new AppException(ErrorCode.HUB_TRIP_TOO_EARLY);
        }
        shipperTaskGuard.ensureCanExecuteHubTrip(me.getId(), t.getTripId());
        requireStopOrdersReady(t);
        Double reqLat = request != null ? request.getLatitude() : null;
        Double reqLng = request != null ? request.getLongitude() : null;
        validateTripGeofence(t, me, reqLat, reqLng, c.getCollectionSiteLatitude(), c.getCollectionSiteLongitude(), c.getCollectionSiteAddress());
        LocalDateTime now = LocalDateTime.now();
        t.setStatus(HubTripStatus.ARRIVED_AT_SITE);
        t.setArrivedAtSiteAt(now);
        t.setUpdatedAt(now);
        tripRepository.save(t);
        upsertTripLocation(me, t, reqLat, reqLng, "AT_SITE");
        broadcastState(t);
        String siteName = c.getCollectionSiteName() != null ? c.getCollectionSiteName() : "điểm tập kết";
        notifyCampaignAdminsWithType(NOTI_ARRIVED_SITE,
                "Xe " + t.getTripNo() + " đã tới điểm tập kết",
                nameOf(me) + " đã có mặt tại " + siteName + " để nhận hàng chiến dịch \"" + c.getTitle() + "\".",
                t.getTripId(), c.getCampaignId());
        notifySystemAdminsOnly(
                "Xe " + t.getTripNo() + " đã tới điểm tập kết",
                nameOf(me) + " đã có mặt tại " + siteName + " để nhận hàng chiến dịch \"" + c.getTitle() + "\".",
                c.getCampaignId());
        return toResponse(t);
    }

    /** Tài xế đánh dấu các thùng của một đơn đã nhận lên xe (danh sách số thùng, thay cho lần trước) */
    @Override
    @Transactional
    public HubTripResponse loadBoxes(int tripId, HubTripBoxRequest request) {
        HubTrip t = lockMine(tripId);
        findDriver(currentUserId());
        if (t.getStatus() == HubTripStatus.ACCEPTED) throw new AppException(ErrorCode.HUB_TRIP_NOT_ARRIVED_SITE);
        if (t.getStatus() != HubTripStatus.ARRIVED_AT_SITE) throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        if (!t.isConfirmed()) throw new AppException(ErrorCode.HUB_TRIP_NOT_CONFIRMED);
        if (t.getCampaign().getStatus() != CampaignStatus.FULFILLING) throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        if (t.getPickupDate() != null && LocalDate.now(com.sang.be_capnong.BE_CapNong.VN_ZONE).isBefore(t.getPickupDate())) throw new AppException(ErrorCode.HUB_TRIP_TOO_EARLY);
        if (t.getShortageReportedAt() != null) throw new AppException(ErrorCode.HUB_TRIP_SHORTAGE_PENDING);
        HubTripBox box = request == null || request.getOrderId() == null ? null
                : boxesOf(t).stream().filter(b -> b.getOrderId() == request.getOrderId()).findFirst().orElse(null);
        if (box == null) throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        Set<String> keys = loadedKeys(t);
        keys.removeIf(k -> k.startsWith(box.getOrderId() + "-"));
        if (request.getLoaded() != null) {
            request.getLoaded().stream().filter(n -> n != null && n >= 1 && n <= box.getCrates()).forEach(n -> keys.add(box.getOrderId() + "-" + n));
        }
        t.setLoadedBoxes(keys.isEmpty() ? null : String.join(",", keys));
        t.setUpdatedAt(LocalDateTime.now());
        tripRepository.save(t);
        return toResponse(t);
    }

    /**
     * Tài xế tới điểm tập kết nhưng hàng đóng gói chưa đủ (vd 222/232 thùng):
     * chụp ảnh và gửi báo thiếu để Admin chọn Đợi bù hàng hoặc Chốt chạy sớm theo thực tế.
     */
    @Override
    @Transactional
    public HubTripResponse reportShortage(int tripId, HubTripShortageRequest request) {
        HubTrip t = lockMine(tripId);
        User driver = findDriver(currentUserId());
        if (t.getStatus() == HubTripStatus.ACCEPTED) throw new AppException(ErrorCode.HUB_TRIP_NOT_ARRIVED_SITE);
        if (t.getStatus() != HubTripStatus.ARRIVED_AT_SITE) throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        if (!t.isConfirmed()) throw new AppException(ErrorCode.HUB_TRIP_NOT_CONFIRMED);
        if (t.getCampaign().getStatus() != CampaignStatus.FULFILLING) throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        if (t.getShortageReportedAt() != null) throw new AppException(ErrorCode.HUB_TRIP_SHORTAGE_PENDING);
        if (t.getPickupDate() != null && LocalDate.now(com.sang.be_capnong.BE_CapNong.VN_ZONE).isBefore(t.getPickupDate())) throw new AppException(ErrorCode.HUB_TRIP_TOO_EARLY);
        if (request == null || request.getNote() == null || request.getNote().isBlank() || request.getNote().trim().length() > 500) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        }
        String photo = requirePhoto(request.getPhotoUrl());
        Campaign camp = t.getCampaign();
        validateTripGeofence(t, driver, request.getLatitude(), request.getLongitude(),
                camp.getCollectionSiteLatitude(), camp.getCollectionSiteLongitude(),
                camp.getCollectionSiteAddress() != null ? camp.getCollectionSiteAddress() : camp.getCollectionSiteName());
        List<HubTripBox> boxes = boxesOf(t);
        int missing = boxes.stream().mapToInt(b -> Math.max(0, b.getCrates() - b.getLoaded().size())).sum();
        if (missing <= 0) throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);

        LocalDateTime now = LocalDateTime.now();
        t.setShortageNote(request.getNote().trim());
        t.setShortagePhotoUrl(photo);
        t.setShortageReportedAt(now);
        t.setShortageResolution(null);
        t.setUpdatedAt(now);
        tripRepository.save(t);

        String missingSummary = boxes.stream()
                .filter(b -> b.getLoaded().size() < b.getCrates())
                .map(b -> b.getCode() + " (thiếu " + (b.getCrates() - b.getLoaded().size()) + "/" + b.getCrates() + " thùng)")
                .collect(java.util.stream.Collectors.joining(", "));
        notifyAdmins("Tài xế báo thiếu hàng tại điểm tập kết",
                nameOf(t.getDriver()) + " (Xe " + t.getTripNo() + ") báo thiếu " + missing + " thùng tại điểm tập kết: "
                        + missingSummary + ". Ghi chú: " + t.getShortageNote()
                        + ". Vào Kế hoạch giao hàng để chọn Chờ bù hàng hoặc Chốt chạy sớm.",
                t.getCampaign().getCampaignId());
        return toResponse(t);
    }

    /** Phương án B: Admin xác nhận điểm tập kết đã bù đủ hàng, tài xế kiểm lại đủ thùng rồi xuất phát */
    @Override
    @Transactional
    public HubTripResponse resolveShortageRestocked(int tripId) {
        HubTrip t = lock(tripId);
        adminScopeService.requireCanAccessCampaign(t.getCampaign().getCampaignId());
        if ((t.getStatus() != HubTripStatus.ARRIVED_AT_SITE && t.getStatus() != HubTripStatus.ACCEPTED) || t.getShortageReportedAt() == null) {
            throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        }
        LocalDateTime now = LocalDateTime.now();
        t.setShortageReportedAt(null);
        t.setShortageResolution("RESTOCKED");
        t.setUpdatedAt(now);
        tripRepository.save(t);
        if (t.getDriver() != null) {
            notify(t.getDriver(), "Điểm tập kết đã bù đủ hàng",
                    "Xe " + t.getTripNo() + " chiến dịch \"" + t.getCampaign().getTitle()
                            + "\" đã được bù đủ hàng tại điểm tập kết. Bạn hãy kiểm tra, chọn đủ thùng và bấm Chạy ra hub.",
                    t.getCampaign().getCampaignId());
        }
        return toResponse(t);
    }

    /**
     * Phương án A: Admin chốt cho xe chạy sớm với số thùng tài xế thực nhận tại điểm tập kết.
     * Tự động điều chỉnh số thùng trên các đơn thiếu, hoàn tiền cọc dư về ví người mua, giảm tiền ký quỹ của tài xế.
     */
    @Override
    @Transactional
    public HubTripResponse resolveShortageDepartPartial(int tripId) {
        HubTrip t = lock(tripId);
        adminScopeService.requireCanAccessCampaign(t.getCampaign().getCampaignId());
        if ((t.getStatus() != HubTripStatus.ARRIVED_AT_SITE && t.getStatus() != HubTripStatus.ACCEPTED) || t.getShortageReportedAt() == null) {
            throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        }
        List<HubTripBox> boxes = boxesOf(t);
        int totalLoaded = boxes.stream().mapToInt(b -> b.getLoaded().size()).sum();
        Campaign c = campaignRepository.findByIdForUpdate(t.getCampaign().getCampaignId()).orElse(t.getCampaign());
        LocalDateTime now = LocalDateTime.now();
        Set<String> newLoadedKeys = new LinkedHashSet<>();
        java.util.Set<Integer> cancelledOrderIds = new java.util.HashSet<>();
        java.util.Map<Integer, BigDecimal> updatedOrderKg = new java.util.HashMap<>();
        BigDecimal totalRemovedKg = BigDecimal.ZERO;

        for (HubTripBox b : boxes) {
            int loadedCount = b.getLoaded().size();
            int oldQty = b.getCrates();
            PreOrder p = preOrderRepository.findByIdForUpdate(b.getOrderId())
                    .orElseThrow(() -> new AppException(ErrorCode.PRE_ORDER_NOT_FOUND));
            if (p.getStatus() == PreOrderStatus.CANCELLED) {
                cancelledOrderIds.add(p.getPreOrderId());
                continue;
            }
            if (loadedCount >= oldQty) {
                for (int n = 1; n <= oldQty; n++) newLoadedKeys.add(b.getOrderId() + "-" + n);
                updatedOrderKg.put(p.getPreOrderId(), p.getTotalKg() == null ? BigDecimal.ZERO : p.getTotalKg());
                continue;
            }
            CampaignDeposit d = depositRepository.findByPreOrderIdForUpdate(p.getPreOrderId()).orElse(null);
            List<Integer> weights = com.sang.be_capnong.util.CrateSplitter.decodeWeights(p.getCrateWeights(), p.getCrateSize(), oldQty);
            List<Integer> keptWeights = com.sang.be_capnong.util.CrateSplitter.keepIndices(weights, b.getLoaded());
            BigDecimal newKg = com.sang.be_capnong.util.CrateSplitter.sumKg(keptWeights);
            BigDecimal oldKg = p.getTotalKg() != null ? p.getTotalKg() : com.sang.be_capnong.util.CrateSplitter.sumKg(weights);
            BigDecimal removedKg = oldKg.subtract(newKg).max(BigDecimal.ZERO);
            totalRemovedKg = totalRemovedKg.add(removedKg);

            if (loadedCount == 0) {
                BigDecimal refund = d != null && d.getStatus() == CampaignDepositStatus.HELD_IN_ESCROW ? d.getAmount() : BigDecimal.ZERO;
                if (refund.signum() > 0) {
                    escrowService.refundDeposit(d);
                    d.setStatus(CampaignDepositStatus.REFUNDED);
                    d.setRefundedAt(now);
                    d.setUpdatedAt(now);
                    depositRepository.save(d);
                }
                if (p.getOriginalCrateQuantity() == null) p.setOriginalCrateQuantity(oldQty);
                p.setStatus(PreOrderStatus.CANCELLED);
                p.setCancelReason("Thiếu hàng tại điểm tập kết khi bốc lên xe");
                p.setCancelledAt(now);
                BigDecimal prevRefund = p.getShortfallRefundAmount() == null ? BigDecimal.ZERO : p.getShortfallRefundAmount();
                p.setShortfallRefundAmount(prevRefund.add(refund).setScale(2, RoundingMode.HALF_UP));
                p.setUpdatedAt(now);
                preOrderRepository.save(p);
                cancelledOrderIds.add(p.getPreOrderId());
                if (p.getBuyer() != null) {
                    notify(p.getBuyer(), "Đơn bị huỷ do thiếu hàng tại điểm tập kết",
                            "Đơn " + p.getCode() + " bị huỷ do điểm tập kết không đủ hàng giao lên xe. "
                                    + refund.setScale(0, RoundingMode.HALF_UP).toPlainString() + "đ tiền cọc đã được hoàn vào ví CapNong của bạn.",
                            c.getCampaignId());
                }
            } else {
                BigDecimal newTotal = p.getUnitPrice().multiply(newKg).setScale(0, RoundingMode.HALF_UP);
                BigDecimal shipFee = p.getShippingFee() == null ? BigDecimal.ZERO : p.getShippingFee();
                BigDecimal shipDisc = p.getShippingDiscountAmount() == null ? BigDecimal.ZERO : p.getShippingDiscountAmount();
                BigDecimal newDeposit = newTotal.add(shipFee).multiply(c.getDepositPercent()).setScale(0, RoundingMode.HALF_UP);
                BigDecimal oldDeposit = p.getDepositAmount() == null ? BigDecimal.ZERO : p.getDepositAmount();
                BigDecimal refund = oldDeposit.subtract(newDeposit).max(BigDecimal.ZERO);
                if (d != null && d.getStatus() == CampaignDepositStatus.HELD_IN_ESCROW && refund.signum() > 0) {
                    escrowService.refundDepositPart(d, refund);
                    d.setAmount(newDeposit);
                    d.setUpdatedAt(now);
                    depositRepository.save(d);
                }
                if (p.getOriginalCrateQuantity() == null) p.setOriginalCrateQuantity(oldQty);
                p.setCrateQuantity(keptWeights.size());
                p.setCrateWeights(com.sang.be_capnong.util.CrateSplitter.encodeWeights(keptWeights));
                p.setCrateSize(com.sang.be_capnong.util.CrateSplitter.primarySize(keptWeights));
                p.setTotalKg(newKg.setScale(2, RoundingMode.HALF_UP));
                p.setTotalAmount(newTotal);
                p.setDepositAmount(newDeposit);
                BigDecimal newRemaining = newTotal.subtract(newDeposit).add(shipFee).subtract(shipDisc).max(BigDecimal.ZERO);
                p.setRemainingAmount(newRemaining);
                BigDecimal prevRefund = p.getShortfallRefundAmount() == null ? BigDecimal.ZERO : p.getShortfallRefundAmount();
                p.setShortfallRefundAmount(prevRefund.add(refund).setScale(2, RoundingMode.HALF_UP));
                p.setUpdatedAt(now);
                preOrderRepository.save(p);
                updatedOrderKg.put(p.getPreOrderId(), newKg);
                for (int n = 1; n <= loadedCount; n++) newLoadedKeys.add(b.getOrderId() + "-" + n);
                if (p.getBuyer() != null) {
                    notify(p.getBuyer(), "Đơn điều chỉnh do thiếu hàng tại điểm tập kết",
                            "Đơn " + p.getCode() + " được điều chỉnh còn " + loadedCount + "/" + oldQty + " thùng ("
                                    + newKg.stripTrailingZeros().toPlainString() + " kg) do điểm tập kết thiếu hàng. "
                                    + refund.setScale(0, RoundingMode.HALF_UP).toPlainString()
                                    + "đ tiền cọc dư đã hoàn vào ví CapNong. Khi nhận hàng bạn trả "
                                    + newRemaining.setScale(0, RoundingMode.HALF_UP).toPlainString() + "đ.",
                            c.getCampaignId());
                }
            }
        }

        if (totalRemovedKg.signum() > 0) {
            BigDecimal booked = c.getBookedVolumeKg() == null ? BigDecimal.ZERO : c.getBookedVolumeKg();
            c.setBookedVolumeKg(booked.subtract(totalRemovedKg).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP));
            c.setUpdatedAt(now);
            campaignRepository.save(c);
        }

        List<HubTripStop> stops = readStops(t.getStopsJson());
        Set<Integer> droppedHubIds = new LinkedHashSet<>();

        if (totalLoaded <= 0) {
            for (HubTripStop s : stops) {
                if (s.getHubId() != null) droppedHubIds.add(s.getHubId());
            }
            t.setStopsJson(writeStops(List.of()));
            t.setTotalKg(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
            t.setLoadedBoxes(null);
            t.setShortageReportedAt(null);
            t.setShortageResolution("CANCELLED_EMPTY");
            t.setStatus(HubTripStatus.CANCELLED);
            t.setUpdatedAt(now);
            tripRepository.save(t);
            detachTripFromShipperLocation(t.getTripId());
            broadcastState(t);
            broadcastDroppedHubs(t.getTripId(), droppedHubIds);
            if (t.getDriver() != null) {
                notify(t.getDriver(), "Chuyến xe bị huỷ do hết hàng tại điểm tập kết",
                        "Admin đã xác nhận Xe " + t.getTripNo() + " chiến dịch \"" + c.getTitle()
                                + "\" không còn thùng nào hợp lệ và đã huỷ chuyến để giải phóng lịch của bạn.",
                        c.getCampaignId());
            }
            for (Integer hubId : droppedHubIds) {
                notifyHubAdminsOnly(hubId, NOTI_TYPE, "Chuyến xe ra hub bị huỷ do thiếu hàng",
                        "Xe " + t.getTripNo() + " chiến dịch \"" + c.getTitle() + "\" đã bị huỷ do điểm tập kết không còn hàng giao.",
                        c.getCampaignId());
            }
            return toResponse(t);
        }

        // Cập nhật lại lộ trình và tổng kg thực tế trên xe
        List<HubTripStop> updatedStops = new ArrayList<>();
        BigDecimal tripTotalKg = BigDecimal.ZERO;
        for (HubTripStop s : stops) {
            List<Integer> keptIds = s.getOrderIds() == null ? List.of()
                    : s.getOrderIds().stream().filter(id -> !cancelledOrderIds.contains(id)).toList();
            if (keptIds.isEmpty()) {
                if (s.getHubId() != null) droppedHubIds.add(s.getHubId());
                continue;
            }
            BigDecimal stopKg = keptIds.stream()
                    .map(id -> updatedOrderKg.getOrDefault(id, BigDecimal.ZERO))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            s.setOrderIds(keptIds);
            s.setOrderCount(keptIds.size());
            s.setKg(stopKg.doubleValue());
            tripTotalKg = tripTotalKg.add(stopKg);
            updatedStops.add(s);
        }
        t.setStopsJson(writeStops(updatedStops));
        t.setTotalKg(tripTotalKg.setScale(2, RoundingMode.HALF_UP));
        Double recalcKm = feeCalculator.routeKm(c.getCollectionSiteLatitude(), c.getCollectionSiteLongitude(), updatedStops);
        t.setRouteKm(recalcKm);
        t.setFeeAmount(feeCalculator.fee(recalcKm, tripTotalKg.doubleValue(), t.getVehicleKg()));
        t.setLoadedBoxes(newLoadedKeys.isEmpty() ? null : String.join(",", newLoadedKeys));
        t.setShortageReportedAt(null);
        t.setShortageResolution("PARTIAL_DEPARTED");
        t.setUpdatedAt(now);
        tripRepository.save(t);
        broadcastState(t);
        broadcastDroppedHubs(t.getTripId(), droppedHubIds);

        if (t.getDriver() != null) {
            notify(t.getDriver(), "Đã chốt chạy theo số thùng thực nhận",
                    "Admin đã chốt Xe " + t.getTripNo() + " chiến dịch \"" + c.getTitle() + "\" chạy với " + totalLoaded
                            + " thùng thực nhận (" + tripTotalKg.stripTrailingZeros().toPlainString()
                            + " kg). Bạn hãy chụp ảnh và bấm Chạy ra hub.",
                    c.getCampaignId());
        }
        return toResponse(t);
    }

    /** Đã lấy hàng tại điểm tập kết, bắt đầu chở ra hub */
    @Override
    @Transactional
    public HubTripResponse start(int tripId, HubPhotoRequest request) {
        HubTrip t = lockMine(tripId);
        User me = findDriver(currentUserId());
        if (t.getStatus() == HubTripStatus.ACCEPTED) throw new AppException(ErrorCode.HUB_TRIP_NOT_ARRIVED_SITE);
        if (t.getStatus() != HubTripStatus.ARRIVED_AT_SITE) throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        if (!t.isConfirmed()) throw new AppException(ErrorCode.HUB_TRIP_NOT_CONFIRMED);
        Campaign c = t.getCampaign();
        if (c.getStatus() != CampaignStatus.FULFILLING) throw new AppException(ErrorCode.CAMPAIGN_INVALID_STATUS);
        // Điểm tập kết còn mở thì hàng chưa được rời đi
        if (t.getPickupDate() != null && LocalDate.now(com.sang.be_capnong.BE_CapNong.VN_ZONE).isBefore(t.getPickupDate())) {
            throw new AppException(ErrorCode.HUB_TRIP_TOO_EARLY);
        }
        if (t.getShortageReportedAt() != null) {
            throw new AppException(ErrorCode.HUB_TRIP_SHORTAGE_PENDING);
        }
        shipperTaskGuard.ensureCanExecuteHubTrip(me.getId(), t.getTripId());
        requireStopOrdersReady(t);
        List<HubTripBox> boxes = boxesOf(t);
        // Nhận đủ từng thùng lên xe rồi mới chạy
        if (boxes.isEmpty() || boxes.stream().anyMatch(b -> b.getLoaded().size() < b.getCrates())) {
            throw new AppException(ErrorCode.HUB_TRIP_BOXES_MISSING);
        }
        String photo = requirePhoto(request != null ? request.getPhotoUrl() : null);
        Double reqLat = request != null ? request.getLatitude() : null;
        Double reqLng = request != null ? request.getLongitude() : null;
        validateTripGeofence(t, me, reqLat, reqLng, c.getCollectionSiteLatitude(), c.getCollectionSiteLongitude(), c.getCollectionSiteAddress());
        LocalDateTime now = LocalDateTime.now();
        t.setLoadPhotoUrl(photo);
        t.setStatus(HubTripStatus.IN_TRANSIT);
        t.setStartedAt(now);
        t.setUpdatedAt(now);
        tripRepository.save(t);
        upsertTripLocation(me, t, reqLat, reqLng, "TO_HUB_1");
        broadcastState(t);

        // Thông báo Admin Chiến dịch (có map tracking) + Admin tổng (chỉ nắm tình hình, không mở map)
        int boxTotal = boxes.stream().mapToInt(HubTripBox::getCrates).sum();
        String departTitle = "Xe " + t.getTripNo() + " đã lấy hàng, bắt đầu ra Hub";
        String departMsg = nameOf(me) + " đã bốc đủ " + boxTotal + " thùng (" + Math.round(t.getTotalKg().doubleValue())
                + " kg) và rời điểm tập kết chiến dịch \"" + c.getTitle() + "\".";
        notifyCampaignAdminsWithType(NOTI_IN_TRANSIT, departTitle, departMsg, t.getTripId(), c.getCampaignId());
        notifySystemAdminsOnly(departTitle, departMsg, c.getCampaignId());

        // Thông báo từng Admin Hub trên lộ trình để chủ động chuẩn bị & mở bản đồ theo dõi xe
        List<HubTripStop> stops = readStops(t.getStopsJson());
        for (int i = 0; i < stops.size(); i++) {
            HubTripStop s = stops.get(i);
            if (s.getHubId() == null) continue;
            String hubDisplay = hubDisplayName(s.getHubName());
            String hubTitle = "Xe " + t.getTripNo() + " đang chở hàng tới " + hubDisplay;
            String hubMsg = nameOf(me) + " đã lấy hàng tại điểm tập kết, đang chở "
                    + (s.getKg() != null ? Math.round(s.getKg()) + " kg" : "")
                    + (s.getOrderCount() != null ? " (" + s.getOrderCount() + " đơn)" : "")
                    + " tới " + hubDisplay + " (chặng " + (i + 1) + "/" + stops.size() + "). Nhấn để xem vị trí xe trên bản đồ.";
            notifyHubAdminsOnly(s.getHubId(), NOTI_IN_TRANSIT, hubTitle, hubMsg, t.getTripId());
        }

        // Thông báo Người mua đơn trên chuyến rằng hàng đang được vận chuyển ra Hub
        List<Integer> orderIds = stops.stream()
                .filter(s -> s.getOrderIds() != null)
                .flatMap(s -> s.getOrderIds().stream())
                .distinct().toList();
        if (!orderIds.isEmpty()) {
            for (PreOrder o : preOrderRepository.findAllById(orderIds)) {
                if (o.getStatus() != PreOrderStatus.READY || o.getBuyer() == null) continue;
                String hubDisplay = o.getHub() != null ? hubDisplayName(o.getHub().getName()) : "Hub khu vực";
                notify(o.getBuyer(), "Đơn đặt trước đang được chở ra hub",
                        "Đơn " + o.getCode() + " đã lên xe tải rời điểm tập kết, đang vận chuyển tới " + hubDisplay + ".",
                        c.getCampaignId());
            }
        }
        return toResponse(t);
    }

    /** Đã giao hàng của một hub; chỉ giải ngân & hoàn cọc sau khi Admin tại hub kiểm nhận đủ hàng */
    @Override
    @Transactional
    public HubTripResponse arriveStop(int tripId, int hubId, HubPhotoRequest request) {
        String photo = requirePhoto(request != null ? request.getPhotoUrl() : null);
        HubTrip t = lockMine(tripId);
        User me = findDriver(currentUserId());
        if (t.getStatus() != HubTripStatus.IN_TRANSIT) throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        List<HubTripStop> stops = readStops(t.getStopsJson());
        int stopIdx = -1;
        for (int i = 0; i < stops.size(); i++) {
            HubTripStop candidate = stops.get(i);
            if (candidate.getHubId() != null && candidate.getHubId() == hubId && candidate.getArrivedAt() == null) {
                stopIdx = i;
                break;
            }
        }
        if (stopIdx < 0) throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        for (int i = 0; i < stopIdx; i++) {
            HubTripStop prev = stops.get(i);
            if (prev.getArrivedAt() == null || !isStopConfirmed(prev)) {
                throw new AppException(ErrorCode.HUB_PREVIOUS_STOP_NOT_CONFIRMED);
            }
        }
        HubTripStop stop = stops.get(stopIdx);
        Double reqLat = request != null ? request.getLatitude() : null;
        Double reqLng = request != null ? request.getLongitude() : null;
        validateTripGeofence(t, me, reqLat, reqLng, stop.getHubLatitude(), stop.getHubLongitude(), stop.getHubAddress());
        LocalDateTime now = LocalDateTime.now();
        stop.setArrivedAt(now.withNano(0).toString());
        stop.setPhotoUrl(photo);
        t.setStopsJson(writeStops(stops));
        t.setUpdatedAt(now);
        upsertTripLocation(me, t, reqLat, reqLng, "AT_HUB_" + (stopIdx + 1));
        announceArrival(t, stop);
        if (stopIdx + 1 < stops.size() && isStopConfirmed(stop)) {
            notifyNextLegReady(t, stops.get(stopIdx + 1));
        }
        if (stops.stream().allMatch(s -> s.getArrivedAt() != null)) {
            if (allOrdersReceivedAtHub(stops)) {
                finish(t, now);
            } else {
                t.setStatus(HubTripStatus.DELIVERED);
                t.setDeliveredAt(now);
                tripRepository.save(t);
                detachTripFromShipperLocation(t.getTripId());
                broadcastState(t);
                notify(me, "Đã hoàn tất giao chuyến Xe " + t.getTripNo(),
                        "Bạn đã giao đủ hàng tới tất cả " + stops.size() + " Hub của chiến dịch \""
                                + t.getCampaign().getTitle()
                                + "\". Tiền cước sẽ tự động cộng vào ví sau khi Hub kiểm nhận.",
                        t.getCampaign().getCampaignId());
            }
        } else {
            tripRepository.save(t);
            broadcastState(t);
        }
        return toResponse(t);
    }

    /** Ảnh làm bằng chứng khi hàng thiếu / hư giữa điểm tập kết, xe và hub */
    private static String requirePhoto(String url) {
        if (!GeoUtils.isValidHttpUrl(url) || url.trim().length() > 500) throw new AppException(ErrorCode.HUB_PHOTO_REQUIRED);
        return url.trim();
    }

    private boolean allOrdersReceivedAtHub(List<HubTripStop> stops) {
        List<Integer> ids = stops.stream()
                .filter(s -> s.getOrderIds() != null)
                .flatMap(s -> s.getOrderIds().stream())
                .toList();
        if (ids.isEmpty()) return true;
        return preOrderRepository.findAllById(ids).stream()
                .allMatch(p -> p.getHubReceivedAt() != null || p.getStatus() == PreOrderStatus.CANCELLED);
    }

    private boolean isStopConfirmed(HubTripStop stop) {
        if (stop == null) return true;
        if (Boolean.TRUE.equals(stop.getConfirmed())) return true;
        if (stop.getOrderIds() == null || stop.getOrderIds().isEmpty()) return true;
        return preOrderRepository.findAllById(stop.getOrderIds()).stream()
                .allMatch(p -> p.getHubReceivedAt() != null || p.getStatus() == PreOrderStatus.CANCELLED);
    }

    private void finish(HubTrip t, LocalDateTime now) {
        t.setStatus(HubTripStatus.DELIVERED);
        if (t.getDeliveredAt() == null) t.setDeliveredAt(now);
        t.setUpdatedAt(now);
        // Trả cước chuyến cho tài xế từ ví sàn (chỉ một lần)
        if (t.getPaidAt() == null && t.getFeeAmount() != null) {
            BigDecimal net = escrowService.payHubTrip(t.getDriver(), "Xe " + t.getTripNo() + " chiến dịch " + t.getCampaign().getCode(), t.getFeeAmount(), serviceFeeRate);
            t.setPayoutAmount(net);
            t.setPaidAt(now);
            if (net.signum() > 0) {
                String msg = "Chuyến Xe " + t.getTripNo() + " chiến dịch \"" + t.getCampaign().getTitle() + "\" đã được hub kiểm nhận. Tiền cước "
                        + net.setScale(0, RoundingMode.HALF_UP).toPlainString() + "đ đã cộng vào ví.";
                notify(t.getDriver(), "Đã nhận cước chuyến xe ra hub", msg, t.getCampaign().getCampaignId());
            }
        }
        tripRepository.save(t);
        detachTripFromShipperLocation(t.getTripId());
        broadcastState(t);
    }

    /** Xe tới một hub: nhắc admin Hub xác nhận nhận hàng, báo Admin chiến dịch/tổng nắm tình hình, báo người mua đơn đã tới nơi */
    private void announceArrival(HubTrip t, HubTripStop s) {
        int campaignId = t.getCampaign().getCampaignId();
        String hubDisplay = hubDisplayName(s.getHubName());
        if (s.getOrderIds() != null) {
            for (PreOrder o : preOrderRepository.findAllById(s.getOrderIds())) {
                if (o.getStatus() != PreOrderStatus.READY || o.getBuyer() == null) continue;
                notify(o.getBuyer(), "Đơn đặt trước đã tới hub",
                        "Đơn " + o.getCode() + " đã tới " + hubDisplay + " và đang chờ kiểm nhận.", campaignId);
            }
        }
        notifyHubAdminsOnly(s.getHubId(), NOTI_ARRIVED_HUB, "Hàng tới hub, chờ xác nhận",
                nameOf(t.getDriver()) + " (Xe " + t.getTripNo() + ") đã giao hàng tới " + hubDisplay
                        + ". Mở Điểm trung chuyển để xác nhận đã nhận hàng.",
                t.getTripId());
        notifyCampaignAdminsWithType(NOTI_TYPE, "Xe " + t.getTripNo() + " đã tới " + hubDisplay,
                nameOf(t.getDriver()) + " đã giao hàng tới " + hubDisplay + ", đang chờ Admin Hub kiểm nhận.",
                campaignId, campaignId);
        notifySystemAdminsOnly("Xe " + t.getTripNo() + " đã tới " + hubDisplay,
                nameOf(t.getDriver()) + " đã giao hàng tới " + hubDisplay + ", đang chờ Admin Hub kiểm nhận.",
                campaignId);
    }

    /** Tài xế đã chở đơn này (để báo khi hub thấy thiếu / hư) */
    @Override
    @Transactional(readOnly = true)
    public User driverOf(int campaignId, int orderId) {
        HubTrip t = tripOfOrder(campaignId, orderId);
        return t != null ? t.getDriver() : null;
    }

    /** Chuyến xe chở đơn hàng này */
    @Override
    @Transactional(readOnly = true)
    public HubTrip tripOfOrder(int campaignId, int orderId) {
        return tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED).stream()
                .filter(t -> readStops(t.getStopsJson()).stream().anyMatch(s -> s.getOrderIds() != null && s.getOrderIds().contains(orderId)))
                .findFirst().orElse(null);
    }

    /** Hub dự kiến của đơn trên chuyến xe chưa huỷ (nếu có) */
    @Override
    @Transactional(readOnly = true)
    public Integer plannedHubIdOfOrder(int campaignId, int orderId) {
        for (HubTrip t : tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED)) {
            for (HubTripStop s : readStops(t.getStopsJson())) {
                if (s.getOrderIds() != null && s.getOrderIds().contains(orderId)) {
                    return s.getHubId();
                }
            }
        }
        return null;
    }

    /** Ghi nhận số tiền đã khấu trừ do thiếu/hư hàng lên chuyến xe và điểm dừng hub tương ứng */
    @Override
    @Transactional
    public void recordDamagePenalty(int tripId, int orderId, BigDecimal penalty) {
        if (penalty == null || penalty.signum() <= 0) return;
        HubTrip t = lock(tripId);
        BigDecimal current = t.getPenaltyAmount() == null ? BigDecimal.ZERO : t.getPenaltyAmount();
        t.setPenaltyAmount(current.add(penalty));
        List<HubTripStop> stops = readStops(t.getStopsJson());
        for (HubTripStop s : stops) {
            if (s.getOrderIds() != null && s.getOrderIds().contains(orderId)) {
                double prev = s.getPenaltyDeducted() == null ? 0.0 : s.getPenaltyDeducted();
                s.setPenaltyDeducted(prev + penalty.doubleValue());
            }
        }
        t.setStopsJson(writeStops(stops));
        t.setUpdatedAt(LocalDateTime.now());
        tripRepository.save(t);
    }

    @Override
    @Transactional
    public void tryFinishTripOnHubReceived(int campaignId, int hubId) {
        tryFinishTripOnHubReceived(campaignId, hubId, null);
    }

    /**
     * Khi Admin tại Hub duyệt nhận hàng (nhận đủ hoặc chốt nhận trừ hư):
     * Nếu tất cả các Hub trên chuyến đều đã được duyệt nhận -> Tự động hoàn tất & giải ngân cước xe cho tài xế!
     */
    @Override
    @Transactional
    public void tryFinishTripOnHubReceived(int campaignId, int hubId, java.util.Collection<Integer> confirmedOrderIds) {
        List<HubTrip> candidates = tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED);
        LocalDateTime now = LocalDateTime.now();
        for (HubTrip raw : candidates) {
            HubTrip t = lock(raw.getTripId());
            if ((t.getStatus() != HubTripStatus.IN_TRANSIT && t.getStatus() != HubTripStatus.DELIVERED)
                    || t.getPaidAt() != null || t.getDriver() == null) continue;
            List<HubTripStop> stops = readStops(t.getStopsJson());
            boolean hasThisHub = stops.stream().anyMatch(s -> s.getHubId() != null && s.getHubId() == hubId);
            if (!hasThisHub) continue;

            List<Integer> allTripOrderIds = stops.stream()
                    .filter(s -> s.getOrderIds() != null)
                    .flatMap(s -> s.getOrderIds().stream())
                    .toList();
            if (allTripOrderIds.isEmpty()) continue;

            List<PreOrder> allOrders = preOrderRepository.findAllById(allTripOrderIds);
            boolean allReceived = allOrders.stream().allMatch(p -> p.getHubReceivedAt() != null || p.getStatus() == PreOrderStatus.CANCELLED);

            boolean changed = false;
            boolean hubStopConfirmedNow = false;
            boolean stopArrivedByAdminNow = false;
            boolean stopConfirmedNow = false;
            boolean touchesConfirmedBatch = confirmedOrderIds == null;
            for (HubTripStop s : stops) {
                if (s.getOrderIds() != null && !s.getOrderIds().isEmpty()) {
                    if (confirmedOrderIds != null && s.getHubId() != null && s.getHubId() == hubId
                            && s.getOrderIds().stream().anyMatch(confirmedOrderIds::contains)) {
                        touchesConfirmedBatch = true;
                    }
                    List<PreOrder> orders = preOrderRepository.findAllById(s.getOrderIds());
                    boolean stopOrdersReceived = orders.stream().allMatch(p -> p.getHubReceivedAt() != null || p.getStatus() == PreOrderStatus.CANCELLED);
                    if (stopOrdersReceived) {
                        if (s.getHubId() != null && s.getHubId() == hubId) {
                            hubStopConfirmedNow = true;
                        }
                        if (s.getArrivedAt() == null) {
                            s.setArrivedAt(now.withNano(0).toString());
                            if (s.getHubId() != null && s.getHubId() == hubId) {
                                stopArrivedByAdminNow = true;
                            }
                            changed = true;
                        }
                        if (!Boolean.TRUE.equals(s.getConfirmed())) {
                            s.setConfirmed(true);
                            if (s.getHubId() != null && s.getHubId() == hubId) {
                                stopConfirmedNow = true;
                            }
                            changed = true;
                        }
                    }
                }
            }

            if (allReceived) {
                stops.forEach(s -> {
                    if (s.getArrivedAt() == null) s.setArrivedAt(now.withNano(0).toString());
                    if (!Boolean.TRUE.equals(s.getConfirmed())) s.setConfirmed(true);
                });
                t.setStopsJson(writeStops(stops));
                finish(t, now);
                log.info("[HubTrip] Trip #{} automatically finished & driver #{} paid because Admin verified goods at Hub",
                        t.getTripId(), t.getDriver().getId());
            } else if (changed || hubStopConfirmedNow) {
                if (changed) {
                    t.setStopsJson(writeStops(stops));
                    t.setUpdatedAt(now);
                    tripRepository.save(t);
                }
                broadcastState(t);
            }
            if (!allReceived && t.getStatus() == HubTripStatus.IN_TRANSIT && touchesConfirmedBatch && (stopArrivedByAdminNow || stopConfirmedNow)) {
                // Chỉ khi Admin Hub hiện tại xác nhận xong mới báo tài xế & Hub kế tiếp để chạy tiếp chặng sau
                for (int i = 0; i < stops.size() - 1; i++) {
                    HubTripStop cur = stops.get(i);
                    if (cur.getHubId() != null && cur.getHubId() == hubId && isStopConfirmed(cur)) {
                        HubTripStop next = stops.get(i + 1);
                        if (next.getHubId() != null && next.getArrivedAt() == null) {
                            String curHubDisplay = hubDisplayName(cur.getHubName());
                            String nextHubDisplay = hubDisplayName(next.getHubName());
                            notify(t.getDriver(),
                                    curHubDisplay + " đã kiểm nhận xong · Có thể đi tiếp",
                                    "Admin " + curHubDisplay + " đã xác nhận đủ hàng của Xe " + t.getTripNo()
                                            + ". Bạn có thể di chuyển tới điểm kế tiếp: " + nextHubDisplay + ".",
                                    campaignId);
                            notifyNextLegReady(t, next);
                        }
                        break;
                    }
                }
            }
        }
    }

    private void notifyNextLegReady(HubTrip t, HubTripStop next) {
        if (next == null || next.getHubId() == null || next.getArrivedAt() != null) return;
        int campaignId = t.getCampaign().getCampaignId();
        String nextHubDisplay = hubDisplayName(next.getHubName());
        String nextTitle = "Xe " + t.getTripNo() + " đang tiến tới " + nextHubDisplay;
        String nextMsg = "Xe " + t.getTripNo() + " đã bàn giao và được kiểm nhận xong chặng trước, đang trên đường tới "
                + nextHubDisplay + ". Nhấn để theo dõi vị trí xe trên bản đồ.";
        notifyHubAdminsOnly(next.getHubId(), NOTI_NEXT_LEG, nextTitle, nextMsg, t.getTripId());
        notifyCampaignAdminsWithType(NOTI_NEXT_LEG, nextTitle, nextMsg, t.getTripId(), campaignId);
        notifySystemAdminsOnly(nextTitle,
                "Xe " + t.getTripNo() + " đã bàn giao xong chặng trước và đang trên đường tới " + nextHubDisplay + ".",
                campaignId);
    }

    @Override
    @Transactional
    public void cancelTripsForCampaign(int campaignId, String reason) {
        LocalDateTime now = LocalDateTime.now();
        List<HubTrip> trips = tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED);
        for (HubTrip raw : trips) {
            HubTrip t = lock(raw.getTripId());
            if (t.getStatus() == HubTripStatus.DELIVERED || t.getStatus() == HubTripStatus.CANCELLED) continue;
            if (t.getDriver() != null) {
                notify(t.getDriver(), "Chuyến xe chở hàng ra hub đã huỷ",
                        "Chiến dịch \"" + t.getCampaign().getTitle() + "\" đã bị huỷ (" + reason + "), chuyến Xe " + t.getTripNo() + " không còn hiệu lực.",
                        campaignId);
            }
            t.setStatus(HubTripStatus.CANCELLED);
            t.setUpdatedAt(now);
            tripRepository.save(t);
            detachTripFromShipperLocation(t.getTripId());
            broadcastState(t);
        }
    }

    // ═════════════════════════════ nội bộ ═════════════════════════════

    /** Lưu vào đơn cước trả shipper giao chặng cuối, tính theo khoảng cách từ hub của chuyến tới địa chỉ người mua */
    private void setLastMilePay(Campaign c, List<HubTripSyncRequest.Trip> trips) {
        Map<Integer, HubTripStop> stopOfOrder = new LinkedHashMap<>();
        for (HubTripSyncRequest.Trip pt : trips) {
            if (pt.getStops() == null) continue;
            for (HubTripStop stop : pt.getStops()) {
                if (stop.getOrderIds() != null) stop.getOrderIds().forEach(id -> stopOfOrder.put(id, stop));
            }
        }
        if (stopOfOrder.isEmpty()) return;
        for (PreOrder o : preOrderRepository.findAllById(stopOfOrder.keySet())) {
            if (o.getCampaign().getCampaignId() != c.getCampaignId()
                    || CampaignShippingCalculator.PICKUP.equalsIgnoreCase(o.getFulfillmentMethod())) continue;
            HubTripStop stop = stopOfOrder.get(o.getPreOrderId());
            BigDecimal pay;
            if (stop.getHubLatitude() != null && stop.getHubLongitude() != null
                    && o.getShippingLatitude() != null && o.getShippingLongitude() != null) {
                double km = GeoUtils.haversineKm(stop.getHubLatitude(), stop.getHubLongitude(), o.getShippingLatitude(), o.getShippingLongitude())
                        * GeoUtils.ROAD_FACTOR;
                pay = shippingCalculator.baseFee(km);
            } else {
                pay = nz(o.getShippingBaseFee() != null ? o.getShippingBaseFee() : shippingCalculator.baseFee(1));
            }
            o.setHubDeliveryPay(pay);
            preOrderRepository.save(o);
        }
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    /** Xe của tài xế phải đủ tải và đúng phân khúc hạng xe của chuyến (1 tấn / 2,5 tấn / 5 tấn) */
    private boolean matchesTier(int driverCap, BigDecimal totalKg, Integer vehicleKg) {
        if (totalKg == null) return false;
        double kg = totalKg.doubleValue();
        if (driverCap < feeCalculator.getMinVehicleKg() || driverCap < kg) return false;
        double requiredMax = feeCalculator.tierFor(kg, vehicleKg).maxKg();
        boolean hasMatchingVehicle = java.util.Arrays.stream(VehicleType.values())
                .anyMatch(v -> v.getCapacityKg() >= kg && feeCalculator.tierFor(v.getCapacityKg()).maxKg() == requiredMax);
        if (!hasMatchingVehicle) {
            // Vùng đệm 2.001 - 2.500 kg (không có xe tải 2,5T trong VehicleType): cho phép hạng xe nhỏ nhất chở được (5T)
            double fallbackMax = java.util.Arrays.stream(VehicleType.values())
                    .filter(v -> v.getCapacityKg() >= kg)
                    .mapToDouble(v -> feeCalculator.tierFor(v.getCapacityKg()).maxKg())
                    .min()
                    .orElse(requiredMax);
            return feeCalculator.tierFor(driverCap).maxKg() == fallbackMax;
        }
        return feeCalculator.tierFor(driverCap).maxKg() == requiredMax;
    }

    private void requireCapacity(User driver, BigDecimal totalKg, Integer vehicleKg) {
        int capacity = VehicleType.capacityKgOf(driver.getVehicleType());
        if (!matchesTier(capacity, totalKg, vehicleKg)) {
            throw new AppException(ErrorCode.HUB_TRIP_VEHICLE_TOO_SMALL);
        }
    }

    private HubTrip lock(int tripId) {
        return tripRepository.findByIdForUpdate(tripId).orElseThrow(() -> new AppException(ErrorCode.HUB_TRIP_NOT_FOUND));
    }

    private HubTrip lockMine(int tripId) {
        HubTrip t = lock(tripId);
        if (t.getDriver() == null || t.getDriver().getId() != currentUserId()) throw new AppException(ErrorCode.HUB_TRIP_NOT_FOUND);
        return t;
    }

    private int currentUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth.getName() == null || !auth.getName().matches("\\d+")) throw new AppException(ErrorCode.UNAUTHENTICATED);
        return Integer.parseInt(auth.getName());
    }

    private User findDriver(int userId) {
        User user = userRepository.findById(userId)
                .filter(u -> u.getRole() != null && "SHIPPER".equalsIgnoreCase(u.getRole().getName()))
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));
        if (user.getStatus() == UserStatus.LOCKED) {
            throw new AppException(ErrorCode.USER_LOCKED);
        }
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new AppException(ErrorCode.USER_NOT_ACTIVE);
        }
        return user;
    }

    private static boolean isTripLockedForSync(HubTrip t) {
        return t.getStatus() == HubTripStatus.IN_TRANSIT
                || t.getStatus() == HubTripStatus.DELIVERED;
    }

    private void requireStopOrdersReady(HubTrip t) {
        List<Integer> ids = readStops(t.getStopsJson()).stream()
                .filter(s -> s.getOrderIds() != null)
                .flatMap(s -> s.getOrderIds().stream())
                .toList();
        if (ids.isEmpty()) return;
        boolean hasUnready = preOrderRepository.findAllById(ids).stream()
                .anyMatch(p -> p.getStatus() == PreOrderStatus.DEPOSIT_PAID || p.getStatus() == PreOrderStatus.PROCESSING);
        if (hasUnready) {
            throw new AppException(ErrorCode.CAMPAIGN_ORDERS_NOT_PACKED);
        }
    }

    private void validateTripGeofence(HubTrip t, User driver, Double reqLat, Double reqLng,
            Double targetLat, Double targetLng, String targetAddress) {
        if (geofenceRadiusMeters <= 0) {
            return;
        }
        Double destLat = targetLat;
        Double destLng = targetLng;
        if ((destLat == null || destLng == null) && targetAddress != null && !targetAddress.isBlank() && googleMapService != null) {
            try {
                double[] coords = googleMapService.geocodeAddress(targetAddress);
                if (coords != null && coords.length == 2 && GeoUtils.isValidCoordinate(coords[0], coords[1])) {
                    destLat = coords[0];
                    destLng = coords[1];
                }
            } catch (Exception e) {
                log.warn("[Geofence] Geocode failed for HubTrip #{} address '{}': {}", t.getTripId(), targetAddress, e.getMessage());
            }
        }
        if (!GeoUtils.isValidCoordinate(destLat, destLng)) {
            return;
        }
        Double shipperLat = reqLat;
        Double shipperLng = reqLng;
        if ((shipperLat != null || shipperLng != null) && !GeoUtils.isValidCoordinate(shipperLat, shipperLng)) {
            throw new AppException(ErrorCode.DELIVERY_LOCATION_REQUIRED);
        }
        if (shipperLat == null) {
            LocalDateTime freshCutoff = LocalDateTime.now().minusMinutes(2);
            ShipperLocation loc = shipperLocationRepository.findTopByHubTrip_TripIdOrderByUpdatedAtDesc(t.getTripId())
                    .filter(l -> l.getShipper() != null && l.getShipper().getId() == driver.getId())
                    .or(() -> shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(driver))
                    .filter(l -> !Boolean.TRUE.equals(l.getGpsOff()))
                    .filter(l -> l.getUpdatedAt() != null && !l.getUpdatedAt().isBefore(freshCutoff))
                    .orElse(null);
            if (loc != null && GeoUtils.isValidCoordinate(loc.getLatitude(), loc.getLongitude())) {
                shipperLat = loc.getLatitude();
                shipperLng = loc.getLongitude();
            }
        }
        if (!GeoUtils.isValidCoordinate(shipperLat, shipperLng)) {
            throw new AppException(ErrorCode.DELIVERY_LOCATION_REQUIRED);
        }
        double distanceMeters = GeoUtils.haversineMeters(shipperLat, shipperLng, destLat, destLng);
        if (distanceMeters > geofenceRadiusMeters) {
            log.warn("[Geofence] HubTrip #{} blocked for driver #{}: {}m away from '{}' (allowed {}m)",
                    t.getTripId(), driver.getId(), Math.round(distanceMeters), targetAddress, Math.round(geofenceRadiusMeters));
            throw new AppException(ErrorCode.DELIVERY_GEOFENCE_EXCEEDED,
                    ErrorCode.DELIVERY_GEOFENCE_EXCEEDED.getMessage(),
                    Map.of(
                            "currentDistanceMeters", Math.round(distanceMeters),
                            "allowedRadiusMeters", Math.round(geofenceRadiusMeters),
                            "destinationAddress", targetAddress != null ? targetAddress : ""
                    ));
        }
    }

    private static boolean isValidCoordinate(Double lat, Double lng) {
        return lat != null && lng != null
                && Double.isFinite(lat) && Double.isFinite(lng)
                && lat >= -90.0 && lat <= 90.0
                && lng >= -180.0 && lng <= 180.0
                && !(Math.abs(lat) < 1e-6 && Math.abs(lng) < 1e-6);
    }

    private void upsertTripLocation(User driver, HubTrip t, Double lat, Double lng, String phase) {
        if (driver == null) return;
        LocalDateTime now = LocalDateTime.now();
        ShipperLocation loc = shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(driver)
                .orElseGet(() -> ShipperLocation.builder().shipper(driver).build());
        loc.setHubTrip(t);
        loc.setOrder(null);
        loc.setDeliveryPhase(phase);
        loc.setUpdatedAt(now);
        loc.setLastSeenAt(now);
        if (isValidCoordinate(lat, lng)) {
            loc.setLatitude(lat);
            loc.setLongitude(lng);
            loc.setGpsOff(false);
        }
        shipperLocationRepository.save(loc);
    }

    private void detachTripFromShipperLocation(int tripId) {
        List<ShipperLocation> locs = shipperLocationRepository.findByHubTrip_TripId(tripId);
        if (locs.isEmpty()) return;
        for (ShipperLocation loc : locs) {
            loc.setHubTrip(null);
            loc.setDeliveryPhase(null);
        }
        shipperLocationRepository.saveAll(locs);
    }

    private void broadcastState(HubTrip t) {
        if (hubTripTrackingService == null || t == null) return;
        int tripId = t.getTripId();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    hubTripTrackingService.broadcastTripStateChange(tripId);
                }
            });
        } else {
            hubTripTrackingService.broadcastTripStateChange(tripId);
        }
    }

    private void broadcastDroppedHubs(int tripId, java.util.Collection<Integer> droppedHubIds) {
        if (hubTripTrackingService == null || droppedHubIds == null || droppedHubIds.isEmpty()) return;
        java.util.List<Integer> copy = new ArrayList<>(droppedHubIds);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    hubTripTrackingService.broadcastTripDroppedFromHubs(tripId, copy);
                }
            });
        } else {
            hubTripTrackingService.broadcastTripDroppedFromHubs(tripId, copy);
        }
    }

    private static String nvl(String value, String fallback) {
        return value != null && !value.isBlank() ? value : fallback;
    }

    private static LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return LocalDate.parse(s.substring(0, Math.min(10, s.length())));
        } catch (Exception e) {
            return null;
        }
    }

    private static List<Integer> declinedIds(HubTrip t) {
        String s = t.getDeclinedDriverIds();
        if (s == null || s.isBlank()) return new ArrayList<>();
        return Arrays.stream(s.split(",")).map(String::trim).filter(x -> x.matches("\\d+")).map(Integer::valueOf).collect(Collectors.toList());
    }

    private static void setDeclined(HubTrip t, int driverId, boolean declined) {
        List<Integer> ids = declinedIds(t);
        ids.remove(Integer.valueOf(driverId));
        if (declined) ids.add(driverId);
        t.setDeclinedDriverIds(ids.isEmpty() ? null : ids.stream().map(String::valueOf).collect(Collectors.joining(",")));
    }

    private static Set<Integer> hubIds(List<HubTripStop> stops) {
        return stops == null ? Set.of() : stops.stream().map(HubTripStop::getHubId).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    private static Set<String> loadedKeys(HubTrip t) {
        String s = t.getLoadedBoxes();
        return s == null || s.isBlank() ? new LinkedHashSet<>()
                : Arrays.stream(s.split(",")).map(String::trim).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** Thùng phải nhận lên xe: theo thứ tự hub trên lộ trình, mỗi đơn còn hiệu lực một dòng */
    private List<HubTripBox> boxesOf(HubTrip t) {
        List<HubTripStop> stops = readStops(t.getStopsJson());
        List<Integer> ids = stops.stream().filter(s -> s.getOrderIds() != null).flatMap(s -> s.getOrderIds().stream()).toList();
        if (ids.isEmpty()) return new ArrayList<>();
        Map<Integer, PreOrder> orders = preOrderRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(PreOrder::getPreOrderId, o -> o, (a, b) -> a));
        Set<String> keys = loadedKeys(t);
        List<HubTripBox> boxes = new ArrayList<>();
        for (HubTripStop s : stops) {
            if (s.getOrderIds() == null) continue;
            for (Integer id : s.getOrderIds()) {
                PreOrder o = orders.get(id);
                if (o == null || o.getStatus() == PreOrderStatus.CANCELLED || o.getCrateSize() == null) continue;
                List<Integer> loaded = new ArrayList<>();
                for (int n = 1; n <= o.getCrateQuantity(); n++) {
                    if (keys.contains(id + "-" + n)) loaded.add(n);
                }
                boxes.add(HubTripBox.builder().orderId(id).code(o.getCode()).recipientName(o.getRecipientName()).hubName(s.getHubName())
                        .crateKg(o.getCrateSize().kgDecimal().intValue()).crates(o.getCrateQuantity())
                        .crateWeights(com.sang.be_capnong.util.CrateSplitter.decodeWeights(o.getCrateWeights(), o.getCrateSize(), o.getCrateQuantity()))
                        .loaded(loaded)
                        .qrCode(t.getDriver() != null ? o.getQrCode() : null).build());
            }
        }
        return boxes;
    }

    private String writeStops(List<HubTripStop> stops) {
        try {
            return objectMapper.writeValueAsString(stops == null ? List.of() : stops);
        } catch (Exception e) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        }
    }

    private List<HubTripStop> readStops(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            return objectMapper.readValue(json, new TypeReference<List<HubTripStop>>() { });
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static String stopsText(List<HubTripStop> stops) {
        return stops.stream().map(s -> s.getHubName() + (s.getKg() != null ? " " + Math.round(s.getKg()) + " kg" : "")).collect(Collectors.joining(" → "));
    }

    private String tripText(Campaign c, HubTrip t) {
        return "Chiến dịch \"" + c.getTitle() + "\" Xe " + t.getTripNo() + ": nhận hàng tại "
                + (c.getCollectionSiteName() != null ? c.getCollectionSiteName() : "điểm tập kết")
                + (t.getPickupDate() != null ? " ngày " + t.getPickupDate().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) : "")
                + ", chở " + Math.round(t.getTotalKg().doubleValue()) + " kg ra " + stopsText(readStops(t.getStopsJson())) + ".";
    }

    private double netOf(BigDecimal gross) {
        if (gross == null) return 0;
        return gross.subtract(gross.multiply(serviceFeeRate).setScale(0, RoundingMode.HALF_UP)).doubleValue();
    }

    private static String nameOf(User u) {
        return u == null ? "Tài xế" : (u.getFullName() != null ? u.getFullName() : "Tài xế #" + u.getId());
    }

    private static String fit(String title) {
        return title.length() <= TITLE_MAX ? title : title.substring(0, TITLE_MAX - 1) + "…";
    }

    private void notify(User user, String title, String message, int campaignId) {
        notifyWithType(user, title, message, NOTI_TYPE, campaignId);
    }

    private void notifyWithType(User user, String title, String message, String type, int referenceId) {
        if (user == null) return;
        int userId = user.getId();
        String safeTitle = fit(title);
        Runnable send = () -> {
            try {
                // Reload user after commit so REQUIRES_NEW never waits on an outer row lock (e.g. findByIdForUpdate)
                User target = userRepository.findById(userId).orElse(user);
                notificationService.sendNotificationToUser(target, safeTitle, message, type, referenceId);
            } catch (Exception e) {
                log.warn("[HubTrip] notify user #{} failed: {}", userId, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }

    private void notifyAdmins(String title, String message, int campaignId) {
        notifyAdminsWithType(NOTI_TYPE, title, message, campaignId, campaignId);
    }

    private void notifyAdminsWithType(String type, String title, String message, int referenceId, int campaignId) {
        java.util.LinkedHashMap<Integer, User> recipients = new java.util.LinkedHashMap<>();
        for (User admin : userRepository.findByRole_NameAndStatusAndManagedHubIsNull("ADMIN", UserStatus.ACTIVE)) {
            recipients.put(admin.getId(), admin);
        }
        for (User campAdmin : userRepository.findByRole_NameAndStatusAndManagedCampaign_CampaignId("ADMIN", UserStatus.ACTIVE, campaignId)) {
            recipients.put(campAdmin.getId(), campAdmin);
        }
        for (User target : recipients.values()) {
            notifyWithType(target, title, message, type, referenceId);
        }
    }

    private void notifySystemAdminsOnly(String title, String message, int campaignId) {
        for (User admin : userRepository.findByRole_NameAndStatusAndManagedHubIsNull("ADMIN", UserStatus.ACTIVE)) {
            notifyWithType(admin, title, message, NOTI_TYPE, campaignId);
        }
    }

    private void notifyCampaignAdminsWithType(String type, String title, String message, int referenceId, int campaignId) {
        for (User campAdmin : userRepository.findByRole_NameAndStatusAndManagedCampaign_CampaignId("ADMIN", UserStatus.ACTIVE, campaignId)) {
            notifyWithType(campAdmin, title, message, type, referenceId);
        }
    }

    /** Chỉ gửi thông báo cho các Admin Hub trực tiếp phụ trách hubId */
    private void notifyHubAdminsOnly(Integer hubId, String type, String title, String message, int referenceId) {
        if (hubId == null) return;
        for (User hubAdmin : userRepository.findByRole_NameAndStatusAndManagedHub_HubId("ADMIN", UserStatus.ACTIVE, hubId)) {
            notifyWithType(hubAdmin, title, message, type, referenceId);
        }
    }

    private static String hubDisplayName(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return "Hub khu vực";
        if (s.regionMatches(true, 0, "hub", 0, 3)) return s;
        return "Hub " + s;
    }

    /** Tra cứu nhanh chuyến xe chở từng đơn trong chiến dịch (dùng cho màn hình nhận hàng tại Hub) */
    @Override
    @Transactional(readOnly = true)
    public Map<Integer, HubTrip> tripsByOrderId(int campaignId) {
        Map<Integer, HubTrip> map = new java.util.HashMap<>();
        for (HubTrip t : tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED)) {
            for (HubTripStop s : readStops(t.getStopsJson())) {
                if (s.getOrderIds() == null) continue;
                for (Integer oid : s.getOrderIds()) {
                    if (oid != null) map.putIfAbsent(oid, t);
                }
            }
        }
        return map;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Integer, OrderTripTimeline> timelinesByOrderId(int campaignId) {
        Map<Integer, OrderTripTimeline> map = new java.util.HashMap<>();
        for (HubTrip t : tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED)) {
            for (HubTripStop s : readStops(t.getStopsJson())) {
                if (s.getOrderIds() == null) continue;
                LocalDateTime arrived = parseDateTimeSafe(s.getArrivedAt());
                if (arrived == null && t.getStatus() == HubTripStatus.DELIVERED) {
                    arrived = t.getDeliveredAt();
                }
                OrderTripTimeline tl = new OrderTripTimeline(t.getStartedAt(), arrived);
                for (Integer oid : s.getOrderIds()) {
                    if (oid != null) map.putIfAbsent(oid, tl);
                }
            }
        }
        return map;
    }

    private static LocalDateTime parseDateTimeSafe(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return LocalDateTime.parse(value.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private HubTripResponse toResponse(HubTrip t) {
        List<HubTripBox> boxes = boxesOf(t);
        Campaign c = t.getCampaign();
        User d = t.getDriver();
        List<HubTripStop> stops = readStops(t.getStopsJson());
        for (HubTripStop s : stops) {
            s.setConfirmed(s.getArrivedAt() != null && isStopConfirmed(s));
            if (s.getHubId() != null) {
                hubRepository.findById(s.getHubId()).ifPresent(h -> s.setHubPhone(h.getPhone()));
                List<User> managers = userRepository.findByRole_NameAndStatusAndManagedHub_HubId("ADMIN", UserStatus.ACTIVE, s.getHubId());
                if (!managers.isEmpty()) {
                    s.setHubManagerName(managers.stream()
                            .map(User::getFullName)
                            .filter(n -> n != null && !n.isBlank())
                            .collect(Collectors.joining(", ")));
                    s.setHubManagerPhone(managers.stream()
                            .map(User::getPhoneNumber)
                            .filter(p -> p != null && !p.isBlank())
                            .findFirst()
                            .orElse(null));
                }
            }
        }
        return HubTripResponse.builder()
                .tripId(t.getTripId())
                .campaignId(c.getCampaignId())
                .campaignTitle(c.getTitle())
                .tripNo(t.getTripNo())
                .pickupDate(t.getPickupDate())
                .totalKg(t.getTotalKg() == null ? 0 : t.getTotalKg().doubleValue())
                .status(t.getStatus().name())
                .confirmed(t.isConfirmed())
                .stops(stops)
                .driverId(d != null ? d.getId() : null)
                .declinedDriverIds(declinedIds(t))
                .vehicleKg(t.getVehicleKg())
                .boxes(boxes)
                .boxTotal(boxes.stream().mapToInt(HubTripBox::getCrates).sum())
                .boxLoaded(boxes.stream().mapToInt(b -> b.getLoaded().size()).sum())
                .driverName(d != null ? d.getFullName() : null)
                .driverPhone(d != null ? d.getPhoneNumber() : null)
                .vehicleNumber(d != null ? d.getVehicleNumber() : null)
                .collectionSiteName(c.getCollectionSiteName())
                .collectionSiteAddress(c.getCollectionSiteAddress())
                .collectionSiteLatitude(c.getCollectionSiteLatitude())
                .collectionSiteLongitude(c.getCollectionSiteLongitude())
                .routeKm(t.getRouteKm())
                .feeAmount(t.getFeeAmount() == null ? 0 : t.getFeeAmount().doubleValue())
                .netAmount(netOf(t.getFeeAmount()))
                .serviceFeeRate(serviceFeeRate.doubleValue())
                .requiredDeposit(0)
                .depositAmount(t.getDepositAmount() == null ? 0 : t.getDepositAmount().doubleValue())
                .penaltyAmount(t.getPenaltyAmount() == null ? 0 : t.getPenaltyAmount().doubleValue())
                .depositReleasedAmount(t.getDepositReleasedAmount() == null ? 0 : t.getDepositReleasedAmount().doubleValue())
                .depositReleasedAt(t.getDepositReleasedAt())
                .paidAt(t.getPaidAt())
                .shortageNote(t.getShortageNote())
                .shortagePhotoUrl(t.getShortagePhotoUrl())
                .shortageReportedAt(t.getShortageReportedAt())
                .shortageResolution(t.getShortageResolution())
                .acceptedAt(t.getAcceptedAt())
                .arrivedAtSiteAt(t.getArrivedAtSiteAt())
                .startedAt(t.getStartedAt())
                .loadPhotoUrl(t.getLoadPhotoUrl())
                .deliveredAt(t.getDeliveredAt())
                .build();
    }
}
