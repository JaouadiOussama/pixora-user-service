package io.github.jaouadioussama.pixora.user.photo;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;
import org.jspecify.annotations.Nullable;

/** One upload of a profile photo and what became of it (ADR-0030). */
@Entity
@Table(name = "profile_photo")
class ProfilePhoto {

  enum Status {
    PENDING,
    CURRENT,
    RETIRED
  }

  @Id
  @GeneratedValue
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private @Nullable UUID id;

  @Column(name = "profile_id", nullable = false, updatable = false)
  private UUID profileId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private Status status;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private @Nullable Instant updatedAt;

  @Column(name = "raw_deleted_at")
  private @Nullable Instant rawDeletedAt;

  /** Required by JPA. */
  @SuppressWarnings("NullAway.Init")
  protected ProfilePhoto() {}

  private ProfilePhoto(UUID profileId, Instant createdAt) {
    this.profileId = profileId;
    this.status = Status.PENDING;
    this.createdAt = createdAt;
  }

  /** A new upload, waiting for its file. */
  static ProfilePhoto pending(UUID profileId, Instant createdAt) {
    return new ProfilePhoto(profileId, createdAt);
  }

  /** Set when the row is saved. */
  UUID id() {
    return Objects.requireNonNull(id, "the photo is not saved yet");
  }

  Status status() {
    return status;
  }

  Instant createdAt() {
    return createdAt;
  }
}
