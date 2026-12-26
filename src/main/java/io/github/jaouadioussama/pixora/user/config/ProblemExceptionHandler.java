package io.github.jaouadioussama.pixora.user.config;

import java.net.URI;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * The one global exception handler (conventions.md section 4.5): every error is an RFC 9457 {@code
 * application/problem+json} with a stable {@code code}. Stack traces, SQL and class names stay in
 * the log. {@code traceId} is added when OpenTelemetry is set up.
 */
@RestControllerAdvice
class ProblemExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(ProblemExceptionHandler.class);

  private static final String UNAUTHENTICATED_DETAIL =
      "Authentication is required to access this resource.";
  private static final String FORBIDDEN_DETAIL = "You are not allowed to access this resource.";
  private static final String INTERNAL_ERROR_DETAIL = "An unexpected error occurred.";
  private static final URI VALIDATION_FAILED_TYPE =
      URI.create(
          "https://github.com/JaouadiOussama/pixora/blob/main/contracts/problem-types.md#validation-failed");

  @ExceptionHandler(AuthenticationException.class)
  ResponseEntity<ProblemDetail> handleAuthentication() {
    return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
        .body(problem(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", UNAUTHENTICATED_DETAIL));
  }

  @ExceptionHandler(AccessDeniedException.class)
  ResponseEntity<ProblemDetail> handleAccessDenied() {
    return ResponseEntity.status(HttpStatus.FORBIDDEN)
        .body(problem(HttpStatus.FORBIDDEN, "FORBIDDEN", FORBIDDEN_DETAIL));
  }

  @ExceptionHandler(ProblemException.class)
  ResponseEntity<ProblemDetail> handleProblem(ProblemException exception) {
    ProblemDetail problem = problem(exception.status(), exception.code(), exception.detail());
    URI type = exception.type();
    if (type != null) {
      problem.setType(type);
      problem.setTitle(exception.title());
    }
    return ResponseEntity.status(exception.status()).body(problem);
  }

  @ExceptionHandler(RateLimitedException.class)
  ResponseEntity<ProblemDetail> handleRateLimited(RateLimitedException exception) {
    return ResponseEntity.status(exception.status())
        .header(HttpHeaders.RETRY_AFTER, Long.toString(exception.retryAfterSeconds()))
        .body(problem(exception.status(), exception.code(), exception.detail()));
  }

  @ExceptionHandler(ValidationFailedException.class)
  ResponseEntity<ProblemDetail> handleInvalidFields(ValidationFailedException exception) {
    ProblemDetail problem =
        problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "One or more fields are invalid.");
    problem.setType(VALIDATION_FAILED_TYPE);
    problem.setTitle("Validation failed");
    problem.setProperty("errors", exception.errors());
    return ResponseEntity.badRequest().body(problem);
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<ProblemDetail> handleUnexpected(Exception exception, WebRequest request) {
    LOG.error("Unexpected error on {}", request.getDescription(false), exception);
    return ResponseEntity.internalServerError().body(internalError());
  }

  /** Every 415 of a PATCH names the patch format, even when the Content-Type can't be parsed. */
  @Override
  protected @Nullable ResponseEntity<Object> handleHttpMediaTypeNotSupported(
      HttpMediaTypeNotSupportedException exception,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    if (request instanceof ServletWebRequest web && web.getHttpMethod() == HttpMethod.PATCH) {
      headers.setAcceptPatch(exception.getSupportedMediaTypes());
    }
    return super.handleHttpMediaTypeNotSupported(exception, headers, status, request);
  }

  /**
   * Gives the errors of Spring MVC itself (404, 405, 415...) the same shape and a {@code code}. A
   * 500 raised by Spring is the same bug as any other: logged, and answered like {@link
   * #handleUnexpected}.
   */
  @Override
  protected @Nullable ResponseEntity<Object> handleExceptionInternal(
      Exception exception,
      @Nullable Object body,
      HttpHeaders headers,
      HttpStatusCode statusCode,
      WebRequest request) {
    if (statusCode.is5xxServerError()) {
      LOG.error("Server error on {}", request.getDescription(false), exception);
    }
    if (statusCode.isSameCodeAs(HttpStatus.INTERNAL_SERVER_ERROR)) {
      return ResponseEntity.status(statusCode).headers(headers).body(internalError());
    }
    @Nullable ResponseEntity<Object> response =
        super.handleExceptionInternal(exception, body, headers, statusCode, request);
    if (response != null && response.getBody() instanceof ProblemDetail problem) {
      problem.setProperty("code", codeOf(statusCode));
    }
    return response;
  }

  private static ProblemDetail internalError() {
    return problem(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", INTERNAL_ERROR_DETAIL);
  }

  private static ProblemDetail problem(HttpStatus status, String code, String detail) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setProperty("code", code);
    return problem;
  }

  private static String codeOf(HttpStatusCode statusCode) {
    HttpStatus status = HttpStatus.resolve(statusCode.value());
    return status == null ? "ERROR" : status.name();
  }
}
