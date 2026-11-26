package edu.kit.provideq.toolbox.prediction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * The HTTP adapter against a real HTTP server speaking the prediction service's contract.
 */
class HttpPerformancePredictorTest {
  private HttpServer server;
  private final List<String> receivedBodies = new CopyOnWriteArrayList<>();
  private volatile long predictionDelayMillis;

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/v1/models", exchange -> respond(exchange, 200,
        "[{\"modelId\":\"qrisp-qubo-curve\",\"version\":\"1.0.0\",\"problemType\":\"QUBO\","
            + "\"solverId\":\"QrispQuboSolver\",\"inputFormats\":[\"lp\"],"
            + "\"task\":\"anytime_curve\",\"extractor\":\"qubo_volpe\"}]"));
    server.createContext("/v1/predictions", exchange -> {
      receivedBodies.add(new String(exchange.getRequestBody().readAllBytes(),
          StandardCharsets.UTF_8));
      try {
        Thread.sleep(predictionDelayMillis);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      respond(exchange, 200, "{\"instanceHash\":\"abc\",\"featureMs\":1.5,\"results\":[{"
          + "\"solverId\":\"QrispQuboSolver\",\"status\":\"OUT_OF_DOMAIN\",\"message\":null,"
          + "\"model\":{\"id\":\"qrisp-qubo-curve\",\"version\":\"1.0.0\"},"
          + "\"curve\":{\"family\":\"power_law\",\"formula\":\"f\",\"params\":"
          + "{\"quality_ceiling\":1.0,\"gap_amplitude\":0.4,\"decay_exponent\":2.0}},"
          + "\"samples\":[[1,0.6],[2,0.9]],\"derived\":{\"stepsToShareOfCeiling\":"
          + "{\"share\":0.9,\"steps\":2.1}},\"xAxis\":{\"unit\":\"circuit_evaluations\","
          + "\"maxTrained\":36.0},\"quality\":{\"normalization\":\"trace_relative\","
          + "\"description\":\"d\"},\"applicability\":{\"inDomain\":false,"
          + "\"warnings\":[\"num_variables = 4 lies outside\"]}}]}");
    });
    server.createContext("/v1/feedback", exchange -> {
      receivedBodies.add(new String(exchange.getRequestBody().readAllBytes(),
          StandardCharsets.UTF_8));
      respond(exchange, 202, "{\"id\":1}");
    });
    server.start();
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status,
                              String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }

  private HttpPerformancePredictor predictor(Duration timeout) {
    return new HttpPerformancePredictor(WebClient.builder(),
        "http://127.0.0.1:" + server.getAddress().getPort(), timeout);
  }

  @Test
  void listsModelsIgnoringFieldsItDoesNotUse() {
    var models = predictor(Duration.ofSeconds(5)).listModels().block();

    assertEquals(1, models.size());
    assertEquals("QrispQuboSolver", models.get(0).solverId());
    assertEquals(List.of("lp"), models.get(0).inputFormats());
  }

  @Test
  void readsThePredictionContract() {
    var response = predictor(Duration.ofSeconds(5)).predict(new PredictorRequest(
        "QUBO", "lp", "Minimize ...", List.of("QrispQuboSolver"))).block();

    var result = response.results().get(0);
    assertEquals(PredictionStatus.OUT_OF_DOMAIN, result.status());
    assertEquals("circuit_evaluations", result.horizontalAxis().unit());
    assertEquals(0.4, result.curve().params().get("gap_amplitude"));
    assertEquals(List.of(2.0, 0.9), result.samples().get(1));
    assertEquals(false, result.applicability().inDomain());
    assertTrue(receivedBodies.get(0).contains("\"inputFormat\":\"lp\""));
  }

  @Test
  void slowServiceTimesOut() {
    predictionDelayMillis = 2000;
    var request = new PredictorRequest("QUBO", "lp", "x", List.of("QrispQuboSolver"));

    assertThrows(RuntimeException.class,
        () -> predictor(Duration.ofMillis(200)).predict(request).block());
  }

  @Test
  void unreachableServiceIsAnErrorNotAnException() {
    var unreachable = new HttpPerformancePredictor(WebClient.builder(), "http://127.0.0.1:1",
        Duration.ofSeconds(2));

    assertThrows(RuntimeException.class, () -> unreachable.listModels().block());
  }

  @Test
  void sendsFeedback() {
    predictor(Duration.ofSeconds(5)).submitFeedback(new FeedbackRecord(
        "QUBO", "QrispQuboSolver", "lp", "Minimize ...",
        List.of(Map.of("step", 1.0, "expected_energy", -1.0)), null, null, 1200)).block();

    assertTrue(receivedBodies.get(0).contains("\"wallRuntimeMs\":1200"));
  }
}
