package edu.kit.provideq.toolbox.prediction;

import java.util.List;

/**
 * The prediction service's answer for one instance.
 *
 * @param instanceHash SHA-256 of the instance.
 * @param featureMs time spent extracting the instance's features.
 * @param results one prediction per requested solver.
 */
public record PredictorResponse(
    String instanceHash,
    double featureMs,
    List<SolverPredictionDto> results
) {
}
