package io.github.jaouadioussama.pixora.user.config;

import org.springframework.http.HttpStatus;

/**
 * An expected failure of a request that {@link ProblemExceptionHandler} answers as an RFC 9457
 * problem with this status and this stable {@code code}. The detail is shown to the caller, so it
 * must not hold anything private.
 */
public class ProblemException extends RuntimeException {

  private final HttpStatus status;
  private final String code;
  private final String detail;

  public ProblemException(HttpStatus status, String code, String detail) {
    super(detail);
    this.status = status;
    this.code = code;
    this.detail = detail;
  }

  public HttpStatus status() {
    return status;
  }

  public String code() {
    return code;
  }

  public String detail() {
    return detail;
  }
}
