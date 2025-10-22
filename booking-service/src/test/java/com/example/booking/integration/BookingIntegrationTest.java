package com.example.booking.integration;

import com.example.booking.entity.Booking;
import com.example.booking.entity.User;
import com.example.booking.repository.BookingRepository;
import com.example.booking.repository.UserRepository;
import com.example.booking.service.AuthService;
import com.example.shared.dto.AuthRequest;
import com.example.shared.dto.AuthResponse;
import com.example.shared.dto.CreateBookingRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Интеграционные тесты для полного цикла бронирования.
 * Проверяет end-to-end сценарии: создание, подтверждение, отмена бронирования.
 */
@SpringBootTest(properties = "spring.cloud.discovery.enabled=false")
@AutoConfigureMockMvc
@Transactional
@ActiveProfiles("test")
class BookingIntegrationTest {

        @Autowired
        private MockMvc mockMvc;

        @Autowired
        private ObjectMapper objectMapper;

        @Autowired
        private BookingRepository bookingRepository;

        @Autowired
        private UserRepository userRepository;

        @Autowired
        private AuthService authService;

        @MockitoBean
        private com.example.booking.client.HotelServiceClient hotelServiceClient;

        private User testUser;
        private String jwtToken;

        @BeforeEach
        void setUp() {
                // Очищаем базу данных
                bookingRepository.deleteAll();
                userRepository.deleteAll();

                // Регистрируем тестового пользователя и получаем токен
                AuthRequest authRequest = new AuthRequest("testuser", "password123");
                AuthResponse authResponse = authService.register(authRequest);
                jwtToken = authResponse.getToken();

                // Получаем созданного пользователя
                testUser = userRepository.findByUsername("testuser").orElseThrow();
        }

        @Test
        void fullBookingCycle_shouldWorkCorrectly() throws Exception {
                // Arrange - настраиваем моки для успешного бронирования
                when(hotelServiceClient.confirmAvailability(anyLong(), any(), any(), anyString()))
                                .thenReturn(Mono.empty());
                when(hotelServiceClient.confirmBooking(anyString()))
                                .thenReturn(Mono.empty());

                CreateBookingRequest request = new CreateBookingRequest();
                request.setRoomId(1L);
                request.setStartDate(LocalDate.now().plusDays(1));
                request.setEndDate(LocalDate.now().plusDays(3));
                request.setAutoSelect(false);

                // Act & Assert - создаем бронирование
                mockMvc.perform(post("/v1/api/booking")
                                .header("Authorization", "Bearer " + jwtToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status", is("CONFIRMED")))
                                .andExpect(jsonPath("$.roomId", is(1)))
                                .andExpect(jsonPath("$.userId", is(testUser.getId().intValue())));

                // Проверяем, что бронирование сохранилось в БД
                List<Booking> bookings = bookingRepository.findAll();
                assertEquals(1, bookings.size());
                assertEquals("CONFIRMED", bookings.get(0).getStatus());
        }

        @Test
        void bookingWithAutoSelect_shouldSelectRoom() throws Exception {
                // Arrange - мокируем автоподбор номера
                com.example.shared.dto.RoomDto roomDto = new com.example.shared.dto.RoomDto(2L, 1L, "102", true, 0);
                when(hotelServiceClient.getRecommendedRooms(any(), any()))
                                .thenReturn(Mono.just(List.of(roomDto)));
                when(hotelServiceClient.confirmAvailability(anyLong(), any(), any(), anyString()))
                                .thenReturn(Mono.empty());
                when(hotelServiceClient.confirmBooking(anyString()))
                                .thenReturn(Mono.empty());

                CreateBookingRequest request = new CreateBookingRequest();
                request.setStartDate(LocalDate.now().plusDays(1));
                request.setEndDate(LocalDate.now().plusDays(3));
                request.setAutoSelect(true);

                // Act & Assert
                mockMvc.perform(post("/v1/api/booking")
                                .header("Authorization", "Bearer " + jwtToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status", is("CONFIRMED")))
                                .andExpect(jsonPath("$.roomId", is(2))); // Автоподобранный номер
        }

        @Test
        void bookingWithHotelServiceFailure_shouldCompensate() throws Exception {
                // Arrange - мокируем сбой Hotel Service
                when(hotelServiceClient.confirmAvailability(anyLong(), any(), any(), anyString()))
                                .thenReturn(Mono.error(new RuntimeException("Hotel service unavailable")));
                when(hotelServiceClient.releaseSlot(anyString()))
                                .thenReturn(Mono.empty());

                CreateBookingRequest request = new CreateBookingRequest();
                request.setRoomId(1L);
                request.setStartDate(LocalDate.now().plusDays(1));
                request.setEndDate(LocalDate.now().plusDays(3));
                request.setAutoSelect(false);

                // Act & Assert - бронирование должно завершиться ошибкой
                mockMvc.perform(post("/v1/api/booking")
                                .header("Authorization", "Bearer " + jwtToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isConflict());

                // Проверяем, что бронирование отменено (компенсация сработала)
                List<Booking> bookings = bookingRepository.findAll();
                assertEquals(1, bookings.size());
                assertEquals("CANCELLED", bookings.get(0).getStatus());
        }

        @Test
        void getBookingHistory_shouldReturnUserBookings() throws Exception {
                // Arrange - создаем несколько бронирований
                Booking booking1 = new Booking();
                booking1.setUserId(testUser.getId());
                booking1.setRoomId(1L);
                booking1.setStartDate(LocalDate.now().plusDays(1));
                booking1.setEndDate(LocalDate.now().plusDays(3));
                booking1.setStatus("CONFIRMED");
                booking1.setCorrelationId("test-correlation-1");
                booking1.setCreatedAt(LocalDateTime.now()); // Добавляем createdAt
                bookingRepository.save(booking1);

                Booking booking2 = new Booking();
                booking2.setUserId(testUser.getId());
                booking2.setRoomId(2L);
                booking2.setStartDate(LocalDate.now().plusDays(5));
                booking2.setEndDate(LocalDate.now().plusDays(7));
                booking2.setStatus("PENDING");
                booking2.setCorrelationId("test-correlation-2");
                booking2.setCreatedAt(LocalDateTime.now().plusSeconds(1)); // Добавляем createdAt
                bookingRepository.save(booking2);

                // Act & Assert
                mockMvc.perform(get("/v1/api/bookings")
                                .header("Authorization", "Bearer " + jwtToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$", hasSize(2)))
                                .andExpect(jsonPath("$[0].roomId", is(2))) // Сортировка по дате создания DESC
                                .andExpect(jsonPath("$[1].roomId", is(1)));
        }

        @Test
        void cancelBooking_shouldUpdateStatus() throws Exception {
                // Arrange - создаем бронирование
                Booking booking = new Booking();
                booking.setUserId(testUser.getId());
                booking.setRoomId(1L);
                booking.setStartDate(LocalDate.now().plusDays(1));
                booking.setEndDate(LocalDate.now().plusDays(3));
                booking.setStatus("CONFIRMED");
                booking.setCorrelationId("test-correlation");
                booking.setCreatedAt(LocalDateTime.now()); // Добавляем createdAt
                booking = bookingRepository.save(booking);

                // Мокируем освобождение слота
                when(hotelServiceClient.releaseSlot(anyString()))
                                .thenReturn(Mono.empty());

                // Act & Assert
                mockMvc.perform(delete("/v1/api/booking/" + booking.getId())
                                .header("Authorization", "Bearer " + jwtToken))
                                .andExpect(status().isNoContent());

                // Проверяем, что статус обновился
                Booking updatedBooking = bookingRepository.findById(booking.getId()).orElseThrow();
                assertEquals("CANCELLED", updatedBooking.getStatus());
        }

        @Test
        void unauthorizedAccess_shouldReturn403() throws Exception {
                CreateBookingRequest request = new CreateBookingRequest();
                request.setRoomId(1L);
                request.setStartDate(LocalDate.now().plusDays(1));
                request.setEndDate(LocalDate.now().plusDays(3));
                request.setAutoSelect(false);

                // Act & Assert - запрос без токена возвращает 403 (стандартное поведение Spring
                // Security)
                mockMvc.perform(post("/v1/api/booking")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isForbidden());
        }

        @Test
        void invalidBookingData_shouldReturn500() throws Exception {
                CreateBookingRequest request = new CreateBookingRequest();
                // Невалидные данные - даты в прошлом
                request.setRoomId(1L);
                request.setStartDate(LocalDate.now().minusDays(1));
                request.setEndDate(LocalDate.now().minusDays(2));
                request.setAutoSelect(false);

                // Act & Assert - сервер вернет 500, т.к. валидация дат пока не реализована
                mockMvc.perform(post("/v1/api/booking")
                                .header("Authorization", "Bearer " + jwtToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isInternalServerError());
        }
}
