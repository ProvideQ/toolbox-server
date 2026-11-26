package edu.kit.provideq.toolbox.prediction;

import java.util.List;
import java.util.Map;

/**
 * What actually happened when a solver ran: sent to the prediction service, so that its models'
 * error can be measured and real runs can become training data.
 *
 * @param problemType the problem type id.
 * @param solverId the solver that ran.
 * @param inputFormat the instance's format.
 * @param instance the instance the solver ran on.
 * @param trace the solver's anytime trace, one entry per step.
 * @param solverSettings the settings the solver ran with.
 * @param shownPrediction the prediction the user saw before solving, if any.
 * @param wallRuntimeMs the solve's wall-clock time.
 */
public record FeedbackRecord(
    String problemType,
    String solverId,
    String inputFormat,
    String instance,
    List<Map<String, Double>> trace,
    Object solverSettings,
    SolverPredictionDto shownPrediction,
    long wallRuntimeMs
) {
}
