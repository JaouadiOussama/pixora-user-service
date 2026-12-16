package io.github.jaouadioussama.pixora.user.profile;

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
  ProfileResponse me(@AuthenticationPrincipal Jwt jwt) {
    return service.getOrCreate(jwt);
  }

  @GetMapping("/{username}")
  UserProfileResponse byUsername(@PathVariable String username) {
    return service.getByUsername(username);
  }
}
