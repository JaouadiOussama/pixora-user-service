package io.github.jaouadioussama.pixora.user;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base class of the integration tests: the application against a real PostgreSQL and a real S3
 * storage. The containers are started once per test JVM and shared by every subclass.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ImportTestcontainers
public abstract class AbstractIntegrationTest {

  @ServiceConnection
  static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18.7-alpine");

  static final SeaweedFsContainer SEAWEEDFS = new SeaweedFsContainer();

  @DynamicPropertySource
  static void storageProperties(DynamicPropertyRegistry registry) {
    registry.add("S3_ENDPOINT", SEAWEEDFS::endpoint);
    registry.add("S3_SECRET_KEY", () -> SeaweedFsContainer.SECRET_KEY);
  }
}
