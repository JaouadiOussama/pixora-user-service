package io.github.jaouadioussama.pixora.user.profile;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig;
import io.github.jaouadioussama.pixora.user.contract.ContractValidator;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The responses of {@code GET} and {@code PATCH /v1/users/me} and {@code GET /v1/users/{username}},
 * served under {@code /api/v1/me} and {@code /api/v1/users} at the gateway.
 */
@AutoConfigureMockMvc
@Import(TestJwtDecoderConfig.class)
class ProfileContractIT extends AbstractIntegrationTest {

  private static final String GET_ME = "/api/v1/me";
  private static final String PATCH_ME = GET_ME;
  private static final String GET_PROFILE = "/api/v1/users/{username}";

  private final ContractValidator contract = ContractValidator.forUserService();

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void shouldMatchTheContractWhenTheProfileIsCreatedOnTheFirstCall() throws Exception {
    UUID sub = UUID.randomUUID();
    String username = "sara." + sub;

    MockHttpServletResponse response =
        me(TOKENS.valid(sub.toString(), username, "sara@example.com"));

    contract.assertConforms("GET", GET_ME, response);
    assertThat(response.getContentAsString())
        .contains("\"id\":\"" + sub + "\"")
        .contains("\"username\":\"" + username + "\"")
        .contains("\"email\":\"sara@example.com\"");
  }

  @Test
  void shouldMatchTheContractWhenTheProfileAlreadyExists() throws Exception {
    UUID sub = UUID.randomUUID();
    me(TOKENS.valid(sub.toString(), "lena." + sub, "lena@example.com"));

    MockHttpServletResponse response =
        me(TOKENS.valid(sub.toString(), "lena." + sub, "lena@example.com"));

    contract.assertConforms("GET", GET_ME, response);
  }

  @Test
  void shouldMatchTheContractWhenTheSignedInUserNeverEditedTheProfile() throws Exception {
    UUID sub = UUID.randomUUID();
    String token = TOKENS.valid(sub.toString(), "tom." + sub, "tom@example.com");

    MockHttpServletResponse response = me(token);

    contract.assertConforms("GET", GET_ME, response);
    assertThat(response.getHeader(HttpHeaders.ETAG)).isEqualTo("\"" + sub + "-0\"");
    assertThat(response.getContentAsString())
        .doesNotContain("displayName")
        .doesNotContain("bio")
        .doesNotContain("photo")
        .doesNotContain("null");
  }

  @Test
  void shouldMatchTheContractWhenTheSignedInUserHasADisplayNameAndABio() throws Exception {
    UUID sub = UUID.randomUUID();
    String token = TOKENS.valid(sub.toString(), "sara." + sub, "sara@example.com");
    me(token);
    jdbc.update(
        "UPDATE profile SET display_name = ?, bio = ?, version = 1 WHERE id = ?",
        "Sara K.",
        "At dusk.",
        sub);

    MockHttpServletResponse response = me(token);

    contract.assertConforms("GET", GET_ME, response);
    assertThat(response.getHeader(HttpHeaders.ETAG)).isEqualTo("\"" + sub + "-1\"");
    assertThat(response.getContentAsString())
        .contains("\"displayName\":\"Sara K.\"")
        .contains("\"bio\":\"At dusk.\"");
  }

  @Test
  void shouldMatchTheContractWhenTheCallerIsNotAuthenticated() throws Exception {
    MockHttpServletResponse response =
        mockMvc
            .perform(get("/v1/users/me"))
            .andExpect(status().isUnauthorized())
            .andReturn()
            .getResponse();

    contract.assertConforms("GET", GET_ME, response);
  }

  @Test
  void shouldMatchTheContractWhenAProfileHasADisplayNameAndABio() throws Exception {
    UUID sub = UUID.randomUUID();
    String username = "sara." + sub;
    me(TOKENS.valid(sub.toString(), username, "sara@example.com"));
    jdbc.update(
        "UPDATE profile SET display_name = ?, bio = ? WHERE id = ?", "Sara K.", "At dusk.", sub);

    MockHttpServletResponse response = profile(username);

    contract.assertConforms("GET", GET_PROFILE, response);
    assertThat(response.getContentAsString())
        .contains("\"displayName\":\"Sara K.\"")
        .contains("\"bio\":\"At dusk.\"")
        .doesNotContain("email");
  }

  @Test
  void shouldMatchTheContractWhenAProfileWasNeverEdited() throws Exception {
    UUID sub = UUID.randomUUID();
    String username = "tom." + sub;
    me(TOKENS.valid(sub.toString(), username, "tom@example.com"));

    MockHttpServletResponse response = profile(username);

    contract.assertConforms("GET", GET_PROFILE, response);
    assertThat(response.getContentAsString())
        .doesNotContain("displayName")
        .doesNotContain("bio")
        .doesNotContain("photo")
        .doesNotContain("null")
        .contains("\"followerCount\":0")
        .contains("\"followingCount\":0");
  }

  @Test
  void shouldMatchTheContractWhenNoAccountHasTheUsername() throws Exception {
    MockHttpServletResponse response =
        mockMvc
            .perform(
                get("/v1/users/nobody.here")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + reader()))
            .andExpect(status().isNotFound())
            .andReturn()
            .getResponse();

    contract.assertConforms("GET", GET_PROFILE, response);
    assertThat(response.getContentAsString())
        .contains("\"code\":\"PROFILE_NOT_FOUND\"")
        .doesNotContain("followerCount", "followingCount");
  }

  @Test
  void shouldMatchTheContractWhenAProfileIsReadWithoutAToken() throws Exception {
    MockHttpServletResponse response =
        mockMvc
            .perform(get("/v1/users/sara.k"))
            .andExpect(status().isUnauthorized())
            .andReturn()
            .getResponse();

    contract.assertConforms("GET", GET_PROFILE, response);
    assertThat(response.getContentAsString()).doesNotContain("followerCount", "followingCount");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          200 | 0 | application/merge-patch+json | {"displayName":"Sara K."}
          400 | 0 | application/merge-patch+json | {"displayName":1,"email":"x"}
          400 | 0 | application/merge-patch+json | []
          412 | 9 | application/merge-patch+json | {}
          415 | 0 | application/json             | {}
          428 | *   | application/merge-patch+json | {}
          """)
  void shouldMatchTheContractWhenTheProfileIsPatched(
      int expected, String version, String contentType, String body) throws Exception {
    UUID sub = UUID.randomUUID();
    String token = TOKENS.valid(sub.toString(), "sara." + sub, "sara@example.com");
    me(token);
    String ifMatch = version.equals("*") ? version : "\"" + sub + "-" + version + "\"";

    MockHttpServletResponse response =
        mockMvc
            .perform(
                patch("/v1/users/me")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .header(HttpHeaders.IF_MATCH, ifMatch)
                    .contentType(contentType)
                    .content(body))
            .andExpect(status().is(expected))
            .andReturn()
            .getResponse();

    contract.assertConforms("PATCH", PATCH_ME, response);
  }

  private MockHttpServletResponse profile(String username) throws Exception {
    return mockMvc
        .perform(
            get("/v1/users/" + username.toUpperCase(Locale.ROOT))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + reader()))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse();
  }

  private MockHttpServletResponse me(String token) throws Exception {
    return mockMvc
        .perform(get("/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse();
  }

  private static String reader() {
    UUID sub = UUID.randomUUID();
    return TOKENS.valid(sub.toString(), "reader." + sub, "reader@example.com");
  }
}
