package io.github.jaouadioussama.pixora.user.follow;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig;
import io.github.jaouadioussama.pixora.user.contract.ContractValidator;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Following and unfollowing, and what a profile read says about follows. Every response is also
 * checked against the contract, under its public path at the gateway.
 */
@AutoConfigureMockMvc
@Import(TestJwtDecoderConfig.class)
class FollowControllerIT extends AbstractIntegrationTest {

  private static final String FOLLOWING = "/api/v1/me/following/{userId}";
  private static final String PROFILE = "/api/v1/users/{username}";

  private final ContractValidator contract = ContractValidator.forUserService();

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void shouldSayFollowedByMeAfterAFollowAlsoWithANewToken() throws Exception {
    User ali = signedUp("ali");
    User sara = signedUp("sara");
    assertThat(followedByMe(ali, sara)).isFalse();

    MockHttpServletResponse response = follow(ali, sara.id());

    assertThat(response.getStatus()).isEqualTo(204);
    assertThat(followedByMe(ali, sara)).isTrue();
  }

  @Test
  void shouldSayNotFollowedByMeAfterAnUnfollow() throws Exception {
    User ali = signedUp("ali");
    User sara = signedUp("sara");
    follow(ali, sara.id());

    MockHttpServletResponse response = unfollow(ali, sara.id());

    assertThat(response.getStatus()).isEqualTo(204);
    assertThat(followedByMe(ali, sara)).isFalse();
  }

  @Test
  void shouldFollowInOneDirectionOnly() throws Exception {
    User ali = signedUp("ali");
    User sara = signedUp("sara");

    follow(ali, sara.id());

    assertThat(followedByMe(ali, sara)).isTrue();
    assertThat(followedByMe(sara, ali)).isFalse();
  }

  @Test
  void shouldRefuseFollowingYourselfAndStoreNothing() throws Exception {
    User ali = signedUp("ali");

    MockHttpServletResponse response = follow(ali, ali.id());

    assertThat(response.getStatus()).isEqualTo(409);
    assertThat(response.getContentAsString())
        .contains("\"code\":\"CANNOT_FOLLOW_YOURSELF\"")
        .contains("problem-types.md#cannot-follow-yourself")
        .contains("\"title\":\"You can't follow yourself\"");
    assertThat(followsOf(ali)).isEmpty();
    assertThat(followedByMe(ali, ali)).isFalse();
  }

  @Test
  void shouldRefuseFollowingYourselfBeforeHavingAProfile() throws Exception {
    User newcomer = newUser("new");

    MockHttpServletResponse response = follow(newcomer, newcomer.id());

    assertThat(response.getStatus()).isEqualTo(409);
  }

  @Test
  void shouldLetACallerWithoutAProfileFollow() throws Exception {
    User newcomer = newUser("new");
    User sara = signedUp("sara");

    MockHttpServletResponse response = follow(newcomer, sara.id());

    assertThat(response.getStatus()).isEqualTo(204);
    assertThat(followsOf(newcomer)).containsExactly(sara.id());
  }

  @Test
  void shouldKeepTheFirstFollowWhenFollowedTwice() throws Exception {
    User ali = signedUp("ali");
    User sara = signedUp("sara");
    follow(ali, sara.id());
    OffsetDateTime first = OffsetDateTime.of(2026, 1, 1, 12, 0, 0, 0, ZoneOffset.UTC);
    jdbc.update("UPDATE follow SET created_at = ? WHERE follower_id = ?", first, ali.id());

    MockHttpServletResponse second = follow(ali, sara.id());

    assertThat(second.getStatus()).isEqualTo(204);
    assertThat(followsOf(ali)).containsExactly(sara.id());
    assertThat(
            jdbc.queryForObject(
                "SELECT created_at FROM follow WHERE follower_id = ?",
                OffsetDateTime.class,
                ali.id()))
        .isAtSameInstantAs(first);
    unfollow(ali, sara.id());
    assertThat(followedByMe(ali, sara)).isFalse();
  }

  /** The caller has no profile row yet either, so creating it races too. */
  @Test
  void shouldKeepOneRowWhenTheFollowsRunInParallel() throws Exception {
    User ali = newUser("ali");
    User sara = signedUp("sara");
    CountDownLatch go = new CountDownLatch(1);

    List<CompletableFuture<Integer>> calls =
        IntStream.range(0, 8)
            .mapToObj(
                i ->
                    CompletableFuture.supplyAsync(
                        () -> {
                          try {
                            go.await();
                            return follow(ali, sara.id()).getStatus();
                          } catch (Exception e) {
                            throw new IllegalStateException(e);
                          }
                        }))
            .toList();
    go.countDown();

    assertThat(calls).allSatisfy(call -> assertThat(call.join()).isEqualTo(204));
    assertThat(followsOf(ali)).containsExactly(sara.id());
    assertThat(counts(sara, sara)).isEqualTo(new Counts(1, 0));
  }

  /** The rows go straight into the table, as follows made before the counts existed. */
  @Test
  void shouldCountTheRowsAlreadyInTheTableWithoutSwappingThem() throws Exception {
    User ali = signedUp("ali");
    User sara = signedUp("sara");
    User tom = signedUp("tom");
    User lena = signedUp("lena");
    insertFollow(ali, sara);
    insertFollow(tom, sara);
    insertFollow(lena, sara);
    insertFollow(sara, ali);
    insertFollow(sara, tom);

    Counts onSomeoneElses = counts(lena, sara);
    Counts onHerOwn = counts(sara, sara);

    assertThat(onSomeoneElses).isEqualTo(new Counts(3, 2));
    assertThat(onHerOwn).isEqualTo(new Counts(3, 2));
  }

  @Test
  void shouldCountZeroBothWaysForSomeoneWithNoFollows() throws Exception {
    User ali = signedUp("ali");
    User sara = signedUp("sara");
    User tom = signedUp("tom");
    follow(ali, tom.id());

    Counts counts = counts(ali, sara);

    assertThat(counts).isEqualTo(new Counts(0, 0));
  }

  @Test
  void shouldMoveBothCountsOnAFollowAndBackOnAnUnfollow() throws Exception {
    User ali = signedUp("ali");
    User sara = signedUp("sara");
    User tom = signedUp("tom");

    follow(ali, sara.id());

    assertThat(counts(tom, sara)).isEqualTo(new Counts(1, 0));
    assertThat(counts(tom, ali)).isEqualTo(new Counts(0, 1));

    unfollow(ali, sara.id());

    assertThat(counts(tom, sara)).isEqualTo(new Counts(0, 0));
    assertThat(counts(tom, ali)).isEqualTo(new Counts(0, 0));
  }

  @Test
  void shouldCountARepeatedFollowAndUnfollowOnce() throws Exception {
    User ali = signedUp("ali");
    User sara = signedUp("sara");
    User tom = signedUp("tom");
    follow(tom, sara.id());

    follow(ali, sara.id());
    follow(ali, sara.id());

    assertThat(counts(ali, sara)).isEqualTo(new Counts(2, 0));

    unfollow(ali, sara.id());
    unfollow(ali, sara.id());

    assertThat(counts(ali, sara)).isEqualTo(new Counts(1, 0));
  }

  @Test
  void shouldAnswer204WhenUnfollowedTwice() throws Exception {
    User ali = signedUp("ali");
    User sara = signedUp("sara");
    follow(ali, sara.id());

    assertThat(unfollow(ali, sara.id()).getStatus()).isEqualTo(204);
    assertThat(unfollow(ali, sara.id()).getStatus()).isEqualTo(204);
    assertThat(followsOf(ali)).isEmpty();
  }

  @Test
  void shouldChangeOnlyTheCallersFollowsWhenTheRequestNamesAnotherUser() throws Exception {
    User ali = signedUp("ali");
    User sara = signedUp("sara");
    User tom = signedUp("tom");
    User lena = signedUp("lena");
    follow(sara, tom.id());
    follow(ali, tom.id());

    int put = send(namingSara(HttpMethod.PUT, lena, sara), ali, FOLLOWING).getStatus();
    int delete = send(namingSara(HttpMethod.DELETE, tom, sara), ali, FOLLOWING).getStatus();

    assertThat(List.of(put, delete)).containsExactly(204, 204);
    assertThat(followsOf(ali)).containsExactly(lena.id());
    assertThat(followsOf(sara)).containsExactly(tom.id());
  }

  @Test
  void shouldAnswer404ToAFollowAnd204ToAnUnfollowOfAnUnknownUser() throws Exception {
    User ali = signedUp("ali");
    UUID nobody = UUID.randomUUID();

    MockHttpServletResponse followed = follow(ali, nobody);

    assertThat(followed.getStatus()).isEqualTo(404);
    assertThat(followed.getContentAsString()).contains("\"code\":\"PROFILE_NOT_FOUND\"");
    assertThat(unfollow(ali, nobody).getStatus()).isEqualTo(204);
  }

  @ParameterizedTest
  @CsvSource({"PUT, sara.k", "DELETE, sara.k", "PUT, 1-1-1-1-1", "DELETE, 1-1-1-1-1"})
  void shouldRefuseAnIdThatIsNotAUuid(String method, String userId) throws Exception {
    MockHttpServletResponse response =
        send(
            request(HttpMethod.valueOf(method), "/v1/users/me/following/" + userId),
            newUser("ali"),
            FOLLOWING);

    assertThat(response.getStatus()).isEqualTo(400);
    assertThat(response.getContentAsString()).contains("\"code\":\"BAD_REQUEST\"");
  }

  @ParameterizedTest
  @ValueSource(strings = {"PUT", "DELETE"})
  void shouldRefuseARequestWithoutATokenAndChangeNothing(String method) throws Exception {
    User ali = signedUp("ali");
    User sara = signedUp("sara");
    follow(ali, sara.id());

    MockHttpServletResponse response =
        mockMvc
            .perform(request(HttpMethod.valueOf(method), "/v1/users/me/following/" + sara.id()))
            .andReturn()
            .getResponse();

    contract.assertConforms(method, FOLLOWING, response);
    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM follow WHERE followed_id = ?", Integer.class, sara.id()))
        .isEqualTo(1);
  }

  private record User(UUID id, String username) {

    /** A new token on every call. */
    String token() {
      return TOKENS.valid(id.toString(), username, "user@example.com");
    }
  }

  private record Counts(int followers, int following) {}

  private static User newUser(String name) {
    UUID id = UUID.randomUUID();
    return new User(id, name + "." + id);
  }

  private User signedUp(String name) throws Exception {
    User user = newUser(name);
    MockHttpServletResponse response =
        mockMvc
            .perform(
                request(HttpMethod.GET, "/v1/users/me")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + user.token()))
            .andReturn()
            .getResponse();
    assertThat(response.getStatus()).isEqualTo(200);
    return user;
  }

  private MockHttpServletResponse follow(User caller, UUID userId) throws Exception {
    return send(request(HttpMethod.PUT, "/v1/users/me/following/" + userId), caller, FOLLOWING);
  }

  private MockHttpServletResponse unfollow(User caller, UUID userId) throws Exception {
    return send(request(HttpMethod.DELETE, "/v1/users/me/following/" + userId), caller, FOLLOWING);
  }

  private static MockHttpServletRequestBuilder namingSara(
      HttpMethod method, User target, User sara) {
    return request(method, "/v1/users/me/following/" + target.id())
        .queryParam("followerId", sara.id().toString())
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"followerId\":\"" + sara.id() + "\"}");
  }

  private Counts counts(User caller, User profile) throws Exception {
    String json = read(caller, profile);
    return new Counts(
        JsonPath.read(json, "$.followerCount"), JsonPath.read(json, "$.followingCount"));
  }

  private String read(User caller, User profile) throws Exception {
    return send(request(HttpMethod.GET, "/v1/users/" + profile.username()), caller, PROFILE)
        .getContentAsString();
  }

  private boolean followedByMe(User caller, User profile) throws Exception {
    String json = read(caller, profile);
    assertThat(json).containsPattern("\"followedByMe\":(true|false)");
    return json.contains("\"followedByMe\":true");
  }

  private MockHttpServletResponse send(
      MockHttpServletRequestBuilder builder, User caller, String publicPath) throws Exception {
    MvcResult result =
        mockMvc
            .perform(builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + caller.token()))
            .andReturn();
    String method = Objects.requireNonNull(result.getRequest().getMethod());
    contract.assertConforms(method, publicPath, result.getResponse());
    return result.getResponse();
  }

  private void insertFollow(User follower, User followed) {
    jdbc.update(
        "INSERT INTO follow (follower_id, followed_id, created_at) VALUES (?, ?, now())",
        follower.id(),
        followed.id());
  }

  private List<UUID> followsOf(User follower) {
    return jdbc.queryForList(
        "SELECT followed_id FROM follow WHERE follower_id = ?", UUID.class, follower.id());
  }
}
