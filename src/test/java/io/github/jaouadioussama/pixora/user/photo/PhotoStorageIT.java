package io.github.jaouadioussama.pixora.user.photo;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

class PhotoStorageIT extends AbstractIntegrationTest {

  private static final byte[] PHOTO = "the bytes of a photo".getBytes(UTF_8);

  @Autowired private PhotoStorage storage;

  @Autowired private S3Client s3;

  private final UUID photoId = UUID.randomUUID();

  @Test
  void shouldStoreTheFileUnderProfilesWhenTypeAndLengthAreAsSigned() throws Exception {
    URI url = storage.presignUpload(photoId, "image/jpeg", PHOTO.length);

    int status = put(url, "image/jpeg", PHOTO);

    assertThat(status).isEqualTo(200);
    ResponseBytes<GetObjectResponse> stored =
        s3.getObjectAsBytes(b -> b.bucket("uploads").key("profiles/" + photoId));
    assertThat(stored.asByteArray()).isEqualTo(PHOTO);
    assertThat(stored.response().contentType()).isEqualTo("image/jpeg");
  }

  @Test
  void shouldRefuseTheUploadWhenTheFileIsBiggerThanSigned() throws Exception {
    URI url = storage.presignUpload(photoId, "image/jpeg", PHOTO.length - 1);

    int status = put(url, "image/jpeg", PHOTO);

    assertThat(status).isEqualTo(403);
    assertNothingStored();
  }

  @Test
  void shouldRefuseTheUploadWhenTheContentTypeIsNotTheSignedOne() throws Exception {
    URI url = storage.presignUpload(photoId, "image/jpeg", PHOTO.length);

    int status = put(url, "image/png", PHOTO);

    assertThat(status).isEqualTo(403);
    assertNothingStored();
  }

  private void assertNothingStored() {
    assertThatThrownBy(() -> s3.headObject(b -> b.bucket("uploads").key("profiles/" + photoId)))
        .isInstanceOf(NoSuchKeyException.class);
  }

  /** What the browser does with the URL: it sets the type, and the length follows the file. */
  private static int put(URI url, String contentType, byte[] file)
      throws IOException, InterruptedException {
    try (HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
      HttpRequest request =
          HttpRequest.newBuilder(url)
              .header("Content-Type", contentType)
              .PUT(BodyPublishers.ofByteArray(file))
              .build();
      return http.send(request, BodyHandlers.discarding()).statusCode();
    }
  }
}
