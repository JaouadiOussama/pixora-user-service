package io.github.jaouadioussama.pixora.user.config;

import java.time.Duration;
import org.springframework.http.HttpStatus;

/** A request that can pass later: a problem with a {@code Retry-After} header. */
public class RetryLaterException extends ProblemException {

  private final long retryAfterSeconds;

  /**
   * @param retryAfter how long until a request can pass again, rounded up to whole seconds, at
   *     least one
   */
  public RetryLaterException(HttpStatus status, String code, String detail, Duration retryAfter) {
    super(status, code, detail);
    this.retryAfterSeconds = Math.max(1, retryAfter.plusNanos(999_999_999).toSeconds());
  }

  public long retryAfterSeconds() {
    return retryAfterSeconds;
  }
}
