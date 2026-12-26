package io.github.jaouadioussama.pixora.user.photo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;

import com.sun.net.httpserver.HttpServer;
import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.photo.PhotoRenderer.ProfileJpegs;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;
import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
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

  private static final int TEN_MEGABYTES = 10 * 1024 * 1024;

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

  @Test
  void shouldReadNothingWhenTheFileGrewAfterTheHead() {
    EndlessFile file = new EndlessFile();
    S3Client s3 = storageHolding(file, TEN_MEGABYTES + 1);

    assertThatThrownBy(() -> storage(s3).readUpload(PHOTO_ID))
        .isInstanceOfSatisfying(
            ProblemException.class,
            problem -> assertThat(problem.code()).isEqualTo("UPLOAD_FILE_TOO_LARGE"));
    assertThat(file.bytesRead).isZero();
    assertThat(file.aborted).isTrue();
  }

  @Test
  void shouldTimeOutWhenTheStorageStopsSendingHalfwayThroughTheFile() throws IOException {
    HttpServer server = storageStoppingHalfway();
    URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    try (S3Client s3 =
        S3Client.builder()
            .endpointOverride(endpoint)
            .region(Region.of(PROPERTIES.region()))
            .credentialsProvider(AnonymousCredentialsProvider.create())
            .forcePathStyle(true)
            .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofMillis(500)))
            .build()) {

      assertThatThrownBy(() -> storage(s3).readUpload(PHOTO_ID))
          .isInstanceOf(ApiCallTimeoutException.class);
    } finally {
      server.stop(0);
    }
  }

  @Test
  void shouldReadNoMoreThanTenMegabytesWhenTheStreamIsLongerThanAnnounced() {
    EndlessFile file = new EndlessFile();
    S3Client s3 = storageHolding(file, 5);

    byte[] read = storage(s3).readUpload(PHOTO_ID);

    assertThat(read).hasSize(TEN_MEGABYTES);
    assertThat(file.bytesRead).isEqualTo(TEN_MEGABYTES);
  }

  @Test
  void shouldLetTheStorageErrorThroughWhenTheReadFails() {
    S3Client s3 = mock(S3Client.class);
    var failure = S3Exception.builder().statusCode(500).build();
    given(s3.headObject(ArgumentMatchers.<Consumer<HeadObjectRequest.Builder>>any()))
        .willThrow(failure);

    assertThatThrownBy(() -> storage(s3).readUpload(PHOTO_ID)).isSameAs(failure);
  }

  @Test
  void shouldSendBothSizesAsJpegWhenStoringTheMedia() {
    S3Client s3 = mock(S3Client.class);
    ArgumentCaptor<Consumer<PutObjectRequest.Builder>> requests = ArgumentCaptor.captor();

    storage(s3).storeMedia(PHOTO_ID, new ProfileJpegs(new byte[1], new byte[1]));

    // The integration test can't tell: the storage guesses a type from the .jpg name.
    then(s3).should(times(2)).putObject(requests.capture(), any(RequestBody.class));
    assertThat(requests.getAllValues())
        .map(request -> PutObjectRequest.builder().applyMutation(request).build().contentType())
        .containsExactly("image/jpeg", "image/jpeg");
  }

  /** A storage whose HEAD says 5 bytes, and whose GET then announces another length. */
  private static S3Client storageHolding(EndlessFile file, long announcedByGet) {
    S3Client s3 = mock(S3Client.class);
    given(s3.headObject(ArgumentMatchers.<Consumer<HeadObjectRequest.Builder>>any()))
        .willReturn(HeadObjectResponse.builder().contentLength(5L).build());
    given(
            s3.getObject(
                ArgumentMatchers.<Consumer<GetObjectRequest.Builder>>any(),
                ArgumentMatchers.<ResponseTransformer<GetObjectResponse, byte[]>>any()))
        .willAnswer(
            call ->
                call.<ResponseTransformer<GetObjectResponse, byte[]>>getArgument(1)
                    .transform(
                        GetObjectResponse.builder().contentLength(announcedByGet).build(),
                        AbortableInputStream.create(file, () -> file.aborted = true)));
    return s3;
  }

  /** A storage that announces 100 bytes, sends half of them and then goes silent. */
  private static HttpServer storageStoppingHalfway() throws IOException {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          if (exchange.getRequestMethod().equals("HEAD")) {
            exchange.getResponseHeaders().set("Content-Length", "100");
            exchange.sendResponseHeaders(200, -1);
          } else {
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().write(new byte[50]);
            exchange.getResponseBody().flush(); // Left open: the other half never comes.
          }
        });
    server.start();
    return server;
  }

  private static PhotoStorage storage(S3Client s3) {
    return new PhotoStorage(s3, mock(S3Presigner.class), PROPERTIES);
  }

  /** Zeros without end, counted. */
  private static final class EndlessFile extends InputStream {

    private long bytesRead;
    private boolean aborted;

    @Override
    public int read() {
      bytesRead++;
      return 0;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) {
      Arrays.fill(buffer, offset, offset + length, (byte) 0);
      bytesRead += length;
      return length;
    }
  }

  private static URI presign() {
    PhotoStorageConfig config = new PhotoStorageConfig();
    try (S3Client s3 = config.s3Client(PROPERTIES);
        S3Presigner presigner = config.s3Presigner(PROPERTIES)) {
      return new PhotoStorage(s3, presigner, PROPERTIES).presignUpload(PHOTO_ID, "image/png", 1234);
    }
  }
}
