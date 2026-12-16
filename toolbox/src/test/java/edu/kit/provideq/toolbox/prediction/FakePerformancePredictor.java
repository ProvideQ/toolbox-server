package edu.kit.provideq.toolbox.prediction;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import reactor.core.publisher.Mono;

/**
 * A predictor the tests control: which models it serves, how it answers, what it was sent.
 */
class FakePerformancePredictor implements PerformancePredictor {
  final List<PredictorModelInfo> models = new CopyOnWriteArrayList<>();
  final List<PredictorRequest> requests = new CopyOnWriteArrayList<>();
  final List<FeedbackRecord> feedback = new CopyOnWriteArrayList<>();
  volatile Function<PredictorRequest, Mono<PredictorResponse>> answer =
      request -> Mono.error(new IllegalStateException("no answer configured"));
  volatile boolean reachable = true;

  @Override
  public Mono<List<PredictorModelInfo>> listModels() {
    return reachable
        ? Mono.just(new ArrayList<>(models))
        : Mono.error(new IllegalStateException("unreachable"));
  }

  @Override
  public Mono<PredictorResponse> predict(PredictorRequest request) {
    requests.add(request);
    return answer.apply(request);
  }

  @Override
  public Mono<Void> submitFeedback(FeedbackRecord feedbackRecord) {
    feedback.add(feedbackRecord);
    return Mono.empty();
  }
}
