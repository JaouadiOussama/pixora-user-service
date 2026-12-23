package io.github.jaouadioussama.pixora.user.config;

import java.util.List;

/** A request with invalid fields, answered as the {@code validation-failed} problem. */
public class ValidationFailedException extends RuntimeException {

  /**
   * One invalid field. The message is for logs and must not repeat what the user typed.
   *
   * @param field the name of the member in the request body
   * @param code a stable code from the hub's problem catalog
   */
  public record FieldError(String field, String code, String message) {}

  private final transient List<FieldError> errors;

  public ValidationFailedException(List<FieldError> errors) {
    super("One or more fields are invalid.");
    this.errors = List.copyOf(errors);
  }

  public List<FieldError> errors() {
    return errors;
  }
}
