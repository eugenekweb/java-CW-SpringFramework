package com.example.hotel.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * Фильтр для защиты INTERNAL endpoints от несанкционированного доступа.
 * Проверяет наличие и корректность заголовка X-Internal-Token.
 * 
 * TODO: В production рекомендуется использовать:
 * - Service Mesh с mTLS (Istio, Linkerd) для автоматической взаимной
 * аутентификации
 * - Сетевую изоляцию (Kubernetes NetworkPolicy, AWS Security Groups)
 * - Ротацию токенов через секреты (K8s Secrets, AWS Secrets Manager)
 */
@Component
@Slf4j
public class InternalServiceFilter extends OncePerRequestFilter {

    @Value("${internal.service.token}")
    private String internalToken;

    private static final List<String> INTERNAL_PATHS = List.of(
            "/rooms/recommend",
            "/rooms/confirm-booking",
            "/rooms/release");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        String requestPath = request.getRequestURI();

        // Проверяем только INTERNAL endpoints
        if (isInternalEndpoint(requestPath)) {
            String token = request.getHeader("X-Internal-Token");

            if (token == null || token.trim().isEmpty()) {
                log.warn("Access denied to {}: Missing X-Internal-Token header", requestPath);
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                response.setContentType("application/json");
                response.getWriter()
                        .write("{\"error\": \"Unauthorized\", \"message\": \"Missing internal service token\"}");
                return;
            }

            if (!token.equals(internalToken)) {
                log.warn("Access denied to {}: Invalid X-Internal-Token", requestPath);
                response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                response.setContentType("application/json");
                response.getWriter()
                        .write("{\"error\": \"Forbidden\", \"message\": \"Invalid internal service token\"}");
                return;
            }

            log.debug("Valid internal token for {}", requestPath);

            // Устанавливаем Authentication для Internal Service
            UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                    "internal-service",
                    null,
                    Collections.singletonList(new SimpleGrantedAuthority("ROLE_INTERNAL")));
            SecurityContextHolder.getContext().setAuthentication(auth);
            log.debug("Set internal service authentication for {}", requestPath);
        }

        filterChain.doFilter(request, response);
    }

    private boolean isInternalEndpoint(String path) {
        // Убираем префикс /v1/api для проверки
        String cleanPath = path.replaceFirst("^/v1/api", "");

        // Проверяем точные пути и пути с параметрами
        return INTERNAL_PATHS.stream().anyMatch(cleanPath::startsWith) ||
                cleanPath.matches("/rooms/\\d+/confirm-availability");
    }
}
