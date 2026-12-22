package io.github.jaouadioussama.pixora.user.contract;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

class ContractValidatorTest {

  private static final String GET_ME = "/api/v1/me";
  private static final String ID = "0192f5e4-7c3a-7d2e-9b1a-3f4c5d6e7f80";

  private final ContractValidator contract = ContractValidator.forUserService();

  @Test
  void shouldAcceptAValidGetMeResponse() {
    MockHttpServletResponse response =
        json(
            200,
            "{\"id\":\"" + ID + "\",\"username\":\"sara.k\",\"email\":\"sara.k@example.com\"}");
    response.addHeader(HttpHeaders.ETAG, "\"0\"");

    assertThatCode(() -> contract.assertConforms("GET", GET_ME, response))
        .doesNotThrowAnyException();
  }

  @Test
  void shouldRejectAResponseMissingARequiredField() {
    MockHttpServletResponse response = json(200, "{\"id\":\"" + ID + "\",\"username\":\"sara.k\"}");

    assertThatThrownBy(() -> contract.assertConforms("GET", GET_ME, response))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("email");
  }

  @Test
  void shouldRejectAnIdThatIsNotAUuid() {
    MockHttpServletResponse response =
        json(200, "{\"id\":\"42\",\"username\":\"sara.k\",\"email\":\"sara.k@example.com\"}");

    assertThatThrownBy(() -> contract.assertConforms("GET", GET_ME, response))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("uuid");
  }

  @Test
  void shouldRejectAnEmailThatIsNotAnEmail() {
    MockHttpServletResponse response =
        json(200, "{\"id\":\"" + ID + "\",\"username\":\"sara.k\",\"email\":\"not-an-email\"}");

    assertThatThrownBy(() -> contract.assertConforms("GET", GET_ME, response))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("email");
  }

  @Test
  void shouldRejectAStatusTheOperationDoesNotDocument() {
    MockHttpServletResponse response = json(418, "{}");

    assertThatThrownBy(() -> contract.assertConforms("GET", GET_ME, response))
        .isInstanceOf(AssertionError.class)
        .hasMessageContaining("418");
  }

  private static MockHttpServletResponse json(int status, String body) {
    MockHttpServletResponse response = new MockHttpServletResponse();
    response.setStatus(status);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    try {
      response.getWriter().write(body);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return response;
  }
}
