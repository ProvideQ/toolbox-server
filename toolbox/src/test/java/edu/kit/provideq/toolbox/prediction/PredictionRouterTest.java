package edu.kit.provideq.toolbox.prediction;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import edu.kit.provideq.formats.lp.formats.LPFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import tools.jackson.databind.JsonNode;

@SpringBootTest(properties = {
    "provideq.prediction.enabled=true",
    "provideq.prediction.capability-refresh=1h"
})
@AutoConfigureWebTestClient
class PredictionRouterTest {
  private static final String QRISP = "QrispQuboSolver";
  private static final String QISKIT = "QiskitQuboSolver";

  @TestConfiguration
  static class FakePredictorConfiguration {
    @Bean
    @Primary
    FakePerformancePredictor fakePerformancePredictor() {
      return new FakePerformancePredictor();
    }
  }

  @Autowired
  private WebTestClient client;

  @Autowired
  private FakePerformancePredictor predictor;

  @Autowired
  private PredictionCapabilityRegistry capabilities;

  @BeforeEach
  void serveQrispModel() {
    predictor.reachable = true;
    predictor.models.clear();
    predictor.models.add(new PredictorModelInfo(
        "qrisp-qubo-curve", "1.0.0", "QUBO", QRISP, List.of("lp")));
    capabilities.refresh().block();
  }

  /**
   * A QUBO problem with an input no other test used. The prediction cache is keyed by input
   * and outlives a test, because the application context does. Unique variable names make the
   * input unique.
   */
  private String createQuboProblem() {
    String x = "a" + UUID.randomUUID().toString().replace("-", "");
    String y = "b" + UUID.randomUUID().toString().replace("-", "");
    String lp = "Minimize\n obj: [ " + x + " * " + y + " ] / 2\n"
        + "Subject To\nBinary\n" + x + " " + y + "\nEnd\n";
    JsonNode problem = client.post().uri("/problems/QUBO")
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(Map.of("input", lp, "inputFormat", "lp"))
        .exchange()
        .expectStatus().isOk()
        .expectBody(JsonNode.class)
        .returnResult().getResponseBody();
    return problem.get("id").asString();
  }

  private JsonNode predictions(String problemId) {
    return client.get().uri("/problems/QUBO/{id}/predictions", problemId)
        .exchange()
        .expectStatus().isOk()
        .expectBody(JsonNode.class)
        .returnResult().getResponseBody();
  }

  private JsonNode requestPredictions(String problemId) {
    return client.post().uri("/problems/QUBO/{id}/predictions", problemId)
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(Map.of())
        .exchange()
        .expectStatus().isAccepted()
        .expectBody(JsonNode.class)
        .returnResult().getResponseBody();
  }

  private static JsonNode find(JsonNode predictions, String solverId) {
    return StreamSupport.stream(predictions.spliterator(), false)
        .filter(prediction -> prediction.get("solverId").asString().equals(solverId))
        .findFirst()
        .orElseThrow();
  }

  private static String statusOf(JsonNode predictions, String solverId) {
    return find(predictions, solverId).get("status").asString();
  }

  private static SolverPredictionDto availablePrediction() {
    return new SolverPredictionDto(
        QRISP, PredictionStatus.AVAILABLE, null,
        new SolverPredictionDto.ModelReference("qrisp-qubo-curve", "1.0.0"),
        new SolverPredictionDto.Curve("power_law", "q(s) = ...",
            Map.of("quality_ceiling", 0.9, "gap_amplitude", 0.5, "decay_exponent", 0.8)),
        List.of(List.of(1.0, 0.4), List.of(2.0, 0.61)),
        Map.of(),
        new SolverPredictionDto.Axis("circuit_evaluations", 50.0),
        new SolverPredictionDto.Quality("expectation_vs_optimum", "..."),
        new SolverPredictionDto.Applicability(true, List.of()));
  }

  @Test
  void beforeAnyRequestModelledSolversAreNotRequestedAndOthersUnsupported() {
    var predictions = predictions(createQuboProblem());

    assertEquals("NOT_REQUESTED", statusOf(predictions, QRISP));
    assertEquals("UNSUPPORTED", statusOf(predictions, QISKIT));
  }

  @Test
  void requestIsPendingUntilThePredictorAnswersThenAvailable() {
    Sinks.One<PredictorResponse> answer = Sinks.one();
    predictor.answer = request -> answer.asMono();
    String problemId = createQuboProblem();

    var accepted = requestPredictions(problemId);
    assertEquals("PENDING", statusOf(accepted, QRISP));
    assertEquals("UNSUPPORTED", statusOf(accepted, QISKIT));
    var sent = predictor.requests.get(predictor.requests.size() - 1);
    assertEquals(List.of(QRISP), sent.solverIds(), "only solvers with a model are asked about");
    assertEquals("lp", sent.inputFormat());
    assertDoesNotThrow(() -> LPFormat.INSTANCE.parse(sent.instance()),
        "the instance is sent as LP text");

    answer.tryEmitValue(new PredictorResponse("hash", 1.0, List.of(availablePrediction())));

    var predictions = predictions(problemId);
    assertEquals("AVAILABLE", statusOf(predictions, QRISP));
    JsonNode qrisp = find(predictions, QRISP);
    assertEquals("circuit_evaluations", qrisp.get("xAxis").get("unit").asString());
    assertEquals(0.9, qrisp.get("curve").get("params").get("quality_ceiling").asDouble());
  }

  @Test
  void secondRequestForSameInputIsAnsweredFromTheCache() {
    predictor.answer = request -> Mono.just(
        new PredictorResponse("hash", 1.0, List.of(availablePrediction())));
    String problemId = createQuboProblem();
    requestPredictions(problemId);
    int requestsAfterFirst = predictor.requests.size();

    var again = requestPredictions(problemId);

    assertEquals("AVAILABLE", statusOf(again, QRISP));
    assertEquals(requestsAfterFirst, predictor.requests.size());
  }

  @Test
  void failingPredictorMakesPredictionsUnavailableAndIsRetriedLater() {
    predictor.answer = request -> Mono.error(new IllegalStateException("connection refused"));
    String problemId = createQuboProblem();

    requestPredictions(problemId);
    assertEquals("UNAVAILABLE", statusOf(predictions(problemId), QRISP));

    predictor.answer = request -> Mono.just(
        new PredictorResponse("hash", 1.0, List.of(availablePrediction())));
    requestPredictions(problemId);
    assertEquals("AVAILABLE", statusOf(predictions(problemId), QRISP));
  }

  @Test
  void emptyAnswerDoesNotStayPending() {
    predictor.answer = request -> Mono.empty();
    String problemId = createQuboProblem();

    requestPredictions(problemId);
    assertEquals("UNAVAILABLE", statusOf(predictions(problemId), QRISP));
  }

  @Test
  void unreachableServiceMakesEverySolverUnavailableNotUnsupported() {
    predictor.reachable = false;
    capabilities.refresh().block();

    var predictions = predictions(createQuboProblem());

    assertEquals("UNAVAILABLE", statusOf(predictions, QISKIT));
  }

  @Test
  void changingTheInputLeavesTheOldPredictionBehind() {
    predictor.answer = request -> Mono.just(
        new PredictorResponse("hash", 1.0, List.of(availablePrediction())));
    String problemId = createQuboProblem();
    requestPredictions(problemId);

    client.patch().uri("/problems/QUBO/{id}", problemId)
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(Map.of(
            "input", "Minimize\n obj: [ x1 * x1 ] / 2\nSubject To\nBinary\nx1\nEnd\n",
            "inputFormat", "lp"))
        .exchange()
        .expectStatus().isOk();

    assertEquals("NOT_REQUESTED", statusOf(predictions(problemId), QRISP));
  }

  @Test
  void unknownSolverIsBadRequest() {
    client.post().uri("/problems/QUBO/{id}/predictions", createQuboProblem())
        .contentType(MediaType.APPLICATION_JSON)
        .bodyValue(Map.of("solverIds", List.of("NoSuchSolver")))
        .exchange()
        .expectStatus().isBadRequest();
  }
}
