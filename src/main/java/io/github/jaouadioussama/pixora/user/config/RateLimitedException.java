package io.github.jaouadioussama.pixora.user.config;

import java.time.Duration;
import org.springframework.http.HttpStatus;

/** The caller reached a limit: a {@code 429} problem with a {@code Retry-After} header. */
public class RateLimitedException extends RetryLaterException {

  /**
   * @param retryAfter how long until a request can pass again, rounded up to whole seconds
   */
  public RateLimitedException(String detail, Duration retryAfter) {
    super(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", detail, retryAfter);
  }
}
