package edu.kit.provideq.toolbox.prediction;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Knows which solvers have a model, by asking the prediction service periodically. Which
 * models exist is decided by the bundles the service loads, so adding a model needs no toolbox
 * change.
 */
@Component
public class PredictionCapabilityRegistry {
  private static final Logger LOGGER = LoggerFactory.getLogger(PredictionCapabilityRegistry.class);

  private final PerformancePredictor predictor;
  private final PredictionProperties properties;
  private volatile Map<String, Map<String, PredictorModelInfo>> modelsByProblemType = Map.of();
  private volatile boolean reachable;
  private Disposable refresher;

  /**
   * Creates the registry; it starts refreshing once the application context is up.
   */
  public PredictionCapabilityRegistry(
      PerformancePredictor predictor,
      PredictionProperties properties
  ) {
    this.predictor = predictor;
    this.properties = properties;
    // Without a service there is nothing to be unreachable; every solver is unsupported.
    this.reachable = !properties.enabled();
  }

  @PostConstruct
  void startRefreshing() {
    if (!properties.enabled()) {
      return;
    }
    refresher = Flux.interval(Duration.ZERO, properties.capabilityRefresh())
        .concatMap(tick -> refresh())
        .subscribe();
  }

  @PreDestroy
  void stopRefreshing() {
    if (refresher != null) {
      refresher.dispose();
    }
  }

  /**
   * Re-reads the served models. A failure keeps the last known models but marks the service
   * unreachable, so callers report {@link PredictionStatus#UNAVAILABLE} rather than guessing.
   */
  public Mono<Void> refresh() {
    return predictor.listModels()
        .doOnNext(this::update)
        .doOnError(error -> {
          if (reachable) {
            LOGGER.warn("Prediction service unreachable: {}", error.getMessage());
          }
          reachable = false;
        })
        .onErrorResume(error -> Mono.empty())
        .then();
  }

  private void update(List<PredictorModelInfo> models) {
    var updated = new HashMap<String, Map<String, PredictorModelInfo>>();
    for (var model : models) {
      if (model.inputFormats() == null || model.inputFormats().isEmpty()) {
        LOGGER.warn("Ignoring the model {}: it names no input format", model.modelId());
        continue;
      }
      updated.computeIfAbsent(model.problemType(), type -> new HashMap<>())
          .put(model.solverId(), model);
    }
    if (!reachable || !updated.equals(modelsByProblemType)) {
      LOGGER.info("Prediction service serves {} models", models.size());
    }
    modelsByProblemType = Collections.unmodifiableMap(updated);
    reachable = true;
  }

  /**
   * Whether the last attempt to reach the prediction service succeeded.
   */
  public boolean isReachable() {
    return reachable;
  }

  /**
   * The model for a solver of a problem type, if the service serves one.
   */
  public Optional<PredictorModelInfo> find(String problemTypeId, String solverId) {
    return Optional.ofNullable(modelsByProblemType.getOrDefault(problemTypeId, Map.of())
        .get(solverId));
  }

  /**
   * Every model served for a problem type, by solver id.
   */
  public Map<String, PredictorModelInfo> forProblemType(String problemTypeId) {
    return modelsByProblemType.getOrDefault(problemTypeId, Map.of());
  }
}
