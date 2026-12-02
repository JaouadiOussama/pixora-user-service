package io.github.jaouadioussama.pixora.user;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.web.client.RestClient;

class UserServiceApplicationIT extends AbstractIntegrationTest {

  @LocalServerPort private int port;

  @Autowired private Environment environment;

  @Test
  void shouldStartAgainstPostgresWhenFlywayHasNoMigrations() {
    RestClient client = RestClient.create("http://localhost:" + port);

    String health = client.get().uri("/actuator/health").retrieve().body(String.class);

    assertThat(health).contains("\"status\":\"UP\"");
    assertThat(environment.getProperty("spring.threads.virtual.enabled", Boolean.class)).isTrue();
  }
}
