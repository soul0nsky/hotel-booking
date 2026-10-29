package ru.mifi.hotelbooking.gateway.filter;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Закрывает INTERNAL-эндпойнты Hotel (ADR-003): снаружи пути не существует, ответ 404.
 *
 * <p>Глобальный фильтр выполняется для любого запроса, нашедшего маршрут, поэтому проксирование без
 * прохождения блока невозможно. Путь сравнивается после нормализации, а не по шаблону маршрута:
 * иначе {@code /release/}, {@code //} и регистр обходят блок. 404 бросается исключением, чтобы тело
 * ({@code ErrorDto}) формировал тот же обработчик, что и для пути без маршрута.
 */
@Component
public class InternalPathBlockFilter implements GlobalFilter, Ordered {

  // Повторяет INTERNAL_PATHS Hotel: общего кода нет (ADR-006), новое действие вносится в оба списка
  private static final List<String> BLOCKED_ACTIONS = List.of("release", "confirm-availability");

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    if (isInternalPath(exchange.getRequest().getURI().getRawPath())) {
      return Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    return chain.filter(exchange);
  }

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE;
  }

  /**
   * Истина, если путь после нормализации имеет вид /api/rooms/{id}/(release|confirm-availability),
   * а также если путь нельзя декодировать: блок безопасности отказывает, а не пропускает.
   */
  static boolean isInternalPath(String rawPath) {
    Optional<List<String>> normalized = normalize(rawPath);
    if (normalized.isEmpty()) {
      return true;
    }
    List<String> segments = normalized.get();
    return segments.size() == 4
        && segments.get(0).equals("api")
        && segments.get(1).equals("rooms")
        && BLOCKED_ACTIONS.contains(segments.get(3));
  }

  private static Optional<List<String>> normalize(String rawPath) {
    String decoded;
    try {
      decoded = URLDecoder.decode(rawPath.replace("+", "%2B"), StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
    Deque<String> result = new ArrayDeque<>();
    for (String segment : decoded.split("/")) {
      String clean = stripPathParameters(segment).toLowerCase(Locale.ROOT);
      if (clean.isEmpty() || clean.equals(".")) {
        continue;
      }
      if (clean.equals("..")) {
        result.pollLast();
      } else {
        result.addLast(clean);
      }
    }
    return Optional.of(List.copyOf(result));
  }

  private static String stripPathParameters(String segment) {
    int semicolon = segment.indexOf(';');
    return semicolon < 0 ? segment : segment.substring(0, semicolon);
  }
}
