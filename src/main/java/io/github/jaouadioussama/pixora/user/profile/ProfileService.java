package io.github.jaouadioussama.pixora.user.profile;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Service;

/** Finds the signed-in user's profile and creates it from the token on the first request. */
@Service
class ProfileService {

  private final ProfileRepository repository;

  ProfileService(ProfileRepository repository) {
    this.repository = repository;
  }

  VersionedProfile getOrCreate(Jwt jwt) {
    UUID id = subject(jwt);
    return repository
        .findById(id)
        .map(ProfileService::toVersioned)
        .orElseGet(() -> create(id, jwt));
  }

  /** Finds any user's public profile; the username is matched ignoring capitals. */
  UserProfileResponse getByUsername(String username) {
    return repository
        .findByUsername(username.toLowerCase(Locale.ROOT))
        .map(ProfileService::toUserProfile)
        .orElseThrow(
            () ->
                new ProblemException(
                    HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "No profile has this username."));
  }

  private VersionedProfile create(UUID id, Jwt jwt) {
    String username = requiredClaim(jwt, "preferred_username");
    String email = requiredClaim(jwt, "email");
    if (repository.insertIfAbsent(id, username, email) == 1) {
      return new VersionedProfile(new ProfileResponse(id, username, email, null, null), 0);
    }
    // Another request created it between our read and our insert: answer with what it stored.
    // If nothing is stored, the insert hit a unique value of a different profile (its username).
    return repository
        .findById(id)
        .map(ProfileService::toVersioned)
        .orElseThrow(
            () ->
                new IllegalStateException(
                    "Profile "
                        + id
                        + " was not created: another profile already holds a unique value of it"));
  }

  private static UUID subject(Jwt jwt) {
    try {
      return UUID.fromString(requiredClaim(jwt, "sub"));
    } catch (IllegalArgumentException e) {
      throw new InvalidBearerTokenException("The access token's sub claim is not a UUID", e);
    }
  }

  private static String requiredClaim(Jwt jwt, String name) {
    String value = jwt.getClaimAsString(name);
    if (value == null || value.isBlank()) {
      throw new InvalidBearerTokenException("The access token has no " + name + " claim");
    }
    return value;
  }

  private static UserProfileResponse toUserProfile(Profile profile) {
    return new UserProfileResponse(
        profile.id(), profile.username(), profile.displayName(), profile.bio());
  }

  private static VersionedProfile toVersioned(Profile profile) {
    return new VersionedProfile(
        new ProfileResponse(
            profile.id(),
            profile.username(),
            profile.email(),
            profile.displayName(),
            profile.bio()),
        profile.version());
  }
}
