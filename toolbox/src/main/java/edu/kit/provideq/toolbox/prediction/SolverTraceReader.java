package edu.kit.provideq.toolbox.prediction;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the anytime trace a solver script writes with {@code --trace-file}: a CSV with a header
 * row and numeric columns, e.g. {@code step,elapsed_sec,best_in_batch_energy,expected_energy}.
 */
public final class SolverTraceReader {
  /**
   * The trace file's name inside a solve's problem directory.
   */
  public static final String TRACE_FILE_NAME = "trace.csv";

  private SolverTraceReader() {
    throw new UnsupportedOperationException("Utility class");
  }

  /**
   * One map per row, column name to value. A missing or empty file is an empty trace: a solver
   * that failed before its first step wrote nothing, and that is not an error of the trace.
   *
   * @throws IOException if the file exists but cannot be read or holds a non-numeric value.
   */
  public static List<Map<String, Double>> read(Path traceFile) throws IOException {
    if (!Files.isRegularFile(traceFile)) {
      return List.of();
    }
    List<String> lines = Files.readAllLines(traceFile).stream()
        .filter(line -> !line.isBlank())
        .toList();
    if (lines.isEmpty()) {
      return List.of();
    }

    String[] header = lines.get(0).split(",");
    var rows = new ArrayList<Map<String, Double>>();
    for (String line : lines.subList(1, lines.size())) {
      String[] cells = line.split(",");
      if (cells.length != header.length) {
        throw new IOException("Trace row has %d cells, header has %d: %s"
            .formatted(cells.length, header.length, line));
      }
      var row = new LinkedHashMap<String, Double>();
      for (int column = 0; column < header.length; column++) {
        try {
          row.put(header[column].trim(), Double.parseDouble(cells[column].trim()));
        } catch (NumberFormatException e) {
          throw new IOException("Non-numeric trace value: " + cells[column], e);
        }
      }
      rows.add(row);
    }
    return rows;
  }
}
