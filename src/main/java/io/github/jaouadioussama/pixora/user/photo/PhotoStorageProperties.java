package io.github.jaouadioussama.pixora.user.photo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Where the photos are, and user-service's own key (ADR-0030, section 9). */
@ConfigurationProperties("pixora.photo.s3")
@Validated
record PhotoStorageProperties(
    @NotNull URI endpoint,
    @NotBlank String region,
    @NotBlank String accessKey,
    @NotBlank String secretKey,
    @NotBlank String uploadsBucket,
    @NotBlank String mediaBucket) {

  /** A record would print the secret key. */
  @Override
  public String toString() {
    return "PhotoStorageProperties[endpoint=%s, region=%s, accessKey=%s, uploadsBucket=%s, mediaBucket=%s]"
        .formatted(endpoint, region, accessKey, uploadsBucket, mediaBucket);
  }
}
