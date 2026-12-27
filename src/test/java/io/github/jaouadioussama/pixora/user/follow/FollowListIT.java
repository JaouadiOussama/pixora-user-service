package io.github.jaouadioussama.pixora.user.follow;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig;
import io.github.jaouadioussama.pixora.user.contract.ContractValidator;
import jakarta.persistence.EntityManagerFactory;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The follower and following lists. Every response is also checked against the contract, under its
 * public path at the gateway.
 */
@AutoConfigureMockMvc
@Import(TestJwtDecoderConfig.class)
class FollowListIT extends AbstractIntegrationTest {

  private static final OffsetDateTime NOON =
      OffsetDateTime.of(2026, 1, 1, 12, 0, 0, 0, ZoneOffset.UTC);

  private final ContractValidator contract = ContractValidator.forUserService();

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private EntityManagerFactory entityManagerFactory;

  @Test
  void shouldPutTheFollowerAndTheFollowedOnTheRightSides() throws Exception {
    Person ali = person("ali");
    Person sara = person("sara");

    follow(ali, sara);

    for (Person caller : List.of(ali, sara)) {
      assertThat(usernames(caller, sara, Side.FOLLOWERS)).containsExactly(ali.username());
      assertThat(usernames(caller, sara, Side.FOLLOWING)).isEmpty();
      assertThat(usernames(caller, ali, Side.FOLLOWING)).containsExactly(sara.username());
    }
  }

  @Test
  void shouldShowTheNameAndPhotoOnlyWhenSet() throws Exception {
    Person sara = person("sara");
    Person plain = person("plain");
    Person named = person("named");
    UUID photo = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO profile_photo (id, profile_id, status, created_at, updated_at)"
            + " VALUES (?, ?, 'CURRENT', now(), now())",
        photo,
        named.id());
    jdbc.update(
        "UPDATE profile SET display_name = 'Lina B.', bio = 'Hello', photo_id = ? WHERE id = ?",
        photo,
        named.id());
    insertFollow(plain, sara, NOON);
    insertFollow(named, sara, NOON.plusDays(1));

    String json = page(sara, sara, Side.FOLLOWERS, "");

    List<Map<String, Object>> items = JsonPath.read(json, "$.items");
    String folder = "/media/profiles/" + photo + "/";
    assertThat(items)
        .containsExactly(
            Map.of(
                "id", named.id().toString(),
                "username", named.username(),
                "displayName", "Lina B.",
                "photo", Map.of("url", folder + "400.jpg", "smallUrl", folder + "128.jpg")),
            Map.of("id", plain.id().toString(), "username", plain.username()));
  }

  @ParameterizedTest
  @EnumSource
  void shouldPutTheMostRecentFollowFirstAlsoAfterFollowingAgain(Side side) throws Exception {
    Person sara = person("sara");
    Person first = person("first");
    Person second = person("second");
    side.follow(this, first, sara);
    side.follow(this, second, sara);
    assertThat(usernames(sara, sara, side)).containsExactly(second.username(), first.username());

    side.unfollow(this, first, sara);
    side.follow(this, first, sara);

    assertThat(usernames(sara, sara, side)).containsExactly(first.username(), second.username());
  }

  @ParameterizedTest
  @EnumSource
  void shouldPageFortyFiveAsTwentyTwentyFive(Side side) throws Exception {
    Person sara = person("sara");
    List<String> newestFirst = listed(sara, side, 45);

    List<List<String>> pages = pagesFrom(sara, side, "", null);

    assertThat(pages).map(List::size).containsExactly(20, 20, 5);
    assertThat(pages.stream().flatMap(List::stream)).containsExactlyElementsOf(newestFirst);
  }

  @ParameterizedTest
  @EnumSource
  void shouldGiveOnePageForExactlyTwenty(Side side) throws Exception {
    Person sara = person("sara");
    listed(sara, side, 20);

    String json = page(sara, sara, side, "");

    assertThat(JsonPath.<List<Object>>read(json, "$.items")).hasSize(20);
    assertThat(json).doesNotContain("nextCursor");
  }

  @ParameterizedTest
  @EnumSource
  void shouldNeitherRepeatNorSkipWhenTheListChangesBetweenPages(Side side) throws Exception {
    Person sara = person("sara");
    List<String> before = listed(sara, side, 5);
    String firstPage = page(sara, sara, side, "limit=2");
    String cursor = JsonPath.read(firstPage, "$.nextCursor");
    Person late = person("late");
    side.follow(this, late, sara);
    // The last one sent leaves: the cursor must not depend on that row.
    jdbc.update(
        "DELETE FROM follow WHERE (follower_id = ? OR followed_id = ?) AND EXISTS (SELECT 1 FROM"
            + " profile p WHERE p.id IN (follower_id, followed_id) AND p.username = ?)",
        sara.id(),
        sara.id(),
        before.get(1));

    List<List<String>> rest = pagesFrom(sara, side, "limit=2", cursor);

    assertThat(rest.stream().flatMap(List::stream)).containsExactlyElementsOf(before.subList(2, 5));
    assertThat(usernames(sara, sara, side)).startsWith(late.username()).hasSize(5);
  }

  /** Ties are ordered by the listed person's id, and no microsecond is lost in the cursor. */
  @ParameterizedTest
  @EnumSource
  void shouldShowEveryoneOnceAcrossEqualAndAdjacentInstants(Side side) throws Exception {
    Person sara = person("sara");
    OffsetDateTime time = NOON.plus(123456, ChronoUnit.MICROS);
    List<Followed> follows = new ArrayList<>();
    for (int micros : new int[] {-1, 0, 0, 0, 0, 1, 2}) {
      Followed followed = new Followed(person("tie"), time.plus(micros, ChronoUnit.MICROS));
      side.insert(this, followed.person(), sara, followed.at());
      follows.add(followed);
    }
    Comparator<Followed> oldestFirst =
        Comparator.comparing(Followed::at)
            .thenComparing(followed -> followed.person().id().toString());

    for (int limit = 1; limit <= 3; limit++) {
      List<List<String>> pages = pagesFrom(sara, side, "limit=" + limit, null);

      assertThat(pages.stream().flatMap(List::stream))
          .containsExactlyElementsOf(
              follows.stream()
                  .sorted(oldestFirst.reversed())
                  .map(followed -> followed.person().username())
                  .toList());
    }
  }

  @ParameterizedTest
  @EnumSource
  void shouldAnswerAnEmptyListForNobody(Side side) throws Exception {
    Person sara = person("sara");

    String json = page(sara, sara, side, "");

    assertThat(json).isEqualTo("{\"items\":[]}");
  }

  @Test
  void shouldIgnoreCapitalsInTheUsername() throws Exception {
    Person ali = person("ali");
    Person sara = person("sara");
    insertFollow(ali, sara, NOON);

    List<String> found =
        usernames(sara, new Person(sara.id(), sara.username().toUpperCase()), Side.FOLLOWERS);

    assertThat(found).containsExactly(ali.username());
  }

  @ParameterizedTest
  @EnumSource
  void shouldAnswer404ForAnUnknownUsername(Side side) throws Exception {
    MockHttpServletResponse response = send(person("ali"), "nobody", side, "");

    assertThat(response.getStatus()).isEqualTo(404);
    assertThat(response.getContentAsString()).contains("\"code\":\"PROFILE_NOT_FOUND\"");
  }

  @ParameterizedTest
  @EnumSource
  void shouldRefuseARequestWithoutAToken(Side side) throws Exception {
    Person sara = person("sara");
    insertFollow(person("ali"), sara, NOON);
    insertFollow(sara, person("tom"), NOON);

    MockHttpServletResponse response =
        mockMvc.perform(get(side.path(), sara.username())).andReturn().getResponse();

    contract.assertConforms("GET", "/api" + side.path(), response);
    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(response.getContentAsString()).doesNotContain("items", "ali.", "tom.");
  }

  /** The username is unknown: the input is checked first, as the contract says. */
  @ParameterizedTest
  @CsvSource({
    "limit=0",
    "limit=101",
    "limit=abc",
    "cursor=",
    "cursor=garbage",
    // A cursor that stops short, then one with a broken date and one with a broken id.
    "cursor=MjAyNi0wMS0wMVQxMjowMDowMFp8MDE5MmY1ZTQtN2MzYS",
    "cursor=MjAyNi0xMy0wMVQxMjowMDowMFp8MDE5MmY1ZTQtN2MzYS03ZDJlLTliMWEtM2Y0YzVkNmU3Zjgy",
    "cursor=MjAyNi0wMS0wMVQxMjowMDowMFp8bm90LWFuLWlk"
  })
  void shouldRefuseABadLimitOrCursorBeforeLookingUpTheUsername(String query) throws Exception {
    Person ali = person("ali");

    for (Side side : Side.values()) {
      MockHttpServletResponse response = send(ali, "nobody", side, query);

      assertThat(response.getStatus()).isEqualTo(400);
      assertThat(response.getContentAsString())
          .contains("\"code\":\"BAD_REQUEST\"")
          .doesNotContain("errors");
    }
  }

  @ParameterizedTest
  @EnumSource
  void shouldRunTheSameNumberOfQueriesForAnyPageSize(Side side) throws Exception {
    Person sara = person("sara");
    listed(sara, side, 21);
    Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    statistics.setStatisticsEnabled(true);
    try {
      statistics.clear();
      page(sara, sara, side, "limit=2");
      long forTwo = statistics.getPrepareStatementCount();
      statistics.clear();
      page(sara, sara, side, "limit=20");

      assertThat(statistics.getPrepareStatementCount()).isEqualTo(forTwo).isEqualTo(3);
    } finally {
      statistics.setStatisticsEnabled(false);
    }
  }

  private enum Side {
    FOLLOWERS("/v1/users/{username}/followers"),
    FOLLOWING("/v1/users/{username}/following");

    private final String path;

    Side(String path) {
      this.path = path;
    }

    String path() {
      return path;
    }

    /** Puts {@code other} in this list of {@code owner}, through the API. */
    void follow(FollowListIT test, Person other, Person owner) throws Exception {
      if (this == FOLLOWERS) {
        test.follow(other, owner);
      } else {
        test.follow(owner, other);
      }
    }

    void unfollow(FollowListIT test, Person other, Person owner) throws Exception {
      Person follower = this == FOLLOWERS ? other : owner;
      Person followed = this == FOLLOWERS ? owner : other;
      test.change(follower, delete("/v1/users/me/following/{id}", followed.id()));
    }

    void insert(FollowListIT test, Person other, Person owner, OffsetDateTime at) {
      if (this == FOLLOWERS) {
        test.insertFollow(other, owner, at);
      } else {
        test.insertFollow(owner, other, at);
      }
    }
  }

  private record Person(UUID id, String username) {}

  private record Followed(Person person, OffsetDateTime at) {}

  private Person person(String name) {
    UUID id = UUID.randomUUID();
    Person person = new Person(id, name + "." + id);
    jdbc.update(
        "INSERT INTO profile (id, username, email, created_at) VALUES (?, ?, ?, now())",
        id,
        person.username(),
        "user@example.com");
    return person;
  }

  /** Fills a list of {@code owner} with this many people and returns their names, newest first. */
  private List<String> listed(Person owner, Side side, int count) {
    return IntStream.range(0, count)
        .mapToObj(
            i -> {
              Person other = person("listed");
              side.insert(this, other, owner, NOON.minusMinutes(i));
              return other.username();
            })
        .toList();
  }

  private void insertFollow(Person follower, Person followed, OffsetDateTime at) {
    jdbc.update(
        "INSERT INTO follow (follower_id, followed_id, created_at) VALUES (?, ?, ?)",
        follower.id(),
        followed.id(),
        at);
  }

  private void follow(Person follower, Person followed) throws Exception {
    change(follower, put("/v1/users/me/following/{id}", followed.id()));
  }

  private void change(Person caller, MockHttpServletRequestBuilder request) throws Exception {
    assertThat(mockMvc.perform(as(caller, request)).andReturn().getResponse().getStatus())
        .isEqualTo(204);
  }

  private static MockHttpServletRequestBuilder as(
      Person caller, MockHttpServletRequestBuilder request) {
    String token = TOKENS.valid(caller.id().toString(), caller.username(), "user@example.com");
    return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
  }

  private MockHttpServletResponse send(Person caller, String username, Side side, String query)
      throws Exception {
    String url = side.path().replace("{username}", username) + "?" + query;
    MockHttpServletResponse response =
        mockMvc.perform(as(caller, get(url))).andReturn().getResponse();
    contract.assertConforms("GET", "/api" + side.path(), response);
    return response;
  }

  private String page(Person caller, Person owner, Side side, String query) throws Exception {
    MockHttpServletResponse response = send(caller, owner.username(), side, query);
    assertThat(response.getStatus()).isEqualTo(200);
    return response.getContentAsString();
  }

  private List<String> usernames(Person caller, Person owner, Side side) throws Exception {
    return JsonPath.read(page(caller, owner, side, ""), "$.items[*].username");
  }

  /** The usernames of each page, following the cursors to the last one. */
  private List<List<String>> pagesFrom(
      Person owner, Side side, String query, @Nullable String cursor) throws Exception {
    List<List<String>> pages = new ArrayList<>();
    String next = cursor;
    do {
      String json = page(owner, owner, side, next == null ? query : query + "&cursor=" + next);
      pages.add(JsonPath.read(json, "$.items[*].username"));
      next = json.contains("\"nextCursor\"") ? JsonPath.read(json, "$.nextCursor") : null;
    } while (next != null && pages.size() < 100);
    return pages;
  }
}
