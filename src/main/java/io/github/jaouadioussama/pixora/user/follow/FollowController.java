package io.github.jaouadioussama.pixora.user.follow;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Nothing in a request but the token says who follows: no parameter or body is read. */
@RestController
@RequestMapping("/v1/users/me/following/{userId}")
class FollowController {

  private final FollowService service;

  FollowController(FollowService service) {
    this.service = service;
  }

  @PutMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void follow(@AuthenticationPrincipal Jwt jwt, @PathVariable String userId) {
    service.follow(jwt, parse(userId));
  }

  @DeleteMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void unfollow(@AuthenticationPrincipal Jwt jwt, @PathVariable String userId) {
    service.unfollow(jwt, parse(userId));
  }

  /** Stricter than Spring's conversion, which also reads short forms such as {@code 1-1-1-1-1}. */
  private static UUID parse(String userId) {
    try {
      UUID id = UUID.fromString(userId);
      if (id.toString().equalsIgnoreCase(userId)) {
        return id;
      }
    } catch (IllegalArgumentException _) {
      // Answered below.
    }
    throw new ProblemException(
        HttpStatus.BAD_REQUEST, "BAD_REQUEST", "The user id must be a UUID.");
  }
}
