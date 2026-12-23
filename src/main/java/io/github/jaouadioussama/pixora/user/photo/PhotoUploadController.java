package io.github.jaouadioussama.pixora.user.photo;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/v1/users/me/photo")
class PhotoUploadController {

  private final PhotoUploadService service;

  PhotoUploadController(PhotoUploadService service) {
    this.service = service;
  }

  @PostMapping(path = "/uploads", consumes = MediaType.APPLICATION_JSON_VALUE)
  PhotoUpload create(@AuthenticationPrincipal Jwt jwt, @RequestBody JsonNode body) {
    if (!body.isObject()) {
      throw new ProblemException(
          HttpStatus.BAD_REQUEST, "BAD_REQUEST", "The body must be a JSON object.");
    }
    return service.request(jwt, PhotoUploadRequest.from(body));
  }
}
