package edu.kit.provideq.formats.sat.converters;

import edu.kit.provideq.formats.core.exceptions.ParseException;
import edu.kit.provideq.formats.sat.formats.dimacs.DimacsCnf;
import edu.kit.provideq.formats.sat.formats.dimacs.Variable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Parser for strings in DIMACS CNF format.
 */
public class StringToDimacsCnf {
  private StringToDimacsCnf() {
  }

  public static DimacsCnf parse(String dimacsCnfString) throws ParseException {
    Map<Integer, String> variableMap = new HashMap<>();
    var clauses = new ArrayList<List<Variable>>();

    int variableCount = -1;
    int clauseCount = -1;

    try {
      for (String rawLine : dimacsCnfString.split("\r\n|\n")) {
        if (rawLine.isBlank()) {
          continue;
        }

        var line = rawLine;
        if (line.charAt(line.length() - 1) == '\r') {
          line = line.substring(0, line.length() - 1);
        }

        var lineSegment = line.split(String.valueOf(DimacsCnf.SEPARATOR));
        switch (lineSegment[0].charAt(0)) {
          case DimacsCnf.COMMENT_START -> parseCommentLine(lineSegment, variableMap);
          case DimacsCnf.PREAMBLE_START -> {
            var preamble = parsePreambleLine(lineSegment);
            variableCount = preamble.variableCount();
            clauseCount = preamble.clauseCount();
          }
          default -> clauses.add(parseClauseLine(lineSegment, variableMap));
        }
      }
    } catch (NumberFormatException e) {
      throw new ParseException(
          "Invalid number in DIMACS CNF input: %s".formatted(e.getMessage()), e);
    }

    if (variableCount != variableMap.size()) {
      throw new ParseException(
          "Count of variables in the header is %d, but the actual count is %d".formatted(
              variableCount, variableMap.size()));
    }

    if (clauseCount != clauses.size()) {
      throw new ParseException(
          "Count of clauses in the header is %d, but the actual count is %d".formatted(
              clauseCount, clauses.size()));
    }

    return new DimacsCnf(clauses);
  }

  /**
   * Parses a comment line declaring a variable name: {@code c <number> <name>}.
   */
  private static void parseCommentLine(
      String[] lineSegment, Map<Integer, String> variableMap) {
    if (lineSegment.length < 3) {
      return;
    }

    Integer number = Integer.parseInt(lineSegment[1]);
    String name =
        String.join(" ", Arrays.copyOfRange(lineSegment, 2, lineSegment.length));
    variableMap.put(number, name);
  }

  /**
   * The variable and clause counts declared by a DIMACS CNF preamble line.
   */
  private record Preamble(int variableCount, int clauseCount) {
  }

  /**
   * Parses the preamble line declaring the variable and clause counts:
   * {@code p cnf <variables> <clauses>}.
   */
  private static Preamble parsePreambleLine(String[] lineSegment) throws ParseException {
    if (!DimacsCnf.CNF_IDENTIFIER.equals(lineSegment[1])) {
      throw new ParseException(
          "Expected DIMACS CNF identifier %s in header, but found %s".formatted(
              DimacsCnf.CNF_IDENTIFIER, lineSegment[1]));
    }

    return new Preamble(
        Integer.parseInt(lineSegment[2]),
        Integer.parseInt(lineSegment[3]));
  }

  /**
   * Parses a clause line; the last token is the terminating 0.
   */
  private static List<Variable> parseClauseLine(
      String[] lineSegment, Map<Integer, String> variableMap) {
    var clause = new ArrayList<Variable>();
    for (int i = 0; i < lineSegment.length - 1; i++) {
      var rawNumber = Integer.parseInt(lineSegment[i]);
      var number = Math.abs(rawNumber);
      var name = variableMap.get(number);

      var isNegated = rawNumber < 0;
      clause.add(new Variable(number, name, isNegated));
    }
    return clause;
  }
}
