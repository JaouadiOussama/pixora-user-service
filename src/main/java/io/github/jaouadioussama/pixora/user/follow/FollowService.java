package io.github.jaouadioussama.pixora.user.follow;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.profile.ProfileService;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/** Follows and unfollows for the caller, who is always the follower: the token's subject. */
@Service
class FollowService {

  private static final URI CANNOT_FOLLOW_YOURSELF =
      URI.create(
          "https://github.com/JaouadiOussama/pixora/blob/main/contracts/problem-types.md#cannot-follow-yourself");

  private final ProfileService profiles;
  private final FollowRepository repository;

  FollowService(ProfileService profiles, FollowRepository repository) {
    this.profiles = profiles;
    this.repository = repository;
  }

  /** The checks run in the contract's order: the caller's own id, then the user. */
  void follow(Jwt jwt, UUID userId) {
    if (userId.equals(ProfileService.subject(jwt))) {
      throw new ProblemException(
          HttpStatus.CONFLICT,
          "CANNOT_FOLLOW_YOURSELF",
          "The id in the request is your own.",
          CANNOT_FOLLOW_YOURSELF,
          "You can't follow yourself");
    }
    if (!profiles.exists(userId)) {
      throw new ProblemException(
          HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "No profile has this id.");
    }
    // The caller's profile is created on the first request, and the follow needs its row.
    UUID follower = profiles.getOrCreate(jwt).response().id();
    repository.insertIfAbsent(follower, userId);
  }

  void unfollow(Jwt jwt, UUID userId) {
    repository.delete(ProfileService.subject(jwt), userId);
  }
}
