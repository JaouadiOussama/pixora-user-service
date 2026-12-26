package io.github.jaouadioussama.pixora.user.profile;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.config.WebSliceTestConfig;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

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
  void shouldSendTheIdAndVersionAsAStrongETag() throws Exception {
    when(service.getOrCreate(any())).thenReturn(me(3, null, null));

    mockMvc
        .perform(get("/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token()))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.ETAG, "\"" + ID + "-3\""));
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
  void shouldReturnTheSetFieldsOfAnotherUsersProfileAndNeverTheEmail() throws Exception {
    when(service.getByUsername(any(), eq("Sara.K")))
        .thenReturn(
            new UserProfileResponse(ID, "sara.k", "Sara K.", "At dusk.", null, true, 12, 3));

    mockMvc
        .perform(get("/v1/users/Sara.K").header(HttpHeaders.AUTHORIZATION, "Bearer " + token()))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.id").value(ID.toString()))
        .andExpect(jsonPath("$.username").value("sara.k"))
        .andExpect(jsonPath("$.displayName").value("Sara K."))
        .andExpect(jsonPath("$.bio").value("At dusk."))
        .andExpect(jsonPath("$.followedByMe").value(true))
        .andExpect(jsonPath("$.followerCount").value(12))
        .andExpect(jsonPath("$.followingCount").value(3))
        .andExpect(jsonPath("$.length()").value(7));
  }

  @Test
  void shouldOmitUnsetFieldsInsteadOfWritingNullOrEmptyStrings() throws Exception {
    when(service.getByUsername(any(), eq("tom_87")))
        .thenReturn(new UserProfileResponse(ID, "tom_87", null, null, null, false, 0, 0));

    mockMvc
        .perform(get("/v1/users/tom_87").header(HttpHeaders.AUTHORIZATION, "Bearer " + token()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(5))
        .andExpect(jsonPath("$.followedByMe").value(false))
        .andExpect(jsonPath("$.followerCount").value(0))
        .andExpect(jsonPath("$.followingCount").value(0))
        .andExpect(jsonPath("$.displayName").doesNotExist())
        .andExpect(jsonPath("$.bio").doesNotExist());
  }

  @Test
  void shouldReturn404ProblemWithTheCodeWhenTheProfileDoesNotExist() throws Exception {
    when(service.getByUsername(any(), eq("nobody")))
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

  @Test
  void shouldReturnTheNewETagAfterAPatch() throws Exception {
    when(service.update(any(), eq("\"3\""), any())).thenReturn(me(4, "Sara K.", null));

    mockMvc
        .perform(patchMe("{\"displayName\":\"Sara K.\"}").header(HttpHeaders.IF_MATCH, "\"3\""))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.ETAG, "\"" + ID + "-4\""))
        .andExpect(jsonPath("$.displayName").value("Sara K."));
  }

  @ParameterizedTest
  @ValueSource(strings = {"application/json", "garbage"})
  void shouldReturn415WithAcceptPatchForAnotherContentType(String type) throws Exception {
    mockMvc
        .perform(patchMe("{}", type))
        .andExpect(status().isUnsupportedMediaType())
        .andExpect(header().string("Accept-Patch", "application/merge-patch+json"))
        .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
  }

  // No If-Match on purpose: a body that can't be read is reported before the precondition.
  @ParameterizedTest
  @ValueSource(strings = {"", "{", "{} x", "[]", "\"x\"", "null"})
  void shouldReturn400WhenTheBodyIsNotAJsonObject(String body) throws Exception {
    mockMvc
        .perform(patchMe(body))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
        .andExpect(jsonPath("$.errors").doesNotExist());
  }

  @Test
  void shouldReturn400WhenTheBodyIsOverTheLimit() throws Exception {
    mockMvc
        .perform(patchMe("{\"bio\":\"" + "x".repeat(40_000) + "\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    verifyNoInteractions(service);
  }

  // The invalid member shows that the precondition is reported before the fields.
  @ParameterizedTest
  @NullSource
  @ValueSource(strings = "*")
  void shouldReturn428WhenIfMatchIsMissingOrAStar(@Nullable String ifMatch) throws Exception {
    MockHttpServletRequestBuilder request = patchMe("{\"email\":\"x@example.com\"}");
    if (ifMatch != null) {
      request.header(HttpHeaders.IF_MATCH, ifMatch);
    }

    mockMvc
        .perform(request)
        .andExpect(status().isPreconditionRequired())
        .andExpect(jsonPath("$.code").value("PRECONDITION_REQUIRED"));
    verifyNoInteractions(service);
  }

  @Test
  void shouldReturn401WhenPatchingWithoutAToken() throws Exception {
    mockMvc
        .perform(patch("/v1/users/me").contentType(MediaType.TEXT_PLAIN).content("{"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
  }

  private static MockHttpServletRequestBuilder patchMe(String body) {
    return patchMe(body, "application/merge-patch+json");
  }

  private static MockHttpServletRequestBuilder patchMe(String body, String contentType) {
    return patch("/v1/users/me")
        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token())
        .header(HttpHeaders.CONTENT_TYPE, contentType)
        .content(body);
  }

  private static VersionedProfile me(
      long version, @Nullable String displayName, @Nullable String bio) {
    return new VersionedProfile(
        new ProfileResponse(ID, "sara.k", "sara.k@example.com", displayName, bio, null), version);
  }

  private static String token() {
    return TOKENS.valid(ID.toString(), "reader", "reader@example.com");
  }
}
