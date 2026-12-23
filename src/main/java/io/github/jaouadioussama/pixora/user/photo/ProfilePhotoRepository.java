package io.github.jaouadioussama.pixora.user.photo;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

interface ProfilePhotoRepository extends Repository<ProfilePhoto, UUID> {

  ProfilePhoto save(ProfilePhoto photo);

  /** The user's uploads requested after this moment, the newest first. */
  List<ProfilePhoto> findByProfileIdAndCreatedAtAfterOrderByCreatedAtDesc(
      UUID profileId, Instant after, Limit limit);

  // The cleanup's statuses are literals: with a parameter, PostgreSQL can't use the partial
  // indexes.

  @Query(
      value = "SELECT id FROM profile_photo WHERE status <> 'CURRENT' AND created_at < :before",
      nativeQuery = true)
  List<UUID> findUnusedIdsCreatedBefore(Instant before);

  @Query(
      value =
          """
          SELECT id FROM profile_photo
          WHERE status = 'CURRENT' AND raw_deleted_at IS NULL AND created_at < :before
          """,
      nativeQuery = true)
  List<UUID> findCurrentIdsWithRawFileCreatedBefore(Instant before);

  /** Does nothing if the row is already gone. */
  @Transactional
  @Modifying
  @Query(
      value = "DELETE FROM profile_photo WHERE id = :id AND status <> 'CURRENT'",
      nativeQuery = true)
  void deleteUnused(UUID id);

  /** Keeps the first time if another run got there first. */
  @Transactional
  @Modifying
  @Query(
      value =
          """
          UPDATE profile_photo SET raw_deleted_at = :at, updated_at = :at
          WHERE id = :id AND raw_deleted_at IS NULL
          """,
      nativeQuery = true)
  void markRawDeleted(UUID id, Instant at);
}
