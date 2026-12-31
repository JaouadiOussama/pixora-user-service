package io.github.jaouadioussama.pixora.user.photo;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Transactional;

interface ProfilePhotoRepository extends Repository<ProfilePhoto, UUID> {

  ProfilePhoto save(ProfilePhoto photo);

  /** Empty for someone else's upload too. */
  Optional<ProfilePhoto> findByIdAndProfileId(UUID id, UUID profileId);

  /** The user's uploads requested after this moment, the newest first. */
  List<ProfilePhoto> findByProfileIdAndCreatedAtAfterOrderByCreatedAtDesc(
      UUID profileId, Instant after, Limit limit);

  @Query("SELECT p.status FROM ProfilePhoto p WHERE p.id = :id AND p.profileId = :owner")
  Optional<ProfilePhoto.Status> findStatus(UUID owner, UUID id);

  // The bulk updates set updated_at themselves: @UpdateTimestamp doesn't run for them.

  @Modifying
  @Query(
      value =
          """
          UPDATE profile_photo SET status = 'RETIRED', updated_at = :at
          WHERE profile_id = :owner AND status = 'CURRENT'
          """,
      nativeQuery = true)
  void retireCurrent(UUID owner, Instant at);

  @Modifying
  @Query(
      value =
          """
          UPDATE profile_photo SET status = 'RETIRED', updated_at = :at
          WHERE profile_id = :owner AND status = 'CURRENT' AND id <> :kept
          """,
      nativeQuery = true)
  void retireCurrentExcept(UUID owner, UUID kept, Instant at);

  /**
   * @return 0 when the user has no pending upload with this id
   */
  @Modifying
  @Query(
      value =
          """
          UPDATE profile_photo SET status = 'CURRENT', updated_at = :at
          WHERE id = :id AND profile_id = :owner AND status = 'PENDING'
          """,
      nativeQuery = true)
  int promotePending(UUID owner, UUID id, Instant at);

  @Transactional
  @Modifying
  @Query(
      value =
          """
          UPDATE profile_photo SET status = 'RETIRED', updated_at = :at
          WHERE id = :id AND status = 'PENDING'
          """,
      nativeQuery = true)
  void retirePending(UUID id, Instant at);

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
