package edu.kit.provideq.toolbox.prediction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SolverTraceReaderTest {
  @TempDir
  Path directory;

  @Test
  void readsEveryRowByColumnName() throws IOException {
    var file = directory.resolve("trace.csv");
    Files.writeString(file, """
        step,elapsed_sec,best_in_batch_energy,expected_energy
        1,2.5,-28.86,-26.29
        2,2.6,-28.86,-14.43
        """);

    var trace = SolverTraceReader.read(file);

    assertEquals(2, trace.size());
    assertEquals(2.0, trace.get(1).get("step"));
    assertEquals(-14.43, trace.get(1).get("expected_energy"));
  }

  @Test
  void missingOrEmptyFileIsEmptyTrace() throws IOException {
    assertTrue(SolverTraceReader.read(directory.resolve("none.csv")).isEmpty());
    var empty = directory.resolve("empty.csv");
    Files.writeString(empty, "");
    assertTrue(SolverTraceReader.read(empty).isEmpty());
  }

  @Test
  void incompleteRowIsAnError() throws IOException {
    var file = directory.resolve("incomplete.csv");
    Files.writeString(file, "step,quality\n1,0.5\n2\n");
    assertThrows(IOException.class, () -> SolverTraceReader.read(file));
  }

  @Test
  void malformedRowIsAnError() throws IOException {
    var file = directory.resolve("bad.csv");
    Files.writeString(file, "step,quality\n1,0.5\n2,not-a-number\n");
    assertThrows(IOException.class, () -> SolverTraceReader.read(file));
  }
}
