package com.example.booking.service;

import com.example.booking.client.HotelServiceClient;
import com.example.booking.entity.Booking;
import com.example.booking.repository.BookingRepository;
import com.example.booking.repository.IdempotencyRecordRepository;
import com.example.shared.entity.IdempotencyRecord;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

/**
 * Сервис для выполнения компенсирующих транзакций в рамках Saga паттерна.
 * Отвечает за откат изменений при сбое на любом этапе распределенной
 * транзакции.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SagaCompensationService {

    private final BookingRepository bookingRepository;
    private final IdempotencyRecordRepository idempotencyRecordRepository;
    private final HotelServiceClient hotelServiceClient;

    /**
     * Выполняет компенсацию при сбое Saga.
     * 
     * Шаги компенсации:
     * 1. Освобождение слота в Hotel Service (вызов releaseSlot)
     * 2. Перевод локального бронирования в статус CANCELLED
     * 3. Обновление записи идемпотентности со статусом FAILED
     * 
     * @param booking       объект бронирования для отмены
     * @param correlationId уникальный ID запроса
     * @param record        запись идемпотентности для обновления
     */
    public void performCompensation(Booking booking, String correlationId, IdempotencyRecord record) {
        try {
            String mdcCorrelationId = MDC.get("X-Correlation-Id");
            log.warn("[{}] Performing compensation for correlationId: {}", mdcCorrelationId, correlationId);

            // Шаг 1: Освобождаем слот в Hotel Service
            hotelServiceClient.releaseSlot(correlationId).block();

            // Шаг 2: Отменяем локальное бронирование
            booking.setStatus("CANCELLED");
            bookingRepository.save(booking);

            // Шаг 3: Обновляем запись идемпотентности
            record.setStatus("FAILED");
            record.setErrorMessage("Compensation performed, booking cancelled");
            idempotencyRecordRepository.save(record);

            log.info("[{}] Compensation completed for correlationId: {}", mdcCorrelationId, correlationId);

        } catch (Exception ex) {
            // Даже если компенсация не удалась, логируем и обновляем статус
            log.error("Compensation failed for correlationId: {}", correlationId, ex);
            record.setStatus("FAILED");
            record.setErrorMessage("Compensation failed: " + ex.getMessage());
            idempotencyRecordRepository.save(record);

            // В production здесь нужно:
            // - Отправить событие в DLQ (Dead Letter Queue)
            // - Алертинг/мониторинг
            // - Retry с экспоненциальной задержкой
        }
    }
}
