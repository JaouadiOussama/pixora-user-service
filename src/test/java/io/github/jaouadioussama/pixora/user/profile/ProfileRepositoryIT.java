package io.github.jaouadioussama.pixora.user.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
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
  void shouldStartANewProfileAtVersionZero() {
    UUID id = UUID.randomUUID();

    repository.insertIfAbsent(id, "new." + id, "new@example.com");

    assertThat(jdbc.queryForObject("SELECT version FROM profile WHERE id = ?", Long.class, id))
        .isZero();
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
  void shouldFindNothingForAnUnknownUsername() {
    assertThat(repository.findByUsername("nobody." + UUID.randomUUID())).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({"display_name, 500", "bio, 1500"})
  void shouldRefuseAnEmptyTextAndATextOverTheCap(String column, int cap) {
    UUID id = newProfile();
    String constraint = "profile_" + column + "_length_check";

    assertThatThrownBy(() -> write(column, "", id))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining(constraint);
    assertThatThrownBy(() -> write(column, "a".repeat(cap + 1), id))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining(constraint);
  }

  @ParameterizedTest
  @CsvSource({"display_name, 500", "bio, 1500"})
  void shouldAcceptNoTextAndATextAtTheCapInCodePoints(String column, int cap) {
    UUID id = newProfile();

    // An emoji outside the BMP is one code point but two Java chars.
    assertThatCode(() -> write(column, "😀".repeat(cap), id)).doesNotThrowAnyException();
    assertThatCode(() -> write(column, null, id)).doesNotThrowAnyException();
  }

  @Test
  void shouldHaveValidatedTheLengthChecks() {
    assertThat(
            jdbc.queryForList(
                "SELECT conname FROM pg_constraint"
                    + " WHERE conrelid = 'profile'::regclass AND contype = 'c' AND convalidated",
                String.class))
        .containsExactlyInAnyOrder("profile_display_name_length_check", "profile_bio_length_check");
  }

  private UUID newProfile() {
    UUID id = UUID.randomUUID();
    repository.insertIfAbsent(id, "text." + id, "text@example.com");
    return id;
  }

  private void write(String column, @Nullable String text, UUID id) {
    jdbc.update("UPDATE profile SET " + column + " = ? WHERE id = ?", text, id);
  }
}
