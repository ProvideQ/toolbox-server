package edu.kit.provideq.toolbox.prediction;

import edu.kit.provideq.formats.core.FormattedValue;
import edu.kit.provideq.formats.core.families.FormatFamily;
import edu.kit.provideq.toolbox.meta.Problem;
import edu.kit.provideq.toolbox.meta.ProblemObserver;
import edu.kit.provideq.toolbox.meta.ProblemSolver;
import edu.kit.provideq.toolbox.meta.ProblemState;
import edu.kit.provideq.toolbox.meta.SolutionStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sends a solver's actual anytime trace to the prediction service when a problem is solved, so
 * the deployed model's error can be measured and real runs can become training data.
 *
 * <p>Only successful solves whose solver recorded a trace and has a model are sent: the model
 * tells the input format, and a trace without it could not be described again. Sending is
 * fire-and-forget and never affects the solve.
 *
 * @param <InT> the problem type's input format family.
 * @param <OutT> the problem type's result format family.
 */
public class FeedbackObserver<InT extends FormatFamily, OutT extends FormatFamily>
    implements ProblemObserver<InT, OutT> {
  private static final Logger LOGGER = LoggerFactory.getLogger(FeedbackObserver.class);

  private final PerformancePredictor predictor;
  private final PredictionCapabilityRegistry capabilities;
  private final PredictionService predictions;

  /**
   * Creates an observer that reports through {@code predictor}.
   */
  public FeedbackObserver(
      PerformancePredictor predictor,
      PredictionCapabilityRegistry capabilities,
      PredictionService predictions
  ) {
    this.predictor = predictor;
    this.capabilities = capabilities;
    this.predictions = predictions;
  }

  @Override
  public void onStateChanged(Problem<InT, OutT> problem, ProblemState newState) {
    if (newState != ProblemState.SOLVED) {
      return;
    }
    try {
      report(problem);
    } catch (RuntimeException e) {
      LOGGER.warn("Feedback for {} was not sent", problem.getId(), e);
    }
  }

  private void report(Problem<InT, OutT> problem) {
    var solution = problem.getSolution().orElse(null);
    var solver = problem.getSolver().orElse(null);
    var input = problem.getInput().orElse(null);
    if (solution == null || solver == null || input == null
        || solution.getStatus() != SolutionStatus.SOLVED || solution.getTrace().isEmpty()) {
      return;
    }
    String typeId = problem.getType().getId();
    var model = capabilities.find(typeId, solver.getId());
    if (model.isEmpty()) {
      return;
    }
    String inputFormat = model.get().inputFormats().get(0);
    var instance = predictions.serialize(input, inputFormat);
    if (instance.isEmpty()) {
      return;
    }

    var feedback = new FeedbackRecord(
        typeId,
        solver.getId(),
        inputFormat,
        instance.get(),
        solution.getTrace(),
        problem.getSolverSettings(),
        predictions.shownPrediction(typeId, instance.get(), solver.getId()).orElse(null),
        solution.getExecutionMilliseconds());
    predictor.submitFeedback(feedback).subscribe(
        ignored -> {
        },
        error -> LOGGER.warn("Feedback for {} on {} was not delivered: {}",
            solver.getId(), problem.getId(), error.getMessage()));
  }

  @Override
  public void onInputChanged(Problem<InT, OutT> problem, FormattedValue<?> newInput) {
    // Predictions are keyed by input, so nothing to invalidate here.
  }

  @Override
  public void onSolverChanged(
      Problem<InT, OutT> problem,
      ProblemSolver<InT, OutT> newSolver
  ) {
    // Only finished solves are reported.
  }

  @Override
  public void onSolverReset(Problem<InT, OutT> problem) {
    // Only finished solves are reported.
  }

  @Override
  public <SubInT extends FormatFamily, SubOutT extends FormatFamily> void onSubProblemAdded(
      Problem<InT, OutT> problem,
      Problem<SubInT, SubOutT> addedSubProblem
  ) {
    // Sub-problems are registered with their own manager, whose observer reports them.
  }

  @Override
  public <SubInT extends FormatFamily, SubOutT extends FormatFamily> void onSubProblemRemoved(
      Problem<InT, OutT> problem,
      Problem<SubInT, SubOutT> removedSubProblem
  ) {
    // Sub-problems are registered with their own manager, whose observer reports them.
  }
}
