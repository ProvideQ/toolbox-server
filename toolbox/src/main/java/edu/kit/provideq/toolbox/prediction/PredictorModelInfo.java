package edu.kit.provideq.toolbox.prediction;

import java.util.List;

/**
 * A model the prediction service serves, as listed by its {@code GET /v1/models}.
 *
 * @param modelId the model bundle's id.
 * @param version the model bundle's semantic version.
 * @param problemType the {@link edu.kit.provideq.toolbox.meta.ProblemType} id it predicts for.
 * @param solverId the {@link edu.kit.provideq.toolbox.meta.ProblemSolver} id it predicts.
 * @param inputFormats the instance formats the model's feature extractor reads.
 */
public record PredictorModelInfo(
    String modelId,
    String version,
    String problemType,
    String solverId,
    List<String> inputFormats
) {
}
