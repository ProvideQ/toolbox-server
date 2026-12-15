package edu.kit.provideq.toolbox.prediction;

import org.apache.commons.codec.digest.DigestUtils;

/**
 * A problem's input as it is sent to the prediction service.
 *
 * @param inputFormat the format's name in the format library, e.g. {@code lp}.
 * @param text the input, serialized in that format.
 */
public record PredictionInstance(String inputFormat, String text) {
  /**
   * Identifies the instance without keeping its text, which can be large.
   */
  public String hash() {
    return DigestUtils.sha256Hex(text);
  }
}
