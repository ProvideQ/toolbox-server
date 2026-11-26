package edu.kit.provideq.toolbox.prediction;

import java.util.List;

/**
 * Asks the prediction service for predictions on one instance.
 *
 * @param problemType the problem type id.
 * @param inputFormat the instance's format, e.g. {@code lp}.
 * @param instance the instance itself.
 * @param solverIds the solvers to predict for.
 */
public record PredictorRequest(
    String problemType,
    String inputFormat,
    String instance,
    List<String> solverIds
) {
}
