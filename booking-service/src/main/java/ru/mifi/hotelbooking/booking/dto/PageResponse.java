package ru.mifi.hotelbooking.booking.dto;

import java.util.List;
import org.springframework.data.domain.Page;

/** Страница списка; вместо сериализованного {@code PageImpl}, чей JSON не стабилен. */
public record PageResponse<T>(
    List<T> content, int page, int size, long totalElements, int totalPages) {

  public static <T> PageResponse<T> from(Page<T> page) {
    return new PageResponse<>(
        page.getContent(),
        page.getNumber(),
        page.getSize(),
        page.getTotalElements(),
        page.getTotalPages());
  }
}
