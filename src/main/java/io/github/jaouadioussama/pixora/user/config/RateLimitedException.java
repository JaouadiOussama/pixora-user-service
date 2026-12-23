package io.github.jaouadioussama.pixora.user.config;

import java.time.Duration;
import org.springframework.http.HttpStatus;

/** The caller reached a limit: a {@code 429} problem with a {@code Retry-After} header. */
public class RateLimitedException extends ProblemException {

  private final long retryAfterSeconds;

  /**
   * @param retryAfter how long until a request can pass again, rounded up to whole seconds
   */
  public RateLimitedException(String detail, Duration retryAfter) {
    super(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", detail);
    this.retryAfterSeconds = Math.max(1, retryAfter.plusNanos(999_999_999).toSeconds());
  }

  public long retryAfterSeconds() {
    return retryAfterSeconds;
  }
}
