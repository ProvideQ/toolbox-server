package edu.kit.provideq.toolbox.api;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import edu.kit.provideq.toolbox.api.dto.ProblemDto;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

/**
 * Tests the endpoints a benchmark reads besides the solve itself.
 */
@SpringBootTest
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
}
