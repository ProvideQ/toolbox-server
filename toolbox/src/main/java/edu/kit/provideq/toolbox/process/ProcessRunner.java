package edu.kit.provideq.toolbox.process;

import edu.kit.provideq.toolbox.ResourceProvider;
import edu.kit.provideq.toolbox.exception.ConversionException;
import edu.kit.provideq.toolbox.meta.ProblemType;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

/**
 * Runs a process to solve a problem.
 * Accepts a ProcessBuilder to configure the process that should be run.
 * Aspects about the process creation can be modified via builder pattern.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class ProcessRunner {
  /**
   * Placeholder for the problem directory path in the process arguments.
   */
  public static final String PROBLEM_DIRECTORY_PATH = "PROBLEM_DIRECTORY_PATH";
  /**
   * Placeholder for the input file path in the process arguments.
   */
  public static final String INPUT_FILE_PATH = "INPUT_FILE_PATH";
  /**
   * Placeholder for another input file path in the process arguments.
   */
  public static final String INPUT_FILE_PATH2 = "INPUT_FILE_PATH2";
  /**
   * Placeholder for the output file path in the process arguments.
   */
  public static final String OUTPUT_FILE_PATH = "OUTPUT_FILE_PATH";

  /**
   * The default name of the input file.
   * Note that the executed process NEEDs to use this exact name.
   */
  private static final String INPUT_FILE_NAME = "input";

  /**
   * The default name of the output file.
   * Note that the executed process NEEDs to use this exact name.
   */
  private static final String OUTPUT_FILE_NAME = "output";

  /**
   * The name of the trace file inside the problem directory.
   */
  private static final String TRACE_FILE_NAME = "trace.csv";

  private static final Logger LOGGER = LoggerFactory.getLogger(ProcessRunner.class);

  /**
   * Exit code by which a process rejects its input ({@code EX_DATAERR} from sysexits.h).
   * The solve then ends as an invalid input instead of an error.
   */
  public static final int INVALID_INPUT_EXIT_CODE = 65;

  protected final ProcessBuilder processBuilder;
  protected final List<BiFunction<ProblemType<?, ?>, UUID, Optional<Exception>>> preProcessors;
  protected final List<BiFunction<ProblemType<?, ?>, UUID, Optional<Exception>>> postProcessors;
  protected final List<UnaryOperator<String>> argumentTransformers;
  protected ResourceProvider resourceProvider;
  /**
   * The directory of the problem that is being solved.
   * Only set when the run method is called.
   */
  private String problemDirectory;
  private boolean recordsTrace;
  /**
   * Wall-clock limit of the process; zero means no limit.
   */
  private Duration timeout = Duration.ZERO;

  public ProcessRunner(ProcessBuilder processBuilder) {
    this.processBuilder = processBuilder;
    this.preProcessors = new ArrayList<>();
    this.postProcessors = new ArrayList<>();
    this.argumentTransformers = new ArrayList<>();
    argumentTransformers.add(x ->
        x.replace(PROBLEM_DIRECTORY_PATH, problemDirectory));
  }

  protected static ProcessBuilder createGenericProcessBuilder(
      String executableName,
      String directory,
      String scriptName) {
    String[] commands = new String[2];
    commands[0] = executableName;
    commands[1] = scriptName;

    return new ProcessBuilder()
        .directory(new File(directory))
        .command(commands);
  }

  @Autowired
  public void setResourceProvider(ResourceProvider resourceProvider) {
    this.resourceProvider = resourceProvider;
  }

  @Autowired
  public void setTimeout(@Value("${provideq.process.timeout:0s}") Duration timeout) {
    this.timeout = timeout;
  }

  /**
   * Writes the input data to a default input file.
   *
   * @param inputData The input data to be written to the input file.
   * @return ProcessRunner instance for chaining.
   */
  public ProcessRunner writeInputFile(String inputData) {
    return writeInputFile(inputData, INPUT_FILE_NAME);
  }

  /**
   * Writes the input data to a specific input file.
   *
   * @param inputData     The input data to be written to the input file.
   * @param inputFileName The name of the file to write the input data to.
   * @return ProcessRunner instance for chaining.
   */
  public ProcessRunner writeInputFile(String inputData, String inputFileName) {
    return writeInputFile(inputData, inputFileName, INPUT_FILE_PATH);
  }

  /**
   * Writes the input data to a specific input file.
   *
   * @param inputData     The input data to be written to the input file.
   * @param inputFileName The name of the file to write the input data to.
   * @param inputFilePathPlaceholder The placeholder to be replaced with the input
   *                                 file path in the arguments.
   * @return ProcessRunner instance for chaining.
   */
  public ProcessRunner writeInputFile(String inputData,
                                      String inputFileName,
                                      String inputFilePathPlaceholder) {
    // Add at the beginning of the pre-processors list
    // This ensures that the argument transformers are applied for every argument
    preProcessors.add(0, (problemType, solutionId) -> {
      var inputFilePath = Paths.get(problemDirectory, inputFileName);
      var normalizedInputFilePath = inputFilePath.toString().replace("\\", "/");

      // Write the input data to an input file
      try {
        Files.writeString(inputFilePath, inputData);
      } catch (IOException e) {
        return Optional.of(new IOException(
            "Error: The input data couldn't be written to %s:%n%s".formatted(
                normalizedInputFilePath, e.getMessage()),
            e));
      }

      // Add support for replacing the input file path in the arguments
      argumentTransformers.add(
          argument -> argument.replace(inputFilePathPlaceholder, normalizedInputFilePath));

      return Optional.empty();
    });

    return this;
  }

  /**
   * Reads the output data from the process console output.
   *
   * @return ProcessRunner instance for chaining.
   */
  public ProcessRunnerExecutor<String> readOutputString() {
    return getExecutor((processOutput, processError) -> new ProcessResult<>(
            true,
            Optional.of(processOutput),
            Optional.empty()
        )
    );
  }

  /**
   * Reads the output data from a default output file.
   *
   * @return ProcessRunner instance for chaining.
   */
  public ProcessRunnerExecutor<String> readOutputFile() {
    return readOutputFile(OUTPUT_FILE_NAME);
  }

  /**
   * Reads the output data from a specific output file.
   *
   * @param outputFileName The name of the file to read the output data from.
   * @return ProcessRunner instance for chaining.
   */
  public ProcessRunnerExecutor<String> readOutputFile(String outputFileName) {
    return readOutputFile(outputFileName, new SimpleProcessResultReader());
  }

  /**
   * Reads the output data from a default output file using a custom reader.
   *
   * @param reader The reader to use to read the output data.
   * @param <T>    The type of the output data.
   * @return ProcessRunner instance for chaining.
   */
  public <T> ProcessRunnerExecutor<T> readOutputFile(ProcessResultReader<T> reader) {
    return readOutputFile(OUTPUT_FILE_NAME, reader);
  }

  /**
   * Reads the output data from a specific output file using a custom reader.
   *
   * @param outputFileName The name of the file to read the output data from.
   * @param reader         The reader to use to read the output data.
   * @param <T>            The type of the output data.
   * @return ProcessRunner instance for chaining.
   */
  public <T> ProcessRunnerExecutor<T> readOutputFile(String outputFileName,
                                                     ProcessResultReader<T> reader) {
    // Add at the beginning of the pre-processors list
    // This ensures that the argument transformers are applied for every argument
    preProcessors.add(0, (problemType, solutionId) -> {
      var outputFile = Paths.get(problemDirectory, outputFileName);
      var normalizedOutputFilePath = outputFile.toString().replace("\\", "/");

      // Add support for replacing the output file path in the arguments
      argumentTransformers.add(
          argument -> argument.replace(OUTPUT_FILE_PATH, normalizedOutputFilePath));

      return Optional.empty();
    });

    return getExecutor((processOutput, processError) -> {
      Path outputFilePath = Path.of(problemDirectory, outputFileName);
      ProcessResult<T> result = reader.read(outputFilePath, Path.of(problemDirectory));

      if (!result.success()) {
        return new ProcessResult<>(
            false,
            result.output(),
            result.errorOutput().isPresent()
                ? Optional.of(result.errorOutput().get()
                + "%nCommand Output: %s".formatted(processOutput))
                : Optional.empty()
        );
      }

      // Return the output
      return result;
    });
  }

  /**
   * Adds an environment variable to the process.
   *
   * @param key   The key of the environment variable.
   * @param value The value of the environment variable.
   * @return ProcessRunner instance for chaining.
   */
  public ProcessRunner withEnvironmentVariable(String key, String value) {
    preProcessors.add((problemType, solutionId) -> {
      processBuilder.environment().put(key, value);
      return Optional.empty();
    });

    return this;
  }

  /**
   * Adds arguments to the process.
   *
   * @param arguments The arguments to add to the process.
   * @return ProcessRunner instance for chaining.
   */
  public ProcessRunner withArguments(String... arguments) {
    preProcessors.add((problemType, solutionId) -> {
      for (String argument : arguments) {
        for (var transformer : argumentTransformers) {
          argument = transformer.apply(argument);
        }

        addCommand(argument);
      }

      return Optional.empty();
    });

    return this;
  }

  /**
   * Makes a solver script record its anytime trace: passes {@code --trace-file} to the script
   * and attaches the rows it writes to the process result.
   *
   * @return ProcessRunner instance for chaining.
   */
  public ProcessRunner withTrace() {
    recordsTrace = true;
    return withArguments("--trace-file", PROBLEM_DIRECTORY_PATH + "/" + TRACE_FILE_NAME);
  }

  /**
   * Reads the recorded trace. It is extra information, not part of the result: a missing or
   * broken one never fails a solve.
   */
  private List<Map<String, Double>> readTrace() {
    try {
      return SolverTraceReader.read(Path.of(problemDirectory, TRACE_FILE_NAME));
    } catch (IOException e) {
      LOGGER.warn("Could not read the trace in {}: {}", problemDirectory, e.getMessage());
      return List.of();
    }
  }

  protected void addCommand(String command) {
    List<String> existingCommands = processBuilder.command();
    existingCommands.add(command);
    processBuilder.command(existingCommands);
  }

  protected <T> ProcessRunnerExecutor<T> getExecutor(
      BiFunction<String, String, ProcessResult<T>> outputProcessor) {
    var executor = getExecutorWithoutTrace(outputProcessor);
    return (problemType, solutionId) -> {
      var result = executor.run(problemType, solutionId);
      return recordsTrace && problemDirectory != null
          ? new ProcessResult<>(
              result.success(), result.output(), result.errorOutput(), readTrace())
          : result;
    };
  }

  private <T> ProcessRunnerExecutor<T> getExecutorWithoutTrace(
      BiFunction<String, String, ProcessResult<T>> outputProcessor) {
    return (problemType, solutionId) -> {
      // Retrieve the problem directory
      try {
        problemDirectory = resourceProvider
            .getProblemDirectory(problemType, solutionId)
            .getAbsolutePath();
      } catch (IOException e) {
        return new ProcessResult<>(
            false,
            Optional.empty(),
            Optional.of("Error: The problem directory couldn't be retrieved:%n%s".formatted(
                e.getMessage()))
        );
      }

      // Run pre-processors
      var exceptions = preProcessors.stream()
          .map(preProcessor -> preProcessor.apply(problemType, solutionId))
          .filter(Optional::isPresent)
          .map(Optional::get)
          .toList();

      if (!exceptions.isEmpty()) {
        var msg = String.join(", ", exceptions.stream().map(Throwable::getMessage).toList());
        return new ProcessResult<>(
            false,
            Optional.empty(),
            Optional.of("Error: %s problem couldn't be prepared:%n%s".formatted(
                problemType.getId(), msg)));
      }

      // Run the process
      String processOutput;
      String processError;
      int processExitCode;
      try {
        // output goes to files, so a full pipe cannot block the process
        var outputFile = Path.of(problemDirectory, "process-stdout.log");
        var errorFile = Path.of(problemDirectory, "process-stderr.log");
        processBuilder.directory(new File(System.getProperty("user.dir")))
            .redirectOutput(outputFile.toFile())
            .redirectError(errorFile.toFile());
        Process process = processBuilder.start();

        if (timeout.isPositive() && !process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
          process.descendants().forEach(ProcessHandle::destroyForcibly);
          process.destroyForcibly();
          return new ProcessResult<>(false, Optional.empty(), Optional.of(
              "%s problem couldn't be solved, process timed out after %s".formatted(
                  problemType.getId(), timeout)));
        }
        processExitCode = process.waitFor();

        processOutput = resourceProvider.readStream(Files.newInputStream(outputFile));
        processError = resourceProvider.readStream(Files.newInputStream(errorFile));
      } catch (IOException e) {
        return new ProcessResult<>(
            false,
            Optional.empty(),
            Optional.of(
                "Solving %s problem resulted in IO Exception:%n%s".formatted(problemType.getId(),
                    e.getMessage())
            )
        );
      } catch (InterruptedException e) {
        // interrupt current thread:
        Thread.currentThread().interrupt();
        return new ProcessResult<>(
            false, Optional.empty(),
            Optional.of("Thread InterruptedException while running process\n"
                + e.getMessage())
        );
      }

      if (processExitCode == INVALID_INPUT_EXIT_CODE) {
        throw new ConversionException("%s solver rejected the input:%n%s".formatted(
            problemType.getId(), processError));
      }

      // Return prematurely if the process failed
      if (processExitCode != 0) {
        return new ProcessResult<>(
            false,
            Optional.empty(),
            Optional.of(
                "%s problem couldn't be solved, process failed with exit code %s:%n%s".formatted(
                    problemType.getId(),
                    processExitCode,
                    processOutput + processError)));
      }

      // Run pre-processors
      for (var postProcessor : postProcessors) {
        Optional<Exception> exception = postProcessor.apply(problemType, solutionId);
        if (exception.isPresent()) {
          return new ProcessResult<>(
              false,
              Optional.empty(),
              Optional.of("Error: %s problem couldn't be post-processed:%n%s".formatted(
                  problemType.getId(), exception.get().getMessage()))
          );
        }
      }

      return outputProcessor.apply(processOutput, processError);
    };
  }
}
