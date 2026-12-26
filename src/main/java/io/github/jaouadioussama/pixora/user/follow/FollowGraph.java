package io.github.jaouadioussama.pixora.user.follow;

import io.github.jaouadioussama.pixora.user.profile.FollowLookup;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Answers the profile read. Apart from {@link FollowService}, which needs the profiles, so that the
 * two features' beans don't need each other.
 */
@Component
class FollowGraph implements FollowLookup {

  private final FollowRepository repository;

  FollowGraph(FollowRepository repository) {
    this.repository = repository;
  }

  @Override
  public boolean isFollowing(UUID followerId, UUID followedId) {
    return repository.existsById(new FollowId(followerId, followedId));
  }
}
