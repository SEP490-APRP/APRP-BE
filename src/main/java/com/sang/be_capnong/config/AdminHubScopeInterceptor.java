package com.sang.be_capnong.config;

import com.sang.be_capnong.exception.AppException;
import com.sang.be_capnong.exception.ErrorCode;
import com.sang.be_capnong.service.AdminScopeService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.regex.Pattern;

/**
 * Chặn theo cơ chế Allow-list đối với tài khoản Admin con:
 * - Admin khu vực / Admin Hub (role = ADMIN, managedHub != null).
 * - Admin chiến dịch (role = ADMIN, managedCampaign != null) theo Phương án B.
 * Đồng thời xác minh tài khoản ADMIN vẫn đang ACTIVE (chặn tức thì nếu vừa bị khoá).
 */
@Component
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class AdminHubScopeInterceptor implements HandlerInterceptor {

    static final Pattern HUB_ORDERS_GET = Pattern.compile("^/admin/hubs/\\d+/orders$");
    static final Pattern HUB_INCOMING_TRIPS_GET = Pattern.compile("^/admin/hubs/\\d+/incoming-trips$");
    static final Pattern HUB_TRIP_TRACKING_GET = Pattern.compile("^/admin/hub-trips/\\d+/tracking$");
    static final Pattern HUB_ORDERS_RECEIVE = Pattern.compile("^/admin/hubs/\\d+/orders/receive$");
    static final Pattern HUB_ORDER_ISSUE = Pattern.compile("^/admin/hubs/\\d+/orders/\\d+/(issue|confirm-issue|clear-issue|confirm-return|reject-return)$");
    static final Pattern HUB_DAMAGE_CLAIM_REVIEW = Pattern.compile("^/admin/campaigns/damage-claims/\\d+/(approve|reject)$");

    // Campaign Admin allow-list patterns (Option B: full operational control on assigned campaign;
    // strictly blocks create, cancel, view/approve/reject damage claims, home banners, proposals, hubs write, finance)
    static final Pattern CAMP_GET = Pattern.compile(
            "^/admin/campaigns(/\\d+(/(registrations|pre-orders|shortfall-preview|dispatch-board|hub-trips|nearby-shops|shop-search))?|/hub-trip-fee-config|/hub-options)?$"
    );
    static final Pattern CAMP_PUT = Pattern.compile(
            "^/admin/campaigns(/\\d+(/(banner|hub-trips|pre-orders/\\d+/confirm-return))?|/pre-orders/\\d+/crates)$"
    );
    static final Pattern CAMP_POST = Pattern.compile(
            "^/admin/campaigns("
                    + "/\\d+/(call|publish|start-fulfilling|top-up-call|top-up-call/close|resolve-shortfall|dispatch|shipper-call|hub-orders/notify|invite-shops|registrations|supplement|package-labels|complete)"
                    + "|/registrations/\\d+/(approve|reject|intake)"
                    + "|/pre-orders/\\d+/(pack|picked-up|remind-pickup|pickup-no-show|retry)"
                    + "|/hub-trips/\\d+/shortage/(restocked|depart-partial)"
                    + ")$"
    );
    static final Pattern CAMP_ADMIN_ONLY_POST = Pattern.compile(
            "^/admin/campaigns(|/\\d+/cancel|/damage-claims/\\d+/(approve|reject))$"
    );
    static final Pattern CAMP_ADMIN_ONLY_GET_PUT = Pattern.compile(
            "^/admin/campaigns/(home-banners|damage-claims)$"
    );
    static final Pattern CATEGORY_GET = Pattern.compile("^/categories(/\\d+)?$");

    static final Pattern NOTIF_PREFIX = Pattern.compile("^(/api/v1|/api)?/notifications");
    static final Pattern NOTIF_PERSONAL_GET = Pattern.compile("^/(my|my/paged|unread-count)$");
    static final Pattern NOTIF_PERSONAL_PUT = Pattern.compile("^/(read-all|\\d+/read)$");
    static final Pattern NOTIF_PERSONAL_DELETE = Pattern.compile("^/\\d+$");
    static final Pattern CHATBOT_PREFIX = Pattern.compile("^(/api/v1|/api)?/chatbot/(message|history|config)$");

    ObjectProvider<AdminScopeService> adminScopeServiceProvider;
    AdminScopeService directAdminScopeService;

    @Autowired
    public AdminHubScopeInterceptor(ObjectProvider<AdminScopeService> adminScopeServiceProvider) {
        this.adminScopeServiceProvider = adminScopeServiceProvider;
        this.directAdminScopeService = null;
    }

    AdminHubScopeInterceptor(AdminScopeService adminScopeService) {
        this.adminScopeServiceProvider = null;
        this.directAdminScopeService = adminScopeService;
    }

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

        AdminScopeService adminScopeService = directAdminScopeService != null
                ? directAdminScopeService
                : (adminScopeServiceProvider != null ? adminScopeServiceProvider.getIfAvailable() : null);
        if (adminScopeService == null) {
            return true;
        }

        // Xác minh tài khoản ADMIN vẫn ACTIVE (ném USER_LOCKED nếu vừa bị khoá) và phân loại phạm vi
        AdminScopeService.AdminScopeType scope = adminScopeService.currentScope();
        if (scope == AdminScopeService.AdminScopeType.HUB_ADMIN) {
            if (isAllowedForHubAdmin(method, path)) {
                return true;
            }
            throw new AppException(ErrorCode.HUB_ACCESS_DENIED);
        }
        if (scope == AdminScopeService.AdminScopeType.CAMPAIGN_ADMIN) {
            if (isAllowedForCampaignAdmin(method, path)) {
                return true;
            }
            if (isAdminOnlyCampaignAction(method, path)) {
                throw new AppException(ErrorCode.CAMPAIGN_ACTION_ADMIN_ONLY);
            }
            throw new AppException(ErrorCode.CAMPAIGN_ACCESS_DENIED);
        }
        return true;
    }

    static boolean isAllowedForHubAdmin(String method, String path) {
        if (isAllowedCommonSubAdmin(method, path)) {
            return true;
        }
        // Điểm trung chuyển (Hub): chỉ được xem hub của mình và thao tác nhận hàng / báo sự cố / theo dõi xe tới hub / duyệt đơn hoàn hàng hư của hub mình
        if ("GET".equalsIgnoreCase(method) && ("/admin/hubs".equals(path)
                || "/admin/campaigns/damage-claims".equals(path)
                || HUB_ORDERS_GET.matcher(path).matches()
                || HUB_INCOMING_TRIPS_GET.matcher(path).matches()
                || HUB_TRIP_TRACKING_GET.matcher(path).matches())) {
            return true;
        }
        if ("PUT".equalsIgnoreCase(method)
                && (HUB_ORDERS_RECEIVE.matcher(path).matches() || HUB_ORDER_ISSUE.matcher(path).matches())) {
            return true;
        }
        if ("POST".equalsIgnoreCase(method) && HUB_DAMAGE_CLAIM_REVIEW.matcher(path).matches()) {
            return true;
        }
        return false;
    }

    static boolean isAllowedForCampaignAdmin(String method, String path) {
        if (isAllowedCommonSubAdmin(method, path)) {
            return true;
        }
        // Upload ảnh cho chiến dịch / cân hàng
        if ("POST".equalsIgnoreCase(method) && path.startsWith("/upload/")) {
            return true;
        }
        // Danh mục nông sản & gợi ý địa chỉ / tính phí vận chuyển phục vụ chỉnh sửa chiến dịch DRAFT & kế hoạch giao
        if ("GET".equalsIgnoreCase(method) && CATEGORY_GET.matcher(path).matches()) {
            return true;
        }
        if (("GET".equalsIgnoreCase(method) && path.startsWith("/shipping/"))
                || ("POST".equalsIgnoreCase(method) && "/shipping/preview".equals(path))) {
            return true;
        }
        // Các API vận hành chiến dịch (quyền sở hữu campaignId được kiểm tra sâu trong service)
        if ("GET".equalsIgnoreCase(method) && (CAMP_GET.matcher(path).matches() || HUB_TRIP_TRACKING_GET.matcher(path).matches())) {
            return true;
        }
        if ("PUT".equalsIgnoreCase(method) && CAMP_PUT.matcher(path).matches()) {
            return true;
        }
        if ("POST".equalsIgnoreCase(method) && CAMP_POST.matcher(path).matches()) {
            return true;
        }
        return false;
    }

    static boolean isAdminOnlyCampaignAction(String method, String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        if ("POST".equalsIgnoreCase(method) && CAMP_ADMIN_ONLY_POST.matcher(path).matches()) {
            return true;
        }
        if (("GET".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method))
                && CAMP_ADMIN_ONLY_GET_PUT.matcher(path).matches()) {
            return true;
        }
        return false;
    }

    private static boolean isAllowedCommonSubAdmin(String method, String path) {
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
        // Chatbot: cho phép Admin khu vực / Admin chiến dịch sử dụng trợ lý AI trong phạm vi được phân quyền
        if (isAllowedChatbotEndpoint(method, path)) {
            return true;
        }
        // Tra cứu tem QR & dữ liệu danh mục công khai (chỉ đọc GET) để tránh lỗi 403 khi mở trang xem trước chiến dịch
        if ("GET".equalsIgnoreCase(method) && isPublicCatalogGet(path)) {
            return true;
        }
        return false;
    }

    private static boolean isPublicCatalogGet(String path) {
        return path.startsWith("/trace/")
                || "/categories".equals(path) || path.startsWith("/categories/")
                || "/products".equals(path) || path.startsWith("/products/")
                || "/combos".equals(path) || path.startsWith("/combos/")
                || "/mystery-boxes".equals(path) || path.startsWith("/mystery-boxes/")
                || "/campaigns".equals(path) || "/campaigns/home-banners".equals(path)
                || path.matches("^/campaigns/\\d+(/shipping-quote)?$");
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

    private static boolean isAllowedChatbotEndpoint(String method, String path) {
        var matcher = CHATBOT_PREFIX.matcher(path);
        if (!matcher.matches()) {
            return false;
        }
        String endpoint = matcher.group(2);
        if ("message".equals(endpoint)) {
            return "POST".equalsIgnoreCase(method);
        }
        if ("history".equals(endpoint)) {
            return "GET".equalsIgnoreCase(method) || "DELETE".equalsIgnoreCase(method);
        }
        if ("config".equals(endpoint)) {
            return "GET".equalsIgnoreCase(method);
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
