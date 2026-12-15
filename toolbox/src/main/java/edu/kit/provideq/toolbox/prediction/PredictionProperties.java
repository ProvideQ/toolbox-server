package edu.kit.provideq.toolbox.prediction;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration of the performance prediction integration, under {@code provideq.prediction}.
 *
 * @param enabled whether to talk to a prediction service at all.
 * @param baseUrl the prediction service's root URL.
 * @param predictionTimeout how long one instance's predictions may take.
 * @param capabilityRefresh how often to re-read which solvers have models.
 * @param cacheSize how many predictions, one per instance and solver, to keep in memory.
 * @param feedbackEnabled whether to send solved instances with their settings and traces
 *                        back to the service.
 */
@ConfigurationProperties("provideq.prediction")
public record PredictionProperties(
    @DefaultValue("false") boolean enabled,
    @DefaultValue("http://localhost:8090") String baseUrl,
    @DefaultValue("90s") Duration predictionTimeout,
    @DefaultValue("5m") Duration capabilityRefresh,
    @DefaultValue("500") int cacheSize,
    @DefaultValue("false") boolean feedbackEnabled
) {
}
