package io.github.jaouadioussama.pixora.user.photo;

import io.github.jaouadioussama.pixora.user.config.RateLimitedException;
import io.github.jaouadioussama.pixora.user.profile.ProfileService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Upload requests: at most 10 per user in any hour (ADR-0030, section 2). */
@Service
class PhotoUploadService {

  private static final int MAX_UPLOADS = 10;
  private static final Duration WINDOW = Duration.ofHours(1);

  private final ProfileService profiles;
  private final ProfilePhotoRepository repository;
  private final PhotoStorage storage;

  PhotoUploadService(
      ProfileService profiles, ProfilePhotoRepository repository, PhotoStorage storage) {
    this.profiles = profiles;
    this.repository = repository;
    this.storage = storage;
  }

  /**
   * Stores a pending upload and signs its URL. The profile lock makes one user's requests run one
   * after another, so parallel ones can't all pass the count. If signing fails, the row is rolled
   * back and the request doesn't count.
   */
  @Transactional
  PhotoUpload request(Jwt jwt, PhotoUploadRequest file) {
    UUID owner = profiles.lockOwnProfile(jwt);
    Instant now = Instant.now(); // read after the lock: waiting for it can take a while
    List<ProfilePhoto> recent =
        repository.findByProfileIdAndCreatedAtAfterOrderByCreatedAtDesc(
            owner, now.minus(WINDOW), Limit.of(MAX_UPLOADS));
    if (recent.size() == MAX_UPLOADS) {
      Instant free = recent.getLast().createdAt().plus(WINDOW);
      throw new RateLimitedException(
          "Too many photo uploads, retry later.", Duration.between(now, free));
    }
    UUID photoId = repository.save(ProfilePhoto.pending(owner, now)).id();
    return new PhotoUpload(
        photoId, storage.presignUpload(photoId, file.contentType(), file.size()));
  }
}
