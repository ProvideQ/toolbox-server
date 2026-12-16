package edu.kit.provideq.toolbox.prediction;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Chooses the {@link PerformancePredictor} adapter from {@link PredictionProperties}.
 */
@Configuration
@EnableConfigurationProperties(PredictionProperties.class)
public class PredictionConfiguration {
  /**
   * The HTTP adapter when prediction is enabled, otherwise one that serves no models. Uses
   * Spring Boot's {@link WebClient.Builder} if one is configured, a plain one otherwise.
   */
  @Bean
  PerformancePredictor performancePredictor(
      PredictionProperties properties,
      ObjectProvider<WebClient.Builder> webClientBuilders
  ) {
    if (!properties.enabled()) {
      return new DisabledPerformancePredictor();
    }
    return new HttpPerformancePredictor(
        webClientBuilders.getIfAvailable(WebClient::builder),
        properties.baseUrl(),
        properties.predictionTimeout());
  }
}
