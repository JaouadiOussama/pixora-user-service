package io.github.jaouadioussama.pixora.user.photo;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Deletes the photo files and rows nobody can use any more (ADR-0030, section 6). Nothing else
 * deletes a photo file. It finds them by their rows and never lists a bucket. A second run at the
 * same time does no harm: deleting what is already gone succeeds.
 */
@Component
class PhotoCleanup {

  /** By then the upload URL has expired and no request can still be using the row. */
  private static final Duration MIN_AGE = Duration.ofHours(1);

  private static final Logger LOG = LoggerFactory.getLogger(PhotoCleanup.class);

  private final ProfilePhotoRepository repository;
  private final PhotoStorage storage;

  PhotoCleanup(ProfilePhotoRepository repository, PhotoStorage storage) {
    this.repository = repository;
    this.storage = storage;
  }

  /** On the hour, so that restarts don't push it back. */
  @Scheduled(cron = "0 0 * * * *")
  void run() {
    Instant before = Instant.now().minus(MIN_AGE);
    cleanEach(repository.findUnusedIdsCreatedBefore(before), this::delete);
    cleanEach(repository.findCurrentIdsWithRawFileCreatedBefore(before), this::deleteRawFile);
  }

  /** A failure leaves that photo for the next run and doesn't stop the others. */
  private static void cleanEach(List<UUID> photoIds, Consumer<UUID> clean) {
    for (UUID photoId : photoIds) {
      try {
        clean.accept(photoId);
      } catch (RuntimeException e) {
        LOG.warn("Cleanup of photo {} failed, the next run repeats it", photoId, e);
      }
    }
  }

  /** The row goes last: while it exists, the next run finds the files again. */
  private void delete(UUID photoId) {
    storage.deleteUpload(photoId);
    storage.deleteMedia(photoId);
    repository.deleteUnused(photoId);
  }

  private void deleteRawFile(UUID photoId) {
    storage.deleteUpload(photoId);
    repository.markRawDeleted(photoId, Instant.now());
  }
}
