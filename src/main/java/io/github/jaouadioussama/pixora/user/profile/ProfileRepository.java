package io.github.jaouadioussama.pixora.user.profile;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

interface ProfileRepository extends Repository<Profile, UUID> {

  Optional<Profile> findById(UUID id);

  boolean existsById(UUID id);

  List<Profile> findByIdIn(Collection<UUID> ids);

  /** Reads the profile and locks its row until the transaction ends. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<Profile> findLockedById(UUID id);

  /** Writes the pending changes now, so the entity carries its new version. */
  void flush();

  /** The username is stored in lower case and unique, so this uses its unique index. */
  Optional<Profile> findByUsername(String username);

  /**
   * Inserts the profile unless one with this id exists, so parallel first requests create one row.
   * The conflict has no target on purpose: a parallel insert of the same user can also collide on
   * the username index first, and that must count as "already there" too.
   *
   * @return 1 when the row was inserted, 0 when it was already there
   */
  @Transactional
  @Modifying
  @Query(
      nativeQuery = true,
      value =
          """
          INSERT INTO profile (id, username, email, created_at)
          VALUES (:id, :username, :email, now())
          ON CONFLICT DO NOTHING
          """)
  int insertIfAbsent(
      @Param("id") UUID id, @Param("username") String username, @Param("email") String email);
}
