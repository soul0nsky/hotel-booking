package ru.mifi.hotelbooking.gateway.filter;

import io.micrometer.observation.Observation;
import io.micrometer.observation.contextpropagation.ObservationThreadLocalAccessor;
import java.util.function.Supplier;
import reactor.util.context.ContextView;

final class ObservationScopes {

  private ObservationScopes() {}

  static Observation from(ContextView context) {
    return context.getOrDefault(ObservationThreadLocalAccessor.KEY, null);
  }

  // Открытый scope observation кладёт его span в текущий поток: так работают tracer.currentSpan()
  // и MDC (traceId, spanId), независимо от того, на каком потоке Reactor вызвал колбэк.
  static <T> T run(Observation observation, Supplier<T> action) {
    if (observation == null) {
      return action.get();
    }
    try (Observation.Scope scope = observation.openScope()) {
      return action.get();
    }
  }

  static void runVoid(Observation observation, Runnable action) {
    run(
        observation,
        () -> {
          action.run();
          return null;
        });
  }
}
