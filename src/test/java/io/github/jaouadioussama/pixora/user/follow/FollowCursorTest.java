package io.github.jaouadioussama.pixora.user.follow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class FollowCursorTest {

  private static final String ID = "0192f5e4-7c3a-7d2e-9b1a-3f4c5d6e7f82";

  @Test
  void shouldKeepMicroseconds() {
    FollowCursor cursor =
        new FollowCursor(Instant.parse("2026-12-01T10:15:30.000001Z"), UUID.fromString(ID));

    assertThat(FollowCursor.read(cursor.encode())).isEqualTo(cursor);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "2026-12-01T10:15:30Z",
        "|" + ID,
        "2026-13-01T10:15:30Z|" + ID,
        "2026-12-01T10:15:30Z|not-an-id",
        // UUID.fromString reads both of these.
        "2026-12-01T10:15:30Z|0192f5e4-7c3a-7d2e-9b1a-3f4c5d6e7f",
        "2026-12-01T10:15:30Z|1-1-1-1-1",
        "2026-12-01T10:15:30Z|" + ID + "|more",
        // Instant.parse reads both of these; the database can't hold the first.
        "-1000000000-01-01T00:00:00Z|" + ID,
        "+1000000000-01-01T00:00:00Z|" + ID
      })
  void shouldRefuseAnUnreadableCursor(String content) {
    assertRefused(
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(content.getBytes(StandardCharsets.UTF_8)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"garbage!", "%%%", "a"})
  void shouldRefuseWhatIsNotBase64(String cursor) {
    assertRefused(cursor);
  }

  private static void assertRefused(String cursor) {
    assertThatThrownBy(() -> FollowCursor.read(cursor))
        .isInstanceOfSatisfying(
            ProblemException.class,
            problem -> {
              assertThat(problem.status().value()).isEqualTo(400);
              assertThat(problem.code()).isEqualTo("BAD_REQUEST");
            });
  }
}
