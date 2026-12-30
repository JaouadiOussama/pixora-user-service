package io.github.jaouadioussama.pixora.user.photo;

import static io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig.TOKENS;
import static io.github.jaouadioussama.pixora.user.photo.JpegBytes.concat;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import io.github.jaouadioussama.pixora.user.AbstractIntegrationTest;
import io.github.jaouadioussama.pixora.user.config.ProblemException;
import io.github.jaouadioussama.pixora.user.config.RetryLaterException;
import io.github.jaouadioussama.pixora.user.config.TestJwtDecoderConfig;
import io.github.jaouadioussama.pixora.user.contract.ContractValidator;
import io.github.jaouadioussama.pixora.user.profile.VersionedProfile;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** {@link PhotoSaveService} against a real database and object storage. */
@AutoConfigureMockMvc
@Import(TestJwtDecoderConfig.class)
@ExtendWith(OutputCaptureExtension.class)
// On its own thread, so that a test stuck on a lock or in held work still fails.
@Timeout(value = 60, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class PhotoSaveIT extends AbstractIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** Runs once on the work's thread, after the permit is taken and before the work. */
  private static final AtomicReference<Runnable> BEFORE_WORK = new AtomicReference<>(() -> {});

  private final ContractValidator contract = ContractValidator.forUserService();

  @Autowired private MockMvc mockMvc;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private PhotoSaveService service;
  @Autowired private PhotoUploadService uploads;
  @Autowired private S3Client s3;
  @MockitoSpyBean private PhotoStorage storage;
  @MockitoSpyBean private CurrentPhotoService current;

  @SuppressWarnings("NullAway.Init") // set by Spring, from processing() below
  @TestBean
  private PhotoProcessing processing;

  private final UUID sub = UUID.randomUUID();
  private final Jwt jwt = jwt(sub);
  private final String token = tokenOf(sub);

  /** Completing it lets the work that a test holds go on. */
  private final CompletableFuture<String> finish = new CompletableFuture<>();

  /** The real guard with a shorter limit, so that a test can give up. */
  static PhotoProcessing processing() {
    return new PhotoProcessing(
        Duration.ofMillis(500),
        Duration.ofSeconds(5),
        task ->
            Thread.ofPlatform()
                .daemon()
                .start(
                    () -> {
                      BEFORE_WORK.getAndSet(() -> {}).run();
                      task.run();
                    }));
  }

  @BeforeEach
  void createTheProfile() throws Exception {
    send(get("/v1/users/me"), token);
  }

  @AfterEach
  void freeThePermit() {
    finish.complete("finished");
    awaitFreePermit();
  }

  @Test
  void shouldStoreTheFramedSquareAndShowItOnBothReadsWithANewETag() throws Exception {
    String before = eTag(me());
    UUID photo = upload(image("jpeg", Color.RED, Color.BLUE));

    VersionedProfile profile = save(photo, 300, 50, 300);

    assertShows(profile, photo);
    MockHttpServletResponse me = me();
    contract.assertConforms("GET", "/api/v1/me", me);
    assertShows(me, photo);
    assertThat(eTag(me)).isNotEqualTo(before).isEqualTo(profile.eTag());
    var other = send(get("/v1/users/" + username(sub)), tokenOf(UUID.randomUUID()));
    contract.assertConforms("GET", "/api/v1/users/{username}", other);
    assertShows(other, photo);
    BufferedImage large = stored(photo, "400.jpg");
    BufferedImage small = stored(photo, "128.jpg");
    assertThat(large.getWidth()).isEqualTo(400);
    assertThat(small.getWidth()).isEqualTo(128);
    assertColour(large, 20, 200, Color.BLUE);
    assertColour(small, 6, 64, Color.BLUE);
  }

  @Test
  void shouldRetireTheOldRowAndKeepItsFilesWhenASecondPhotoIsSaved() throws Exception {
    UUID first = saved();
    UUID second = upload(image("png", Color.RED, Color.BLUE));

    save(second, 0, 0, 100);

    assertShows(me(), second);
    assertThat(status(first)).isEqualTo("RETIRED");
    assertThat(stored(first, "400.jpg").getWidth()).isEqualTo(400);
    assertThat(stored(first, "128.jpg").getWidth()).isEqualTo(128);
  }

  @Test
  void shouldKeepTheCurrentPhotoWhenATextFileIsDeclaredAsJpeg() throws Exception {
    UUID first = saved();
    UUID text = upload("not a photo at all".getBytes(UTF_8));

    assertRefused(() -> save(text, 0, 0, 1), HttpStatus.BAD_REQUEST, "PHOTO_UNSUPPORTED");
    assertThat(status(text)).isEqualTo("RETIRED");
    assertShows(me(), first);
  }

  @Test
  void shouldKeepTheCurrentPhotoWhenStorageFails(CapturedOutput output) throws Exception {
    UUID first = saved();
    UUID second = upload(image("png", Color.RED, Color.BLUE));
    doThrow(SdkClientException.create("storage is down")).when(storage).storeMedia(any(), any());

    assertNotSaved(() -> save(second, 0, 0, 100));

    assertThat(status(second)).isEqualTo("RETIRED");
    assertShows(me(), first);
    assertThat(output).contains("Storage failed while saving photo " + second);
  }

  @Test
  void shouldStoreAnUprightPhotoWithoutExifOrXmp() throws Exception {
    byte[] exif =
        ExifBytes.tiff(
            ExifBytes.entry(0x010F, 2, 4, 0x43616D00), // Make: "Cam"
            ExifBytes.entry(ExifBytes.ORIENTATION, ExifBytes.SHORT, 1, 6 << 16),
            ExifBytes.entry(0x8825, 4, 1, 0)); // the GPS directory
    byte[] xmp =
        JpegBytes.segment(
            0xE1, "http://ns.adobe.com/xap/1.0/\0<x:xmpmeta>here</x:xmpmeta>".getBytes(UTF_8));
    // As stored: landscape, to be turned a quarter clockwise.
    BufferedImage landscape = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
    fill(landscape, 0, 0, Color.RED);
    fill(landscape, 300, 0, Color.BLUE);
    fill(landscape, 0, 200, Color.GREEN);
    fill(landscape, 300, 200, Color.YELLOW);
    byte[] file =
        JpegBytes.insertAfterStart(write(landscape, "jpeg"), concat(ExifBytes.app1(exif), xmp));
    UUID photo = upload(file);

    // Upright it is 400 by 600: green and red on top, yellow and blue below.
    save(photo, 0, 200, 400);

    BufferedImage large = stored(photo, "400.jpg");
    assertColour(large, 20, 20, Color.GREEN);
    assertColour(large, 380, 20, Color.RED);
    assertColour(large, 20, 380, Color.YELLOW);
    assertColour(large, 380, 380, Color.BLUE);
    for (String name : new String[] {"400.jpg", "128.jpg"}) {
      assertThat(new String(bytes(photo, name), ISO_8859_1))
          .doesNotContain("Exif", "ns.adobe.com", "xmpmeta", "Cam\0");
    }
  }

  @Test
  void shouldAnswerFileMissingAndRetireTheUploadWhenNothingWasUploaded() throws Exception {
    UUID photo = request();

    assertRefused(() -> save(photo, 0, 0, 1), HttpStatus.BAD_REQUEST, "UPLOAD_FILE_MISSING");
    assertThat(status(photo)).isEqualTo("RETIRED");
  }

  @Test
  void shouldAnswerFileTooLargeAndRetireTheUploadWhenTheFileIsOverTenMegabytes() throws Exception {
    UUID photo = upload(new byte[PhotoStorage.MAX_UPLOAD_BYTES + 1]);

    assertRefused(() -> save(photo, 0, 0, 1), HttpStatus.BAD_REQUEST, "UPLOAD_FILE_TOO_LARGE");
    assertThat(status(photo)).isEqualTo("RETIRED");
  }

  @Test
  void shouldSaveAnUploadRequested29MinutesAgo() throws Exception {
    UUID photo = upload(image("png", Color.RED, Color.BLUE));
    age(photo, 29);

    assertShows(save(photo, 0, 0, 100), photo);
  }

  @Test
  void shouldRefuseAnUploadRequested30MinutesAgo() throws Exception {
    UUID photo = upload(image("png", Color.RED, Color.BLUE));
    age(photo, 30);

    assertRefused(() -> save(photo, 0, 0, 100), HttpStatus.CONFLICT, "UPLOAD_EXPIRED");
    verify(storage, never()).readUpload(any());
  }

  @ParameterizedTest
  @CsvSource({"PENDING", "CURRENT", "RETIRED"})
  void shouldRefuseSomeoneElsesUploadLikeAnUnknownOneInAnyStatus(String status) {
    Jwt other = jwt(UUID.randomUUID());
    UUID theirs = uploads.request(other, new PhotoUploadRequest("image/png", 100)).uploadId();
    jdbc.update("UPDATE profile_photo SET status = ? WHERE id = ?", status, theirs);

    for (UUID photo : new UUID[] {theirs, UUID.randomUUID()}) {
      assertRefused(() -> save(photo, 0, 0, 1), HttpStatus.NOT_FOUND, "UPLOAD_NOT_FOUND");
    }
    assertThat(status(theirs)).isEqualTo(status);
  }

  /** 2^32 would be 0 if cut to 32 bits; the largest long would wrap around in a sum. */
  @ParameterizedTest
  @CsvSource({"-1", "4294967296", "9223372036854775807"})
  void shouldRefuseASquareOutsideThePhotoAndRetireTheUpload(long x) throws Exception {
    UUID photo = upload(image("png", Color.RED, Color.BLUE));

    assertRefused(
        () -> service.save(jwt, photo, new Crop(x, 0, 10)),
        HttpStatus.BAD_REQUEST,
        "PHOTO_CROP_INVALID");

    assertThat(status(photo)).isEqualTo("RETIRED");
  }

  @Test
  void shouldAnswerTheCurrentProfileWhenTheSameSaveIsSentTwice() throws Exception {
    UUID photo = upload(image("png", Color.RED, Color.BLUE));
    VersionedProfile first = save(photo, 0, 0, 100);

    VersionedProfile second = save(photo, 300, 0, 100);

    assertThat(second).isEqualTo(first);
    verify(storage, times(1)).storeMedia(any(), any());
  }

  @Test
  void shouldNotReadOrWriteAnyFileWhenTheUploadBecameCurrentWhileWaiting() throws Exception {
    UUID photo = upload(image("png", Color.RED, Color.BLUE));
    BEFORE_WORK.set(() -> current.makeCurrent(jwt, photo));

    assertShows(save(photo, 0, 0, 100), photo);

    verify(storage, never()).readUpload(any());
    verify(storage, never()).storeMedia(any(), any());
  }

  @Test
  void shouldRefuseAnUploadThatWasRetiredWhileWaiting() throws Exception {
    UUID photo = upload(image("png", Color.RED, Color.BLUE));
    BEFORE_WORK.set(() -> current.retireIfPending(photo));

    assertRefused(() -> save(photo, 0, 0, 100), HttpStatus.CONFLICT, "UPLOAD_EXPIRED");
    verify(storage, never()).readUpload(any());
  }

  @Test
  void shouldRetireAnUploadThatTurned30MinutesOldWhileWaiting() throws Exception {
    UUID photo = upload(image("png", Color.RED, Color.BLUE));
    BEFORE_WORK.set(() -> age(photo, 30));

    assertRefused(() -> save(photo, 0, 0, 100), HttpStatus.CONFLICT, "UPLOAD_EXPIRED");

    assertThat(status(photo)).isEqualTo("RETIRED");
    verify(storage, never()).readUpload(any());
  }

  @Test
  void shouldKeepThePhotoCurrentWhenASecondSaveOfItFails() throws Exception {
    UUID photo = upload(image("png", Color.RED, Color.BLUE));
    // Another instance saves the same upload while this one processes it, and then this one fails.
    doAnswer(
            _ -> {
              current.makeCurrent(jwt, photo);
              throw SdkClientException.create("storage is down");
            })
        .when(storage)
        .readUpload(photo);

    assertNotSaved(() -> save(photo, 0, 0, 100));

    assertThat(status(photo)).isEqualTo("CURRENT");
    assertShows(me(), photo);
  }

  @Test
  void shouldAnswer503AndLetTheUploadBeSavedLaterWhenThePermitIsBusy() throws Exception {
    UUID earlier = saved();
    UUID photo = upload(image("png", Color.RED, Color.BLUE));
    var busy = new CompletableFuture<String>();
    Thread.ofVirtual()
        .start(
            () ->
                processing.run(
                    () -> {
                      busy.complete("busy");
                      return finish.join();
                    }));
    busy.join();

    assertThatThrownBy(() -> save(photo, 0, 0, 100))
        .isInstanceOfSatisfying(
            RetryLaterException.class,
            refusal -> assertThat(refusal.retryAfterSeconds()).isEqualTo(1));

    assertThat(status(photo)).isEqualTo("PENDING");
    verify(storage, never()).readUpload(photo);
    // The upload is checked before the permit: these need none.
    assertShows(save(earlier, 0, 0, 100), earlier);
    assertRefused(() -> save(UUID.randomUUID(), 0, 0, 1), HttpStatus.NOT_FOUND, "UPLOAD_NOT_FOUND");
    finish.complete("finished");
    awaitFreePermit();
    assertShows(save(photo, 0, 0, 100), photo);
  }

  @Test
  void shouldNeverMakeThePhotoCurrentAfterTheRequestGaveUp(CapturedOutput output) throws Exception {
    UUID first = saved();
    UUID second = upload(image("png", Color.RED, Color.BLUE));
    doAnswer(
            invocation -> {
              finish.join();
              return invocation.callRealMethod();
            })
        .when(storage)
        .readUpload(second);

    assertNotSaved(() -> save(second, 0, 0, 100));

    assertThat(status(second)).isEqualTo("RETIRED");
    assertThat(output).contains("Gave up saving photo " + second);
    finish.complete("finished");
    awaitFreePermit();
    verify(current).makeCurrent(any(), eq(second));
    assertThat(status(second)).isEqualTo("RETIRED");
    assertShows(me(), first);
    await()
        .untilAsserted(
            () ->
                assertThat(output).contains("Abandoned processing of photo " + second + " failed"));
  }

  @Test
  void shouldAnswerTheCurrentProfileWhenTheRequestGivesUpJustAfterTheSave(CapturedOutput output)
      throws Exception {
    UUID photo = upload(image("png", Color.RED, Color.BLUE));
    // The spy is inside the transaction: the work is held only once the save is committed.
    var afterCommit =
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            finish.join();
          }
        };
    doAnswer(
            invocation -> {
              TransactionSynchronizationManager.registerSynchronization(afterCommit);
              return invocation.callRealMethod();
            })
        .when(current)
        .makeCurrent(any(), any());

    assertShows(save(photo, 0, 0, 100), photo);

    assertThat(output).contains("Gave up saving photo " + photo);
  }

  private UUID saved() throws Exception {
    UUID photo = upload(image("png", Color.RED, Color.BLUE));
    save(photo, 0, 0, 100);
    return photo;
  }

  private UUID request() {
    return uploads.request(jwt, new PhotoUploadRequest("image/jpeg", 100)).uploadId();
  }

  /** As the browser does with the presigned URL: the declared type says nothing about the file. */
  private UUID upload(byte[] file) {
    UUID photo = request();
    s3.putObject(r -> r.bucket("uploads").key("profiles/" + photo), RequestBody.fromBytes(file));
    return photo;
  }

  private void awaitFreePermit() {
    await().ignoreExceptions().until(() -> processing.run(() -> true));
  }

  private VersionedProfile save(UUID photo, int x, int y, int size) {
    return service.save(jwt, photo, new Crop(x, y, size));
  }

  private void age(UUID photo, int minutes) {
    jdbc.update(
        "UPDATE profile_photo SET created_at = now() - make_interval(mins => ?) WHERE id = ?",
        minutes,
        photo);
  }

  private MockHttpServletResponse me() throws Exception {
    return send(get("/v1/users/me"), token);
  }

  private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String bearer)
      throws Exception {
    return mockMvc
        .perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer))
        .andReturn()
        .getResponse();
  }

  private static void assertRefused(ThrowingCallable save, HttpStatus status, String code) {
    assertThatThrownBy(save)
        .isInstanceOfSatisfying(
            ProblemException.class,
            refusal -> {
              assertThat(refusal.status()).isEqualTo(status);
              assertThat(refusal.code()).isEqualTo(code);
            });
  }

  /** Not a {@link RetryLaterException}: that one would get a {@code Retry-After}. */
  private static void assertNotSaved(ThrowingCallable save) {
    assertThatThrownBy(save)
        .isNotInstanceOf(RetryLaterException.class)
        .isInstanceOfSatisfying(
            ProblemException.class,
            refusal -> {
              assertThat(refusal.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
              assertThat(refusal.code()).isEqualTo("SERVICE_UNAVAILABLE");
              assertThat(refusal.detail()).isEqualTo("The photo could not be saved.");
            });
  }

  private static String eTag(MockHttpServletResponse response) {
    return Objects.requireNonNull(response.getHeader(HttpHeaders.ETAG));
  }

  private static void assertShows(VersionedProfile profile, UUID photo) {
    assertThat(Objects.requireNonNull(profile.response().photo()).url())
        .isEqualTo("/media/profiles/" + photo + "/400.jpg");
  }

  private static void assertShows(MockHttpServletResponse profile, UUID photo) throws IOException {
    JsonNode shown = JSON.readTree(profile.getContentAsByteArray()).get("photo");
    assertThat(shown.get("url").stringValue()).isEqualTo("/media/profiles/" + photo + "/400.jpg");
  }

  private String status(UUID photo) {
    return Objects.requireNonNull(
        jdbc.queryForObject("SELECT status FROM profile_photo WHERE id = ?", String.class, photo));
  }

  private byte[] bytes(UUID photo, String name) {
    return s3.getObjectAsBytes(r -> r.bucket("media").key("profiles/" + photo + "/" + name))
        .asByteArray();
  }

  private BufferedImage stored(UUID photo, String name) throws IOException {
    return ImageIO.read(new ByteArrayInputStream(bytes(photo, name)));
  }

  /** 600 by 400: one colour on the left half, another on the right. */
  private static byte[] image(String format, Color left, Color right) {
    BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
    fill(image, 0, 0, left);
    fill(image, 0, 200, left);
    fill(image, 300, 0, right);
    fill(image, 300, 200, right);
    return write(image, format);
  }

  private static void fill(BufferedImage image, int x, int y, Color colour) {
    Graphics2D graphics = image.createGraphics();
    graphics.setColor(colour);
    graphics.fillRect(x, y, 300, 200);
    graphics.dispose();
  }

  private static byte[] write(BufferedImage image, String format) {
    var file = new ByteArrayOutputStream();
    try {
      ImageIO.write(image, format, file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return file.toByteArray();
  }

  private static void assertColour(BufferedImage image, int x, int y, Color expected) {
    Color actual = new Color(image.getRGB(x, y));
    assertThat(Math.abs(actual.getRed() - expected.getRed())).isLessThan(20);
    assertThat(Math.abs(actual.getGreen() - expected.getGreen())).isLessThan(20);
    assertThat(Math.abs(actual.getBlue() - expected.getBlue())).isLessThan(20);
  }

  private static Jwt jwt(UUID sub) {
    return Jwt.withTokenValue("unused")
        .header("alg", "none")
        .subject(sub.toString())
        .claim("preferred_username", username(sub))
        .claim("email", sub + "@example.com")
        .build();
  }

  private static String tokenOf(UUID sub) {
    return TOKENS.valid(sub.toString(), username(sub), sub + "@example.com");
  }

  private static String username(UUID sub) {
    return "user." + sub;
  }
}
