package edu.kit.provideq.toolbox.prediction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import edu.kit.provideq.formats.core.FormattedValue;
import edu.kit.provideq.formats.lp.QuboFamily;
import edu.kit.provideq.formats.lp.QuboSolutionFamily;
import edu.kit.provideq.formats.lp.formats.LPFormat;
import edu.kit.provideq.toolbox.formats.FormatsConfiguration;
import edu.kit.provideq.toolbox.meta.Problem;
import edu.kit.provideq.toolbox.meta.ProblemManager;
import edu.kit.provideq.toolbox.meta.ProblemSolver;
import edu.kit.provideq.toolbox.solvers.qubo.QuboConfiguration;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;

class PredictionServiceTest {
  private static final String LP = "Minimize\n obj: [ x1 * x2 ] / 2\nBinary\nx1 x2\nEnd\n";
  private static final String QRISP = "QrispQuboSolver";

  private final FakePerformancePredictor predictor = new FakePerformancePredictor();
  private PredictionCapabilityRegistry capabilities;
  private PredictionService service;
  private ProblemManager<QuboFamily, QuboSolutionFamily> manager;
  private Problem<QuboFamily, QuboSolutionFamily> problem;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void createQuboProblem() throws Exception {
    var properties = new PredictionProperties(
        true, "http://unused", Duration.ofSeconds(1), Duration.ofHours(1), 10, false);
    capabilities = new PredictionCapabilityRegistry(predictor, properties);
    var configuration = new FormatsConfiguration();
    var conversionService = configuration.conversionService(configuration.conversionRegistry());
    service = new PredictionService(predictor, capabilities, properties, conversionService);

    manager = mock(ProblemManager.class);
    when(manager.getType()).thenReturn(QuboConfiguration.QUBO);
    when(manager.findSolverById(any())).thenReturn(Optional.of(mock(ProblemSolver.class)));
    problem = mock(Problem.class);
    FormattedValue<?> input = FormattedValue.parse(LP, LPFormat.INSTANCE);
    when(problem.getInput()).thenReturn(Optional.of(input));
  }

  private void serveModel(String solverId, String... inputFormats) {
    predictor.models.add(new PredictorModelInfo(
        solverId + "-curve", "1.0.0", "QUBO", solverId, List.of(inputFormats)));
    capabilities.refresh().block();
  }

  @Test
  void simultaneousRequestsStartOnePrediction() throws Exception {
    serveModel(QRISP, "lp");
    predictor.answer = request -> Mono.never();
    int clients = 16;
    var start = new CountDownLatch(1);

    try (var executor = Executors.newFixedThreadPool(clients)) {
      var requests = new ArrayList<Future<List<SolverPredictionDto>>>();
      for (int client = 0; client < clients; client++) {
        requests.add(executor.submit(() -> {
          start.await();
          return service.request(manager, problem, List.of(QRISP));
        }));
      }
      start.countDown();
      for (var request : requests) {
        assertEquals(PredictionStatus.PENDING, request.get().getFirst().status());
      }
    }

    assertEquals(1, predictor.requests.size());
  }

  @Test
  void everyModelGetsTheInputInItsOwnFormat() {
    serveModel("GamsQuboSolver", "npy");
    serveModel("QiskitQuboSolver", "npy", "lp");
    serveModel(QRISP, "lp");
    predictor.answer = request -> Mono.never();

    var predictions = service.request(
        manager, problem, List.of("GamsQuboSolver", "QiskitQuboSolver", QRISP));

    assertEquals(
        List.of(PredictionStatus.FAILED, PredictionStatus.PENDING, PredictionStatus.PENDING),
        predictions.stream().map(SolverPredictionDto::status).toList());
    // both models that can read LP text are asked in one request
    assertEquals(1, predictor.requests.size());
    assertEquals("lp", predictor.requests.getFirst().inputFormat());
    assertEquals(List.of("QiskitQuboSolver", QRISP), predictor.requests.getFirst().solverIds());
  }
}
