package io.github.jaouadioussama.pixora.user.config;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@WebMvcTest(ProblemExceptionHandlerTest.FailingController.class)
// The security filter chain has its own tests (SecurityConfigTest).
@AutoConfigureMockMvc(addFilters = false)
@Import({ProblemExceptionHandler.class, ProblemExceptionHandlerTest.FailingController.class})
class ProblemExceptionHandlerTest {

  @Autowired private MockMvc mockMvc;

  @Test
  void shouldReturn500ProblemWithoutLeakingDetailsOnUnexpectedException() throws Exception {
    mockMvc
        .perform(get("/v1/boom"))
        .andExpect(status().isInternalServerError())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(500))
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.instance").value("/v1/boom"))
        .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
        .andExpect(jsonPath("$.traceId").doesNotExist())
        .andExpect(content().string(not(containsString("SELECT"))))
        .andExpect(content().string(not(containsString("FailingController"))));
  }

  @Test
  void shouldReturn404ProblemWhenTheResourceDoesNotExist() throws Exception {
    mockMvc
        .perform(get("/v1/missing"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.code").value("NOT_FOUND"))
        .andExpect(jsonPath("$.traceId").doesNotExist());
  }

  @Test
  void shouldReturn405ProblemWhenTheMethodIsNotAllowed() throws Exception {
    mockMvc
        .perform(post("/v1/boom"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
  }

  @Test
  void shouldReturnInternalErrorProblemWhenSpringRaisesA500() throws Exception {
    mockMvc
        .perform(get("/v1/unmapped"))
        .andExpect(status().isInternalServerError())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.detail").value("An unexpected error occurred."))
        .andExpect(content().string(not(containsString("path variable"))));
  }

  @Test
  void shouldReturn401ProblemWhenAuthenticationFails() throws Exception {
    mockMvc
        .perform(get("/v1/unauthenticated"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
  }

  @Test
  void shouldReturn403ProblemWhenAccessIsDenied() throws Exception {
    mockMvc
        .perform(get("/v1/forbidden"))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.code").value("FORBIDDEN"))
        .andExpect(jsonPath("$.traceId").doesNotExist());
  }

  @Test
  void shouldReturnTheProblemOfAProblemException() throws Exception {
    mockMvc
        .perform(get("/v1/gone"))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(404))
        .andExpect(jsonPath("$.code").value("THING_NOT_FOUND"))
        .andExpect(jsonPath("$.detail").value("No thing has this name."))
        .andExpect(jsonPath("$.instance").value("/v1/gone"));
  }

  @Test
  void shouldSendTheTypeAndTitleOfAProblemThatHasThem() throws Exception {
    mockMvc
        .perform(get("/v1/clash"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.type").value("https://example.test/problems#clash"))
        .andExpect(jsonPath("$.title").value("Things clash"))
        .andExpect(jsonPath("$.code").value("THING_CLASH"));
  }

  @Test
  void shouldReturnTheBusyProblemWithRetryAfter() throws Exception {
    mockMvc
        .perform(get("/v1/busy"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(header().string(HttpHeaders.RETRY_AFTER, "2"))
        .andExpect(jsonPath("$.status").value(503))
        .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
        .andExpect(jsonPath("$.detail").value("Another photo is being processed, retry shortly."))
        .andExpect(jsonPath("$.instance").value("/v1/busy"));
  }

  @Test
  void shouldReturnValidationFailedWithTheFieldErrors() throws Exception {
    mockMvc
        .perform(get("/v1/invalid"))
        .andExpect(status().isBadRequest())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(
            jsonPath("$.type")
                .value(
                    "https://github.com/JaouadiOussama/pixora/blob/main/contracts/problem-types.md#validation-failed"))
        .andExpect(jsonPath("$.title").value("Validation failed"))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors.length()").value(1))
        .andExpect(jsonPath("$.errors[0].field").value("bio"))
        .andExpect(jsonPath("$.errors[0].code").value("TOO_LONG"))
        .andExpect(jsonPath("$.errors[0].message").value("Too long."));
  }

  @RestController
  static class FailingController {

    @GetMapping("/v1/invalid")
    String invalid() {
      throw new ValidationFailedException(
          List.of(new ValidationFailedException.FieldError("bio", "TOO_LONG", "Too long.")));
    }

    @GetMapping("/v1/clash")
    String clash() {
      throw new ProblemException(
          HttpStatus.CONFLICT,
          "THING_CLASH",
          "These two things clash.",
          URI.create("https://example.test/problems#clash"),
          "Things clash");
    }

    @GetMapping("/v1/gone")
    String gone() {
      throw new ProblemException(
          HttpStatus.NOT_FOUND, "THING_NOT_FOUND", "No thing has this name.");
    }

    @GetMapping("/v1/busy")
    String busy() {
      throw new RetryLaterException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "SERVICE_UNAVAILABLE",
          "Another photo is being processed, retry shortly.",
          Duration.ofMillis(1500));
    }

    @GetMapping("/v1/unauthenticated")
    String unauthenticated() {
      throw new BadCredentialsException("bad");
    }

    @GetMapping("/v1/forbidden")
    String forbidden() {
      throw new AccessDeniedException("no");
    }

    // The mapping has no {id}, so Spring itself fails the request with a 500.
    @GetMapping("/v1/unmapped")
    String unmapped(@PathVariable String id) {
      return id;
    }

    @GetMapping("/v1/boom")
    String boom() {
      throw new IllegalStateException("SELECT * FROM profile failed in FailingController");
    }
  }
}
