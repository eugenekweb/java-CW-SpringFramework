-- Предзаполнение тестовых пользователей
-- Пароли: admin123 для admin, user123 для user1
-- BCrypt хэши с strength=10
INSERT INTO users (username, password, role) 
VALUES ('admin', '$2a$10$JQvjg4kOvoeF.hcpRNLMNuPFp0MCXcOrl9Yf/thNBooQCzyg/4AJy', 'ADMIN');

INSERT INTO users (username, password, role) 
VALUES ('user1', '$2a$10$9erJMOpiPoBW4KKQXDwCwuZOBbopTFt.hY7dZxSfaRJ80Ly.LcLhq', 'USER');

-- Сброс sequence для корректной автогенерации ID
ALTER TABLE users ALTER COLUMN id RESTART WITH 3;

-- Тестовые бронирования для демонстрации
-- user1 (id=2) имеет несколько бронирований в разных статусах

-- Подтвержденное бронирование
INSERT INTO bookings (user_id, room_id, start_date, end_date, status, created_at, correlation_id)
VALUES (2, 1, '2025-10-25', '2025-10-28', 'CONFIRMED', CURRENT_TIMESTAMP, 'demo-booking-001');

-- Отмененное бронирование
INSERT INTO bookings (user_id, room_id, start_date, end_date, status, created_at, correlation_id)
VALUES (2, 2, '2025-11-01', '2025-11-03', 'CANCELLED', CURRENT_TIMESTAMP, 'demo-booking-002');

-- Еще одно подтвержденное (для демонстрации истории)
INSERT INTO bookings (user_id, room_id, start_date, end_date, status, created_at, correlation_id)
VALUES (2, 3, '2025-11-10', '2025-11-12', 'CONFIRMED', CURRENT_TIMESTAMP, 'demo-booking-003');

-- Бронирование для admin (для демонстрации фильтрации "только свои")
INSERT INTO bookings (user_id, room_id, start_date, end_date, status, created_at, correlation_id)
VALUES (1, 4, '2025-12-01', '2025-12-05', 'CONFIRMED', CURRENT_TIMESTAMP, 'demo-booking-004');

-- Обновляем sequence
ALTER TABLE bookings ALTER COLUMN id RESTART WITH 5;

-- Соответствующие записи идемпотентности
INSERT INTO idempotency_records (request_id, payload, status, created_at)
VALUES ('demo-booking-001', '{"userId":2,"roomId":1}', 'SUCCESS', CURRENT_TIMESTAMP);

INSERT INTO idempotency_records (request_id, payload, status, created_at)
VALUES ('demo-booking-002', '{"userId":2,"roomId":2}', 'SUCCESS', CURRENT_TIMESTAMP);

INSERT INTO idempotency_records (request_id, payload, status, created_at)
VALUES ('demo-booking-003', '{"userId":2,"roomId":3}', 'SUCCESS', CURRENT_TIMESTAMP);

INSERT INTO idempotency_records (request_id, payload, status, created_at)
VALUES ('demo-booking-004', '{"userId":1,"roomId":4}', 'SUCCESS', CURRENT_TIMESTAMP);

ALTER TABLE idempotency_records ALTER COLUMN id RESTART WITH 5;
