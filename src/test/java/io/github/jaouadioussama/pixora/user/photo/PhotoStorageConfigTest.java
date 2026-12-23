package io.github.jaouadioussama.pixora.user.photo;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ServiceClientConfiguration;

class PhotoStorageConfigTest {

  private static final PhotoStorageProperties PROPERTIES =
      new PhotoStorageProperties(
          URI.create("http://s3.localhost:8333"),
          "eu-test-1",
          "test-access-key",
          "test-only-secret",
          "uploads",
          "media");

  @Test
  void shouldUseOnlyTheConfiguredIdentityRegionAndEndpointWhenBuildingTheClient() {
    try (S3Client client = new PhotoStorageConfig().s3Client(PROPERTIES)) {
      S3ServiceClientConfiguration config = client.serviceClientConfiguration();

      assertThat(config.credentialsProvider().resolveIdentity().join())
          .extracting("accessKeyId", "secretAccessKey")
          .containsExactly("test-access-key", "test-only-secret");
      assertThat(config.region()).isEqualTo(Region.of("eu-test-1"));
      assertThat(config.endpointOverride()).contains(PROPERTIES.endpoint());
      assertThat(client.utilities().getUrl(b -> b.bucket("uploads").key("key")))
          .hasToString("http://s3.localhost:8333/uploads/key");
      assertThat(config.overrideConfiguration().apiCallAttemptTimeout()).isPresent();
      assertThat(config.overrideConfiguration().apiCallTimeout()).isPresent();
    }
  }

  @Test
  void shouldNotStartWhenTheSecretKeyIsMissing() {
    new ApplicationContextRunner()
        // Without the machine's environment, only application.yml can provide the key.
        .withInitializer(
            context ->
                context
                    .getEnvironment()
                    .getPropertySources()
                    .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withUserConfiguration(PhotoStorageConfig.class)
        .run(
            context ->
                assertThat(context)
                    .getFailure()
                    .rootCause()
                    .hasMessageContaining("on field 'secretKey'"));
  }

  @Test
  void shouldLeaveTheSecretKeyOutOfItsText() {
    assertThat(PROPERTIES.toString())
        .contains("test-access-key")
        .doesNotContain("test-only-secret");
  }
}
