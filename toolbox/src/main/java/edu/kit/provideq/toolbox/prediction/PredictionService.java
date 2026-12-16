package edu.kit.provideq.toolbox.prediction;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Caffeine;
import edu.kit.provideq.formats.core.Format;
import edu.kit.provideq.formats.core.FormattedValue;
import edu.kit.provideq.formats.core.converters.ConversionService;
import edu.kit.provideq.formats.core.exceptions.FormatException;
import edu.kit.provideq.formats.core.families.FormatFamily;
import edu.kit.provideq.toolbox.meta.Problem;
import edu.kit.provideq.toolbox.meta.ProblemManager;
import edu.kit.provideq.toolbox.meta.ProblemSolver;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Computes and remembers performance predictions per problem instance.
 *
 * <p>Predictions are keyed by the instance's content and the model that made them, not by
 * problem id: the same sub-problem appearing twice in a tree is predicted once, and changing a
 * problem's input or a model's version simply leads to a different key. Requests are
 * asynchronous; {@link #request} answers at once with {@link PredictionStatus#PENDING} and
 * {@link #current} reports the results as they arrive.
 *
 * <p>Instances are sent to the service as text in an input format the model declares (e.g.
 * {@code lp} for QUBO), converted from the problem's input through the format library.
 *
 * <p>Nothing here can fail a solve: every predictor error becomes a status.
 */
@Service
public class PredictionService {
  private static final Logger LOGGER = LoggerFactory.getLogger(PredictionService.class);

  private final PerformancePredictor predictor;
  private final PredictionCapabilityRegistry capabilities;
  private final ConversionService conversionService;
  private final AsyncCache<PredictionKey, SolverPredictionDto> predictions;

  private record PredictionKey(PredictorModelInfo model, String instanceHash) {
  }

  /**
   * Creates the service with an in-memory cache of {@code cacheSize} predictions.
   */
  public PredictionService(
      PerformancePredictor predictor,
      PredictionCapabilityRegistry capabilities,
      PredictionProperties properties,
      ConversionService conversionService
  ) {
    this.predictor = predictor;
    this.capabilities = capabilities;
    this.conversionService = conversionService;
    this.predictions = Caffeine.newBuilder().maximumSize(properties.cacheSize()).buildAsync();
  }

  /**
   * Starts predictions for the given solvers of a problem (all of its type's solvers when
   * {@code solverIds} is empty) and returns their current state.
   *
   * @throws IllegalArgumentException if the problem has no input yet or a solver id is unknown.
   */
  public <InT extends FormatFamily, OutT extends FormatFamily> List<SolverPredictionDto> request(
      ProblemManager<InT, OutT> manager,
      Problem<InT, OutT> problem,
      List<String> solverIds
  ) {
    var input = problem.getInput()
        .orElseThrow(() -> new IllegalArgumentException("Predictions need the problem's input"));
    List<String> solvers = solverIds.isEmpty() ? solverIdsOf(manager) : solverIds;
    for (String solverId : solvers) {
      if (manager.findSolverById(solverId).isEmpty()) {
        throw new IllegalArgumentException("Unknown solver: " + solverId);
      }
    }

    String typeId = manager.getType().getId();
    // Models that read the same instance are asked in one request
    var modelsByInstance = new HashMap<PredictionInstance, List<PredictorModelInfo>>();
    for (String solverId : solvers) {
      capabilities.find(typeId, solverId).ifPresent(model ->
          instanceFor(model, input).ifPresent(instance ->
              modelsByInstance.computeIfAbsent(instance, _ -> new ArrayList<>()).add(model)));
    }
    modelsByInstance.forEach(this::startPredictions);
    return solvers.stream()
        .map(solverId -> stateOf(typeId, solverId, problem.getInput()))
        .toList();
  }

  /**
   * The state of every solver's prediction for the problem's current input.
   */
  public <InT extends FormatFamily, OutT extends FormatFamily> List<SolverPredictionDto> current(
      ProblemManager<InT, OutT> manager,
      Problem<InT, OutT> problem
  ) {
    String typeId = manager.getType().getId();
    return solverIdsOf(manager).stream()
        .map(solverId -> stateOf(typeId, solverId, problem.getInput()))
        .toList();
  }

  /**
   * The prediction a user could have seen for a model's solver on an instance, if one was made.
   */
  public Optional<SolverPredictionDto> shownPrediction(
      PredictorModelInfo model,
      PredictionInstance instance
  ) {
    return find(new PredictionKey(model, instance.hash()))
        .filter(result -> result.status() == PredictionStatus.AVAILABLE
            || result.status() == PredictionStatus.OUT_OF_DOMAIN);
  }

  /**
   * Starts the predictions that are neither known nor running yet. The cache claims all missing
   * keys at once, so simultaneous requests never compute the same prediction twice.
   */
  private void startPredictions(PredictionInstance instance, List<PredictorModelInfo> models) {
    String instanceHash = instance.hash();
    var keys = models.stream().map(model -> new PredictionKey(model, instanceHash)).toList();
    keys.forEach(this::forgetFailure);
    predictions.getAll(keys, (missingKeys, _) -> predict(instance, missingKeys).toFuture());
  }

  /**
   * Failures are kept so that {@link #current} can report them, until they are requested again.
   */
  private void forgetFailure(PredictionKey key) {
    var prediction = predictions.getIfPresent(key);
    if (prediction != null && prediction.isDone() && !prediction.join().status().isCacheable()) {
      predictions.asMap().remove(key, prediction);
    }
  }

  private Mono<Map<PredictionKey, SolverPredictionDto>> predict(
      PredictionInstance instance,
      Set<? extends PredictionKey> keys
  ) {
    // all keys belong to one problem type, as they come from one problem
    String typeId = keys.iterator().next().model().problemType();
    var solverIds = keys.stream().map(key -> key.model().solverId()).sorted().toList();
    return predictor
        .predict(new PredictorRequest(typeId, instance.inputFormat(), instance.text(), solverIds))
        .switchIfEmpty(Mono.error(() -> new IllegalStateException("The answer was empty")))
        .map(response -> resultsByKey(keys, response))
        .onErrorResume(error -> {
          LOGGER.warn("Prediction for {} failed: {}", typeId, error.toString());
          return Mono.just(withStatus(keys, PredictionStatus.UNAVAILABLE,
              "The prediction service could not be reached"));
        });
  }

  private static Map<PredictionKey, SolverPredictionDto> resultsByKey(
      Set<? extends PredictionKey> keys,
      PredictorResponse response
  ) {
    var results = withStatus(keys, PredictionStatus.FAILED,
        "The prediction service did not answer for this solver");
    for (var key : keys) {
      response.results().stream()
          .filter(result -> result.solverId().equals(key.model().solverId()))
          .findFirst()
          .ifPresent(result -> results.put(key, result));
    }
    return results;
  }

  private static Map<PredictionKey, SolverPredictionDto> withStatus(
      Set<? extends PredictionKey> keys,
      PredictionStatus status,
      String message
  ) {
    return keys.stream().collect(Collectors.toMap(
        Function.identity(),
        key -> SolverPredictionDto.withStatus(key.model().solverId(), status, message)));
  }

  private SolverPredictionDto stateOf(
      String typeId,
      String solverId,
      Optional<FormattedValue<?>> input
  ) {
    var model = capabilities.find(typeId, solverId);
    if (model.isEmpty()) {
      return withoutModel(solverId);
    }
    var notRequested = SolverPredictionDto.withStatus(
        solverId, PredictionStatus.NOT_REQUESTED, null);
    if (input.isEmpty()) {
      return notRequested;
    }
    var instance = instanceFor(model.get(), input.get());
    if (instance.isEmpty()) {
      return SolverPredictionDto.withStatus(solverId, PredictionStatus.FAILED,
          "The problem's input cannot be converted into a format the model reads: "
              + String.join(", ", model.get().inputFormats()));
    }
    return find(new PredictionKey(model.get(), instance.get().hash())).orElse(notRequested);
  }

  /**
   * The finished or pending prediction for a key, empty if it was never requested.
   */
  private Optional<SolverPredictionDto> find(PredictionKey key) {
    return Optional.ofNullable(predictions.getIfPresent(key))
        .map(prediction -> prediction.getNow(SolverPredictionDto.withStatus(
            key.model().solverId(), PredictionStatus.PENDING, null)));
  }

  private SolverPredictionDto withoutModel(String solverId) {
    return capabilities.isReachable()
        ? SolverPredictionDto.withStatus(solverId, PredictionStatus.UNSUPPORTED,
            "No performance model for this solver")
        : SolverPredictionDto.withStatus(solverId, PredictionStatus.UNAVAILABLE,
            "The prediction service could not be reached");
  }

  /**
   * The input in the first format the model declares that it can be converted into, empty if
   * there is none.
   */
  Optional<PredictionInstance> instanceFor(PredictorModelInfo model, FormattedValue<?> input) {
    return model.inputFormats().stream()
        .flatMap(formatName -> serialize(input, formatName).stream())
        .findFirst();
  }

  /**
   * The input serialized in the named format, converting it if needed. Empty if the format is
   * unknown to the format library or the input cannot be converted into it.
   */
  private Optional<PredictionInstance> serialize(FormattedValue<?> input, String formatName) {
    Format<?> format = conversionService.getRegistry().getFormat(formatName);
    if (format == null) {
      LOGGER.debug("The prediction service asks for the unknown input format {}", formatName);
      return Optional.empty();
    }
    try {
      return Optional.of(new PredictionInstance(formatName, serializeAs(input, format)));
    } catch (FormatException | RuntimeException e) {
      LOGGER.debug("Could not express {} input as {}: {}",
          input.getFormat().getName(), formatName, e.getMessage());
      return Optional.empty();
    }
  }

  private <T> String serializeAs(FormattedValue<?> input, Format<T> format)
      throws FormatException {
    return format.serializeToString(input.as(format, conversionService));
  }

  private static <InT extends FormatFamily, OutT extends FormatFamily> List<String> solverIdsOf(
      ProblemManager<InT, OutT> manager
  ) {
    return manager.getSolvers().stream()
        .map(ProblemSolver::getId)
        .sorted(Comparator.naturalOrder())
        .toList();
  }
}
