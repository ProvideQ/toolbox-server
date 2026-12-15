package edu.kit.provideq.toolbox.api;

import static edu.kit.provideq.toolbox.solvers.qubo.QuboConfiguration.QUBO;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import edu.kit.provideq.formats.core.FormattedValue;
import edu.kit.provideq.formats.core.converters.ConversionRegistry;
import edu.kit.provideq.formats.lp.QuboFamily;
import edu.kit.provideq.formats.lp.QuboSolutionFamily;
import edu.kit.provideq.toolbox.api.dto.ProblemDto;
import edu.kit.provideq.toolbox.meta.ProblemManagerProvider;
import edu.kit.provideq.toolbox.meta.ProblemSolver;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SpringBootTest
@AutoConfigureWebTestClient
class QuboSolverTest {
  @Autowired
  private WebTestClient client;

  @Autowired
  private ProblemManagerProvider problemManagerProvider;

  @Autowired
  private ConversionRegistry conversionRegistry;

  @BeforeEach
  void beforeEach() {
    this.client = this.client.mutate()
        .responseTimeout(Duration.ofSeconds(300))
        .build();
  }

  @SuppressWarnings("OptionalGetWithoutIsPresent")
  Stream<Arguments> provideArguments() {
    var problemManager = problemManagerProvider.findProblemManagerForType(QUBO).get();

    return ApiTestHelper.getAllArgumentCombinations(problemManager)
        .map(list -> Arguments.of(list.getFirst(), list.get(1)));
  }

  @ParameterizedTest
  @MethodSource("provideArguments")
  void testQuboSolvers(
      ProblemSolver<QuboFamily, QuboSolutionFamily> solver, FormattedValue<?> input) {
    var problemDto = ApiTestHelper.createProblem(client, solver, input, QUBO);
    ApiTestHelper.testSolution(problemDto, problemManagerProvider, conversionRegistry);
  }

  /**
   * Submits a solver's own settings back, as the web UI does.
   */
  @Test
  void acceptsSubmittedSolverSettings() {
    var settings = client.get().uri("/solvers/QUBO/QrispQuboSolver/settings")
        .exchange()
        .expectStatus().isOk()
        .expectBody(Object.class)
        .returnResult()
        .getResponseBody();

    postQubo(Map.of("solverId", "QrispQuboSolver", "solverSettings", settings));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', textBlock = """
      Minimize | - 3 x1 + 2 x2 - x3 + [ 2 x1 * x2 ] / 2 | {x1:1.0,x3:1.0}
      Minimize | - 3 x1 - 2 x2 + [ 6 x1 * x2 ] / 2 | {x1:1.0}
      Maximize | x1 - 3 x2 + [ 2 x1 * x2 ] / 2 | {x1:1.0}
      Minimize | - x1 + x2 - x3 | {x1:1.0,x3:1.0}
      """)
  void gamsFindsTheOptimum(String sense, String objective, String optimum) {
    var problem = postQubo(Map.of(
        "solverId", "GamsQuboSolver",
        "state", "SOLVING",
        "inputFormat", "lp",
        "input", "%s%n obj: %s%nSubject To%nBinary%n x1 x2 x3%nEnd%n".formatted(sense, objective)));

    // the solution lists the variables that are 1
    var solution = problem.getSolution().getSolutionData();
    assertNotNull(solution, problem.getSolution().getDebugData());
    assertEquals(optimum, solution.replaceAll("[\\s\"]", ""));
  }

  @ParameterizedTest
  @ValueSource(strings = {"QiskitQuboSolver", "DwaveQuboSolver"})
  void solvesPurelyLinearObjective(String solverId) {
    var problem = postQubo(Map.of(
        "solverId", solverId,
        "state", "SOLVING",
        "inputFormat", "lp",
        // small coefficients would let the D-Wave annealer miss the optimum now and then
        "input", "Minimize\n obj: - 5 x1 + 5 x2 - 5 x3\nSubject To\nBinary\n x1 x2 x3\nEnd\n"));

    // one "<variable> <value>" line per variable
    var solution = problem.getSolution().getSolutionData();
    assertNotNull(solution, problem.getSolution().getDebugData());
    assertEquals(List.of("x1 1", "x2 0", "x3 1"), solution.lines().sorted().toList());
  }

  @Test
  void dwaveMaximisesIfTheLpFileSaysSo() {
    var problem = postQubo(Map.of(
        "solverId", "DwaveQuboSolver",
        "state", "SOLVING",
        "inputFormat", "lp",
        "input", "Maximize\n obj: 5 x1 - 5 x2 + [ 10 x1 * x3 ] / 2\n"
            + "Subject To\nBinary\n x1 x2 x3\nEnd\n"));

    var solution = problem.getSolution().getSolutionData();
    assertNotNull(solution, problem.getSolution().getDebugData());
    assertEquals(List.of("x1 1", "x2 0", "x3 1"), solution.lines().sorted().toList());
  }

  private ProblemDto postQubo(Map<String, Object> body) {
    var problem = client.post().uri("/problems/QUBO")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(body)
        .exchange()
        .expectStatus().isOk()
        .expectBody(ProblemDto.class)
        .returnResult()
        .getResponseBody();
    assertNotNull(problem);
    return problem;
  }
}
