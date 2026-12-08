package io.github.jaouadioussama.pixora.user.profile;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ProfileRepositoryIT extends AbstractIntegrationTest {

  @Autowired private ProfileRepository repository;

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
}
