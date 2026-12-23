package io.github.jaouadioussama.pixora.user.photo;

import java.time.Duration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Endpoint, region and key are all given, so the SDK never looks for another identity in the
 * environment, a profile file or the cloud's metadata service. Addresses are path-style: with the
 * bucket in the host name, the browser's CORS preflight gets {@code 403} on the dev stack.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PhotoStorageProperties.class)
class PhotoStorageConfig {

  @Bean
  S3Client s3Client(PhotoStorageProperties storage) {
    return S3Client.builder()
        .endpointOverride(storage.endpoint())
        .region(Region.of(storage.region()))
        .credentialsProvider(credentials(storage))
        .forcePathStyle(true)
        // A storage that hangs must not hold a request; a photo is at most 10 MB.
        .overrideConfiguration(
            config ->
                config
                    .apiCallAttemptTimeout(Duration.ofSeconds(10))
                    .apiCallTimeout(Duration.ofSeconds(20)))
        .build();
  }

  @Bean
  S3Presigner s3Presigner(PhotoStorageProperties storage) {
    return S3Presigner.builder()
        .endpointOverride(storage.endpoint())
        .region(Region.of(storage.region()))
        .credentialsProvider(credentials(storage))
        .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
        .build();
  }

  private static AwsCredentialsProvider credentials(PhotoStorageProperties storage) {
    return StaticCredentialsProvider.create(
        AwsBasicCredentials.create(storage.accessKey(), storage.secretKey()));
  }
}
