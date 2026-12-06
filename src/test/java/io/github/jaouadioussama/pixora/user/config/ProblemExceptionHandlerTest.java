package io.github.jaouadioussama.pixora.user.config;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(ProblemExceptionHandlerTest.FailingController.class)
@Import({
  SecurityConfig.class,
  ProblemExceptionHandler.class,
  ProblemExceptionHandlerTest.TestDecoder.class,
  ProblemExceptionHandlerTest.FailingController.class
})
class ProblemExceptionHandlerTest {

  @Autowired private MockMvc mockMvc;

  @Test
  void shouldReturn500ProblemWithoutLeakingDetailsOnUnexpectedException() throws Exception {
    mockMvc
        .perform(get("/v1/boom").with(jwt()))
        .andExpect(status().isInternalServerError())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.status").value(500))
        .andExpect(jsonPath("$.instance").value("/v1/boom"))
        .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
        .andExpect(content().string(not(containsString("SELECT"))))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("FailingController"))))
        .andExpect(jsonPath("$.traceId").doesNotExist());
  }

  @Test
  void shouldReturn403Problem() throws Exception {
    mockMvc
        .perform(get("/v1/forbidden").with(jwt()))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("FORBIDDEN"))
        .andExpect(jsonPath("$.status").value(403));
  }

  @Test
  void shouldReturn404Problem() throws Exception {
    mockMvc
        .perform(get("/v1/missing").with(jwt()))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("NOT_FOUND"))
        .andExpect(jsonPath("$.status").value(404));
  }

  @Test
  void shouldReturn405ProblemWithCode() throws Exception {
    mockMvc
        .perform(
            post("/v1/boom")
                .with(jwt())
                .with(
                    org.springframework.security.test.web.servlet.request
                        .SecurityMockMvcRequestPostProcessors.csrf()))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
  }

  @RestController
  static class FailingController {

    @GetMapping("/v1/boom")
    String boom() {
      throw new IllegalStateException("SELECT * FROM profile failed in FailingController");
    }

    @GetMapping("/v1/forbidden")
    String forbidden() {
      throw new AccessDeniedException("not yours");
    }
  }

  @TestConfiguration
  static class TestDecoder {

    @Bean
    JwtDecoder jwtDecoder() {
      return new TestTokens().decoder();
    }
  }
}
