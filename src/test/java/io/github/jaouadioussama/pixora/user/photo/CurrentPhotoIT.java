package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig;
import io.github.jaouadioussama.pixora.user.contract.ContractValidator;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Saving an upload as the current photo, and reading it back on the profile. The endpoint that does
 * it comes with the image processing, so the tests call the service.
 */
@AutoConfigureMockMvc
@Import(TestJwtDecoderConfig.class)
class CurrentPhotoIT extends AbstractIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final ContractValidator contract = ContractValidator.forUserService();

  @Autowired private CurrentPhotoService service;
  @Autowired private PhotoUploadService uploads;
  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate transaction;

  private final User sara = User.named("sara");

  @BeforeEach
  void createTheProfile() throws Exception {
    me(sara);
  }

  @Test
  void shouldShowThePhotoOnBothProfileReadsAndChangeTheETagWhenAnUploadIsSaved() throws Exception {
    String before = eTag(me(sara));
    UUID photo = upload(sara);

    var saved = service.makeCurrent(sara.jwt(), photo);

    MockHttpServletResponse me = me(sara);
    contract.assertConforms("GET", "/api/v1/me", me);
    assertShows(me, photo);
    assertThat(eTag(me)).isNotEqualTo(before).isEqualTo(saved.eTag());
    MockHttpServletResponse profile = send(get("/v1/users/" + sara.username()), User.named("omar"));
    contract.assertConforms("GET", "/api/v1/users/{username}", profile);
    assertShows(profile, photo);
  }

  @Test
  void shouldShowThePhotoInThePatchAnswer() throws Exception {
    UUID photo = upload(sara);
    service.makeCurrent(sara.jwt(), photo);

    MockHttpServletResponse response = rename(sara, eTag(me(sara)), "Sara K.");

    contract.assertConforms("PATCH", "/api/v1/me", response);
    assertShows(response, photo);
  }

  @Test
  void shouldReplaceTheCurrentPhotoWhenASecondUploadIsSaved() throws Exception {
    UUID first = upload(sara);
    service.makeCurrent(sara.jwt(), first);
    UUID second = upload(sara);
    resetUpdatedAt(first);
    resetUpdatedAt(second);

    service.makeCurrent(sara.jwt(), second);

    assertThat(status(first)).isEqualTo("RETIRED");
    assertThat(status(second)).isEqualTo("CURRENT");
    assertThat(updatedSinceCreated(first)).isTrue();
    assertThat(updatedSinceCreated(second)).isTrue();
    assertShows(me(sara), second);
  }

  @Test
  void shouldGiveTheCurrentProfileWhenTheSameUploadIsSavedTwice() throws Exception {
    UUID photo = upload(sara);
    var first = service.makeCurrent(sara.jwt(), photo);

    var second = service.makeCurrent(sara.jwt(), photo);

    assertThat(second).isEqualTo(first);
    assertThat(eTag(me(sara))).isEqualTo(first.eTag());
    assertThat(status(photo)).isEqualTo("CURRENT");
  }

  @Test
  void shouldRefuseARetiredUploadAndKeepTheCurrentPhoto() throws Exception {
    UUID current = upload(sara);
    service.makeCurrent(sara.jwt(), current);
    UUID retired = upload(sara);
    service.retireIfPending(retired);

    assertRefused(retired, HttpStatus.CONFLICT, "UPLOAD_EXPIRED");

    assertThat(status(current)).isEqualTo("CURRENT");
    assertShows(me(sara), current);
  }

  @Test
  void shouldRefuseAnUploadTheCallerDoesNotHave() throws Exception {
    UUID current = upload(sara);
    service.makeCurrent(sara.jwt(), current);
    User omar = User.named("omar");
    me(omar);
    UUID omars = upload(omar);

    assertRefused(omars, HttpStatus.NOT_FOUND, "UPLOAD_NOT_FOUND");
    assertRefused(UUID.randomUUID(), HttpStatus.NOT_FOUND, "UPLOAD_NOT_FOUND");

    assertThat(status(omars)).isEqualTo("PENDING");
    assertThat(status(current)).isEqualTo("CURRENT");
    assertShows(me(sara), current);
  }

  @Test
  void shouldRetireAPendingUploadWhenItIsRefused() {
    UUID photo = upload(sara);
    resetUpdatedAt(photo);

    service.retireIfPending(photo);

    assertThat(status(photo)).isEqualTo("RETIRED");
    assertThat(updatedSinceCreated(photo)).isTrue();
  }

  @Test
  void shouldLeaveACurrentPhotoCurrentWhenItIsRefused() {
    UUID photo = upload(sara);
    service.makeCurrent(sara.jwt(), photo);

    service.retireIfPending(photo);

    assertThat(status(photo)).isEqualTo("CURRENT");
  }

  @Test
  void shouldAllowOnlyOneCurrentPhotoPerUser() {
    service.makeCurrent(sara.jwt(), upload(sara));
    UUID other = upload(sara);

    assertThatThrownBy(
            () -> jdbc.update("UPDATE profile_photo SET status = 'CURRENT' WHERE id = ?", other))
        .isInstanceOf(DuplicateKeyException.class);
  }

  @Test
  void shouldReplaceThePhotoOfASaveThatIsStillRunning() throws Exception {
    UUID first = upload(sara);
    UUID second = upload(sara);

    whileUncommitted(
        () -> service.makeCurrent(sara.jwt(), first),
        () -> service.makeCurrent(sara.jwt(), second));

    assertThat(status(first)).isEqualTo("RETIRED");
    assertThat(status(second)).isEqualTo("CURRENT");
    assertShows(me(sara), second);
  }

  @Test
  void shouldNotBlockReferencesToTheProfileWhileASaveIsStillRunning() {
    UUID photo = upload(sara);
    // The lock a foreign key check takes, here from another connection than the save's.
    Runnable reference =
        () ->
            jdbc.queryForList(
                "SELECT 1 FROM profile WHERE id = ?::uuid FOR KEY SHARE NOWAIT",
                sara.jwt().getSubject());

    transaction.executeWithoutResult(
        _ -> {
          service.makeCurrent(sara.jwt(), photo);
          CompletableFuture.runAsync(reference).join();
        });
  }

  @Test
  void shouldKeepBothChangesWhenASaveWaitsForAPatch() throws Exception {
    UUID photo = upload(sara);
    String eTag = eTag(me(sara));

    whileUncommitted(
        () -> assertThat(rename(sara, eTag, "Sara K.").getStatus()).isEqualTo(200),
        () -> service.makeCurrent(sara.jwt(), photo));

    MockHttpServletResponse me = me(sara);
    assertShows(me, photo);
    assertThat(json(me).get("displayName").stringValue()).isEqualTo("Sara K.");
  }

  @Test
  void shouldAnswer412ToAPatchThatWaitsForASave() throws Exception {
    UUID photo = upload(sara);
    String eTag = eTag(me(sara));

    MockHttpServletResponse response =
        whileUncommitted(
            () -> service.makeCurrent(sara.jwt(), photo), () -> rename(sara, eTag, "Sara K."));

    assertThat(response.getStatus()).isEqualTo(412);
    MockHttpServletResponse me = me(sara);
    assertShows(me, photo);
    assertThat(json(me).has("displayName")).isFalse();
  }

  /**
   * Runs {@code first} in a transaction that commits only once {@code second}, on another thread,
   * waits for one of its locks. The two overlap this way in every run.
   */
  private <T> T whileUncommitted(Runnable first, Supplier<T> second) {
    CompletableFuture<T> waiting =
        Objects.requireNonNull(
            transaction.execute(
                _ -> {
                  first.run();
                  CompletableFuture<T> started = CompletableFuture.supplyAsync(second);
                  await().until(this::aLockIsAwaited);
                  return started;
                }));
    return waiting.join();
  }

  private boolean aLockIsAwaited() {
    return !jdbc.queryForList("SELECT 1 FROM pg_locks WHERE NOT granted").isEmpty();
  }

  private void assertRefused(UUID photo, HttpStatus status, String code) {
    assertThatThrownBy(() -> service.makeCurrent(sara.jwt(), photo))
        .isInstanceOfSatisfying(
            ProblemException.class,
            refusal -> {
              assertThat(refusal.status()).isEqualTo(status);
              assertThat(refusal.code()).isEqualTo(code);
            });
  }

  private static void assertShows(MockHttpServletResponse profile, UUID photo) {
    JsonNode shown = json(profile).get("photo");
    assertThat(shown.get("url").stringValue()).isEqualTo("/media/profiles/" + photo + "/400.jpg");
    assertThat(shown.get("smallUrl").stringValue())
        .isEqualTo("/media/profiles/" + photo + "/128.jpg");
  }

  private UUID upload(User user) {
    return uploads.request(user.jwt(), new PhotoUploadRequest("image/jpeg", 100)).uploadId();
  }

  private String status(UUID photo) {
    return Objects.requireNonNull(
        jdbc.queryForObject("SELECT status FROM profile_photo WHERE id = ?", String.class, photo));
  }

  /** An upload's insert already leaves {@code updated_at} later than {@code created_at}. */
  private void resetUpdatedAt(UUID photo) {
    jdbc.update("UPDATE profile_photo SET updated_at = created_at WHERE id = ?", photo);
  }

  private boolean updatedSinceCreated(UUID photo) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT updated_at > created_at FROM profile_photo WHERE id = ?",
            Boolean.class,
            photo));
  }

  private MockHttpServletResponse me(User user) throws Exception {
    return send(get("/v1/users/me"), user);
  }

  private MockHttpServletResponse rename(User user, String ifMatch, String displayName) {
    return send(
        patch("/v1/users/me")
            .header(HttpHeaders.IF_MATCH, ifMatch)
            .contentType("application/merge-patch+json")
            .content(JSON.writeValueAsString(Map.of("displayName", displayName))),
        user);
  }

  private MockHttpServletResponse send(MockHttpServletRequestBuilder request, User user) {
    try {
      return mockMvc
          .perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + user.token()))
          .andReturn()
          .getResponse();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static String eTag(MockHttpServletResponse response) {
    return Objects.requireNonNull(response.getHeader(HttpHeaders.ETAG));
  }

  private static JsonNode json(MockHttpServletResponse response) {
    return JSON.readTree(response.getContentAsByteArray());
  }

  /** A user as the service sees it ({@code jwt}) and as a client of the API ({@code token}). */
  private record User(String username, Jwt jwt, String token) {

    static User named(String name) {
      UUID sub = UUID.randomUUID();
      String username = name + "." + sub;
      String email = name + "@example.com";
      Jwt jwt =
          Jwt.withTokenValue("unused")
              .header("alg", "none")
              .subject(sub.toString())
              .claim("preferred_username", username)
              .claim("email", email)
              .build();
      return new User(username, jwt, TOKENS.valid(sub.toString(), username, email));
    }
  }
}
