package com.example.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Фильтр для добавления X-Internal-Token заголовка к internal endpoints.
 * Позволяет Gateway работать с защищёнными internal endpoints hotel-service.
 */
@Component
@Slf4j
public class InternalTokenFilter implements GlobalFilter, Ordered {

    @Value("${internal.service.token:dev-internal-secret-token-12345}")
    private String internalToken;

    private static final List<String> INTERNAL_PATHS = List.of(
            "/v1/api/rooms/recommend",
            "/v1/api/rooms/confirm-booking",
            "/v1/api/rooms/release");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();

        // Проверяем, является ли путь internal endpoint
        if (isInternalEndpoint(path)) {
            log.debug("Adding X-Internal-Token to internal endpoint: {}", path);

            ServerHttpRequest modifiedRequest = request.mutate()
                    .header("X-Internal-Token", internalToken)
                    .build();

            return chain.filter(exchange.mutate().request(modifiedRequest).build());
        }

        return chain.filter(exchange);
    }

    private boolean isInternalEndpoint(String path) {
        // Проверяем точные пути и пути с параметрами
        return INTERNAL_PATHS.stream().anyMatch(path::startsWith) ||
                path.matches("/v1/api/rooms/\\d+/confirm-availability");
    }

    @Override
    public int getOrder() {
        return -50; // Выполняется после CorrelationIdFilter, но до JwtAuthenticationFilter
    }
}
