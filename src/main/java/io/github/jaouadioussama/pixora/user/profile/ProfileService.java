package io.github.jaouadioussama.pixora.user.profile;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.config.ValidationFailedException;
import io.github.jaouadioussama.pixora.user.config.ValidationFailedException.FieldError;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The profiles: creates the caller's on the first request, reads them and changes the caller's. */
@Service
public class ProfileService {

  private final ProfileRepository repository;

  private final Validator validator;

  private final FollowLookup follows;

  ProfileService(ProfileRepository repository, Validator validator, FollowLookup follows) {
    this.repository = repository;
    this.validator = validator;
    this.follows = follows;
  }

  /** Whether a user with this id has a profile. */
  public boolean exists(UUID id) {
    return repository.existsById(id);
  }

  /**
   * The id of the user with this username, matched ignoring capitals.
   *
   * @throws ProblemException {@code 404} if no profile has it
   */
  public UUID idByUsername(String username) {
    return byUsername(username).id();
  }

  /** What a list shows of each of these users, by id, read in one query. */
  public Map<UUID, UserSummary> summaries(Collection<UUID> ids) {
    return repository.findByIdIn(ids).stream()
        .collect(Collectors.toMap(Profile::id, ProfileService::toSummary));
  }

  public VersionedProfile getOrCreate(Jwt jwt) {
    UUID id = subject(jwt);
    return repository
        .findById(id)
        .map(ProfileService::toVersioned)
        .orElseGet(() -> create(id, jwt));
  }

  /**
   * Creates the caller's profile if there is none yet, then locks its row until the caller's
   * transaction ends: one user's requests that start here run one after another.
   *
   * @return the caller's user id
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public UUID lockOwnProfile(Jwt jwt) {
    UUID id = subject(jwt);
    if (repository.findLockedById(id).isEmpty()) {
      create(id, jwt); // throws if it can't, so the row is there to lock
      var _ = repository.findLockedById(id);
    }
    return id;
  }

  /**
   * Points the user's profile at this photo, or at none with {@code null}. A change raises its
   * version and so changes its {@code ETag}. The caller's transaction must hold the profile's lock
   * ({@link #lockOwnProfile}).
   *
   * @return the profile as it is now
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public VersionedProfile changePhoto(UUID id, @Nullable UUID photoId) {
    Profile profile = repository.findById(id).orElseThrow();
    profile.changePhoto(photoId);
    repository.flush();
    return toVersioned(profile);
  }

  /** Applies the patch to the caller's own profile, if {@code ifMatch} is its current tag. */
  @Transactional
  VersionedProfile update(Jwt jwt, String ifMatch, ProfilePatch patch) {
    // The precondition comes first: a stale tab gets 412, not errors on an edit it can't save.
    Profile profile =
        repository
            .findById(subject(jwt))
            .filter(found -> toVersioned(found).eTag().equals(ifMatch))
            .orElseThrow(ProfileService::stale);
    validate(patch);
    if (patch.setsDisplayName()) {
      profile.changeDisplayName(patch.displayName());
    }
    if (patch.setsBio()) {
      profile.changeBio(patch.bio());
    }
    try {
      repository.flush();
    } catch (OptimisticLockingFailureException _) {
      // Another save won the race since our read, so the caller's If-Match is stale too.
      throw stale();
    }
    return toVersioned(profile);
  }

  /**
   * Finds any user's public profile as the caller sees it; the username is matched ignoring
   * capitals.
   */
  UserProfileResponse getByUsername(Jwt jwt, String username) {
    UUID caller = subject(jwt);
    Profile profile = byUsername(username);
    return toUserProfile(profile, follows.facts(caller, profile.id()));
  }

  private Profile byUsername(String username) {
    return repository
        .findByUsername(username.toLowerCase(Locale.ROOT))
        .orElseThrow(
            () ->
                new ProblemException(
                    HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "No profile has this username."));
  }

  private static ProblemException stale() {
    return new ProblemException(
        HttpStatus.PRECONDITION_FAILED,
        "PRECONDITION_FAILED",
        "The profile changed since you read it.");
  }

  private void validate(ProfilePatch patch) {
    List<FieldError> errors = new ArrayList<>(patch.errors());
    for (var violation : validator.validate(patch)) {
      String code = violation.getMessage();
      errors.add(
          new FieldError(
              violation.getPropertyPath().toString(),
              code,
              code.equals(UserText.Problem.TOO_LONG.name())
                  ? "The text is longer than this field allows."
                  : "The text has characters that are not allowed."));
    }
    if (!errors.isEmpty()) {
      throw new ValidationFailedException(errors);
    }
  }

  private VersionedProfile create(UUID id, Jwt jwt) {
    String username = requiredClaim(jwt, "preferred_username");
    String email = requiredClaim(jwt, "email");
    if (repository.insertIfAbsent(id, username, email) == 1) {
      return new VersionedProfile(new ProfileResponse(id, username, email, null, null, null), 0);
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

  /**
   * The caller's user id, the token's subject (ADR-0026).
   *
   * @throws InvalidBearerTokenException if the token has no subject that is a UUID
   */
  public static UUID subject(Jwt jwt) {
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

  private static UserProfileResponse toUserProfile(Profile profile, FollowLookup.Facts facts) {
    return new UserProfileResponse(
        profile.id(),
        profile.username(),
        profile.displayName(),
        profile.bio(),
        Photo.of(profile.photoId()),
        facts.followedByMe(),
        facts.followerCount(),
        facts.followingCount());
  }

  private static UserSummary toSummary(Profile profile) {
    return new UserSummary(
        profile.id(), profile.username(), profile.displayName(), Photo.of(profile.photoId()));
  }

  private static VersionedProfile toVersioned(Profile profile) {
    return new VersionedProfile(
        new ProfileResponse(
            profile.id(),
            profile.username(),
            profile.email(),
            profile.displayName(),
            profile.bio(),
            Photo.of(profile.photoId())),
        profile.version());
  }
}
