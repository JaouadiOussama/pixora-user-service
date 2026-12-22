package io.github.jaouadioussama.pixora.user.profile;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/users")
class ProfileController {

  private final ProfileService service;

  ProfileController(ProfileService service) {
    this.service = service;
  }

  @GetMapping("/me")
  ResponseEntity<ProfileResponse> me(@AuthenticationPrincipal Jwt jwt) {
    VersionedProfile profile = service.getOrCreate(jwt);
    return ResponseEntity.ok().eTag("\"" + profile.version() + "\"").body(profile.response());
  }

  @GetMapping("/{username}")
  UserProfileResponse byUsername(@PathVariable String username) {
    return service.getByUsername(username);
  }
}
