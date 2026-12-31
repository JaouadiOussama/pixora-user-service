package io.github.jaouadioussama.pixora.user.photo;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.profile.ProfileService;
import io.github.jaouadioussama.pixora.user.profile.VersionedProfile;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Which upload is the user's current photo (ADR-0030, sections 4 and 5). */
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
        repository.findStatus(owner, photoId).orElseThrow(PhotoRefusals::uploadNotFound);
    if (status != ProfilePhoto.Status.CURRENT) {
      throw PhotoRefusals.uploadExpired();
    }
    return profiles.getOrCreate(jwt);
  }

  /**
   * Leaves the caller without a photo and retires the one they had; with none, nothing changes. The
   * profile is locked first, so this waits for the user's saves and patches and can't fail on their
   * changes. The files stay for the cleanup.
   */
  @Transactional
  void remove(Jwt jwt) {
    UUID owner = profiles.lockOwnProfile(jwt);
    repository.retireCurrent(owner, Instant.now());
    var _ = profiles.changePhoto(owner, null);
  }

  /**
   * Uses up an upload whose processing was refused or failed, so it can't be tried again. A photo
   * that another save of the same upload made current stays current.
   */
  void retireIfPending(UUID photoId) {
    repository.retirePending(photoId, Instant.now());
  }
}
