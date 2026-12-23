package io.github.jaouadioussama.pixora.user.profile;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@code PATCH /v1/users/me} against a real database: the acceptance criteria of PIXO-108. */
@AutoConfigureMockMvc
@Import(TestJwtDecoderConfig.class)
class ProfileUpdateIT extends AbstractIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String FAMILY = "👩‍👩‍👧";

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcClient jdbc;

  private final User sara = User.named("sara");
  private final User omar = User.named("omar");

  @Test
  void shouldSaveBothFieldsAndShowThemOnBothReads() throws Exception {
    String before = eTag(read(sara));

    MockHttpServletResponse response =
        update(sara, Map.of("displayName", "Sara K", "bio", "At dusk."));

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(eTag(response)).isNotEqualTo(before).isEqualTo(eTag(read(sara)));
    for (MockHttpServletResponse read : List.of(response, read(sara), publicProfile(sara))) {
      assertThat(text(read, "displayName")).isEqualTo("Sara K");
      assertThat(text(read, "bio")).isEqualTo("At dusk.");
    }
  }

  static Stream<Arguments> acceptedNames() {
    String mixed = "Zoë O'Neil-3, Σάρα 日本 😀" + "é".repeat(27); // 50 characters
    return Stream.of(
        Arguments.of("S", "S"),
        Arguments.of(mixed, mixed),
        Arguments.of(FAMILY.repeat(50), FAMILY.repeat(50)),
        Arguments.of("  Sara K  ", "Sara K"));
  }

  @ParameterizedTest
  @MethodSource("acceptedNames")
  void shouldStoreAcceptedNamesAsCleaned(String typed, String stored) throws Exception {
    update(sara, Map.of("displayName", typed));

    assertThat(text(read(sara), "displayName")).isEqualTo(stored);
  }

  @Test
  void shouldAcceptA150CharacterBioWithLineBreaksAndEmoji() throws Exception {
    String bio = (FAMILY + "👍🏽\n").repeat(49) + FAMILY + "👍🏽!";

    MockHttpServletResponse response = update(sara, Map.of("bio", bio));

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(text(read(sara), "bio")).isEqualTo(bio);
  }

  static Stream<Arguments> refusedTexts() {
    return Stream.of(
        Arguments.of("displayName", "x".repeat(51), "TOO_LONG"),
        Arguments.of("bio", FAMILY.repeat(151), "TOO_LONG"),
        // PostgreSQL can't store U+0000: it must never reach the database.
        Arguments.of("displayName", "a\u0000b", "INVALID_CHARACTERS"));
  }

  @ParameterizedTest
  @MethodSource("refusedTexts")
  void shouldRejectInvalidTextAndKeepTheProfile(String field, String value, String code)
      throws Exception {
    update(sara, Map.of("displayName", "Sara", "bio", "At dusk."));
    String before = read(sara).getContentAsString();

    MockHttpServletResponse response = update(sara, Map.of(field, value));

    assertThat(response.getStatus()).isEqualTo(400);
    JsonNode error = json(response).get("errors").get(0);
    assertThat(error.get("field").stringValue()).isEqualTo(field);
    assertThat(error.get("code").stringValue()).isEqualTo(code);
    assertThat(read(sara).getContentAsString()).isEqualTo(before);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", " \n "})
  void shouldRemoveAFieldSentAsNullEmptyOrBlank(@Nullable String value) throws Exception {
    update(sara, Map.of("displayName", "Sara", "bio", "At dusk."));

    update(sara, Collections.singletonMap("displayName", value));
    update(sara, Collections.singletonMap("bio", value));

    assertThat(json(read(sara)).has("displayName")).isFalse();
    assertThat(json(read(sara)).has("bio")).isFalse();
    assertThat(json(publicProfile(sara)).has("displayName")).isFalse();
    assertThat(json(publicProfile(sara)).has("bio")).isFalse();
  }

  @Test
  void shouldReturnTheBioExactlyAsTyped() throws Exception {
    String bio = "<b>hi</b> & bye\nhttps://example.com/?a=1&b=2\n\n  indented";

    update(sara, Map.of("bio", bio));

    assertThat(text(read(sara), "bio")).isEqualTo(bio);
    assertThat(text(publicProfile(sara), "bio")).isEqualTo(bio);
  }

  @ParameterizedTest
  @ValueSource(strings = {"username", "email", "id"})
  void shouldRefuseMembersThatCannotBeChanged(String member) throws Exception {
    String before = read(sara).getContentAsString();

    MockHttpServletResponse response =
        update(sara, Map.of("displayName", "New", member, "changed"));

    assertThat(response.getStatus()).isEqualTo(400);
    assertThat(json(response).get("errors").get(0).get("code").stringValue())
        .isEqualTo("UNKNOWN_FIELD");
    assertThat(read(sara).getContentAsString()).isEqualTo(before);
  }

  @Test
  void shouldChangeOnlyTheCallersProfile() throws Exception {
    String before = read(omar).getContentAsString();

    update(sara, Map.of("displayName", "Sara"));

    assertThat(read(omar).getContentAsString()).isEqualTo(before);
  }

  @Test
  void shouldHaveNoWriteOnAnotherUsersPath() throws Exception {
    String before = read(omar).getContentAsString();

    MockHttpServletResponse response =
        send(
            patch("/v1/users/" + omar.username())
                .header(HttpHeaders.IF_MATCH, "\"0\"")
                .contentType("application/merge-patch+json")
                .content("{\"displayName\":\"Sara\"}"),
            sara);

    assertThat(response.getStatus()).isEqualTo(405);
    assertThat(read(omar).getContentAsString()).isEqualTo(before);
  }

  @Test
  void shouldKeepTheETagWhenNothingChanges() throws Exception {
    String eTag = eTag(update(sara, Map.of("displayName", "Sara")));

    assertThat(eTag(update(sara, Map.of()))).isEqualTo(eTag);
    assertThat(eTag(update(sara, Map.of("displayName", " Sara ")))).isEqualTo(eTag);
  }

  @Test
  void shouldSetUpdatedAtWhenThePatchChangesTheProfile() throws Exception {
    read(sara);
    assertThat(updatedAt(sara)).isNull();

    update(sara, Map.of("displayName", "Sara"));
    Instant first = updatedAt(sara);
    update(sara, Map.of("bio", "At dusk."));

    assertThat(first).isNotNull();
    assertThat(updatedAt(sara)).isAfter(first);
  }

  @Test
  void shouldKeepUpdatedAtAndETagWhenThePatchChangesNothing() throws Exception {
    String eTag = eTag(update(sara, Map.of("displayName", "Sara")));
    Instant changed = updatedAt(sara);

    String afterEmpty = eTag(update(sara, Map.of()));
    String afterSame = eTag(update(sara, Map.of("displayName", " Sara ")));

    assertThat(List.of(afterEmpty, afterSame)).containsOnly(eTag);
    assertThat(changed).isNotNull();
    assertThat(updatedAt(sara)).isEqualTo(changed);
  }

  @ParameterizedTest
  @ValueSource(strings = {"\"%s-0\"", "%s-1", "W/\"%s-1\"", "\"1\"", "garbage"})
  void shouldAnswer412ForAStaleOrMalformedETag(String template) throws Exception {
    update(sara, Map.of("displayName", "Sara"));
    String ifMatch = template.formatted(text(read(sara), "id"));

    MockHttpServletResponse response = update(sara, ifMatch, Map.of("displayName", "Late"));

    assertThat(response.getStatus()).isEqualTo(412);
    assertThat(json(response).get("code").stringValue()).isEqualTo("PRECONDITION_FAILED");
    assertThat(text(read(sara), "displayName")).isEqualTo("Sara");
  }

  @Test
  void shouldGiveTwoUsersWithTheSameVersionDifferentETags() throws Exception {
    assertThat(eTag(read(sara))).isNotEqualTo(eTag(read(omar)));
  }

  // Sara's edit form is still open when Omar logs in: the save carries his session and her ETag.
  @Test
  void shouldAnswer412ForAnotherUsersETagAtTheSameVersion() throws Exception {
    String sarasETag = eTag(read(sara));
    String before = read(omar).getContentAsString();

    MockHttpServletResponse response = update(omar, sarasETag, Map.of("displayName", "Sara"));

    assertThat(response.getStatus()).isEqualTo(412);
    assertThat(read(omar).getContentAsString()).isEqualTo(before);
  }

  @Test
  void shouldLetOnlyOneOfParallelUpdatesWin() throws Exception {
    String eTag = eTag(read(sara));

    List<CompletableFuture<Integer>> calls =
        IntStream.range(0, 8)
            .mapToObj(
                i ->
                    CompletableFuture.supplyAsync(
                        () -> {
                          try {
                            return update(sara, eTag, Map.of("displayName", "Sara " + i))
                                .getStatus();
                          } catch (Exception e) {
                            throw new IllegalStateException(e);
                          }
                        }))
            .toList();

    assertThat(calls.stream().map(CompletableFuture::join))
        .containsOnlyOnce(200)
        .containsOnly(200, 412);
  }

  private @Nullable Instant updatedAt(User user) {
    Object value =
        jdbc.sql("SELECT updated_at FROM profile WHERE username = :username")
            .param("username", user.username())
            .query()
            .singleRow()
            .get("updated_at");
    return value == null ? null : ((Timestamp) value).toInstant();
  }

  private MockHttpServletResponse read(User user) throws Exception {
    return send(get("/v1/users/me"), user);
  }

  private MockHttpServletResponse publicProfile(User user) throws Exception {
    return send(get("/v1/users/" + user.username()), omar);
  }

  /** Patches the user's profile as a fresh tab would: read it, then send its ETag back. */
  private MockHttpServletResponse update(User user, Map<String, ?> patch) throws Exception {
    return update(user, eTag(read(user)), patch);
  }

  private MockHttpServletResponse update(User user, String ifMatch, Map<String, ?> patch)
      throws Exception {
    return send(
        patch("/v1/users/me")
            .header(HttpHeaders.IF_MATCH, ifMatch)
            .contentType("application/merge-patch+json")
            .content(JSON.writeValueAsString(patch)),
        user);
  }

  private MockHttpServletResponse send(MockHttpServletRequestBuilder request, User user)
      throws Exception {
    return mockMvc
        .perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + user.token()))
        .andReturn()
        .getResponse();
  }

  private static String eTag(MockHttpServletResponse response) {
    return Objects.requireNonNull(response.getHeader(HttpHeaders.ETAG));
  }

  private static JsonNode json(MockHttpServletResponse response) throws Exception {
    return JSON.readTree(response.getContentAsByteArray());
  }

  private static String text(MockHttpServletResponse response, String field) throws Exception {
    return json(response).get(field).stringValue();
  }

  private record User(String username, String token) {

    static User named(String name) {
      UUID sub = UUID.randomUUID();
      String username = name + "." + sub;
      return new User(username, TOKENS.valid(sub.toString(), username, name + "@example.com"));
    }
  }
}
