package edu.kit.provideq.toolbox.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.kit.provideq.toolbox.ResourceProvider;
import edu.kit.provideq.toolbox.exception.ConversionException;
import edu.kit.provideq.toolbox.solvers.qubo.QuboConfiguration;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

@Timeout(30)
class ProcessRunnerTest {
  @TempDir
  Path workingDirectory;

  private ProcessResult<String> run(Duration timeout, String script) {
    var runner = new DefaultProcessRunner();
    runner.setResourceProvider(
        new ResourceProvider(workingDirectory.toString(), new DefaultResourceLoader()));
    runner.setTimeout(timeout);
    return runner.withArguments("sh", "-c", script)
        .readOutputString()
        .run(QuboConfiguration.QUBO, UUID.randomUUID());
  }

  @Test
  void largeErrorOutputDoesNotBlockTheProcess() {
    var result = run(Duration.ZERO, "head -c 1000000 /dev/zero | tr '\\0' x >&2; echo done");

    assertTrue(result.success());
    assertEquals("done", result.output().orElseThrow());
  }

  @Test
  void outputThatIsNotUtf8DoesNotFailTheProcess() {
    assertTrue(run(Duration.ZERO, "printf 'Gr\\374\\337e'").success());
  }

  @Test
  void processIsKilledAfterTheTimeout() {
    var result = run(Duration.ofMillis(500), "sleep 60");

    assertFalse(result.success());
    assertTrue(result.errorOutput().orElseThrow().contains("timed out after PT0.5S"));
  }

  @Test
  void rejectedInputBecomesConversionException() {
    var exception = assertThrows(ConversionException.class,
        () -> run(Duration.ZERO, "echo 'not a square' >&2; exit 65"));

    assertTrue(exception.getMessage().contains("not a square"));
  }
}
