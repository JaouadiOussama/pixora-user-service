package io.github.jaouadioussama.pixora.user.profile;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The {@code UserProfile} schema of the OpenAPI contract: no email, and unset fields are omitted.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
record UserProfileResponse(
    UUID id,
    String username,
    @Nullable String displayName,
    @Nullable String bio,
    @Nullable Photo photo,
    boolean followedByMe,
    long followerCount,
    long followingCount) {}
