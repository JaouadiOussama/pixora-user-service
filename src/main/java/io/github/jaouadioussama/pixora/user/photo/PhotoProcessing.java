package io.github.jaouadioussama.pixora.user.photo;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.config.RetryLaterException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Processes one photo at a time per instance, and gives up on time (ADR-0030, section 4). The
 * service's memory is sized for one photo (ADR-0032, section 3), so the permit is only free again
 * once the work has really stopped: native decoding can't be interrupted.
 */
@Component
class PhotoProcessing {

  private static final Duration PERMIT_WAIT = Duration.ofSeconds(2);
  private static final Duration TIME_LIMIT = Duration.ofSeconds(60);

  private final Semaphore permit = new Semaphore(1);
  private final Duration permitWait;
  private final Duration timeLimit;
  private final Executor executor;

  /**
   * The work runs on a platform thread, not on a virtual one (ADR-0038): decoding never blocks, so
   * on a virtual thread it would keep its carrier until it is done. On one CPU that stalls every
   * other request, the caller that should give up included.
   */
  @Autowired
  PhotoProcessing() {
    this(
        PERMIT_WAIT,
        TIME_LIMIT,
        task -> Thread.ofPlatform().daemon().name("photo-processing").start(task));
  }

  PhotoProcessing(Duration permitWait, Duration timeLimit, Executor executor) {
    this.permitWait = permitWait;
    this.timeLimit = timeLimit;
    this.executor = executor;
  }

  /**
   * Runs the work on its own thread once no other photo is being processed. That thread doesn't
   * have the caller's security context or transaction.
   *
   * @return what the work returns
   * @throws RetryLaterException busy: the work never started
   * @throws GaveUpException the time limit, the wait included, passed: the work goes on and may
   *     still succeed
   */
  <T> T run(Supplier<T> work) {
    long start = System.nanoTime();
    takePermit();
    CompletableFuture<T> outcome = start(work);
    return result(outcome, timeLimit.toNanos() - (System.nanoTime() - start));
  }

  private void takePermit() {
    boolean taken = false;
    try {
      taken = permit.tryAcquire(permitWait.toNanos(), TimeUnit.NANOSECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    if (!taken) {
      throw new RetryLaterException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "SERVICE_UNAVAILABLE",
          "Another photo is being processed, retry shortly.",
          permitWait);
    }
  }

  /** The work's thread releases the permit, also when nobody waits for the result any more. */
  private <T> CompletableFuture<T> start(Supplier<T> work) {
    boolean started = false;
    try {
      // Released inside the task, so the permit is free by the time the caller has the result.
      CompletableFuture<T> outcome =
          CompletableFuture.supplyAsync(
              () -> {
                try {
                  return work.get();
                } finally {
                  permit.release();
                }
              },
              executor);
      started = true;
      return outcome;
    } finally {
      if (!started) {
        permit.release();
      }
    }
  }

  private static <T> T result(CompletableFuture<T> outcome, long nanosLeft) {
    try {
      return outcome.get(nanosLeft, TimeUnit.NANOSECONDS);
    } catch (TimeoutException e) {
      throw new GaveUpException(outcome);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new GaveUpException(outcome);
    } catch (ExecutionException e) {
      if (e.getCause() instanceof Error error) {
        throw error;
      }
      // A Supplier throws nothing checked.
      throw (RuntimeException) e.getCause();
    }
  }

  /**
   * The caller stopped waiting for the result. Unlike "busy", the work did start: there is no
   * {@code Retry-After}, and the upload is used up.
   */
  static final class GaveUpException extends ProblemException {

    private final transient CompletableFuture<?> abandoned;

    private GaveUpException(CompletableFuture<?> abandoned) {
      super(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "The photo could not be saved.");
      this.abandoned = abandoned;
    }

    /** Calls the handler if the abandoned work fails, now if it already has. */
    void onAbandonedFailure(Consumer<Throwable> handler) {
      var _ =
          abandoned.whenComplete(
              (_, failure) -> {
                if (failure != null) {
                  handler.accept(failure);
                }
              });
    }
  }
}
