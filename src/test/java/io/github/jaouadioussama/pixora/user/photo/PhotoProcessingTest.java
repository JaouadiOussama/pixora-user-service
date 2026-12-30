package io.github.jaouadioussama.pixora.user.photo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.config.RetryLaterException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.http.HttpStatus;

// On its own thread, so that a test stuck in work that ignores interrupts still fails.
@Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class PhotoProcessingTest {

  private static final Duration SHORT = Duration.ofMillis(100);
  private static final Duration LONG = Duration.ofSeconds(10);

  /** Completing it ends the slow work of a test. */
  private final CompletableFuture<String> finish = new CompletableFuture<>();

  private final AtomicBoolean started = new AtomicBoolean();

  @AfterEach
  void endSlowWork() {
    finish.complete("finished");
  }

  @Test
  void shouldAnswerBusyAndNeverStartTheWorkWhenThePermitStaysTaken() {
    var processing = new PhotoProcessing();
    occupy(processing, finish);
    long before = System.nanoTime();

    var busy =
        catchThrowableOfType(RetryLaterException.class, () -> processing.run(this::markStarted));

    assertThat(Duration.ofNanos(System.nanoTime() - before))
        .isGreaterThanOrEqualTo(Duration.ofSeconds(2));
    assertThat(busy.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(busy.code()).isEqualTo("SERVICE_UNAVAILABLE");
    assertThat(busy.detail()).isEqualTo("Another photo is being processed, retry shortly.");
    assertThat(busy.retryAfterSeconds()).isEqualTo(2);
    assertThat(started).isFalse();
  }

  @Test
  void shouldRunTheWorkOnANamedDaemonPlatformThread() {
    Thread worker = new PhotoProcessing().run(Thread::currentThread);

    assertThat(worker.isVirtual()).isFalse();
    assertThat(worker.isDaemon()).isTrue();
    assertThat(worker.getName()).isEqualTo("photo-processing");
  }

  @Test
  void shouldRunTheWorkWhenThePermitIsFreedDuringTheWait() {
    var processing = processing(LONG, LONG);
    occupy(processing, finish);
    finish.completeOnTimeout("finished", 200, TimeUnit.MILLISECONDS);

    assertThat(processing.run(() -> "next")).isEqualTo("next");
  }

  @Test
  void shouldSayToRetryAfterAtLeastOneSecond() {
    var processing = processing(Duration.ZERO, LONG);
    occupy(processing, finish);

    var busy = catchThrowableOfType(RetryLaterException.class, () -> processing.run(() -> "next"));

    assertThat(busy.retryAfterSeconds()).isEqualTo(1);
  }

  @Test
  void shouldGiveUpWhenTheWorkTakesTooLong() {
    var processing = processing(SHORT, SHORT);

    var gaveUp =
        catchThrowableOfType(
            PhotoProcessing.GaveUpException.class, () -> processing.run(this::slowWork));

    assertThat(gaveUp.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(gaveUp.code()).isEqualTo("SERVICE_UNAVAILABLE");
    assertThat(gaveUp.detail()).isEqualTo("The photo could not be saved.");
    assertThat(gaveUp).isNotInstanceOf(RetryLaterException.class);
  }

  @Test
  void shouldCountTheWaitForThePermitInTheTimeLimit() {
    var processing = processing(LONG, Duration.ofMillis(1500));
    var release = new CompletableFuture<String>();
    occupy(processing, release);
    release.completeOnTimeout("released", 1, TimeUnit.SECONDS);
    long before = System.nanoTime();

    assertThatThrownBy(() -> processing.run(this::slowWork))
        .isInstanceOf(PhotoProcessing.GaveUpException.class);

    // Without the wait in the limit, this would take 1 s of waiting and 1.5 s of work.
    assertThat(Duration.ofNanos(System.nanoTime() - before)).isLessThan(Duration.ofMillis(2200));
  }

  @Test
  void shouldKeepThePermitUntilAbandonedWorkStops() {
    var processing = processing(Duration.ofMillis(500), SHORT);
    assertThatThrownBy(() -> processing.run(this::slowWork))
        .isInstanceOf(PhotoProcessing.GaveUpException.class);

    assertThatThrownBy(() -> processing.run(this::markStarted))
        .isInstanceOf(RetryLaterException.class);
    assertThat(started).isFalse();

    finish.complete("finished");
    assertThat(processing.run(() -> "next")).isEqualTo("next");
  }

  @Test
  void shouldPassOnWhatTheWorkThrowsAndFreeThePermit() {
    var processing = processing(Duration.ZERO, LONG);
    var refusal = new ProblemException(HttpStatus.BAD_REQUEST, "PHOTO_UNSUPPORTED", "No.");
    var error = new OutOfMemoryError("too large");
    Supplier<String> refusing =
        () -> {
          throw refusal;
        };
    Supplier<String> failing =
        () -> {
          throw error;
        };

    assertThatThrownBy(() -> processing.run(refusing)).isSameAs(refusal);
    assertThatThrownBy(() -> processing.run(failing)).isSameAs(error);
    assertThat(processing.run(() -> "next")).isEqualTo("next");
  }

  @Test
  void shouldFreeThePermitWhenTheWorkCannotBeStarted() {
    var error = new OutOfMemoryError("unable to create native thread");
    var failOnce = new AtomicBoolean(true);
    var processing =
        new PhotoProcessing(
            Duration.ZERO,
            LONG,
            task -> {
              if (failOnce.getAndSet(false)) {
                throw error;
              }
              Thread.ofVirtual().start(task);
            });

    assertThatThrownBy(() -> processing.run(() -> "first")).isSameAs(error);
    assertThat(processing.run(() -> "next")).isEqualTo("next");
  }

  @Test
  void shouldAnswerBusyWhenInterruptedWhileWaitingForThePermit() {
    var processing = processing(LONG, LONG);
    occupy(processing, finish);
    Thread.currentThread().interrupt();

    assertThatThrownBy(() -> processing.run(this::markStarted))
        .isInstanceOf(RetryLaterException.class);
    assertThat(Thread.interrupted()).isTrue();
    assertThat(started).isFalse();
  }

  @Test
  void shouldGiveUpWhenInterruptedWhileTheWorkRuns() {
    var processing = processing(SHORT, LONG);
    Thread caller = Thread.currentThread();

    assertThatThrownBy(
            () ->
                processing.run(
                    () -> {
                      caller.interrupt();
                      return slowWork();
                    }))
        .isInstanceOf(PhotoProcessing.GaveUpException.class);
    assertThat(Thread.interrupted()).isTrue();
  }

  private static PhotoProcessing processing(Duration permitWait, Duration timeLimit) {
    return new PhotoProcessing(permitWait, timeLimit, task -> Thread.ofVirtual().start(task));
  }

  /** Takes the permit with work that runs until {@code release} completes. */
  private static void occupy(PhotoProcessing processing, CompletableFuture<String> release) {
    var running = new CompletableFuture<String>();
    Supplier<String> work =
        () -> {
          running.complete("running");
          return release.join();
        };
    Thread.ofVirtual().start(() -> processing.run(work));
    running.join();
  }

  /** Like native decoding, {@code join} doesn't stop on an interrupt. */
  private String slowWork() {
    return finish.join();
  }

  private String markStarted() {
    started.set(true);
    return "started";
  }
}
