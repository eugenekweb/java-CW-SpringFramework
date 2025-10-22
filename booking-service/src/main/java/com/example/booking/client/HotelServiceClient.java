package com.example.booking.client;

import com.example.shared.dto.RoomDto;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.List;

/**
 * Клиент для взаимодействия с Hotel Service.
 * Инкапсулирует все HTTP вызовы к Hotel Service с применением паттернов
 * устойчивости:
 * - Retry: повторные попытки при временных сбоях
 * - TimeLimiter: ограничение времени ожидания ответа
 * - CircuitBreaker: защита от каскадных сбоев
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class HotelServiceClient {

        private final WebClient webClient;

        @Value("${internal.service.token}")
        private String internalToken;

        /**
         * Получение рекомендованных номеров, отсортированных по timesBooked (для
         * автоподбора).
         * 
         * @param startDate дата начала бронирования
         * @param endDate   дата окончания бронирования
         * @return список доступных номеров
         */
        @Retry(name = "hotelService")
        @CircuitBreaker(name = "hotelService")
        public Mono<List<RoomDto>> getRecommendedRooms(LocalDate startDate, LocalDate endDate) {
                log.debug("Requesting recommended rooms from Hotel Service for dates: {} to {}", startDate, endDate);
                return webClient.get()
                                .uri("http://hotel-service/v1/api/rooms/recommend?startDate={startDate}&endDate={endDate}",
                                                startDate, endDate)
                                .header("X-Internal-Token", internalToken)
                                .retrieve()
                                .bodyToFlux(RoomDto.class)
                                .collectList();
        }

        /**
         * Подтверждение доступности номера (первый шаг Saga).
         * Создает PENDING слот для резервации номера.
         * 
         * @param roomId        ID номера
         * @param startDate     дата начала
         * @param endDate       дата окончания
         * @param correlationId уникальный ID запроса (для идемпотентности)
         * @return Mono<Void>
         */
        @Retry(name = "hotelService")
        @CircuitBreaker(name = "hotelService")
        public Mono<Void> confirmAvailability(Long roomId, LocalDate startDate, LocalDate endDate,
                        String correlationId) {
                log.debug("Confirming availability for room {} with correlationId: {}", roomId, correlationId);
                log.debug("Using internal token: {}", internalToken);
                if (internalToken == null || internalToken.trim().isEmpty()) {
                        log.error("Internal token is null or empty!");
                }
                return webClient.post()
                                .uri("http://hotel-service/v1/api/rooms/{roomId}/confirm-availability?startDate={startDate}&endDate={endDate}&requestId={requestId}",
                                                roomId, startDate, endDate, correlationId)
                                .header("X-Internal-Token", internalToken)
                                .retrieve()
                                .bodyToMono(Void.class);
        }

        /**
         * Подтверждение бронирования (второй шаг Saga).
         * Переводит слот в CONFIRMED и инкрементирует timesBooked.
         * 
         * @param correlationId уникальный ID запроса
         * @return Mono<Void>
         */
        @Retry(name = "hotelService")
        @CircuitBreaker(name = "hotelService")
        public Mono<Void> confirmBooking(String correlationId) {
                log.debug("Confirming booking with correlationId: {}", correlationId);
                return webClient.post()
                                .uri("http://hotel-service/v1/api/rooms/confirm-booking?requestId={requestId}",
                                                correlationId)
                                .header("X-Internal-Token", internalToken)
                                .retrieve()
                                .bodyToMono(Void.class);
        }

        /**
         * Освобождение слота (компенсирующая транзакция).
         * Переводит слот в CANCELLED и декрементирует timesBooked (если был CONFIRMED).
         * 
         * @param correlationId уникальный ID запроса
         * @return Mono<Void>
         */
        @Retry(name = "hotelService")
        @CircuitBreaker(name = "hotelService")
        public Mono<Void> releaseSlot(String correlationId) {
                log.debug("Releasing slot with correlationId: {}", correlationId);
                return webClient.post()
                                .uri("http://hotel-service/v1/api/rooms/release?requestId={requestId}", correlationId)
                                .header("X-Internal-Token", internalToken)
                                .retrieve()
                                .bodyToMono(Void.class)
                                .onErrorResume(ex -> {
                                        log.warn("Failed to release slot for correlationId: {} (may already be released)",
                                                        correlationId);
                                        return Mono.empty(); // Идемпотентность - не критично, если уже освобожден
                                });
        }
}
