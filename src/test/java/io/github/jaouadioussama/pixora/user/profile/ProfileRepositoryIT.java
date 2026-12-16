package io.github.jaouadioussama.pixora.user.profile;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class ProfileRepositoryIT extends AbstractIntegrationTest {

  @Autowired private ProfileRepository repository;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void shouldInsertOnlyOnceWhenTheIdIsAlreadyThere() {
    UUID id = UUID.randomUUID();

    int first = repository.insertIfAbsent(id, "sara.k", "sara.k@example.com");
    int second = repository.insertIfAbsent(id, "sara.renamed", "other@example.com");

    Profile stored = repository.findById(id).orElseThrow();
    assertThat(first).isEqualTo(1);
    assertThat(second).isZero();
    assertThat(stored.username()).isEqualTo("sara.k");
    assertThat(stored.email()).isEqualTo("sara.k@example.com");
  }

  @Test
  void shouldFindTheProfileByUsernameWithItsDisplayNameAndBio() {
    UUID id = UUID.randomUUID();
    String username = "finder." + id;
    repository.insertIfAbsent(id, username, "finder@example.com");
    jdbc.update(
        "UPDATE profile SET display_name = ?, bio = ? WHERE id = ?", "Sara K.", "At dusk.", id);

    Profile found = repository.findByUsername(username).orElseThrow();

    assertThat(found.id()).isEqualTo(id);
    assertThat(found.displayName()).isEqualTo("Sara K.");
    assertThat(found.bio()).isEqualTo("At dusk.");
  }

  @Test
  void shouldLeaveDisplayNameAndBioEmptyWhenTheProfileWasNeverEdited() {
    UUID id = UUID.randomUUID();
    String username = "fresh." + id;
    repository.insertIfAbsent(id, username, "fresh@example.com");

    Profile found = repository.findByUsername(username).orElseThrow();

    assertThat(found.displayName()).isNull();
    assertThat(found.bio()).isNull();
  }

  @Test
  void shouldFindNothingForAnUnknownUsername() {
    assertThat(repository.findByUsername("nobody." + UUID.randomUUID())).isEmpty();
  }
}
