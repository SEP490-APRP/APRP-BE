package com.sang.be_capnong.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashSet;
import com.sang.be_capnong.dto.response.hub.HubTripBox;
import com.sang.be_capnong.dto.request.hub.HubTripBoxRequest;
import com.sang.be_capnong.dto.request.hub.HubTripShortageRequest;
import com.sang.be_capnong.enums.CampaignDepositStatus;
import com.sang.be_capnong.enums.PreOrderStatus;
import com.sang.be_capnong.dto.request.hub.HubTripStop;
import com.sang.be_capnong.dto.request.hub.HubTripSyncRequest;
import com.sang.be_capnong.dto.response.hub.HubTripResponse;
import com.sang.be_capnong.entity.Campaign;
import com.sang.be_capnong.entity.CampaignDeposit;
import com.sang.be_capnong.entity.HubTrip;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.CampaignStatus;
import com.sang.be_capnong.enums.HubTripStatus;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.CampaignDepositRepository;
import com.sang.be_capnong.repository.CampaignRepository;
import com.sang.be_capnong.repository.HubTripRepository;
import com.sang.be_capnong.repository.PreOrderRepository;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.util.GeoUtils;
import java.util.LinkedHashMap;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.enums.VehicleType;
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
    /** Tài xế chở hàng ra hub ký quỹ trước 50% giá trị hàng hoá trên chuyến */
    private static final BigDecimal DRIVER_DEPOSIT_RATE = new BigDecimal("0.50");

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

    /** Phí dịch vụ trên cước xe ra hub: mặc định 0, tài xế nhận đủ cước theo bảng giá xe tải */
    @Value("${capnong.campaign.hubtrip.fee-rate:0}")
    @lombok.experimental.NonFinal
    BigDecimal serviceFeeRate = BigDecimal.ZERO;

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
        Campaign c = campaignRepository.findById(campaignId).orElseThrow(() -> new AppException(ErrorCode.CAMPAIGN_NOT_FOUND));
        if (request == null) throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        boolean confirm = Boolean.TRUE.equals(request.getConfirmed());
        // Đóng gói hết đơn trên các chuyến đang chốt rồi mới chốt xe: tài xế tới là có thùng để nhận
        if (request.getTrips() != null) {
            List<Integer> ids = request.getTrips().stream()
                    .filter(pt -> confirm || Boolean.TRUE.equals(pt.getConfirmed()))
                    .filter(t -> t.getStops() != null).flatMap(t -> t.getStops().stream())
                    .filter(s -> s.getOrderIds() != null).flatMap(s -> s.getOrderIds().stream()).toList();
            if (!ids.isEmpty() && preOrderRepository.findAllById(ids).stream().anyMatch(p -> p.getStatus() == PreOrderStatus.DEPOSIT_PAID)) {
                throw new AppException(ErrorCode.CAMPAIGN_ORDERS_NOT_PACKED);
            }
        }
        LocalDate pickup = parseDate(request.getPickupDate());
        LocalDateTime now = LocalDateTime.now();
        List<HubTrip> existing = tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED);
        Map<Integer, HubTrip> byNo = existing.stream().collect(Collectors.toMap(HubTrip::getTripNo, t -> t, (a, b) -> a));
        Set<Integer> planned = new HashSet<>();
        // Cước chặng cuối (hub -> địa chỉ) của các đơn trên những chuyến chưa lấy hàng
        List<HubTripSyncRequest.Trip> unlocked = (request.getTrips() == null ? List.<HubTripSyncRequest.Trip>of() : request.getTrips()).stream()
                .filter(pt -> pt.getTripNo() != null && pt.getTripNo() >= 1)
                .filter(pt -> {
                    HubTrip cur = byNo.get(pt.getTripNo());
                    return cur == null || (cur.getStatus() != HubTripStatus.IN_TRANSIT && cur.getStatus() != HubTripStatus.DELIVERED);
                }).toList();
        setLastMilePay(c, unlocked);

        for (HubTripSyncRequest.Trip pt : request.getTrips() == null ? List.<HubTripSyncRequest.Trip>of() : request.getTrips()) {
            if (pt.getTripNo() == null || pt.getTripNo() < 1) continue;
            planned.add(pt.getTripNo());
            HubTrip t = byNo.get(pt.getTripNo());
            User chosen = pt.getDriverId() == null ? null : findDriver(pt.getDriverId());
            if (t == null) {
                t = HubTrip.builder().campaign(c).tripNo(pt.getTripNo()).status(HubTripStatus.OPEN).createdAt(now).build();
            } else if (t.getStatus() == HubTripStatus.IN_TRANSIT || t.getStatus() == HubTripStatus.DELIVERED) {
                continue; // đã lấy hàng, giữ nguyên
            }
            // Tài xế vừa nhận trong lúc admin đang xếp lại xe: không đổi lộ trình của chuyến đã có người nhận
            // (bớt hub vì đơn bị huỷ do thiếu hàng thì được, thêm hub mới thì không)
            if (t.getDriver() != null && !hubIds(readStops(t.getStopsJson())).containsAll(hubIds(pt.getStops()))) {
                throw new AppException(ErrorCode.HUB_TRIP_TAKEN);
            }
            // Lộ trình đổi sang hub khác thì coi như chuyến mới: tài xế đã từ chối được xem lại
            if (!hubIds(readStops(t.getStopsJson())).equals(hubIds(pt.getStops()))) t.setDeclinedDriverIds(null);
            if (chosen != null) setDeclined(t, chosen.getId(), false);
            if (pt.getVehicleKg() != null) t.setVehicleKg(pt.getVehicleKg());
            BigDecimal oldKg = t.getTotalKg();
            LocalDate tripPickup = pt.getPickupDate() != null && !pt.getPickupDate().isBlank() ? parseDate(pt.getPickupDate()) : pickup;
            t.setPickupDate(tripPickup != null ? tripPickup : t.getPickupDate());
            t.setTotalKg(BigDecimal.valueOf(pt.getTotalKg() == null ? 0 : pt.getTotalKg()).setScale(2, RoundingMode.HALF_UP));
            t.setStopsJson(writeStops(pt.getStops()));
            Double km = feeCalculator.routeKm(c.getCollectionSiteLatitude(), c.getCollectionSiteLongitude(), pt.getStops());
            t.setRouteKm(km);
            // Sàn trả cước theo bảng giá xe tải (tính theo cỡ xe được chọn hoặc tải trọng thực tế)
            Integer vehKg = pt.getVehicleKg() != null ? pt.getVehicleKg() : t.getVehicleKg();
            t.setFeeAmount(feeCalculator.fee(km, pt.getTotalKg() == null ? 0 : pt.getTotalKg(), vehKg));
            if (chosen != null) requireCapacity(chosen, t.getTotalKg());
            boolean tripConfirm = confirm || Boolean.TRUE.equals(pt.getConfirmed());
            if (tripConfirm) t.setConfirmed(true);
            t.setUpdatedAt(now);
            if (chosen != null && (t.getDriver() == null || t.getDriver().getId() != chosen.getId())) {
                User old = t.getDriver();
                t.setDriver(chosen);
                t.setStatus(HubTripStatus.ACCEPTED);
                t.setAcceptedAt(now);
                if (old != null) notify(old, "Xe chở hàng ra hub đã đổi tài xế", "Chuyến Xe " + t.getTripNo() + " của chiến dịch \"" + c.getTitle() + "\" đã được giao cho tài xế khác.", c.getCampaignId());
                notify(chosen, "Bạn được giao xe chở hàng ra hub",
                        tripText(c, t) + (t.isConfirmed() ? " Bạn có thể tới điểm tập kết lấy hàng." : " Kế hoạch dự kiến, CapNong xác nhận sau khi cân hàng."), c.getCampaignId());
            } else if (t.getDriver() != null && tripConfirm) {
                notify(t.getDriver(), "Chốt xe chở hàng ra hub", tripText(c, t) + " Kế hoạch đã chốt, bạn có thể tới điểm tập kết lấy hàng.", c.getCampaignId());
            } else if (t.getDriver() != null && oldKg != null && oldKg.compareTo(t.getTotalKg()) != 0) {
                notify(t.getDriver(), "Xe ra hub đổi khối lượng", tripText(c, t) + " Trước đó " + Math.round(oldKg.doubleValue())
                        + " kg; cước mới " + t.getFeeAmount().setScale(0, RoundingMode.HALF_UP).toPlainString() + "đ.", c.getCampaignId());
            }
            tripRepository.save(t);
        }
        // Chuyến không còn trong kế hoạch: huỷ
        for (HubTrip t : existing) {
            if (planned.contains(t.getTripNo()) || t.getStatus() == HubTripStatus.IN_TRANSIT || t.getStatus() == HubTripStatus.DELIVERED) continue;
            if (t.getDriver() != null) {
                notify(t.getDriver(), "Chuyến xe chở hàng ra hub đã huỷ", "Kế hoạch xe của chiến dịch \"" + c.getTitle() + "\" đã thay đổi, chuyến Xe " + t.getTripNo() + " không còn.", c.getCampaignId());
            }
            t.setStatus(HubTripStatus.CANCELLED);
            t.setUpdatedAt(now);
            tripRepository.save(t);
        }
        return listForCampaign(campaignId);
    }

    /** Đã lập chuyến xe ra hub và gọi tài xế (chưa cần tài xế nhận) */
    @Override
    @Transactional(readOnly = true)
    public boolean trucksCalled(int campaignId) {
        return !tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED).isEmpty();
    }

    /** Đơn đã đóng gói đang ở đâu theo chuyến xe ra hub; đơn không đi theo chuyến nào coi như đã ở hub */
    @Override
    @Transactional(readOnly = true)
    public String hubStageOf(int campaignId, int orderId) {
        String stage = "AT_HUB";
        for (HubTrip t : tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED)) {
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
        // Chỉ hiện chuyến mà xe của tài xế chở được (xe máy không thấy chuyến chở cả trăm kg)
        return tripRepository.findByStatusAndCampaign_StatusInOrderByPickupDateAscTripNoAsc(HubTripStatus.OPEN,
                List.of(CampaignStatus.THRESHOLD_MET, CampaignStatus.FULFILLING)).stream()
                .filter(t -> t.getTotalKg() != null && capacity >= t.getTotalKg().doubleValue() && capacity >= feeCalculator.getMinVehicleKg())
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
        shipperTaskGuard.ensureCanAccept(me.getId(), com.sang.be_capnong.service.ShipperTaskGuard.TaskKind.HUB_TRIP);
        requireCapacity(me, t.getTotalKg());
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

    /** Trả chuyến lại để người khác nhận (chỉ khi chưa lấy hàng) */
    @Override
    @Transactional
    public HubTripResponse release(int tripId) {
        HubTrip t = lockMine(tripId);
        if (t.getStatus() != HubTripStatus.ACCEPTED) throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        User me = t.getDriver();
        t.setDriver(null);
        t.setStatus(HubTripStatus.OPEN);
        t.setAcceptedAt(null);
        setDeclined(t, me.getId(), true);
        t.setUpdatedAt(LocalDateTime.now());
        tripRepository.save(t);
        notifyAdmins("Tài xế trả chuyến xe chở hàng ra hub", nameOf(me) + " trả Xe " + t.getTripNo() + " của chiến dịch \"" + t.getCampaign().getTitle() + "\", chuyến đang chờ tài xế khác.", t.getCampaign().getCampaignId());
        return toResponse(t);
    }

    /** Tài xế đánh dấu các thùng của một đơn đã nhận lên xe (danh sách số thùng, thay cho lần trước) */
    @Override
    @Transactional
    public HubTripResponse loadBoxes(int tripId, HubTripBoxRequest request) {
        HubTrip t = lockMine(tripId);
        if (t.getStatus() != HubTripStatus.ACCEPTED) throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        if (!t.isConfirmed()) throw new AppException(ErrorCode.HUB_TRIP_NOT_CONFIRMED);
        if (t.getPickupDate() != null && LocalDate.now().isBefore(t.getPickupDate())) throw new AppException(ErrorCode.HUB_TRIP_TOO_EARLY);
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
        if (t.getStatus() != HubTripStatus.ACCEPTED) throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        if (!t.isConfirmed()) throw new AppException(ErrorCode.HUB_TRIP_NOT_CONFIRMED);
        if (request == null || request.getNote() == null || request.getNote().isBlank() || request.getNote().trim().length() > 500) {
            throw new AppException(ErrorCode.CAMPAIGN_INVALID_DATA);
        }
        String photo = requirePhoto(request.getPhotoUrl());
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
        if (t.getStatus() != HubTripStatus.ACCEPTED || t.getShortageReportedAt() == null) {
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
        if (t.getStatus() != HubTripStatus.ACCEPTED || t.getShortageReportedAt() == null) {
            throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        }
        List<HubTripBox> boxes = boxesOf(t);
        int totalLoaded = boxes.stream().mapToInt(b -> b.getLoaded().size()).sum();
        if (totalLoaded <= 0) {
            throw new AppException(ErrorCode.HUB_TRIP_BOXES_MISSING);
        }
        Campaign c = t.getCampaign();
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
                    notify(p.getBuyer(), "Đơn đặt trước bị huỷ do thiếu hàng tại điểm tập kết",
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
                    notify(p.getBuyer(), "Đơn đặt trước điều chỉnh do thiếu hàng tại điểm tập kết",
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

        // Cập nhật lại lộ trình và tổng kg thực tế trên xe
        List<HubTripStop> stops = readStops(t.getStopsJson());
        List<HubTripStop> updatedStops = new ArrayList<>();
        BigDecimal tripTotalKg = BigDecimal.ZERO;
        for (HubTripStop s : stops) {
            List<Integer> keptIds = s.getOrderIds() == null ? List.of()
                    : s.getOrderIds().stream().filter(id -> !cancelledOrderIds.contains(id)).toList();
            if (keptIds.isEmpty()) continue;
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
        t.setLoadedBoxes(newLoadedKeys.isEmpty() ? null : String.join(",", newLoadedKeys));
        t.setShortageReportedAt(null);
        t.setShortageResolution("PARTIAL_DEPARTED");
        t.setUpdatedAt(now);
        tripRepository.save(t);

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
    public HubTripResponse start(int tripId, String photoUrl) {
        HubTrip t = lockMine(tripId);
        if (t.getStatus() != HubTripStatus.ACCEPTED) throw new AppException(ErrorCode.HUB_TRIP_INVALID_STATUS);
        if (!t.isConfirmed()) throw new AppException(ErrorCode.HUB_TRIP_NOT_CONFIRMED);
        // Điểm tập kết còn mở thì hàng chưa được rời đi
        if (t.getPickupDate() != null && LocalDate.now().isBefore(t.getPickupDate())) {
            throw new AppException(ErrorCode.HUB_TRIP_TOO_EARLY);
        }
        // Nhận đủ từng thùng lên xe rồi mới chạy
        if (boxesOf(t).stream().anyMatch(b -> b.getLoaded().size() < b.getCrates())) {
            throw new AppException(ErrorCode.HUB_TRIP_BOXES_MISSING);
        }
        String photo = requirePhoto(photoUrl);
        LocalDateTime now = LocalDateTime.now();
        t.setLoadPhotoUrl(photo);
        t.setStatus(HubTripStatus.IN_TRANSIT);
        t.setStartedAt(now);
        t.setUpdatedAt(now);
        tripRepository.save(t);
        notifyAdmins("Xe chở hàng đã rời điểm tập kết", nameOf(t.getDriver()) + " đã lấy hàng Xe " + t.getTripNo() + " của chiến dịch \"" + t.getCampaign().getTitle() + "\", đang chở ra hub.", t.getCampaign().getCampaignId());
        return toResponse(t);
    }

    /** Đã giao hàng của một hub; chỉ giải ngân & hoàn cọc sau khi Admin tại hub kiểm nhận đủ hàng */
    @Override
    @Transactional
    public HubTripResponse arriveStop(int tripId, int hubId, String photoUrl) {
        String photo = requirePhoto(photoUrl);
        HubTrip t = lockMine(tripId);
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
        for (int i = 0; i < stops.size(); i++) {
            HubTripStop prev = stops.get(i);
            if (i < stopIdx && (prev.getArrivedAt() == null || !isStopConfirmed(prev))) {
                throw new AppException(ErrorCode.HUB_PREVIOUS_STOP_NOT_CONFIRMED);
            }
            if (prev.getArrivedAt() != null && !isStopConfirmed(prev)) {
                throw new AppException(ErrorCode.HUB_PREVIOUS_STOP_NOT_CONFIRMED);
            }
        }
        HubTripStop stop = stops.get(stopIdx);
        LocalDateTime now = LocalDateTime.now();
        stop.setArrivedAt(now.withNano(0).toString());
        stop.setPhotoUrl(photo);
        t.setStopsJson(writeStops(stops));
        t.setUpdatedAt(now);
        announceArrival(t, stop);
        if (stops.stream().allMatch(s -> s.getArrivedAt() != null)) {
            if (allOrdersReceivedAtHub(stops)) {
                finish(t, now);
            } else {
                t.setStatus(HubTripStatus.DELIVERED);
                t.setDeliveredAt(now);
                tripRepository.save(t);
            }
        } else {
            tripRepository.save(t);
        }
        return toResponse(t);
    }

    /** Ảnh làm bằng chứng khi hàng thiếu / hư giữa điểm tập kết, xe và hub */
    private static String requirePhoto(String url) {
        if (url == null || url.isBlank() || url.trim().length() > 500) throw new AppException(ErrorCode.HUB_PHOTO_REQUIRED);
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
        if (stop == null || stop.getOrderIds() == null || stop.getOrderIds().isEmpty()) return true;
        return preOrderRepository.findAllById(stop.getOrderIds()).stream()
                .allMatch(p -> p.getHubReceivedAt() != null || p.getStatus() == PreOrderStatus.CANCELLED);
    }

    private void finish(HubTrip t, LocalDateTime now) {
        t.setStatus(HubTripStatus.DELIVERED);
        if (t.getDeliveredAt() == null) t.setDeliveredAt(now);
        t.setUpdatedAt(now);
        // Hoàn gỡ phần tiền ký quỹ còn lại (nếu chưa hoàn hết theo từng hub) trước khi giải ngân cước
        BigDecimal released = BigDecimal.ZERO;
        if (t.getDepositReleasedAt() == null && t.getDepositAmount() != null && t.getDepositAmount().signum() > 0) {
            released = escrowService.releaseDriverTripDeposit(t, "toàn bộ hub đã kiểm nhận hàng xong");
            if (released.signum() > 0) {
                BigDecimal prev = t.getDepositReleasedAmount() == null ? BigDecimal.ZERO : t.getDepositReleasedAmount();
                t.setDepositReleasedAmount(prev.add(released));
            }
            t.setDepositReleasedAt(now);
        }
        // Trả cước chuyến cho tài xế từ ví sàn (chỉ một lần)
        if (t.getPaidAt() == null && t.getFeeAmount() != null) {
            BigDecimal net = escrowService.payHubTrip(t.getDriver(), "Xe " + t.getTripNo() + " chiến dịch " + t.getCampaign().getCode(), t.getFeeAmount(), serviceFeeRate);
            t.setPayoutAmount(net);
            t.setPaidAt(now);
            if (net.signum() > 0 || released.signum() > 0) {
                String msg = "Chuyến Xe " + t.getTripNo() + " chiến dịch \"" + t.getCampaign().getTitle() + "\" đã được hub kiểm nhận.";
                if (released.signum() > 0) msg += " Đã hoàn gỡ ký quỹ " + released.setScale(0, RoundingMode.HALF_UP).toPlainString() + "đ.";
                if (net.signum() > 0) msg += " Tiền cước " + net.setScale(0, RoundingMode.HALF_UP).toPlainString() + "đ đã cộng vào ví.";
                notify(t.getDriver(), "Đã nhận cước chuyến xe ra hub", msg, t.getCampaign().getCampaignId());
            }
        }
        tripRepository.save(t);
    }

    /** Xe tới một hub: nhắc admin xác nhận nhận hàng, báo người mua đơn đã tới nơi */
    private void announceArrival(HubTrip t, HubTripStop s) {
        int campaignId = t.getCampaign().getCampaignId();
        if (s.getOrderIds() != null) {
            for (PreOrder o : preOrderRepository.findAllById(s.getOrderIds())) {
                if (o.getStatus() != PreOrderStatus.READY || o.getBuyer() == null) continue;
                notify(o.getBuyer(), "Đơn đặt trước đã tới hub",
                        "Đơn " + o.getCode() + " đã tới hub " + s.getHubName() + " và đang chờ shipper giao tới bạn.", campaignId);
            }
        }
        notifyHubAndSystemAdmins(s.getHubId(), "Hàng tới hub, chờ xác nhận", nameOf(t.getDriver()) + " (Xe " + t.getTripNo() + ") đã giao hàng tới hub "
                + s.getHubName() + ". Mở Điểm trung chuyển để xác nhận đã nhận hàng.", campaignId);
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

    /** Số tiền tài xế cần ký quỹ trước khi chở (50% giá trị hàng trên chuyến) */
    private BigDecimal tripRequiredDeposit(HubTrip t) {
        return tripGoodsValue(t).multiply(DRIVER_DEPOSIT_RATE).setScale(0, RoundingMode.HALF_UP);
    }

    /** Tổng giá trị hàng hoá của một danh sách đơn */
    private BigDecimal goodsValueOfOrders(List<Integer> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) return BigDecimal.ZERO;
        return preOrderRepository.findAllById(orderIds).stream()
                .map(o -> {
                    if (o.getTotalAmount() != null && o.getTotalAmount().signum() > 0) return o.getTotalAmount();
                    if (o.getUnitPrice() != null && o.getTotalKg() != null) {
                        return o.getUnitPrice().multiply(o.getTotalKg()).setScale(0, RoundingMode.HALF_UP);
                    }
                    return BigDecimal.ZERO;
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Tổng giá trị hàng hoá trên chuyến xe (cơ sở để tài xế ký quỹ trước khi chở) */
    private BigDecimal tripGoodsValue(HubTrip t) {
        List<Integer> ids = readStops(t.getStopsJson()).stream()
                .filter(s -> s.getOrderIds() != null)
                .flatMap(s -> s.getOrderIds().stream())
                .distinct()
                .toList();
        return goodsValueOfOrders(ids);
    }

    /**
     * Khi Admin tại Hub duyệt nhận hàng (nhận đủ hoặc chốt nhận trừ hư):
     * 1. Hoàn gỡ ngay phần tiền ký quỹ (50%) tương ứng với các đơn của Hub đó (sau khi trừ hư/thiếu nếu có).
     * 2. Nếu tất cả các Hub trên chuyến đều đã được duyệt nhận -> Tự động hoàn nốt & giải ngân cước xe cho tài xế!
     */
    @Override
    @Transactional
    public void tryFinishTripOnHubReceived(int campaignId, int hubId) {
        List<HubTrip> trips = tripRepository.findByCampaign_CampaignIdAndStatusNotOrderByTripNoAsc(campaignId, HubTripStatus.CANCELLED);
        LocalDateTime now = LocalDateTime.now();
        for (HubTrip t : trips) {
            if (t.getPaidAt() != null || t.getDriver() == null) continue;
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
            for (HubTripStop s : stops) {
                if (s.getOrderIds() != null && !s.getOrderIds().isEmpty()) {
                    List<PreOrder> orders = preOrderRepository.findAllById(s.getOrderIds());
                    boolean stopOrdersReceived = orders.stream().allMatch(p -> p.getHubReceivedAt() != null || p.getStatus() == PreOrderStatus.CANCELLED);
                    if (stopOrdersReceived) {
                        if (s.getArrivedAt() == null) {
                            s.setArrivedAt(now.withNano(0).toString());
                            changed = true;
                        }
                        // Hoàn cọc ngay cho từng hub đã kiểm nhận xong (không đợi toàn bộ các hub khác)
                        if (s.getDepositReleasedAt() == null && t.getDepositReleasedAt() == null
                                && t.getDepositAmount() != null && t.getDepositAmount().signum() > 0) {
                            BigDecimal stopShare = s.getDepositShare() != null
                                    ? BigDecimal.valueOf(s.getDepositShare())
                                    : goodsValueOfOrders(s.getOrderIds()).multiply(DRIVER_DEPOSIT_RATE).setScale(0, RoundingMode.HALF_UP);
                            BigDecimal stopPenalty = BigDecimal.valueOf(s.getPenaltyDeducted() != null ? s.getPenaltyDeducted() : 0.0);
                            BigDecimal targetRelease = stopShare.subtract(stopPenalty).max(BigDecimal.ZERO);
                            BigDecimal released = escrowService.releaseDriverTripDepositPart(t, targetRelease,
                                    "Hub " + (s.getHubName() != null ? s.getHubName() : "#" + s.getHubId()) + " đã kiểm nhận xong");
                            if (released.signum() > 0) {
                                BigDecimal prev = t.getDepositReleasedAmount() == null ? BigDecimal.ZERO : t.getDepositReleasedAmount();
                                t.setDepositReleasedAmount(prev.add(released));
                                if (!allReceived) {
                                    notify(t.getDriver(), "Hoàn ký quỹ tại " + (s.getHubName() != null ? s.getHubName() : "hub"),
                                            "Hub " + (s.getHubName() != null ? s.getHubName() : "") + " đã kiểm nhận xong hàng trên Xe " + t.getTripNo()
                                                    + ". Hệ thống đã hoàn gỡ ký quỹ " + released.setScale(0, RoundingMode.HALF_UP).toPlainString() + "đ vào ví của bạn.",
                                            campaignId);
                                }
                            }
                            s.setDepositReleasedAt(now.withNano(0).toString());
                            changed = true;
                        }
                    }
                }
            }

            if (allReceived) {
                stops.forEach(s -> {
                    if (s.getArrivedAt() == null) s.setArrivedAt(now.withNano(0).toString());
                });
                t.setStopsJson(writeStops(stops));
                finish(t, now);
                log.info("[HubTrip] Trip #{} automatically finished & driver #{} paid because Admin verified goods at Hub",
                        t.getTripId(), t.getDriver().getId());
            } else if (changed) {
                t.setStopsJson(writeStops(stops));
                tripRepository.save(t);
            }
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

    /** Xe của tài xế phải chở được tổng kg của chuyến (và không nhỏ hơn mức tối thiểu cho chuyến ra hub) */
    private void requireCapacity(User driver, BigDecimal totalKg) {
        int capacity = VehicleType.capacityKgOf(driver.getVehicleType());
        if (capacity < feeCalculator.getMinVehicleKg() || (totalKg != null && capacity < totalKg.doubleValue())) {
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
        return userRepository.findById(userId)
                .filter(u -> u.getRole() != null && "SHIPPER".equalsIgnoreCase(u.getRole().getName()))
                .orElseThrow(() -> new AppException(ErrorCode.USER_NOT_EXISTED));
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
        try {
            notificationService.sendNotificationToUser(user, fit(title), message, NOTI_TYPE, campaignId);
        } catch (Exception e) {
            log.warn("[HubTrip] notify user #{} failed: {}", user.getId(), e.getMessage());
        }
    }

    private void notifyAdmins(String title, String message, int campaignId) {
        java.util.LinkedHashMap<Integer, User> recipients = new java.util.LinkedHashMap<>();
        for (User admin : userRepository.findByRole_NameAndStatusAndManagedHubIsNull("ADMIN", UserStatus.ACTIVE)) {
            recipients.put(admin.getId(), admin);
        }
        for (User campAdmin : userRepository.findByRole_NameAndStatusAndManagedCampaign_CampaignId("ADMIN", UserStatus.ACTIVE, campaignId)) {
            recipients.put(campAdmin.getId(), campAdmin);
        }
        for (User target : recipients.values()) {
            notify(target, title, message, campaignId);
        }
    }

    /** Gửi thông báo cho Admin tổng, Admin chiến dịch (nếu có) và các Admin khu vực phụ trách đúng hubId */
    private void notifyHubAndSystemAdmins(Integer hubId, String title, String message, int campaignId) {
        java.util.LinkedHashMap<Integer, User> recipients = new java.util.LinkedHashMap<>();
        for (User admin : userRepository.findByRole_NameAndStatusAndManagedHubIsNull("ADMIN", UserStatus.ACTIVE)) {
            recipients.put(admin.getId(), admin);
        }
        for (User campAdmin : userRepository.findByRole_NameAndStatusAndManagedCampaign_CampaignId("ADMIN", UserStatus.ACTIVE, campaignId)) {
            recipients.put(campAdmin.getId(), campAdmin);
        }
        if (hubId != null) {
            for (User hubAdmin : userRepository.findByRole_NameAndStatusAndManagedHub_HubId("ADMIN", UserStatus.ACTIVE, hubId)) {
                recipients.put(hubAdmin.getId(), hubAdmin);
            }
        }
        for (User target : recipients.values()) {
            notify(target, title, message, campaignId);
        }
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
                .startedAt(t.getStartedAt())
                .loadPhotoUrl(t.getLoadPhotoUrl())
                .deliveredAt(t.getDeliveredAt())
                .build();
    }
}
