package io.github.jaouadioussama.pixora.user.follow;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

class FollowRepositoryIT extends AbstractIntegrationTest {

  @Autowired private FollowRepository repository;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void shouldRefuseASelfFollowInTheDatabase() {
    UUID sara = profile();

    assertThatThrownBy(() -> repository.insertIfAbsent(sara, sara))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("follow_not_self_check");
  }

  @Test
  void shouldRefuseAFollowByAUserWithoutAProfile() {
    UUID sara = profile();

    assertThatThrownBy(() -> repository.insertIfAbsent(UUID.randomUUID(), sara))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("follow_follower_id_fkey");
  }

  @Test
  void shouldRefuseAFollowOfAUserWithoutAProfile() {
    UUID ali = profile();

    assertThatThrownBy(() -> repository.insertIfAbsent(ali, UUID.randomUUID()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("follow_followed_id_fkey");
  }

  private UUID profile() {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO profile (id, username, email, created_at) VALUES (?, ?, ?, now())",
        id,
        "user." + id,
        "user@example.com");
    return id;
  }
}
