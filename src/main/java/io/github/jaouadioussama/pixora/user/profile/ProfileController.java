package io.github.jaouadioussama.pixora.user.profile;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/v1/users")
class ProfileController {

  private final ProfileService service;

  ProfileController(ProfileService service) {
    this.service = service;
  }

  @GetMapping("/me")
  ResponseEntity<ProfileResponse> me(@AuthenticationPrincipal Jwt jwt) {
    return withETag(service.getOrCreate(jwt));
  }

  /** The arguments are read first, so an unreadable body is reported before the precondition. */
  @PatchMapping(path = "/me", consumes = "application/merge-patch+json")
  ResponseEntity<ProfileResponse> update(
      @AuthenticationPrincipal Jwt jwt,
      @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) @Nullable String ifMatch,
      @RequestBody JsonNode body) {
    if (!body.isObject()) {
      throw new ProblemException(
          HttpStatus.BAD_REQUEST, "BAD_REQUEST", "The body must be a JSON object.");
    }
    if (ifMatch == null || ifMatch.equals("*")) {
      throw new ProblemException(
          HttpStatus.PRECONDITION_REQUIRED,
          "PRECONDITION_REQUIRED",
          "Send the ETag of the profile in the If-Match header.");
    }
    return withETag(service.update(jwt, ifMatch, ProfilePatch.from(body)));
  }

  @GetMapping("/{username}")
  UserProfileResponse byUsername(@AuthenticationPrincipal Jwt jwt, @PathVariable String username) {
    return service.getByUsername(jwt, username);
  }

  private static ResponseEntity<ProfileResponse> withETag(VersionedProfile profile) {
    return ResponseEntity.ok().eTag(profile.eTag()).body(profile.response());
  }
}
