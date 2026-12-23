package io.github.jaouadioussama.pixora.user.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.jaouadioussama.pixora.user.config.ValidationFailedException.FieldError;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ProfilePatchTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Test
  void shouldTellAbsentMembersFromRemovedOnes() {
    ProfilePatch absent = patch("{}");
    ProfilePatch removed = patch("{\"displayName\": \"  \", \"bio\": null}");

    assertThat(absent.setsDisplayName()).isFalse();
    assertThat(absent.setsBio()).isFalse();
    assertThat(removed.setsDisplayName()).isTrue();
    assertThat(removed.setsBio()).isTrue();
    assertThat(removed.displayName()).isNull();
    assertThat(removed.bio()).isNull();
  }

  @Test
  void shouldCleanEachValueForItsKindOfField() {
    ProfilePatch patch =
        patch("{\"displayName\": \"  Sara K  \", \"bio\": \"\\r\\nOne\\r\\nTwo \"}");

    assertThat(patch.displayName()).isEqualTo("Sara K");
    assertThat(patch.bio()).isEqualTo("One\nTwo");
    assertThat(patch.errors()).isEmpty();
  }

  @Test
  void shouldReportUnknownMembersAndWrongTypes() {
    ProfilePatch patch = patch("{\"username\": \"x\", \"displayName\": 7, \"bio\": [\"a\"]}");

    assertThat(patch.errors())
        .extracting(FieldError::field, FieldError::code)
        .containsExactly(
            tuple("username", "UNKNOWN_FIELD"),
            tuple("displayName", "INVALID_TYPE"),
            tuple("bio", "INVALID_TYPE"));
    assertThat(patch.setsDisplayName()).isFalse();
    assertThat(patch.setsBio()).isFalse();
  }

  private static ProfilePatch patch(String json) {
    return ProfilePatch.from(JSON.readTree(json));
  }
}
