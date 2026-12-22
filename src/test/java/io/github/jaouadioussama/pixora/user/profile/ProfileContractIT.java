package io.github.jaouadioussama.pixora.user.profile;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig;
import io.github.jaouadioussama.pixora.user.contract.ContractValidator;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The responses of {@code GET /v1/users/me} and {@code GET /v1/users/{username}}, served as {@code
 * GET /api/v1/me} and {@code GET /api/v1/users/{username}} at the gateway.
 */
@AutoConfigureMockMvc
@Import(TestJwtDecoderConfig.class)
class ProfileContractIT extends AbstractIntegrationTest {

  private static final String GET_ME = "/api/v1/me";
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
    assertThat(response.getHeader(HttpHeaders.ETAG)).isEqualTo("\"0\"");
    assertThat(response.getContentAsString())
        .doesNotContain("displayName")
        .doesNotContain("bio")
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
    assertThat(response.getHeader(HttpHeaders.ETAG)).isEqualTo("\"1\"");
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
        .doesNotContain("null");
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
    assertThat(response.getContentAsString()).contains("\"code\":\"PROFILE_NOT_FOUND\"");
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
