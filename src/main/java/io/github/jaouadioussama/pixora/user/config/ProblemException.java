package io.github.jaouadioussama.pixora.user.config;

import java.net.URI;
import org.jspecify.annotations.Nullable;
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

  private final @Nullable URI type;
  private final @Nullable String title;

  /** A problem without its own {@code type}: it is answered as {@code about:blank}. */
  public ProblemException(HttpStatus status, String code, String detail) {
    super(detail);
    this.status = status;
    this.code = code;
    this.detail = detail;
    this.type = null;
    this.title = null;
  }

  /** A problem with its own entry, {@code type} and {@code title}, in the hub's problem catalog. */
  public ProblemException(HttpStatus status, String code, String detail, URI type, String title) {
    super(detail);
    this.status = status;
    this.code = code;
    this.detail = detail;
    this.type = type;
    this.title = title;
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

  public @Nullable URI type() {
    return type;
  }

  public @Nullable String title() {
    return title;
  }
}
