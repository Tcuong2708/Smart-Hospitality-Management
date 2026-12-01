package com.votricuong.mayhotel.interceptors;

import com.votricuong.mayhotel.documents.User;
import com.votricuong.mayhotel.repositories.UserRepository;
import com.votricuong.mayhotel.services.MobileTokenService;
import com.votricuong.mayhotel.services.NotificationService;
import com.votricuong.mayhotel.services.PermissionRouteResolver;
import com.votricuong.mayhotel.services.PermissionService;
import com.votricuong.mayhotel.services.WebRememberMeService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.support.RequestContextUtils;
import org.springframework.web.servlet.FlashMap;
import java.util.Map;

@Component
public class AuthInterceptor implements HandlerInterceptor {
    private static final Logger log = LoggerFactory.getLogger(AuthInterceptor.class);

    private final PermissionService permissionService;
    private final PermissionRouteResolver permissionRouteResolver;
    private final MobileTokenService mobileTokenService;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final WebRememberMeService rememberMeService;

    public AuthInterceptor(PermissionService permissionService, PermissionRouteResolver permissionRouteResolver,
                           MobileTokenService mobileTokenService, UserRepository userRepository,
                           NotificationService notificationService, WebRememberMeService rememberMeService) {
        this.permissionService = permissionService;
        this.permissionRouteResolver = permissionRouteResolver;
        this.mobileTokenService = mobileTokenService;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
        this.rememberMeService = rememberMeService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        String uri = request.getRequestURI();
        if ("/booking/success".equals(uri)) {
            Map<String, ?> flashAttributes = RequestContextUtils.getInputFlashMap(request);
            if (flashAttributes != null && flashAttributes.containsKey("successBookingId")) {
                return true;
            }
        }
        if (uri.startsWith("/css/") || uri.startsWith("/js/") || uri.startsWith("/images/")
                || uri.startsWith("/frontend/") || uri.startsWith("/account/")
                || uri.equals("/") || uri.equals("/info") || uri.startsWith("/rooms")
                || uri.startsWith("/review") || uri.equals("/error")) {
            return true;
        }

        String permissionCode = permissionRouteResolver.resolve(request);
        if (uri.startsWith("/api/")) {
            if (permissionCode == null) {
                captureMobileActor(request);
                return true;
            }
            return authorizeMobile(request, response, permissionCode);
        }

        HttpSession session = request.getSession(false);
        User user = session == null ? null : (User) session.getAttribute("user");
        String rememberToken = findRememberToken(request);
        if (user == null) {
            user = rememberMeService.findActiveUser(rememberToken).orElse(null);
            if (user != null) {
                request.getSession(true).setAttribute("user", user);
            } else if (rememberToken != null) {
                rememberMeService.revoke(rememberToken);
                rememberMeService.clearCookie(response, request.isSecure());
            }
        }

        if (user == null) {
            response.sendRedirect("/account/login?error=timeout");
            return false;
        }
        if (rememberToken != null) {
            rememberMeService.writeCookie(response, rememberToken, request.isSecure());
        }
        request.setAttribute("authenticatedUserId", user.getId());
        if (!uri.startsWith("/api/") && "GET".equalsIgnoreCase(request.getMethod())) {
            request.setAttribute("staffNotifications", notificationService.getLatestByUser(user.getId()));
            request.setAttribute("staffUnreadCount", notificationService.countUnreadByUser(user.getId()));
        }

        if (permissionCode != null) {
            if (!permissionService.hasPermission(user, permissionCode)) {
                redirectDenied(request, response, user.getRole());
                return false;
            }
            return true;
        }

        String role = roleName(user);
        if ("ACCOUNTANT".equals(role) && !uri.startsWith("/admin/statistical")) {
            redirectDenied(request, response, role);
            return false;
        }
        if (uri.startsWith("/booking/") && !"CUSTOMER".equals(role)) {
            redirectDenied(request, response, role);
            return false;
        }
        if (uri.startsWith("/manager/") && !hasRole(role, "SUPER_ADMIN", "ADMIN", "MANAGER")) {
            redirectDenied(request, response, role);
            return false;
        }
        if (uri.startsWith("/receptionist/")
                && !hasRole(role, "SUPER_ADMIN", "ADMIN", "RECEPTIONIST")) {
            redirectDenied(request, response, role);
            return false;
        }
        if (uri.startsWith("/admin/statistical")
                && !hasRole(role, "SUPER_ADMIN", "ADMIN", "MANAGER", "ACCOUNTANT")) {
            redirectDenied(request, response, role);
            return false;
        }
        if (uri.startsWith("/admin/") && !uri.startsWith("/admin/statistical")
                && !hasRole(role, "SUPER_ADMIN", "ADMIN")) {
            redirectDenied(request, response, role);
            return false;
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception exception) {
        Long actorId = (Long) request.getAttribute("authenticatedUserId");
        String method = request.getMethod();
        String uri = request.getRequestURI();
        FlashMap flashMap = RequestContextUtils.getOutputFlashMap(request);
        if (actorId == null || exception != null || response.getStatus() >= 400
                || !isMutationRequest(method, uri) || !isAuditablePath(uri)
                || (flashMap != null && flashMap.containsKey("error"))) {
            return;
        }
        try {
            String action = switch (method) {
                case "POST" -> "Tạo hoặc thực hiện";
                case "PUT", "PATCH" -> "Cập nhật";
                case "DELETE", "GET" -> "Xóa";
                default -> "Thay đổi";
            };
            notificationService.createForUserAsync(actorId, "SYSTEM_CHANGE",
                    "Hoạt động hệ thống", action + " dữ liệu tại " + uri, uri);
        } catch (RuntimeException ex) {
            log.warn("Không lưu được thông báo thay đổi hệ thống cho userId={}: {}",
                    actorId, ex.getMessage(), ex);
        }
    }

    private boolean authorizeMobile(HttpServletRequest request, HttpServletResponse response,
                                    String permissionCode) throws Exception {
        try {
            MobileTokenService.Claims claims =
                    mobileTokenService.verifyAuthorization(request.getHeader("Authorization"));
            User user = userRepository.findById(claims.userId())
                    .orElseThrow(() -> new SecurityException("Tài khoản không tồn tại"));
            if (!permissionService.hasPermission(user, permissionCode)) {
                response.setStatus(403);
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"status\":\"error\",\"code\":\"PERMISSION_DENIED\","
                        + "\"message\":\"Bạn không có quyền truy cập chức năng này\","
                        + "\"permission\":\"" + permissionCode + "\"}");
                return false;
            }
            request.setAttribute("authenticatedUserId", user.getId());
            return true;
        } catch (SecurityException ex) {
            response.setStatus(401);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"status\":\"error\",\"code\":\"UNAUTHORIZED\","
                    + "\"message\":\"Phiên đăng nhập không hợp lệ\"}");
            return false;
        }
    }

    private void captureMobileActor(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (authorization == null || authorization.isBlank()) return;
        try {
            MobileTokenService.Claims claims = mobileTokenService.verifyAuthorization(authorization);
            userRepository.findById(claims.userId())
                    .ifPresent(user -> request.setAttribute("authenticatedUserId", user.getId()));
        } catch (SecurityException ex) {
            log.debug("Không gắn user vào log hoạt động mobile do token không hợp lệ: {}",
                    ex.getMessage());
        }
    }

    private String findRememberToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) return null;
        for (Cookie cookie : cookies) {
            if (WebRememberMeService.COOKIE_NAME.equals(cookie.getName())) return cookie.getValue();
        }
        return null;
    }

    private boolean isMutationRequest(String method, String uri) {
        if ("POST".equals(method) || "PUT".equals(method)
                || "PATCH".equals(method) || "DELETE".equals(method)) {
            return true;
        }
        return "GET".equals(method) && uri.contains("/delete/");
    }

    private boolean isAuditablePath(String uri) {
        if (uri.contains("/notifications") || uri.contains("/logout")
                || uri.contains("/login") || uri.contains("/payment")
                || uri.contains("/read-all") || uri.contains("/read")) {
            return false;
        }
        return uri.startsWith("/admin/") || uri.startsWith("/manager/")
                || uri.startsWith("/receptionist/") || uri.startsWith("/booking/")
                || uri.startsWith("/api/v1/mobile/");
    }

    private String roleName(User user) {
        if (user.getRoleId() == null) return "CUSTOMER";
        return switch (user.getRoleId().intValue()) {
            case 8 -> "SUPER_ADMIN";
            case 1 -> "ADMIN";
            case 2 -> "MANAGER";
            case 3 -> "RECEPTIONIST";
            case 4 -> "HOUSEKEEPER";
            case 5 -> "CUSTOMER";
            case 6 -> "SERVICE_STAFF";
            case 7 -> "ACCOUNTANT";
            default -> "CUSTOMER";
        };
    }

    private boolean hasRole(String role, String... allowed) {
        for (String candidate : allowed) {
            if (candidate.equals(role)) return true;
        }
        return false;
    }

    private void redirectDenied(HttpServletRequest request, HttpServletResponse response, String role)
            throws Exception {
        request.getSession().setAttribute("error", "Bạn không có quyền xem chức năng này");
        String home = switch (role) {
            case "SUPER_ADMIN" -> "/admin/roles";
            case "ADMIN" -> "/admin/users";
            case "MANAGER" -> "/manager/rooms";
            case "RECEPTIONIST" -> "/receptionist/room-map";
            case "ACCOUNTANT" -> "/admin/statistical";
            case "CUSTOMER" -> "/";
            default -> "/account/login";
        };
        response.sendRedirect(home);
    }
}
