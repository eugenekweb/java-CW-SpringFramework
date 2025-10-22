-- Hotels (без явного указания ID для корректной автогенерации)
INSERT INTO hotels (name, address) VALUES ('Grand Hotel', '123 Main St, New York');
INSERT INTO hotels (name, address) VALUES ('Budget Inn', '456 Side St, Los Angeles');
INSERT INTO hotels (name, address) VALUES ('Luxury Resort', '789 Beach Rd, Miami');

-- Rooms (hotel_id будет автоматически 1, 2, 3 для отелей выше)
INSERT INTO rooms (hotel_id, number, available, times_booked) VALUES (1, '101', true, 5);
INSERT INTO rooms (hotel_id, number, available, times_booked) VALUES (1, '102', true, 3);
INSERT INTO rooms (hotel_id, number, available, times_booked) VALUES (1, '103', true, 8);
INSERT INTO rooms (hotel_id, number, available, times_booked) VALUES (2, '201', true, 2);
INSERT INTO rooms (hotel_id, number, available, times_booked) VALUES (2, '202', true, 1);
INSERT INTO rooms (hotel_id, number, available, times_booked) VALUES (3, '301', true, 0);
INSERT INTO rooms (hotel_id, number, available, times_booked) VALUES (3, '302', true, 4);
INSERT INTO rooms (hotel_id, number, available, times_booked) VALUES (3, '303', false, 10);

-- Room Slots (тестовые бронирования для проверки фильтрации по датам)
-- Занятые слоты на ближайшие даты
INSERT INTO room_slots (room_id, start_date, end_date, request_id, status, created_at) 
VALUES (1, '2025-10-25', '2025-10-28', 'test-req-001', 'CONFIRMED', CURRENT_TIMESTAMP);

INSERT INTO room_slots (room_id, start_date, end_date, request_id, status, created_at) 
VALUES (1, '2025-11-01', '2025-11-05', 'test-req-002', 'CONFIRMED', CURRENT_TIMESTAMP);

INSERT INTO room_slots (room_id, start_date, end_date, request_id, status, created_at) 
VALUES (2, '2025-10-26', '2025-10-30', 'test-req-003', 'CONFIRMED', CURRENT_TIMESTAMP);

INSERT INTO room_slots (room_id, start_date, end_date, request_id, status, created_at) 
VALUES (3, '2025-10-23', '2025-10-25', 'test-req-004', 'PENDING', CURRENT_TIMESTAMP);

-- Отмененный слот (не должен блокировать комнату)
INSERT INTO room_slots (room_id, start_date, end_date, request_id, status, created_at) 
VALUES (4, '2025-10-27', '2025-10-29', 'test-req-005', 'CANCELLED', CURRENT_TIMESTAMP);

-- Слоты для популярных номеров (комната 8 - недоступна, 103 - много броней)
INSERT INTO room_slots (room_id, start_date, end_date, request_id, status, created_at) 
VALUES (8, '2025-10-20', '2025-12-31', 'test-req-006', 'CONFIRMED', CURRENT_TIMESTAMP);

-- Сброс sequence для корректной автогенерации ID при добавлении новых записей
ALTER TABLE hotels ALTER COLUMN id RESTART WITH 4;
ALTER TABLE rooms ALTER COLUMN id RESTART WITH 9;
ALTER TABLE room_slots ALTER COLUMN id RESTART WITH 7;

