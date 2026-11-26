package edu.kit.provideq.toolbox.prediction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import edu.kit.provideq.formats.core.FormattedValue;
import edu.kit.provideq.formats.lp.QuboFamily;
import edu.kit.provideq.formats.lp.QuboSolutionFamily;
import edu.kit.provideq.formats.lp.formats.LPFormat;
import edu.kit.provideq.toolbox.formats.FormatsConfiguration;
import edu.kit.provideq.toolbox.meta.Problem;
import edu.kit.provideq.toolbox.meta.ProblemSolver;
import edu.kit.provideq.toolbox.meta.ProblemState;
import edu.kit.provideq.toolbox.meta.Solution;
import edu.kit.provideq.toolbox.meta.SolutionStatus;
import edu.kit.provideq.toolbox.solvers.qubo.QuboConfiguration;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FeedbackObserverTest {
  private static final String LP = "Minimize\n obj: [ x1 * x2 ] / 2\nBinary\nx1 x2\nEnd\n";

  private FakePerformancePredictor predictor;
  private FeedbackObserver<QuboFamily, QuboSolutionFamily> observer;
  private Problem<QuboFamily, QuboSolutionFamily> problem;
  private Solution<QuboSolutionFamily> solution;
  private String expectedInstance;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void solvedQrispProblem() throws Exception {
    predictor = new FakePerformancePredictor();
    predictor.models.add(new PredictorModelInfo(
        "qrisp-qubo-curve", "1.0.0", "QUBO", "QrispQuboSolver", List.of("lp")));
    var properties = new PredictionProperties(
        true, "http://unused", Duration.ofSeconds(1), Duration.ofHours(1), 10, true);
    var capabilities = new PredictionCapabilityRegistry(predictor, properties);
    capabilities.refresh().block();
    var configuration = new FormatsConfiguration();
    var conversionService = configuration.conversionService(configuration.conversionRegistry());
    var predictions = new PredictionService(predictor, capabilities, properties, conversionService);
    observer = new FeedbackObserver<>(predictor, capabilities, predictions);

    ProblemSolver<QuboFamily, QuboSolutionFamily> solver = mock(ProblemSolver.class);
    when(solver.getId()).thenReturn("QrispQuboSolver");
    solution = mock(Solution.class);
    when(solution.getStatus()).thenReturn(SolutionStatus.SOLVED);
    when(solution.getTrace()).thenReturn(List.of(Map.of("step", 1.0, "expected_energy", -2.0)));
    when(solution.getExecutionMilliseconds()).thenReturn(1500L);
    problem = mock(Problem.class);
    when(problem.getType()).thenReturn(QuboConfiguration.QUBO);
    when(problem.getSolver()).thenReturn(Optional.of(solver));
    FormattedValue<?> input = FormattedValue.parse(LP, LPFormat.INSTANCE);
    // The instance is sent as the LP format writes it, which may normalize the text.
    expectedInstance = input.toString();
    when(problem.getInput()).thenReturn(Optional.of(input));
    when(problem.getSolution()).thenReturn(Optional.of(solution));
    when(problem.getSolverSettings()).thenReturn(List.of());
  }

  @Test
  void solvedProblemWithTraceIsReported() {
    observer.onStateChanged(problem, ProblemState.SOLVED);

    assertEquals(1, predictor.feedback.size());
    var sent = predictor.feedback.get(0);
    assertEquals("QrispQuboSolver", sent.solverId());
    assertEquals("lp", sent.inputFormat());
    assertEquals(expectedInstance, sent.instance());
    assertEquals(1500L, sent.wallRuntimeMs());
  }

  @Test
  void otherStatesAndTracelessSolvesAreNotReported() {
    observer.onStateChanged(problem, ProblemState.SOLVING);
    when(solution.getTrace()).thenReturn(List.of());
    observer.onStateChanged(problem, ProblemState.SOLVED);

    assertTrue(predictor.feedback.isEmpty());
  }

  @Test
  void failedSolvesAreNotReported() {
    when(solution.getStatus()).thenReturn(SolutionStatus.ERROR);
    observer.onStateChanged(problem, ProblemState.SOLVED);

    assertTrue(predictor.feedback.isEmpty());
  }
}
