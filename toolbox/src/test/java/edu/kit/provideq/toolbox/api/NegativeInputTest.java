package edu.kit.provideq.toolbox.api;

import static edu.kit.provideq.toolbox.solvers.knapsack.KnapsackConfiguration.KNAPSACK;
import static edu.kit.provideq.toolbox.solvers.sat.SatConfiguration.SAT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import edu.kit.provideq.toolbox.api.dto.ProblemDto;
import edu.kit.provideq.toolbox.meta.ProblemState;
import edu.kit.provideq.toolbox.meta.SolutionStatus;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Tests that the API rejects invalid problem inputs with a client error instead of
 * accepting them and failing during solving.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SpringBootTest
@AutoConfigureWebTestClient
class NegativeInputTest {
  @Autowired
  private WebTestClient client;

  @BeforeEach
  void beforeEach() {
    this.client = this.client.mutate()
        .responseTimeout(Duration.ofSeconds(60))
        .build();
  }

  /**
   * Tests that unparseable input does not produce a successful solution: the knapsack format
   * parses lazily, so the problem is accepted but the solution must end up failed or invalid.
   */
  @Test
  // Polling with Thread.sleep is intentional: the test waits for asynchronous server-side
  // solving to progress; replacing it would require a new test dependency (e.g. Awaitility).
  @SuppressWarnings("java:S2925")
  void failsOnUnparseableInput() throws Exception {
    var problemDtoMock = Mockito.mock(ProblemDto.class);
    Mockito.when(problemDtoMock.getSolverId()).thenReturn("PythonKnapsackSolver");
    Mockito.when(problemDtoMock.getInput()).thenReturn("this is not a knapsack instance !!!");
    Mockito.when(problemDtoMock.getInputFormat()).thenReturn("knapsack");
    Mockito.when(problemDtoMock.getState()).thenReturn(ProblemState.SOLVING);

    var problem = client.post()
        .uri("/problems/" + KNAPSACK.getId())
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(problemDtoMock)
        .exchange()
        .expectStatus().isOk()
        .expectBody(ProblemDto.class)
        .returnResult()
        .getResponseBody();
    assertNotNull(problem);

    // wait for the solving process to finish
    ProblemDto solved = null;
    for (int i = 0; i < 30; i++) {
      var current = client.get()
          .uri("/problems/" + KNAPSACK.getId() + "/" + problem.getId())
          .exchange()
          .expectStatus().isOk()
          .expectBody(ProblemDto.class)
          .returnResult()
          .getResponseBody();
      assertNotNull(current);
      if (current.getState() == ProblemState.SOLVED) {
        solved = current;
        break;
      }
      Thread.sleep(1000);
    }

    assertNotNull(solved, "Problem did not finish solving in time");
    assertNotNull(solved.getSolution());
    assertNotSame(SolutionStatus.SOLVED, solved.getSolution().getStatus(),
            "Unparseable input must not produce a solved solution: " + solved);
  }

  @Test
  void rejectsUnknownInputFormat() {
    var problemDtoMock = Mockito.mock(ProblemDto.class);
    Mockito.when(problemDtoMock.getInput()).thenReturn("(a and b) or c");
    Mockito.when(problemDtoMock.getInputFormat()).thenReturn("not-a-format");
    Mockito.when(problemDtoMock.getState()).thenReturn(ProblemState.SOLVING);

    client.post()
        .uri("/problems/" + SAT.getId())
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(problemDtoMock)
        .exchange()
        .expectStatus().isBadRequest();
  }

  @Test
  void infersMissingInputFormat() {
    var problemDtoMock = Mockito.mock(ProblemDto.class);
    Mockito.when(problemDtoMock.getInput()).thenReturn("(a and b) or c");
    // no state: the problem is only created, not solved (no solver is configured)

    var problem = client.post()
        .uri("/problems/" + SAT.getId())
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(problemDtoMock)
        .exchange()
        .expectStatus().isOk()
        .expectBody(ProblemDto.class)
        .returnResult()
        .getResponseBody();

    assertNotNull(problem);
    // "(a and b) or c" only parses as a logical expression, so the inferred format
    // must be the logical-expression format regardless of family format order
    assertEquals("logical-expression", problem.getInputFormat());
  }

  @Test
  void rejectsMissingInputFormatForUnparseableInput() {
    var problemDtoMock = Mockito.mock(ProblemDto.class);
    Mockito.when(problemDtoMock.getInput()).thenReturn("this is not a knapsack instance !!!");

    client.post()
        .uri("/problems/" + KNAPSACK.getId())
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(problemDtoMock)
        .exchange()
        .expectStatus().isBadRequest();
  }

  @Test
  void rejectsFormatOutsideInputFamily() {
    var problemDtoMock = Mockito.mock(ProblemDto.class);
    Mockito.when(problemDtoMock.getInput()).thenReturn("(a and b) or c");
    Mockito.when(problemDtoMock.getInputFormat()).thenReturn("dimacs-cnf-solution");
    Mockito.when(problemDtoMock.getState()).thenReturn(ProblemState.SOLVING);

    client.post()
        .uri("/problems/" + KNAPSACK.getId())
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(problemDtoMock)
        .exchange()
        .expectStatus().isBadRequest();
  }

  @Test
  void rejectedCreationLeavesNoProblemBehind() {
    int before = countSatProblems();

    client.post()
        .uri("/problems/" + SAT.getId())
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(Map.of("solverId", "not-a-solver"))
        .exchange()
        .expectStatus().isBadRequest();

    assertEquals(before, countSatProblems());
  }

  private int countSatProblems() {
    return client.get().uri("/problems/" + SAT.getId())
        .exchange()
        .expectBodyList(ProblemDto.class)
        .returnResult()
        .getResponseBody()
        .size();
  }
}
