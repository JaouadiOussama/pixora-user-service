package io.github.jaouadioussama.pixora.user.follow;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * The position of the last person sent: when the follow was made, with all its microseconds, and
 * the person's id. Clients see it encoded and treat it as opaque, but it comes back from them, so
 * reading it trusts nothing.
 */
record FollowCursor(Instant createdAt, UUID userId) {

  /** Before every row: where the first page starts. */
  static final FollowCursor START =
      new FollowCursor(Instant.parse("9999-12-31T23:59:59Z"), new UUID(-1, -1));

  String encode() {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString((createdAt + "|" + userId).getBytes(StandardCharsets.UTF_8));
  }

  /**
   * @throws ProblemException {@code 400} unless this is exactly a cursor that {@link #encode} wrote
   *     for a time the database can hold
   */
  static FollowCursor read(String cursor) {
    try {
      String content = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
      int separator = content.indexOf('|');
      if (separator > 0) {
        FollowCursor read =
            new FollowCursor(
                Instant.parse(content.substring(0, separator)),
                UUID.fromString(content.substring(separator + 1)));
        // Writing it again catches the short forms that UUID.fromString accepts.
        if (read.encode().equals(cursor)
            && !read.createdAt().isBefore(Instant.EPOCH)
            && !read.createdAt().isAfter(START.createdAt())) {
          return read;
        }
      }
    } catch (IllegalArgumentException | DateTimeException _) {
      // Answered below.
    }
    throw new ProblemException(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "The cursor can't be read.");
  }
}
