package io.github.jaouadioussama.pixora.user.profile;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.config.WebSliceTestConfig;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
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
  void shouldReturnTheWholeProfileOfTheSignedInUser() throws Exception {
    when(service.getOrCreate(any())).thenReturn(me(0, "Sara K.", "At dusk."));
    String token = TOKENS.valid(ID.toString(), "sara.k", "sara.k@example.com");

    mockMvc
        .perform(get("/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.id").value(ID.toString()))
        .andExpect(jsonPath("$.username").value("sara.k"))
        .andExpect(jsonPath("$.email").value("sara.k@example.com"))
        .andExpect(jsonPath("$.displayName").value("Sara K."))
        .andExpect(jsonPath("$.bio").value("At dusk."))
        .andExpect(jsonPath("$.length()").value(5));
  }

  @Test
  void shouldSendTheVersionAsAStrongETag() throws Exception {
    when(service.getOrCreate(any())).thenReturn(me(3, null, null));

    mockMvc
        .perform(get("/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token()))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.ETAG, "\"3\""));
  }

  @Test
  void shouldOmitUnsetFieldsOfTheSignedInUser() throws Exception {
    when(service.getOrCreate(any())).thenReturn(me(0, null, null));

    mockMvc
        .perform(get("/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(3))
        .andExpect(jsonPath("$.displayName").doesNotExist())
        .andExpect(jsonPath("$.bio").doesNotExist());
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

  @Test
  void shouldReturnTheFourFieldsOfAnotherUsersProfileAndNeverTheEmail() throws Exception {
    when(service.getByUsername("Sara.K"))
        .thenReturn(new UserProfileResponse(ID, "sara.k", "Sara K.", "At dusk."));

    mockMvc
        .perform(get("/v1/users/Sara.K").header(HttpHeaders.AUTHORIZATION, "Bearer " + token()))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.id").value(ID.toString()))
        .andExpect(jsonPath("$.username").value("sara.k"))
        .andExpect(jsonPath("$.displayName").value("Sara K."))
        .andExpect(jsonPath("$.bio").value("At dusk."))
        .andExpect(jsonPath("$.length()").value(4));
  }

  @Test
  void shouldOmitUnsetFieldsInsteadOfWritingNullOrEmptyStrings() throws Exception {
    when(service.getByUsername("tom_87"))
        .thenReturn(new UserProfileResponse(ID, "tom_87", null, null));

    mockMvc
        .perform(get("/v1/users/tom_87").header(HttpHeaders.AUTHORIZATION, "Bearer " + token()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$.displayName").doesNotExist())
        .andExpect(jsonPath("$.bio").doesNotExist());
  }

  @Test
  void shouldReturn404ProblemWithTheCodeWhenTheProfileDoesNotExist() throws Exception {
    when(service.getByUsername("nobody"))
        .thenThrow(
            new ProblemException(
                HttpStatus.NOT_FOUND, "PROFILE_NOT_FOUND", "No profile has this username."));

    mockMvc
        .perform(get("/v1/users/nobody").header(HttpHeaders.AUTHORIZATION, "Bearer " + token()))
        .andExpect(status().isNotFound())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("PROFILE_NOT_FOUND"))
        .andExpect(jsonPath("$.instance").value("/v1/users/nobody"));
  }

  @Test
  void shouldReturn401ProblemWhenAnotherProfileIsReadWithoutAToken() throws Exception {
    mockMvc
        .perform(get("/v1/users/sara.k"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
  }

  private static VersionedProfile me(
      long version, @Nullable String displayName, @Nullable String bio) {
    return new VersionedProfile(
        new ProfileResponse(ID, "sara.k", "sara.k@example.com", displayName, bio), version);
  }

  private static String token() {
    return TOKENS.valid(ID.toString(), "reader", "reader@example.com");
  }
}
