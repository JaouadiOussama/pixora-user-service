package io.github.jaouadioussama.pixora.user.photo;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

class PhotoStorageTest {

  private static final PhotoStorageProperties PROPERTIES =
      new PhotoStorageProperties(
          URI.create("http://s3.localhost:8333"),
          "eu-test-1",
          "test-access-key",
          "test-only-secret",
          "uploads",
          "media");

  private static final UUID PHOTO_ID = UUID.fromString("01990000-0000-7000-8000-000000000001");

  @Test
  void shouldSignOnlyTypeAndLengthForFiveMinutesWhenPresigningAnUpload() {
    MultiValueMap<String, String> query =
        UriComponentsBuilder.fromUri(presign()).build().getQueryParams();

    // A browser can send these and nothing else: any other signed header would break its PUT.
    assertThat(query.get("X-Amz-SignedHeaders"))
        .containsExactly("content-length%3Bcontent-type%3Bhost");
    assertThat(query.getFirst("X-Amz-Expires")).isEqualTo("300");
  }

  @Test
  void shouldUseAPathStyleUrlOnTheConfiguredEndpointWhenPresigningAnUpload() {
    URI url = presign();

    assertThat(url.toString())
        .startsWith("http://s3.localhost:8333/uploads/profiles/" + PHOTO_ID + "?");
    assertThat(url.getQuery()).contains("X-Amz-Credential=test-access-key/", "/eu-test-1/s3/");
  }

  private static URI presign() {
    PhotoStorageConfig config = new PhotoStorageConfig();
    try (S3Client s3 = config.s3Client(PROPERTIES);
        S3Presigner presigner = config.s3Presigner(PROPERTIES)) {
      return new PhotoStorage(s3, presigner, PROPERTIES).presignUpload(PHOTO_ID, "image/png", 1234);
    }
  }
}
