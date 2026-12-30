package io.github.jaouadioussama.pixora.user.photo;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.profile.ProfileResponse;
import io.github.jaouadioussama.pixora.user.profile.VersionedProfile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/v1/users/me/photo")
class PhotoController {

  private final PhotoSaveService service;

  PhotoController(PhotoSaveService service) {
    this.service = service;
  }

  @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<ProfileResponse> set(
      @AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) {
    if (!body.isObject()) {
      throw new ProblemException(
          HttpStatus.BAD_REQUEST, "BAD_REQUEST", "The body must be a JSON object.");
    }
    PhotoSaveRequest request = PhotoSaveRequest.from(body);
    VersionedProfile profile = service.save(jwt, request.uploadId(), request.crop());
    return ResponseEntity.ok().eTag(profile.eTag()).body(profile.response());
  }
}
