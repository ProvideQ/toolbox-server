package edu.kit.provideq.toolbox.prediction;

import edu.kit.provideq.formats.core.families.FormatFamily;
import edu.kit.provideq.toolbox.meta.ProblemManager;
import edu.kit.provideq.toolbox.meta.ProblemManagerProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Attaches a {@link FeedbackObserver} to every problem manager once the application is up, so
 * every problem instance created afterwards, sub-problems included, reports its solve.
 */
@Component
public class FeedbackRegistration {
  private final ProblemManagerProvider managerProvider;
  private final PerformancePredictor predictor;
  private final PredictionCapabilityRegistry capabilities;
  private final PredictionService predictions;
  private final PredictionProperties properties;

  /**
   * Creates the registration; it takes effect on {@link ApplicationReadyEvent}.
   */
  public FeedbackRegistration(
      ProblemManagerProvider managerProvider,
      PerformancePredictor predictor,
      PredictionCapabilityRegistry capabilities,
      PredictionService predictions,
      PredictionProperties properties
  ) {
    this.managerProvider = managerProvider;
    this.predictor = predictor;
    this.capabilities = capabilities;
    this.predictions = predictions;
    this.properties = properties;
  }

  @EventListener(ApplicationReadyEvent.class)
  void register() {
    if (!properties.enabled() || !properties.feedbackEnabled()) {
      return;
    }
    managerProvider.getProblemManagers().forEach(this::register);
  }

  private <InT extends FormatFamily, OutT extends FormatFamily> void register(
      ProblemManager<InT, OutT> manager
  ) {
    manager.addInstanceObserver(new FeedbackObserver<>(predictor, capabilities, predictions));
  }
}
