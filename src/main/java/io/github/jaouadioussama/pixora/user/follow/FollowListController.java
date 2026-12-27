package io.github.jaouadioussama.pixora.user.follow;

import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Anyone's two lists, for any signed-in user: every account is public in v1. */
@RestController
@RequestMapping("/v1/users/{username}")
class FollowListController {

  private final FollowListService service;

  FollowListController(FollowListService service) {
    this.service = service;
  }

  @GetMapping("/followers")
  UserPage followers(
      @PathVariable String username,
      @RequestParam(defaultValue = "20") int limit,
      @RequestParam(required = false) @Nullable String cursor) {
    return service.followers(username, limit, cursor);
  }

  @GetMapping("/following")
  UserPage following(
      @PathVariable String username,
      @RequestParam(defaultValue = "20") int limit,
      @RequestParam(required = false) @Nullable String cursor) {
    return service.following(username, limit, cursor);
  }
}
