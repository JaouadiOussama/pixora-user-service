package io.github.jaouadioussama.pixora.user.profile;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig;
import io.github.jaouadioussama.pixora.user.contract.ContractValidator;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

/** The response of {@code GET /v1/users/me}, served as {@code GET /api/v1/me} at the gateway. */
@AutoConfigureMockMvc
@Import(TestJwtDecoderConfig.class)
class ProfileContractIT extends AbstractIntegrationTest {

  private static final String GET_ME = "/api/v1/me";

  private final ContractValidator contract = ContractValidator.forUserService();

  @Autowired private MockMvc mockMvc;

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
  void shouldMatchTheContractWhenTheCallerIsNotAuthenticated() throws Exception {
    MockHttpServletResponse response =
        mockMvc
            .perform(get("/v1/users/me"))
            .andExpect(status().isUnauthorized())
            .andReturn()
            .getResponse();

    contract.assertConforms("GET", GET_ME, response);
  }

  private MockHttpServletResponse me(String token) throws Exception {
    return mockMvc
        .perform(get("/v1/users/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse();
  }
}
