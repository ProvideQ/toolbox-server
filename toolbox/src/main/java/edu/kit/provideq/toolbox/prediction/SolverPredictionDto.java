package edu.kit.provideq.toolbox.prediction;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;

/**
 * Predicted performance of one solver on one problem instance: the solver's anytime curve,
 * i.e. the solution quality it is expected to reach after a number of iterations.
 *
 * <p>The prediction service returns exactly this shape, and the API passes it on unchanged,
 * so the toolbox does not need to know how a curve was computed.
 *
 * @param solverId the solver the prediction is for.
 * @param status the state of the prediction.
 * @param message why there is no prediction, for the failing statuses.
 * @param model the model that made the prediction.
 * @param curve the predicted curve's family and parameters.
 * @param samples {@code [step, quality]} points sampled from the curve, ready to plot.
 * @param derived numbers read off the curve, e.g. the steps needed to reach 90% of its ceiling.
 * @param horizontalAxis what one step on the curve counts, e.g. circuit evaluations; {@code xAxis}
 *                       in JSON.
 * @param quality what the quality on the curve's y-axis means.
 * @param applicability whether the instance lies inside the model's training range.
 */
public record SolverPredictionDto(
    String solverId,
    PredictionStatus status,
    String message,
    ModelReference model,
    Curve curve,
    List<List<Double>> samples,
    Map<String, Object> derived,
    @JsonProperty("xAxis") Axis horizontalAxis,
    Quality quality,
    Applicability applicability
) {
  /**
   * A prediction that only carries a status, without a curve.
   */
  public static SolverPredictionDto withStatus(
      String solverId,
      PredictionStatus status,
      String message
  ) {
    return new SolverPredictionDto(
        solverId, status, message, null, null, null, null, null, null, null);
  }

  /**
   * Identifies a trained model.
   *
   * @param id the model bundle's id.
   * @param version the model bundle's semantic version.
   */
  public record ModelReference(String id, String version) {
  }

  /**
   * A parametric curve, e.g.
   * {@code q(s) = quality_ceiling - gap_amplitude * s^(-decay_exponent)}.
   *
   * @param family the curve family, e.g. {@code power_law}.
   * @param formula the family's formula, for display.
   * @param params the family's fitted parameters by name.
   */
  public record Curve(String family, String formula, Map<String, Double> params) {
  }

  /**
   * The curve's x-axis.
   *
   * @param unit what one step counts, e.g. {@code circuit_evaluations}.
   * @param maxTrained the largest step seen in training; beyond it the curve extrapolates.
   */
  public record Axis(String unit, Double maxTrained) {
  }

  /**
   * The curve's y-axis.
   *
   * @param normalization how the solver's raw objective values were scaled to [0, 1].
   * @param description a human-readable explanation of the scale.
   */
  public record Quality(String normalization, String description) {
  }

  /**
   * Whether the instance resembles the instances the model was trained on.
   *
   * @param inDomain false if any feature lies outside its training range.
   * @param warnings one entry per feature outside its range, or other concerns.
   */
  public record Applicability(boolean inDomain, List<String> warnings) {
  }
}
