package io.github.jaouadioussama.pixora.user.follow;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import java.time.Instant;

/** One user following another. */
@Entity
class Follow {

  @EmbeddedId private FollowId id;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  /** Required by JPA; rows are created by {@link FollowRepository#insertIfAbsent}. */
  protected Follow() {}
}
