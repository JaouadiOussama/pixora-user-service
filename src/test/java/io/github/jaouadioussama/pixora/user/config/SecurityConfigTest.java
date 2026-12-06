package io.github.jaouadioussama.pixora.user.config;

import static io.github.jaouadioussama.pixora.user.config.TestTokens.AUDIENCE;
import static io.github.jaouadioussama.pixora.user.config.TestTokens.ISSUER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(SecurityConfigTest.PingController.class)
@Import({
  SecurityConfig.class,
  ProblemExceptionHandler.class,
  SecurityConfigTest.TestDecoder.class,
  SecurityConfigTest.PingController.class
})
class SecurityConfigTest {

  private static final TestTokens TOKENS = new TestTokens();

  @Autowired private MockMvc mockMvc;

  @Test
  void shouldReturn401ProblemWhenThereIsNoToken() throws Exception {
    mockMvc
        .perform(get("/v1/ping"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(401))
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
        .andExpect(jsonPath("$.instance").value("/v1/ping"))
        .andExpect(jsonPath("$.traceId").doesNotExist())
        .andExpect(header().exists(HttpHeaders.WWW_AUTHENTICATE));
  }

  @Test
  void shouldReturn401ProblemWhenTheAudienceIsWrong() throws Exception {
    expectUnauthenticated(
        bearer(TOKENS.token(ISSUER, "another-api", Instant.now().plus(Duration.ofMinutes(5)))));
  }

  @Test
  void shouldReturn401ProblemWhenTheIssuerIsWrong() throws Exception {
    expectUnauthenticated(
        bearer(
            TOKENS.token(
                "http://evil.test/realms/pixora",
                AUDIENCE,
                Instant.now().plus(Duration.ofMinutes(5)))));
  }

  @Test
  void shouldReturn401ProblemWhenTheTokenIsExpired() throws Exception {
    expectUnauthenticated(
        bearer(TOKENS.token(ISSUER, AUDIENCE, Instant.now().minus(Duration.ofMinutes(5)))));
  }

  @Test
  void shouldReturn401ProblemWhenTheTokenIsSignedByAnotherKey() throws Exception {
    expectUnauthenticated(bearer(new TestTokens().valid()));
  }

  @Test
  void shouldReturn200WhenTheTokenIsValid() throws Exception {
    mockMvc
        .perform(get("/v1/ping").header(HttpHeaders.AUTHORIZATION, bearer(TOKENS.valid())))
        .andExpect(status().isOk());
  }

  @Test
  void shouldCreateNoSession() throws Exception {
    MvcResult result =
        mockMvc
            .perform(get("/v1/ping").header(HttpHeaders.AUTHORIZATION, bearer(TOKENS.valid())))
            .andReturn();

    assertThat(result.getRequest().getSession(false)).isNull();
  }

  @Test
  void shouldRequireATokenOnAnyOtherPath() throws Exception {
    mockMvc.perform(get("/anything")).andExpect(status().isUnauthorized());
  }

  private void expectUnauthenticated(String authorization) throws Exception {
    ResultActions result =
        mockMvc.perform(get("/v1/ping").header(HttpHeaders.AUTHORIZATION, authorization));

    result
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
        .andExpect(
            jsonPath("$.detail").value("Authentication is required to access this resource."));
  }

  private static String bearer(String token) {
    return "Bearer " + token;
  }

  @RestController
  static class PingController {

    @GetMapping("/v1/ping")
    String ping() {
      return "pong";
    }
  }

  @TestConfiguration
  static class TestDecoder {

    @Bean
    JwtDecoder jwtDecoder() {
      return TOKENS.decoder();
    }
  }
}
