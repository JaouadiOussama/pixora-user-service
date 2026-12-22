package io.github.jaouadioussama.pixora.user.profile;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Checks a text the user typed as ADR-0029 says, in place of {@code @Size}. Put it on the value
 * that {@link UserText#clean} returned; {@code null} passes. The message of a violation is the name
 * of its {@link UserText.Problem}: {@code TOO_LONG} or {@code INVALID_CHARACTERS}.
 */
@Documented
@Constraint(validatedBy = UserTextLimitValidator.class)
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@interface UserTextLimit {

  /** The limit, in characters as a person sees them. */
  int max();

  UserText.Lines lines();

  /** Not used: the validator sets the message to the problem's name. */
  String message() default "";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}
