package de.kimbiss.api.meal.estimate;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.experimental.Accessors;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

/**
 * One estimate the user can call off while it runs. It holds the CLI processes
 * once started, so a cancel can kill them: the model otherwise keeps spending the
 * subscription's tokens on an answer the app no longer waits for. A cancel
 * that comes before the process starts (the run still queued) keeps it from
 * starting at all.
 */
@RequiredArgsConstructor(staticName = "create")
@Accessors(fluent = true)
public final class MealEstimateRun {
  /** The app's id for this run, empty from an app that cannot cancel. */
  @Getter
  private final String id;
  private final List<Process> processes = new ArrayList<>();
  @Getter
  private volatile boolean cancelled;

  /** Starts the CLI, or refuses when the run was called off before. */
  public synchronized Process start(ProcessBuilder builder) throws IOException {
    if (cancelled) {
      throw new CancellationException("meal estimate cancelled");
    }
    var process = builder.start();
    processes.add(process);
    return process;
  }

  /** Calls the run off and kills its CLIs, which ends the reads of their output. */
  public synchronized void cancel() {
    cancelled = true;
    processes.forEach(Process::destroyForcibly);
  }
}
