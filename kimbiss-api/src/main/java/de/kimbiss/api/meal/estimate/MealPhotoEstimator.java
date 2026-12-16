package de.kimbiss.api.meal.estimate;

import lombok.RequiredArgsConstructor;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.IntStream;

/**
 * Runs the headless Claude Code CLI installed in the api container on one meal
 * photo. The CLI signs in through {@code CLAUDE_CODE_OAUTH_TOKEN} from the
 * container environment (see the README).
 *
 * Photos are estimated one after another on a single thread: each starts
 * {@link #RUNS} processes of its own, and the server has little memory to spare.
 * ponytail: one photo at a time, a small pool if several users photograph at once.
 */
@RequiredArgsConstructor(staticName = "create")
public final class MealPhotoEstimator {
  /**
   * Estimates per photo, run at once. One run alone scatters: the same plate
   * photographed twice came back a good deal apart. The median of three drops
   * the outlier. ponytail: 3 x the tokens and CLI processes of one photo.
   */
  private static final int RUNS = 3;
  /** Room for a product lookup on the web. */
  private static final long TIMEOUT_SECONDS = 120;
  private static final File WORKING_DIRECTORY =
    new File(System.getProperty("java.io.tmpdir"));

  private final ExecutorService queue = Executors.newSingleThreadExecutor();

  /**
   * The estimate, or a failed future when no run gave one in time. Each step
   * the first run reaches goes to {@code onStep} while it runs. Cancelling
   * {@code run} kills the CLIs, or keeps a queued photo from starting, and
   * fails the future.
   */
  public CompletableFuture<MealEstimate> estimate(
    MealImage image, String language, MealEstimateRun run,
    Consumer<MealEstimateStep> onStep
  ) {
    var prompt = MealEstimatePrompt.create(image, language);
    return CompletableFuture.supplyAsync(() -> median(prompt, run, onStep), queue);
  }

  /**
   * Runs {@link #RUNS} CLIs on the photo at once and keeps the median of the
   * ones that answered; a failure when none did, carrying what one said.
   */
  private MealEstimate median(
    MealEstimatePrompt prompt, MealEstimateRun run,
    Consumer<MealEstimateStep> onStep
  ) {
    try (var readers = Executors.newVirtualThreadPerTaskExecutor()) {
      var pending = IntStream.range(0, RUNS)
        .mapToObj(index -> CompletableFuture.supplyAsync(() -> MealEstimateReply
          .create(run(prompt, MealEstimateStream.create(
            index == 0 ? onStep : _ -> { }), run)), readers))
        .toList();
      var replies = pending.stream()
        .map(reply -> reply.exceptionally(
          failure -> MealEstimateReply.create(String.valueOf(failure))))
        .map(CompletableFuture::join)
        .toList();
      var answered = replies.stream()
        .flatMap(reply -> reply.estimate().stream()).toList();
      if (answered.isEmpty()) {
        throw new IllegalStateException(
          "no estimate, CLI said: " + replies.getFirst().lastLine());
      }
      return MealEstimate.median(answered);
    }
  }

  /**
   * Starts the CLI, writes the photo message to its stdin and reads stdout to
   * the end, line by line so {@code stream} sees each event as it comes. A run past the timeout is killed, which closes the pipe and ends
   * the read with whatever came so far.
   */
  private String run(
    MealEstimatePrompt prompt, MealEstimateStream stream, MealEstimateRun run
  ) {
    try {
      var process = run.start(new ProcessBuilder(prompt.command())
        .directory(WORKING_DIRECTORY)
        .redirectError(ProcessBuilder.Redirect.DISCARD));
      CompletableFuture.delayedExecutor(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .execute(process::destroyForcibly);
      writeStdin(process, prompt.stdinLine());
      return readStdout(process, stream);
    } catch (IOException exception) {
      throw new UncheckedIOException(exception);
    }
  }

  private String readStdout(Process process, MealEstimateStream stream)
    throws IOException {
    var stdout = new StringBuilder();
    try (var reader = new BufferedReader(new InputStreamReader(
      process.getInputStream(), StandardCharsets.UTF_8))) {
      reader.lines().forEach(line -> {
        stream.accept(line);
        stdout.append(line).append('\n');
      });
    }
    return stdout.toString();
  }

  private void writeStdin(Process process, String line) throws IOException {
    try (var stdin = process.getOutputStream()) {
      stdin.write(line.getBytes(StandardCharsets.UTF_8));
    }
  }
}
