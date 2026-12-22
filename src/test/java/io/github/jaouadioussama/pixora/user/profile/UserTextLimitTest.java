package io.github.jaouadioussama.pixora.user.profile;

import static io.github.jaouadioussama.pixora.user.profile.UserText.Lines.MULTI;
import static io.github.jaouadioussama.pixora.user.profile.UserText.Lines.SINGLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

class UserTextLimitTest {

  private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
  private static final Validator VALIDATOR = FACTORY.getValidator();

  private record Texts(
      @UserTextLimit(max = 5, lines = SINGLE) @Nullable String name,
      @UserTextLimit(max = 8, lines = MULTI) @Nullable String bio) {}

  @AfterAll
  static void closeFactory() {
    FACTORY.close();
  }

  @Test
  void shouldPassWhenThereIsNoText() {
    assertThat(VALIDATOR.validate(new Texts(null, null))).isEmpty();
  }

  @Test
  void shouldPassWhenEachTextFitsItsOwnLimitAndLines() {
    assertThat(VALIDATOR.validate(new Texts("Sara👍🏽", "Sara\nK.!"))).isEmpty();
  }

  @Test
  void shouldSayTooLongWhenATextIsOverItsLimit() {
    assertThat(VALIDATOR.validate(new Texts("Sara K", "At dusk, ")))
        .extracting(v -> v.getPropertyPath().toString(), v -> v.getMessage())
        .containsExactlyInAnyOrder(tuple("name", "TOO_LONG"), tuple("bio", "TOO_LONG"));
  }

  @Test
  void shouldSayInvalidCharactersWhenATextHasACharacterItsFieldRefuses() {
    assertThat(VALIDATOR.validate(new Texts("a\nb", "a\u202Eb")))
        .extracting(v -> v.getPropertyPath().toString(), v -> v.getMessage())
        .containsExactlyInAnyOrder(
            tuple("name", "INVALID_CHARACTERS"), tuple("bio", "INVALID_CHARACTERS"));
  }
}
