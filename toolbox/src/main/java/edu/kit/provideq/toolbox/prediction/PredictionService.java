package edu.kit.provideq.toolbox.prediction;

import edu.kit.provideq.formats.core.Format;
import edu.kit.provideq.formats.core.FormattedValue;
import edu.kit.provideq.formats.core.converters.ConversionService;
import edu.kit.provideq.formats.core.exceptions.FormatException;
import edu.kit.provideq.formats.core.families.FormatFamily;
import edu.kit.provideq.toolbox.meta.Problem;
import edu.kit.provideq.toolbox.meta.ProblemManager;
import edu.kit.provideq.toolbox.meta.ProblemSolver;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Computes and remembers performance predictions per problem instance.
 *
 * <p>Predictions are keyed by the instance's content and the models that made them, not by
 * problem id: the same sub-problem appearing twice in a tree is predicted once, and changing a
 * problem's input or a model's version simply leads to a different key. Requests are
 * asynchronous; {@link #request} answers at once with {@link PredictionStatus#PENDING} and
 * {@link #current} reports the results as they arrive.
 *
 * <p>Instances are sent to the service as text in the input format its models declare (e.g.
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
  private final Map<String, Map<String, SolverPredictionDto>> resultsByInstance;

  /**
   * Creates the service with an in-memory cache of {@code cacheSize} instances.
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
    int cacheSize = properties.cacheSize();
    this.resultsByInstance = Collections.synchronizedMap(
        new LinkedHashMap<>(16, 0.75f, true) {
          @Override
          protected boolean removeEldestEntry(
              Map.Entry<String, Map<String, SolverPredictionDto>> eldest) {
            return size() > cacheSize;
          }
        });
  }

  /**
   * Starts predictions for the given solvers of a problem (all of its type's solvers when
   * {@code solverIds} is empty) and returns their current state.
   *
   * @throws IllegalArgumentException if the problem has no input yet, the input cannot be
   *     expressed in the models' input format, or a solver id is unknown.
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
    var format = instanceFormatOf(typeId);
    if (format.isEmpty()) {
      // No model for any solver of this type: nothing to predict or to cache.
      return solvers.stream().map(this::withoutModel).toList();
    }
    String instance = serialize(input, format.get())
        .orElseThrow(() -> new IllegalArgumentException(
            "The problem's input cannot be expressed as " + format.get()));
    var results = resultsByInstance.computeIfAbsent(
        cacheKey(typeId, instance), key -> new ConcurrentHashMap<>());

    var toPredict = new ArrayList<String>();
    for (String solverId : solvers) {
      var existing = results.get(solverId);
      boolean settled = existing != null
          && (existing.status() == PredictionStatus.PENDING || existing.status().isCacheable());
      if (settled) {
        continue;
      }
      var model = capabilities.find(typeId, solverId);
      if (model.isPresent()) {
        results.put(solverId, SolverPredictionDto.withStatus(
            solverId, PredictionStatus.PENDING, null));
        toPredict.add(solverId);
      } else {
        results.put(solverId, withoutModel(solverId));
      }
    }

    if (!toPredict.isEmpty()) {
      startPrediction(typeId, format.get(), instance, toPredict, results);
    }
    return solvers.stream().map(results::get).toList();
  }

  /**
   * The state of every solver's prediction for the problem's current input.
   */
  public <InT extends FormatFamily, OutT extends FormatFamily> List<SolverPredictionDto> current(
      ProblemManager<InT, OutT> manager,
      Problem<InT, OutT> problem
  ) {
    String typeId = manager.getType().getId();
    Map<String, SolverPredictionDto> results = problem.getInput()
        .flatMap(input -> instanceFormatOf(typeId).flatMap(format -> serialize(input, format)))
        .map(instance -> resultsByInstance.get(cacheKey(typeId, instance)))
        .orElse(Map.of());
    var known = results == null ? Map.<String, SolverPredictionDto>of() : results;

    return solverIdsOf(manager).stream()
        .map(solverId -> {
          var result = known.get(solverId);
          if (result != null) {
            return result;
          }
          return capabilities.find(typeId, solverId).isPresent()
              ? SolverPredictionDto.withStatus(solverId, PredictionStatus.NOT_REQUESTED, null)
              : withoutModel(solverId);
        })
        .toList();
  }

  /**
   * The prediction a user could have seen for a solver on an instance, if one was made.
   */
  public Optional<SolverPredictionDto> shownPrediction(
      String problemTypeId,
      String instance,
      String solverId
  ) {
    var results = resultsByInstance.get(cacheKey(problemTypeId, instance));
    return Optional.ofNullable(results)
        .map(found -> found.get(solverId))
        .filter(result -> result.status() == PredictionStatus.AVAILABLE
            || result.status() == PredictionStatus.OUT_OF_DOMAIN);
  }

  private void startPrediction(
      String typeId,
      String inputFormat,
      String instance,
      List<String> solverIds,
      Map<String, SolverPredictionDto> results
  ) {
    predictor.predict(new PredictorRequest(typeId, inputFormat, instance, solverIds))
        .switchIfEmpty(Mono.error(() -> new IllegalStateException("The answer was empty")))
        .subscribe(
            response -> {
              for (var result : response.results()) {
                if (solverIds.contains(result.solverId())) {
                  results.put(result.solverId(), result);
                }
              }
              for (String solverId : solverIds) {
                if (results.get(solverId).status() == PredictionStatus.PENDING) {
                  results.put(solverId, SolverPredictionDto.withStatus(
                      solverId, PredictionStatus.FAILED, "The prediction service did not answer"
                          + " for this solver"));
                }
              }
            },
            error -> {
              LOGGER.warn("Prediction for {} failed: {}", typeId, error.toString());
              for (String solverId : solverIds) {
                results.put(solverId, SolverPredictionDto.withStatus(
                    solverId, PredictionStatus.UNAVAILABLE,
                    "The prediction service could not be reached"));
              }
            });
  }

  private SolverPredictionDto withoutModel(String solverId) {
    return capabilities.isReachable()
        ? SolverPredictionDto.withStatus(solverId, PredictionStatus.UNSUPPORTED,
            "No performance model for this solver")
        : SolverPredictionDto.withStatus(solverId, PredictionStatus.UNAVAILABLE,
            "The prediction service could not be reached");
  }

  private String cacheKey(String typeId, String instance) {
    // The models are part of the key: a new model version must not be answered from the cache.
    var models = capabilities.forProblemType(typeId).values().stream()
        .map(model -> model.solverId() + "=" + model.modelId() + "@" + model.version())
        .sorted()
        .toList();
    return typeId + "|" + sha256(instance) + "|" + String.join(",", models);
  }

  /**
   * The format instances of a problem type are sent in. Every model of a type reads the same
   * instance, so this is the first input format its models declare; empty without a model.
   */
  private Optional<String> instanceFormatOf(String typeId) {
    return capabilities.forProblemType(typeId).values().stream()
        .sorted(Comparator.comparing(PredictorModelInfo::solverId))
        .findFirst()
        .map(model -> model.inputFormats().get(0));
  }

  /**
   * The input serialized in the named format, converting it if needed. Empty if the format is
   * unknown to the format library or the input cannot be converted into it.
   */
  Optional<String> serialize(FormattedValue<?> input, String formatName) {
    Format<?> format = conversionService.getRegistry().getFormat(formatName);
    if (format == null) {
      LOGGER.warn("The prediction service asks for the unknown input format {}", formatName);
      return Optional.empty();
    }
    try {
      return Optional.of(serializeAs(input, format));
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

  static String sha256(String text) {
    try {
      var digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is not available", e);
    }
  }
}
