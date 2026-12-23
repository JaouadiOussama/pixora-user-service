package io.github.jaouadioussama.pixora.user.profile;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.filter.OncePerRequestFilter;

@Import({TestJwtDecoderConfig.class, ProfileControllerIT.ThreadRecorder.class})
class ProfileControllerIT extends AbstractIntegrationTest {

  private static final ConcurrentLinkedQueue<Boolean> REQUEST_THREAD_IS_VIRTUAL =
      new ConcurrentLinkedQueue<>();

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void shouldCreateTheProfileOnFirstCallAndReturnTheSameOneOnTheSecond() {
    UUID sub = UUID.randomUUID();
    String token = TOKENS.valid(sub.toString(), "sara." + sub, "sara@example.com");

    ProfileResponse first = me(token);
    ProfileResponse second = me(token);

    assertThat(first)
        .isEqualTo(new ProfileResponse(sub, "sara." + sub, "sara@example.com", null, null, null));
    assertThat(second).isEqualTo(first);
    assertThat(profilesWithId(sub)).isEqualTo(1);
  }

  @Test
  void shouldKeepTheSameETagWhileTheProfileDoesNotChange() {
    UUID sub = UUID.randomUUID();
    String token = TOKENS.valid(sub.toString(), "max." + sub, "max@example.com");

    String first = eTag(token);
    String second = eTag(token);

    assertThat(first).isEqualTo("\"" + sub + "-0\"");
    assertThat(second).isEqualTo(first);
  }

  @Test
  void shouldReturnTheSameProfileForANewTokenOfTheSameUser() {
    UUID sub = UUID.randomUUID();
    String firstToken = TOKENS.valid(sub.toString(), "noor." + sub, "noor@example.com");
    String newToken = TOKENS.valid(sub.toString(), "noor." + sub, "noor@example.com");

    ProfileResponse first = me(firstToken);
    ProfileResponse second = me(newToken);

    assertThat(newToken).isNotEqualTo(firstToken);
    assertThat(second).isEqualTo(first);
    assertThat(profilesWithId(sub)).isEqualTo(1);
  }

  @Test
  void shouldCreateExactlyOneProfileWhenTwoFirstCallsRunInParallel() {
    UUID sub = UUID.randomUUID();
    String token = TOKENS.valid(sub.toString(), "lena." + sub, "lena@example.com");
    int callers = 8;
    CountDownLatch go = new CountDownLatch(1);

    List<CompletableFuture<ProfileResponse>> calls =
        IntStream.range(0, callers)
            .mapToObj(
                i ->
                    CompletableFuture.supplyAsync(
                        () -> {
                          awaitQuietly(go);
                          return me(token);
                        }))
            .toList();
    go.countDown();

    assertThat(calls).allSatisfy(call -> assertThat(call.join().id()).isEqualTo(sub));
    assertThat(profilesWithId(sub)).isEqualTo(1);
  }

  @Test
  void shouldReturnAnotherUsersProfileWithoutTheEmail() {
    UUID sara = UUID.randomUUID();
    String username = "sara." + sara;
    me(TOKENS.valid(sara.toString(), username, "sara@example.com"));
    jdbc.update(
        "UPDATE profile SET display_name = ?, bio = ? WHERE id = ?", "Sara K.", "At dusk.", sara);
    UUID reader = UUID.randomUUID();

    String json =
        profile(TOKENS.valid(reader.toString(), "reader." + reader, "r@example.com"), username);

    assertThat(json)
        .contains("\"id\":\"" + sara + "\"")
        .contains("\"username\":\"" + username + "\"")
        .contains("\"displayName\":\"Sara K.\"")
        .contains("\"bio\":\"At dusk.\"")
        .doesNotContain("email");
  }

  @Test
  void shouldReturnTheProfileWhateverTheCapitalsOfTheUsername() {
    UUID sub = UUID.randomUUID();
    String username = "sara.k." + sub;
    me(TOKENS.valid(sub.toString(), username, "sara@example.com"));

    String json = profile(reader(), username.replace("sara.k", "Sara.K"));

    assertThat(json).contains("\"username\":\"" + username + "\"");
  }

  @Test
  void shouldAnswer404ForAUsernameThatBreaksTheSignUpPattern() {
    assertThatThrownBy(() -> profile(reader(), "not-a-username!"))
        .isInstanceOfSatisfying(
            HttpClientErrorException.NotFound.class,
            e -> assertThat(e.getResponseBodyAsString()).contains("PROFILE_NOT_FOUND"));
  }

  @Test
  void shouldHandleTheRequestOnAVirtualThread() {
    UUID sub = UUID.randomUUID();
    REQUEST_THREAD_IS_VIRTUAL.clear();

    me(TOKENS.valid(sub.toString(), "kim." + sub, "kim@example.com"));

    assertThat(REQUEST_THREAD_IS_VIRTUAL).containsExactly(true);
  }

  private ProfileResponse me(String token) {
    return Objects.requireNonNull(
        RestClient.create("http://localhost:" + port)
            .get()
            .uri("/v1/users/me")
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            .retrieve()
            .body(ProfileResponse.class));
  }

  private @Nullable String eTag(String token) {
    return RestClient.create("http://localhost:" + port)
        .get()
        .uri("/v1/users/me")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
        .retrieve()
        .toBodilessEntity()
        .getHeaders()
        .getETag();
  }

  private String profile(String token, String username) {
    return Objects.requireNonNull(
        RestClient.create("http://localhost:" + port)
            .get()
            .uri("/v1/users/" + username)
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            .retrieve()
            .body(String.class));
  }

  private int profilesWithId(UUID id) {
    return Objects.requireNonNull(
        jdbc.queryForObject("SELECT count(*) FROM profile WHERE id = ?", Integer.class, id));
  }

  private static String reader() {
    UUID sub = UUID.randomUUID();
    return TOKENS.valid(sub.toString(), "reader." + sub, "reader@example.com");
  }

  private static void awaitQuietly(CountDownLatch latch) {
    try {
      latch.await();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /** Records, for each call of the endpoint, whether its request thread is a virtual thread. */
  @TestConfiguration
  static class ThreadRecorder {

    @Bean
    OncePerRequestFilter threadRecordingFilter() {
      return new OncePerRequestFilter() {
        @Override
        protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
          if (request.getRequestURI().equals("/v1/users/me")) {
            REQUEST_THREAD_IS_VIRTUAL.add(Thread.currentThread().isVirtual());
          }
          chain.doFilter(request, response);
        }
      };
    }
  }
}
