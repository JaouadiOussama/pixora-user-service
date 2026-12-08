package io.github.jaouadioussama.pixora.user.contract;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.model.SimpleResponse;
import com.atlassian.oai.validator.report.ValidationReport;
import java.io.UnsupportedEncodingException;
import java.nio.file.Path;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Validates a real response against the hub's OpenAPI contract, downloaded at the commit pinned in
 * {@code pom.xml} (ADR-0027). The caller names the <em>public</em> path and method (for example
 * {@code GET /api/v1/me}), not the path the service served ({@code /v1/users/me}).
 */
public final class ContractValidator {

  private final OpenApiInteractionValidator validator;

  private ContractValidator(OpenApiInteractionValidator validator) {
    this.validator = validator;
  }

  public static ContractValidator forUserService() {
    String file = Path.of("target", "contracts", "user-service.yaml").toAbsolutePath().toString();
    return new ContractValidator(OpenApiInteractionValidator.createFor(file).build());
  }

  /** Fails with every validation message when the response doesn't match the operation. */
  public void assertConforms(String method, String publicPath, MockHttpServletResponse response) {
    try {
      SimpleResponse.Builder expected =
          SimpleResponse.Builder.status(response.getStatus())
              .withBody(response.getContentAsString());
      response
          .getHeaderNames()
          .forEach(name -> expected.withHeader(name, response.getHeaders(name)));
      ValidationReport report =
          validator.validateResponse(publicPath, Request.Method.valueOf(method), expected.build());
      if (report.hasErrors()) {
        throw new AssertionError(
            "Response of " + method + " " + publicPath + " breaks the contract:\n" + report);
      }
    } catch (UnsupportedEncodingException e) {
      throw new IllegalStateException(e);
    }
  }
}
