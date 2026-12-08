package com.sang.be_capnong.controller;

import com.sang.be_capnong.dto.request.ShipperLocationRequest;
import com.sang.be_capnong.dto.request.hub.HubTripLocationRequest;
import com.sang.be_capnong.dto.response.ShipperLocationResponse;
import com.sang.be_capnong.service.ShipperService;
import com.sang.be_capnong.service.campaign.HubTripTrackingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.util.Map;

@Controller
@RequiredArgsConstructor
@Slf4j
public class ShipperWebSocketController {

    private final ShipperService shipperService;
    private final HubTripTrackingService hubTripTrackingService;
    private final SimpMessagingTemplate messagingTemplate;

    @MessageMapping("/shipper/location")
    public void updateLocation(ShipperLocationRequest request, Principal principal) {
        if (request.getOrderId() == null) {
            log.warn("[WS] Missing orderId, skipping");
            return;
        }
        // Chỉ shipper được gán và đơn đang SHIPPING / PICKED_UP mới được phát vị trí (chống giả mạo GPS)
        if (!shipperService.canPublishLocation(request.getOrderId(), principal)) {
            log.warn("[WS] Rejected location for order {} from {}", request.getOrderId(),
                    principal != null ? principal.getName() : "anonymous");
            return;
        }

        // Shipper tắt GPS -> broadcast gpsOff
        if (Boolean.TRUE.equals(request.getGpsOff())) {
            log.info("[WS] Shipper GPS OFF for order: {}", request.getOrderId());
            messagingTemplate.convertAndSend(
                    "/topic/order/" + request.getOrderId() + "/location",
                    Map.of("orderId", request.getOrderId(), "gpsOff", true)
            );
            return;
        }

        if (request.getLatitude() == null || request.getLongitude() == null) {
            log.warn("[WS] Missing lat/lng for order {}, skipping", request.getOrderId());
            return;
        }

        ShipperLocationResponse response = shipperService.updateLocation(request, principal);
        if (response != null) {
            // Broadcast tới tất cả subscribers của đơn hàng (Shipper, Shop, Buyer)
            messagingTemplate.convertAndSend(
                    "/topic/order/" + request.getOrderId() + "/location",
                    response
            );
        }
    }

    @MessageMapping("/shipper/pre-order/location")
    public void updatePreOrderLocation(ShipperLocationRequest request, Principal principal) {
        Integer preOrderId = request != null && request.getPreOrderId() != null ? request.getPreOrderId() : (request != null ? request.getOrderId() : null);
        if (preOrderId == null) {
            return;
        }
        if (!shipperService.canPublishPreOrderLocation(preOrderId, principal)) {
            log.warn("[WS] Rejected pre-order location for {} from {}", preOrderId,
                    principal != null ? principal.getName() : "anonymous");
            return;
        }
        if (Boolean.TRUE.equals(request.getGpsOff())) {
            messagingTemplate.convertAndSend(
                    "/topic/pre-order/" + preOrderId + "/location",
                    Map.of("orderId", preOrderId, "preOrderId", preOrderId, "gpsOff", true)
            );
            return;
        }
        if (request.getLatitude() == null || request.getLongitude() == null) {
            return;
        }
        ShipperLocationResponse response = shipperService.updatePreOrderLocation(request, principal);
        if (response != null) {
            messagingTemplate.convertAndSend(
                    "/topic/pre-order/" + preOrderId + "/location",
                    response
            );
        }
    }

    @MessageMapping("/shipper/hub-trip/location")
    public void updateHubTripLocation(HubTripLocationRequest request, Principal principal) {
        if (request == null || request.getTripId() == null) {
            log.warn("[WS] Missing tripId for hub-trip location, skipping");
            return;
        }
        if (!hubTripTrackingService.canPublishLocation(request.getTripId(), principal)) {
            log.warn("[WS] Rejected hub-trip location for trip {} from {}", request.getTripId(),
                    principal != null ? principal.getName() : "anonymous");
            return;
        }
        hubTripTrackingService.updateAndBroadcastLocation(request, principal);
    }
}
