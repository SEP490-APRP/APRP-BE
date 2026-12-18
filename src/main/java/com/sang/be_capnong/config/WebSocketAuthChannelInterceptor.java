package com.sang.be_capnong.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sang.be_capnong.dto.request.hub.HubTripStop;
import com.sang.be_capnong.entity.HubTrip;
import com.sang.be_capnong.entity.Order;
import com.sang.be_capnong.entity.PreOrder;
import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.UserStatus;
import com.sang.be_capnong.repository.HubTripRepository;
import com.sang.be_capnong.repository.OrderRepository;
import com.sang.be_capnong.repository.PreOrderRepository;
import com.sang.be_capnong.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
@Slf4j
public class WebSocketAuthChannelInterceptor implements ChannelInterceptor {

    static final String ATTR_IS_HUB_ADMIN = "isHubAdmin";
    static final String ATTR_USER_ID = "wsUserId";
    static final String ATTR_ROLE_NAME = "wsRoleName";

    private static final Pattern TOPIC_HUB_TRIP = Pattern.compile("^/topic/hub-trip/(\\d+)/location$");
    private static final Pattern TOPIC_HUB_TRIP_STOP = Pattern.compile("^/topic/hub-trip/(\\d+)/hub/(\\d+)/location$");
    private static final Pattern TOPIC_ORDER_LOC = Pattern.compile("^/topic/order/(\\d+)/location$");
    private static final Pattern TOPIC_PRE_ORDER_LOC = Pattern.compile("^/topic/pre-order/(\\d+)/location$");
    private static final Pattern QUEUE_NOTIF = Pattern.compile("^/queue/notifications\\.(\\d+)$");
    private static final Pattern USER_SCOPED_QUEUE = Pattern.compile("^/user/(\\d+)/queue/(notifications|messages|typing|read|shipper-offers)$");
    private static final java.util.Set<String> SELF_USER_QUEUES = java.util.Set.of(
            "/user/queue/notifications",
            "/user/queue/messages",
            "/user/queue/typing",
            "/user/queue/read"
    );

    private final CustomJwtDecoder customJwtDecoder;
    private final UserRepository userRepository;
    private final HubTripRepository hubTripRepository;
    private final OrderRepository orderRepository;
    private final PreOrderRepository preOrderRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);

        if (accessor == null) return message;

        StompCommand command = accessor.getCommand();

        if (StompCommand.CONNECT.equals(command)) {
            String authHeader = accessor.getFirstNativeHeader("Authorization");
            if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                log.warn("[WS Auth] Connection rejected: Missing or invalid Authorization header");
                throw new MessageDeliveryException("Unauthorized: Missing or invalid Authorization header");
            }

            String token = authHeader.substring(7);
            try {
                Jwt jwt = customJwtDecoder.decode(token);
                String subject = jwt.getSubject();

                int userId = Integer.parseInt(subject);
                User user = userRepository.findById(userId)
                        .orElseThrow(() -> new MessageDeliveryException("Unauthorized: User not found"));

                if (user.getStatus() != UserStatus.ACTIVE) {
                    log.warn("[WS Auth] Connection rejected: User {} status is {}", userId, user.getStatus());
                    throw new MessageDeliveryException("Forbidden: Account is not active");
                }

                String roleName = user.getRole() != null ? user.getRole().getName() : "USER";
                String role = "ROLE_" + roleName;
                boolean isSubAdmin = "ADMIN".equalsIgnoreCase(roleName)
                        && (user.getManagedHub() != null || user.getManagedCampaign() != null);

                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(
                                subject,
                                null,
                                List.of(new SimpleGrantedAuthority(role))
                        );

                SecurityContextHolder.getContext().setAuthentication(authentication);
                accessor.setUser(authentication);
                Map<String, Object> attrs = accessor.getSessionAttributes();
                if (attrs != null) {
                    attrs.put(ATTR_IS_HUB_ADMIN, isSubAdmin);
                    attrs.put(ATTR_USER_ID, subject);
                    attrs.put(ATTR_ROLE_NAME, roleName);
                }
                log.info("WebSocket CONNECT authenticated | userId={} | role={} | subAdmin={}", userId, role, isSubAdmin);
            } catch (MessageDeliveryException e) {
                throw e;
            } catch (Exception e) {
                log.warn("[WS Auth] Connection rejected: Token verification failed: {}", e.getMessage());
                throw new MessageDeliveryException("Unauthorized: Token verification failed");
            }
        } else if (StompCommand.SEND.equals(command)) {
            enforceSendScope(accessor);
        } else if (StompCommand.SUBSCRIBE.equals(command)) {
            enforceSubscribeScope(accessor);
        }

        return message;
    }

    private void enforceSendScope(StompHeaderAccessor accessor) {
        Map<String, Object> attrs = accessor.getSessionAttributes();
        Object rawUserId = attrs != null ? attrs.get(ATTR_USER_ID) : null;
        if (rawUserId == null && accessor.getUser() != null) {
            rawUserId = accessor.getUser().getName();
        }
        if (rawUserId == null) {
            log.warn("[WS Auth] SEND rejected: missing WebSocket session user");
            throw new MessageDeliveryException("Unauthorized: Missing WebSocket session");
        }
        boolean isSubAdmin = attrs != null && Boolean.TRUE.equals(attrs.get(ATTR_IS_HUB_ADMIN));
        try {
            int userId = Integer.parseInt(String.valueOf(rawUserId));
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new MessageDeliveryException("Unauthorized: User not found"));
            if (user.getStatus() != UserStatus.ACTIVE) {
                throw new MessageDeliveryException("Forbidden: Account is not active");
            }
            String roleName = user.getRole() != null ? user.getRole().getName() : "USER";
            isSubAdmin = "ADMIN".equalsIgnoreCase(roleName)
                    && (user.getManagedHub() != null || user.getManagedCampaign() != null);
        } catch (NumberFormatException e) {
            throw new MessageDeliveryException("Unauthorized: Invalid WebSocket user");
        }
        if (isSubAdmin) {
            log.warn("[WS Auth] Sub-admin blocked from SEND to {}", accessor.getDestination());
            throw new MessageDeliveryException("Forbidden: Sub-admin cannot send STOMP messages");
        }
    }

    private void enforceSubscribeScope(StompHeaderAccessor accessor) {
        String destination = accessor.getDestination();
        if (destination == null || destination.isBlank()) {
            throw new MessageDeliveryException("Forbidden: Missing destination");
        }
        if (destination.contains("*") || destination.contains("?") || destination.contains("{") || destination.contains("}")) {
            log.warn("[WS Auth] Wildcard SUBSCRIBE rejected: {}", destination);
            throw new MessageDeliveryException("Forbidden: Wildcard subscriptions are not allowed");
        }
        Map<String, Object> attrs = accessor.getSessionAttributes();
        Object rawUserId = attrs != null ? attrs.get(ATTR_USER_ID) : null;
        if (rawUserId == null && accessor.getUser() != null) {
            rawUserId = accessor.getUser().getName();
        }
        if (rawUserId == null) {
            log.warn("[WS Auth] SUBSCRIBE rejected: missing WebSocket session user for {}", destination);
            throw new MessageDeliveryException("Unauthorized: Missing WebSocket session");
        }
        int userId;
        try {
            userId = Integer.parseInt(String.valueOf(rawUserId));
        } catch (NumberFormatException e) {
            throw new MessageDeliveryException("Unauthorized: Invalid WebSocket user");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new MessageDeliveryException("Unauthorized: User not found"));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new MessageDeliveryException("Forbidden: Account is not active");
        }

        String roleName = user.getRole() != null ? user.getRole().getName() : "USER";
        boolean isAdmin = "ADMIN".equalsIgnoreCase(roleName);
        boolean isHubAdmin = isAdmin && user.getManagedHub() != null;
        boolean isCampaignAdmin = isAdmin && user.getManagedHub() == null && user.getManagedCampaign() != null;
        boolean isSystemAdmin = isAdmin && !isHubAdmin && !isCampaignAdmin;
        boolean isSubAdmin = isHubAdmin || isCampaignAdmin;

        // 1. Sub-admin chỉ được subscribe thông báo cá nhân + đúng topic tracking được phân công
        if (isSubAdmin) {
            if ("/user/queue/notifications".equals(destination)) {
                return;
            }
            Matcher queueNotif = QUEUE_NOTIF.matcher(destination);
            if (queueNotif.matches() && Integer.parseInt(queueNotif.group(1)) == userId) {
                return;
            }
            Matcher userQueue = USER_SCOPED_QUEUE.matcher(destination);
            if (userQueue.matches() && Integer.parseInt(userQueue.group(1)) == userId && "notifications".equals(userQueue.group(2))) {
                return;
            }
            if (isCampaignAdmin) {
                Matcher tripMatcher = TOPIC_HUB_TRIP.matcher(destination);
                if (tripMatcher.matches()) {
                    int tripId = Integer.parseInt(tripMatcher.group(1));
                    Integer managedCampId = user.getManagedCampaign().getCampaignId();
                    HubTrip trip = hubTripRepository.findById(tripId).orElse(null);
                    if (trip != null && trip.getCampaign() != null && trip.getCampaign().getCampaignId() == managedCampId) {
                        return;
                    }
                }
            }
            if (isHubAdmin) {
                Matcher hubTripMatcher = TOPIC_HUB_TRIP_STOP.matcher(destination);
                if (hubTripMatcher.matches()) {
                    int tripId = Integer.parseInt(hubTripMatcher.group(1));
                    int hubId = Integer.parseInt(hubTripMatcher.group(2));
                    Integer managedHubId = user.getManagedHub().getHubId();
                    if (Objects.equals(managedHubId, hubId) && tripHasHub(tripId, hubId)) {
                        return;
                    }
                }
            }
            log.warn("[WS Auth] Sub-admin #{} blocked from SUBSCRIBE to {}", userId, destination);
            throw new MessageDeliveryException("Forbidden: Sub-admin subscription not allowed");
        }

        // 2. Kênh riêng từng user: thông báo cá nhân, chat, read/typing, và offer cho shipper
        if (SELF_USER_QUEUES.contains(destination)) {
            return;
        }
        if ("/user/queue/shipper-offers".equals(destination)) {
            if (!"SHIPPER".equalsIgnoreCase(roleName)) {
                throw new MessageDeliveryException("Forbidden: Shipper offers require SHIPPER role");
            }
            return;
        }
        if (destination.startsWith("/queue/notifications") || destination.startsWith("/user/")) {
            Matcher queueNotif = QUEUE_NOTIF.matcher(destination);
            if (queueNotif.matches() && Integer.parseInt(queueNotif.group(1)) == userId) {
                return;
            }
            Matcher userQueue = USER_SCOPED_QUEUE.matcher(destination);
            if (userQueue.matches() && Integer.parseInt(userQueue.group(1)) == userId) {
                if ("shipper-offers".equals(userQueue.group(2)) && !"SHIPPER".equalsIgnoreCase(roleName)) {
                    throw new MessageDeliveryException("Forbidden: Shipper offers require SHIPPER role");
                }
                return;
            }
            throw new MessageDeliveryException("Forbidden: Cannot subscribe to another user's notifications");
        }

        // 3. HubTrip tracking topics: fail-closed, Admin tổng KHÔNG được xem; Shipper chỉ xem chuyến của mình
        if (destination.startsWith("/topic/hub-trip")) {
            Matcher tripMatcher = TOPIC_HUB_TRIP.matcher(destination);
            if (tripMatcher.matches()) {
                int tripId = Integer.parseInt(tripMatcher.group(1));
                HubTrip trip = hubTripRepository.findById(tripId).orElse(null);
                boolean isAssignedDriver = !isSystemAdmin && trip != null && trip.getDriver() != null && trip.getDriver().getId() == userId;
                if (!isAssignedDriver) {
                    throw new MessageDeliveryException("Forbidden: Hub trip tracking subscription not allowed");
                }
                return;
            }
            throw new MessageDeliveryException("Forbidden: Hub trip tracking subscription not allowed");
        }

        // 4. Normal order & pre-order tracking: fail-closed, chỉ System Admin, Buyer, Shop, hoặc Shipper của đơn
        if (destination.startsWith("/topic/pre-order")) {
            Matcher preOrderMatcher = TOPIC_PRE_ORDER_LOC.matcher(destination);
            if (!preOrderMatcher.matches()) {
                throw new MessageDeliveryException("Forbidden: Invalid pre-order tracking topic");
            }
            if (isSystemAdmin) {
                return;
            }
            int preOrderId = Integer.parseInt(preOrderMatcher.group(1));
            if (!canViewPreOrderLocation(preOrderId, userId)) {
                throw new MessageDeliveryException("Forbidden: Pre-order tracking subscription not allowed");
            }
            return;
        }
        if (destination.startsWith("/topic/order")) {
            Matcher orderMatcher = TOPIC_ORDER_LOC.matcher(destination);
            if (!orderMatcher.matches()) {
                throw new MessageDeliveryException("Forbidden: Invalid order tracking topic");
            }
            if (isSystemAdmin) {
                return;
            }
            int orderId = Integer.parseInt(orderMatcher.group(1));
            if (!canViewOrderLocation(orderId, userId)) {
                throw new MessageDeliveryException("Forbidden: Order tracking subscription not allowed");
            }
            return;
        }
        throw new MessageDeliveryException("Forbidden: Subscription destination not allowed");
    }

    private boolean tripHasHub(int tripId, int hubId) {
        HubTrip trip = hubTripRepository.findById(tripId).orElse(null);
        if (trip == null || trip.getStopsJson() == null || trip.getStopsJson().isBlank()) {
            return false;
        }
        try {
            List<HubTripStop> stops = objectMapper.readValue(trip.getStopsJson(), new TypeReference<List<HubTripStop>>() {});
            return stops.stream().anyMatch(s -> s.getHubId() != null && s.getHubId() == hubId);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean canViewPreOrderLocation(int preOrderId, int userId) {
        PreOrder preOrder = preOrderRepository.findById(preOrderId).orElse(null);
        if (preOrder == null) return false;
        return (preOrder.getBuyer() != null && preOrder.getBuyer().getId() == userId)
                || (preOrder.getShipper() != null && preOrder.getShipper().getId() == userId);
    }

    private boolean canViewOrderLocation(int orderId, int userId) {
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order != null) {
            return (order.getBuyer() != null && order.getBuyer().getId() == userId)
                    || (order.getShop() != null && order.getShop().getId() == userId)
                    || (order.getShipper() != null && order.getShipper().getId() == userId);
        }
        PreOrder preOrder = preOrderRepository.findById(orderId).orElse(null);
        if (preOrder != null) {
            return (preOrder.getBuyer() != null && preOrder.getBuyer().getId() == userId)
                    || (preOrder.getShipper() != null && preOrder.getShipper().getId() == userId);
        }
        return false;
    }
}
