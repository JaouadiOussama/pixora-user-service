package io.github.jaouadioussama.pixora.user.profile;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UpdateTimestamp;
import org.jspecify.annotations.Nullable;

/** A user's profile. Its id is the Keycloak subject (ADR-0026). */
@Entity
class Profile {

  @Id private UUID id;

  @Column(nullable = false, unique = true)
  private String username;

  @Column(nullable = false)
  private String email;

  @Column(name = "display_name")
  private @Nullable String displayName;

  private @Nullable String bio;

  /** The current photo, a row of the photo package; {@code null} without one. */
  @Column(name = "photo_id")
  private @Nullable UUID photoId;

  @Version private long version;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  /**
   * Set by Hibernate only when a flush really changes the row, like the version. Not in the API.
   */
  @UpdateTimestamp
  @Column(name = "updated_at")
  private @Nullable Instant updatedAt;

  /** Required by JPA; rows are created by {@link ProfileRepository#insertIfAbsent}. */
  protected Profile() {}

  UUID id() {
    return id;
  }

  String username() {
    return username;
  }

  String email() {
    return email;
  }

  @Nullable String displayName() {
    return displayName;
  }

  @Nullable String bio() {
    return bio;
  }

  void changeDisplayName(@Nullable String displayName) {
    this.displayName = displayName;
  }

  void changeBio(@Nullable String bio) {
    this.bio = bio;
  }

  @Nullable UUID photoId() {
    return photoId;
  }

  void changePhoto(@Nullable UUID photoId) {
    this.photoId = photoId;
  }

  long version() {
    return version;
  }
}
