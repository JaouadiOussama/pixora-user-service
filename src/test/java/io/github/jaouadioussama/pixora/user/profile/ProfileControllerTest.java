package io.github.jaouadioussama.pixora.user.profile;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.jaouadioussama.pixora.user.config.WebSliceTestConfig;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ProfileController.class)
@Import(WebSliceTestConfig.class)
class ProfileControllerTest {

  private static final UUID ID = UUID.fromString("0192f5e4-7c3a-4d2e-9b1a-3f4c5d6e7f80");

  @Autowired private MockMvc mockMvc;
  @MockitoBean private ProfileService service;

  @Test
  void shouldReturnIdUsernameAndEmailForAValidToken() throws Exception {
    when(service.getOrCreate(any()))
        .thenReturn(new ProfileResponse(ID, "sara.k", "sara.k@example.com"));
    String token = TOKENS.valid(ID.toString(), "sara.k", "sara.k@example.com");

    mockMvc
        .perform(get("/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.id").value(ID.toString()))
        .andExpect(jsonPath("$.username").value("sara.k"))
        .andExpect(jsonPath("$.email").value("sara.k@example.com"))
        .andExpect(jsonPath("$.length()").value(3));
  }

  @Test
  void shouldReturn401ProblemWhenThereIsNoToken() throws Exception {
    mockMvc
        .perform(get("/v1/users/me"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
        .andExpect(jsonPath("$.instance").value("/v1/users/me"));
  }
}
