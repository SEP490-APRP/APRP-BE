package com.sang.be_capnong.config;

import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.service.AdminScopeService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.regex.Pattern;

/**
 * Chặn theo cơ chế Allow-list đối với tài khoản Admin khu vực / Admin Hub (role = ADMIN, managedHub != null).
 * Đồng thời xác minh tài khoản ADMIN vẫn đang ACTIVE (chặn tức thì nếu vừa bị khoá).
 */
@Component
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AdminHubScopeInterceptor implements HandlerInterceptor {

    static final Pattern HUB_ORDERS_GET = Pattern.compile("^/admin/hubs/\\d+/orders$");
    static final Pattern HUB_ORDERS_RECEIVE = Pattern.compile("^/admin/hubs/\\d+/orders/receive$");
    static final Pattern HUB_ORDER_ISSUE = Pattern.compile("^/admin/hubs/\\d+/orders/\\d+/(issue|confirm-issue|clear-issue)$");

    static final Pattern NOTIF_PREFIX = Pattern.compile("^(/api/v1|/api)?/notifications");
    static final Pattern NOTIF_PERSONAL_GET = Pattern.compile("^/(my|my/paged|unread-count)$");
    static final Pattern NOTIF_PERSONAL_PUT = Pattern.compile("^/(read-all|\\d+/read)$");
    static final Pattern NOTIF_PERSONAL_DELETE = Pattern.compile("^/\\d+$");

    AdminScopeService adminScopeService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String path = normalizePath(request);
        String method = request.getMethod();

        // Cho phép logout kể cả khi tài khoản vừa bị khoá để client dọn phiên sạch sẽ
        if ("POST".equalsIgnoreCase(method) && "/auth/logout".equals(path)) {
            return true;
        }

        // Xác minh tài khoản ADMIN vẫn ACTIVE (ném USER_LOCKED nếu vừa bị khoá)
        if (!adminScopeService.isHubAdmin()) {
            return true;
        }

        if (isAllowedForHubAdmin(method, path)) {
            return true;
        }
        throw new AppException(ErrorCode.HUB_ACCESS_DENIED);
    }

    static boolean isAllowedForHubAdmin(String method, String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        if ("/error".equals(path)) {
            return true;
        }
        // Auth: chỉ các thao tác phiên cơ bản
        if ("POST".equalsIgnoreCase(method)
                && ("/auth/logout".equals(path) || "/auth/introspect".equals(path) || "/auth/refresh".equals(path))) {
            return true;
        }
        // Hồ sơ cá nhân
        if ("/users/me".equals(path) && ("GET".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method))) {
            return true;
        }
        if ("/users/me/images".equals(path) && "PATCH".equalsIgnoreCase(method)) {
            return true;
        }
        if ("/users/change-password".equals(path) && "POST".equalsIgnoreCase(method)) {
            return true;
        }
        // Thông báo: CHỈ cho phép hộp thư cá nhân, chặn /all, /all/paged, /paged, /admin/**
        if (isAllowedPersonalNotification(method, path)) {
            return true;
        }
        // Tra cứu tem QR công khai
        if (path.startsWith("/trace/") && "GET".equalsIgnoreCase(method)) {
            return true;
        }
        // Điểm trung chuyển (Hub): chỉ được xem hub của mình và thao tác nhận hàng / báo sự cố
        if ("GET".equalsIgnoreCase(method) && ("/admin/hubs".equals(path) || HUB_ORDERS_GET.matcher(path).matches())) {
            return true;
        }
        if ("PUT".equalsIgnoreCase(method)
                && (HUB_ORDERS_RECEIVE.matcher(path).matches() || HUB_ORDER_ISSUE.matcher(path).matches())) {
            return true;
        }
        return false;
    }

    private static boolean isAllowedPersonalNotification(String method, String path) {
        var matcher = NOTIF_PREFIX.matcher(path);
        if (!matcher.lookingAt()) {
            return false;
        }
        String suffix = path.substring(matcher.end());
        if ("GET".equalsIgnoreCase(method)) {
            return NOTIF_PERSONAL_GET.matcher(suffix).matches();
        }
        if ("PUT".equalsIgnoreCase(method)) {
            return NOTIF_PERSONAL_PUT.matcher(suffix).matches();
        }
        if ("DELETE".equalsIgnoreCase(method)) {
            return NOTIF_PERSONAL_DELETE.matcher(suffix).matches();
        }
        return false;
    }

    static String normalizePath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        String path = (servletPath != null && !servletPath.isBlank()) ? servletPath : request.getRequestURI();
        if (path == null) {
            return "";
        }
        String ctx = request.getContextPath();
        if (ctx != null && !ctx.isEmpty() && path.startsWith(ctx)) {
            path = path.substring(ctx.length());
        }
        // Loại bỏ matrix params (;...) và gom nhiều dấu '/' liên tiếp để tránh path confusion
        int semi = path.indexOf(';');
        if (semi >= 0) {
            path = path.substring(0, semi);
        }
        path = path.replaceAll("/{2,}", "/");
        if (path.length() > 1 && path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path;
    }
}
