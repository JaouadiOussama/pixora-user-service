package io.github.jaouadioussama.pixora.user.config;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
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
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(SecurityConfigTest.PingController.class)
@Import({
  SecurityConfig.class,
  ProblemExceptionHandler.class,
  TestJwtDecoderConfig.class,
  SecurityConfigTest.PingController.class
})
class SecurityConfigTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private AccessDeniedHandler accessDeniedHandler;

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

  @ParameterizedTest(name = "{0}")
  @MethodSource("invalidTokens")
  void shouldReturn401ProblemWhenTheTokenIsInvalid(String reason, String token) throws Exception {
    mockMvc
        .perform(get("/v1/ping").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
        .andExpect(
            jsonPath("$.detail").value("Authentication is required to access this resource."));
  }

  static Stream<Arguments> invalidTokens() {
    Instant inFiveMinutes = Instant.now().plus(Duration.ofMinutes(5));
    return Stream.of(
        Arguments.of("wrong audience", TOKENS.token(ISSUER, "another-api", inFiveMinutes)),
        Arguments.of(
            "wrong issuer", TOKENS.token("http://evil.test/realms/x", AUDIENCE, inFiveMinutes)),
        Arguments.of(
            "expired", TOKENS.token(ISSUER, AUDIENCE, Instant.now().minus(Duration.ofMinutes(5)))),
        Arguments.of("signed by another key", new TestTokens().valid()));
  }

  @Test
  void shouldReturn200AndCreateNoSessionWhenTheTokenIsValid() throws Exception {
    MvcResult result =
        mockMvc
            .perform(get("/v1/ping").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKENS.valid()))
            .andExpect(status().isOk())
            .andReturn();

    assertThat(result.getRequest().getSession(false)).isNull();
  }

  @Test
  void shouldAnswerADeniedAccessOfTheFilterChainAsAForbiddenProblem() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/ping");
    MockHttpServletResponse response = new MockHttpServletResponse();

    accessDeniedHandler.handle(request, response, new AccessDeniedException("not yours"));

    assertThat(response.getStatus()).isEqualTo(403);
    assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    assertThat(response.getContentAsString()).contains("\"code\":\"FORBIDDEN\"");
    assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer");
  }

  @Test
  void shouldRequireATokenOnAnyOtherPath() throws Exception {
    mockMvc.perform(get("/anything")).andExpect(status().isUnauthorized());
  }

  @RestController
  static class PingController {

    @GetMapping("/v1/ping")
    String ping() {
      return "pong";
    }
  }
}
