package io.github.jaouadioussama.pixora.user.profile;

import java.util.UUID;

/**
 * What a profile read needs to know about follows. The follow package implements it, so this
 * package does not depend on that one.
 */
public interface FollowLookup {

  Facts facts(UUID callerId, UUID profileId);

  /**
   * @param followedByMe whether the caller follows the profile's user
   * @param followerCount how many people follow the profile's user
   * @param followingCount how many people the profile's user follows
   */
  record Facts(boolean followedByMe, long followerCount, long followingCount) {}
}
