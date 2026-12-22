package io.github.jaouadioussama.pixora.user.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

class ProfileServiceTest {

  private static final UUID ID = UUID.fromString("0192f5e4-7c3a-4d2e-9b1a-3f4c5d6e7f80");

  private final ProfileRepository repository = mock(ProfileRepository.class);
  private final ProfileService service = new ProfileService(repository);

  @Test
  void shouldCreateProfileFromTokenClaimsWhenNoneExists() {
    when(repository.findById(ID)).thenReturn(Optional.empty());
    when(repository.insertIfAbsent(ID, "sara.k", "sara.k@example.com")).thenReturn(1);

    VersionedProfile profile = service.getOrCreate(token("sara.k", "sara.k@example.com"));

    assertThat(profile).isEqualTo(versioned(0, "sara.k", "sara.k@example.com", null, null));
  }

  @Test
  void shouldReturnExistingProfileWithoutInserting() {
    Profile stored = mock(Profile.class);
    when(stored.id()).thenReturn(ID);
    when(stored.username()).thenReturn("sara.k");
    when(stored.email()).thenReturn("sara.k@example.com");
    when(repository.findById(ID)).thenReturn(Optional.of(stored));

    VersionedProfile profile = service.getOrCreate(token("changed.name", "changed@example.com"));

    assertThat(profile.response())
        .isEqualTo(new ProfileResponse(ID, "sara.k", "sara.k@example.com", null, null));
    verify(repository, never()).insertIfAbsent(ID, "changed.name", "changed@example.com");
  }

  @Test
  void shouldReadTheProfileAgainWhenAnotherRequestCreatedItFirst() {
    Profile created = mock(Profile.class);
    when(created.id()).thenReturn(ID);
    when(created.username()).thenReturn("sara.k");
    when(created.email()).thenReturn("sara.k@example.com");
    when(repository.findById(ID)).thenReturn(Optional.empty(), Optional.of(created));
    when(repository.insertIfAbsent(ID, "sara.k", "sara.k@example.com")).thenReturn(0);

    VersionedProfile profile = service.getOrCreate(token("sara.k", "sara.k@example.com"));

    assertThat(profile.response().username()).isEqualTo("sara.k");
  }

  @Test
  void shouldReturnTheDisplayNameBioAndVersionOfAStoredProfile() {
    Profile stored = profile("sara.k", "Sara K.", "At dusk.");
    when(stored.email()).thenReturn("sara.k@example.com");
    when(stored.version()).thenReturn(3L);
    when(repository.findById(ID)).thenReturn(Optional.of(stored));

    VersionedProfile profile = service.getOrCreate(token("sara.k", "sara.k@example.com"));

    assertThat(profile)
        .isEqualTo(versioned(3, "sara.k", "sara.k@example.com", "Sara K.", "At dusk."));
  }

  @Test
  void shouldRejectATokenWithoutUsernameClaim() {
    Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject(ID.toString()).build();
    when(repository.findById(ID)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.getOrCreate(jwt))
        .isInstanceOf(InvalidBearerTokenException.class);
  }

  @Test
  void shouldRejectATokenWithoutSubject() {
    Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").claim("scope", "x").build();

    assertThatThrownBy(() -> service.getOrCreate(jwt))
        .isInstanceOf(InvalidBearerTokenException.class);
  }

  @Test
  void shouldRejectATokenWhoseSubjectIsNotAUuid() {
    Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("not-a-uuid").build();

    assertThatThrownBy(() -> service.getOrCreate(jwt))
        .isInstanceOf(InvalidBearerTokenException.class);
  }

  @Test
  void shouldFailClearlyWhenAnotherProfileHoldsAUniqueValue() {
    when(repository.findById(ID)).thenReturn(Optional.empty(), Optional.empty());
    when(repository.insertIfAbsent(ID, "sara.k", "sara.k@example.com")).thenReturn(0);

    assertThatThrownBy(() -> service.getOrCreate(token("sara.k", "sara.k@example.com")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(ID.toString())
        .hasMessageNotContaining("sara");
  }

  @Test
  void shouldLowerCaseTheUsernameBeforeTheLookup() {
    Profile stored = profile("sara.k", "Sara K.", "At dusk.");
    when(repository.findByUsername("sara.k")).thenReturn(Optional.of(stored));

    UserProfileResponse response = service.getByUsername("Sara.K");

    assertThat(response).isEqualTo(new UserProfileResponse(ID, "sara.k", "Sara K.", "At dusk."));
  }

  @Test
  void shouldLowerCaseWithTheRootLocale() {
    Locale previous = Locale.getDefault();
    Locale.setDefault(Locale.forLanguageTag("tr"));
    try {
      Profile stored = profile("it.is", null, null);
      when(repository.findByUsername("it.is")).thenReturn(Optional.of(stored));

      assertThat(service.getByUsername("IT.IS").username()).isEqualTo("it.is");
    } finally {
      Locale.setDefault(previous);
    }
  }

  @Test
  void shouldLeaveDisplayNameAndBioOutWhenTheyAreNotSet() {
    Profile stored = profile("tom_87", null, null);
    when(repository.findByUsername("tom_87")).thenReturn(Optional.of(stored));

    UserProfileResponse response = service.getByUsername("tom_87");

    assertThat(response.displayName()).isNull();
    assertThat(response.bio()).isNull();
  }

  @Test
  void shouldThrowProfileNotFoundWhenNoAccountHasTheUsername() {
    when(repository.findByUsername("nobody")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.getByUsername("Nobody"))
        .isInstanceOfSatisfying(
            ProblemException.class,
            e -> {
              assertThat(e.status()).isEqualTo(HttpStatus.NOT_FOUND);
              assertThat(e.code()).isEqualTo("PROFILE_NOT_FOUND");
            });
  }

  private static VersionedProfile versioned(
      long version,
      String username,
      String email,
      @Nullable String displayName,
      @Nullable String bio) {
    return new VersionedProfile(
        new ProfileResponse(ID, username, email, displayName, bio), version);
  }

  private static Profile profile(
      String username, @Nullable String displayName, @Nullable String bio) {
    Profile profile = mock(Profile.class);
    when(profile.id()).thenReturn(ID);
    when(profile.username()).thenReturn(username);
    when(profile.displayName()).thenReturn(displayName);
    when(profile.bio()).thenReturn(bio);
    return profile;
  }

  private static Jwt token(String username, String email) {
    return Jwt.withTokenValue("t")
        .header("alg", "none")
        .subject(ID.toString())
        .claim("preferred_username", username)
        .claim("email", email)
        .build();
  }
}
