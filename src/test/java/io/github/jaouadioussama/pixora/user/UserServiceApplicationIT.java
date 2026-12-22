package io.github.jaouadioussama.pixora.user;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validator;
import jakarta.validation.constraints.NotNull;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

class UserServiceApplicationIT extends AbstractIntegrationTest {

  @LocalServerPort private int port;

  @Autowired private Environment environment;

  @Autowired private Validator validator;

  @Test
  void shouldStartAgainstPostgresWhenFlywayHasNoMigrations() {
    RestClient client = RestClient.create("http://localhost:" + port);

    String health = client.get().uri("/actuator/health").retrieve().body(String.class);

    assertThat(health).contains("\"status\":\"UP\"");
    assertThat(environment.getProperty("spring.threads.virtual.enabled", Boolean.class)).isTrue();
  }

  @Test
  void shouldKeepActuatorHealthOpenAndRequireATokenOnV1() {
    RestClient client =
        RestClient.builder()
            .baseUrl("http://localhost:" + port)
            .defaultStatusHandler(status -> true, (request, response) -> {})
            .build();

    ResponseEntity<String> health =
        client.get().uri("/actuator/health").retrieve().toEntity(String.class);
    ResponseEntity<String> v1 = client.get().uri("/v1/anything").retrieve().toEntity(String.class);

    assertThat(health.getStatusCode().value()).isEqualTo(200);
    assertThat(v1.getStatusCode().value()).isEqualTo(401);
    assertThat(v1.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(v1.getHeaders().containsHeader("Set-Cookie")).isFalse();
    assertThat(v1.getBody()).contains("\"code\":\"UNAUTHENTICATED\"");
  }

  // A Validator bean alone proves nothing: Spring MVC registers one even without a provider.
  @Test
  void shouldReportAViolationWhenAConstraintIsBroken() {
    assertThat(validator.validate(new Constrained(null))).hasSize(1);
  }

  private record Constrained(@NotNull @Nullable String value) {}
}
