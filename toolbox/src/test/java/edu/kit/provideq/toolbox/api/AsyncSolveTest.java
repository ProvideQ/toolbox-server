package edu.kit.provideq.toolbox.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

import edu.kit.provideq.toolbox.api.dto.ProblemDto;
import edu.kit.provideq.toolbox.meta.ProblemState;
import edu.kit.provideq.toolbox.meta.Solution;
import edu.kit.provideq.toolbox.solvers.qubo.solvers.QrispQuboSolver;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

/**
 * Tests when a request that starts a solve is answered, with a solver that blocks its thread
 * until the test releases it.
 */
@SpringBootTest
@AutoConfigureWebTestClient
@Timeout(30)
class AsyncSolveTest {
  @Autowired
  private WebTestClient client;

  @MockitoSpyBean
  private QrispQuboSolver solver;

  private final CountDownLatch release = new CountDownLatch(1);

  @BeforeEach
  void blockSolver() {
    doAnswer(invocation -> {
      release.await();
      return Mono.just(new Solution<>(solver));
    }).when(solver).solve(any(), any(), any(), any());
  }

  private ProblemDto send(WebTestClient.RequestHeadersSpec<?> request) {
    var problem = request.exchange()
        .expectStatus().isOk()
        .expectBody(ProblemDto.class)
        .returnResult()
        .getResponseBody();
    assertNotNull(problem);
    return problem;
  }

  private WebTestClient.RequestHeadersSpec<?> solveRequest() {
    return client.post().uri("/problems/QUBO").bodyValue(Map.of(
        "input", "Minimize\n obj: [ 2 x1 * x2 ] / 2\nSubject To\nBinary\n x1 x2\nEnd\n",
        "inputFormat", "lp",
        "solverId", "QrispQuboSolver",
        "state", "SOLVING"));
  }

  @Test
  void waitsForTheSolverByDefault() {
    release.countDown();

    assertEquals(ProblemState.SOLVED, send(solveRequest()).getState());
  }

  @Test
  void answersAtOnceWhenTheClientPrefersIt() {
    var problem = send(solveRequest().header("Prefer", "respond-async"));
    assertEquals(ProblemState.SOLVING, problem.getState());

    release.countDown();
    while (problem.getState() != ProblemState.SOLVED) {
      problem = send(client.get().uri("/problems/QUBO/" + problem.getId()));
    }
  }
}
