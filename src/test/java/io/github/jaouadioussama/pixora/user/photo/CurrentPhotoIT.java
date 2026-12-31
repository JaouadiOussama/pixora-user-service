package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig;
import io.github.jaouadioussama.pixora.user.contract.ContractValidator;
import java.util.List;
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
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Saving an upload as the current photo, removing it, and reading the profile back. Saves call the
 * service ({@link PhotoSaveEndpointIT} goes through the endpoint); removals go through the
 * endpoint.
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
  @Autowired private PhotoCleanup cleanup;
  @Autowired private S3Client s3;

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

  @Test
  void shouldAnswer204AndRemoveThePhotoFromBothProfileReads() throws Exception {
    UUID photo = upload(sara);
    service.makeCurrent(sara.jwt(), photo);
    String before = eTag(me(sara));
    resetUpdatedAt(photo);

    MockHttpServletResponse response = remove(sara);

    assertThat(response.getStatus()).isEqualTo(204);
    contract.assertConforms("DELETE", "/api/v1/me/photo", response);
    assertThat(status(photo)).isEqualTo("RETIRED");
    assertThat(updatedSinceCreated(photo)).isTrue();
    MockHttpServletResponse me = me(sara);
    assertShowsNoPhoto(me);
    assertThat(eTag(me)).isNotEqualTo(before);
    assertShowsNoPhoto(send(get("/v1/users/" + sara.username()), User.named("omar")));
  }

  @Test
  void shouldDeleteTheRemovedPhotosRowAndFilesOnceItIsOverAnHourOld() throws Exception {
    UUID photo = upload(sara);
    String raw = "profiles/" + photo;
    List<String> jpegs = List.of(raw + "/400.jpg", raw + "/128.jpg");
    s3.putObject(r -> r.bucket("uploads").key(raw), RequestBody.fromString("photo"));
    jpegs.forEach(
        key -> s3.putObject(r -> r.bucket("media").key(key), RequestBody.fromString("photo")));
    service.makeCurrent(sara.jwt(), photo);
    remove(sara);
    jdbc.update(
        "UPDATE profile_photo SET created_at = now() - make_interval(mins => 61) WHERE id = ?",
        photo);

    cleanup.run();

    assertThat(exists("uploads", raw)).isFalse();
    assertThat(jpegs).noneMatch(key -> exists("media", key));
    assertThat(jdbc.queryForList("SELECT id FROM profile_photo WHERE id = ?", photo)).isEmpty();
  }

  @Test
  void shouldAnswer204AndChangeNothingWhenThereIsNoPhoto() throws Exception {
    UUID pending = upload(sara);
    String before = eTag(me(sara));

    MockHttpServletResponse response = remove(sara);

    assertThat(response.getStatus()).isEqualTo(204);
    assertThat(eTag(me(sara))).isEqualTo(before);
    assertThat(status(pending)).isEqualTo("PENDING");
  }

  @Test
  void shouldLeaveAnotherUsersPhotoWhenTheCallerRemovesTheirs() throws Exception {
    service.makeCurrent(sara.jwt(), upload(sara));
    User omar = User.named("omar");
    me(omar);
    UUID omars = upload(omar);
    service.makeCurrent(omar.jwt(), omars);

    remove(sara);

    assertThat(status(omars)).isEqualTo("CURRENT");
    assertShows(me(omar), omars);
  }

  @Test
  void shouldAnswer401WhenAPhotoIsRemovedWithoutAToken() throws Exception {
    MockHttpServletResponse response =
        mockMvc.perform(delete("/v1/users/me/photo")).andReturn().getResponse();

    assertThat(response.getStatus()).isEqualTo(401);
    contract.assertConforms("DELETE", "/api/v1/me/photo", response);
  }

  @Test
  void shouldKeepBothChangesWhenARemovalWaitsForAPatch() throws Exception {
    service.makeCurrent(sara.jwt(), upload(sara));
    String eTag = eTag(me(sara));

    MockHttpServletResponse response =
        whileUncommitted(
            () -> assertThat(rename(sara, eTag, "Sara K.").getStatus()).isEqualTo(200),
            () -> remove(sara));

    assertThat(response.getStatus()).isEqualTo(204);
    MockHttpServletResponse me = me(sara);
    assertShowsNoPhoto(me);
    assertThat(json(me).get("displayName").stringValue()).isEqualTo("Sara K.");
  }

  @Test
  void shouldAnswer412ToAPatchThatWaitsForARemoval() throws Exception {
    service.makeCurrent(sara.jwt(), upload(sara));
    String eTag = eTag(me(sara));

    MockHttpServletResponse response =
        whileUncommitted(() -> remove(sara), () -> rename(sara, eTag, "Sara K."));

    assertThat(response.getStatus()).isEqualTo(412);
    MockHttpServletResponse me = me(sara);
    assertShowsNoPhoto(me);
    assertThat(json(me).has("displayName")).isFalse();
  }

  /** The removal locks the profile first; otherwise it misses the photo this save commits. */
  @Test
  void shouldRemoveThePhotoOfASaveThatIsStillRunning() throws Exception {
    service.makeCurrent(sara.jwt(), upload(sara));
    UUID second = upload(sara);

    whileUncommitted(() -> service.makeCurrent(sara.jwt(), second), () -> remove(sara));

    assertThat(status(second)).isEqualTo("RETIRED");
    assertShowsNoPhoto(me(sara));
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

  private static void assertShowsNoPhoto(MockHttpServletResponse profile) {
    assertThat(profile.getStatus()).isEqualTo(200);
    assertThat(json(profile).has("photo")).isFalse();
  }

  private boolean exists(String bucket, String key) {
    try {
      s3.headObject(r -> r.bucket(bucket).key(key));
      return true;
    } catch (NoSuchKeyException e) {
      return false;
    }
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

  private MockHttpServletResponse remove(User user) {
    return send(delete("/v1/users/me/photo"), user);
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
