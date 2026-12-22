package io.github.jaouadioussama.pixora.user.profile;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.jspecify.annotations.Nullable;

/**
 * Runs {@link UserText#check} for {@link UserTextLimit}. Public because Hibernate Validator creates
 * it by reflection.
 */
public class UserTextLimitValidator implements ConstraintValidator<UserTextLimit, String> {

  private int max;
  private UserText.Lines lines = UserText.Lines.SINGLE;

  @Override
  public void initialize(UserTextLimit limit) {
    max = limit.max();
    lines = limit.lines();
  }

  @Override
  public boolean isValid(@Nullable String value, ConstraintValidatorContext context) {
    UserText.Problem problem = value == null ? null : UserText.check(value, max, lines);
    if (problem == null) {
      return true;
    }
    context.disableDefaultConstraintViolation();
    context.buildConstraintViolationWithTemplate(problem.name()).addConstraintViolation();
    return false;
  }
}
