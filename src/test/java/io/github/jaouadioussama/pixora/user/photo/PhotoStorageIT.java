package io.github.jaouadioussama.pixora.user.photo;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.photo.PhotoRenderer.ProfileJpegs;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

class PhotoStorageIT extends AbstractIntegrationTest {

  private static final byte[] PHOTO = "the bytes of a photo".getBytes(UTF_8);
  private static final int TEN_MEGABYTES = 10 * 1024 * 1024;

  @Autowired private PhotoStorage storage;

  @MockitoSpyBean private S3Client s3;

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

  @Test
  void shouldRefuseTheReadWithoutReadingWhenNoFileWasUploaded() {
    assertThatThrownBy(() -> storage.readUpload(photoId))
        .isInstanceOfSatisfying(
            ProblemException.class,
            problem -> {
              assertThat(problem.status()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(problem.code()).isEqualTo("UPLOAD_FILE_MISSING");
              assertThat(problem.detail()).isEqualTo("No file was uploaded for this upload.");
            });
    verify(s3, never()).getObject(any(GetObjectRequest.class), any(ResponseTransformer.class));
  }

  @Test
  void shouldRefuseTheReadWithoutReadingWhenTheFileIsOverTenMegabytes() {
    upload(new byte[TEN_MEGABYTES + 1]);

    assertThatThrownBy(() -> storage.readUpload(photoId))
        .isInstanceOfSatisfying(
            ProblemException.class,
            problem -> {
              assertThat(problem.status()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(problem.code()).isEqualTo("UPLOAD_FILE_TOO_LARGE");
              assertThat(problem.detail()).isEqualTo("The file can be at most 10 MB.");
            });
    verify(s3, never()).getObject(any(GetObjectRequest.class), any(ResponseTransformer.class));
  }

  @Test
  void shouldReadTheWholeFileWhenItIsExactlyTenMegabytes() {
    byte[] file = new byte[TEN_MEGABYTES];
    new Random(1).nextBytes(file);
    upload(file);

    byte[] read = storage.readUpload(photoId);

    assertThat(read).isEqualTo(file);
    verify(s3).getObject(any(GetObjectRequest.class), any(ResponseTransformer.class));
  }

  @Test
  void shouldStoreBothSizesAsJpegWhenStoringTheMedia() {
    byte[] large = "the 400 px file".getBytes(UTF_8);
    byte[] small = "the 128 px file".getBytes(UTF_8);

    storage.storeMedia(photoId, new ProfileJpegs(large, small));

    assertStoredAsJpeg("profiles/" + photoId + "/400.jpg", large);
    assertStoredAsJpeg("profiles/" + photoId + "/128.jpg", small);
  }

  @Test
  void shouldDeleteWhatItStoredWhenDeletingTheMedia() {
    storage.storeMedia(photoId, new ProfileJpegs(PHOTO, PHOTO));

    storage.deleteMedia(photoId);

    for (String file : List.of("/400.jpg", "/128.jpg")) {
      assertThatThrownBy(
              () -> s3.headObject(b -> b.bucket("media").key("profiles/" + photoId + file)))
          .isInstanceOf(NoSuchKeyException.class);
    }
  }

  private void upload(byte[] file) {
    s3.putObject(b -> b.bucket("uploads").key("profiles/" + photoId), RequestBody.fromBytes(file));
  }

  private void assertStoredAsJpeg(String key, byte[] file) {
    ResponseBytes<GetObjectResponse> stored = s3.getObjectAsBytes(b -> b.bucket("media").key(key));
    assertThat(stored.asByteArray()).isEqualTo(file);
    assertThat(stored.response().contentType()).isEqualTo("image/jpeg");
  }

  private void assertNothingStored() {
    assertThatThrownBy(() -> s3.headObject(b -> b.bucket("uploads").key("profiles/" + photoId)))
        .isInstanceOf(NoSuchKeyException.class);
  }

  /** What the browser does with the URL: it sets the type, and the length follows the file. */
  static int put(URI url, String contentType, byte[] file)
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
