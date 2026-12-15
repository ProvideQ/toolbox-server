package edu.kit.provideq.toolbox.prediction;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;

/**
 * Reads the anytime trace a solver script writes with {@code --trace-file}: a CSV with a header
 * row and numeric columns, e.g. {@code step,elapsed_sec,best_in_batch_energy,expected_energy}.
 */
public final class SolverTraceReader {
  /**
   * The trace file's name inside a solve's problem directory.
   */
  public static final String TRACE_FILE_NAME = "trace.csv";

  /** The first row names the columns. */
  private static final CSVFormat TRACE_FORMAT = CSVFormat.DEFAULT.builder()
      .setHeader()
      .setSkipHeaderRecord(true)
      .setTrim(true)
      .get();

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
    var rows = new ArrayList<Map<String, Double>>();
    try (var parser = CSVParser.parse(traceFile, StandardCharsets.UTF_8, TRACE_FORMAT)) {
      for (var csvRow : parser) {
        if (!csvRow.isConsistent()) {
          throw new IOException("Trace row %d has %d cells instead of %d".formatted(
              csvRow.getRecordNumber(), csvRow.size(), parser.getHeaderNames().size()));
        }
        var row = new LinkedHashMap<String, Double>();
        csvRow.toMap().forEach((column, value) -> row.put(column, Double.valueOf(value)));
        rows.add(row);
      }
    } catch (NumberFormatException e) {
      throw new IOException("Non-numeric value in the trace: " + e.getMessage(), e);
    }
    return rows;
  }
}
