package io.github.jaouadioussama.pixora.user.follow;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.profile.ProfileService;
import io.github.jaouadioussama.pixora.user.profile.UserSummary;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** A page of a follow list, in three queries whatever its size. */
@Service
class FollowListService {

  private static final int MAX_LIMIT = 100;

  private final ProfileService profiles;
  private final FollowRepository repository;

  FollowListService(ProfileService profiles, FollowRepository repository) {
    this.profiles = profiles;
    this.repository = repository;
  }

  UserPage followers(String username, int limit, @Nullable String cursor) {
    return page(username, limit, cursor, repository::followers);
  }

  UserPage following(String username, int limit, @Nullable String cursor) {
    return page(username, limit, cursor, repository::following);
  }

  /** The input is checked before the username is looked up, in the contract's order. */
  private UserPage page(String username, int limit, @Nullable String cursor, FollowList list) {
    if (limit < 1 || limit > MAX_LIMIT) {
      throw new ProblemException(
          HttpStatus.BAD_REQUEST, "BAD_REQUEST", "The limit must be a number from 1 to 100.");
    }
    FollowCursor after = cursor == null ? FollowCursor.START : FollowCursor.read(cursor);
    // One row more than asked for tells whether there is a next page.
    List<FollowCursor> found =
        list.after(profiles.idByUsername(username), after.createdAt(), after.userId(), limit + 1);
    List<FollowCursor> sent = found.subList(0, Math.min(limit, found.size()));
    Map<UUID, UserSummary> summaries =
        profiles.summaries(sent.stream().map(FollowCursor::userId).toList());
    return new UserPage(
        sent.stream()
            .map(position -> Objects.requireNonNull(summaries.get(position.userId())))
            .toList(),
        found.size() > limit ? sent.getLast().encode() : null);
  }

  /** One of the two list queries of {@link FollowRepository}. */
  private interface FollowList {
    List<FollowCursor> after(UUID owner, Instant createdAt, UUID userId, int count);
  }
}
