package io.github.jaouadioussama.pixora.user.profile;

import java.util.UUID;

/**
 * What a profile read needs to know about follows. The follow package implements it, so this
 * package does not depend on that one.
 */
public interface FollowLookup {

  boolean isFollowing(UUID followerId, UUID followedId);
}
