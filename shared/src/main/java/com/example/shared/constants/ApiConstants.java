package com.example.shared.constants;

/**
 * Общие константы для API путей
 * Централизованное управление URL-ами для всех микросервисов
 */
public final class ApiConstants {

    private ApiConstants() {
        // Utility class
    }

    // API версия и базовый префикс
    public static final String API_VERSION = "v1";
    public static final String API_PREFIX = "/" + API_VERSION + "/api";

    // Публичные эндпоинты (без аутентификации)
    public static final String USER_REGISTER = API_PREFIX + "/user/register";
    public static final String USER_AUTH = API_PREFIX + "/user/auth";

    // Внутренние эндпоинты для межсервисного взаимодействия
    public static final String ROOMS_RECOMMEND = API_PREFIX + "/rooms/recommend";
    public static final String ROOMS_CONFIRM_AVAILABILITY = API_PREFIX + "/rooms/*/confirm-availability";
    public static final String ROOMS_CONFIRM_BOOKING = API_PREFIX + "/rooms/confirm-booking";
    public static final String ROOMS_RELEASE = API_PREFIX + "/rooms/release";

    // Swagger и документация
    public static final String SWAGGER_UI = "/swagger-ui.html";
    public static final String SWAGGER_UI_ALL = "/swagger-ui/**";
    public static final String API_DOCS = "/v3/api-docs/**";

    // H2 Console
    public static final String H2_CONSOLE = "/h2-console/**";

    // Массивы для удобного использования в SecurityConfig
    public static final String[] PUBLIC_ENDPOINTS = {
            USER_REGISTER,
            USER_AUTH
    };

    public static final String[] INTERNAL_ENDPOINTS = {
            ROOMS_RECOMMEND,
            ROOMS_CONFIRM_AVAILABILITY,
            ROOMS_CONFIRM_BOOKING,
            ROOMS_RELEASE
    };

    public static final String[] DOCUMENTATION_ENDPOINTS = {
            SWAGGER_UI,
            SWAGGER_UI_ALL,
            API_DOCS
    };

    public static final String[] ALL_PUBLIC_ENDPOINTS = {
            USER_REGISTER,
            USER_AUTH,
            H2_CONSOLE,
            SWAGGER_UI,
            SWAGGER_UI_ALL,
            API_DOCS
    };
}
