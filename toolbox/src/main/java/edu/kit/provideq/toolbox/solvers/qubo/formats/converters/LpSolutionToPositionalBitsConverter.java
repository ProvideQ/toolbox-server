package edu.kit.provideq.toolbox.solvers.qubo.formats.converters;

import edu.kit.provideq.formats.core.Format;
import edu.kit.provideq.formats.core.converters.ContextConverter;
import edu.kit.provideq.formats.core.exceptions.FormatException;
import edu.kit.provideq.formats.core.exceptions.ParseException;
import edu.kit.provideq.formats.lp.formats.LPSolutionFormat;
import edu.kit.provideq.toolbox.solvers.qubo.formats.PositionalBitsSolutionFormat;
import java.util.LinkedHashSet;

/**
 * Converts an {@link LPSolutionFormat lp-solution} into a
 * {@link PositionalBitsSolutionFormat positional-bits solution}.
 *
 * <p>The conversion requires the problem instance as context: the bits are ordered by
 * the variables declared in the LP file's {@code Binary} section, so the LP problem text
 * is passed to {@link #convert(String, String)}.
 *
 * <p>Example conversion for an LP file declaring {@code Binary x1 x2 x3 x4}:
 * <pre>
 * input:  x1 0        output: 0 1 0 1
 *         x2 1
 *         x3 0
 *         x4 1
 * </pre>
 */
public final class LpSolutionToPositionalBitsConverter
    implements ContextConverter<String, String, String> {
  /**
   * Singleton instance of the converter.
   */
  public static final LpSolutionToPositionalBitsConverter INSTANCE =
      new LpSolutionToPositionalBitsConverter();

  private LpSolutionToPositionalBitsConverter() {
  }

  @Override
  public Format<String> getSource() {
    return LPSolutionFormat.INSTANCE;
  }

  @Override
  public Format<String> getTarget() {
    return PositionalBitsSolutionFormat.INSTANCE;
  }

  @Override
  public Class<String> getContextClass() {
    return String.class;
  }

  @Override
  public String convert(String lpSolution, String lpProblemText) throws FormatException {
    var variables = readBinaryVariables(lpProblemText);
    var assignments = LPSolutionFormat.parseAssignments(lpSolution);

    var bits = new StringBuilder();
    for (var variable : variables) {
      var value = assignments.getOrDefault(variable, 0.0);
      bits.append(value == 0 ? "0" : "1").append(' ');
    }
    return bits.toString().trim();
  }

  /**
   * Reads the variables declared in the LP file's {@code Binary} section, in declaration
   * order.
   */
  static LinkedHashSet<String> readBinaryVariables(String lpText)
      throws FormatException {
    var lines = lpText.split("\r?\n");
    var sectionStart = findBinarySectionStart(lines);
    if (sectionStart < 0) {
      throw new ParseException("LP file declares no variables in a Binary section");
    }

    var variables = readBinarySection(lines, sectionStart);
    if (variables.isEmpty()) {
      throw new ParseException("LP file declares no variables in a Binary section");
    }
    return variables;
  }

  /**
   * Returns the index of the line declaring the {@code Binary} section, or -1 if the LP
   * file declares none.
   */
  private static int findBinarySectionStart(String[] lines) {
    for (var i = 0; i < lines.length; i++) {
      if (lines[i].trim().equalsIgnoreCase("binary")) {
        return i;
      }
    }
    return -1;
  }

  /**
   * Reads the variable names of the {@code Binary} section starting after the given line
   * index, until the section ends with an {@code end} marker or an empty line.
   */
  private static LinkedHashSet<String> readBinarySection(String[] lines, int sectionStart)
      throws FormatException {
    var variables = new LinkedHashSet<String>();
    for (var i = sectionStart + 1; i < lines.length; i++) {
      var trimmed = lines[i].trim();
      if (trimmed.equalsIgnoreCase("end") || trimmed.isEmpty()) {
        return variables;
      }
      if (!trimmed.equalsIgnoreCase("binary")) {
        addBinaryVariables(trimmed, variables);
      }
    }
    return variables;
  }

  private static void addBinaryVariables(String trimmed, LinkedHashSet<String> variables)
      throws FormatException {
    for (var variable : trimmed.split("\\s+")) {
      if (!variables.add(variable)) {
        throw new FormatException("Duplicate variable in Binary section: " + variable);
      }
    }
  }
}
