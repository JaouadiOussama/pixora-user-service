package io.github.jaouadioussama.pixora.user.photo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.config.RetryLaterException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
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

  /** Lets the slow work of a test end. */
  private final CountDownLatch finish = new CountDownLatch(1);

  private final AtomicBoolean started = new AtomicBoolean();

  @AfterEach
  void endSlowWork() {
    finish.countDown();
  }

  @Test
  void shouldReturnTheResultOfTheWork() {
    var processing = processing(SHORT, LONG);

    assertThat(processing.run(() -> "done")).isEqualTo("done");
  }

  @Test
  void shouldAnswerBusyAndNeverStartTheWorkWhenThePermitStaysTaken() throws Exception {
    var processing = new PhotoProcessing();
    occupy(processing);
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
  void shouldRunTheWorkWhenThePermitIsFreedDuringTheWait() throws Exception {
    var processing = processing(LONG, LONG);
    occupy(processing);
    finishAfter(Duration.ofMillis(200));

    assertThat(processing.run(() -> "next")).isEqualTo("next");
  }

  @Test
  void shouldSayToRetryAfterAtLeastOneSecond() throws Exception {
    var processing = processing(Duration.ZERO, LONG);
    occupy(processing);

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
  void shouldCountTheWaitForThePermitInTheTimeLimit() throws Exception {
    var processing = processing(LONG, Duration.ofMillis(1500));
    var release = new CountDownLatch(1);
    occupy(processing, release);
    countDownAfter(release, Duration.ofSeconds(1));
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

    finish.countDown();
    assertThat(processing.run(() -> "next")).isEqualTo("next");
  }

  @Test
  void shouldPassOnTheExceptionOfTheWorkAndFreeThePermit() {
    var processing = processing(Duration.ZERO, LONG);
    var refusal = new ProblemException(HttpStatus.BAD_REQUEST, "PHOTO_UNSUPPORTED", "No.");

    assertThatThrownBy(
            () ->
                processing.run(
                    () -> {
                      throw refusal;
                    }))
        .isSameAs(refusal);
    assertThat(processing.run(() -> "next")).isEqualTo("next");
  }

  @Test
  void shouldPassOnAnErrorOfTheWorkAndFreeThePermit() {
    var processing = processing(Duration.ZERO, LONG);
    var error = new OutOfMemoryError("too large");

    assertThatThrownBy(
            () ->
                processing.run(
                    () -> {
                      throw error;
                    }))
        .isSameAs(error);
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
  void shouldAnswerBusyWhenInterruptedWhileWaitingForThePermit() throws Exception {
    var processing = processing(LONG, LONG);
    occupy(processing);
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

  /** Takes the permit with work that runs until the test ends. */
  private void occupy(PhotoProcessing processing) throws InterruptedException {
    occupy(processing, finish);
  }

  /** Takes the permit with work that runs until {@code release} opens. */
  private static void occupy(PhotoProcessing processing, CountDownLatch release)
      throws InterruptedException {
    var running = new CountDownLatch(1);
    Supplier<String> work =
        () -> {
          running.countDown();
          return await(release);
        };
    Thread.ofVirtual().start(() -> processing.run(work));
    running.await();
  }

  private String slowWork() {
    return await(finish);
  }

  private String markStarted() {
    started.set(true);
    return "started";
  }

  private void finishAfter(Duration delay) {
    countDownAfter(finish, delay);
  }

  private static void countDownAfter(CountDownLatch latch, Duration delay) {
    Thread.ofVirtual()
        .start(
            () -> {
              try {
                Thread.sleep(delay);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              latch.countDown();
            });
  }

  /** Like native decoding, this doesn't stop on an interrupt. */
  private static String await(CountDownLatch latch) {
    boolean interrupted = false;
    while (true) {
      try {
        latch.await();
        break;
      } catch (InterruptedException e) {
        interrupted = true;
      }
    }
    if (interrupted) {
      Thread.currentThread().interrupt();
    }
    return "finished";
  }
}
