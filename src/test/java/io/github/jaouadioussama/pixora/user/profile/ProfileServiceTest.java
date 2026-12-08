package io.github.jaouadioussama.pixora.user.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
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

    ProfileResponse response = service.getOrCreate(token("sara.k", "sara.k@example.com"));

    assertThat(response).isEqualTo(new ProfileResponse(ID, "sara.k", "sara.k@example.com"));
  }

  @Test
  void shouldReturnExistingProfileWithoutInserting() {
    Profile stored = mock(Profile.class);
    when(stored.id()).thenReturn(ID);
    when(stored.username()).thenReturn("sara.k");
    when(stored.email()).thenReturn("sara.k@example.com");
    when(repository.findById(ID)).thenReturn(Optional.of(stored));

    ProfileResponse response = service.getOrCreate(token("changed.name", "changed@example.com"));

    assertThat(response).isEqualTo(new ProfileResponse(ID, "sara.k", "sara.k@example.com"));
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

    ProfileResponse response = service.getOrCreate(token("sara.k", "sara.k@example.com"));

    assertThat(response.username()).isEqualTo("sara.k");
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

  private static Jwt token(String username, String email) {
    return Jwt.withTokenValue("t")
        .header("alg", "none")
        .subject(ID.toString())
        .claim("preferred_username", username)
        .claim("email", email)
        .build();
  }
}
