package io.github.jaouadioussama.pixora.user.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.config.ValidationFailedException;
import io.github.jaouadioussama.pixora.user.config.ValidationFailedException.FieldError;
import jakarta.validation.Validation;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

class ProfileServiceTest {

  private static final UUID ID = UUID.fromString("0192f5e4-7c3a-4d2e-9b1a-3f4c5d6e7f80");

  private final ProfileRepository repository = mock(ProfileRepository.class);
  private final FollowLookup follows = mock(FollowLookup.class);
  private final ProfileService service =
      new ProfileService(
          repository, Validation.buildDefaultValidatorFactory().getValidator(), follows);

  @BeforeEach
  void nobodyFollowsAnybody() {
    when(follows.facts(any(), any())).thenReturn(new FollowLookup.Facts(false, 0, 0));
  }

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
        .isEqualTo(new ProfileResponse(ID, "sara.k", "sara.k@example.com", null, null, null));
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

    UserProfileResponse response =
        service.getByUsername(token("reader", "r@example.com"), "Sara.K");

    assertThat(response)
        .isEqualTo(new UserProfileResponse(ID, "sara.k", "Sara K.", "At dusk.", null, false, 0, 0));
  }

  @Test
  void shouldAnswerWithTheFollowFactsAboutTheCallerAndTheProfile() {
    Profile stored = profile("sara.k", null, null);
    when(repository.findByUsername("sara.k")).thenReturn(Optional.of(stored));
    UUID profileId = stored.id();
    when(follows.facts(ID, profileId)).thenReturn(new FollowLookup.Facts(true, 12, 3));

    UserProfileResponse response =
        service.getByUsername(token("reader", "r@example.com"), "sara.k");

    assertThat(response.followedByMe()).isTrue();
    assertThat(response.followerCount()).isEqualTo(12);
    assertThat(response.followingCount()).isEqualTo(3);
  }

  @Test
  void shouldLowerCaseWithTheRootLocale() {
    Locale previous = Locale.getDefault();
    Locale.setDefault(Locale.forLanguageTag("tr"));
    try {
      Profile stored = profile("it.is", null, null);
      when(repository.findByUsername("it.is")).thenReturn(Optional.of(stored));

      assertThat(service.getByUsername(token("reader", "r@example.com"), "IT.IS").username())
          .isEqualTo("it.is");
    } finally {
      Locale.setDefault(previous);
    }
  }

  @Test
  void shouldLeaveDisplayNameAndBioOutWhenTheyAreNotSet() {
    Profile stored = profile("tom_87", null, null);
    when(repository.findByUsername("tom_87")).thenReturn(Optional.of(stored));

    UserProfileResponse response =
        service.getByUsername(token("reader", "r@example.com"), "tom_87");

    assertThat(response.displayName()).isNull();
    assertThat(response.bio()).isNull();
  }

  @Test
  void shouldThrowProfileNotFoundWhenNoAccountHasTheUsername() {
    when(repository.findByUsername("nobody")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.getByUsername(token("reader", "r@example.com"), "Nobody"))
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
        new ProfileResponse(ID, username, email, displayName, bio, null), version);
  }

  @Test
  void shouldApplyOnlyTheMembersThePatchNames() {
    Profile stored = profile("sara.k", "Sara", "At dusk.");
    when(repository.findById(ID)).thenReturn(Optional.of(stored));

    service.update(
        token("sara.k", "s@example.com"), "\"" + ID + "-0\"", patch("Sara K", null, true, false));

    verify(stored).changeDisplayName("Sara K");
    verify(stored, never()).changeBio(any());
    verify(repository).flush();
  }

  @Test
  void shouldAnswer412BeforeCheckingTheFields() {
    Profile stored = profile("sara.k", null, null);
    when(repository.findById(ID)).thenReturn(Optional.of(stored));

    assertStale("\"" + ID + "-1\"", patch("x".repeat(51), null, true, false));
    verify(repository, never()).flush();
  }

  @Test
  void shouldAnswer412WhenTheUserHasNoProfile() {
    when(repository.findById(ID)).thenReturn(Optional.empty());

    assertStale("\"" + ID + "-0\"", patch(null, null, false, false));
  }

  @Test
  void shouldAnswer412WhenAnotherSaveWinsTheRace() {
    Profile stored = profile("sara.k", null, null);
    when(repository.findById(ID)).thenReturn(Optional.of(stored));
    doThrow(new OptimisticLockingFailureException("stale")).when(repository).flush();

    assertStale("\"" + ID + "-0\"", patch("Sara", null, true, false));
  }

  @Test
  void shouldReportEveryInvalidFieldAndChangeNothing() {
    Profile stored = profile("sara.k", null, null);
    when(repository.findById(ID)).thenReturn(Optional.of(stored));
    ProfilePatch invalid =
        new ProfilePatch(
            true,
            "x".repeat(51),
            true,
            "a\u202Eb",
            List.of(new FieldError("email", "UNKNOWN_FIELD", "No.")));

    assertThatThrownBy(
            () -> service.update(token("sara.k", "s@example.com"), "\"" + ID + "-0\"", invalid))
        .isInstanceOfSatisfying(
            ValidationFailedException.class,
            e ->
                assertThat(e.errors())
                    .extracting(FieldError::field, FieldError::code)
                    .containsExactlyInAnyOrder(
                        tuple("email", "UNKNOWN_FIELD"),
                        tuple("displayName", "TOO_LONG"),
                        tuple("bio", "INVALID_CHARACTERS")));
    verify(stored, never()).changeDisplayName(any());
    verify(repository, never()).flush();
  }

  private void assertStale(String ifMatch, ProfilePatch patch) {
    assertThatThrownBy(() -> service.update(token("sara.k", "s@example.com"), ifMatch, patch))
        .isInstanceOfSatisfying(
            ProblemException.class,
            e -> assertThat(e.status()).isEqualTo(HttpStatus.PRECONDITION_FAILED));
  }

  private static ProfilePatch patch(
      @Nullable String displayName,
      @Nullable String bio,
      boolean setsDisplayName,
      boolean setsBio) {
    return new ProfilePatch(setsDisplayName, displayName, setsBio, bio, List.of());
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
