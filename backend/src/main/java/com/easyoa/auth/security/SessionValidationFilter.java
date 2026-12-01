package com.easyoa.auth.security;

import java.io.IOException;

import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.easyoa.auth.application.SessionService;
import com.easyoa.common.exception.ErrorCode;
import com.easyoa.common.response.ApiResponse;
import com.easyoa.common.security.RestAuthenticationEntryPoint;
import com.easyoa.common.security.SecurityUser;
import com.easyoa.security.application.MfaService;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * 会话有效性校验过滤器。
 *
 * <p>Spring Security 的 HttpSession 只表明「浏览器持有 Cookie」，
 * 真正的信任源是数据库中未被撤销的会话记录。
 * 该过滤器保证：会话被撤销（登出其他设备 / 修改密码 / 管理员强制下线）后，
 * 即使攻击者继续持有旧 Cookie，也会立即收到 401。
 */
@Component
public class SessionValidationFilter extends OncePerRequestFilter {

    private final SessionService sessionService;
    private final RestAuthenticationEntryPoint authenticationEntryPoint;
    private final MfaService mfaService;
    private final ObjectMapper objectMapper;

    public SessionValidationFilter(SessionService sessionService,
            RestAuthenticationEntryPoint authenticationEntryPoint,
            MfaService mfaService,
            ObjectMapper objectMapper) {
        this.sessionService = sessionService;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.mfaService = mfaService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (session != null && authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof SecurityUser user) {
            SessionService.SessionValidation validation = sessionService.validateAndTouch(session.getId(), user.id());
            if (!validation.valid()) {
                try {
                    session.invalidate();
                } catch (IllegalStateException ignored) {
                    // 会话可能已被容器回收
                }
                SecurityContextHolder.clearContext();
                authenticationEntryPoint.commence(request, response,
                        new InsufficientAuthenticationException("会话已失效"));
                return;
            }
            boolean requiresSetup = !validation.mfaSetupOnly()
                    && mfaService.requiresSetup(validation.totpEnabled(), validation.mfaRebindRequired(),
                            validation.systemRole());
            if ((validation.mfaSetupOnly() || requiresSetup) && !isEnrollmentRequest(request)) {
                response.setStatus(403);
                response.setContentType("application/json;charset=UTF-8");
                objectMapper.writeValue(response.getWriter(), ApiResponse.error(
                        ErrorCode.MFA_SETUP_REQUIRED.name(),
                        "请先完成动态口令绑定，再重新登录"));
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private boolean isEnrollmentRequest(HttpServletRequest request) {
        String path = request.getRequestURI();
        String method = request.getMethod();
        return (method.equals("GET") && (path.equals("/api/auth/me") || path.equals("/api/security/mfa")))
                || (method.equals("POST") && (path.equals("/api/security/mfa/enrollment")
                    || path.equals("/api/security/mfa/enrollment/confirm")))
                || (method.equals("DELETE") && path.equals("/api/security/mfa/enrollment"));
    }

    /** 无需登录即可访问的端点跳过校验，避免无谓的数据库查询。 */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.equals("/api/auth/login") || path.equals("/api/auth/logout") || path.equals("/api/csrf")
                || path.equals("/api/system/about") || path.startsWith("/api/setup/") || path.startsWith("/actuator/health");
    }
}
