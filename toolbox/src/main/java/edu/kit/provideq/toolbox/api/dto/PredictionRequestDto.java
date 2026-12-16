package edu.kit.provideq.toolbox.api.dto;

import java.util.List;

/**
 * Body of {@code POST /problems/{type}/{problemId}/predictions}.
 *
 * @param solverIds the solvers to predict for; all solvers of the problem type when empty.
 */
public record PredictionRequestDto(List<String> solverIds) {
  /**
   * Treats a missing list as "all solvers".
   */
  public PredictionRequestDto {
    solverIds = solverIds == null ? List.of() : List.copyOf(solverIds);
  }
}
