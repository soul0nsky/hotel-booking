-- Демо-данные Booking (docs/database.md §«Демо-данные»). Подключаются только в профиле demo.
-- Пароли: admin / admin12345, user1 / user12345, user2 / user12345 (BCrypt, сила 10).
INSERT INTO users (id, username, password, role) VALUES
    (1, 'admin', '$2a$10$TXufdRh.pWl0m1NNoljxcOTGtU.M2qNFf/YqyoJ9QrwwXJuv.DIdC', 'ADMIN'),
    (2, 'user1', '$2a$10$PEu8S89oXBStEheCBUZwTe/pldwG2xy.2XOIQ6n2/aDH4JtCo9y.u', 'USER'),
    (3, 'user2', '$2a$10$0I.KbREfAkC.dUqM9Gx8XOVcpoTpa3gNN9QtUKlwMuBZPhllLBHX2', 'USER');

-- Даты относительно дня запуска; строки совпадают с room_reservations в Hotel.
INSERT INTO bookings (id, user_id, room_id, start_date, end_date, status, request_id, hotel_released) VALUES
    (1, 2, 1, DATEADD('DAY', -20, CURRENT_DATE), DATEADD('DAY', -17, CURRENT_DATE), 'CONFIRMED', '00000000-0000-0000-0000-000000000001', FALSE),
    (2, 2, 1, DATEADD('DAY', 10, CURRENT_DATE), DATEADD('DAY', 13, CURRENT_DATE), 'CONFIRMED', '00000000-0000-0000-0000-000000000002', FALSE),
    (3, 3, 2, DATEADD('DAY', -10, CURRENT_DATE), DATEADD('DAY', -8, CURRENT_DATE), 'CONFIRMED', '00000000-0000-0000-0000-000000000003', FALSE),
    (4, 3, 5, DATEADD('DAY', -15, CURRENT_DATE), DATEADD('DAY', -12, CURRENT_DATE), 'CONFIRMED', '00000000-0000-0000-0000-000000000004', FALSE),
    (5, 2, 5, DATEADD('DAY', -5, CURRENT_DATE), DATEADD('DAY', -3, CURRENT_DATE), 'CONFIRMED', '00000000-0000-0000-0000-000000000005', FALSE),
    (6, 3, 5, DATEADD('DAY', 3, CURRENT_DATE), DATEADD('DAY', 6, CURRENT_DATE), 'CONFIRMED', '00000000-0000-0000-0000-000000000006', FALSE),
    (7, 2, 6, DATEADD('DAY', 20, CURRENT_DATE), DATEADD('DAY', 22, CURRENT_DATE), 'CONFIRMED', '00000000-0000-0000-0000-000000000007', FALSE),
    (8, 3, 3, DATEADD('DAY', 5, CURRENT_DATE), DATEADD('DAY', 7, CURRENT_DATE), 'CANCELLED', '00000000-0000-0000-0000-000000000008', TRUE),
    (9, 2, 9, DATEADD('DAY', -7, CURRENT_DATE), DATEADD('DAY', -4, CURRENT_DATE), 'CONFIRMED', '00000000-0000-0000-0000-000000000009', FALSE);

-- H2 не продвигает identity при явных id: без сдвига первая новая запись упала бы на дубликате ключа.
ALTER TABLE users ALTER COLUMN id RESTART WITH 100;
ALTER TABLE bookings ALTER COLUMN id RESTART WITH 100;
