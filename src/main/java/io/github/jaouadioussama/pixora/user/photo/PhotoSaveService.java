package io.github.jaouadioussama.pixora.user.photo;

import io.github.jaouadioussama.pixora.user.profile.ProfileService;
import io.github.jaouadioussama.pixora.user.profile.VersionedProfile;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.exception.SdkException;

/**
 * Makes the caller's upload their profile photo (ADR-0030, section 4). This deletes no file: the
 * cleanup does.
 */
@Service
class PhotoSaveService {

  private static final Logger LOG = LoggerFactory.getLogger(PhotoSaveService.class);

  private static final Duration UPLOAD_LIFETIME = Duration.ofMinutes(30);

  private final ProfileService profiles;
  private final ProfilePhotoRepository repository;
  private final PhotoStorage storage;
  private final PhotoProcessing processing;
  private final CurrentPhotoService current;

  PhotoSaveService(
      ProfileService profiles,
      ProfilePhotoRepository repository,
      PhotoStorage storage,
      PhotoProcessing processing,
      CurrentPhotoService current) {
    this.profiles = profiles;
    this.repository = repository;
    this.storage = storage;
    this.processing = processing;
    this.current = current;
  }

  /**
   * @return the profile with the photo, also when this upload already was the current one
   * @throws io.github.jaouadioussama.pixora.user.config.ProblemException why it was not saved
   */
  VersionedProfile save(Jwt jwt, UUID photoId, Crop crop) {
    UUID owner = ProfileService.subject(jwt);
    if (isAlreadyCurrent(owner, photoId)) {
      return profiles.getOrCreate(jwt);
    }
    try {
      // On another thread: it gets the caller from the arguments, not from the security context.
      return processing.run(() -> process(jwt, owner, photoId, crop));
    } catch (PhotoProcessing.GaveUpException gaveUp) {
      LOG.warn("Gave up saving photo {}", photoId);
      gaveUp.onAbandonedFailure(
          failure -> LOG.error("Abandoned processing of photo {} failed", photoId, failure));
      // A conditional update: either the work's save has won by now, or it never will.
      current.retireIfPending(photoId);
      if (repository.findStatus(owner, photoId).orElse(null) == ProfilePhoto.Status.CURRENT) {
        return profiles.getOrCreate(jwt);
      }
      throw gaveUp;
    }
  }

  /**
   * @return false for an upload that can still be saved
   * @throws io.github.jaouadioussama.pixora.user.config.ProblemException if the caller has no such
   *     upload, or it can't be saved any more
   */
  private boolean isAlreadyCurrent(UUID owner, UUID photoId) {
    ProfilePhoto upload =
        repository.findByIdAndProfileId(photoId, owner).orElseThrow(PhotoRefusals::uploadNotFound);
    if (upload.status() == ProfilePhoto.Status.CURRENT) {
      return true;
    }
    if (upload.status() == ProfilePhoto.Status.RETIRED
        || !upload.createdAt().isAfter(Instant.now().minus(UPLOAD_LIFETIME))) {
      throw PhotoRefusals.uploadExpired();
    }
    return false;
  }

  /** The work done with the permit held. Whatever stops it uses up the upload. */
  private VersionedProfile process(Jwt jwt, UUID owner, UUID photoId, Crop crop) {
    boolean done = false;
    try {
      VersionedProfile profile;
      // Checked again after the wait: a current photo's files are cached as immutable.
      if (isAlreadyCurrent(owner, photoId)) {
        profile = profiles.getOrCreate(jwt);
      } else {
        storeJpegs(photoId, crop);
        profile = current.makeCurrent(jwt, photoId);
      }
      done = true;
      return profile;
    } finally {
      if (!done) {
        current.retireIfPending(photoId);
      }
    }
  }

  private void storeJpegs(UUID photoId, Crop crop) {
    try {
      CheckedPhoto photo = CheckedPhoto.check(storage.readUpload(photoId), crop);
      storage.storeMedia(photoId, PhotoRenderer.render(photo));
    } catch (SdkException e) {
      LOG.error("Storage failed while saving photo {}", photoId, e);
      throw PhotoRefusals.notSaved();
    }
  }
}
