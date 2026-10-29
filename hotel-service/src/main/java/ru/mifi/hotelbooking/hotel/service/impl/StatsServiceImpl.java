package ru.mifi.hotelbooking.hotel.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.mifi.hotelbooking.hotel.dto.HotelOccupancy;
import ru.mifi.hotelbooking.hotel.dto.HotelStatsResponse;
import ru.mifi.hotelbooking.hotel.dto.OverallStatsResponse;
import ru.mifi.hotelbooking.hotel.dto.RoomRef;
import ru.mifi.hotelbooking.hotel.dto.RoomStats;
import ru.mifi.hotelbooking.hotel.entity.Hotel;
import ru.mifi.hotelbooking.hotel.exception.BadRequestException;
import ru.mifi.hotelbooking.hotel.exception.NotFoundException;
import ru.mifi.hotelbooking.hotel.repository.HotelOccupancyView;
import ru.mifi.hotelbooking.hotel.repository.HotelRepository;
import ru.mifi.hotelbooking.hotel.repository.RoomOccupancyView;
import ru.mifi.hotelbooking.hotel.repository.RoomRepository;
import ru.mifi.hotelbooking.hotel.service.StatsService;

@Service
@RequiredArgsConstructor
public class StatsServiceImpl implements StatsService {

  static final int DEFAULT_PERIOD_DAYS = 30;
  static final int MAX_PERIOD_DAYS = 366;
  static final int RANK_SIZE = 5;
  private static final int RATE_SCALE = 4;

  private final HotelRepository hotelRepository;
  private final RoomRepository roomRepository;
  private final Clock clock;

  @Override
  @Transactional(readOnly = true)
  public HotelStatsResponse hotelStats(Long hotelId, LocalDate from, LocalDate to) {
    Period period = period(from, to);
    Hotel hotel =
        hotelRepository.findById(hotelId).orElseThrow(() -> NotFoundException.hotel(hotelId));
    List<RoomOccupancyView> rows =
        roomRepository.occupancyByHotel(hotelId, period.from(), period.to());
    long occupied = rows.stream().mapToLong(row -> row.getOccupiedNights().longValue()).sum();
    List<RoomStats> rooms = rows.stream().map(row -> roomStats(row, period.nights())).toList();
    // available — флаг на сейчас, его истории за период нет: в знаменатель загрузки идёт весь фонд,
    // а в простой — только продаваемые номера (ремонт — не простой из-за спроса, как в анти-топе)
    List<RoomRef> idle =
        rows.stream()
            .filter(row -> row.getAvailable() && row.getOccupiedNights().longValue() == 0)
            .map(row -> new RoomRef(row.getRoomId().longValue(), row.getNumber()))
            .toList();
    return new HotelStatsResponse(
        hotel.getId(),
        hotel.getName(),
        period.from(),
        period.to(),
        rows.size(),
        period.nights(),
        occupied,
        rate(occupied, (long) rows.size() * period.nights()),
        rooms,
        idle);
  }

  @Override
  @Transactional(readOnly = true)
  public OverallStatsResponse overallStats(LocalDate from, LocalDate to) {
    Period period = period(from, to);
    List<HotelOccupancyView> rows = hotelRepository.occupancyByHotels(period.from(), period.to());
    long occupied = rows.stream().mapToLong(row -> row.getOccupiedNights().longValue()).sum();
    long rooms = rows.stream().mapToLong(row -> row.getRoomsCount().longValue()).sum();
    List<HotelOccupancy> hotels =
        rows.stream().map(row -> hotelOccupancy(row, period.nights())).toList();
    PageRequest top = PageRequest.of(0, RANK_SIZE);
    return new OverallStatsResponse(
        period.from(),
        period.to(),
        rate(occupied, rooms * period.nights()),
        hotels,
        roomRepository.mostBooked(top),
        roomRepository.leastBooked(top));
  }

  private Period period(LocalDate from, LocalDate to) {
    LocalDate end = to != null ? to : LocalDate.now(clock);
    LocalDate start = from != null ? from : end.minusDays(DEFAULT_PERIOD_DAYS);
    if (!end.isAfter(start)) {
      throw new BadRequestException("to must be after from");
    }
    long nights = ChronoUnit.DAYS.between(start, end);
    if (nights > MAX_PERIOD_DAYS) {
      throw new BadRequestException("Period must not exceed " + MAX_PERIOD_DAYS + " days");
    }
    return new Period(start, end, nights);
  }

  private static RoomStats roomStats(RoomOccupancyView row, long nights) {
    long occupied = row.getOccupiedNights().longValue();
    return new RoomStats(
        row.getRoomId().longValue(),
        row.getNumber(),
        row.getTimesBooked().intValue(),
        occupied,
        rate(occupied, nights));
  }

  private static HotelOccupancy hotelOccupancy(HotelOccupancyView row, long nights) {
    int rooms = row.getRoomsCount().intValue();
    return new HotelOccupancy(
        row.getHotelId().longValue(),
        row.getHotelName(),
        rooms,
        rate(row.getOccupiedNights().longValue(), (long) rooms * nights));
  }

  // отель без номеров — загрузка 0, а не деление на ноль
  private static BigDecimal rate(long occupied, long capacity) {
    if (capacity == 0) {
      return BigDecimal.ZERO.setScale(RATE_SCALE);
    }
    return BigDecimal.valueOf(occupied)
        .divide(BigDecimal.valueOf(capacity), RATE_SCALE, RoundingMode.HALF_UP);
  }

  private record Period(LocalDate from, LocalDate to, long nights) {}
}
