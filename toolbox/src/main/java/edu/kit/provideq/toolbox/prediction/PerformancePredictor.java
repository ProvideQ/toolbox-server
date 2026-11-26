package edu.kit.provideq.toolbox.prediction;

import java.util.List;
import reactor.core.publisher.Mono;

/**
 * Port to whatever computes performance predictions. The toolbox depends only on this
 * interface, so the prediction service can be deployed, replaced or left out independently.
 *
 * <p>Implementations must not throw: an unreachable or failing predictor is reported through
 * the returned {@link Mono}'s error, and the caller turns that into
 * {@link PredictionStatus#UNAVAILABLE}.
 */
public interface PerformancePredictor {
  /**
   * The models the predictor currently serves.
   */
  Mono<List<PredictorModelInfo>> listModels();

  /**
   * Predictions for one instance and the requested solvers.
   */
  Mono<PredictorResponse> predict(PredictorRequest request);

  /**
   * Records what a solver actually did. Fire-and-forget for the caller.
   */
  Mono<Void> submitFeedback(FeedbackRecord feedback);
}
