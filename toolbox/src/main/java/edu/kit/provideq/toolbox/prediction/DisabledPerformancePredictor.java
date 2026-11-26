package edu.kit.provideq.toolbox.prediction;

import java.util.List;
import reactor.core.publisher.Mono;

/**
 * Used when prediction is switched off ({@code provideq.prediction.enabled=false}): serves no
 * models, so every solver is reported as {@link PredictionStatus#UNSUPPORTED}.
 */
public class DisabledPerformancePredictor implements PerformancePredictor {
  @Override
  public Mono<List<PredictorModelInfo>> listModels() {
    return Mono.just(List.of());
  }

  @Override
  public Mono<PredictorResponse> predict(PredictorRequest request) {
    return Mono.error(new IllegalStateException("Performance prediction is disabled"));
  }

  @Override
  public Mono<Void> submitFeedback(FeedbackRecord feedback) {
    return Mono.empty();
  }
}
