package com.sang.be_capnong.config;

import com.sang.be_capnong.entity.User;
import com.sang.be_capnong.enums.UserStatus;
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

@Component
@RequiredArgsConstructor
@Slf4j
public class WebSocketAuthChannelInterceptor implements ChannelInterceptor {

    static final String ATTR_IS_HUB_ADMIN = "isHubAdmin";
    static final String ATTR_USER_ID = "wsUserId";

    private final CustomJwtDecoder customJwtDecoder;
    private final UserRepository userRepository;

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
                }
                log.info("WebSocket CONNECT authenticated | userId={} | role={} | subAdmin={}", userId, role, isSubAdmin);
            } catch (MessageDeliveryException e) {
                throw e;
            } catch (Exception e) {
                log.warn("[WS Auth] Connection rejected: Token verification failed: {}", e.getMessage());
                throw new MessageDeliveryException("Unauthorized: Token verification failed");
            }
        } else if (StompCommand.SEND.equals(command) || StompCommand.SUBSCRIBE.equals(command)) {
            enforceHubAdminFrameScope(accessor, command);
        }

        return message;
    }

    private void enforceHubAdminFrameScope(StompHeaderAccessor accessor, StompCommand command) {
        Map<String, Object> attrs = accessor.getSessionAttributes();
        boolean isHubAdmin = attrs != null && Boolean.TRUE.equals(attrs.get(ATTR_IS_HUB_ADMIN));
        if (!isHubAdmin) {
            return;
        }
        String destination = accessor.getDestination();
        if (StompCommand.SEND.equals(command)) {
            log.warn("[WS Auth] Hub admin blocked from SEND to {}", destination);
            throw new MessageDeliveryException("Forbidden: Hub admin cannot send STOMP messages");
        }
        // SUBSCRIBE: chỉ cho phép kênh thông báo cá nhân của chính user
        String userId = attrs.get(ATTR_USER_ID) != null ? String.valueOf(attrs.get(ATTR_USER_ID)) : "";
        boolean allowed = "/user/queue/notifications".equals(destination)
                || (!userId.isEmpty() && ("/user/" + userId + "/queue/notifications").equals(destination));
        if (!allowed) {
            log.warn("[WS Auth] Hub admin blocked from SUBSCRIBE to {}", destination);
            throw new MessageDeliveryException("Forbidden: Hub admin subscription not allowed");
        }
    }
}
