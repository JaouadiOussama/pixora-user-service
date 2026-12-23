package io.github.jaouadioussama.pixora.user.photo;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.profile.ProfileService;
import io.github.jaouadioussama.pixora.user.profile.VersionedProfile;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Which upload is the user's current photo (ADR-0030, section 4). */
@Service
class CurrentPhotoService {

  private final ProfileService profiles;
  private final ProfilePhotoRepository repository;

  CurrentPhotoService(ProfileService profiles, ProfilePhotoRepository repository) {
    this.profiles = profiles;
    this.repository = repository;
  }

  /**
   * Makes a processed upload the caller's current photo and retires the one before (step 11). The
   * profile lock makes this wait for the user's other saves and patches. No storage call belongs in
   * here: it would hold that lock.
   *
   * @return the profile with the photo, also when this upload already was the current one
   * @throws ProblemException if the caller has no such upload, or it was retired meanwhile
   */
  @Transactional
  VersionedProfile makeCurrent(Jwt jwt, UUID photoId) {
    UUID owner = profiles.lockOwnProfile(jwt);
    Instant now = Instant.now();
    // Retire first: the database refuses a second CURRENT row. A refusal below rolls this back.
    repository.retireCurrentExcept(owner, photoId, now);
    if (repository.promotePending(owner, photoId, now) == 1) {
      return profiles.changePhoto(owner, photoId);
    }
    ProfilePhoto.Status status =
        repository
            .findStatus(owner, photoId)
            .orElseThrow(
                () ->
                    new ProblemException(
                        HttpStatus.NOT_FOUND,
                        "UPLOAD_NOT_FOUND",
                        "You have no upload with this id."));
    if (status != ProfilePhoto.Status.CURRENT) {
      throw new ProblemException(
          HttpStatus.CONFLICT, "UPLOAD_EXPIRED", "This upload expired or was already used.");
    }
    return profiles.getOrCreate(jwt);
  }

  /**
   * Uses up an upload whose processing was refused or failed, so it can't be tried again. A photo
   * that another save of the same upload made current stays current.
   */
  void retireIfPending(UUID photoId) {
    repository.retirePending(photoId, Instant.now());
  }
}
