package edu.kit.provideq.toolbox.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import edu.kit.provideq.toolbox.ResourceProvider;
import edu.kit.provideq.toolbox.solvers.qubo.QuboConfiguration;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

@Timeout(30)
class ProcessRunnerTest {
  @TempDir
  Path workingDirectory;

  private ProcessResult<String> run(String script) {
    var runner = new DefaultProcessRunner();
    runner.setResourceProvider(
        new ResourceProvider(workingDirectory.toString(), new DefaultResourceLoader()));
    return runner.withArguments("sh", "-c", script)
        .readOutputString()
        .run(QuboConfiguration.QUBO, UUID.randomUUID());
  }

  @Test
  void largeErrorOutputDoesNotBlockTheProcess() {
    var result = run("head -c 1000000 /dev/zero | tr '\\0' x >&2; echo done");

    assertTrue(result.success());
    assertEquals("done", result.output().orElseThrow());
  }

  @Test
  void outputThatIsNotUtf8DoesNotFailTheProcess() {
    assertTrue(run("printf 'Gr\\374\\337e'").success());
  }
}
