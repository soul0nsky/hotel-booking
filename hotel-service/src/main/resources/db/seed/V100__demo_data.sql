-- Демо-данные Hotel (docs/database.md «Демо-данные»); Booking пишет брони по той же таблице.
-- Даты относительны дню запуска: обе БД стартуют в один день.

INSERT INTO hotels (id, name, address, city) VALUES
    (1, 'Северная звезда', 'ул. Тверская, 7', 'Москва'),
    (2, 'Невский берег', 'Невский пр., 48', 'Санкт-Петербург'),
    (3, 'Волжская волна', 'ул. Баумана, 15', 'Казань');

INSERT INTO rooms (id, hotel_id, number, capacity, price_per_night, available, times_booked) VALUES
    (1, 1, '101', 2, 4500.00, TRUE, 2),
    (2, 1, '102', 2, 4500.00, TRUE, 1),
    (3, 1, '103', 3, 6000.00, TRUE, 0),
    (4, 1, '104', 1, 3000.00, FALSE, 0),
    (5, 2, '201', 2, 5200.00, TRUE, 3),
    (6, 2, '202', 2, 5200.00, TRUE, 1),
    (7, 2, '203', 4, 8000.00, TRUE, 0),
    (8, 2, '204', 2, 5200.00, TRUE, 0),
    (9, 3, '301', 2, 3800.00, TRUE, 1),
    (10, 3, '302', 2, 3800.00, TRUE, 0),
    (11, 3, '303', 3, 4900.00, TRUE, 0),
    (12, 3, '304', 1, 2500.00, TRUE, 0);

INSERT INTO room_reservations (id, room_id, booking_id, request_id, start_date, end_date, status, released_at) VALUES
    (1, 1, 1, '1:1', DATEADD('DAY', -20, CURRENT_DATE), DATEADD('DAY', -17, CURRENT_DATE), 'ACTIVE', NULL),
    (2, 1, 2, '2:1', DATEADD('DAY', 10, CURRENT_DATE), DATEADD('DAY', 13, CURRENT_DATE), 'ACTIVE', NULL),
    (3, 2, 3, '3:2', DATEADD('DAY', -10, CURRENT_DATE), DATEADD('DAY', -8, CURRENT_DATE), 'ACTIVE', NULL),
    (4, 5, 4, '4:5', DATEADD('DAY', -15, CURRENT_DATE), DATEADD('DAY', -12, CURRENT_DATE), 'ACTIVE', NULL),
    (5, 5, 5, '5:5', DATEADD('DAY', -5, CURRENT_DATE), DATEADD('DAY', -3, CURRENT_DATE), 'ACTIVE', NULL),
    (6, 5, 6, '6:5', DATEADD('DAY', 3, CURRENT_DATE), DATEADD('DAY', 6, CURRENT_DATE), 'ACTIVE', NULL),
    (7, 6, 7, '7:6', DATEADD('DAY', 20, CURRENT_DATE), DATEADD('DAY', 22, CURRENT_DATE), 'ACTIVE', NULL),
    (8, 3, 8, '8:3', DATEADD('DAY', 5, CURRENT_DATE), DATEADD('DAY', 7, CURRENT_DATE), 'RELEASED', CURRENT_TIMESTAMP),
    (9, 9, 9, '9:9', DATEADD('DAY', -7, CURRENT_DATE), DATEADD('DAY', -4, CURRENT_DATE), 'ACTIVE', NULL);

-- H2 не продвигает identity при явных id: без сдвига первая новая запись упала бы на дубликате ключа
ALTER TABLE hotels ALTER COLUMN id RESTART WITH 100;
ALTER TABLE rooms ALTER COLUMN id RESTART WITH 100;
ALTER TABLE room_reservations ALTER COLUMN id RESTART WITH 100;
