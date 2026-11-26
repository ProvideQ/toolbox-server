package edu.kit.provideq.toolbox.prediction;

/**
 * State of one solver's performance prediction for one problem instance.
 */
public enum PredictionStatus {
  /** No prediction has been requested for the problem's current input. */
  NOT_REQUESTED,
  /** The prediction is being computed. */
  PENDING,
  /** The prediction is ready. */
  AVAILABLE,
  /** The prediction is ready, but the instance lies outside the model's training range. */
  OUT_OF_DOMAIN,
  /** There is no model for this solver. */
  UNSUPPORTED,
  /** Feature extraction or prediction failed for this instance. */
  FAILED,
  /** The prediction service could not be reached. */
  UNAVAILABLE;

  /**
   * Whether a result with this status is final for the input it was computed for and may be
   * cached. Failures are not, so asking again retries them.
   */
  public boolean isCacheable() {
    return this == AVAILABLE || this == OUT_OF_DOMAIN || this == UNSUPPORTED;
  }
}
