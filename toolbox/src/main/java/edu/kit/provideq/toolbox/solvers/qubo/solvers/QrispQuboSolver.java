package edu.kit.provideq.toolbox.solvers.qubo.solvers;

import edu.kit.provideq.formats.core.FormattedValue;
import edu.kit.provideq.formats.core.converters.ConversionService;
import edu.kit.provideq.formats.lp.QuboSolutionFamily;
import edu.kit.provideq.formats.lp.formats.LPFormat;
import edu.kit.provideq.formats.lp.formats.LPSolutionFormat;
import edu.kit.provideq.toolbox.ResourceProvider;
import edu.kit.provideq.toolbox.exception.ConversionException;
import edu.kit.provideq.toolbox.meta.RuleProperty;
import edu.kit.provideq.toolbox.meta.RuleType;
import edu.kit.provideq.toolbox.meta.Solution;
import edu.kit.provideq.toolbox.meta.SolverCharacteristics;
import edu.kit.provideq.toolbox.meta.SolvingProperties;
import edu.kit.provideq.toolbox.meta.SubRoutineResolver;
import edu.kit.provideq.toolbox.meta.setting.SolverSetting;
import edu.kit.provideq.toolbox.meta.setting.basic.IntegerSetting;
import edu.kit.provideq.toolbox.prediction.SolverTraceReader;
import edu.kit.provideq.toolbox.process.ProcessRunner;
import edu.kit.provideq.toolbox.process.PythonProcessRunner;
import edu.kit.provideq.toolbox.solvers.qubo.QuboConfiguration;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * {@link QuboConfiguration#QUBO} solver using a Qrisps QAOA implementation.
 */
@Component
public class QrispQuboSolver extends QuboSolver {
  private static final String SETTING_MAX_NUMBER_OF_VARS = "Max Number of Variables";
  private static final int DEFAULT_MAX_NUMBER_OF_VARS = 4;
  private static final Logger LOGGER = LoggerFactory.getLogger(QrispQuboSolver.class);

  private final String scriptPath;
  private final String venv;
  private final int maxSizeGate;
  private final ApplicationContext context;
  private final ResourceProvider resourceProvider;

  @Autowired
  public QrispQuboSolver(
      @Value("${path.qrisp.qubo}") String scriptPath,
      @Value("${venv.qrisp.qubo}") String venv,
      @Value("${provideq.limits.qrisp-qubo.max-size-gate}") int maxSizeGate,
      ApplicationContext context,
      ResourceProvider resourceProvider) {
    this.scriptPath = scriptPath;
    this.venv = venv;
    this.maxSizeGate = maxSizeGate;
    this.context = context;
    this.resourceProvider = resourceProvider;
  }

  @Override
  public String getName() {
    return "(Qrisp) QAOA Solver for QUBOs";
  }

  @Override
  public String getDescription() {
    return "A solver for QUBOs using the Qrisp QAOA implementation.";
  }

  @Override
  public SolverCharacteristics getCharacteristics() {
    return SolverCharacteristics.of(RuleType.SOLVE, RuleProperty.VALID);
  }

  @Override
  public List<SolverSetting> getSolverSettings() {
    return List.of(
        new IntegerSetting(
            SETTING_MAX_NUMBER_OF_VARS,
            "The maximum number of variables that can be passed to the QAOA solver"
                + " which will affect the size of the gate.",
            1,
            maxSizeGate,
            Math.min(DEFAULT_MAX_NUMBER_OF_VARS, maxSizeGate)
        )
    );
  }

  @Override
  public Mono<Solution<QuboSolutionFamily>> solve(
      FormattedValue<?> formattedInput,
      SubRoutineResolver subRoutineResolver,
      SolvingProperties properties,
      ConversionService conversionService
  ) {
    var solution = new Solution<>(this);
    var input = convert(formattedInput, LPFormat.INSTANCE, conversionService);

    // This value will be passed to the python script,
    // it is used to prevent denial of service issues for large simulations.
    // Default value is 4, higher values are possible but might take much longer to simulate.
    int maxNumberOfVariables = properties.<IntegerSetting>getSetting(SETTING_MAX_NUMBER_OF_VARS)
        .map(IntegerSetting::getValue)
        .orElse(Math.min(DEFAULT_MAX_NUMBER_OF_VARS, maxSizeGate));

    if (maxNumberOfVariables < 1) {
      return Mono.error(new IllegalArgumentException("Max number of variables must be at least 1"));
    }
    if (maxNumberOfVariables > maxSizeGate) {
      throw new ConversionException("Max number of variables %d exceeds this server's limit %d"
          .formatted(maxNumberOfVariables, maxSizeGate));
    }

    var processResult = context
        .getBean(PythonProcessRunner.class, scriptPath, venv)
        .withArguments(
            ProcessRunner.INPUT_FILE_PATH,
            "--output-file", ProcessRunner.OUTPUT_FILE_PATH,
            "--size-gate", String.valueOf(maxNumberOfVariables),
            // One row per objective evaluation, sent to the prediction service as feedback.
            "--trace-file",
            ProcessRunner.PROBLEM_DIRECTORY_PATH + "/" + SolverTraceReader.TRACE_FILE_NAME
        )
        .writeInputFile(input, "problem.lp")
        .readOutputFile("problem.bin")
        .run(getProblemType(), solution.getId());

    processResult.applyTo(solution, LPSolutionFormat.INSTANCE, output -> output);
    attachTrace(solution);
    return Mono.just(solution);
  }

  private void attachTrace(Solution<QuboSolutionFamily> solution) {
    // The trace is feedback, not part of the result: a missing or broken one never fails a solve.
    try {
      var traceFile = resourceProvider.getProblemDirectory(getProblemType(), solution.getId())
          .toPath()
          .resolve(SolverTraceReader.TRACE_FILE_NAME);
      solution.setTrace(SolverTraceReader.read(traceFile));
    } catch (IOException e) {
      LOGGER.warn("Could not read the Qrisp trace of solution {}: {}", solution.getId(),
          e.getMessage());
    }
  }
}
