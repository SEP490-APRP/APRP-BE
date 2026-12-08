package com.sang.be_capnong.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sang.be_capnong.dto.request.hub.HubTripLocationRequest;
import com.sang.be_capnong.dto.request.hub.HubTripStop;
import com.sang.be_capnong.dto.response.hub.HubTripLocationResponse;
import com.sang.be_capnong.dto.response.hub.HubTripSummaryResponse;
import com.sang.be_capnong.dto.response.hub.HubTripTrackingResponse;
import com.sang.be_capnong.entity.Campaign;
import com.sang.be_capnong.entity.HubTrip;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.entity.ShipperLocation;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.HubTripStatus;
import com.sang.be_capnong.enums.PreOrderStatus;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.repository.HubTripRepository;
import com.sang.be_capnong.repository.PreOrderRepository;
import com.sang.be_capnong.repository.ShipperLocationRepository;
import com.sang.be_capnong.repository.UserRepository;
import com.sang.be_capnong.service.AdminScopeService;
import com.sang.be_capnong.service.campaign.HubTripTrackingService;
import com.sang.be_capnong.util.GeoUtils;
import com.sang.be_capnong.util.SecurityUtils;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.security.Principal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class HubTripTrackingServiceImpl implements HubTripTrackingService {

    HubTripRepository tripRepository;
    PreOrderRepository preOrderRepository;
    UserRepository userRepository;
    ShipperLocationRepository shipperLocationRepository;
    AdminScopeService adminScopeService;
    ObjectMapper objectMapper;
    SimpMessagingTemplate messagingTemplate;

    public static String tripTopic(int tripId) {
        return "/topic/hub-trip/" + tripId + "/location";
    }

    public static String hubTopic(int tripId, int hubId) {
        return "/topic/hub-trip/" + tripId + "/hub/" + hubId + "/location";
    }

    @Override
    @Transactional(readOnly = true)
    public HubTripTrackingResponse getAdminTracking(int tripId) {
        HubTrip t = tripRepository.findById(tripId)
                .orElseThrow(() -> new AppException(ErrorCode.HUB_TRIP_NOT_FOUND));

        AdminScopeService.AdminScopeType scope = adminScopeService.currentScope();
        if (scope == AdminScopeService.AdminScopeType.SYSTEM_ADMIN || scope == AdminScopeService.AdminScopeType.NON_ADMIN) {
            throw new AppException(ErrorCode.HUB_TRIP_TRACKING_FORBIDDEN);
        }

        List<HubTripStop> stops = readStops(t.getStopsJson());
        if (scope == AdminScopeService.AdminScopeType.CAMPAIGN_ADMIN) {
            Integer managedCampaignId = adminScopeService.currentManagedCampaignId().orElse(null);
            if (managedCampaignId == null || t.getCampaign().getCampaignId() != managedCampaignId) {
                throw new AppException(ErrorCode.CAMPAIGN_ACCESS_DENIED);
            }
            return buildTrackingResponse(t, stops, "CAMPAIGN_ADMIN", null, tripTopic(tripId), -1);
        }

        // HUB_ADMIN: chỉ được xem chuyến có ghé Hub của mình; ẩn danh các Hub trung gian trước đó; không xem Hub sau mình
        Integer managedHubId = adminScopeService.currentManagedHubId().orElse(null);
        int ownIdx = findHubStopIndex(stops, managedHubId);
        if (managedHubId == null || ownIdx < 0) {
            throw new AppException(ErrorCode.HUB_ACCESS_DENIED);
        }
        return buildTrackingResponse(t, stops, "HUB_ADMIN", managedHubId, hubTopic(tripId, managedHubId), ownIdx);
    }

    @Override
    @Transactional(readOnly = true)
    public HubTripTrackingResponse getShipperTracking(int tripId) {
        HubTrip t = tripRepository.findById(tripId)
                .orElseThrow(() -> new AppException(ErrorCode.HUB_TRIP_NOT_FOUND));
        Integer userId = SecurityUtils.getCurrentUserIdOrNull();
        if (userId == null || t.getDriver() == null || t.getDriver().getId() != userId) {
            throw new AppException(ErrorCode.HUB_TRIP_TRACKING_FORBIDDEN);
        }
        List<HubTripStop> stops = readStops(t.getStopsJson());
        return buildTrackingResponse(t, stops, "SHIPPER", null, tripTopic(tripId), -1);
    }

    @Override
    @Transactional(readOnly = true)
    public List<HubTripSummaryResponse> getHubIncomingTrips(int hubId) {
        adminScopeService.requireCanAccessHub(hubId);
        boolean isSystemAdmin = adminScopeService.currentScope() == AdminScopeService.AdminScopeType.SYSTEM_ADMIN;
        List<HubTrip> candidates = tripRepository.findIncomingTrackingCandidates();

        List<HubTripSummaryResponse> result = new ArrayList<>();
        for (HubTrip t : candidates) {
            List<HubTripStop> stops = readStops(t.getStopsJson());
            int idx = findHubStopIndex(stops, hubId);
            if (idx < 0) continue;
            HubTripStop own = stops.get(idx);
            boolean stopArrived = own.getArrivedAt() != null;
            boolean stopConfirmed = stopArrived && isStopConfirmed(own);
            if (t.getStatus() == HubTripStatus.DELIVERED && stopConfirmed) {
                continue;
            }
            if (t.getStatus() == HubTripStatus.ACCEPTED && !t.isConfirmed()) {
                continue;
            }
            User d = t.getDriver();
            result.add(HubTripSummaryResponse.builder()
                    .tripId(t.getTripId())
                    .campaignId(t.getCampaign().getCampaignId())
                    .campaignTitle(t.getCampaign().getTitle())
                    .tripNo(t.getTripNo())
                    .status(t.getStatus().name())
                    .pickupDate(t.getPickupDate())
                    .startedAt(t.getStartedAt())
                    .driverName(d != null ? d.getFullName() : null)
                    .driverPhone(d != null ? d.getPhoneNumber() : null)
                    .vehicleNumber(d != null ? d.getVehicleNumber() : null)
                    .stopKg(own.getKg() != null ? own.getKg() : 0.0)
                    .stopOrderCount(own.getOrderCount() != null ? own.getOrderCount() : 0)
                    .stopIndex(idx)
                    .totalStops(stops.size())
                    .stopArrived(stopArrived)
                    .stopConfirmed(stopConfirmed)
                    .trackingActive(!isSystemAdmin && !stopConfirmed && isTripLiveTrackable(t))
                    .build());
        }
        result.sort(Comparator.comparing(HubTripSummaryResponse::isStopConfirmed)
                .thenComparing(HubTripSummaryResponse::getStartedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparingInt(HubTripSummaryResponse::getTripNo));
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean canPublishLocation(Integer tripId, Principal principal) {
        if (tripId == null || principal == null) {
            return false;
        }
        int userId;
        try {
            userId = Integer.parseInt(principal.getName());
        } catch (NumberFormatException e) {
            return false;
        }
        Optional<HubTrip> opt = tripRepository.findById(tripId);
        if (opt.isEmpty()) {
            return false;
        }
        HubTrip t = opt.get();
        if (t.getDriver() == null || t.getDriver().getId() != userId || t.getDriver().getStatus() != UserStatus.ACTIVE) {
            return false;
        }
        return isTripLiveTrackable(t);
    }

    @Override
    @Transactional
    public HubTripLocationResponse updateAndBroadcastLocation(HubTripLocationRequest request, Principal principal) {
        if (request == null || request.getTripId() == null || !canPublishLocation(request.getTripId(), principal)) {
            return null;
        }
        HubTrip t = tripRepository.findById(request.getTripId()).orElse(null);
        if (t == null || t.getDriver() == null) {
            return null;
        }
        User driver = t.getDriver();
        List<HubTripStop> stops = readStops(t.getStopsJson());
        int activeStopIdx = resolveActiveStopIndex(t, stops);

        if (Boolean.TRUE.equals(request.getGpsOff())) {
            LocalDateTime now = LocalDateTime.now();
            ShipperLocation loc = shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(driver)
                    .orElseGet(() -> ShipperLocation.builder().shipper(driver).build());
            loc.setHubTrip(t);
            loc.setOrder(null);
            loc.setGpsOff(true);
            loc.setUpdatedAt(now);
            loc.setLastSeenAt(now);
            if (loc.getOnline() == null) {
                loc.setOnline(false);
            }
            shipperLocationRepository.save(loc);

            HubTripLocationResponse offPayload = HubTripLocationResponse.builder()
                    .tripId(t.getTripId())
                    .tripStatus(t.getStatus().name())
                    .activeStopIndex(activeStopIdx)
                    .trackingActive(true)
                    .gpsOff(true)
                    .isFake(Boolean.TRUE.equals(request.getIsFake()))
                    .updatedAt(now)
                    .build();
            broadcastToTripAndActiveHubs(t, stops, activeStopIdx, null, null, true, Boolean.TRUE.equals(request.getIsFake()), now);
            return offPayload;
        }

        if (!isValidCoordinate(request.getLatitude(), request.getLongitude())) {
            return null;
        }

        LocalDateTime now = LocalDateTime.now();
        ShipperLocation loc = shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(driver)
                .orElseGet(() -> ShipperLocation.builder().shipper(driver).build());
        loc.setHubTrip(t);
        loc.setOrder(null);
        loc.setLatitude(request.getLatitude());
        loc.setLongitude(request.getLongitude());
        loc.setGpsOff(false);
        loc.setDeliveryPhase(resolvePhase(t.getStatus(), stops, activeStopIdx));
        loc.setUpdatedAt(now);
        loc.setLastSeenAt(now);
        if (loc.getOnline() == null) {
            loc.setOnline(false);
        }
        shipperLocationRepository.save(loc);

        EtaResult eta = computeEta(t, stops, activeStopIdx, request.getLatitude(), request.getLongitude());
        HubTripLocationResponse payload = HubTripLocationResponse.builder()
                .tripId(t.getTripId())
                .tripStatus(t.getStatus().name())
                .activeStopIndex(activeStopIdx)
                .trackingActive(true)
                .latitude(request.getLatitude())
                .longitude(request.getLongitude())
                .isFake(Boolean.TRUE.equals(request.getIsFake()))
                .gpsOff(false)
                .updatedAt(now)
                .distanceKm(eta.distanceKm)
                .estimatedMinutes(eta.estimatedMinutes)
                .build();

        broadcastToTripAndActiveHubs(t, stops, activeStopIdx, request.getLatitude(), request.getLongitude(), false, Boolean.TRUE.equals(request.getIsFake()), now);
        return payload;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void broadcastTripStateChange(int tripId) {
        tripRepository.findById(tripId).ifPresent(this::broadcastTripStateChange);
    }

    @Override
    public void broadcastTripDroppedFromHubs(int tripId, Collection<Integer> droppedHubIds) {
        if (droppedHubIds == null || droppedHubIds.isEmpty()) return;
        LocalDateTime now = LocalDateTime.now(com.sang.be_capnong.BE_CapNong.VN_ZONE);
        for (Integer hubId : droppedHubIds) {
            if (hubId == null) continue;
            HubTripLocationResponse offPayload = HubTripLocationResponse.builder()
                    .tripId(tripId)
                    .tripStatus(HubTripStatus.CANCELLED.name())
                    .activeStopIndex(-1)
                    .trackingActive(false)
                    .gpsOff(false)
                    .updatedAt(now)
                    .build();
            try {
                messagingTemplate.convertAndSend(hubTopic(tripId, hubId), offPayload);
            } catch (Exception e) {
                log.warn("[HubTripTracking] Broadcast dropped hub failed for trip {} hub {}: {}",
                        tripId, hubId, e.getMessage());
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public void broadcastTripStateChange(HubTrip trip) {
        if (trip == null) return;
        List<HubTripStop> stops = readStops(trip.getStopsJson());
        int activeStopIdx = resolveActiveStopIndex(trip, stops);
        boolean tripLive = isTripLiveTrackable(trip);

        ShipperLocation loc = shipperLocationRepository.findTopByHubTrip_TripIdOrderByUpdatedAtDesc(trip.getTripId()).orElse(null);
        boolean gpsOff = loc != null && Boolean.TRUE.equals(loc.getGpsOff());
        Double lat = tripLive && !gpsOff && loc != null ? loc.getLatitude() : null;
        Double lng = tripLive && !gpsOff && loc != null ? loc.getLongitude() : null;
        EtaResult eta = (lat != null && lng != null) ? computeEta(trip, stops, activeStopIdx, lat, lng) : new EtaResult(null, null);

        HubTripLocationResponse campaignPayload = HubTripLocationResponse.builder()
                .tripId(trip.getTripId())
                .tripStatus(trip.getStatus().name())
                .activeStopIndex(activeStopIdx)
                .trackingActive(tripLive)
                .latitude(lat)
                .longitude(lng)
                .gpsOff(gpsOff)
                .updatedAt(LocalDateTime.now())
                .distanceKm(eta.distanceKm)
                .estimatedMinutes(eta.estimatedMinutes)
                .build();
        try {
            messagingTemplate.convertAndSend(tripTopic(trip.getTripId()), campaignPayload);
        } catch (Exception e) {
            log.warn("[HubTripTracking] Broadcast trip state failed for trip {}: {}", trip.getTripId(), e.getMessage());
        }

        for (int i = 0; i < stops.size(); i++) {
            HubTripStop s = stops.get(i);
            if (s.getHubId() == null) continue;
            boolean stopDone = s.getArrivedAt() != null && isStopConfirmed(s);
            boolean hubLive = tripLive && !stopDone;
            int hubActiveIdx = !hubLive ? -1 : (activeStopIdx > i ? i : activeStopIdx);
            EtaResult hubEta = (hubLive && lat != null && lng != null)
                    ? computeEta(trip, stops, trip.getStatus() == HubTripStatus.IN_TRANSIT ? i : -1, lat, lng)
                    : new EtaResult(null, null);
            HubTripLocationResponse hubPayload = HubTripLocationResponse.builder()
                    .tripId(trip.getTripId())
                    .tripStatus(trip.getStatus().name())
                    .activeStopIndex(hubActiveIdx)
                    .trackingActive(hubLive)
                    .latitude(hubLive ? lat : null)
                    .longitude(hubLive ? lng : null)
                    .gpsOff(hubLive && gpsOff)
                    .updatedAt(LocalDateTime.now())
                    .distanceKm(hubEta.distanceKm)
                    .estimatedMinutes(hubEta.estimatedMinutes)
                    .build();
            try {
                messagingTemplate.convertAndSend(hubTopic(trip.getTripId(), s.getHubId()), hubPayload);
            } catch (Exception e) {
                log.warn("[HubTripTracking] Broadcast hub state failed for trip {} hub {}: {}",
                        trip.getTripId(), s.getHubId(), e.getMessage());
            }
        }
    }

    private void broadcastToTripAndActiveHubs(
            HubTrip t, List<HubTripStop> stops, int activeStopIdx,
            Double lat, Double lng, boolean gpsOff, boolean isFake, LocalDateTime now) {
        EtaResult campaignEta = (!gpsOff && lat != null && lng != null)
                ? computeEta(t, stops, activeStopIdx, lat, lng)
                : new EtaResult(null, null);
        HubTripLocationResponse campaignPayload = HubTripLocationResponse.builder()
                .tripId(t.getTripId())
                .tripStatus(t.getStatus().name())
                .activeStopIndex(activeStopIdx)
                .trackingActive(true)
                .latitude(lat)
                .longitude(lng)
                .isFake(isFake)
                .gpsOff(gpsOff)
                .updatedAt(now)
                .distanceKm(campaignEta.distanceKm)
                .estimatedMinutes(campaignEta.estimatedMinutes)
                .build();
        try {
            messagingTemplate.convertAndSend(tripTopic(t.getTripId()), campaignPayload);
        } catch (Exception e) {
            log.warn("[HubTripTracking] Failed broadcast to trip {}: {}", t.getTripId(), e.getMessage());
        }
        for (int i = 0; i < stops.size(); i++) {
            HubTripStop s = stops.get(i);
            if (s.getHubId() == null) continue;
            if (s.getArrivedAt() != null && isStopConfirmed(s)) {
                continue; // Hub đã nhận xong hàng thì không phát vị trí nữa
            }
            int hubActiveIdx = activeStopIdx > i ? i : activeStopIdx;
            EtaResult hubEta = (!gpsOff && lat != null && lng != null)
                    ? computeEta(t, stops, t.getStatus() == HubTripStatus.IN_TRANSIT ? i : -1, lat, lng)
                    : new EtaResult(null, null);
            HubTripLocationResponse hubPayload = HubTripLocationResponse.builder()
                    .tripId(t.getTripId())
                    .tripStatus(t.getStatus().name())
                    .activeStopIndex(hubActiveIdx)
                    .trackingActive(true)
                    .latitude(lat)
                    .longitude(lng)
                    .isFake(isFake)
                    .gpsOff(gpsOff)
                    .updatedAt(now)
                    .distanceKm(hubEta.distanceKm)
                    .estimatedMinutes(hubEta.estimatedMinutes)
                    .build();
            try {
                messagingTemplate.convertAndSend(hubTopic(t.getTripId(), s.getHubId()), hubPayload);
            } catch (Exception e) {
                log.warn("[HubTripTracking] Failed broadcast to trip {} hub {}: {}",
                        t.getTripId(), s.getHubId(), e.getMessage());
            }
        }
    }

    private HubTripTrackingResponse buildTrackingResponse(
            HubTrip t,
            List<HubTripStop> stops,
            String viewerScope,
            Integer viewerHubId,
            String wsTopic,
            int ownIdx) {

        Campaign c = t.getCampaign();
        User d = t.getDriver();
        int activeStopIdx = resolveActiveStopIndex(t, stops);

        boolean ownStopConfirmed = ownIdx >= 0 && ownIdx < stops.size()
                && stops.get(ownIdx).getArrivedAt() != null && isStopConfirmed(stops.get(ownIdx));
        boolean trackingActive = isTripLiveTrackable(t) && !ownStopConfirmed;

        List<HubTripTrackingResponse.StopView> stopViews = new ArrayList<>();
        int limitIdx = ownIdx >= 0 ? ownIdx : stops.size() - 1;
        int maskedSeq = 0;
        for (int i = 0; i <= limitIdx && i < stops.size(); i++) {
            HubTripStop s = stops.get(i);
            boolean confirmed = s.getArrivedAt() != null && isStopConfirmed(s);
            boolean isHubViewer = "HUB_ADMIN".equals(viewerScope);
            boolean isOwn = !isHubViewer || (s.getHubId() != null && Objects.equals(s.getHubId(), viewerHubId));
            if (isHubViewer && !isOwn) {
                maskedSeq++;
                stopViews.add(HubTripTrackingResponse.StopView.builder()
                        .stopIndex(i)
                        .hubId(null)
                        .hubName("Điểm dừng trung gian #" + maskedSeq)
                        .hubAddress(null)
                        .hubLatitude(s.getHubLatitude())
                        .hubLongitude(s.getHubLongitude())
                        .kg(null)
                        .orderCount(null)
                        .arrivedAt(s.getArrivedAt())
                        .confirmed(confirmed)
                        .photoUrl(null)
                        .ownHub(false)
                        .masked(true)
                        .build());
            } else {
                stopViews.add(HubTripTrackingResponse.StopView.builder()
                        .stopIndex(i)
                        .hubId(s.getHubId())
                        .hubName(s.getHubName())
                        .hubAddress(s.getHubAddress())
                        .hubLatitude(s.getHubLatitude())
                        .hubLongitude(s.getHubLongitude())
                        .kg(s.getKg())
                        .orderCount(s.getOrderCount())
                        .arrivedAt(s.getArrivedAt())
                        .confirmed(confirmed)
                        .photoUrl(s.getPhotoUrl())
                        .ownHub(Objects.equals(s.getHubId(), viewerHubId))
                        .masked(false)
                        .build());
            }
        }

        ShipperLocation loc = null;
        if (trackingActive) {
            LocalDateTime freshCutoff = LocalDateTime.now().minusMinutes(10);
            loc = shipperLocationRepository.findTopByHubTrip_TripIdOrderByUpdatedAtDesc(t.getTripId()).orElse(null);
            if (loc == null && d != null) {
                loc = shipperLocationRepository.findFirstByShipperOrderByUpdatedAtDesc(d)
                        .filter(l -> l.getOrder() == null && (l.getHubTrip() == null || l.getHubTrip().getTripId() == t.getTripId()))
                        .filter(l -> l.getUpdatedAt() != null && !l.getUpdatedAt().isBefore(freshCutoff))
                        .orElse(null);
            }
        }
        boolean gpsOff = loc != null && Boolean.TRUE.equals(loc.getGpsOff());
        Double lat = (!gpsOff && loc != null) ? loc.getLatitude() : null;
        Double lng = (!gpsOff && loc != null) ? loc.getLongitude() : null;
        int respActiveStopIdx = !trackingActive ? -1 : (ownIdx >= 0 && activeStopIdx > ownIdx ? ownIdx : activeStopIdx);
        int etaTargetIdx = ownIdx >= 0 ? (t.getStatus() == HubTripStatus.IN_TRANSIT ? ownIdx : -1) : activeStopIdx;
        EtaResult eta = (trackingActive && lat != null && lng != null)
                ? computeEta(t, stops, etaTargetIdx, lat, lng)
                : new EtaResult(null, null);

        int boxTotal = countTotalCrates(stops);
        int boxLoaded = countLoadedCrates(t, stops);

        return HubTripTrackingResponse.builder()
                .tripId(t.getTripId())
                .campaignId(c.getCampaignId())
                .campaignTitle(c.getTitle())
                .tripNo(t.getTripNo())
                .status(t.getStatus().name())
                .pickupDate(t.getPickupDate())
                .acceptedAt(t.getAcceptedAt())
                .arrivedAtSiteAt(t.getArrivedAtSiteAt())
                .startedAt(t.getStartedAt())
                .deliveredAt(t.getDeliveredAt())
                .loadPhotoUrl(t.getLoadPhotoUrl())
                .driverName(d != null ? d.getFullName() : null)
                .driverPhone(d != null ? d.getPhoneNumber() : null)
                .vehicleNumber(d != null ? d.getVehicleNumber() : null)
                .totalKg(t.getTotalKg() != null ? t.getTotalKg().doubleValue() : 0.0)
                .boxTotal(boxTotal)
                .boxLoaded(boxLoaded)
                .collectionSiteName(c.getCollectionSiteName())
                .collectionSiteAddress(c.getCollectionSiteAddress())
                .collectionSiteLatitude(c.getCollectionSiteLatitude())
                .collectionSiteLongitude(c.getCollectionSiteLongitude())
                .viewerScope(viewerScope)
                .viewerHubId(viewerHubId)
                .wsTopic(wsTopic)
                .trackingActive(trackingActive)
                .activeStopIndex(respActiveStopIdx)
                .latitude(lat)
                .longitude(lng)
                .gpsOff(gpsOff)
                .locationUpdatedAt(loc != null ? loc.getUpdatedAt() : null)
                .distanceKm(eta.distanceKm)
                .estimatedMinutes(eta.estimatedMinutes)
                .stops(stopViews)
                .build();
    }

    private static boolean isValidCoordinate(Double lat, Double lng) {
        return lat != null && lng != null
                && Double.isFinite(lat) && Double.isFinite(lng)
                && lat >= -90.0 && lat <= 90.0
                && lng >= -180.0 && lng <= 180.0
                && !(Math.abs(lat) < 1e-6 && Math.abs(lng) < 1e-6);
    }

    private static String resolvePhase(HubTripStatus status, List<HubTripStop> stops, int activeStopIdx) {
        if (status == HubTripStatus.IN_TRANSIT) {
            boolean atHub = activeStopIdx >= 0 && activeStopIdx < stops.size()
                    && stops.get(activeStopIdx).getArrivedAt() != null;
            return (atHub ? "AT_HUB_" : "TO_HUB_") + Math.max(1, activeStopIdx + 1);
        }
        return status == HubTripStatus.ARRIVED_AT_SITE ? "AT_SITE" : "TO_SITE";
    }

    private int countTotalCrates(List<HubTripStop> stops) {
        List<Integer> ids = stops.stream()
                .filter(s -> s.getOrderIds() != null)
                .flatMap(s -> s.getOrderIds().stream())
                .distinct()
                .toList();
        if (ids.isEmpty()) return 0;
        return preOrderRepository.findAllById(ids).stream()
                .filter(p -> p.getStatus() != PreOrderStatus.CANCELLED)
                .mapToInt(PreOrder::getCrateQuantity)
                .sum();
    }

    private int countLoadedCrates(HubTrip t, List<HubTripStop> stops) {
        if (t.getLoadedBoxes() == null || t.getLoadedBoxes().isBlank()) return 0;
        List<Integer> ids = stops.stream()
                .filter(s -> s.getOrderIds() != null)
                .flatMap(s -> s.getOrderIds().stream())
                .distinct()
                .toList();
        if (ids.isEmpty()) return 0;
        Map<Integer, Integer> cratesByOrder = preOrderRepository.findAllById(ids).stream()
                .filter(p -> p.getStatus() != PreOrderStatus.CANCELLED)
                .collect(Collectors.toMap(PreOrder::getPreOrderId, PreOrder::getCrateQuantity, (a, b) -> a));
        Set<String> validKeys = new HashSet<>();
        for (String raw : t.getLoadedBoxes().split(",")) {
            String token = raw.trim();
            int dash = token.indexOf('-');
            if (dash <= 0 || dash >= token.length() - 1) continue;
            try {
                int oid = Integer.parseInt(token.substring(0, dash));
                int crateNo = Integer.parseInt(token.substring(dash + 1));
                Integer max = cratesByOrder.get(oid);
                if (max != null && crateNo >= 1 && crateNo <= max) {
                    validKeys.add(oid + "-" + crateNo);
                }
            } catch (NumberFormatException ignored) {
                // bỏ qua key không hợp lệ
            }
        }
        return validKeys.size();
    }

    private boolean isTripLiveTrackable(HubTrip t) {
        if (t == null || t.getStatus() == null) return false;
        if (t.getStatus() == HubTripStatus.ARRIVED_AT_SITE || t.getStatus() == HubTripStatus.IN_TRANSIT) {
            return true;
        }
        if (t.getStatus() == HubTripStatus.ACCEPTED) {
            return t.isConfirmed() && (t.getPickupDate() == null
                    || !LocalDate.now(com.sang.be_capnong.BE_CapNong.VN_ZONE).isBefore(t.getPickupDate()));
        }
        return false;
    }

    private int resolveActiveStopIndex(HubTrip t, List<HubTripStop> stops) {
        if (t.getStatus() != HubTripStatus.IN_TRANSIT) {
            return -1;
        }
        for (int i = 0; i < stops.size(); i++) {
            HubTripStop stop = stops.get(i);
            if (stop.getArrivedAt() == null) {
                return i;
            }
        }
        return -1;
    }

    private int findHubStopIndex(List<HubTripStop> stops, Integer hubId) {
        if (hubId == null) return -1;
        for (int i = 0; i < stops.size(); i++) {
            if (Objects.equals(stops.get(i).getHubId(), hubId)) {
                return i;
            }
        }
        return -1;
    }

    private boolean isStopConfirmed(HubTripStop stop) {
        if (stop == null) return true;
        if (Boolean.TRUE.equals(stop.getConfirmed())) return true;
        if (stop.getOrderIds() == null || stop.getOrderIds().isEmpty()) return true;
        return preOrderRepository.findAllById(stop.getOrderIds()).stream()
                .allMatch(p -> p.getHubReceivedAt() != null || p.getStatus() == PreOrderStatus.CANCELLED);
    }

    private List<HubTripStop> readStops(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<HubTripStop>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private EtaResult computeEta(HubTrip t, List<HubTripStop> stops, int activeStopIdx, double curLat, double curLng) {
        if (t.getStatus() == HubTripStatus.IN_TRANSIT && activeStopIdx >= 0 && activeStopIdx < stops.size()) {
            double totalKm = 0.0;
            double fromLat = curLat;
            double fromLng = curLng;
            boolean reachedAny = false;
            for (int i = 0; i <= activeStopIdx; i++) {
                HubTripStop s = stops.get(i);
                if (i < activeStopIdx && s.getArrivedAt() != null) {
                    continue;
                }
                if (s.getHubLatitude() == null || s.getHubLongitude() == null) {
                    continue;
                }
                totalKm += GeoUtils.roadKm(fromLat, fromLng, s.getHubLatitude(), s.getHubLongitude());
                fromLat = s.getHubLatitude();
                fromLng = s.getHubLongitude();
                reachedAny = true;
            }
            if (!reachedAny) return new EtaResult(null, null);
            double roundedKm = Math.round(totalKm * 100.0) / 100.0;
            return new EtaResult(roundedKm, GeoUtils.etaMinutes(roundedKm));
        }
        Double targetLat = null;
        Double targetLng = null;
        if (t.getStatus() == HubTripStatus.ACCEPTED || t.getStatus() == HubTripStatus.ARRIVED_AT_SITE) {
            targetLat = t.getCampaign().getCollectionSiteLatitude();
            targetLng = t.getCampaign().getCollectionSiteLongitude();
        }
        if (targetLat == null || targetLng == null) {
            return new EtaResult(null, null);
        }
        double km = GeoUtils.roadKm(curLat, curLng, targetLat, targetLng);
        int min = GeoUtils.etaMinutes(km);
        return new EtaResult(km, min);
    }

    private record EtaResult(Double distanceKm, Integer estimatedMinutes) {}
}
