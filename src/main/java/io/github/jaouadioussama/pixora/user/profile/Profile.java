package io.github.jaouadioussama.pixora.user.profile;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;
import java.util.UUID;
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

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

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
}
