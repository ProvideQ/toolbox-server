package edu.kit.provideq.toolbox.prediction;

import java.time.Duration;
import java.util.List;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

/**
 * Talks to the prediction service (ProvideQ/benchmarking-and-performance-prediction,
 * {@code src/bench/serving}) over its versioned HTTP API. Every call is bounded by a timeout, so
 * a slow or hanging service never holds a toolbox thread.
 */
public class HttpPerformancePredictor implements PerformancePredictor {
  private static final Duration METADATA_TIMEOUT = Duration.ofSeconds(10);

  private final WebClient client;
  private final Duration predictionTimeout;

  /**
   * Creates a predictor client for the service at {@code baseUrl}.
   *
   * @param builder Spring's shared WebClient builder, carrying the application's codecs.
   * @param baseUrl the service's root, e.g. {@code http://provideq-predictor:8090}.
   * @param predictionTimeout how long a prediction, including feature extraction, may take.
   */
  public HttpPerformancePredictor(
      WebClient.Builder builder,
      String baseUrl,
      Duration predictionTimeout
  ) {
    this.client = builder.baseUrl(baseUrl).build();
    this.predictionTimeout = predictionTimeout;
  }

  @Override
  public Mono<List<PredictorModelInfo>> listModels() {
    return client.get()
        .uri("/v1/models")
        .accept(MediaType.APPLICATION_JSON)
        .retrieve()
        .bodyToMono(new ParameterizedTypeReference<List<PredictorModelInfo>>() {
        })
        .timeout(METADATA_TIMEOUT);
  }

  @Override
  public Mono<PredictorResponse> predict(PredictorRequest request) {
    return client.post()
        .uri("/v1/predictions")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(request)
        .retrieve()
        .bodyToMono(PredictorResponse.class)
        .timeout(predictionTimeout);
  }

  @Override
  public Mono<Void> submitFeedback(FeedbackRecord feedback) {
    return client.post()
        .uri("/v1/feedback")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(feedback)
        .retrieve()
        .toBodilessEntity()
        .timeout(METADATA_TIMEOUT)
        .then();
  }
}
