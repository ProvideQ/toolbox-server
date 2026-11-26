package edu.kit.provideq.toolbox.api.router;

import static org.springdoc.core.fn.builders.apiresponse.Builder.responseBuilder;
import static org.springdoc.core.fn.builders.arrayschema.Builder.arraySchemaBuilder;
import static org.springdoc.core.fn.builders.content.Builder.contentBuilder;
import static org.springdoc.core.fn.builders.parameter.Builder.parameterBuilder;
import static org.springdoc.core.fn.builders.requestbody.Builder.requestBodyBuilder;
import static org.springdoc.core.fn.builders.schema.Builder.schemaBuilder;
import static org.springdoc.webflux.core.fn.SpringdocRouteBuilder.route;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;
import static org.springframework.web.reactive.function.server.RequestPredicates.accept;
import static org.springframework.web.reactive.function.server.ServerResponse.ok;
import static org.springframework.web.reactive.function.server.ServerResponse.status;

import edu.kit.provideq.formats.core.families.FormatFamily;
import edu.kit.provideq.toolbox.api.dto.PredictionRequestDto;
import edu.kit.provideq.toolbox.meta.ProblemManager;
import edu.kit.provideq.toolbox.meta.ProblemManagerProvider;
import edu.kit.provideq.toolbox.meta.ProblemType;
import edu.kit.provideq.toolbox.prediction.PredictionService;
import edu.kit.provideq.toolbox.prediction.SolverPredictionDto;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import java.util.List;
import org.springdoc.core.fn.builders.operation.Builder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.config.EnableWebFlux;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

/**
 * Performance predictions for the candidate solvers of a problem: {@code POST} starts them,
 * {@code GET} reports their state. Defined for every problem
 * type; solvers without a model answer {@code UNSUPPORTED}.
 */
@Configuration
@EnableWebFlux
public class PredictionRouter {
  public static final String PROBLEM_ID_PARAM_NAME = "problemId";
  private ProblemManagerProvider managerProvider;
  private PredictionService predictionService;

  @Bean
  RouterFunction<ServerResponse> getPredictionRoutes() {
    return managerProvider.getProblemManagers().stream()
        .map(this::defineRoutes)
        .reduce(RouterFunction::and)
        .orElse(null);
  }

  private RouterFunction<ServerResponse> defineRoutes(ProblemManager<?, ?> manager) {
    String path = getPredictionRouteForProblemType(manager.getType());
    return route().POST(
            path,
            accept(APPLICATION_JSON),
            req -> handleRequest(manager, req),
            ops -> handleRequestDocumentation(manager, ops)
        ).build()
        .and(route().GET(
            path,
            accept(APPLICATION_JSON),
            req -> handleRead(manager, req),
            ops -> handleReadDocumentation(manager, ops)
        ).build());
  }

  private <InT extends FormatFamily, OutT extends FormatFamily> Mono<ServerResponse> handleRequest(
      ProblemManager<InT, OutT> manager,
      ServerRequest req
  ) {
    var problem = RouterUtility.findProblemOrThrow(manager, req.pathVariable(
        PROBLEM_ID_PARAM_NAME));

    return req.bodyToMono(PredictionRequestDto.class)
        .defaultIfEmpty(new PredictionRequestDto(List.of()))
        .map(body -> {
          try {
            return predictionService.request(manager, problem, body.solverIds());
          } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
          }
        })
        .flatMap(predictions -> status(HttpStatus.ACCEPTED).bodyValue(predictions));
  }

  private <InT extends FormatFamily, OutT extends FormatFamily> Mono<ServerResponse> handleRead(
      ProblemManager<InT, OutT> manager,
      ServerRequest req
  ) {
    var problem = RouterUtility.findProblemOrThrow(manager, req.pathVariable(
        PROBLEM_ID_PARAM_NAME));
    return ok().bodyValue(predictionService.current(manager, problem));
  }

  private void handleRequestDocumentation(ProblemManager<?, ?> manager, Builder ops) {
    ProblemType<?, ?> problemType = manager.getType();
    ops
        .operationId(getPredictionRouteForProblemType(problemType) + "/post")
        .tag(problemType.getId())
        .description("Starts performance predictions for the solvers of the problem with the"
            + " given ID (all of its type's solvers if no solverIds are given). Answers at once;"
            + " results arrive asynchronously and are read with GET.")
        .parameter(parameterBuilder().in(ParameterIn.PATH).name(PROBLEM_ID_PARAM_NAME))
        .requestBody(requestBodyBuilder()
            .required(false)
            .content(contentBuilder()
                .mediaType(APPLICATION_JSON_VALUE)
                .schema(schemaBuilder().implementation(PredictionRequestDto.class))))
        .response(responseBuilder()
            .responseCode(String.valueOf(HttpStatus.ACCEPTED.value()))
            .content(getPredictionListContent()));
  }

  private void handleReadDocumentation(ProblemManager<?, ?> manager, Builder ops) {
    ProblemType<?, ?> problemType = manager.getType();
    ops
        .operationId(getPredictionRouteForProblemType(problemType) + "/get")
        .tag(problemType.getId())
        .description("The state of every solver's performance prediction for the problem with"
            + " the given ID: the predicted quality-vs-iterations curve where available.")
        .parameter(parameterBuilder().in(ParameterIn.PATH).name(PROBLEM_ID_PARAM_NAME))
        .response(responseBuilder()
            .responseCode(String.valueOf(HttpStatus.OK.value()))
            .content(getPredictionListContent()));
  }

  private static org.springdoc.core.fn.builders.content.Builder getPredictionListContent() {
    return contentBuilder()
        .mediaType(APPLICATION_JSON_VALUE)
        .array(arraySchemaBuilder()
            .schema(schemaBuilder().implementation(SolverPredictionDto.class)));
  }

  private String getPredictionRouteForProblemType(ProblemType<?, ?> type) {
    return "/problems/%s/{%s}/predictions".formatted(type.getId(), PROBLEM_ID_PARAM_NAME);
  }

  @Autowired
  void setManagerProvider(ProblemManagerProvider managerProvider) {
    this.managerProvider = managerProvider;
  }

  @Autowired
  void setPredictionService(PredictionService predictionService) {
    this.predictionService = predictionService;
  }
}
