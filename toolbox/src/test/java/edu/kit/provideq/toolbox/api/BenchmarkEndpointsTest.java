package edu.kit.provideq.toolbox.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.kit.provideq.toolbox.api.dto.ProblemDto;
import edu.kit.provideq.toolbox.meta.ProblemState;
import edu.kit.provideq.toolbox.meta.SolutionStatus;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Tests the endpoints a benchmark reads besides the solve itself: the trace and the server's
 * version and limits, and that a limit holds against a client's setting.
 */
@SpringBootTest(properties = "provideq.limits.qrisp-qubo.max-size-gate=3")
@AutoConfigureWebTestClient
class BenchmarkEndpointsTest {
  private static final String LP = """
      Minimize
       obj: [ 2 x1 * x2 - 2 x3 * x4 ] / 2
      Subject To
      Binary
      x1 x2 x3 x4
      End
      """;

  @Autowired
  private WebTestClient client;

  @BeforeEach
  void beforeEach() {
    this.client = this.client.mutate()
        .responseTimeout(Duration.ofSeconds(300))
        .build();
  }

  private ProblemDto createQubo(Map<String, Object> fields) {
    var body = new HashMap<String, Object>(Map.of("input", LP, "inputFormat", "lp"));
    body.putAll(fields);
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

  @Test
  void traceOfAnUnsolvedProblemIsEmpty() {
    var problem = createQubo(Map.of());

    client.get().uri("/problems/QUBO/" + problem.getId() + "/trace")
        .exchange()
        .expectStatus().isOk()
        .expectBody().json("[]");
  }

  @Test
  void solvedQrispProblemServesItsTrace() {
    var problem = createQubo(Map.of("solverId", "QrispQuboSolver", "state", "SOLVING"));

    client.get().uri("/problems/QUBO/" + problem.getId() + "/trace")
        .exchange()
        .expectStatus().isOk()
        .expectBody()
        .jsonPath("$[0].step").isEqualTo(1.0)
        .jsonPath("$[0].expected_energy").isNumber();
  }

  @Test
  void infoReportsTheActiveLimits() {
    client.get().uri("/actuator/info")
        .exchange()
        .expectStatus().isOk()
        .expectBody()
        .jsonPath("$.limits.qrisp-qubo.max-size-gate").isEqualTo("3")
        .jsonPath("$.limits.process-timeout").isEqualTo("0s");
  }

  @Test
  void defaultSettingStaysWithinTheServerLimit() {
    client.get().uri("/solvers/QUBO/QrispQuboSolver/settings")
        .exchange()
        .expectStatus().isOk()
        .expectBody()
        .jsonPath("$[0].max").isEqualTo(3)
        .jsonPath("$[0].value").isEqualTo(3);
  }

  @Test
  void settingAboveTheServerLimitIsInvalid() {
    var setting = Map.of("name", "Max Number of Variables", "type", "INTEGER",
        "description", "", "required", false, "min", 1, "max", 10, "value", 5);
    var problem = createQubo(Map.of(
        "solverId", "QrispQuboSolver",
        "solverSettings", List.of(setting),
        "state", "SOLVING"));

    assertEquals(ProblemState.SOLVED, problem.getState());
    assertEquals(SolutionStatus.INVALID, problem.getSolution().getStatus());
    assertTrue(problem.getSolution().getDebugData().contains("limit 3"));
  }
}
